package com.furigana.overlay

/**
 * Lightweight token representation decoupled from Kuromoji so compound merging
 * can be unit-tested cleanly on the JVM.
 */
data class MorphToken(
    val surface: String,
    val reading: String?,
    val baseForm: String?,
    val startOffset: Int
)

data class MergedToken(
    val surface: String,
    val reading: String,
    val baseForm: String,
    val startOffset: Int
)

/**
 * Combines Kuromoji morphological tokens with:
 * 1. User's custom SQLite reading overrides (highest priority)
 * 2. Curated Gakumas cast & everyday/game reading overrides
 * 3. JMdict (~227k Japanese vocabulary compounds)
 * 4. JMnedict (Japanese surnames, given names, and place names)
 * 5. KANJIDIC2 fallback for any unknown single kanji
 */
object CompoundMerger {

    private val READING_OVERRIDES: Map<String, String> = mapOf(
        // Gakuen Idolmaster (Gakumas) official cast & school names
        "初星" to "はつぼし",
        "初星学園" to "はつぼしがくえん",
        "月村手毬" to "つきむらてまり",
        "月村" to "つきむら",
        "手毬" to "てまり",
        "花海咲季" to "はなみさき",
        "花海佑芽" to "はなみうめ",
        "花海" to "はなみ",
        "咲季" to "さき",
        "佑芽" to "うめ",
        "藤田ことね" to "ふじたことね",
        "藤田" to "ふじた",
        "有村麻央" to "ありむらまお",
        "有村" to "ありむら",
        "麻央" to "まお",
        "葛城" to "かつらぎ",
        "倉本千奈" to "くらもとちな",
        "倉本" to "くらもと",
        "千奈" to "ちな",
        "紫雲清夏" to "しうんすみか",
        "紫雲" to "しうん",
        "清夏" to "すみか",
        "篠澤広" to "しのざわひろ",
        "篠澤" to "しのざわ",
        "篠沢広" to "しのざわひろ",
        "篠沢" to "しのざわ",
        "姫崎莉波" to "ひめさきりなみ",
        "姫崎" to "ひめさき",
        "莉波" to "りなみ",
        "秦谷美鈴" to "はたやみすず",
        "秦谷" to "はたや",
        "美鈴" to "みすず",
        "十王星南" to "じゅうおうせな",
        "十王邦夫" to "じゅうおうくにお",
        "十王" to "じゅうおう",
        "星南" to "せな",
        "邦夫" to "くにお",
        "雨夜燕" to "あまやつばめ",
        "雨夜" to "あまや",
        "根緒亜紗里" to "ねおあさり",
        "根緒" to "ねお",
        "亜紗里" to "あさり",

        // Common game & everyday terms where Kuromoji IPADIC splits or uses archaic readings
        "手札" to "てふだ",
        "愛嬌" to "あいきょう",
        "準備運動" to "じゅんびうんどう",
        "学園長" to "がくえんちょう",
        "好調" to "こうちょう",
        "絶好調" to "ぜっこうちょう",
        "好印象" to "こういんしょう",
        "集中" to "しゅうちゅう",
        "体力" to "たいりょく",
        "元気" to "げんき",
        "やる気" to "やるき",
        "温存" to "おんぞん",
        "強気" to "つよき",
        "全力" to "ぜんりょく",
        "指針" to "ししん",
        "効果" to "こうか",
        "目標" to "もくひょう",
        "獲得" to "かくとく",
        "基本" to "きほん",
        "詳細" to "しょうさい",
        "情報" to "じょうほう",
        "報酬" to "ほうしゅう",
        "達成" to "たっせい",
        "上昇量" to "じょうしょうりょう",
        "残り" to "のこり",
        "早送り" to "はやおくり",
        "開始時" to "かいしじ",
        "終了時" to "しゅうりょうじ",
        "使用時" to "しようじ",
        "発動時" to "はつどうじ",
        "獲得時" to "かくとくじ",
        "消費時" to "しょうひじ",
        "人気" to "にんき",
        "本気" to "ほんき",
        "上手" to "じょうず",
        "大事" to "だいじ",
        "今日" to "きょう",
        "明日" to "あした",
        "昨日" to "きのう",
        "大人" to "おとな",
        "一日" to "いちにち"
    )

    private val FUU_DEMONSTRATIVE_TRIGGERS = setOf(
        "こんな", "そんな", "あんな", "どんな",
        "こういう", "そういう", "ああいう", "どういう"
    )
    private val FUU_ADJACENT_TRIGGERS = setOf("同じ", "別", "別の", "別な", "違う")
    private val FUU_FOLLOW_TRIGGERS = setOf("に", "な", "だ", "です", "で")

