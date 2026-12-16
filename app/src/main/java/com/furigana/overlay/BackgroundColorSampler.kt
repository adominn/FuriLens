package com.furigana.overlay

import android.graphics.Bitmap
import android.graphics.RectF
import kotlin.math.roundToInt

/**
 * Samples the median background RGB around a text box's perimeter on a captured
 * screen bitmap and selects a WCAG-high-contrast text ink (dark slate or white).
 */
object BackgroundColorSampler {

    const val DEFAULT_BG_COLOR: Int = 0xFF141923.toInt()
    const val DARK_TEXT_COLOR: Int = 0xFF111827.toInt()
    const val LIGHT_TEXT_COLOR: Int = 0xFFF8FAFC.toInt()

    /**
     * Pure JVM-testable median color + contrast picker from ARGB/RGB integer pixels.
     * Takes the per-channel median for flat cards, and falls back to sleek Sumi dark charcoal
     * when the 20th–80th percentile spread exceeds 38 (busy 3D character / photo background).
     */
    fun sampleFromRgbPixels(pixels: IntArray): Pair<Int, Int> {
        if (pixels.isEmpty()) return DEFAULT_BG_COLOR to LIGHT_TEXT_COLOR

        val n = pixels.size
        val reds = IntArray(n)
        val greens = IntArray(n)
        val blues = IntArray(n)
        for (i in 0 until n) {
            val px = pixels[i]
            reds[i] = (px ushr 16) and 0xFF
            greens[i] = (px ushr 8) and 0xFF
            blues[i] = px and 0xFF
        }
        reds.sort()
        greens.sort()
        blues.sort()

        if (n >= 5) {
            val p20 = n / 5
            val p80 = ((n * 4) / 5).coerceAtMost(n - 1)
            val maxSpread = maxOf(
                reds[p80] - reds[p20],
                greens[p80] - greens[p20],
                blues[p80] - blues[p20]
            )
            if (maxSpread > 38) {
                return DEFAULT_BG_COLOR to LIGHT_TEXT_COLOR
            }
        }

        val mid = n / 2
        val r = reds[mid]
        val g = greens[mid]
        val b = blues[mid]

        val opaqueBg = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        val luma = 0.2126 * r + 0.7152 * g + 0.0722 * b
        val textColor = if (luma >= 145.0) DARK_TEXT_COLOR else LIGHT_TEXT_COLOR
        return opaqueBg to textColor
    }

    /**
     * Samples 24 points just outside the perimeter of [screenBounds] on [bitmap].
     */
    fun sampleForScreenRect(
        bitmap: Bitmap,
        screenBounds: RectF,
        scaleX: Float,
        scaleY: Float
    ): Pair<Int, Int> {
        if (bitmap.isRecycled || bitmap.width <= 1 || bitmap.height <= 1) {
            return DEFAULT_BG_COLOR to LIGHT_TEXT_COLOR
        }
        val sx = if (scaleX > 0f) scaleX else 1f
        val sy = if (scaleY > 0f) scaleY else 1f
        val maxX = bitmap.width - 1
        val maxY = bitmap.height - 1

        val left = (screenBounds.left / sx).roundToInt().coerceIn(0, maxX)
        val top = (screenBounds.top / sy).roundToInt().coerceIn(0, maxY)
        val right = (screenBounds.right / sx).roundToInt().coerceIn(0, maxX)
        val bottom = (screenBounds.bottom / sy).roundToInt().coerceIn(0, maxY)

        val padX = ((right - left) * 0.08f).roundToInt().coerceIn(3, 6)
        val padY = ((bottom - top) * 0.14f).roundToInt().coerceIn(3, 6)

        val topY = (top - padY).coerceIn(0, maxY)
        val botY = (bottom + padY).coerceIn(0, maxY)
        val leftX = (left - padX).coerceIn(0, maxX)
        val rightX = (right + padX).coerceIn(0, maxX)

        val samples = IntArray(24)
        var idx = 0

        // 8 points across top ring + 8 across bottom ring
        for (i in 0 until 8) {
            val frac = (i + 0.5f) / 8f
            val x = (left + ((right - left) * frac)).roundToInt().coerceIn(0, maxX)
            samples[idx++] = bitmap.getPixel(x, topY)
            samples[idx++] = bitmap.getPixel(x, botY)
        }
        // 4 points down left ring + 4 down right ring
        for (i in 0 until 4) {
            val frac = (i + 0.5f) / 4f
            val y = (top + ((bottom - top) * frac)).roundToInt().coerceIn(0, maxY)
            samples[idx++] = bitmap.getPixel(leftX, y)
            samples[idx++] = bitmap.getPixel(rightX, y)
        }

        return sampleFromRgbPixels(samples)
    }
}
