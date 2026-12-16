package com.furigana.overlay

/**
 * Lightweight 7-stage Spaced Repetition (SRS) scheduler modeled after WaniKani / Anki intervals.
 * Pure Kotlin for deterministic JVM testing and zero external dependencies.
 *
 * Stages:
 *  0 = New / Unreviewed
 *  1 = 4 hours
 *  2 = 1 day
 *  3 = 3 days
 *  4 = 7 days
 *  5 = 14 days (auto-graduation ready)
 *  6 = 30 days
 */
object SrsScheduler {

    const val MAX_STAGE = 6
    const val HOUR_MS = 60L * 60L * 1000L
    const val DAY_MS = 24L * HOUR_MS

    data class SrsUpdate(
        val oldStage: Int,
        val newStage: Int,
        val nextReviewAt: Long,
        val intervalLabel: String
    )

    fun intervalMsForStage(stage: Int): Long = when (stage.coerceIn(0, MAX_STAGE)) {
        0 -> 0L
        1 -> 4L * HOUR_MS
        2 -> 1L * DAY_MS
        3 -> 3L * DAY_MS
        4 -> 7L * DAY_MS
        5 -> 14L * DAY_MS
        else -> 30L * DAY_MS
    }

    fun intervalLabelForStage(stage: Int): String = when (stage.coerceIn(0, MAX_STAGE)) {
        0 -> "now"
        1 -> "4h"
        2 -> "1d"
        3 -> "3d"
        4 -> "7d"
        5 -> "14d"
        else -> "30d"
    }

    /**
     * Advances SRS stage on a correct recall, or steps back by 1 (min 1) with a 4h re-check on a miss.
     */
    fun computeNext(currentStage: Int, correct: Boolean, nowMs: Long = System.currentTimeMillis()): SrsUpdate {
        val old = currentStage.coerceIn(0, MAX_STAGE)
        return if (correct) {
            val next = (old + 1).coerceAtMost(MAX_STAGE)
            val delayMs = intervalMsForStage(next)
            SrsUpdate(
                oldStage = old,
                newStage = next,
                nextReviewAt = nowMs + delayMs,
                intervalLabel = intervalLabelForStage(next)
            )
        } else {
            val next = (old - 1).coerceAtLeast(1)
            val retryMs = 4L * HOUR_MS
            SrsUpdate(
                oldStage = old,
                newStage = next,
                nextReviewAt = nowMs + retryMs,
                intervalLabel = "4h"
            )
        }
    }

    /**
     * Returns true when a word has already entered SRS (stage >= 1), is not marked Learned,
     * and its scheduled review timestamp is due.
     */
    fun isScheduledDue(
        srsStage: Int,
        nextReviewAt: Long,
        mastered: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (mastered || srsStage <= 0) return false
        return nextReviewAt <= nowMs
    }

    fun isScheduledDue(entry: VocabEntry, nowMs: Long = System.currentTimeMillis()): Boolean =
        isScheduledDue(entry.srsStage, entry.nextReviewAt, entry.mastered, nowMs)

    /**
     * Formats a concise SRS badge for Library rows (returns null for unstarted or Learned words).
     */
    fun formatStatusPill(
        srsStage: Int,
        nextReviewAt: Long,
        mastered: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): String? {
        if (mastered || srsStage <= 0) return null
        val remaining = nextReviewAt - nowMs
        if (remaining <= 0L) {
            return "SRS $srsStage · Due now"
        }
        return "SRS $srsStage · in ${formatRemainingShort(remaining)}"
    }

    fun formatRemainingShort(remainingMs: Long): String {
        if (remainingMs <= 0L) return "now"
        val days = remainingMs / DAY_MS
        if (days >= 1L) return "${days}d"
        val hours = (remainingMs / HOUR_MS).coerceAtLeast(1L)
        return "${hours}h"
    }

    fun estimateMinutes(dueCount: Int): Int {
        if (dueCount <= 0) return 0
        // ~8 seconds per review card, rounded up to at least 1 min
        return ((dueCount * 8 + 59) / 60).coerceAtLeast(1)
    }
}
