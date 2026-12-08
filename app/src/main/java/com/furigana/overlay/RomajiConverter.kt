package com.furigana.overlay

/**
 * Pure Kotlin bidirectional Japanese Romaji <-> Hiragana helper for Word List search.
 * Supports Hepburn + Kunrei-shiki variants (shi/si, chi/ti, tsu/tu, fu/hu, ji/zi, n/nn,
 * small tsu gemination like "kitta" -> "きった", and partial typing like "gak" matching "gakuen").
 */
object RomajiConverter {

    private val ROMAJI_TO_HIRA = linkedMapOf(
        // 3-char digraphs
        "sha" to "しゃ", "shi" to "し", "shu" to "しゅ", "sho" to "しょ",
        "chi" to "ち", "cha" to "ちゃ", "chu" to "ちゅ", "cho" to "ちょ",
        "tsu" to "つ", "tya" to "ちゃ", "tyu" to "ちゅ", "tyo" to "ちょ",
        "sya" to "しゃ", "syu" to "しゅ", "syo" to "しょ",
        "kya" to "きゃ", "kyu" to "きゅ", "kyo" to "きょ",
        "gya" to "ぎゃ", "gyu" to "ぎゅ", "gyo" to "ぎょ",
        "nya" to "にゃ", "nyu" to "にゅ", "nyo" to "にょ",
        "hya" to "ひゃ", "hyu" to "ひゅ", "hyo" to "ひょ",
        "bya" to "びゃ", "byu" to "びゅ", "byo" to "びょ",
        "pya" to "ぴゃ", "pyu" to "ぴゅ", "pyo" to "ぴょ",
        "mya" to "みゃ", "myu" to "みゅ", "myo" to "みょ",
        "rya" to "りゃ", "ryu" to "りゅ", "ryo" to "りょ",
        "jya" to "じゃ", "jyu" to "じゅ", "jyo" to "じょ",
        "zya" to "じゃ", "zyu" to "じゅ", "zyo" to "じょ",
        "dya" to "ぢゃ", "dyu" to "ぢゅ", "dyo" to "ぢょ",
        "ltsu" to "っ", "xtu" to "っ", "xtsu" to "っ",
        // 2-char combos
        "ka" to "か", "ki" to "き", "ku" to "く", "ke" to "け", "ko" to "こ",
        "ga" to "が", "gi" to "ぎ", "gu" to "ぐ", "ge" to "げ", "go" to "ご",
        "sa" to "さ", "si" to "し", "su" to "す", "se" to "せ", "so" to "そ",
        "za" to "ざ", "zi" to "じ", "zu" to "ず", "ze" to "ぜ", "zo" to "ぞ",
        "ja" to "じゃ", "ji" to "じ", "ju" to "じゅ", "jo" to "じょ",
        "ta" to "た", "ti" to "ち", "tu" to "つ", "te" to "て", "to" to "と",
        "da" to "だ", "di" to "ぢ", "du" to "づ", "de" to "で", "do" to "ど",
        "na" to "な", "ni" to "に", "nu" to "ぬ", "ne" to "ね", "no" to "の",
        "ha" to "は", "hi" to "ひ", "fu" to "ふ", "hu" to "ふ", "he" to "へ", "ho" to "ほ",
        "ba" to "ば", "bi" to "び", "bu" to "ぶ", "be" to "べ", "bo" to "ぼ",
        "pa" to "ぱ", "pi" to "ぴ", "pu" to "ぷ", "pe" to "ぺ", "po" to "ぽ",
        "ma" to "ま", "mi" to "み", "mu" to "む", "me" to "め", "mo" to "も",
        "ya" to "や", "yu" to "ゆ", "yo" to "よ",
        "ra" to "ら", "ri" to "り", "ru" to "る", "re" to "れ", "ro" to "ろ",
        "wa" to "わ", "wo" to "を", "nn" to "ん", "n'" to "ん",
        "la" to "ぁ", "li" to "ぃ", "lu" to "ぅ", "le" to "ぇ", "lo" to "ぉ",
        "xa" to "ぁ", "xi" to "ぃ", "xu" to "ぅ", "xe" to "ぇ", "xo" to "ぉ",
        // 1-char vowels
        "a" to "あ", "i" to "い", "u" to "う", "e" to "え", "o" to "お",
        "-" to "ー"
    )

    private val HIRA_DIGRAPH_TO_ROMAJI = mapOf(
        "きゃ" to "kya", "きゅ" to "kyu", "きょ" to "kyo",
        "ぎゃ" to "gya", "ぎゅ" to "gyu", "ぎょ" to "gyo",
        "しゃ" to "sha", "しゅ" to "shu", "しょ" to "sho",
        "じゃ" to "ja", "じゅ" to "ju", "じょ" to "jo",
        "ちゃ" to "cha", "ちゅ" to "chu", "ちょ" to "cho",
        "にゃ" to "nya", "にゅ" to "nyu", "にょ" to "nyo",
        "ひゃ" to "hya", "ひゅ" to "hyu", "ひょ" to "hyo",
        "びゃ" to "bya", "びゅ" to "byu", "びょ" to "byo",
        "ぴゃ" to "pya", "ぴゅ" to "pyu", "ぴょ" to "pyo",
        "みゃ" to "mya", "みゅ" to "myu", "みょ" to "myo",
        "りゃ" to "rya", "りゅ" to "ryu", "りょ" to "ryo"
    )

