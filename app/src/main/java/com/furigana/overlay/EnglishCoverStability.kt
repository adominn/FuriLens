package com.furigana.overlay

import kotlin.math.abs

/**
 * Pure-Kotlin stabilization & OCR noise cleanup helpers for Full-English Cover mode.
 */
object EnglishCoverStability {

    data class TranslatedBox(
        val originalText: String,
        val translatedText: String,
        val centerX: Float,
        val centerY: Float
    )

    private val ICON_NOISE_CHARS = setOf(
        '×', '✕', '✖', '✗', '◇', '◆', '◈', '○', '◎', '●', '◯',
        '□', '■', '▫', '▪', '△', '▲', '▽', '▼', '◁', '▷',
        '★', '☆', '✦', '✧', '|', '｜', '│', '┃', '¦',
        '•', '·', '※', '‣', '♪', '♫', '♬', '♩', '⚙', '❓', '？', '?'
    )

    private val HIRAGANA_HE_IN_KATAKANA = Regex("([\\u30A0-\\u30FF])へ([\\u30A0-\\u30FF])")
    private val HIRAGANA_HE_BEFORE_KATAKANA = Regex("へ([\\u30A0-\\u30FF])")
    private val MULTI_SPACE = Regex("\\s+")

    /**
     * Strips leading/trailing icon glyph artifacts (e.g. "×リタイア", "◇アチーブ", "| ランキング")
     * and fixes ML Kit's hiragana/katakana lookalike "へルプ" -> "ヘルプ".
     */
    fun cleanOcrNoiseForTranslation(raw: String): String {
        var text = raw.replace('\n', ' ').replace(MULTI_SPACE, " ").trim()
        if (text.isEmpty()) return ""

        // Strip leading icon glyphs and stray whitespace/ASCII delimiters attached to them
        var start = 0
        while (start < text.length && (text[start] in ICON_NOISE_CHARS || text[start].isWhitespace())) {
            start++
        }
        var end = text.length
        while (end > start && (text[end - 1] in ICON_NOISE_CHARS || text[end - 1].isWhitespace())) {
            end--
        }
        text = text.substring(start, end).trim()
        if (text.isEmpty()) return ""

        // Normalize lookalike hiragana 'へ' (U+3078) inside katakana words without breaking particle 'へ' (e.g. ミッションへの道)
        text = HIRAGANA_HE_IN_KATAKANA.replace(text, "$1ヘ$2")
        text = HIRAGANA_HE_BEFORE_KATAKANA.replace(text, "ヘ$1")
        return EnglishLocalization.repairOcrJapanese(text)
    }

    /**
     * Returns true if the cleaned text is just 1 ASCII/punctuation character or a stray
     * isolated Japanese particle with no standalone lexical value.
     */
    fun isTrivialNoise(cleaned: String): Boolean {
        if (cleaned.isEmpty()) return true
        if (EnglishLocalization.isDanglingParticleNoise(cleaned)) return true
        if (cleaned.length == 1) {
            val ch = cleaned[0]
            if (ch in ICON_NOISE_CHARS) return true
            if (ch.code < 0x3040) return true // single ASCII digit/letter/symbol
        }
        return false
    }

    /**
     * Fuzzy scene comparison so minor 1-box OCR flicker (e.g. an icon corner changing or
     * a bouncing badge) does not wipe or thrash the entire EN overlay.
     * Considers two scenes the same if >= 65% of boxes match by text or nearby center coordinates.
     */
    fun isSameScene(prev: List<TranslatedBox>, curr: List<TranslatedBox>): Boolean {
        if (prev.isEmpty() && curr.isEmpty()) return true
        if (prev.isEmpty() || curr.isEmpty()) return false

        val tolPx = 56f
        val maxCount = maxOf(prev.size, curr.size)
        if (abs(prev.size - curr.size) > maxOf(1, maxCount / 2)) return false

        var matches = 0
        for (item in curr) {
            val matched = prev.any { p ->
                val closePos = abs(p.centerX - item.centerX) <= tolPx &&
                    abs(p.centerY - item.centerY) <= tolPx
                val sameText = p.originalText == item.originalText ||
                    p.translatedText == item.translatedText ||
                    (p.originalText.length >= 4 && item.originalText.length >= 4 &&
                        (p.originalText.contains(item.originalText) || item.originalText.contains(p.originalText)))
                closePos && sameText
            }
            if (matched) matches++
        }
        return (matches.toFloat() / maxCount.toFloat()) >= 0.65f
    }

    fun isSameTranslatedScene(prev: List<TranslatedBlock>, curr: List<TranslatedBlock>): Boolean =
        isSameScene(
            prev.map { TranslatedBox(it.originalText, it.translatedText, it.bounds.centerX(), it.bounds.centerY()) },
            curr.map { TranslatedBox(it.originalText, it.translatedText, it.bounds.centerX(), it.bounds.centerY()) }
        )
}
