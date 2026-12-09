package com.furigana.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FuriganaAlignerTest {

    @Test
    fun pureKanjiWordMapsEntireSpan() {
        val spans = FuriganaAligner.alignToken("学園", "ガクエン")
        assertEquals(1, spans.size)
        assertEquals(KanjiSpan(0, 2, "学園", "がくえん"), spans[0])
    }

    @Test
    fun stripsTrailingOkurigana() {
        val spans = FuriganaAligner.alignToken("食べる", "タベル")
        assertEquals(1, spans.size)
        assertEquals(KanjiSpan(0, 1, "食", "た"), spans[0])
    }

    @Test
    fun stripsLeadingAndTrailingKana() {
        val spans = FuriganaAligner.alignToken("お知らせ", "オシラセ")
        assertEquals(1, spans.size)
        assertEquals(KanjiSpan(1, 2, "知", "し"), spans[0])
    }

    @Test
    fun splitsInnerKanaCompound() {
        val spans = FuriganaAligner.alignToken("受け取る", "ウケトル")
        assertEquals(2, spans.size)
        assertEquals(KanjiSpan(0, 1, "受", "う"), spans[0])
        assertEquals(KanjiSpan(2, 3, "取", "と"), spans[1])
    }

    @Test
    fun handlesIterationMarkKanji() {
        val spans = FuriganaAligner.alignToken("人々", "ヒトビト")
        assertEquals(1, spans.size)
        assertEquals(KanjiSpan(0, 2, "人々", "ひとびと"), spans[0])
    }

    @Test
    fun ignoresPureKanaAndAscii() {
        assertTrue(FuriganaAligner.alignToken("アイドル", "アイドル").isEmpty())
        assertTrue(FuriganaAligner.alignToken("ありがとう", "アリガトウ").isEmpty())
        assertTrue(FuriganaAligner.alignToken("Gakumas", "*").isEmpty())
    }

    @Test
    fun kuromojiTokenizesGakumasDialogueAccurately() {
        val tokenizer = com.atilika.kuromoji.ipadic.Tokenizer()
        val line = "この学園には、アイドル科——"
        val spans = tokenizer.tokenize(line).flatMap {
            FuriganaAligner.alignToken(it.surface, it.reading)
        }
        val map = spans.associate { it.kanji to it.reading }
        assertEquals("がくえん", map["学園"])
        assertEquals("か", map["科"])
    }

    @Test
    fun offlineSqliteDictionaryAssetResolvesGakumasWordsAndRejectsNoiseFragments() {
        val dbFile = java.io.File("src/main/assets/furilens_dict.db")
        assertTrue("Expected furilens_dict.db asset to exist", dbFile.exists())

        java.sql.DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { conn ->
            val wordCount = conn.createStatement().use { st ->
                st.executeQuery("SELECT COUNT(*) FROM words").use { rs ->
                    rs.next(); rs.getInt(1)
                }
            }
            assertTrue("Expected > 200,000 JMdict entries, got $wordCount", wordCount > 200_000)

            fun lookupWord(w: String): Pair<String, String>? {
                return conn.prepareStatement("SELECT reading, english FROM words WHERE word = ?").use { ps ->
                    ps.setString(1, w)
                    ps.executeQuery().use { rs ->
                        if (rs.next()) rs.getString(1) to rs.getString(2) else null
                    }
                }
            }

            for (w in listOf("学園", "実り", "多い", "日々", "過ごす", "銀", "桜", "光", "呼ぶ")) {
                val entry = lookupWord(w)
                assertTrue("Missing dictionary entry for $w", entry != null && entry.second.isNotBlank())
            }
            assertEquals("おおい", lookupWord("多い")?.first)
            assertEquals("すごす", lookupWord("過ごす")?.first)

            // 1-char OCR fragments should NOT be standalone JMdict words
            assertEquals(null, lookupWord("呼"))
            assertEquals(null, lookupWord("警"))
        }
    }
}
