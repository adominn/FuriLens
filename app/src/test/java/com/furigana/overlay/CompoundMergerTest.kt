package com.furigana.overlay

import com.atilika.kuromoji.ipadic.Tokenizer
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

class CompoundMergerTest {

    companion object {
        private lateinit var tokenizer: Tokenizer
        private lateinit var dictConn: Connection

        @JvmStatic
        @BeforeClass
        fun setUpClass() {
            tokenizer = Tokenizer()
            val dbFile = File("src/main/assets/furilens_dict.db")
            dictConn = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")
        }

        @JvmStatic
        @AfterClass
        fun tearDownClass() {
            if (::dictConn.isInitialized && !dictConn.isClosed) {
                dictConn.close()
            }
        }

        private fun queryReading(table: String, keyCol: String, key: String): String? {
            return dictConn.prepareStatement("SELECT reading FROM $table WHERE $keyCol = ?").use { ps ->
                ps.setString(1, key)
                ps.executeQuery().use { rs ->
                    if (rs.next()) rs.getString(1) else null
                }
            }
        }

        private fun queryJlpt(key: String): String? {
            return dictConn.prepareStatement("SELECT level FROM jlpt WHERE word = ?").use { ps ->
                ps.setString(1, key)
                ps.executeQuery().use { rs ->
                    if (rs.next()) rs.getString(1) else null
                }
            }
        }
    }

    private fun analyzeLine(
        line: String,
        customOverrides: Map<String, String> = emptyMap()
    ): List<Pair<String, String>> {
        val raw = tokenizer.tokenize(line)
        val morphs = mutableListOf<MorphToken>()
        var cursor = 0
        for (t in raw) {
            val idx = line.indexOf(t.surface, cursor)
            if (idx >= 0) {
                cursor = idx + t.surface.length
                morphs.add(MorphToken(t.surface, t.reading, t.baseForm, idx))
            }
        }
        val merged = CompoundMerger.mergeTokens(
            tokens = morphs,
            dictReadingLookup = { queryReading("words", "word", it) },
            kanjiReadingLookup = { queryReading("kanji", "ch", it.toString()) },
            nameReadingLookup = { queryReading("names", "word", it) },
            customReadingLookup = { customOverrides[it] }
        )
        return merged.flatMap { tok ->
            FuriganaAligner.alignToken(tok.surface, tok.reading).map { it.kanji to it.reading }
        }
    }

    @Test
    fun mergesAikyoAndFixesMissingSecondKanji() {
        assertEquals(listOf("愛嬌" to "あいきょう"), analyzeLine("愛嬌"))
    }

    @Test
    fun mergesJunbiUndoIntoSingleConciseLabel() {
        assertEquals(listOf("準備運動" to "じゅんびうんどう"), analyzeLine("準備運動"))
    }

    @Test
    fun fixesTefudaGameReading() {
        val pairs = analyzeLine("スキルカードが手札にありますね")
        assertEquals(listOf("手札" to "てふだ"), pairs)
    }

    @Test
    fun mergesGakuenchoAndHatsuboshiGakuen() {
        assertEquals(listOf("学園長" to "がくえんちょう"), analyzeLine("学園長"))
        assertEquals(listOf("初星学園" to "はつぼしがくえん"), analyzeLine("初星学園"))
    }

    @Test
    fun mergesJoushoryoAndHandlesSonaeVerb() {
        val pairs1 = analyzeLine("パラメータ上昇量を2増加")
        assertEquals(listOf("上昇量" to "じょうしょうりょう", "増加" to "ぞうか"), pairs1)

        val pairs2 = analyzeLine("試験やレッスンに備えましょう。")
        assertEquals(listOf("試験" to "しけん", "備" to "そな"), pairs2)
    }

    @Test
    fun readsGakumasNamesAndCustomOverridesAndJlptTags() {
        assertEquals(listOf("月村手毬" to "つきむらてまり"), analyzeLine("月村手毬"))
        assertEquals(listOf("手毬" to "てまり"), analyzeLine("手毬"))
        assertEquals(listOf("紫雲清夏" to "しうんすみか"), analyzeLine("紫雲清夏"))
        assertEquals(listOf("花海咲季" to "はなみさき"), analyzeLine("花海咲季"))

        // Custom user override beats everything
        val custom = analyzeLine("手毬", mapOf("手毬" to "てまりちゃん"))
        assertEquals(listOf("手毬" to "てまりちゃん"), custom)

        // JLPT asset integrity
        assertEquals("N5", queryJlpt("食べる"))
        assertEquals("N3", queryJlpt("効果"))
    }

