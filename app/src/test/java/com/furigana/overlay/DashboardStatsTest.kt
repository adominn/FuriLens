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
            // Seen & discovered yesterday: 2 kanji ('学', '園'), mastered today on 2nd word -> count earliest mastered
            DashboardStatRow("学園", seenCount = 5, firstSeenAt = yesterdayNoon, lastSeenAt = yesterdayNoon, mastered = true, masteredAt = todayNoon),
            // Discovered today, '学' was already known yesterday -> only '長' is a brand-new kanji today!
            // Mastered yesterday (impossible in UI, but tests earliest masteredAt wins for '学')
            DashboardStatRow("学長", seenCount = 2, firstSeenAt = todayNoon, lastSeenAt = todayNoon, mastered = true, masteredAt = yesterdayNoon),
            // Discovered yesterday, re-seen today: adds '桜' to today's seen unique kanji, NOT new kanji today; legacy masteredAt=0 is ignored
            DashboardStatRow("桜", seenCount = 3, firstSeenAt = yesterdayNoon, lastSeenAt = todayNoon, mastered = true, masteredAt = 0L),
            // Unmastered word discovered today
            DashboardStatRow("音", seenCount = 1, firstSeenAt = todayNoon, lastSeenAt = todayNoon, mastered = false, masteredAt = 0L)
        )

        val rollup = VocabDatabase.computeDashboardRollup(rows, todayNoon)
        assertEquals(4, rollup.totalWords)
        assertEquals(3, rollup.masteredWords)
        assertEquals(5, rollup.uniqueKanjiChars) // 学, 園, 長, 桜, 音
        assertEquals(3, rollup.seenToday) // 学長, 桜, 音
        assertEquals(2, rollup.discoveredToday) // 学長, 音
        assertEquals(4, rollup.uniqueKanjiSeenToday) // 学, 長, 桜, 音
        assertEquals(2, rollup.newUniqueKanjiToday) // 長, 音 only!

        // Check 7-day buckets: index 5 = yesterday, index 6 = today
        assertEquals(1, rollup.weeklyWordsSeen[5].count) // 学園
        assertEquals(3, rollup.weeklyWordsSeen[6].count) // 学長, 桜, 音
        // Learned kanji: yesterday = {学, 長} = 2; today = {園} = 1 (学 earliest was yesterday, 桜 has masteredAt=0)
        assertEquals(2, rollup.weeklyLearnedKanji[5].count)
        assertEquals(1, rollup.weeklyLearnedKanji[6].count)
        // New kanji first discovered: yesterday = {学, 園, 桜} = 3; today = {長, 音} = 2
        assertEquals(3, rollup.weeklyNewKanji[5].count)
        assertEquals(2, rollup.weeklyNewKanji[6].count)
        assertEquals(rollup.newUniqueKanjiToday, rollup.weeklyNewKanji[6].count)
    }
}
