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
}
