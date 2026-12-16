package com.furigana.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class Phase3Test {

    @Test
    fun srsSchedulerProgressesStagesAndDropsOnMiss() {
        val now = 1_700_000_000_000L

        val s1 = SrsScheduler.computeNext(currentStage = 0, correct = true, nowMs = now)
        assertEquals(0, s1.oldStage)
        assertEquals(1, s1.newStage)
        assertEquals("4h", s1.intervalLabel)
        assertEquals(now + 4L * SrsScheduler.HOUR_MS, s1.nextReviewAt)

        val s2 = SrsScheduler.computeNext(currentStage = 1, correct = true, nowMs = now)
        assertEquals(2, s2.newStage)
        assertEquals("1d", s2.intervalLabel)

        val s3 = SrsScheduler.computeNext(currentStage = 2, correct = true, nowMs = now)
        assertEquals(3, s3.newStage)
        assertEquals("3d", s3.intervalLabel)

        val s5 = SrsScheduler.computeNext(currentStage = 4, correct = true, nowMs = now)
        assertEquals(5, s5.newStage)
        assertEquals("14d", s5.intervalLabel)

        val s6 = SrsScheduler.computeNext(currentStage = 6, correct = true, nowMs = now)
        assertEquals(6, s6.newStage)
        assertEquals("30d", s6.intervalLabel)

        // Wrong answer drops stage by 1 (min 1) and reschedules in 4h
        val missFrom4 = SrsScheduler.computeNext(currentStage = 4, correct = false, nowMs = now)
        assertEquals(3, missFrom4.newStage)
        assertEquals("4h", missFrom4.intervalLabel)
        assertEquals(now + 4L * SrsScheduler.HOUR_MS, missFrom4.nextReviewAt)

        val missFrom0 = SrsScheduler.computeNext(currentStage = 0, correct = false, nowMs = now)
        assertEquals(1, missFrom0.newStage)

        // Status pill formatting
        assertNull(SrsScheduler.formatStatusPill(0, 0L, mastered = false, nowMs = now))
        assertNull(SrsScheduler.formatStatusPill(3, now - 1000L, mastered = true, nowMs = now))
        assertEquals(
            "SRS 2 · Due now",
            SrsScheduler.formatStatusPill(2, now - 5_000L, mastered = false, nowMs = now)
        )
        assertEquals(
            "SRS 3 · in 3d",
            SrsScheduler.formatStatusPill(3, now + 3L * SrsScheduler.DAY_MS + 1000L, mastered = false, nowMs = now)
        )
    }

    @Test
    fun quizEngineDueReviewsPrioritizesOverdueAndFallsBackWhenEmpty() {
        val now = 1_700_000_000_000L
        val overdueWord = VocabEntry("緊張", "きんちょう", "tension", 8, now - 10000, now - 5000, false, srsStage = 2, nextReviewAt = now - 60_000L)
        val futureWord = VocabEntry("実力", "じつりょく", "real ability", 15, now - 10000, now - 5000, false, srsStage = 3, nextReviewAt = now + 2 * SrsScheduler.DAY_MS)
        val newWord = VocabEntry("試験", "しけん", "exam", 20, now - 10000, now - 5000, false, srsStage = 0, nextReviewAt = 0L)
        val learnedWord = VocabEntry("学園", "がくえん", "academy", 30, now - 10000, now - 5000, true, srsStage = 5, nextReviewAt = now - 60_000L)

        val dueSession = KanjiQuizEngine.generateSession(
            allEntries = listOf(overdueWord, futureWord, newWord, learnedWord),
            statusFilter = QuizStatusFilter.LEARNING,
            focus = QuizFocus.DUE_REVIEWS,
            mode = QuizMode.READING,
            count = 5,
            random = Random(42),
            nowMs = now
        )
        assertEquals(1, dueSession.size)
        assertEquals("緊張", dueSession[0].entry.word)

        // When no cards are scheduled due yet, fall back to unreviewed stage-0 learning words
        val fallbackSession = KanjiQuizEngine.generateSession(
            allEntries = listOf(futureWord, newWord, learnedWord),
            statusFilter = QuizStatusFilter.LEARNING,
            focus = QuizFocus.DUE_REVIEWS,
            mode = QuizMode.READING,
            count = 5,
            random = Random(42),
            nowMs = now
        )
        assertEquals(1, fallbackSession.size)
        assertEquals("試験", fallbackSession[0].entry.word)
    }

    @Test
    fun backupManagerRoundTripsVocabSrsCustomReadingsAndHistory() {
        val snap = BackupSnapshot(
            exportedAt = 1_700_000_123_000L,
            vocab = listOf(
                BackupVocabItem(
                    word = "緊張",
                    reading = "きんちょう",
                    english = "tension; \"nervousness\"",
                    seenCount = 12,
                    firstSeenAt = 1000L,
                    lastSeenAt = 5000L,
                    mastered = false,
                    masteredAt = 0L,
                    quizCorrectStreak = 2,
                    quizWrongCount = 1,
                    srsStage = 3,
                    nextReviewAt = 999_000L,
                    exampleSentence = "かなり緊張してきました！"
                )
            ),
            customReadings = linkedMapOf("手毬" to "てまり", "初星学園" to "はつぼしがくえん"),
            quizHistory = listOf(
                QuizHistoryEntry(
                    id = 1L,
                    completedAt = 5000L,
                    pool = "Learning · Due Reviews",
                    jlptFilter = "N2",
                    mode = "Reading",
                    score = 9,
                    total = 10,
                    bestStreak = 6,
                    wordsGraduated = 2
                )
            )
        )

        val json = BackupManager.serialize(snap)
        val restored = BackupManager.deserialize(json)
        assertNotNull(restored)
        assertEquals(1, restored!!.vocab.size)
        assertEquals("緊張", restored.vocab[0].word)
        assertEquals("tension; \"nervousness\"", restored.vocab[0].english)
        assertEquals(3, restored.vocab[0].srsStage)
        assertEquals(999_000L, restored.vocab[0].nextReviewAt)
        assertEquals("かなり緊張してきました！", restored.vocab[0].exampleSentence)
        assertEquals("てまり", restored.customReadings["手毬"])
        assertEquals(1, restored.quizHistory.size)
        assertEquals(9, restored.quizHistory[0].score)
        assertNull(BackupManager.deserialize("{\"format\":\"wrong\"}"))
    }

    @Test
    fun readingPackManagerRoundTripsBuiltInGakumasPackAndMapFormat() {
        val pack = ReadingPackManager.BUILT_IN_GAKUMAS_PACK
        assertTrue(pack.entries.size >= 40)
        assertEquals("てまり", pack.entries["手毬"])
        assertEquals("はつぼしがくえん", pack.entries["初星学園"])

        val json = ReadingPackManager.serializePack(pack)
        val parsed = ReadingPackManager.parsePack(json)
        assertNotNull(parsed)
        assertEquals(pack.name, parsed!!.name)
        assertEquals(pack.entries.size, parsed.entries.size)
        assertEquals("つきむらてまり", parsed.entries["月村手毬"])

        // Also accept simple key-value map format with katakana normalized to hiragana
        val simpleJson = """{"name":"Test Pack","entries":{"手毬":"テマリ","咲季":"さき"}}"""
        val parsedSimple = ReadingPackManager.parsePack(simpleJson)
        assertNotNull(parsedSimple)
        assertEquals("てまり", parsedSimple!!.entries["手毬"])
        assertEquals("さき", parsedSimple.entries["咲季"])
    }

    @Test
    fun ankiDroidExporterFormatsHtmlFieldsAndTsvCleanly() {
        val payload = AnkiDroidExporter.buildPayload(
            word = "緊張",
            reading = "きんちょう",
            english = "tension; nervousness",
            exampleSentence = "かなり緊張してきました！",
            jlptLevel = "N2"
        )
        assertTrue(payload.frontHtml.contains("<b>緊張</b>"))
        assertTrue(payload.backHtml.contains("<b>きんちょう</b> [N2]"))
        assertEquals("FuriLens N2", payload.tags)
        assertTrue(payload.tsvLine.startsWith("緊張\tきんちょう — tension; nervousness"))
        assertTrue(payload.tsvLine.endsWith("\tFuriLens N2"))
    }

    @Test
    fun kuromojiSentenceBreakdownIdentifiesParticlesAndBaseForms() {
        val tokens = KuromojiSentenceBreakdown.analyze(
            sentence = "かなり緊張してきました！",
            glossLookup = { base, _, _ ->
                when (base) {
                    "緊張" -> "tension; nervousness"
                    "する" -> "to do"
                    else -> ""
                }
            }
        )
        assertTrue(tokens.isNotEmpty())
        val tensionTok = tokens.firstOrNull { it.surface == "緊張" }
        assertNotNull(tensionTok)
        assertEquals("きんちょう", tensionTok!!.reading)
        assertEquals("Noun", tensionTok.posLabel)
        assertEquals("tension; nervousness", tensionTok.englishGloss)

        val particleTok = tokens.firstOrNull { it.category == TokenPosCategory.PARTICLE }
        assertNotNull(particleTok)
        assertTrue(particleTok!!.grammarNote.isNotBlank())

        val detail = KuromojiSentenceBreakdown.formatDetailLine(tensionTok)
        assertTrue(detail.contains("緊張 (きんちょう)"))
        assertTrue(detail.contains("tension; nervousness"))
    }

    @Test
    fun aiGrammarClientParsesPlainAndMarkdownFencedJson() {
        val fenced = """
            ```json
            {
              "natural_en": "I'm really starting to feel nervous!",
              "nuance": "Polite, slightly vulnerable admission",
              "grammar": "〜てきました shows a feeling building up over time"
            }
            ```
        """.trimIndent()
        val parsed = AiGrammarClient.parseExplanationJson(fenced)
        assertNotNull(parsed)
        assertEquals("I'm really starting to feel nervous!", parsed!!.naturalEnglish)
        assertTrue(parsed.nuance.contains("Polite"))
        assertTrue(parsed.grammarNote.contains("〜てきました"))
        assertNull(AiGrammarClient.parseExplanationJson("not valid json"))
    }

    @Test
    fun exampleSentenceProviderPrefersMinedOverCuratedAndIgnoresBareSingleWord() {
        // Bare 1-word snippet is ignored so curated sentence wins
        val fromCurated = ExampleSentenceProvider.resolveForVocab("音", minedSentence = "音")
        assertNotNull(fromCurated)
        assertFalse(fromCurated!!.isInGameMined)
        assertEquals("音を大きくしてみてください", fromCurated.japanese)
        assertTrue(fromCurated.english.isNotBlank())

        // Meaningful in-game sentence takes priority over curated sentence
        val fromMined = ExampleSentenceProvider.resolveForVocab("音", minedSentence = "ステージの音がすごい！")
        assertNotNull(fromMined)
        assertTrue(fromMined!!.isInGameMined)
        assertEquals("ステージの音がすごい！", fromMined.japanese)

        // Compound usage fallback works for rare words not in curated bank
        val fromCompounds = ExampleSentenceProvider.resolveForVocab(
            word = "虚像",
            minedSentence = "",
            compoundFallback = { listOf(Triple("虚像世界", "きょぞうせかい", "virtual world; illusion")) }
        )
        assertNotNull(fromCompounds)
        assertTrue(fromCompounds!!.japanese.contains("虚像世界"))
    }
}