    private val HIRA_CHAR_TO_ROMAJI = mapOf(
        'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o",
        'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke", 'こ' to "ko",
        'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
        'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so",
        'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo",
        'た' to "ta", 'ち' to "chi", 'つ' to "tsu", 'て' to "te", 'と' to "to",
        'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de", 'ど' to "do",
        'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
        'は' to "ha", 'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho",
        'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo",
        'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu", 'ぺ' to "pe", 'ぽ' to "po",
        'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
        'や' to "ya", 'ゆ' to "yu", 'よ' to "yo",
        'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro",
        'わ' to "wa", 'を' to "wo", 'ん' to "n",
        'ぁ' to "a", 'ぃ' to "i", 'ぅ' to "u", 'ぇ' to "e", 'ぉ' to "o",
        'ゃ' to "ya", 'ゅ' to "yu", 'ょ' to "yo"
    )

    private val VOWELS = setOf('a', 'i', 'u', 'e', 'o', 'y')

    /**
     * Converts a romaji string (e.g. "gakuen", "nyuugaku", "kitta") into hiragana.
     */
    fun romajiToHiragana(input: String): String {
        val s = input.lowercase().trim()
        if (s.isEmpty()) return ""
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]

            // Handle doubled consonant -> っ (except 'n' which is handled as 'nn' -> 'ん')
            if (i + 1 < s.length && ch == s[i + 1] && ch in 'a'..'z' && ch !in VOWELS && ch != 'n') {
                sb.append('っ')
                i++
                continue
            }

            // Try longest match (4, 3, 2, 1 chars)
            var matched = false
            for (len in 4 downTo 1) {
                if (i + len <= s.length) {
                    val sub = s.substring(i, i + len)
                    val hira = ROMAJI_TO_HIRA[sub]
                    if (hira != null) {
                        sb.append(hira)
                        i += len
                        matched = true
                        break
                    }
                }
            }
            if (matched) continue

            // Single 'n' followed by non-vowel/non-y or at end -> ん
            if (ch == 'n') {
                val next = s.getOrNull(i + 1)
                if (next == null || next !in VOWELS) {
                    sb.append('ん')
                    i++
                    continue
                }
            }

            sb.append(ch)
            i++
        }
        return sb.toString()
    }

    /**
     * Converts a hiragana/katakana reading (e.g. "がくえん", "にゅうがく", "きった")
     * into standard Hepburn romaji (e.g. "gakuen", "nyuugaku", "kitta").
     */
    fun hiraganaToRomaji(input: String): String {
        val hira = FuriganaAligner.katakanaToHiragana(input)
        val sb = StringBuilder(hira.length * 2)
        var i = 0
        while (i < hira.length) {
            val ch = hira[i]
            if (ch == 'っ' && i + 1 < hira.length) {
                val nextRomaji = nextRomajiUnit(hira, i + 1)
                if (nextRomaji.isNotEmpty() && nextRomaji[0] in 'a'..'z') {
                    sb.append(nextRomaji[0])
                }
                i++
                continue
            }
            if (ch == 'ー' && sb.isNotEmpty()) {
                sb.append(sb.last())
                i++
                continue
            }
            if (i + 1 < hira.length) {
                val pair = hira.substring(i, i + 2)
                val dig = HIRA_DIGRAPH_TO_ROMAJI[pair]
                if (dig != null) {
                    sb.append(dig)
                    i += 2
                    continue
                }
            }
            val mapped = HIRA_CHAR_TO_ROMAJI[ch]
            if (mapped != null) {
                sb.append(mapped)
            } else {
                sb.append(ch)
            }
            i++
        }
        return sb.toString()
    }

    private fun nextRomajiUnit(hira: String, index: Int): String {
        if (index + 1 < hira.length) {
            HIRA_DIGRAPH_TO_ROMAJI[hira.substring(index, index + 2)]?.let { return it }
        }
        return HIRA_CHAR_TO_ROMAJI[hira[index]] ?: ""
    }

    /**
     * Returns true if [query] matches the vocabulary word via kanji, hiragana reading,
     * English gloss, romaji->hiragana conversion, or hiragana->romaji prefix/substring matching
     * (so partial romaji like "gak" immediately matches "がくえん").
     */
    fun matchesVocab(entry: VocabEntry, rawQuery: String): Boolean {
        val q = rawQuery.trim()
        if (q.isEmpty()) return true
        val qLower = q.lowercase()

        if (entry.word.contains(q, ignoreCase = true)) return true
        if (entry.reading.contains(q, ignoreCase = true)) return true
        if (entry.english.contains(qLower, ignoreCase = true)) return true

        // Romaji matching for ASCII queries
        val isAsciiLetters = qLower.any { it in 'a'..'z' }
        if (isAsciiLetters) {
            val hiraQuery = romajiToHiragana(qLower)
            if (hiraQuery.isNotEmpty() && entry.reading.contains(hiraQuery)) return true

            val readingRomaji = hiraganaToRomaji(entry.reading)
            if (readingRomaji.contains(qLower)) return true

            // Also match collapsed long vowels (e.g. "nyugaku" matching "nyuugaku" / "ooki" matching "oooki")
            val collapsedReading = readingRomaji.replace("uu", "u").replace("ou", "o").replace("oo", "o")
            val collapsedQuery = qLower.replace("uu", "u").replace("ou", "o").replace("oo", "o")
            if (collapsedReading.contains(collapsedQuery)) return true
        }
        return false
    }
}
