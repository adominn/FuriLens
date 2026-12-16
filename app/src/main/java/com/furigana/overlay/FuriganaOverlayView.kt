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
    private var overlayTheme: OverlayTheme = OverlayPrefs.getOverlayTheme(context)
    private var inspectMode: Boolean = false
    private var focusZoneEnabled: Boolean = OverlayPrefs.isFocusZoneEnabled(context)
    private var focusZoneFractions: FloatArray = OverlayPrefs.getFocusZoneFractions(context)

    var onItemTapped: ((FuriganaItem, RectF) -> Unit)? = null
    var onEmptySpaceTapped: (() -> Unit)? = null
    var onPeekTargetsLaidOut: ((List<Pair<FuriganaItem, RectF>>) -> Unit)? = null

    private val peekPillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(226, 18, 21, 27)
    }

    private val peekPillStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * context.resources.displayMetrics.density
        color = Color.argb(210, 251, 191, 36)
    }

    private val peekPillDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FBBF24")
    }

    private val peekPillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#F3F5F8")
        textSize = 11.5f * context.resources.displayMetrics.density
        typeface = Typeface.DEFAULT_BOLD
    }

    private val inspectHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.9f * context.resources.displayMetrics.density
        color = Color.argb(225, 251, 191, 36)
    }

    private val inspectHighlightFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(30, 251, 191, 36)
    }

    private val inspectLearnedStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * context.resources.displayMetrics.density
        color = Color.argb(220, 52, 211, 153)
    }

    private val inspectLearnedFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(28, 52, 211, 153)
    }

    private val learnedPillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * context.resources.displayMetrics.density
        color = Color.argb(180, 52, 211, 153)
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
    private val enReadingTypeface: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val enHudTypeface: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

    init {
        applyOverlayThemePaints()
    }

    private fun applyOverlayThemePaints() {
        textPaint.color = overlayTheme.textColor
        pillPaint.color = overlayTheme.pillBgColor
        pillBorderPaint.color = overlayTheme.pillBorderColor
    }

    private val placedPills = mutableListOf<RectF>()
    private val peekTargetBoxes = mutableListOf<Pair<FuriganaItem, RectF>>()
    @Volatile
    private var lastDrawnPillsSnapshot: List<RectF> = emptyList()
    @Volatile
    private var lastPeekTargetBoxesSnapshot: List<Pair<FuriganaItem, RectF>> = emptyList()
    private val tempRect = RectF()
    private val glyphBounds = Rect()

    fun getRenderedPillRects(): List<RectF> = lastDrawnPillsSnapshot

    fun getPlacedPeekTargets(): List<Pair<FuriganaItem, RectF>> = lastPeekTargetBoxesSnapshot

    fun setInspectMode(enabled: Boolean) {
        inspectMode = enabled
        invalidate()
    }

    fun updateSettings() {
        fontScale = OverlayPrefs.getFontScale(context)
        usePillBackdrop = OverlayPrefs.isPillBackgroundEnabled(context)
        overlayTheme = OverlayPrefs.getOverlayTheme(context)
        applyOverlayThemePaints()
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
            lastPeekTargetBoxesSnapshot = emptyList()
            placedPairs.clear()
            peekTargetBoxes.clear()
            invalidate()
        }
    }

    private fun drawPeekStatusPill(canvas: Canvas, viewW: Float) {
        val label = "Peek · Tap any kanji"
        val dotRadius = 3.5f * density
        val dotGap = 7f * density
        val padH = 12f * density
        val padV = 6f * density
        val textW = peekPillTextPaint.measureText(label)
        val pillW = padH * 2f + dotRadius * 2f + dotGap + textW
        val pillH = peekPillTextPaint.textSize + padV * 2f
        val left = (viewW - pillW) / 2f
        val top = 42f * density
        val rect = RectF(left, top, left + pillW, top + pillH)
        val corner = pillH / 2f
        canvas.drawRoundRect(rect, corner, corner, peekPillBgPaint)
        canvas.drawRoundRect(rect, corner, corner, peekPillStrokePaint)

        val dotCx = left + padH + dotRadius
        val dotCy = rect.centerY()
        canvas.drawCircle(dotCx, dotCy, dotRadius, peekPillDotPaint)

        val fm = peekPillTextPaint.fontMetrics
        val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText(label, dotCx + dotRadius + dotGap, baseline, peekPillTextPaint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val viewW = width.toFloat()
        val viewH = height.toFloat()

        // Draw subtle Focus Scan Zone corner brackets when Focus Zone is enabled
        if (focusZoneEnabled && viewW > 0 && viewH > 0) {
            drawFocusZoneBrackets(canvas, viewW, viewH)
        }

        // Sleek top-center Peek status pill (replaces full-screen perimeter border)
        if (inspectMode && viewW > 0 && viewH > 0) {
            drawPeekStatusPill(canvas, viewW)
        }

        if (translatedBlocks.isNotEmpty()) {
            placedPills.clear()
            placedPairs.clear()
            peekTargetBoxes.clear()
            drawTranslatedBlocks(canvas, viewW, viewH)
            lastDrawnPillsSnapshot = placedPills.map { RectF(it) }
            lastPeekTargetBoxesSnapshot = emptyList()
            return
        }

        if (items.isEmpty()) {
            lastDrawnPillsSnapshot = emptyList()
            lastPeekTargetBoxesSnapshot = emptyList()
            placedPairs.clear()
            peekTargetBoxes.clear()
            if (inspectMode) {
                post { onPeekTargetsLaidOut?.invoke(emptyList()) }
            }
            return
        }

        placedPills.clear()
        placedPairs.clear()
        peekTargetBoxes.clear()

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
        if (inspectMode) {
            val snap = peekTargetBoxes.map { it.first to RectF(it.second) }
            lastPeekTargetBoxesSnapshot = snap
            post { onPeekTargetsLaidOut?.invoke(snap) }
        } else {
            lastPeekTargetBoxesSnapshot = emptyList()
        }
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
        var drawPill = usePillBackdrop && !overlayTheme.forceTransparentPill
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
            val box = drawPeekBoundsBox(canvas, item, viewW, viewH)
            val hitRect = RectF(box)
            if (kotlin.math.abs(finalRect.centerX() - box.centerX()) <= max(box.width(), finalRect.width())) {
                hitRect.union(finalRect)
            }
            peekTargetBoxes.add(item to hitRect)
        }

        if (drawPill) {
            canvas.drawRoundRect(finalRect, pillCornerRadius, pillCornerRadius, pillPaint)
            canvas.drawRoundRect(
                finalRect, pillCornerRadius, pillCornerRadius,
                if (inspectMode && item.isMastered) learnedPillBorderPaint else pillBorderPaint
            )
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
            val box = drawPeekBoundsBox(canvas, item, viewW, viewH)
            val hitRect = RectF(box)
            if (kotlin.math.abs(rect.centerY() - box.centerY()) <= max(box.height(), rect.height())) {
                hitRect.union(rect)
            }
            peekTargetBoxes.add(item to hitRect)
        }
        if (usePillBackdrop && !overlayTheme.forceTransparentPill) {
            canvas.drawRoundRect(rect, pillCornerRadius, pillCornerRadius, pillPaint)
            canvas.drawRoundRect(
                rect, pillCornerRadius, pillCornerRadius,
                if (inspectMode && item.isMastered) learnedPillBorderPaint else pillBorderPaint
            )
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
        val n = translatedBlocks.size
        if (n == 0) return

        val margin = 4.0f * density
        val plans = EnglishOverlayLayout.planBlocks(
            blocks = translatedBlocks.map { b ->
                EnglishOverlayLayout.BlockSpec(
                    left = b.bounds.left,
                    top = b.bounds.top,
                    right = b.bounds.right,
                    bottom = b.bounds.bottom,
                    sourceLineHeightPx = b.sourceLineHeightPx
                )
            },
            viewW = viewW,
            viewH = viewH,
            density = density
        )

        // Precompute ONE unified font size per left-aligned reading column so adjacent lines
        // in lyrics or dialogue lists never jump between big and small text sizes.
        val columnUnifiedSize = HashMap<Int, Float>()
        val columnMembers = HashMap<Int, MutableList<Int>>()
        for (i in 0 until n) {
            val p = plans[i]
            if (p.isLeftColumn && p.columnId >= 0) {
                columnMembers.getOrPut(p.columnId) { mutableListOf() }.add(i)
            }
        }
        val stepPx = spToPx(0.75f)
        for ((cid, idxs) in columnMembers) {
            val firstPlan = plans[idxs[0]]
            val padH = max(6.0f * density, firstPlan.columnMedianLineHPx * 0.16f)
            val padV = max(3.5f * density, firstPlan.columnMedianLineHPx * 0.12f)
            val targetSize = (firstPlan.columnMedianLineHPx * 0.78f * fontScale)
                .safeCoerceIn(spToPx(11.0f), spToPx(23.0f))
            val minColSize = max(spToPx(10.0f), targetSize * 0.78f)
            var sharedSize = targetSize

            for (idx in idxs) {
                val block = translatedBlocks[idx]
                val text = block.translatedText.trim()
                if (text.isEmpty()) continue
                val p = plans[idx]
                val orig = block.bounds
                val anchorLeft = (p.sharedLeftPx - padH * 0.5f)
                    .coerceIn(p.rowLeftLimitPx, max(p.rowLeftLimitPx, viewW - margin - 40f * density))
                val availW = (min(p.rowRightLimitPx, viewW - margin) - anchorLeft)
                    .coerceAtLeast(orig.width() + padH * 2f)
                val innerW = (availW - padH * 2f).toInt().coerceAtLeast(24)
                val availGapH = (p.nextLineTopBelowPx - orig.top - 2f * density)
                    .coerceAtLeast(orig.height() * 1.15f)
                val maxLineH = min(availGapH, max(orig.height() * 1.65f, sharedSize * 2.45f))

                var layout = buildStaticLayout(text, innerW, sharedSize, Layout.Alignment.ALIGN_NORMAL, isReadingBlock = true)
                while (layout.height + padV * 2f > maxLineH && sharedSize > minColSize) {
                    sharedSize = max(minColSize, sharedSize - stepPx)
                    layout = buildStaticLayout(text, innerW, sharedSize, Layout.Alignment.ALIGN_NORMAL, isReadingBlock = true)
                }
            }
            columnUnifiedSize[cid] = sharedSize
        }

        for (i in 0 until n) {
            val block = translatedBlocks[i]
            val text = block.translatedText.trim()
            if (text.isEmpty()) continue

            val orig = block.bounds
            val plan = plans[i]
            val rowLeftLimit = plan.rowLeftLimitPx
            val rowRightLimit = plan.rowRightLimitPx
            val srcLineH = if (block.sourceLineHeightPx > 0f) block.sourceLineHeightPx else orig.height()

            if (plan.isLeftColumn) {
                val padH = max(6.0f * density, plan.columnMedianLineHPx * 0.16f)
                val padV = max(3.5f * density, plan.columnMedianLineHPx * 0.12f)
                val anchorLeft = (plan.sharedLeftPx - padH * 0.5f)
                    .coerceIn(rowLeftLimit, max(rowLeftLimit, viewW - margin - 40f * density))
                val availW = (min(rowRightLimit, viewW - margin) - anchorLeft)
                    .coerceAtLeast(orig.width() + padH * 2f)
                val innerW = (availW - padH * 2f).toInt().coerceAtLeast(24)

                var chosenSize = columnUnifiedSize[plan.columnId]
                    ?: (plan.columnMedianLineHPx * 0.78f * fontScale).safeCoerceIn(spToPx(11.0f), spToPx(23.0f))
                val minLineSize = max(spToPx(9.5f), chosenSize * 0.80f)
                var layout = buildStaticLayout(text, innerW, chosenSize, Layout.Alignment.ALIGN_NORMAL, isReadingBlock = true)
                val availGapH = (plan.nextLineTopBelowPx - orig.top - 2f * density)
                    .coerceAtLeast(orig.height() * 1.15f)
                val maxComfortableH = min(availGapH, max(orig.height() * 1.65f, chosenSize * 2.45f))

                while (layout.height + padV * 2f > maxComfortableH && chosenSize > minLineSize) {
                    chosenSize = max(minLineSize, chosenSize - stepPx)
                    layout = buildStaticLayout(text, innerW, chosenSize, Layout.Alignment.ALIGN_NORMAL, isReadingBlock = true)
                }

                var actualTextW = 0f
                for (lineIdx in 0 until layout.lineCount) {
                    actualTextW = max(actualTextW, layout.getLineWidth(lineIdx))
                }

                val coverRight = (orig.right + padH * 0.7f - anchorLeft).coerceAtLeast(orig.width() + padH * 1.1f)
                val finalW = max(coverRight, actualTextW + padH * 2f)
                    .coerceAtMost(availW)
                    .coerceAtMost(viewW - anchorLeft - margin)
                val finalH = max(orig.height() + padV * 1.1f, layout.height + padV * 2f)
                    .coerceAtMost(viewH - margin * 2f)

                var top = (orig.centerY() - finalH / 2f).coerceIn(margin, max(margin, viewH - finalH - margin))
                val hardTop = (orig.top - padV * 0.5f).coerceAtLeast(margin)
                val hardBot = (orig.bottom + padV * 0.5f).coerceAtMost(viewH - margin)
                if (top > hardTop) top = hardTop
                if (top + finalH < hardBot) top = (hardBot - finalH).coerceAtLeast(margin)

                val cardRect = RectF(anchorLeft, top, anchorLeft + finalW, top + finalH)
                for (existing in placedPills) {
                    if (RectF.intersects(cardRect, existing)) {
                        val sameRow = kotlin.math.abs(existing.centerY() - orig.centerY()) < max(orig.height(), existing.height()) * 0.65f
                        if (!sameRow) {
                            val shiftedTop = (existing.bottom + 2.0f * density)
                                .coerceIn(margin, max(margin, viewH - finalH - margin))
                            cardRect.offsetTo(cardRect.left, shiftedTop)
                        }
                    }
                }
                placedPills.add(cardRect)
                drawTranslatedCardAndText(canvas, cardRect, block, layout, padH, padV, isCentered = false)
            } else {
                // Step B: Tight Bounded Game HUD Buttons / Badges
                val padH = 4.0f * density
                val padV = 2.0f * density
                val availRowW = (rowRightLimit - rowLeftLimit).coerceAtLeast(orig.width() + padH * 2f)
                val desiredMaxW = min(availRowW, max(orig.width() * 1.38f + padH * 2f, orig.width() + 20f * density))
                val innerW = (desiredMaxW - padH * 2f).toInt().coerceAtLeast(20)

                val targetSize = (srcLineH * 0.78f * fontScale)
                    .safeCoerceIn(spToPx(9.5f), spToPx(22.0f))
                val minSize = spToPx(8.0f)
                val stepPx = spToPx(0.75f)
                var chosenSize = targetSize
                var layout = buildStaticLayout(text, innerW, chosenSize, Layout.Alignment.ALIGN_CENTER)
                val maxComfortableH = max(orig.height() * 1.28f + padV * 2f, spToPx(15f))

                while (layout.height + padV * 2f > maxComfortableH && chosenSize > minSize) {
                    chosenSize = max(minSize, chosenSize - stepPx)
                    layout = buildStaticLayout(text, innerW, chosenSize, Layout.Alignment.ALIGN_CENTER)
                }

                var actualTextW = 0f
                for (lineIdx in 0 until layout.lineCount) {
                    actualTextW = max(actualTextW, layout.getLineWidth(lineIdx))
                }

                val minCoverW = orig.width() + padH * 1.2f
                val minCoverH = orig.height() + padV * 1.2f
                val boxW = max(minCoverW, actualTextW + padH * 2f)
                    .coerceAtMost(availRowW)
                    .coerceAtMost(viewW - margin * 2f)
                val boxH = max(minCoverH, layout.height + padV * 2f)
                    .coerceAtMost(viewH - margin * 2f)

                val minLeft = rowLeftLimit.coerceAtMost(max(margin, viewW - boxW - margin))
                val maxLeft = (rowRightLimit - boxW).coerceAtLeast(minLeft).coerceAtMost(max(margin, viewW - boxW - margin))
                var left = (orig.centerX() - boxW / 2f).coerceIn(minLeft, maxLeft)
                var right = left + boxW
                val hardLeftCover = (orig.left - padH * 0.5f).coerceAtLeast(rowLeftLimit)
                val hardRightCover = (orig.right + padH * 0.5f).coerceAtMost(rowRightLimit)
                if (left > hardLeftCover) left = hardLeftCover
                if (right < hardRightCover) right = hardRightCover
                val finalW = (right - left).coerceAtMost(viewW - margin * 2f)
                left = left.coerceIn(margin, max(margin, viewW - finalW - margin))

                var top = (orig.centerY() - boxH / 2f)
                    .coerceIn(margin, max(margin, viewH - boxH - margin))
                var bottom = top + boxH
                val hardTopCover = (orig.top - padV * 0.5f).coerceAtLeast(margin)
                val hardBottomCover = (orig.bottom + padV * 0.5f).coerceAtMost(viewH - margin)
                if (top > hardTopCover) top = hardTopCover
                if (bottom < hardBottomCover) bottom = hardBottomCover
                val finalH = (bottom - top).coerceAtMost(viewH - margin * 2f)
                top = top.coerceIn(margin, max(margin, viewH - finalH - margin))

                val finalInnerW = (finalW - padH * 2f).toInt().coerceAtLeast(16)
                if (layout.width != finalInnerW) {
                    layout = buildStaticLayout(text, finalInnerW, chosenSize, Layout.Alignment.ALIGN_CENTER)
                }

                val cardRect = RectF(left, top, left + finalW, top + finalH)
                for (existing in placedPills) {
                    if (RectF.intersects(cardRect, existing)) {
                        val sameRow = kotlin.math.abs(existing.centerY() - orig.centerY()) < max(orig.height(), existing.height()) * 0.65f
                        if (!sameRow) {
                            val shiftedTop = (existing.bottom + 2.0f * density)
                                .coerceIn(margin, max(margin, viewH - finalH - margin))
                            cardRect.offsetTo(cardRect.left, shiftedTop)
                        }
                    }
                }
                placedPills.add(cardRect)
                drawTranslatedCardAndText(canvas, cardRect, block, layout, padH, padV, isCentered = true)
            }
        }
    }

    private fun drawTranslatedCardAndText(
        canvas: Canvas,
        cardRect: RectF,
        block: TranslatedBlock,
        layout: StaticLayout,
        padH: Float,
        padV: Float,
        isCentered: Boolean
    ) {
        val radius = 6.0f * density
        enCardBgPaint.color = (0xFF shl 24) or (block.bgColor and 0x00FFFFFF)
        enTextPaint.color = block.textColor
        enCardBorderPaint.color = if (block.textColor == BackgroundColorSampler.DARK_TEXT_COLOR) {
            Color.argb(18, 15, 23, 42)
        } else {
            Color.argb(20, 255, 255, 255)
        }

        canvas.drawRoundRect(cardRect, radius, radius, enCardBgPaint)
        canvas.drawRoundRect(cardRect, radius, radius, enCardBorderPaint)

        val textY = cardRect.top + ((cardRect.height() - layout.height) / 2f).coerceAtLeast(padV)
        val textX = if (isCentered) {
            cardRect.left + ((cardRect.width() - layout.width) / 2f).coerceAtLeast(padH)
        } else {
            cardRect.left + padH
        }
        canvas.save()
        canvas.clipRect(cardRect)
        canvas.translate(textX, textY)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun buildStaticLayout(
        text: String,
        widthPx: Int,
        textSizePx: Float,
        alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
        isReadingBlock: Boolean = false
    ): StaticLayout {
        enTextPaint.typeface = if (isReadingBlock) enReadingTypeface else enHudTypeface
        enTextPaint.textSize = textSizePx
        return StaticLayout.Builder
            .obtain(text, 0, text.length, enTextPaint, widthPx)
            .setAlignment(alignment)
            .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .setLineSpacing(0f, if (isReadingBlock) 1.14f else 1.05f)
            .setIncludePad(false)
            .build()
    }

    private fun drawPeekBoundsBox(canvas: Canvas, item: FuriganaItem, viewW: Float, viewH: Float): RectF {
        val padX = 3.0f * density
        val padY = 2.5f * density
        val box = RectF(
            (item.bounds.left - padX).coerceAtLeast(1f * density),
            (item.bounds.top - padY).coerceAtLeast(1f * density),
            (item.bounds.right + padX).coerceAtMost(viewW - 1f * density),
            (item.bounds.bottom + padY).coerceAtMost(viewH - 1f * density)
        )
        val radius = 5f * density
        canvas.drawRoundRect(
            box, radius, radius,
            if (item.isMastered) inspectLearnedFillPaint else inspectHighlightFillPaint
        )
        canvas.drawRoundRect(
            box, radius, radius,
            if (item.isMastered) inspectLearnedStrokePaint else inspectHighlightPaint
        )
        return box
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
