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

    data class DetectedBox(
        val originalText: String,
        val centerX: Float,
        val centerY: Float
    )

    private val SENTENCE_PUNCTUATION = setOf('。', '！', '？', '!', '?', '…', '「', '」', '『', '』', '、')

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

    private fun isTextEquivalent(a: String, b: String): Boolean {
        if (a == b) return true
        val minLen = minOf(a.length, b.length)
        val maxLen = maxOf(a.length, b.length)
        // Only tolerate tiny 1-2 char OCR noise; never conflate partial typewriter text with full lines.
        if (minLen >= 5 && (maxLen - minLen) <= 2 && (minLen.toFloat() / maxLen.toFloat()) >= 0.80f) {
            if (a.contains(b) || b.contains(a)) return true
        }
        return false
    }

    private fun isSubstantialBlock(originalText: String, translatedText: String = ""): Boolean {
        if (originalText.length >= 6) return true
        if (translatedText.length >= 16) return true
        return originalText.any { it in SENTENCE_PUNCTUATION }
    }

    /**
     * Fuzzy scene comparison so minor 1-box short HUD flicker (e.g. an icon corner changing or
     * a bouncing badge) does not thrash the EN overlay, while ANY dialogue/lyric/substantial text
     * change or typewriter growth ALWAYS updates immediately.
     */
    fun isSameScene(prev: List<TranslatedBox>, curr: List<TranslatedBox>): Boolean {
        if (prev.isEmpty() && curr.isEmpty()) return true
        if (prev.isEmpty() || curr.isEmpty()) return false

        val tolPx = 56f
        val maxCount = maxOf(prev.size, curr.size)
        if (abs(prev.size - curr.size) > maxOf(1, maxCount / 2)) return false

        fun boxesMatch(a: TranslatedBox, b: TranslatedBox): Boolean {
            val closePos = abs(a.centerX - b.centerX) <= tolPx &&
                abs(a.centerY - b.centerY) <= tolPx
            if (!closePos) return false
            return isTextEquivalent(a.originalText, b.originalText) ||
                a.translatedText == b.translatedText
        }

        // If any substantial dialogue/lyric/punctuated block changed or appeared/disappeared, update immediately!
        for (item in curr) {
            if (isSubstantialBlock(item.originalText, item.translatedText)) {
                if (prev.none { p -> boxesMatch(p, item) }) return false
            }
        }
        for (p in prev) {
            if (isSubstantialBlock(p.originalText, p.translatedText)) {
                if (curr.none { item -> boxesMatch(p, item) }) return false
            }
        }

        var matches = 0
        for (item in curr) {
            if (prev.any { p -> boxesMatch(p, item) }) matches++
        }
        return (matches.toFloat() / maxCount.toFloat()) >= 0.65f
    }

    /**
     * Returns the indices of [prev] translated boxes that still match a detected OCR box at the
     * same position in [detectedNow]. Used to immediately prune stale dialogue cards before a slow
     * network translation finishes, while keeping static HUD labels (Skip, Log, etc.) flicker-free.
     */
    fun findRetainedBlockIndices(
        prev: List<TranslatedBox>,
        detectedNow: List<DetectedBox>
    ): List<Int> {
        if (prev.isEmpty() || detectedNow.isEmpty()) return emptyList()
        val tolPx = 56f
        val retained = ArrayList<Int>(prev.size)
        for (idx in prev.indices) {
            val p = prev[idx]
            val stillPresent = detectedNow.any { d ->
                abs(p.centerX - d.centerX) <= tolPx &&
                    abs(p.centerY - d.centerY) <= tolPx &&
                    isTextEquivalent(p.originalText, d.originalText)
            }
            if (stillPresent) retained.add(idx)
        }
        return retained
    }

    fun retainUnchangedTranslatedBlocks(
        prev: List<TranslatedBlock>,
        detectedNow: List<DetectedBox>
    ): List<TranslatedBlock> {
        val prevBoxes = prev.map {
            TranslatedBox(it.originalText, it.translatedText, it.bounds.centerX(), it.bounds.centerY())
        }
        val keepIndices = findRetainedBlockIndices(prevBoxes, detectedNow)
        return keepIndices.map { prev[it] }
    }

    fun isSameTranslatedScene(prev: List<TranslatedBlock>, curr: List<TranslatedBlock>): Boolean =
        isSameScene(
            prev.map { TranslatedBox(it.originalText, it.translatedText, it.bounds.centerX(), it.bounds.centerY()) },
            curr.map { TranslatedBox(it.originalText, it.translatedText, it.bounds.centerX(), it.bounds.centerY()) }
        )
}
