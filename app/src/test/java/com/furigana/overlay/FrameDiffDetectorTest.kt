package com.furigana.overlay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameDiffDetectorTest {

    @Test
    fun identicalFramesReportNoChange() {
        val frame = ByteArray(FrameDiffDetector.FRAME_SIZE * FrameDiffDetector.FRAME_SIZE) { 100.toByte() }
        assertFalse(FrameDiffDetector.hasChange(frame, frame.copyOf()))
    }

    @Test
    fun detectsSmallDialogueBoxTextChange() {
        val size = FrameDiffDetector.FRAME_SIZE
        val prev = ByteArray(size * size) { 120.toByte() }
        val curr = prev.copyOf()

        // Modify only a single 8x8 tile in the bottom dialogue region (~1.5% of total screen)
        for (y in 48 until 56) {
            for (x in 16 until 24) {
                curr[y * size + x] = 140.toByte()
            }
        }
        assertTrue(FrameDiffDetector.hasChange(prev, curr))
    }

    @Test
    fun ignoresTinySubtleNoise() {
        val size = FrameDiffDetector.FRAME_SIZE
        val prev = ByteArray(size * size) { 100.toByte() }
        val curr = ByteArray(size * size) { i -> (if (i % 3 == 0) 101 else 100).toByte() }
        assertFalse(FrameDiffDetector.hasChange(prev, curr))
    }
}
