package com.furigana.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * Full-screen, touch-through transparent Canvas view that renders concise, zero-cover
 * hiragana furigana above (or below on bottom dialogue lines) detected kanji.
 *
 * Key optimizations:
 * - Tight inter-line gaps (e.g. middle line of a 3-line tutorial box) automatically switch
 *   to slim outlined text (no dark pill box) hard-clamped strictly inside the gap so
 *   adjacent lines are NEVER covered.
 * - Horizontal ruby squeeze (textScaleX down to 0.78f) keeps longer readings compact over
 *   their kanji like native Japanese typography.
 * - Consistent per-line side selection keeps all words on the same line aligned cleanly.
 */
class FuriganaOverlayView(context: Context) : View(context) {

    private var items: List<FuriganaItem> = emptyList()
    private var translatedBlocks: List<TranslatedBlock> = emptyList()
    private var fontScale: Float = OverlayPrefs.getFontScale(context)
    private var usePillBackdrop: Boolean = OverlayPrefs.isPillBackgroundEnabled(context)
    private var inspectMode: Boolean = false
    private var focusZoneEnabled: Boolean = OverlayPrefs.isFocusZoneEnabled(context)
    private var focusZoneFractions: FloatArray = OverlayPrefs.getFocusZoneFractions(context)

    var onItemTapped: ((FuriganaItem, RectF) -> Unit)? = null
    var onEmptySpaceTapped: (() -> Unit)? = null

