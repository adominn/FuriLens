package com.furigana.overlay

import com.furigana.overlay.SimpleJson.asInt
import com.furigana.overlay.SimpleJson.asString

data class ReadingPack(
    val name: String,
    val game: String,
    val version: Int = 1,
    val entries: Map<String, String>
)

/**
 * Shareable Community Game Reading Packs (JSON import/export + curated Gakumas starter pack).
 * Entries merge directly into local `custom_readings` so character names and game jargon
 * always get accurate furigana offline.
 */
object ReadingPackManager {

    const val FORMAT_TAG = "furilens_reading_pack"

    val BUILT_IN_GAKUMAS_PACK = ReadingPack(
        name = "Gakumas Idol Starter Pack",
        game = "Gakuen iDOLM@STER",
        version = 1,
        entries = linkedMapOf(
            "花海咲季" to "はなみさき",
            "咲季" to "さき",
            "月村手毬" to "つきむらてまり",
            "手毬" to "てまり",
            "藤田ことね" to "ふじたことね",
            "有村麻央" to "ありむらまお",
            "麻央" to "まお",
            "葛城リーリヤ" to "かつらぎりーりや",
            "葛城" to "かつらぎ",
            "倉本千奈" to "くらもとちな",
            "千奈" to "ちな",
            "紫雲清夏" to "しうんすみか",
            "清夏" to "すみか",
            "篠澤広" to "しのざわひろ",
            "篠澤" to "しのざわ",
            "姫崎莉波" to "ひめさきりなみ",
            "莉波" to "りなみ",
            "花海佑芽" to "はなみうめ",
            "佑芽" to "うめ",
            "秦谷美鈴" to "はたやみすず",
            "美鈴" to "みすず",
            "十王星南" to "じゅうおうせな",
            "星南" to "せな",
            "根緒亜紗里" to "ねおあさり",
            "亜紗里" to "あさり",
            "十王邦夫" to "じゅうおうくにお",
            "初星学園" to "はつぼしがくえん",
            "初星" to "はつぼし",
            "初星課題" to "はつぼしかだい",
            "好印象" to "こういんしょう",
            "好調" to "こうちょう",
            "絶好調" to "ぜっこうちょう",
            "手札" to "てふだ",
            "親愛度" to "しんあいど",
            "活動費" to "かつどうひ",
            "名刺" to "めいし",
            "名刺編集" to "めいしへんしゅう",
            "特訓" to "とっくん",
            "才能開花" to "さいのうかいか",
            "中間試験" to "ちゅうかんしけん",
            "最終試験" to "さいしゅうしけん",
            "追い込み" to "おいこみ",
            "追込" to "おいこみ",
            "授業" to "じゅぎょう",
            "相談" to "そうだん"
        )
    )

    fun serializePack(pack: ReadingPack): String {
        val entriesList = pack.entries.entries.map { (w, r) ->
            linkedMapOf<String, Any?>("word" to w, "reading" to r)
        }
        val root = linkedMapOf<String, Any?>(
            "format" to FORMAT_TAG,
            "name" to pack.name,
            "game" to pack.game,
            "version" to pack.version,
            "entries" to entriesList
        )
        return SimpleJson.stringify(root)
    }

    @Suppress("UNCHECKED_CAST")
    fun parsePack(json: String): ReadingPack? {
        val root = SimpleJson.parseObject(json) ?: return null
        val format = root["format"].asString()
        // Accept both formal reading pack JSON and simple { "entries": { "手毬": "てまり" } } packs
        if (format.isNotEmpty() && format != FORMAT_TAG) return null

        val name = root["name"].asString("Community Pack").ifBlank { "Community Pack" }
        val game = root["game"].asString("Custom Game")
        val version = root["version"].asInt(1).coerceAtLeast(1)

        val entries = LinkedHashMap<String, String>()
        when (val rawEntries = root["entries"]) {
            is List<*> -> {
                for (item in rawEntries) {
                    val m = item as? Map<String, Any?> ?: continue
                    val w = m["word"].asString().trim()
                    val r = FuriganaAligner.katakanaToHiragana(m["reading"].asString().trim())
                    if (w.isNotEmpty() && r.isNotEmpty()) entries[w] = r
                }
            }
            is Map<*, *> -> {
                for ((k, v) in rawEntries) {
                    val w = k.toString().trim()
                    val r = FuriganaAligner.katakanaToHiragana(v.asString().trim())
                    if (w.isNotEmpty() && r.isNotEmpty()) entries[w] = r
                }
            }
        }
        if (entries.isEmpty()) return null
        return ReadingPack(name = name, game = game, version = version, entries = entries)
    }
}
