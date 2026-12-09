package com.furigana.overlay

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class DashboardStatsTest {

    @Test
    fun computesUniqueKanjiTodayAndWeeklySeriesAccurately() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayNoon = cal.timeInMillis
        val dayMs = 24L * 60L * 60L * 1000L
        val yesterdayNoon = todayNoon - dayMs

        val rows = listOf(
            // Seen & discovered yesterday: 2 kanji ('学', '園')
            DashboardStatRow("学園", seenCount = 5, firstSeenAt = yesterdayNoon, lastSeenAt = yesterdayNoon, mastered = false),
            // Discovered today, but '学' was already known yesterday -> only '長' is a brand-new kanji today!
            DashboardStatRow("学長", seenCount = 2, firstSeenAt = todayNoon, lastSeenAt = todayNoon, mastered = false),
            // Discovered yesterday, re-seen today: adds '桜' to today's seen unique kanji, NOT new unique kanji today
            DashboardStatRow("桜", seenCount = 3, firstSeenAt = yesterdayNoon, lastSeenAt = todayNoon, mastered = true)
        )

        val rollup = VocabDatabase.computeDashboardRollup(rows, todayNoon)
        assertEquals(3, rollup.totalWords)
        assertEquals(1, rollup.masteredWords)
        assertEquals(4, rollup.uniqueKanjiChars) // 学, 園, 長, 桜
        assertEquals(2, rollup.seenToday) // 学長, 桜
        assertEquals(1, rollup.discoveredToday) // 学長
        assertEquals(3, rollup.uniqueKanjiSeenToday) // 学, 長, 桜
        assertEquals(1, rollup.newUniqueKanjiToday) // 長 only!

        // Check 7-day buckets: index 5 = yesterday, index 6 = today
        assertEquals(1, rollup.weeklyWordsSeen[5].count) // 学園
        assertEquals(2, rollup.weeklyWordsSeen[6].count) // 学長, 桜
        assertEquals(2, rollup.weeklyUniqueKanji[5].count) // 学, 園
        assertEquals(3, rollup.weeklyUniqueKanji[6].count) // 学, 長, 桜
        assertEquals(2, rollup.weeklyNewDiscovered[5].count) // 学園, 桜
        assertEquals(1, rollup.weeklyNewDiscovered[6].count) // 学長
    }
}
