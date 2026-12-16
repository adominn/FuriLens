package com.furigana.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.sql.DriverManager

class KanjiReadingsTest {

    @Test
    fun formatsMultiReadingsHidesRedundantSinglePrimaryAndTruncatesLongKun() {
        val otoKun = listOf("おと", "ね")
        val otoOn = listOf("おん", "いん")
        assertEquals(
            "On: おん、いん  ·  Kun: おと、ね",
            KanjiReadingFormatter.formatKanjiReadingsSummary(
                onReadings = otoOn,
                kunReadings = otoKun,
                primaryReading = "おと",
                showEvenIfOnlyPrimary = false
            )
        )

        // Single On-only kanji matching primary stays blank in compact mode, shows in detail mode
        assertEquals(
            "",
            KanjiReadingFormatter.formatKanjiReadingsSummary(
                onReadings = listOf("ふく"),
                kunReadings = emptyList(),
                primaryReading = "ふく",
                showEvenIfOnlyPrimary = false
            )
        )
        assertEquals(
            "On: ふく",
            KanjiReadingFormatter.formatKanjiReadingsSummary(
                onReadings = listOf("ふく"),
                kunReadings = emptyList(),
                primaryReading = "ふく",
                showEvenIfOnlyPrimary = true
            )
        )

        val longKun = listOf("い.きる", "い.かす", "い.ける", "う.まれる", "う.む", "お.う", "は.える", "なま")
        assertEquals(
            "On: せい、しょう  ·  Kun: い.きる、い.かす、い.ける、う.まれる、う.む、お.う…",
            KanjiReadingFormatter.formatKanjiReadingsSummary(
                onReadings = listOf("せい", "しょう"),
                kunReadings = longKun,
                primaryReading = "せい",
                maxKun = 6
            )
        )
    }

    @Test
    fun dictDatabaseContainsFullOnAndKunReadingsForAllKanji() {
        val dbFile = File("src/main/assets/furilens_dict.db")
        assertTrue("Expected furilens_dict.db at ${dbFile.absolutePath}", dbFile.exists())
        DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT COUNT(*) FROM kanji").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(10384, rs.getInt(1))
                }
            }

            fun fetchReadings(ch: String): Pair<List<String>, List<String>> {
                conn.prepareStatement("SELECT on_readings, kun_readings FROM kanji WHERE ch = ?").use { ps ->
                    ps.setString(1, ch)
                    ps.executeQuery().use { rs ->
                        assertTrue("Missing kanji $ch", rs.next())
                        return KanjiReadingFormatter.splitReadingList(rs.getString(1)) to
                            KanjiReadingFormatter.splitReadingList(rs.getString(2))
                    }
                }
            }

            val (otoOn, otoKun) = fetchReadings("音")
            assertTrue("Expected おん & いん in 音 On readings, got $otoOn", otoOn.containsAll(listOf("おん", "いん")))
            assertTrue("Expected おと & ね in 音 Kun readings, got $otoKun", otoKun.containsAll(listOf("おと", "ね")))

            val (chouOn, chouKun) = fetchReadings("張")
            assertTrue("Expected ちょう in 張 On readings, got $chouOn", chouOn.contains("ちょう"))
            assertTrue("Expected は.る in 張 Kun readings, got $chouKun", chouKun.contains("は.る"))

            val (kinOn, kinKun) = fetchReadings("緊")
            assertTrue("Expected きん in 緊 On readings, got $kinOn", kinOn.contains("きん"))
            assertTrue("Expected し.める in 緊 Kun readings, got $kinKun", kinKun.contains("し.める"))
        }
    }
}
