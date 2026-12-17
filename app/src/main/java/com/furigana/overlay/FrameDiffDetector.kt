package com.furigana.overlay

import kotlin.math.abs

/**
 * Pure Kotlin local-tile frame change detector.
 * Splits a 64x64 grayscale fingerprint into an 8x8 grid of local tiles so small UI updates
 * (like a game dialogue box changing text while 85% of the 3D scene stays static)
 * are detected immediately without waiting for a full-screen transition.
 */
object FrameDiffDetector {
    const val FRAME_SIZE = 64
    const val TILE_SIZE = 8 // 8x8 tiles of 8x8 pixels each = 64 tiles

    fun hasChange(
        prev: ByteArray?,
        curr: ByteArray,
        globalThreshold: Float = 3.5f,
        tileThreshold: Float = 9.0f
    ): Boolean {
        if (prev == null || prev.size != curr.size || curr.size != FRAME_SIZE * FRAME_SIZE) {
            return true
        }

        var totalDiff = 0L
        val tilesPerRow = FRAME_SIZE / TILE_SIZE
        val pixelsPerTile = (TILE_SIZE * TILE_SIZE).toFloat()

        for (ty in 0 until tilesPerRow) {
            val yStart = ty * TILE_SIZE
            for (tx in 0 until tilesPerRow) {
                val xStart = tx * TILE_SIZE
                var tileDiff = 0L
                for (dy in 0 until TILE_SIZE) {
                    val rowOffset = (yStart + dy) * FRAME_SIZE + xStart
                    for (dx in 0 until TILE_SIZE) {
                        val idx = rowOffset + dx
                        tileDiff += abs((prev[idx].toInt() and 0xFF) - (curr[idx].toInt() and 0xFF))
                    }
                }
                totalDiff += tileDiff
                if (tileDiff / pixelsPerTile >= tileThreshold) {
                    return true
                }
            }
        }

        return (totalDiff.toFloat() / curr.size.toFloat()) >= globalThreshold
    }

    fun measureGlobalDiff(prev: ByteArray?, curr: ByteArray): Float {
        if (prev == null || prev.size != curr.size || curr.isEmpty()) return 255f
        var totalDiff = 0L
        for (i in curr.indices) {
            totalDiff += abs((prev[i].toInt() and 0xFF) - (curr[i].toInt() and 0xFF))
        }
        return totalDiff.toFloat() / curr.size.toFloat()
    }
}
