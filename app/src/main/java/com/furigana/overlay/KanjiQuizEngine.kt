package com.furigana.overlay

import kotlin.random.Random

enum class QuizMode { READING, MEANING, MIXED }
enum class QuizStatusFilter { LEARNING, MASTERED, ALL }
enum class QuizFocus { DUE_REVIEWS, BALANCED, RECENT, MOST_SEEN, MISSED }
enum class QuizPlayStyle { NORMAL, TIME_ATTACK }

data class QuizQuestion(
    val entry: VocabEntry,
    val promptWord: String,
    val hintText: String,
    val choices: List<String>,
    val correctIndex: Int,
    val questionMode: QuizMode = QuizMode.READING
)

/**
 * Pure Kotlin quiz generator powered by the user's locally discovered kanji database.
 * Supports orthogonal status (Learning, Learned, All) + priority focus
 * (Balanced, Recent, Most Seen, Missed), JLPT level multi-filtering,
 * Reading/Meaning/Mixed modes, and custom counts / Time Attack play style.
 */
object KanjiQuizEngine {

    private val KNOWN_JLPT_LEVELS = setOf("N5", "N4", "N3", "N2", "N1")

    private val FALLBACK_READINGS = listOf(
        "がくえん", "じゅんび", "たいりょく", "しゅうちゅう", "かくとく",
        "しょうさい", "ほうしゅう", "もくひょう", "せいちょう", "きょうか",
        "けいけん", "せんたく", "しけん", "れんしゅう", "てふだ"
    )

    private val FALLBACK_MEANINGS = listOf(
        "academy", "preparation", "stamina", "concentration", "acquisition",
        "details", "reward", "target / goal", "growth", "enhancement",
        "experience", "selection", "exam / test", "practice", "hand of cards"
    )

    fun conciseGloss(english: String): String {
        val trimmed = english.trim()
        if (trimmed.isEmpty()) return ""
        val parts = trimmed.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        return when {
            parts.isEmpty() -> trimmed
            parts.size == 1 -> parts[0]
            parts[0].length <= 14 -> "${parts[0]}; ${parts[1]}"
            else -> parts[0]
        }
    }

    fun filterEligibleEntries(
        allEntries: List<VocabEntry>,
        statusFilter: QuizStatusFilter,
        focus: QuizFocus,
        mode: QuizMode,
        jlptFilter: Set<String> = emptySet(),
        jlptLookup: (String) -> String? = { null },
        excludeAnsweredRight: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): List<VocabEntry> {
        val baseEligible = allEntries.filter { entry ->
            val statusOk = when (statusFilter) {
                QuizStatusFilter.LEARNING -> !entry.mastered
                QuizStatusFilter.MASTERED -> entry.mastered
                QuizStatusFilter.ALL -> true
            }
            if (!statusOk) return@filter false

            if (excludeAnsweredRight && focus != QuizFocus.DUE_REVIEWS && entry.quizCorrectStreak > 0) {
                return@filter false
            }

            if (focus == QuizFocus.MISSED && entry.quizWrongCount <= 0) {
                return@filter false
            }

            val modeOk = when (mode) {
                QuizMode.READING -> entry.reading.isNotBlank()
                QuizMode.MEANING -> entry.english.isNotBlank()
                QuizMode.MIXED -> entry.reading.isNotBlank() || entry.english.isNotBlank()
            }
            if (!modeOk) return@filter false

            if (jlptFilter.isEmpty()) return@filter true
            val rawLvl = jlptLookup(entry.word)
            val bucket = if (rawLvl != null && rawLvl in KNOWN_JLPT_LEVELS) rawLvl else "OTHER"
            bucket in jlptFilter
        }
        if (focus != QuizFocus.DUE_REVIEWS) return baseEligible

        // Scheduled due SRS cards first; if none are due yet, gracefully include unstarted cards in the selected status pool
        val scheduledDue = baseEligible.filter { SrsScheduler.isScheduledDue(it, nowMs) }
        return if (scheduledDue.isNotEmpty()) {
            scheduledDue
        } else {
            val unstarted = baseEligible.filter { it.srsStage == 0 }
            if (unstarted.isNotEmpty()) unstarted else baseEligible
        }
    }

