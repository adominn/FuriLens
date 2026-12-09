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
    fun readingQuizRespectsPoolAndGeneratesFourUniqueChoices() {
        val questions = KanjiQuizEngine.generateSession(
            allEntries = sampleEntries(),
            pool = QuizPool.LEARNING,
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
            pool = QuizPool.LEARNING,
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
            pool = QuizPool.MASTERED,
            mode = QuizMode.READING,
            count = 10,
            random = Random(99)
        )
        assertEquals(1, qs.size)
        assertEquals(4, qs[0].choices.size)
        assertEquals(4, qs[0].choices.distinct().size)
        assertEquals("てまり", qs[0].choices[qs[0].correctIndex])
    }
}
