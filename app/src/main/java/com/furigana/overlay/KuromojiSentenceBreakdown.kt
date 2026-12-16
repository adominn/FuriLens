package com.furigana.overlay

import com.atilika.kuromoji.ipadic.Token

enum class TokenPosCategory { NOUN, VERB, ADJ, PARTICLE, AUX, ADV, CONJ, OTHER }

data class SentenceTokenInfo(
    val surface: String,
    val reading: String,
    val baseForm: String,
    val posLabel: String,
    val category: TokenPosCategory,
    val grammarNote: String,
    val englishGloss: String
)

/**
 * Offline Japanese Sentence & Grammar Breakdown powered by the bundled Kuromoji IPADIC tokenizer
 * and local JMdict dictionary (Slice 3, zero API key required).
 */
object KuromojiSentenceBreakdown {

    private val PARTICLE_NOTES: Map<String, String> = mapOf(
        "は" to "Topic marker (\"as for...\")",
        "が" to "Subject marker",
        "を" to "Direct object marker",
        "に" to "Target, location, or time (\"to / at / in\")",
        "で" to "Location of action or means (\"at / by\")",
        "と" to "With / quoting particle / \"and\"",
        "の" to "Possessive / noun connector (\"of / 's\")",
        "も" to "Also / too / even",
        "へ" to "Direction (\"toward\")",
        "から" to "From / because",
        "まで" to "Until / up to",
        "より" to "Than / from (comparison)",
        "けど" to "But / though (casual)",
        "けれど" to "But / although",
        "けれども" to "But / although (polite)",
        "ので" to "Because / so (soft reason)",
        "のに" to "Even though / despite",
        "ながら" to "While doing...",
        "て" to "Connects actions / \"and then\"",
        "で" to "At / by means of / \"and\"",
        "ば" to "If... (conditional)",
        "なら" to "If it's the case that...",
        "か" to "Question marker / \"or\"",
        "ね" to "Seeking agreement (\"right?\")",
        "よ" to "Adding emphasis / informing",
        "よね" to "Confirming shared thought",
        "な" to "Emotional emphasis / prohibition",
        "わ" to "Soft feminine/emphatic ending",
        "だけ" to "Only / just",
        "しか" to "Nothing but (used with negative)",
        "ばかり" to "Only / full of / just did",
        "って" to "Casual quote / topic marker"
    )

    private val AUX_NOTES: Map<String, String> = mapOf(
        "ます" to "Polite verb ending",
        "です" to "Polite copula (\"is / am / are\")",
        "だ" to "Plain copula (\"is\")",
        "た" to "Past tense / completed",
        "ない" to "Negative (\"not\")",
        "ぬ" to "Literary negative",
        "ん" to "Casual contraction of ない / の",
        "たい" to "Desire (\"want to...\")",
        "れる" to "Passive / potential",
        "られる" to "Passive / potential / honorific",
        "せる" to "Causative (\"make / let\")",
        "させる" to "Causative (\"make / let\")",
        "う" to "Volitional (\"let's / will\")",
        "よう" to "Volitional (\"let's\") / similarity",
        "そう" to "Looks like / heard that",
        "らしい" to "Seems like / apparently",
        "べき" to "Should / ought to",
        "まい" to "Probably not / will not"
    )

    fun analyze(
        sentence: String,
        glossLookup: (baseForm: String, surface: String, reading: String) -> String = { base, surf, read ->
            OfflineDictionary.lookup(base, surf, read).english
        }
    ): List<SentenceTokenInfo> {
        val clean = sentence.trim()
        if (clean.isEmpty()) return emptyList()
        val tokens = FuriganaEngine.tokenizeSentence(clean)
        return analyzeTokens(tokens, glossLookup)
    }

    internal fun analyzeTokens(
        tokens: List<Token>,
        glossLookup: (baseForm: String, surface: String, reading: String) -> String
    ): List<SentenceTokenInfo> {
        val out = ArrayList<SentenceTokenInfo>(tokens.size)
        for (tok in tokens) {
            val surface = tok.surface ?: continue
            if (surface.isBlank()) continue
            val pos1 = tok.partOfSpeechLevel1 ?: ""
            if (pos1 == "記号") continue // skip punctuation symbols

            val rawReading = tok.reading
            val reading = if (!rawReading.isNullOrBlank() && rawReading != "*") {
                FuriganaAligner.katakanaToHiragana(rawReading)
            } else {
                FuriganaAligner.katakanaToHiragana(surface)
            }
            val rawBase = tok.baseForm
            val baseForm = if (!rawBase.isNullOrBlank() && rawBase != "*") rawBase else surface

            val (posLabel, category) = mapPos(pos1)
            val grammarNote = when (category) {
                TokenPosCategory.PARTICLE -> PARTICLE_NOTES[surface] ?: PARTICLE_NOTES[baseForm] ?: "Grammatical particle"
                TokenPosCategory.AUX -> AUX_NOTES[baseForm] ?: AUX_NOTES[surface] ?: "Auxiliary / verb conjugation"
                TokenPosCategory.CONJ -> "Conjunction"
                else -> {
                    val conj = tok.conjugationForm
                    if (!conj.isNullOrBlank() && conj != "*" && baseForm != surface) {
                        "From $baseForm"
                    } else {
                        ""
                    }
                }
            }

            val english = if (category in setOf(
                    TokenPosCategory.NOUN,
                    TokenPosCategory.VERB,
                    TokenPosCategory.ADJ,
                    TokenPosCategory.ADV
                )
            ) {
                glossLookup(baseForm, surface, reading)
            } else {
                ""
            }

            out.add(
                SentenceTokenInfo(
                    surface = surface,
                    reading = reading,
                    baseForm = baseForm,
                    posLabel = posLabel,
                    category = category,
                    grammarNote = grammarNote,
                    englishGloss = english
                )
            )
        }
        return out
    }

    fun formatDetailLine(info: SentenceTokenInfo): String {
        val header = buildString {
            append(info.surface)
            if (info.reading.isNotBlank() && info.reading != info.surface) {
                append(" (").append(info.reading).append(")")
            }
            append(" · ").append(info.posLabel)
            if (info.baseForm != info.surface && info.category != TokenPosCategory.PARTICLE) {
                append(" [base: ").append(info.baseForm).append("]")
            }
        }
        val body = when {
            info.englishGloss.isNotBlank() && info.grammarNote.isNotBlank() ->
                "${info.englishGloss} · ${info.grammarNote}"
            info.englishGloss.isNotBlank() -> info.englishGloss
            info.grammarNote.isNotBlank() -> info.grammarNote
            else -> "No extra note"
        }
        return "$header\n$body"
    }

    private fun mapPos(pos1: String): Pair<String, TokenPosCategory> = when (pos1) {
        "名詞" -> "Noun" to TokenPosCategory.NOUN
        "動詞" -> "Verb" to TokenPosCategory.VERB
        "形容詞", "形容動詞" -> "Adj" to TokenPosCategory.ADJ
        "助詞" -> "Particle" to TokenPosCategory.PARTICLE
        "助動詞" -> "Aux" to TokenPosCategory.AUX
        "副詞" -> "Adv" to TokenPosCategory.ADV
        "接続詞" -> "Conj" to TokenPosCategory.CONJ
        "感動詞" -> "Interj" to TokenPosCategory.OTHER
        "連体詞" -> "Modifier" to TokenPosCategory.ADJ
        "接頭詞" -> "Prefix" to TokenPosCategory.OTHER
        else -> "Word" to TokenPosCategory.OTHER
    }
}
