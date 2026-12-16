package com.furigana.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class KanjiQuizEngineTest {

    private fun sampleEntries(): List<VocabEntry> = listOf(
        VocabEntry("学園", "がくえん", "educational institution; school; academy", 20, 1L, 2L, mastered = false),
        VocabEntry("体力", "たいりょく", "stamina; physical strength", 15, 1L, 2L, mastered = false),
        VocabEntry("集中", "しゅうちゅう", "concentration; focusing", 10, 1L, 2L, mastered = false),
        VocabEntry("桜", "さくら", "cherry tree; cherry blossom", 12, 1L, 2L, mastered = true),
        VocabEntry("無記", "むき", "", 3, 1L, 2L, mastered = false)
    )

    @Test
    fun readingQuizRespectsStatusAndGeneratesFourUniqueChoices() {
        val questions = KanjiQuizEngine.generateSession(
            allEntries = sampleEntries(),
            statusFilter = QuizStatusFilter.LEARNING,
            focus = QuizFocus.BALANCED,
            mode = QuizMode.READING,
            count = 10,
            random = Random(42)
        )
        assertEquals(4, questions.size) // 4 unmastered entries
        assertTrue(questions.none { it.entry.mastered })

        for (q in questions) {
            assertEquals(4, q.choices.size)
            assertEquals(4, q.choices.distinct().size)
            assertTrue(q.correctIndex in 0..3)
            assertEquals(q.entry.reading, q.choices[q.correctIndex])
        }
    }

    @Test
    fun meaningQuizSkipsBlankGlossEntriesAndFormatsConcisely() {
        val questions = KanjiQuizEngine.generateSession(
            allEntries = sampleEntries(),
            statusFilter = QuizStatusFilter.LEARNING,
            focus = QuizFocus.BALANCED,
            mode = QuizMode.MEANING,
            count = 10,
            random = Random(7)
        )
        // Excludes "無記" (empty english) and "桜" (mastered)
        assertEquals(3, questions.size)
        assertTrue(questions.none { it.entry.word == "無記" })
        for (q in questions) {
            assertEquals(4, q.choices.size)
            assertEquals(4, q.choices.distinct().size)
            assertEquals(KanjiQuizEngine.conciseGloss(q.entry.english), q.choices[q.correctIndex])
        }
    }

    @Test
    fun worksEvenWithSingleSavedWordUsingFallbackBank() {
        val single = listOf(
            VocabEntry("手毬", "てまり", "traditional Japanese hand ball", 5, 1L, 2L, mastered = true)
        )
        val qs = KanjiQuizEngine.generateSession(
            allEntries = single,
            statusFilter = QuizStatusFilter.MASTERED,
            focus = QuizFocus.BALANCED,
            mode = QuizMode.READING,
            count = 10,
            random = Random(99)
        )
        assertEquals(1, qs.size)
        assertEquals(4, qs[0].choices.size)
        assertEquals(4, qs[0].choices.distinct().size)
        assertEquals("てまり", qs[0].choices[qs[0].correctIndex])
    }

    @Test
    fun orthogonalStatusAndPriorityFiltersCombineCleanly() {
        val entries = listOf(
            VocabEntry("古語", "こご", "archaic word", seenCount = 2, firstSeenAt = 100L, lastSeenAt = 100L, mastered = false, quizWrongCount = 1),
            VocabEntry("定番", "ていばん", "staple; standard", seenCount = 90, firstSeenAt = 200L, lastSeenAt = 200L, mastered = false, quizWrongCount = 0),
            VocabEntry("最新", "さいしん", "latest; newest", seenCount = 1, firstSeenAt = 500L, lastSeenAt = 999L, mastered = false, quizWrongCount = 3),
            VocabEntry("既習", "きしゅう", "already learned", seenCount = 150, firstSeenAt = 500L, lastSeenAt = 1000L, mastered = true, quizWrongCount = 5)
        )

        val learningRecent = KanjiQuizEngine.generateSession(
            entries, QuizStatusFilter.LEARNING, QuizFocus.RECENT, QuizMode.READING, count = 2, random = Random(1)
        )
        assertEquals(setOf("最新", "定番"), learningRecent.map { it.entry.word }.toSet())

        val learningMostSeen = KanjiQuizEngine.generateSession(
            entries, QuizStatusFilter.LEARNING, QuizFocus.MOST_SEEN, QuizMode.READING, count = 1, random = Random(1)
        )
        assertEquals(listOf("定番"), learningMostSeen.map { it.entry.word })

        val learningMissed = KanjiQuizEngine.generateSession(
            entries, QuizStatusFilter.LEARNING, QuizFocus.MISSED, QuizMode.READING, count = 1, random = Random(1)
        )
        assertEquals(listOf("最新"), learningMissed.map { it.entry.word })

        val masteredRecent = KanjiQuizEngine.generateSession(
            entries, QuizStatusFilter.MASTERED, QuizFocus.RECENT, QuizMode.READING, count = 5, random = Random(1)
        )
        assertEquals(listOf("既習"), masteredRecent.map { it.entry.word })

        val allMissed = KanjiQuizEngine.generateSession(
            entries, QuizStatusFilter.ALL, QuizFocus.MISSED, QuizMode.READING, count = 2, random = Random(1)
        )
        assertEquals(setOf("既習", "最新"), allMissed.map { it.entry.word }.toSet())
    }

    @Test
    fun jlptFilterMixedModeAndCustomCountsWorkCleanly() {
        val entries = (1..25).map { i ->
            VocabEntry(
                word = "語$i",
                reading = "ご$i",
                english = "word meaning $i",
                seenCount = i,
                firstSeenAt = 1L,
                lastSeenAt = 2L,
                mastered = false
            )
        }
        val jlptMap = mapOf("語1" to "N5", "語2" to "N4", "語3" to "N1")

        val n5n4 = KanjiQuizEngine.filterEligibleEntries(
            entries,
            QuizStatusFilter.LEARNING,
            QuizFocus.BALANCED,
            QuizMode.READING,
            jlptFilter = setOf("N5", "N4"),
            jlptLookup = { jlptMap[it] }
        )
        assertEquals(listOf("語1", "語2"), n5n4.map { it.word })

        val other = KanjiQuizEngine.filterEligibleEntries(
            entries,
            QuizStatusFilter.LEARNING,
            QuizFocus.BALANCED,
            QuizMode.READING,
            jlptFilter = setOf("OTHER"),
            jlptLookup = { jlptMap[it] }
        )
        assertEquals(22, other.size)

        val allCount = KanjiQuizEngine.generateSession(
            entries, QuizStatusFilter.LEARNING, QuizFocus.BALANCED, QuizMode.MIXED, count = 0, random = Random(123)
        )
        assertEquals(25, allCount.size)
        val modes = allCount.map { it.questionMode }.toSet()
        assertEquals(setOf(QuizMode.READING, QuizMode.MEANING), modes)
    }

    @Test
    fun handlesLargeDatabaseAcrossAllCombinationsWithoutComparatorFailure() {
        // Exercises >= 32 entries to hit TimSort merge paths across all Status x Focus x Mode combinations
        val largeDb = (1..1_000).map { i ->
            VocabEntry(
                word = "漢字$i",
                reading = "かんじ$i",
                english = if (i % 9 == 0) "" else "meaning $i; gloss $i",
                seenCount = (i % 50) + 1,
                firstSeenAt = 1L,
                lastSeenAt = i.toLong(),
                mastered = (i % 4 == 0),
                quizWrongCount = if (i % 7 == 0) (i % 4) + 1 else 0
            )
        }

        for (seed in 0 until 5) {
            val rng = Random(seed)
            for (status in QuizStatusFilter.values()) {
                for (focus in QuizFocus.values()) {
                    for (mode in QuizMode.values()) {
                        val session = KanjiQuizEngine.generateSession(
                            allEntries = largeDb,
                            statusFilter = status,
                            focus = focus,
                            mode = mode,
                            count = 10,
                            random = rng
                        )
                        assertEquals("Expected 10 questions for status=$status focus=$focus mode=$mode seed=$seed", 10, session.size)
                        for (q in session) {
                            assertEquals(4, q.choices.size)
                            assertEquals(4, q.choices.distinct().size)
                            assertTrue(q.correctIndex in 0..3)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun excludeAnsweredRightSkipsWordsWithPositiveCorrectStreak() {
        val entries = listOf(
            VocabEntry("音", "おん", "sound", seenCount = 10, firstSeenAt = 1L, lastSeenAt = 5L, mastered = false, quizCorrectStreak = 1, quizWrongCount = 2),
            VocabEntry("張", "ちょう", "stretch", seenCount = 8, firstSeenAt = 1L, lastSeenAt = 4L, mastered = false, quizCorrectStreak = 0, quizWrongCount = 2),
            VocabEntry("緊", "きん", "tense", seenCount = 5, firstSeenAt = 1L, lastSeenAt = 3L, mastered = false, quizCorrectStreak = 0, quizWrongCount = 0)
        )

        val keptAll = KanjiQuizEngine.filterEligibleEntries(
            allEntries = entries,
            statusFilter = QuizStatusFilter.LEARNING,
            focus = QuizFocus.BALANCED,
            mode = QuizMode.READING,
            excludeAnsweredRight = false
        )
        assertEquals(setOf("音", "張", "緊"), keptAll.map { it.word }.toSet())

        val skippedRight = KanjiQuizEngine.filterEligibleEntries(
            allEntries = entries,
            statusFilter = QuizStatusFilter.LEARNING,
            focus = QuizFocus.BALANCED,
            mode = QuizMode.READING,
            excludeAnsweredRight = true
        )
        assertEquals(setOf("張", "緊"), skippedRight.map { it.word }.toSet())

        val missedAndUnresolved = KanjiQuizEngine.generateSession(
            allEntries = entries,
            statusFilter = QuizStatusFilter.LEARNING,
            focus = QuizFocus.MISSED,
            mode = QuizMode.READING,
            count = 10,
            random = Random(1),
            excludeAnsweredRight = true
        )
        assertEquals(listOf("張"), missedAndUnresolved.map { it.entry.word })
    }
}
