package com.furigana.overlay

/**
 * Pure-Kotlin timing, gating, and staleness policy for Auto-Scan & Full-English Cover translation.
 */
object ScanTimingPolicy {

    const val ACCESSIBILITY_EVENT_POLL_INTERVAL_MS = 500L
    const val EN_PASSIVE_COOLDOWN_MS = 700L
    const val EN_EVENT_DEBOUNCE_MS = 280L
    const val EN_OUTSIDE_TAP_DEBOUNCE_MS = 300L
    const val FURIGANA_EVENT_DEBOUNCE_MS = 180L
    const val FURIGANA_OUTSIDE_TAP_DEBOUNCE_MS = 200L
    const val PENDING_RESCAN_DELAY_MS = 150L
    const val EMPTY_EN_RECHECK_DELAY_MS = 350L

    const val EN_PASSIVE_GLOBAL_THRESHOLD = 7.5f
    const val EN_PASSIVE_TILE_THRESHOLD = 13.0f
    const val EN_CLEAN_DIFF_GLOBAL_THRESHOLD = 3.0f
    const val EN_CLEAN_DIFF_TILE_THRESHOLD = 8.0f
    const val EN_SCENE_CUT_GLOBAL_THRESHOLD = 10.0f

    enum class EmptyEnAction {
        CLEAR_NOW,
        RECHECK_SOON
    }

    /**
     * Returns whether automatic scan triggers (outside taps, window events, or periodic ticks)
     * are allowed to run. Always false in Peek mode so entering Peek never auto-scans or flickers.
     */
    fun shouldAllowAutoTrigger(
        autoScanEnabled: Boolean,
        pausedForOwnUi: Boolean,
        deviceUnlocked: Boolean,
        inspectModeEnabled: Boolean,
        hasModalPopup: Boolean
    ): Boolean =
        autoScanEnabled &&
            !pausedForOwnUi &&
            deviceUnlocked &&
            !inspectModeEnabled &&
            !hasModalPopup

    /**
     * Returns whether a completed OCR/translation result is still fresh enough to paint on screen.
     * Prevents slow network translations from overwriting a newer scene after the user already tapped,
     * and prevents in-flight auto-scans from clobbering Peek mode or a mode toggle.
     */
    fun shouldCommitScanResult(
        isAuto: Boolean,
        pausedForOwnUi: Boolean,
        inspectModeEnabled: Boolean,
        capturedEnglishMode: Boolean,
        currentEnglishMode: Boolean,
        capturedChangeSeq: Long,
        currentChangeSeq: Long
    ): Boolean {
        if (pausedForOwnUi) return false
        if (isAuto && inspectModeEnabled) return false
        if (capturedEnglishMode != currentEnglishMode) return false
        if (currentChangeSeq != capturedChangeSeq) return false
        return true
    }

    fun computeDebounceMs(
        englishMode: Boolean,
        elapsedSinceFirstMs: Long,
        isOutsideTap: Boolean
    ): Long = when {
        elapsedSinceFirstMs >= 600L -> if (englishMode) 40L else 20L
        englishMode -> if (isOutsideTap) EN_OUTSIDE_TAP_DEBOUNCE_MS else EN_EVENT_DEBOUNCE_MS
        isOutsideTap -> FURIGANA_OUTSIDE_TAP_DEBOUNCE_MS
        else -> FURIGANA_EVENT_DEBOUNCE_MS
    }

    /**
     * Decides what to do when an EN scan sees zero text while old EN cards are currently visible.
     * Major scene cuts clear immediately; minor single-frame blanks schedule a fast 350ms recheck.
     */
    fun decideEmptyEnAction(
        isAuto: Boolean,
        consecutiveEmptyScans: Int,
        sceneCutDetected: Boolean
    ): EmptyEnAction {
        if (!isAuto || sceneCutDetected || consecutiveEmptyScans >= 2) {
            return EmptyEnAction.CLEAR_NOW
        }
        return EmptyEnAction.RECHECK_SOON
    }
}