    fun generateSession(
        allEntries: List<VocabEntry>,
        statusFilter: QuizStatusFilter,
        focus: QuizFocus,
        mode: QuizMode,
        count: Int = 10,
        random: Random = Random.Default,
        jlptFilter: Set<String> = emptySet(),
        jlptLookup: (String) -> String? = { null },
        excludeAnsweredRight: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): List<QuizQuestion> {
        val poolEntries = filterEligibleEntries(
            allEntries = allEntries,
            statusFilter = statusFilter,
            focus = focus,
            mode = mode,
            jlptFilter = jlptFilter,
            jlptLookup = jlptLookup,
            excludeAnsweredRight = excludeAnsweredRight,
            nowMs = nowMs
        )
        if (poolEntries.isEmpty()) return emptyList()

        val targetCount = if (count <= 0) {
            poolEntries.size.coerceAtMost(100)
        } else {
            count.coerceAtLeast(1)
        }

        val ordered = when (focus) {
            QuizFocus.DUE_REVIEWS -> {
                val scheduledDue = poolEntries
                    .filter { SrsScheduler.isScheduledDue(it, nowMs) }
                    .sortedWith(compareBy<VocabEntry> { it.nextReviewAt }.thenByDescending { it.seenCount })
                if (scheduledDue.isNotEmpty()) {
                    scheduledDue.take(targetCount)
                } else {
                    poolEntries
                        .sortedWith(compareByDescending<VocabEntry> { it.seenCount }.thenByDescending { it.lastSeenAt })
                        .take(targetCount)
                }
            }
            QuizFocus.RECENT -> {
                poolEntries
                    .sortedWith(compareByDescending<VocabEntry> { it.lastSeenAt }.thenByDescending { it.seenCount })
                    .take(targetCount)
            }
            QuizFocus.MISSED -> {
                poolEntries
                    .sortedWith(compareByDescending<VocabEntry> { it.quizWrongCount }.thenByDescending { it.lastSeenAt })
                    .take(targetCount)
            }
            QuizFocus.MOST_SEEN -> {
                poolEntries
                    .sortedWith(compareByDescending<VocabEntry> { it.seenCount }.thenByDescending { it.lastSeenAt })
                    .take(targetCount)
            }
            QuizFocus.BALANCED -> {
                // Precompute random weights once before sorting so TimSort sees a stable comparator
                poolEntries
                    .map { entry -> entry to (entry.seenCount.coerceAtLeast(1) * (0.4 + random.nextDouble())) }
                    .sortedByDescending { it.second }
                    .take(targetCount)
                    .map { it.first }
            }
        }
        val selected = ordered.shuffled(random)

        val allReadingPool = allEntries
            .map { it.reading.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        val allMeaningPool = allEntries
            .map { conciseGloss(it.english) }
            .filter { it.isNotEmpty() }
            .distinct()

        return selected.map { target ->
            val cardMode = when (mode) {
                QuizMode.READING -> QuizMode.READING
                QuizMode.MEANING -> QuizMode.MEANING
                QuizMode.MIXED -> {
                    val hasR = target.reading.isNotBlank()
                    val hasM = target.english.isNotBlank()
                    when {
                        hasR && hasM -> if (random.nextBoolean()) QuizMode.READING else QuizMode.MEANING
                        hasR -> QuizMode.READING
                        else -> QuizMode.MEANING
                    }
                }
            }

            val correctAnswer = when (cardMode) {
                QuizMode.READING -> target.reading.trim()
                QuizMode.MEANING -> conciseGloss(target.english)
                QuizMode.MIXED -> target.reading.trim()
            }
            val hint = when (cardMode) {
                QuizMode.READING -> conciseGloss(target.english).ifBlank { "(No English gloss)" }
                QuizMode.MEANING -> target.reading.trim()
                QuizMode.MIXED -> ""
            }

            val distractors = pickDistractors(
                correctAnswer = correctAnswer,
                candidatePool = if (cardMode == QuizMode.READING) allReadingPool else allMeaningPool,
                fallbackPool = if (cardMode == QuizMode.READING) FALLBACK_READINGS else FALLBACK_MEANINGS,
                random = random
            )

            val options = (distractors + correctAnswer).shuffled(random)
            val correctIdx = options.indexOf(correctAnswer).coerceAtLeast(0)

            QuizQuestion(
                entry = target,
                promptWord = target.word,
                hintText = hint,
                choices = options,
                correctIndex = correctIdx,
                questionMode = cardMode
            )
        }
    }

    private fun pickDistractors(
        correctAnswer: String,
        candidatePool: List<String>,
        fallbackPool: List<String>,
        random: Random
    ): List<String> {
        val picked = LinkedHashSet<String>()
        val candidates = candidatePool
            .filter { !it.equals(correctAnswer, ignoreCase = true) }
            .shuffled(random)

        val similarLen = candidates.filter { kotlin.math.abs(it.length - correctAnswer.length) <= 3 }
        for (c in similarLen) {
            if (picked.size >= 3) break
            picked.add(c)
        }
        for (c in candidates) {
            if (picked.size >= 3) break
            picked.add(c)
        }
        for (fb in fallbackPool.shuffled(random)) {
            if (picked.size >= 3) break
            if (!fb.equals(correctAnswer, ignoreCase = true)) {
                picked.add(fb)
            }
        }
        return picked.take(3)
    }
}