    private val HOKA_PREV_EXCLUDES = setOf("以", "その", "この", "あの", "どの")
    private val HOKA_FOLLOW_TRIGGERS = setOf(
        "の", "に", "へ", "を", "は", "も", "が", "と", "で",
        "から", "より", "じゃ", "だ", "です", "など", "、", "。", "！", "？", "」", "』"
    )

    private val AIDA_PREV_ADJECTIVES = setOf("少し", "長い", "短い", "永い", "ほん", "暫く")

    private val PRODUCTIVE_KANJI_PREFIXES = setOf(
        "不", "未", "非", "無", "超", "大", "小", "新", "旧",
        "元", "現", "前", "次", "全", "各", "総", "反", "再",
        "第", "約", "毎", "本", "当", "同", "両", "半"
    )

    private fun isAllKanji(text: String): Boolean =
        text.isNotEmpty() && text.all { FuriganaAligner.isKanji(it) }

    private fun isUnknownReading(reading: String?): Boolean =
        reading.isNullOrBlank() || reading == "*"

    fun mergeTokens(
        tokens: List<MorphToken>,
        dictReadingLookup: (String) -> String?,
        kanjiReadingLookup: (Char) -> String?,
        nameReadingLookup: (String) -> String? = { null },
        customReadingLookup: (String) -> String? = { null }
    ): List<MergedToken> {
        val result = mutableListOf<MergedToken>()
        var i = 0

        while (i < tokens.size) {
            var merged = false

            // Greedy longest-match lookahead across 4..2 contiguous tokens
            for (len in 4 downTo 2) {
                if (i + len > tokens.size) continue
                val slice = tokens.subList(i, i + len)

                var contiguous = true
                for (k in 0 until slice.lastIndex) {
                    if (slice[k].startOffset + slice[k].surface.length != slice[k + 1].startOffset) {
                        contiguous = false
                        break
                    }
                }
                if (!contiguous) continue

                val combined = slice.joinToString("") { it.surface }
                if (!FuriganaAligner.containsKanji(combined)) continue

                // 1. User's custom reading override always wins
                val customReading = customReadingLookup(combined)
                if (!customReading.isNullOrBlank()) {
                    result.add(MergedToken(combined, customReading, combined, slice[0].startOffset))
                    i += len
                    merged = true
                    break
                }

                // 2. Curated Gakumas & everyday overrides
                val overrideReading = READING_OVERRIDES[combined]
                if (overrideReading != null) {
                    result.add(MergedToken(combined, overrideReading, combined, slice[0].startOffset))
                    i += len
                    merged = true
                    break
                }

                // 3. All-kanji compounds OR slices containing an unknown kanji -> JMdict then JMnedict
                val hasUnknown = slice.any { FuriganaAligner.containsKanji(it.surface) && isUnknownReading(it.reading) }
                if (isAllKanji(combined) || hasUnknown) {
                    val dictReading = dictReadingLookup(combined)
                    if (!dictReading.isNullOrBlank()) {
                        result.add(MergedToken(combined, dictReading, combined, slice[0].startOffset))
                        i += len
                        merged = true
                        break
                    }

                    // Check JMnedict proper names for 2..4 char all-kanji names (e.g. surnames & given names!)
                    if (isAllKanji(combined) && combined.length in 2..4) {
                        val nameReading = nameReadingLookup(combined)
                        if (!nameReading.isNullOrBlank()) {
                            result.add(MergedToken(combined, nameReading, combined, slice[0].startOffset))
                            i += len
                            merged = true
                            break
                        }
                    }
                }
            }

            if (merged) continue

            // Repair 1+3 Viterbi mis-splits (e.g. 実 + 力不足 -> 実力 + 不足) into 2+2 JMdict compounds
            if (i + 1 < tokens.size) {
                val first = tokens[i]
                val second = tokens[i + 1]
                if (first.startOffset + first.surface.length == second.startOffset &&
                    isAllKanji(first.surface) &&
                    isAllKanji(second.surface) &&
                    first.surface.length == 1 &&
                    second.surface.length >= 2 &&
                    first.surface !in PRODUCTIVE_KANJI_PREFIXES
                ) {
                    val combined = first.surface + second.surface
                    if (combined.length >= 4) {
                        val resplit = findBalancedCompoundSplit(
                            combined = combined,
                            startOffset = first.startOffset,
                            dictReadingLookup = dictReadingLookup,
                            customReadingLookup = customReadingLookup
                        )
                        if (resplit != null) {
                            result.addAll(resplit)
                            i += 2
                            continue
                        }
                    }
                }
            }

            // Single token handling
            val tok = tokens[i]
            val surface = tok.surface
            if (FuriganaAligner.containsKanji(surface)) {
                val resolvedReading = resolveSingleReading(
                    tokens,
                    i,
                    dictReadingLookup,
                    kanjiReadingLookup,
                    nameReadingLookup,
                    customReadingLookup
                )
                if (!resolvedReading.isNullOrBlank()) {
                    val base = tok.baseForm?.takeIf {
                        it.isNotBlank() && it != "*" && FuriganaAligner.containsKanji(it)
                    } ?: surface
                    result.add(MergedToken(surface, resolvedReading, base, tok.startOffset))
                }
            }
            i++
        }

        return result
    }

