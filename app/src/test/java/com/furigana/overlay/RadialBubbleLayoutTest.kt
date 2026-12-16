package com.furigana.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadialBubbleLayoutTest {

    private val screenW = 1440
    private val screenH = 3088
    private val topInset = 120
    private val centerD = 168f
    private val orbitR = 196f
    private val satW = 182f
    private val satH = 105f
    private val margin = 28f

    @Test
    fun middleOfScreenSurroundsCenterOnAllSidesWithZeroAnchorJump() {
        val anchorX = 720f
        val anchorY = 1500f

        val collapsed = RadialBubbleLayout.compute(
            anchorCenterX = anchorX,
            anchorCenterY = anchorY,
            screenW = screenW,
            screenH = screenH,
            topInsetPx = topInset,
            centerDiameterPx = centerD,
            orbitRadiusPx = orbitR,
            satWidthPx = satW,
            satHeightPx = satH,
            satelliteCount = 4,
            expanded = false,
            marginPx = margin
        )
        assertEquals(anchorX, collapsed.windowLeft + collapsed.centerLocalX, 0.5f)
        assertEquals(anchorY, collapsed.windowTop + collapsed.centerLocalY, 0.5f)

        val expanded = RadialBubbleLayout.compute(
            anchorCenterX = anchorX,
            anchorCenterY = anchorY,
            screenW = screenW,
            screenH = screenH,
            topInsetPx = topInset,
            centerDiameterPx = centerD,
            orbitRadiusPx = orbitR,
            satWidthPx = satW,
            satHeightPx = satH,
            satelliteCount = 4,
            expanded = true,
            marginPx = margin
        )
        assertEquals(4, expanded.satelliteLocals.size)
        // Center stays pinned to exact same screen coordinate
        assertEquals(anchorX, expanded.windowLeft + expanded.centerLocalX, 0.5f)
        assertEquals(anchorY, expanded.windowTop + expanded.centerLocalY, 0.5f)

        // Satellites surround center: both left and right of center, above and below center
        val screenPts = expanded.satelliteLocals.map {
            RadialPoint(expanded.windowLeft + it.centerX, expanded.windowTop + it.centerY)
        }
        assertTrue(screenPts.any { it.centerX < anchorX - 60f })
        assertTrue(screenPts.any { it.centerX > anchorX + 60f })
        assertTrue(screenPts.any { it.centerY < anchorY - 60f })
        assertTrue(screenPts.any { it.centerY > anchorY + 60f })
    }

    @Test
    fun leftWallShiftsAllSatellitesRightwardAndInsideSafeBounds() {
        val anchorX = 90f
        val anchorY = 1400f
        val res = RadialBubbleLayout.compute(
            anchorCenterX = anchorX,
            anchorCenterY = anchorY,
            screenW = screenW,
            screenH = screenH,
            topInsetPx = topInset,
            centerDiameterPx = centerD,
            orbitRadiusPx = orbitR,
            satWidthPx = satW,
            satHeightPx = satH,
            satelliteCount = 4,
            expanded = true,
            marginPx = margin
        )
        assertEquals(4, res.satelliteLocals.size)
        for (sat in res.satelliteLocals) {
            val sx = res.windowLeft + sat.centerX
            val sy = res.windowTop + sat.centerY
            assertTrue("Satellite clipped left wall: left=${sx - satW / 2f}", sx - satW / 2f >= margin - 0.5f)
            assertTrue("Satellite did not fan right of left wall anchor: sx=$sx", sx >= anchorX)
            assertTrue(sy - satH / 2f >= topInset + margin - 0.5f)
            assertTrue(sy + satH / 2f <= screenH - margin + 0.5f)
        }
    }

    @Test
    fun rightWallShiftsAllSatellitesLeftwardAndInsideSafeBounds() {
        val anchorX = 1350f
        val anchorY = 1400f
        val res = RadialBubbleLayout.compute(
            anchorCenterX = anchorX,
            anchorCenterY = anchorY,
            screenW = screenW,
            screenH = screenH,
            topInsetPx = topInset,
            centerDiameterPx = centerD,
            orbitRadiusPx = orbitR,
            satWidthPx = satW,
            satHeightPx = satH,
            satelliteCount = 4,
            expanded = true,
            marginPx = margin
        )
        assertEquals(4, res.satelliteLocals.size)
        assertEquals(anchorX, res.windowLeft + res.centerLocalX, 0.5f)
        for (sat in res.satelliteLocals) {
            val sx = res.windowLeft + sat.centerX
            val sy = res.windowTop + sat.centerY
            assertTrue("Satellite clipped right wall: right=${sx + satW / 2f}", sx + satW / 2f <= screenW - margin + 0.5f)
            assertTrue("Satellite did not fan left of right wall anchor: sx=$sx", sx <= anchorX)
            assertTrue(sy - satH / 2f >= topInset + margin - 0.5f)
        }
    }

    @Test
    fun topLeftAndBottomRightCornersKeepEveryPillInsideScreen() {
        val corners = listOf(
            90f to (topInset + 90f),
            (screenW - 90f) to (screenH - 90f)
        )
        for ((ax, ay) in corners) {
            val res = RadialBubbleLayout.compute(
                anchorCenterX = ax,
                anchorCenterY = ay,
                screenW = screenW,
                screenH = screenH,
                topInsetPx = topInset,
                centerDiameterPx = centerD,
                orbitRadiusPx = orbitR,
                satWidthPx = satW,
                satHeightPx = satH,
                satelliteCount = 4,
                expanded = true,
                marginPx = margin
            )
            assertEquals(4, res.satelliteLocals.size)
            assertEquals(ax, res.windowLeft + res.centerLocalX, 0.5f)
            assertEquals(ay, res.windowTop + res.centerLocalY, 0.5f)
            for (sat in res.satelliteLocals) {
                val sx = res.windowLeft + sat.centerX
                val sy = res.windowTop + sat.centerY
                assertTrue(sx - satW / 2f >= margin - 0.5f)
                assertTrue(sx + satW / 2f <= screenW - margin + 0.5f)
                assertTrue(sy - satH / 2f >= topInset + margin - 0.5f)
                assertTrue(sy + satH / 2f <= screenH - margin + 0.5f)
            }
        }
    }

    @Test
    fun bottomScanPillStaysBelowAnchorAndNeverCollidesWithSatellites() {
        val bsW = 125f
        val bsH = 55f
        val bsGap = 8f

        val collapsed = RadialBubbleLayout.compute(
            anchorCenterX = 720f,
            anchorCenterY = 1500f,
            screenW = screenW,
            screenH = screenH,
            topInsetPx = topInset,
            centerDiameterPx = 130f,
            orbitRadiusPx = 140f,
            satWidthPx = 134f,
            satHeightPx = 71f,
            satelliteCount = 3,
            expanded = false,
            marginPx = 24f,
            bottomScanWidthPx = bsW,
            bottomScanHeightPx = bsH,
            bottomScanGapPx = bsGap
        )
        val bScanCollapsed = collapsed.bottomScanLocal!!
        assertEquals(720f, collapsed.windowLeft + collapsed.centerLocalX, 0.5f)
        assertEquals(1500f, collapsed.windowTop + collapsed.centerLocalY, 0.5f)
        assertTrue(bScanCollapsed.centerY > collapsed.centerLocalY + 65f)

        val positions = listOf(
            720f to 1500f,                 // middle
            85f to 1400f,                  // left wall
            (screenW - 85f) to 1400f,      // right wall
            720f to (topInset + 85f)       // top wall
        )
        for ((ax, ay) in positions) {
            val res = RadialBubbleLayout.compute(
                anchorCenterX = ax,
                anchorCenterY = ay,
                screenW = screenW,
                screenH = screenH,
                topInsetPx = topInset,
                centerDiameterPx = 130f,
                orbitRadiusPx = 140f,
                satWidthPx = 134f,
                satHeightPx = 71f,
                satelliteCount = 3,
                expanded = true,
                marginPx = 24f,
                bottomScanWidthPx = bsW,
                bottomScanHeightPx = bsH,
                bottomScanGapPx = bsGap
            )
            assertEquals(3, res.satelliteLocals.size)
            val bLoc = res.bottomScanLocal!!
            val bx1 = bLoc.centerX - bsW / 2f
            val bx2 = bLoc.centerX + bsW / 2f
            val by1 = bLoc.centerY - bsH / 2f
            val by2 = bLoc.centerY + bsH / 2f

            for (sat in res.satelliteLocals) {
                val sx = res.windowLeft + sat.centerX
                val sy = res.windowTop + sat.centerY
                assertTrue(sx - 67f >= 23.5f)
                assertTrue(sx + 67f <= screenW - 23.5f)
                assertTrue(sy - 35.5f >= topInset + 23.5f)
                assertTrue(sy + 35.5f <= screenH - 23.5f)

                val overlapsBottomScan = (sat.centerX - 67f < bx2) &&
                    (sat.centerX + 67f > bx1) &&
                    (sat.centerY - 35.5f < by2) &&
                    (sat.centerY + 35.5f > by1)
                assertTrue("Satellite overlapped bottom SCAN at ($ax, $ay)", !overlapsBottomScan)
            }
        }
    }

    @Test
    fun fourSatellitesWithBottomScanHaveCleanSeparationAndZeroClipping() {
        // Real density=3f, scale=0.85f dimensions matching FloatingBubbleView
        val d = 3f
        val s = 0.85f
        val cD = 44f * s * d
        val oR = 47f * s * d
        val sW = 45f * s * d
        val sH = 24f * s * d
        val bsW = 42f * s * d
        val bsH = 18.5f * s * d
        val bsGap = 2.5f * s * d
        val m = 8f * d

        // Center placement: check zero pairwise overlap between AUTO, PEEK, EN, REC
        val centerRes = RadialBubbleLayout.compute(
            anchorCenterX = 720f,
            anchorCenterY = 1500f,
            screenW = screenW,
            screenH = screenH,
            topInsetPx = topInset,
            centerDiameterPx = cD,
            orbitRadiusPx = oR,
            satWidthPx = sW,
            satHeightPx = sH,
            satelliteCount = 4,
            expanded = true,
            marginPx = m,
            bottomScanWidthPx = bsW,
            bottomScanHeightPx = bsH,
            bottomScanGapPx = bsGap
        )
        assertEquals(4, centerRes.satelliteLocals.size)
        for (i in 0 until centerRes.satelliteLocals.size) {
            for (j in i + 1 until centerRes.satelliteLocals.size) {
                val a = centerRes.satelliteLocals[i]
                val b = centerRes.satelliteLocals[j]
                val overlaps = (a.centerX - sW / 2f < b.centerX + sW / 2f) &&
                    (a.centerX + sW / 2f > b.centerX - sW / 2f) &&
                    (a.centerY - sH / 2f < b.centerY + sH / 2f) &&
                    (a.centerY + sH / 2f > b.centerY - sH / 2f)
                assertTrue("Satellites $i and $j overlapped in 4-pill arc", !overlaps)
            }
        }

        // All edges and corners stay inside bounds and never collide with bottom SCAN
        val positions = listOf(
            720f to 1500f,
            80f to 1500f,
            (screenW - 80f) to 1500f,
            720f to (topInset + 80f),
            720f to (screenH - 160f),
            80f to (topInset + 80f),
            (screenW - 80f) to (topInset + 80f),
            80f to (screenH - 160f),
            (screenW - 80f) to (screenH - 160f)
        )
        for ((ax, ay) in positions) {
            val res = RadialBubbleLayout.compute(
                anchorCenterX = ax,
                anchorCenterY = ay,
                screenW = screenW,
                screenH = screenH,
                topInsetPx = topInset,
                centerDiameterPx = cD,
                orbitRadiusPx = oR,
                satWidthPx = sW,
                satHeightPx = sH,
                satelliteCount = 4,
                expanded = true,
                marginPx = m,
                bottomScanWidthPx = bsW,
                bottomScanHeightPx = bsH,
                bottomScanGapPx = bsGap
            )
            assertEquals(4, res.satelliteLocals.size)
            val bLoc = res.bottomScanLocal!!
            val bx1 = bLoc.centerX - bsW / 2f
            val bx2 = bLoc.centerX + bsW / 2f
            val by1 = bLoc.centerY - bsH / 2f
            val by2 = bLoc.centerY + bsH / 2f
            for (sat in res.satelliteLocals) {
                val sx = res.windowLeft + sat.centerX
                val sy = res.windowTop + sat.centerY
                assertTrue("4-sat clipped left at ($ax,$ay)", sx - sW / 2f >= m - 0.5f)
                assertTrue("4-sat clipped right at ($ax,$ay)", sx + sW / 2f <= screenW - m + 0.5f)
                assertTrue("4-sat clipped top at ($ax,$ay)", sy - sH / 2f >= topInset + m - 0.5f)
                assertTrue("4-sat clipped bottom at ($ax,$ay)", sy + sH / 2f <= screenH - m + 0.5f)
                val overlapsScan = (sat.centerX - sW / 2f < bx2) &&
                    (sat.centerX + sW / 2f > bx1) &&
                    (sat.centerY - sH / 2f < by2) &&
                    (sat.centerY + sH / 2f > by1)
                assertTrue("4-sat overlapped bottom SCAN at ($ax,$ay)", !overlapsScan)
            }
        }
    }

    @Test
    fun fiveSatellitesWithoutBottomScanStayInsideBoundsAcrossEdgesAndCorners() {
        val positions = listOf(
            720f to 1500f,
            90f to 1500f,
            (screenW - 90f) to 1500f,
            720f to (topInset + 90f),
            720f to (screenH - 90f),
            90f to (topInset + 90f),
            (screenW - 90f) to (topInset + 90f),
            90f to (screenH - 90f),
            (screenW - 90f) to (screenH - 90f)
        )
        for ((ax, ay) in positions) {
            val res = RadialBubbleLayout.compute(
                anchorCenterX = ax,
                anchorCenterY = ay,
                screenW = screenW,
                screenH = screenH,
                topInsetPx = topInset,
                centerDiameterPx = centerD,
                orbitRadiusPx = orbitR,
                satWidthPx = satW,
                satHeightPx = satH,
                satelliteCount = 5,
                expanded = true,
                marginPx = margin
            )
            assertEquals(5, res.satelliteLocals.size)
            for (sat in res.satelliteLocals) {
                val sx = res.windowLeft + sat.centerX
                val sy = res.windowTop + sat.centerY
                assertTrue("5-sat clipped left at ($ax,$ay)", sx - satW / 2f >= margin - 0.5f)
                assertTrue("5-sat clipped right at ($ax,$ay)", sx + satW / 2f <= screenW - margin + 0.5f)
                assertTrue("5-sat clipped top at ($ax,$ay)", sy - satH / 2f >= topInset + margin - 0.5f)
                assertTrue("5-sat clipped bottom at ($ax,$ay)", sy + satH / 2f <= screenH - margin + 0.5f)
            }
        }
    }
}