    @Test
    fun readsSmallGameUiCompoundsAndVerticalQuizWords() {
        assertEquals(listOf("開始時" to "かいしじ"), analyzeLine("ビジュアルレッスン開始時"))
        assertEquals(listOf("脆弱性" to "ぜいじゃくせい"), analyzeLine("脆弱性"))
        assertEquals(listOf("虚像" to "きょぞう"), analyzeLine("虚像"))
    }

    @Test
    fun resolvesContextSensitiveFuuHokaAndAidaReadings() {
        assertEquals(listOf("風" to "ふう"), analyzeLine("――わたしも、あんな風になりたい。"))
        assertEquals(listOf("風" to "ふう", "思" to "おも"), analyzeLine("そんな風に思う"))
        assertEquals(listOf("強" to "つよ", "風" to "かぜ", "吹" to "ふ"), analyzeLine("強い風が吹いている"))
        assertEquals(listOf("風" to "ふう"), analyzeLine("アイドル風コーデ"))

        assertEquals(
            listOf("他" to "ほか", "人" to "ひと", "同" to "おな", "駄目" to "だめ"),
            analyzeLine("他の人と同じじゃ、駄目なんです。")
        )
        assertEquals(
            listOf("他" to "ほか", "何" to "なに"),
            analyzeLine("他には何もありません。")
        )
        assertEquals(
            listOf("他人" to "たにん", "比" to "くら"),
            analyzeLine("他人と比べてしまう。")
        )
        assertEquals(listOf("少" to "すこ", "間" to "あいだ"), analyzeLine("少しの間だけ"))
    }

    @Test
    fun readingSpecificWordSensesDistinguishHomographs() {
        fun querySense(word: String, reading: String): String? {
            return dictConn.prepareStatement(
                "SELECT english FROM word_senses WHERE word = ? AND reading = ? LIMIT 1"
            ).use { ps ->
                ps.setString(1, word)
                ps.setString(2, reading)
                ps.executeQuery().use { rs ->
                    if (rs.next()) rs.getString(1) else null
                }
            }
        }

        val fuuMeaning = querySense("風", "ふう") ?: ""
        val kazeMeaning = querySense("風", "かぜ") ?: ""
        assertTrue("Expected manner/style for 風(ふう), got $fuuMeaning", fuuMeaning.contains("style"))
        assertTrue("Expected wind for 風(かぜ), got $kazeMeaning", kazeMeaning.contains("wind"))

        val hitoMeaning = querySense("人", "ひと") ?: ""
        val maeMeaning = querySense("前", "まえ") ?: ""
        val hetaMeaning = querySense("下手", "へた") ?: ""
        val hokaMeaning = querySense("他", "ほか") ?: ""
        assertTrue("Expected person for 人(ひと), got $hitoMeaning", hitoMeaning.contains("person"))
        assertTrue("Expected before/front for 前(まえ), got $maeMeaning", maeMeaning.contains("before"))
        assertTrue("Expected unskillful for 下手(へた), got $hetaMeaning", hetaMeaning.contains("unskillful"))
        assertTrue("Expected other/another for 他(ほか), got $hokaMeaning", hokaMeaning.contains("other"))
    }

    @Test
    fun repairsKuromojiCompoundChainSplitsAndAppliesFusokuRendaku() {
        assertEquals(
            listOf("実力" to "じつりょく", "不足" to "ぶそく"),
            analyzeLine("……まだまだ実力不足ですけど、")
        )
        assertEquals(
            listOf("体力" to "たいりょく", "不足" to "ぶそく", "感" to "かん"),
            analyzeLine("体力不足を感じる")
        )
        assertEquals(
            listOf("自信" to "じしん", "不足" to "ぶそく"),
            analyzeLine("自信不足です")
        )
        // Standalone 不足 keeps ふそく and known JMdict prefix compounds stay whole
        assertEquals(listOf("不足" to "ふそく"), analyzeLine("不足している"))
        assertEquals(listOf("大問題" to "だいもんだい"), analyzeLine("大問題だ"))
        assertEquals(listOf("新感覚" to "しんかんかく"), analyzeLine("新感覚ゲーム"))
        assertEquals(listOf("不可能性" to "ふかのうせい"), analyzeLine("不可能性"))
    }
}
