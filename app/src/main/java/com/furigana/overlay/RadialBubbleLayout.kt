package com.furigana.overlay

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class RadialPoint(
    val centerX: Float,
    val centerY: Float
)

data class RadialLayoutResult(
    val windowLeft: Int,
    val windowTop: Int,
    val windowWidth: Int,
    val windowHeight: Int,
    val centerLocalX: Float,
    val centerLocalY: Float,
    val satelliteLocals: List<RadialPoint>,
    val bottomScanLocal: RadialPoint? = null
)

/**
 * Pure Kotlin radial menu geometry calculator for the freely-floating FuriLens bubble.
 *
 * Computes window bounds and screen-safe local coordinates for both collapsed (circle + optional bottom SCAN pill)
 * and expanded states so:
 * 1. The center "あ/EN" button stays pinned at the exact same screen pixel (`windowLeft + centerLocalX == safeX`).
 * 2. When a persistent bottom SCAN pill is shown, it sits neatly directly beneath the circle and satellites
 *    arc around the upper/side halo so nothing collides with SCAN or screen edges.
 */
object RadialBubbleLayout {

    fun compute(
        anchorCenterX: Float,
        anchorCenterY: Float,
        screenW: Int,
        screenH: Int,
        topInsetPx: Int,
        centerDiameterPx: Float,
        orbitRadiusPx: Float,
        satWidthPx: Float,
        satHeightPx: Float,
        satelliteCount: Int,
        expanded: Boolean,
        marginPx: Float,
        shadowPadPx: Float = 8f,
        bottomScanWidthPx: Float = 0f,
        bottomScanHeightPx: Float = 0f,
        bottomScanGapPx: Float = 0f
    ): RadialLayoutResult {
        val centerR = centerDiameterPx * 0.5f
        val hasBottomScan = bottomScanWidthPx > 0f && bottomScanHeightPx > 0f
        val halfFootprintX = max(centerR, if (hasBottomScan) bottomScanWidthPx * 0.5f else 0f)
        val bottomExtra = if (hasBottomScan) bottomScanGapPx + bottomScanHeightPx else 0f

        val minAnchorX = halfFootprintX + 2f
        val maxAnchorX = max(minAnchorX, screenW.toFloat() - halfFootprintX - 2f)
        val minAnchorY = topInsetPx.toFloat() + centerR + 2f
        val maxAnchorY = max(minAnchorY, screenH.toFloat() - centerR - bottomExtra - 2f)

        val safeX = anchorCenterX.coerceIn(minAnchorX, maxAnchorX)
        val safeY = anchorCenterY.coerceIn(minAnchorY, maxAnchorY)

        val bottomScanScreen = if (hasBottomScan) {
            RadialPoint(
                centerX = safeX,
                centerY = safeY + centerR + bottomScanGapPx + bottomScanHeightPx * 0.5f
            )
        } else null

        if (!expanded || satelliteCount <= 0) {
            var minX = safeX - centerR - shadowPadPx
            var maxX = safeX + centerR + shadowPadPx
            var minY = safeY - centerR - shadowPadPx
            var maxY = safeY + centerR + shadowPadPx

            if (bottomScanScreen != null) {
                minX = min(minX, bottomScanScreen.centerX - bottomScanWidthPx * 0.5f - shadowPadPx)
                maxX = max(maxX, bottomScanScreen.centerX + bottomScanWidthPx * 0.5f + shadowPadPx)
                maxY = max(maxY, bottomScanScreen.centerY + bottomScanHeightPx * 0.5f + shadowPadPx)
            }

            val winLeft = floor(minX.toDouble()).toInt().coerceAtLeast(0)
            val winTop = floor(minY.toDouble()).toInt().coerceAtLeast(0)
            val winRight = ceil(maxX.toDouble()).toInt().coerceAtMost(screenW)
            val winBottom = ceil(maxY.toDouble()).toInt().coerceAtMost(screenH)
            val winW = (winRight - winLeft).coerceAtLeast(ceil(centerDiameterPx.toDouble()).toInt())
            val winH = (winBottom - winTop).coerceAtLeast(ceil((centerDiameterPx + bottomExtra).toDouble()).toInt())

            return RadialLayoutResult(
                windowLeft = winLeft,
                windowTop = winTop,
                windowWidth = winW,
                windowHeight = winH,
                centerLocalX = safeX - winLeft,
                centerLocalY = safeY - winTop,
                satelliteLocals = emptyList(),
                bottomScanLocal = bottomScanScreen?.let {
                    RadialPoint(it.centerX - winLeft, it.centerY - winTop)
                }
            )
        }

        val reqX = orbitRadiusPx + satWidthPx * 0.5f + marginPx
        val reqY = orbitRadiusPx + satHeightPx * 0.5f + marginPx

        val nearLeft = safeX < reqX
        val nearRight = (screenW - safeX) < reqX
        val nearTop = (safeY - topInsetPx) < reqY
        val nearBottom = (screenH - safeY - bottomExtra) < reqY

        val anglesDeg = selectAnglesDeg(
            count = satelliteCount,
            nearLeft = nearLeft,
            nearRight = nearRight,
            nearTop = nearTop,
            nearBottom = nearBottom,
            hasBottomScan = hasBottomScan
        )
        val isCornerArc = (nearLeft || nearRight) && (nearTop || nearBottom)
        val effectiveRadius = when {
            satelliteCount >= 5 -> orbitRadiusPx * 1.38f
            isCornerArc && satelliteCount >= 3 -> orbitRadiusPx * 1.34f
            hasBottomScan && nearTop && satelliteCount >= 3 -> orbitRadiusPx * 1.34f
            satelliteCount >= 4 -> orbitRadiusPx * 1.24f
            (nearLeft || nearRight || nearTop || nearBottom) && satelliteCount >= 3 -> orbitRadiusPx * 1.12f
            else -> orbitRadiusPx
        }

        val minSatCx = marginPx + satWidthPx * 0.5f
        val maxSatCx = max(minSatCx, screenW.toFloat() - marginPx - satWidthPx * 0.5f)
        val minSatCy = topInsetPx.toFloat() + marginPx + satHeightPx * 0.5f
        val maxSatCy = max(minSatCy, screenH.toFloat() - marginPx - satHeightPx * 0.5f)

        val satHalfW = satWidthPx * 0.5f
        val satHalfH = satHeightPx * 0.5f
        val gapFromBottomScan = 6f
        val satScreenCenters = anglesDeg.map { deg ->
            val rad = Math.toRadians(deg.toDouble())
            var cx = (safeX + (effectiveRadius * cos(rad)).toFloat()).coerceIn(minSatCx, maxSatCx)
            var cy = (safeY + (effectiveRadius * sin(rad)).toFloat()).coerceIn(minSatCy, maxSatCy)
            if (bottomScanScreen != null) {
                val bx1 = bottomScanScreen.centerX - bottomScanWidthPx * 0.5f - gapFromBottomScan
                val bx2 = bottomScanScreen.centerX + bottomScanWidthPx * 0.5f + gapFromBottomScan
                val by1 = bottomScanScreen.centerY - bottomScanHeightPx * 0.5f - gapFromBottomScan
                val by2 = bottomScanScreen.centerY + bottomScanHeightPx * 0.5f + gapFromBottomScan
                if ((cx - satHalfW < bx2) && (cx + satHalfW > bx1) && (cy - satHalfH < by2) && (cy + satHalfH > by1)) {
                    val targetX = if (cx <= bottomScanScreen.centerX) bx1 - satHalfW else bx2 + satHalfW
                    if (targetX in minSatCx..maxSatCx) {
                        cx = targetX
                    } else {
                        cy = if (by2 + satHalfH <= maxSatCy) {
                            by2 + satHalfH
                        } else {
                            (by1 - satHalfH).coerceAtLeast(minSatCy)
                        }
                    }
                }
            }
            RadialPoint(centerX = cx, centerY = cy)
        }

        var minX = safeX - centerR - shadowPadPx
        var maxX = safeX + centerR + shadowPadPx
        var minY = safeY - centerR - shadowPadPx
        var maxY = safeY + centerR + shadowPadPx

        if (bottomScanScreen != null) {
            minX = min(minX, bottomScanScreen.centerX - bottomScanWidthPx * 0.5f - shadowPadPx)
            maxX = max(maxX, bottomScanScreen.centerX + bottomScanWidthPx * 0.5f + shadowPadPx)
            maxY = max(maxY, bottomScanScreen.centerY + bottomScanHeightPx * 0.5f + shadowPadPx)
        }

        for (sat in satScreenCenters) {
            minX = min(minX, sat.centerX - satHalfW - shadowPadPx)
            maxX = max(maxX, sat.centerX + satHalfW + shadowPadPx)
            minY = min(minY, sat.centerY - satHalfH - shadowPadPx)
            maxY = max(maxY, sat.centerY + satHalfH + shadowPadPx)
        }

        val winLeft = floor(minX.toDouble()).toInt().coerceAtLeast(0)
        val winTop = floor(minY.toDouble()).toInt().coerceAtLeast(0)
        val winRight = ceil(maxX.toDouble()).toInt().coerceAtMost(screenW)
        val winBottom = ceil(maxY.toDouble()).toInt().coerceAtMost(screenH)
        val winW = (winRight - winLeft).coerceAtLeast(ceil(centerDiameterPx.toDouble()).toInt())
        val winH = (winBottom - winTop).coerceAtLeast(ceil((centerDiameterPx + bottomExtra).toDouble()).toInt())

        return RadialLayoutResult(
            windowLeft = winLeft,
            windowTop = winTop,
            windowWidth = winW,
            windowHeight = winH,
            centerLocalX = safeX - winLeft,
            centerLocalY = safeY - winTop,
            satelliteLocals = satScreenCenters.map { sat ->
                RadialPoint(sat.centerX - winLeft, sat.centerY - winTop)
            },
            bottomScanLocal = bottomScanScreen?.let {
                RadialPoint(it.centerX - winLeft, it.centerY - winTop)
            }
        )
    }

