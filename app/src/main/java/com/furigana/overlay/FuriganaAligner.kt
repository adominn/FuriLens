package com.furigana.overlay

/**
 * Pure Kotlin utility for converting katakana readings to hiragana and
 * aligning Kuromoji token readings onto only the kanji portions of a word
 * (stripping matching okurigana prefixes, suffixes, and inner kana anchors).
 */
object FuriganaAligner {

    fun isKanji(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x4E00..0x9FFF) ||   // CJK Unified Ideographs
            (code in 0x3400..0x4DBF) ||      // CJK Extension A
            ch == '々' || ch == '〆' || ch == '〇'
    }

    fun containsKanji(text: String): Boolean = text.any { isKanji(it) }

    fun katakanaToHiragana(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            if (ch in 'ァ'..'ヶ') {
                sb.append((ch.code - 0x60).toChar())
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private data class Run(val isKanji: Boolean, val start: Int, val end: Int, val text: String)

    /**
     * Aligns a single morphological token (surface + katakana/hiragana reading)
     * into one or more [KanjiSpan]s so furigana is only attached to kanji characters.
     *
     * Examples:
     * - ("学園", "ガクエン") -> [KanjiSpan(0, 2, "学園", "がくえん")]
     * - ("食べる", "タベル") -> [KanjiSpan(0, 1, "食", "た")]
     * - ("お知らせ", "オシラセ") -> [KanjiSpan(1, 2, "知", "し")]
     * - ("受け取る", "ウケトル") -> [KanjiSpan(0, 1, "受", "う"), KanjiSpan(2, 3, "取", "と")]
     */
    fun alignToken(surface: String, rawReading: String?): List<KanjiSpan> {
        if (surface.isEmpty() || rawReading.isNullOrBlank() || rawReading == "*") return emptyList()
        if (!containsKanji(surface)) return emptyList()

        val reading = katakanaToHiragana(rawReading.trim())
        val normalizedSurface = katakanaToHiragana(surface)
        if (reading.isEmpty() || reading == normalizedSurface) return emptyList()

        // Split surface into alternating kanji and non-kanji runs
        val runs = mutableListOf<Run>()
        var idx = 0
        while (idx < surface.length) {
            val k = isKanji(surface[idx])
            val start = idx
            while (idx < surface.length && isKanji(surface[idx]) == k) {
                idx++
            }
            runs.add(Run(k, start, idx, normalizedSurface.substring(start, idx)))
        }

        // Attempt exact anchor alignment across all kana runs
        val aligned = tryAnchorAlign(surface, runs, reading)
        if (aligned != null) return aligned

        // Fallback: strip matching leading & trailing kana, map remainder to kanji span
        return stripPrefixSuffixFallback(surface, normalizedSurface, reading)
    }

    private fun tryAnchorAlign(surface: String, runs: List<Run>, reading: String): List<KanjiSpan>? {
        val result = mutableListOf<KanjiSpan>()
        var readPos = 0

        for (i in runs.indices) {
            val run = runs[i]
            if (!run.isKanji) {
                // Leading or middle kana must match at current position or be consumed already
                if (i == 0) {
                    if (!reading.startsWith(run.text, readPos)) return null
                    readPos += run.text.length
                }
                continue
            }

            // run is Kanji
            val nextKana = runs.getOrNull(i + 1)
            if (nextKana == null) {
                // Last run in the token: consumes the rest of the reading
                if (readPos >= reading.length) return null
                val r = reading.substring(readPos)
                if (r.isEmpty()) return null
                result.add(KanjiSpan(run.start, run.end, surface.substring(run.start, run.end), r))
                readPos = reading.length
            } else {
                // Find the next kana anchor inside reading (must leave >=1 char for this kanji run)
                val anchor = nextKana.text
                val isLastRun = (i + 1 == runs.lastIndex)
                val matchPos = if (isLastRun) {
                    if (reading.endsWith(anchor) && reading.length - anchor.length > readPos) {
                        reading.length - anchor.length
                    } else {
                        -1
                    }
                } else {
                    reading.indexOf(anchor, startIndex = readPos + 1)
                }

                if (matchPos <= readPos) return null
                val r = reading.substring(readPos, matchPos)
                if (r.isEmpty()) return null
                result.add(KanjiSpan(run.start, run.end, surface.substring(run.start, run.end), r))
                readPos = matchPos + anchor.length
            }
        }

        return if (result.isNotEmpty() && readPos == reading.length) result else null
    }

    private fun stripPrefixSuffixFallback(
        surface: String,
        normalizedSurface: String,
        reading: String
    ): List<KanjiSpan> {
        var sStart = 0
        var rStart = 0
        while (sStart < surface.length && rStart < reading.length &&
            !isKanji(surface[sStart]) && normalizedSurface[sStart] == reading[rStart]
        ) {
            sStart++
            rStart++
        }

        var sEnd = surface.length
        var rEnd = reading.length
        while (sEnd > sStart && rEnd > rStart &&
            !isKanji(surface[sEnd - 1]) && normalizedSurface[sEnd - 1] == reading[rEnd - 1]
        ) {
            sEnd--
            rEnd--
        }

        if (sStart >= sEnd || rStart >= rEnd) return emptyList()
        val kanjiPart = surface.substring(sStart, sEnd)
        val readingPart = reading.substring(rStart, rEnd)
        if (!containsKanji(kanjiPart) || readingPart.isEmpty()) return emptyList()

        return listOf(KanjiSpan(sStart, sEnd, kanjiPart, readingPart))
    }
}