    private val inspectBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * context.resources.displayMetrics.density
        color = Color.argb(180, 251, 191, 36)
    }

    private val inspectHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * context.resources.displayMetrics.density
        color = Color.argb(150, 251, 191, 36)
    }

    private val focusZonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * context.resources.displayMetrics.density
        color = Color.argb(95, 56, 189, 248)
    }

    private val placedPairs = mutableListOf<Pair<FuriganaItem, RectF>>()

    private val density = context.resources.displayMetrics.density
    private val minNormalTextPx = spToPx(7.5f)
    private val minSlimTextPx = spToPx(5.8f)
    private val minComfortAbovePx = spToPx(8.5f)
    private val maxTextPx = spToPx(19.5f)
    private val pillCornerRadius = 4.0f * density
    private val pillPadH = 3.0f * density
    private val normalPadV = 1.2f * density
    private val normalGapPx = 1.5f * density
    private val tightGapPx = 0.8f * density

    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(185, 12, 17, 29)
    }

    private val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.65f * density
        color = Color.argb(95, 56, 189, 248)
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(248, 8, 12, 22)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val enCardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(246, 14, 20, 34)
    }

    private val enCardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.85f * density
        color = Color.argb(130, 56, 189, 248)
    }

    private val enTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val placedPills = mutableListOf<RectF>()
    @Volatile
    private var lastDrawnPillsSnapshot: List<RectF> = emptyList()
    private val tempRect = RectF()
    private val glyphBounds = Rect()

    fun getRenderedPillRects(): List<RectF> = lastDrawnPillsSnapshot

    fun setInspectMode(enabled: Boolean) {
        inspectMode = enabled
        invalidate()
    }

    fun updateSettings() {
        fontScale = OverlayPrefs.getFontScale(context)
        usePillBackdrop = OverlayPrefs.isPillBackgroundEnabled(context)
        focusZoneEnabled = OverlayPrefs.isFocusZoneEnabled(context)
        focusZoneFractions = OverlayPrefs.getFocusZoneFractions(context)
        invalidate()
    }

    fun setFuriganaItems(newItems: List<FuriganaItem>) {
        translatedBlocks = emptyList()
        items = newItems
        invalidate()
    }

    fun setTranslatedBlocks(newBlocks: List<TranslatedBlock>) {
        items = emptyList()
        translatedBlocks = newBlocks
        invalidate()
    }

    fun clearFurigana() {
        if (items.isNotEmpty() || translatedBlocks.isNotEmpty()) {
            items = emptyList()
            translatedBlocks = emptyList()
            lastDrawnPillsSnapshot = emptyList()
            placedPairs.clear()
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val viewW = width.toFloat()
        val viewH = height.toFloat()

        // Draw subtle Focus Scan Zone corner brackets when Focus Zone is enabled
        if (focusZoneEnabled && viewW > 0 && viewH > 0) {
            drawFocusZoneBrackets(canvas, viewW, viewH)
        }

        // Subtle amber edge frame when Tap-to-Peek Inspect Mode is active
        if (inspectMode && viewW > 0 && viewH > 0) {
            val inset = 2f * density
            canvas.drawRect(inset, inset, viewW - inset, viewH - inset, inspectBorderPaint)
        }

        if (translatedBlocks.isNotEmpty()) {
            placedPills.clear()
            placedPairs.clear()
            drawTranslatedBlocks(canvas, viewW, viewH)
            lastDrawnPillsSnapshot = placedPills.map { RectF(it) }
            return
        }

        if (items.isEmpty()) {
            lastDrawnPillsSnapshot = emptyList()
            placedPairs.clear()
            return
        }

        placedPills.clear()
        placedPairs.clear()

        // Compute per-line minimum clearance above/below so every word on the same line
        // chooses a consistent side (above vs below) instead of zig-zagging.
        val lineMinAbove = HashMap<Int, Float>()
        val lineMinBelow = HashMap<Int, Float>()
        for (item in items) {
            if (!item.isVertical) {
                val curA = lineMinAbove[item.lineId] ?: Float.MAX_VALUE
                if (item.clearanceAbove < curA) lineMinAbove[item.lineId] = item.clearanceAbove
                val curB = lineMinBelow[item.lineId] ?: Float.MAX_VALUE
                if (item.clearanceBelow < curB) lineMinBelow[item.lineId] = item.clearanceBelow
            }
        }

        for (item in items) {
            if (item.isVertical) {
                drawVerticalFurigana(canvas, item, viewW, viewH)
            } else {
                val effAbove = lineMinAbove[item.lineId] ?: item.clearanceAbove
                val effBelow = lineMinBelow[item.lineId] ?: item.clearanceBelow
                drawHorizontalFurigana(canvas, item, effAbove, effBelow, viewW, viewH)
            }
        }
        lastDrawnPillsSnapshot = placedPills.map { RectF(it) }
    }

    private fun drawHorizontalFurigana(
        canvas: Canvas,
        item: FuriganaItem,
        lineClearanceAbove: Float,
        lineClearanceBelow: Float,
        viewW: Float,
        viewH: Float
    ) {
        textPaint.textScaleX = 1.0f
        strokePaint.textScaleX = 1.0f

        val desiredSize = (item.bounds.height() * 0.39f * fontScale)
            .safeCoerceIn(minNormalTextPx, maxTextPx)
        val screenTopRoom = (item.bounds.top - 2f * density).coerceAtLeast(0f)
        val screenBottomRoom = (viewH - item.bounds.bottom - 2f * density).coerceAtLeast(0f)

        val availAbove = min(min(item.clearanceAbove, lineClearanceAbove), screenTopRoom)
        val availBelow = min(min(item.clearanceBelow, lineClearanceBelow), screenBottomRoom)

        textPaint.textSize = desiredSize
        textPaint.getTextBounds(item.reading, 0, item.reading.length, glyphBounds)
        val fullGlyphH = glyphBounds.height().toFloat().coerceAtLeast(desiredSize * 0.78f)
        val fullNeeded = fullGlyphH + normalPadV * 2f + normalGapPx + 1.5f * density

        var placeBelow = false
        var finalTextSize = desiredSize
        var padV = normalPadV
        var gapPx = normalGapPx
        var drawPill = usePillBackdrop
        var isSlimGapMode = false

        if (availAbove >= fullNeeded) {
            // Roomy space above (Line 1, cards, headers)
            placeBelow = false
        } else if (availBelow >= fullNeeded && availAbove < minComfortAbovePx + 4f * density) {
            // Bottom line of a multi-line box: cramped above, wide open below -> place cleanly below!
            placeBelow = true
        } else {
            // Tight inter-line gap (e.g. middle line of a 3-line dialogue box):
            // Switch to SLIM OUTLINED TEXT (no bulky dark box) hard-clamped strictly inside the gap!
            isSlimGapMode = true
            drawPill = false
            padV = 0f
            gapPx = tightGapPx

            // Pick the roomier side if below is noticeably wider, otherwise stay above
            placeBelow = availBelow > availAbove * 1.25f && availBelow > minSlimTextPx
            val chosenGap = if (placeBelow) availBelow else availAbove

            // Reserve 2.2dp safety buffer (for stroke outline + visual breathing room) so it NEVER touches adjacent lines
            val maxGlyphAllowance = (chosenGap - 2.2f * density).coerceAtLeast(minSlimTextPx * 0.75f)
            val fittedSize = maxGlyphAllowance / 0.86f
            finalTextSize = fittedSize.safeCoerceIn(minSlimTextPx, desiredSize)
        }

        // Apply horizontal ruby squeeze if reading is much wider than its kanji (keeps labels concise!)
        textPaint.textSize = finalTextSize
        val rawWidth = textPaint.measureText(item.reading)
        val maxPreferredWidth = max(item.bounds.width() * 1.45f, finalTextSize * 3.0f)
        val squeezeX = if (rawWidth > maxPreferredWidth && rawWidth > 1f) {
            (maxPreferredWidth / rawWidth).coerceIn(0.78f, 1.0f)
        } else {
            1.0f
        }

        textPaint.textScaleX = squeezeX
        strokePaint.textScaleX = squeezeX
        strokePaint.textSize = finalTextSize
        strokePaint.strokeWidth = if (isSlimGapMode) {
            max(1.8f * density, finalTextSize * 0.22f)
        } else {
            max(2.1f * density, finalTextSize * 0.23f)
        }

        textPaint.getTextBounds(item.reading, 0, item.reading.length, glyphBounds)
        val textWidth = textPaint.measureText(item.reading)
        val glyphH = glyphBounds.height().toFloat().coerceAtLeast(finalTextSize * 0.75f)
        val padH = if (drawPill) pillPadH else 0.8f * density

        val pillW = textWidth + padH * 2f
        val pillH = glyphH + padV * 2f

        // Center horizontally over the kanji, clamped inside screen edges
        var left = item.bounds.centerX() - pillW / 2f
        left = left.coerceIn(2f * density, max(2f * density, viewW - pillW - 2f * density))

        val top = if (!placeBelow) {
            if (isSlimGapMode && availAbove < Float.MAX_VALUE / 2f) {
                // Dead-center vertically inside the exact whitespace gap between upper line and this line
                val gapCenterY = item.bounds.top - availAbove / 2f
                gapCenterY - pillH / 2f
            } else {
                item.bounds.top - pillH - gapPx
            }
        } else {
            if (isSlimGapMode && availBelow < Float.MAX_VALUE / 2f) {
                val gapCenterY = item.bounds.bottom + availBelow / 2f
                gapCenterY - pillH / 2f
            } else {
                item.bounds.bottom + gapPx
            }
        }.coerceIn(1f * density, max(1f * density, viewH - pillH - 1f * density))

        tempRect.set(left, top, left + pillW, top + pillH)

        // Horizontal-only collision avoidance along the same row (never push into another line!)
        for (existing in placedPills) {
            if (RectF.intersects(tempRect, existing) &&
                kotlin.math.abs(existing.centerY() - tempRect.centerY()) < pillH * 0.85f
            ) {
                val shiftRight = existing.right + 1.8f * density
                if (shiftRight + pillW <= viewW - 2f * density) {
                    tempRect.offsetTo(shiftRight, tempRect.top)
                }
            }
        }

        val finalRect = RectF(tempRect)
        placedPills.add(finalRect)
        placedPairs.add(Pair(item, finalRect))

        if (inspectMode) {
            canvas.drawRoundRect(item.bounds, 4f * density, 4f * density, inspectHighlightPaint)
        }

        if (drawPill) {
            canvas.drawRoundRect(finalRect, pillCornerRadius, pillCornerRadius, pillPaint)
            canvas.drawRoundRect(finalRect, pillCornerRadius, pillCornerRadius, pillBorderPaint)
        }

        val drawX = finalRect.left + padH
        val drawY = finalRect.top + padV - glyphBounds.top
        canvas.drawText(item.reading, drawX, drawY, strokePaint)
        canvas.drawText(item.reading, drawX, drawY, textPaint)

        // Reset scaleX for any subsequent drawing
        textPaint.textScaleX = 1.0f
        strokePaint.textScaleX = 1.0f
    }

    private fun drawVerticalFurigana(
        canvas: Canvas,
        item: FuriganaItem,
        viewW: Float,
        viewH: Float
    ) {
        textPaint.textScaleX = 1.0f
        strokePaint.textScaleX = 1.0f

        val rawSize = item.bounds.width() * 0.39f * fontScale
        val textSize = rawSize.safeCoerceIn(minNormalTextPx, maxTextPx)
        textPaint.textSize = textSize
        strokePaint.textSize = textSize
        strokePaint.strokeWidth = max(2.1f * density, textSize * 0.22f)

        val fm = textPaint.fontMetrics
        val charH = (fm.descent - fm.ascent) * 0.90f
        val totalH = charH * item.reading.length + normalPadV * 2f
        val pillW = textSize + pillPadH * 2f

        var left = item.bounds.right + normalGapPx
        if (left + pillW > viewW - 2f * density) {
            left = max(2f * density, item.bounds.left - pillW - normalGapPx)
        }
        val top = (item.bounds.centerY() - totalH / 2f)
            .coerceIn(2f * density, max(2f * density, viewH - totalH - 2f * density))

        val rect = RectF(left, top, left + pillW, top + totalH)
        placedPills.add(rect)
        placedPairs.add(Pair(item, rect))
        if (inspectMode) {
            canvas.drawRoundRect(item.bounds, 4f * density, 4f * density, inspectHighlightPaint)
        }
        if (usePillBackdrop) {
            canvas.drawRoundRect(rect, pillCornerRadius, pillCornerRadius, pillPaint)
            canvas.drawRoundRect(rect, pillCornerRadius, pillCornerRadius, pillBorderPaint)
        }

        var y = rect.top + normalPadV - fm.ascent
        for (ch in item.reading) {
            val s = ch.toString()
            val cw = textPaint.measureText(s)
            val cx = rect.centerX() - cw / 2f
            canvas.drawText(s, cx, y, strokePaint)
            canvas.drawText(s, cx, y, textPaint)
            y += charH
        }
    }

    private fun drawTranslatedBlocks(canvas: Canvas, viewW: Float, viewH: Float) {
        val padH = 4.5f * density
        val padV = 2.5f * density
        val radius = 5.5f * density
        val margin = 3f * density

        for (block in translatedBlocks) {
            val text = block.translatedText.trim()
            if (text.isEmpty()) continue

            val orig = block.bounds
            // Keep EN cards tight to the Japanese element they cover instead of fixed 96dp bloat
            val minW = min(viewW - margin * 2f, max(orig.width() + padH * 2f, 38f * density))
            val targetW = min(viewW - margin * 2f, max(minW, orig.width() * 1.18f + padH * 2f))
            val innerW = (targetW - padH * 2f).toInt().coerceAtLeast(28)

            val maxStartSize = min(orig.height() * 0.62f, spToPx(13.0f * fontScale))
                .safeCoerceIn(spToPx(8.0f), spToPx(15.5f))
            val minSize = spToPx(7.5f)
            val stepPx = spToPx(0.75f)
            var chosenSize = maxStartSize
            var layout = buildStaticLayout(text, innerW, chosenSize)
            val maxComfortableH = max(orig.height() * 1.25f, spToPx(18f))

            while (layout.height + padV * 2f > maxComfortableH && chosenSize > minSize) {
                chosenSize = max(minSize, chosenSize - stepPx)
                layout = buildStaticLayout(text, innerW, chosenSize)
            }

            // Shrink width cleanly around actual rendered lines so adjacent labels don't collide
            val actualTextW = if (layout.lineCount == 1) {
                min(innerW.toFloat(), layout.getLineWidth(0))
            } else {
                var maxLineW = 0f
                for (i in 0 until layout.lineCount) {
                    maxLineW = max(maxLineW, layout.getLineWidth(i))
                }
                maxLineW.coerceAtLeast(orig.width())
            }

            val boxW = max(orig.width() + 2f * density, actualTextW + padH * 2f)
                .coerceAtMost(viewW - margin * 2f)
            val boxH = max(orig.height() + 2f * density, layout.height + padV * 2f)
                .coerceAtMost(viewH - margin * 2f)

            val left = (orig.centerX() - boxW / 2f)
                .coerceIn(margin, max(margin, viewW - boxW - margin))
            val top = (orig.centerY() - boxH / 2f)
                .coerceIn(margin, max(margin, viewH - boxH - margin))

            val cardRect = RectF(left, top, left + boxW, top + boxH)

            // Vertical collision avoidance so English cover cards never stack on top of each other
            for (existing in placedPills) {
                if (RectF.intersects(cardRect, existing)) {
                    val shiftedTop = (existing.bottom + 2.5f * density)
                        .coerceIn(margin, max(margin, viewH - boxH - margin))
                    cardRect.offsetTo(cardRect.left, shiftedTop)
                }
            }
            placedPills.add(cardRect)

            canvas.drawRoundRect(cardRect, radius, radius, enCardBgPaint)
            canvas.drawRoundRect(cardRect, radius, radius, enCardBorderPaint)

            val textY = cardRect.top + ((cardRect.height() - layout.height) / 2f).coerceAtLeast(padV)
            val textX = cardRect.left + ((cardRect.width() - actualTextW) / 2f).coerceAtLeast(padH)
            canvas.save()
            canvas.clipRect(cardRect)
            canvas.translate(textX, textY)
            layout.draw(canvas)
            canvas.restore()
        }
    }

    private fun buildStaticLayout(text: String, widthPx: Int, textSizePx: Float): StaticLayout {
        enTextPaint.textSize = textSizePx
        return StaticLayout.Builder
            .obtain(text, 0, text.length, enTextPaint, widthPx)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.08f)
            .setIncludePad(false)
            .build()
    }

    private fun drawFocusZoneBrackets(canvas: Canvas, viewW: Float, viewH: Float) {
        val l = viewW * focusZoneFractions[0]
        val t = viewH * focusZoneFractions[1]
        val r = viewW * focusZoneFractions[2]
        val b = viewH * focusZoneFractions[3]
        val corner = 16f * density
        // Top-left
        canvas.drawLine(l, t, l + corner, t, focusZonePaint)
        canvas.drawLine(l, t, l, t + corner, focusZonePaint)
        // Top-right
        canvas.drawLine(r, t, r - corner, t, focusZonePaint)
        canvas.drawLine(r, t, r, t + corner, focusZonePaint)
        // Bottom-left
        canvas.drawLine(l, b, l + corner, b, focusZonePaint)
        canvas.drawLine(l, b, l, b - corner, focusZonePaint)
        // Bottom-right
        canvas.drawLine(r, b, r - corner, b, focusZonePaint)
        canvas.drawLine(r, b, r, b - corner, focusZonePaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!inspectMode) return false
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val x = event.x
            val y = event.y
            val slop = 14f * density
            var bestPair: Pair<FuriganaItem, RectF>? = null
            var bestDist = Float.MAX_VALUE

            for (pair in placedPairs) {
                val (item, pillRect) = pair
                val hitKanji = x in (item.bounds.left - slop)..(item.bounds.right + slop) &&
                    y in (item.bounds.top - slop)..(item.bounds.bottom + slop)
                val hitPill = x in (pillRect.left - slop)..(pillRect.right + slop) &&
                    y in (pillRect.top - slop)..(pillRect.bottom + slop)
                if (hitKanji || hitPill) {
                    val dx = x - item.bounds.centerX()
                    val dy = y - item.bounds.centerY()
                    val dist = dx * dx + dy * dy
                    if (dist < bestDist) {
                        bestDist = dist
                        bestPair = pair
                    }
                }
            }

            if (bestPair != null) {
                onItemTapped?.invoke(bestPair.first, bestPair.second)
            } else {
                onEmptySpaceTapped?.invoke()
            }
            return true
        }
        return true
    }

    private fun Float.safeCoerceIn(boundA: Float, boundB: Float): Float =
        this.coerceIn(min(boundA, boundB), max(boundA, boundB))

    private fun spToPx(sp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics)
}