    private fun selectAnglesDeg(
        count: Int,
        nearLeft: Boolean,
        nearRight: Boolean,
        nearTop: Boolean,
        nearBottom: Boolean,
        hasBottomScan: Boolean
    ): List<Float> {
        if (hasBottomScan) {
            if (!nearLeft && !nearRight && !nearTop && !nearBottom) {
                return when (count) {
                    1 -> listOf(-90f)
                    2 -> listOf(-135f, -45f)
                    3 -> listOf(-150f, -90f, -30f)
                    4 -> listOf(-168f, -120f, -60f, -12f)
                    else -> distributeSweep(count, -172f, -8f)
                }
            }
            if (nearTop && !nearLeft && !nearRight) {
                return when (count) {
                    1 -> listOf(0f)
                    2 -> listOf(180f, 0f)
                    3 -> listOf(180f, 146f, 0f)
                    4 -> listOf(180f, 146f, 34f, 0f)
                    else -> distributeSweep(count, 180f, 0f)
                }
            }
            val sweep: Pair<Float, Float> = when {
                nearLeft && nearTop -> -6f to 44f
                nearRight && nearTop -> 136f to 186f
                nearLeft && nearBottom -> -90f to -14f
                nearRight && nearBottom -> 194f to 270f
                nearLeft && !nearRight -> -74f to 26f
                nearRight && !nearLeft -> 154f to 254f
                else -> -162f to -18f
            }
            return distributeSweep(count, sweep.first, sweep.second)
        }

        val sweep: Pair<Float, Float>? = when {
            nearLeft && nearTop -> -4f to 96f
            nearRight && nearTop -> 84f to 184f
            nearLeft && nearBottom -> -96f to 4f
            nearRight && nearBottom -> 176f to 276f
            nearLeft && !nearRight -> -74f to 74f
            nearRight && !nearLeft -> 106f to 254f
            nearTop && !nearBottom -> 16f to 164f
            nearBottom && !nearTop -> -164f to -16f
            else -> null
        }

        if (sweep == null) {
            return when (count) {
                1 -> listOf(-90f)
                2 -> listOf(-135f, -45f)
                3 -> listOf(-135f, -45f, 90f)
                4 -> listOf(-135f, -45f, 45f, 135f)
                else -> listOf(-162f, -114f, -66f, -18f, 90f).take(count)
            }
        }
        return distributeSweep(count, sweep.first, sweep.second)
    }

    private fun distributeSweep(count: Int, startDeg: Float, endDeg: Float): List<Float> {
        if (count == 1) return listOf((startDeg + endDeg) * 0.5f)
        val step = (endDeg - startDeg) / (count - 1).toFloat()
        return List(count) { idx -> startDeg + step * idx }
    }
}
