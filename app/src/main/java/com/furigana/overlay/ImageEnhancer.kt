package com.furigana.overlay

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Lightweight, allocation-conscious bitmap preprocessing for Japanese game OCR:
 * 1. Focus Scan Zone cropping (reduces pixel count by ~2x and eliminates animated HUD/3D background noise).
 * 2. Colored-header contrast boost: darkens high-saturation colored text (like Gakumas's bright
 *    orange/pink headers on white panels, e.g. 効果 / 目標) so ML Kit reads them as crisp dark glyphs.
 */
object ImageEnhancer {

    data class PreparedCapture(
        val bitmap: Bitmap,
        val ownsBitmap: Boolean,
        val offsetX: Float,
        val offsetY: Float,
        val scaleX: Float,
        val scaleY: Float
    )

    /**
     * Crops [frame] to the user's Focus Scan Zone (if enabled) and optionally boosts
     * saturated colored headers for sharper ML Kit OCR.
     */
    fun prepareForOcr(
        frame: CapturedFrame,
        useFocusZone: Boolean,
        zoneLeftFrac: Float,
        zoneTopFrac: Float,
        zoneRightFrac: Float,
        zoneBottomFrac: Float,
        boostColoredHeaders: Boolean
    ): PreparedCapture {
        val src = frame.bitmap
        val srcW = src.width
        val srcH = src.height

        var working = src
        var owns = false
        var cropOffsetScreenX = 0f
        var cropOffsetScreenY = 0f

        if (useFocusZone) {
            val l = (srcW * zoneLeftFrac).roundToInt().coerceIn(0, srcW - 1)
            val t = (srcH * zoneTopFrac).roundToInt().coerceIn(0, srcH - 1)
            val r = (srcW * zoneRightFrac).roundToInt().coerceIn(l + 1, srcW)
            val b = (srcH * zoneBottomFrac).roundToInt().coerceIn(t + 1, srcH)
            val cw = r - l
            val ch = b - t
            if (cw >= 64 && ch >= 64 && (cw < srcW || ch < srcH)) {
                working = Bitmap.createBitmap(src, l, t, cw, ch)
                owns = true
                cropOffsetScreenX = l * frame.scaleX
                cropOffsetScreenY = t * frame.scaleY
            }
        }

        if (boostColoredHeaders) {
            val boosted = applyColoredTextContrastBoost(working)
            if (owns) working.recycle()
            working = boosted
            owns = true
        }

        return PreparedCapture(
            bitmap = working,
            ownsBitmap = owns,
            offsetX = cropOffsetScreenX,
            offsetY = cropOffsetScreenY,
            scaleX = frame.scaleX,
            scaleY = frame.scaleY
        )
    }

    /**
     * Enhances high-saturation mid-bright colored glyphs (orange, amber, coral, pink, cyan, green)
     * without harming normal black-on-white or white-on-dark game text.
     *
     * Bright orange (#FF7A00) has high red + medium green + zero blue, so standard grayscale
     * turns it into pale gray that blurs into white backgrounds. Darkening high-chroma pixels
     * increases edge contrast cleanly for ML Kit's line detector and character recognizer.
     */
    fun applyColoredTextContrastBoost(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF

            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val chroma = maxC - minC

            // Target saturated colored UI text (e.g. orange/pink/blue headers) while leaving
            // neutral grays, pure white backgrounds, and dark text untouched.
            if (chroma >= 75 && maxC >= 130 && minC <= 135) {
                // Pull luminance down strongly so saturated orange/pink headers become high-contrast dark glyphs
                val nr = (r * 0.42f).toInt().coerceIn(0, 255)
                val ng = (g * 0.42f).toInt().coerceIn(0, 255)
                val nb = (b * 0.42f).toInt().coerceIn(0, 255)
                pixels[i] = (p and -0x1000000) or (nr shl 16) or (ng shl 8) or nb
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Computes the pixel Rect of the Focus Scan Zone on a screen of size (screenW x screenH).
     */
    fun focusZoneScreenRect(
        screenW: Int,
        screenH: Int,
        leftFrac: Float,
        topFrac: Float,
        rightFrac: Float,
        bottomFrac: Float
    ): Rect {
        return Rect(
            (screenW * leftFrac).roundToInt(),
            (screenH * topFrac).roundToInt(),
            (screenW * rightFrac).roundToInt(),
            (screenH * bottomFrac).roundToInt()
        )
    }
}
