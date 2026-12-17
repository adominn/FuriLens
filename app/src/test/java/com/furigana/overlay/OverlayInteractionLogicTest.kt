package com.furigana.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayInteractionLogicTest {

    @Test
    fun bubbleBottomActionRoundTripsAndDefaultsToScan() {
        assertEquals(BubbleBottomAction.SCAN, BubbleBottomAction.fromKey("scan"))
        assertEquals(BubbleBottomAction.PEEK, BubbleBottomAction.fromKey("peek"))
        assertEquals(BubbleBottomAction.AUTO, BubbleBottomAction.fromKey("auto"))
        assertEquals(BubbleBottomAction.EN, BubbleBottomAction.fromKey("en"))
        assertEquals(BubbleBottomAction.REC, BubbleBottomAction.fromKey("rec"))
        assertEquals(BubbleBottomAction.NONE, BubbleBottomAction.fromKey("none"))
        assertEquals(BubbleBottomAction.SCAN, BubbleBottomAction.fromKey(null))
        assertEquals(BubbleBottomAction.SCAN, BubbleBottomAction.fromKey("unknown"))
    }

    @Test
    fun bubbleSlotPlannerDeduplicatesBottomActionAndKeepsScanReachable() {
        // Default: SCAN at bottom -> AUTO, PEEK, EN, REC in radial menu
        assertEquals(
            listOf(
                BubbleBottomAction.AUTO,
                BubbleBottomAction.PEEK,
                BubbleBottomAction.EN,
                BubbleBottomAction.REC
            ),
            BubbleSlotPlanner.resolveSatellites(
                bottomAction = BubbleBottomAction.SCAN,
                showAuto = true,
                showPeek = true,
                showEn = true,
                showFolder = true
            )
        )

        // User pins PEEK to bottom -> SCAN moves into radial menu, PEEK is not duplicated
        assertEquals(
            listOf(
                BubbleBottomAction.SCAN,
                BubbleBottomAction.AUTO,
                BubbleBottomAction.EN,
                BubbleBottomAction.REC
            ),
            BubbleSlotPlanner.resolveSatellites(
                bottomAction = BubbleBottomAction.PEEK,
                showAuto = true,
                showPeek = true,
                showEn = true,
                showFolder = true
            )
        )
        assertTrue(BubbleSlotPlanner.hasBottomButton(BubbleBottomAction.PEEK))

        // User hides bottom button (NONE) -> all 5 appear in radial menu
        assertEquals(
            listOf(
                BubbleBottomAction.SCAN,
                BubbleBottomAction.AUTO,
                BubbleBottomAction.PEEK,
                BubbleBottomAction.EN,
                BubbleBottomAction.REC
            ),
            BubbleSlotPlanner.resolveSatellites(
                bottomAction = BubbleBottomAction.NONE,
                showAuto = true,
                showPeek = true,
                showEn = true,
                showFolder = true
            )
        )
        assertFalse(BubbleSlotPlanner.hasBottomButton(BubbleBottomAction.NONE))

        // Pinning REC to bottom keeps REC on bottom even when radial switch is off, without duplicating it
        assertEquals(
            listOf(BubbleBottomAction.SCAN, BubbleBottomAction.PEEK),
            BubbleSlotPlanner.resolveSatellites(
                bottomAction = BubbleBottomAction.REC,
                showAuto = false,
                showPeek = true,
                showEn = false,
                showFolder = false
            )
        )
    }

    @Test
    fun peekHitTesterMatchesRawBoundsImmediatelyAndRespectsGenerousSlop() {
        val targets = listOf(
            PeekHitTester.Candidate(
                index = 0,
                kanjiLeft = 100f, kanjiTop = 500f, kanjiRight = 180f, kanjiBottom = 560f,
                pillLeft = 95f, pillTop = 465f, pillRight = 185f, pillBottom = 496f
            ),
            PeekHitTester.Candidate(
                index = 1,
                kanjiLeft = 220f, kanjiTop = 500f, kanjiRight = 300f, kanjiBottom = 560f
                // No pill laid out yet (simulating instant tap right after entering Peek before onDraw)
            )
        )

        // Exact hit on second kanji even before pill is laid out
        assertEquals(1, PeekHitTester.findBestTargetIndex(260f, 530f, targets, slopPx = 48f))

        // Slightly missed edge of kanji 1 within slop -> still matches kanji 1 instead of passing through
        assertEquals(1, PeekHitTester.findBestTargetIndex(335f, 540f, targets, slopPx = 48f))

        // Tapping directly on furigana pill above kanji 0 matches kanji 0
        assertEquals(0, PeekHitTester.findBestTargetIndex(140f, 475f, targets, slopPx = 48f))

        // Tapping between two overlapping slop zones picks the nearer kanji center
        assertEquals(0, PeekHitTester.findBestTargetIndex(190f, 530f, targets, slopPx = 48f))
        assertEquals(1, PeekHitTester.findBestTargetIndex(210f, 530f, targets, slopPx = 48f))

        // Far outside all kanji returns null (consumed safely by peek overlay)
        assertNull(PeekHitTester.findBestTargetIndex(900f, 1800f, targets, slopPx = 48f))
    }

    @Test
    fun scanTimingPolicyBlocksAutoScanInPeekAndRejectsStaleResults() {
        // Peek mode completely blocks automatic triggers so entering Peek never auto-scans
        assertFalse(
            ScanTimingPolicy.shouldAllowAutoTrigger(
                autoScanEnabled = true,
                pausedForOwnUi = false,
                deviceUnlocked = true,
                inspectModeEnabled = true,
                hasModalPopup = false
            )
        )
        assertTrue(
            ScanTimingPolicy.shouldAllowAutoTrigger(
                autoScanEnabled = true,
                pausedForOwnUi = false,
                deviceUnlocked = true,
                inspectModeEnabled = false,
                hasModalPopup = false
            )
        )

        // Stale translation result after user tapped/screen changed must not be committed
        assertFalse(
            ScanTimingPolicy.shouldCommitScanResult(
                isAuto = true,
                pausedForOwnUi = false,
                inspectModeEnabled = false,
                capturedEnglishMode = true,
                currentEnglishMode = true,
                capturedChangeSeq = 4L,
                currentChangeSeq = 5L
            )
        )
        // In-flight auto-scan finishing after user entered Peek must not clobber Peek overlay
        assertFalse(
            ScanTimingPolicy.shouldCommitScanResult(
                isAuto = true,
                pausedForOwnUi = false,
                inspectModeEnabled = true,
                capturedEnglishMode = false,
                currentEnglishMode = false,
                capturedChangeSeq = 4L,
                currentChangeSeq = 4L
            )
        )
        // Manual scan during Peek (e.g. Fix Reading) IS allowed to commit when sequence matches
        assertTrue(
            ScanTimingPolicy.shouldCommitScanResult(
                isAuto = false,
                pausedForOwnUi = false,
                inspectModeEnabled = true,
                capturedEnglishMode = false,
                currentEnglishMode = false,
                capturedChangeSeq = 4L,
                currentChangeSeq = 4L
            )
        )
    }

    @Test
    fun scanTimingPolicyClearsEmptyEnOverlayFastAndUsesSnappyCooldown() {
        assertTrue(ScanTimingPolicy.EN_PASSIVE_COOLDOWN_MS <= 800L)
        assertTrue(ScanTimingPolicy.EN_EVENT_DEBOUNCE_MS <= 350L)

        // Major scene cut (empty OCR + significant screen change) clears stale EN overlay immediately
        assertEquals(
            ScanTimingPolicy.EmptyEnAction.CLEAR_NOW,
            ScanTimingPolicy.decideEmptyEnAction(
                isAuto = true,
                consecutiveEmptyScans = 1,
                sceneCutDetected = true
            )
        )
        // Single empty scan without major scene cut schedules a quick recheck rather than stalling
        assertEquals(
            ScanTimingPolicy.EmptyEnAction.RECHECK_SOON,
            ScanTimingPolicy.decideEmptyEnAction(
                isAuto = true,
                consecutiveEmptyScans = 1,
                sceneCutDetected = false
            )
        )
        // Second consecutive empty scan clears immediately
        assertEquals(
            ScanTimingPolicy.EmptyEnAction.CLEAR_NOW,
            ScanTimingPolicy.decideEmptyEnAction(
                isAuto = true,
                consecutiveEmptyScans = 2,
                sceneCutDetected = false
            )
        )
    }
}
