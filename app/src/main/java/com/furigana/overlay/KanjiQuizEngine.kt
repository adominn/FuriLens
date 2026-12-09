package com.furigana.overlay

import kotlin.random.Random

enum class QuizMode { READING, MEANING }
enum class QuizPool { LEARNING, MASTERED, ALL }

data class QuizQuestion(
    val entry: VocabEntry,
    val promptWord: String,
    val hintText: String,
    val choices: List<String>,
    val correctIndex: Int
)

/**
 * Pure Kotlin quiz generator powered by the user's locally discovered kanji database.
 * Prioritizes high-frequency in-game words so quizzes reinforce what you actually see most.
 */
object KanjiQuizEngine {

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

    fun generateSession(
        allEntries: List<VocabEntry>,
        pool: QuizPool,
        mode: QuizMode,
        count: Int = 10,
        random: Random = Random.Default
    ): List<QuizQuestion> {
        val poolEntries = allEntries.filter { entry ->
            val poolOk = when (pool) {
                QuizPool.LEARNING -> !entry.mastered
                QuizPool.MASTERED -> entry.mastered
                QuizPool.ALL -> true
            }
            val modeOk = when (mode) {
                QuizMode.READING -> entry.reading.isNotBlank()
                QuizMode.MEANING -> entry.english.isNotBlank()
            }
            poolOk && modeOk
        }
        if (poolEntries.isEmpty()) return emptyList()

        // Weighted sampling favoring higher seenCount while keeping every quiz fresh
        val selected = poolEntries
            .sortedByDescending { it.seenCount.coerceAtLeast(1) * (0.4 + random.nextDouble()) }
            .take(count.coerceAtLeast(1))
            .shuffled(random)

        val allReadingPool = allEntries
            .map { it.reading.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        val allMeaningPool = allEntries
            .map { conciseGloss(it.english) }
            .filter { it.isNotEmpty() }
            .distinct()

        return selected.map { target ->
            val correctAnswer = when (mode) {
                QuizMode.READING -> target.reading.trim()
                QuizMode.MEANING -> conciseGloss(target.english)
            }
            val hint = when (mode) {
                QuizMode.READING -> conciseGloss(target.english).ifBlank { "(No English gloss)" }
                QuizMode.MEANING -> target.reading.trim()
            }

            val distractors = pickDistractors(
                correctAnswer = correctAnswer,
                candidatePool = if (mode == QuizMode.READING) allReadingPool else allMeaningPool,
                fallbackPool = if (mode == QuizMode.READING) FALLBACK_READINGS else FALLBACK_MEANINGS,
                random = random
            )

            val options = (distractors + correctAnswer).shuffled(random)
            val correctIdx = options.indexOf(correctAnswer)

            QuizQuestion(
                entry = target,
                promptWord = target.word,
                hintText = hint,
                choices = options,
                correctIndex = correctIdx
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

        // Prefer similar length first for realistic multiple-choice challenge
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