    private fun resolveContextualReading(tokens: List<MorphToken>, index: Int): String? {
        val tok = tokens[index]
        val prev = tokens.getOrNull(index - 1)
        val next = tokens.getOrNull(index + 1)

        when (tok.surface) {
            "風" -> {
                if (prev != null && prev.startOffset + prev.surface.length == tok.startOffset) {
                    if (prev.surface in FUU_DEMONSTRATIVE_TRIGGERS) {
                        return "ふう"
                    }
                    if (prev.surface in FUU_ADJACENT_TRIGGERS && next?.surface in FUU_FOLLOW_TRIGGERS) {
                        return "ふう"
                    }
                    // Katakana-prefixed style compounds like アイドル風 / ゲーム風
                    val hasKatakana = prev.surface.any { it in '\u30A0'..'\u30FF' }
                    if (hasKatakana && !FuriganaAligner.containsKanji(prev.surface)) {
                        return "ふう"
                    }
                }
            }
            "他" -> {
                if (prev?.surface !in HOKA_PREV_EXCLUDES &&
                    (next == null || next.surface in HOKA_FOLLOW_TRIGGERS)
                ) {
                    return "ほか"
                }
            }
            "間" -> {
                val prev2 = tokens.getOrNull(index - 2)
                if (prev?.surface == "の" && prev2?.surface in AIDA_PREV_ADJECTIVES) {
                    return "あいだ"
                }
            }
            "不足" -> {
                if (prev != null &&
                    prev.startOffset + prev.surface.length == tok.startOffset &&
                    FuriganaAligner.containsKanji(prev.surface) &&
                    prev.surface != "過"
                ) {
                    return "ぶそく"
                }
            }
        }
        return null
    }

    private fun findBalancedCompoundSplit(
        combined: String,
        startOffset: Int,
        dictReadingLookup: (String) -> String?,
        customReadingLookup: (String) -> String?
    ): List<MergedToken>? {
        for (splitIdx in 2..(combined.length - 2)) {
            val left = combined.substring(0, splitIdx)
            val right = combined.substring(splitIdx)
            val leftReading = customReadingLookup(left)?.takeIf { it.isNotBlank() }
                ?: READING_OVERRIDES[left]
                ?: dictReadingLookup(left)
                ?: continue
            val rightCustom = customReadingLookup(right)?.takeIf { it.isNotBlank() }
            val baseRightReading = rightCustom
                ?: READING_OVERRIDES[right]
                ?: dictReadingLookup(right)
                ?: continue
            val rightReading = if (rightCustom == null && right == "不足" && left != "過") {
                "ぶそく"
            } else {
                baseRightReading
            }
            return listOf(
                MergedToken(left, leftReading, left, startOffset),
                MergedToken(right, rightReading, right, startOffset + splitIdx)
            )
        }
        return null
    }

    private fun resolveSingleReading(
        tokens: List<MorphToken>,
        index: Int,
        dictReadingLookup: (String) -> String?,
        kanjiReadingLookup: (Char) -> String?,
        nameReadingLookup: (String) -> String?,
        customReadingLookup: (String) -> String?
    ): String? {
        val tok = tokens[index]
        val surface = tok.surface
        customReadingLookup(surface)?.takeIf { it.isNotBlank() }?.let { return it }
        READING_OVERRIDES[surface]?.let { return it }
        resolveContextualReading(tokens, index)?.let { return it }

        if (!isUnknownReading(tok.reading)) {
            return FuriganaAligner.katakanaToHiragana(tok.reading!!)
        }

        // Unknown to Kuromoji -> JMdict -> JMnedict -> KANJIDIC2
        dictReadingLookup(surface)?.takeIf { it.isNotBlank() }?.let { return it }
        nameReadingLookup(surface)?.takeIf { it.isNotBlank() }?.let { return it }

        if (surface.length == 1 && FuriganaAligner.isKanji(surface[0])) {
            return kanjiReadingLookup(surface[0])
        }

        val sb = StringBuilder()
        var foundAny = false
        for (ch in surface) {
            if (FuriganaAligner.isKanji(ch)) {
                val r = kanjiReadingLookup(ch)
                if (!r.isNullOrBlank()) {
                    sb.append(r)
                    foundAny = true
                }
            } else {
                sb.append(FuriganaAligner.katakanaToHiragana(ch.toString()))
            }
        }
        return if (foundAny) sb.toString() else null
    }
}
