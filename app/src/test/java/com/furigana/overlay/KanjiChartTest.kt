package com.furigana.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class KanjiChartTest {

    private fun kanji(ch: String, level: String = "N5", strokes: Int = 4) = JlptKanjiInfo(
        kanji = ch,
        level = level,
        strokes = strokes,
        reading = "テスト",
        english = "test meaning"
    )

    private fun vocab(
        word: String,
        seenCount: Int = 1,
        mastered: Boolean = false
    ) = VocabEntry(
        word = word,
        reading = "よみ",
        english = "meaning",
        seenCount = seenCount,
        firstSeenAt = 1000L,
        lastSeenAt = 2000L,
        mastered = mastered
    )

    @Test
    fun buildChartItemsMarksLockedFoundAndLearnedFromCompounds() {
        val chart = listOf(
            kanji("学"),
            kanji("園"),
            kanji("山"),
            kanji("川")
        )
        val entries = listOf(
            vocab("学園", seenCount = 5, mastered = false),
            vocab("山", seenCount = 3, mastered = true),
            vocab("火山", seenCount = 4, mastered = false)
        )

        val result = KanjiChartAdapter.buildChartItems(chart, entries)
        assertEquals(4, result.size)

        // 学 unlocked via 学園 compound
        assertEquals(KanjiTileState.FOUND, result[0].state)
        assertEquals(5, result[0].totalSeenCount)
        assertEquals(listOf("学園"), result[0].matchedWords.map { it.word })

        // 園 unlocked via 学園 compound
        assertEquals(KanjiTileState.FOUND, result[1].state)
        assertEquals(5, result[1].totalSeenCount)

        // 山 learned because one matched word is mastered; total seen sums both matches
        assertEquals(KanjiTileState.LEARNED, result[2].state)
        assertEquals(7, result[2].totalSeenCount)
        assertEquals(listOf("火山", "山"), result[2].matchedWords.map { it.word })

        // 川 never encountered -> LOCKED
        assertEquals(KanjiTileState.LOCKED, result[3].state)
        assertEquals(0, result[3].totalSeenCount)
        assertEquals(0, result[3].matchedWords.size)
    }

    @Test
    fun extractPrimaryReadingTrimsMultipleReadings() {
        assertEquals("がく", KanjiChartAdapter.extractPrimaryReading("がく, まな.ぶ"))
        assertEquals("いち", KanjiChartAdapter.extractPrimaryReading("いち、ひと.つ"))
        assertEquals("", KanjiChartAdapter.extractPrimaryReading("   "))
    }
}
