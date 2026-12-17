package com.furigana.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Smart freely-floating radial controller:
 * - Collapsed: sleek scalable circular "あ/EN" button with a customizable persistent quick-action pill
 *   directly beneath it (SCAN, PEEK, AUTO, EN, REC, or hidden).
 * - Tap "あ/EN": toggles radial toggle pills around the circle, staying open until tapped again,
 *   automatically shifting away from screen edges & corners so no pill is ever clipped.
 * - Drag circle: moves freely anywhere on screen and stays where placed.
 */
@SuppressLint("ViewConstructor")
class FloatingBubbleView(
    context: Context,
    private val onScanClicked: () -> Unit,
    private val onClearLongPressed: () -> Unit,
    private val onAutoToggled: () -> Unit,
    private val onPeekToggled: () -> Unit,
    private val onEnglishToggled: () -> Unit = {},
    private val onFolderToggled: () -> Unit = {},
    private val onOutsideScreenTapped: () -> Unit = {},
    private val onDragStart: () -> Unit = {},
    private val onDragBy: (dx: Int, dy: Int, rawX: Float, rawY: Float) -> Unit,
    private val onDragEnd: (rawX: Float, rawY: Float) -> Unit = { _, _ -> },
    private val onRequestWindowRelayout: (winX: Int, winY: Int, winW: Int, winH: Int) -> Unit = { _, _, _, _ -> }
) : FrameLayout(context) {

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var dimmedForInactiveApp = false
    private var bubbleScale = OverlayPrefs.getBubbleScale(context)
    private var isEnModeActive = false
    private var isAutoActive = false
    private var isPeekActive = false
    private var isRecActive = false
    private var recCapturedCount = 0
    private var isScanning = false
    private var bottomActionPref = OverlayPrefs.getBubbleBottomAction(context)
    private var showAutoPref = OverlayPrefs.isShowAutoBadge(context)
    private var showPeekPref = OverlayPrefs.isShowPeekBadge(context)
    private var showEnPref = OverlayPrefs.isShowEnglishBadge(context)
    private var showFolderPref = OverlayPrefs.isShowFolderBadge(context)
    private var isExpanded = false

    private var anchorCenterX = 120f
    private var anchorCenterY = 400f
    private var screenW = context.resources.displayMetrics.widthPixels
    private var screenH = context.resources.displayMetrics.heightPixels
    private var topInsetPx = (32 * density).toInt()

    private val handleContainer: FrameLayout
    private val scanButton: TextView
    private val statusDot: View
    private val bottomActionBtn: TextView
    private val quickScanBtn: TextView
    private val autoBadge: TextView
    private val peekBadge: TextView
    private val enBadge: TextView
    private val folderBadge: TextView

    private val handleBg = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.argb(238, 18, 21, 27))
        setStroke((1.4f * density).toInt(), Color.parseColor("#38BDF8"))
    }

    private val statusDotBg = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.TRANSPARENT)
    }

    private val bottomActionBg = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 11f * density
        setColor(Color.argb(240, 17, 37, 51))
        setStroke((1.1f * density).toInt(), Color.parseColor("#38BDF8"))
    }

    private val quickScanBg = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 14f * density
        setColor(Color.parseColor("#112533"))
        setStroke((1.1f * density).toInt(), Color.parseColor("#38BDF8"))
    }

    private val autoBg = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 14f * density
        setColor(Color.argb(238, 18, 21, 27))
        setStroke((1.0f * density).toInt(), Color.parseColor("#242933"))
    }

    private val peekBg = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 14f * density
        setColor(Color.argb(238, 18, 21, 27))
        setStroke((1.0f * density).toInt(), Color.parseColor("#242933"))
    }

    private val enBg = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 14f * density
        setColor(Color.argb(238, 18, 21, 27))
        setStroke((1.0f * density).toInt(), Color.parseColor("#242933"))
    }

    private val folderBg = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 14f * density
        setColor(Color.argb(238, 18, 21, 27))
        setStroke((1.0f * density).toInt(), Color.parseColor("#242933"))
    }

    init {
        clipChildren = false
        clipToPadding = false
        alpha = 0.88f

        handleContainer = FrameLayout(context).apply {
            elevation = 6f * density
            background = handleBg
        }

        scanButton = TextView(context).apply {
            text = "あ"
            textSize = 15.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F3F5F8"))
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val dotSize = (5.5f * density).toInt()
        statusDot = View(context).apply {
            background = statusDotBg
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(dotSize, dotSize).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                bottomMargin = (4.5f * density).toInt()
                marginEnd = (4.5f * density).toInt()
            }
        }

        handleContainer.addView(scanButton)
        handleContainer.addView(statusDot)

        bottomActionBtn = TextView(context).apply {
            text = "SCAN"
            textSize = 8.5f
            isSingleLine = true
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#38BDF8"))
            gravity = Gravity.CENTER
            background = bottomActionBg
            elevation = 5f * density
            visibility = if (BubbleSlotPlanner.hasBottomButton(bottomActionPref)) View.VISIBLE else View.GONE
            setOnClickListener {
                when (bottomActionPref) {
                    BubbleBottomAction.SCAN -> onScanClicked()
                    BubbleBottomAction.PEEK -> onPeekToggled()
                    BubbleBottomAction.AUTO -> onAutoToggled()
                    BubbleBottomAction.EN -> onEnglishToggled()
                    BubbleBottomAction.REC -> onFolderToggled()
                    BubbleBottomAction.NONE -> Unit
                }
            }
        }

        quickScanBtn = createSatellitePill("Scan", Color.parseColor("#38BDF8"), quickScanBg) {
            onScanClicked()
        }
        autoBadge = createSatellitePill("AUTO", Color.parseColor("#9CA3AF"), autoBg) {
            onAutoToggled()
        }
        peekBadge = createSatellitePill("PEEK", Color.parseColor("#9CA3AF"), peekBg) {
            onPeekToggled()
        }
        enBadge = createSatellitePill("EN", Color.parseColor("#9CA3AF"), enBg) {
            onEnglishToggled()
        }
        folderBadge = createSatellitePill("REC", Color.parseColor("#9CA3AF"), folderBg) {
            onFolderToggled()
        }

        addView(quickScanBtn)
        addView(autoBadge)
        addView(peekBadge)
        addView(enBadge)
        addView(folderBadge)
        addView(bottomActionBtn)
        addView(handleContainer)

        setupDragAndTap()
        updateHandleDot()
        syncBottomActionStyle()
        recomputeAndApplyLayout(notifyWindow = false)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            onOutsideScreenTapped()
            return false
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun createSatellitePill(
        label: String,
        textColor: Int,
        bg: GradientDrawable,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        textSize = 9.5f
        isSingleLine = true
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(textColor)
        gravity = Gravity.CENTER
        background = bg
        elevation = 5f * density
        visibility = View.GONE
        setOnClickListener { onClick() }
    }

    private fun hasBottomButton(): Boolean = BubbleSlotPlanner.hasBottomButton(bottomActionPref)
    private fun centerDiameterPx(): Float = 44f * bubbleScale * density
    private fun bottomActionWidthPx(): Float = if (hasBottomButton()) 46f * bubbleScale * density else 0f
    private fun bottomActionHeightPx(): Float = if (hasBottomButton()) 19f * bubbleScale * density else 0f
    private fun bottomActionGapPx(): Float = if (hasBottomButton()) 2.5f * bubbleScale * density else 0f
    private fun satWidthPx(): Float = 45f * bubbleScale * density
    private fun satHeightPx(): Float = 24f * bubbleScale * density
    private fun orbitRadiusPx(): Float = 47f * bubbleScale * density
    private fun shadowPadPx(): Float = 4f * density

    fun getCollapsedBounds(
        cx: Float = anchorCenterX,
        cy: Float = anchorCenterY,
        widthPx: Int = screenW,
        heightPx: Int = screenH
    ): RadialLayoutResult = RadialBubbleLayout.compute(
        anchorCenterX = cx,
        anchorCenterY = cy,
        screenW = widthPx,
        screenH = heightPx,
        topInsetPx = topInsetPx,
        centerDiameterPx = centerDiameterPx(),
        orbitRadiusPx = orbitRadiusPx(),
        satWidthPx = satWidthPx(),
        satHeightPx = satHeightPx(),
        satelliteCount = 0,
        expanded = false,
        marginPx = 8f * density,
        shadowPadPx = shadowPadPx(),
        bottomScanWidthPx = bottomActionWidthPx(),
        bottomScanHeightPx = bottomActionHeightPx(),
        bottomScanGapPx = bottomActionGapPx()
    )

    fun setScreenMetrics(widthPx: Int, heightPx: Int, statusBarPx: Int) {
        screenW = widthPx
        screenH = heightPx
        topInsetPx = statusBarPx
        if (isExpanded) {
            recomputeAndApplyLayout(notifyWindow = true)
        }
    }

    fun setAnchorCenter(centerX: Float, centerY: Float, widthPx: Int = screenW, heightPx: Int = screenH) {
        anchorCenterX = centerX
        anchorCenterY = centerY
        screenW = widthPx
        screenH = heightPx
        recomputeAndApplyLayout(notifyWindow = false)
    }

    fun collapseIfExpanded() {
        if (isExpanded) {
            setExpanded(false)
        }
    }

    private fun getActiveSatellites(): List<TextView> {
        val actions = BubbleSlotPlanner.resolveSatellites(
            bottomAction = bottomActionPref,
            showAuto = showAutoPref,
            showPeek = showPeekPref,
            showEn = showEnPref,
            showFolder = showFolderPref
        )
        return actions.mapNotNull { action ->
            when (action) {
                BubbleBottomAction.SCAN -> quickScanBtn
                BubbleBottomAction.AUTO -> autoBadge
                BubbleBottomAction.PEEK -> peekBadge
                BubbleBottomAction.EN -> enBadge
                BubbleBottomAction.REC -> folderBadge
                BubbleBottomAction.NONE -> null
            }
        }
    }

    private fun recomputeAndApplyLayout(notifyWindow: Boolean) {
        val centerDiameter = centerDiameterPx()
        val bsW = bottomActionWidthPx()
        val bsH = bottomActionHeightPx()
        val bsGap = bottomActionGapPx()
        val satW = satWidthPx()
        val satH = satHeightPx()
        val orbitRadius = orbitRadiusPx()
        val margin = 8f * density
        val shadowPad = shadowPadPx()

        val activeSats = getActiveSatellites()
        val result = RadialBubbleLayout.compute(
            anchorCenterX = anchorCenterX,
            anchorCenterY = anchorCenterY,
            screenW = screenW,
            screenH = screenH,
            topInsetPx = topInsetPx,
            centerDiameterPx = centerDiameter,
            orbitRadiusPx = orbitRadius,
            satWidthPx = satW,
            satHeightPx = satH,
            satelliteCount = activeSats.size,
            expanded = isExpanded,
            marginPx = margin,
            shadowPadPx = shadowPad,
            bottomScanWidthPx = bsW,
            bottomScanHeightPx = bsH,
            bottomScanGapPx = bsGap
        )

        if (notifyWindow) {
            onRequestWindowRelayout(
                result.windowLeft,
                result.windowTop,
                result.windowWidth,
                result.windowHeight
            )
        }

        val cSize = kotlin.math.round(centerDiameter).toInt()
        val cLp = (handleContainer.layoutParams as? LayoutParams) ?: LayoutParams(cSize, cSize)
        cLp.width = cSize
        cLp.height = cSize
        cLp.leftMargin = kotlin.math.round(result.centerLocalX - centerDiameter * 0.5f).toInt()
        cLp.topMargin = kotlin.math.round(result.centerLocalY - centerDiameter * 0.5f).toInt()
        handleContainer.layoutParams = cLp

        val bLoc = result.bottomScanLocal
        if (hasBottomButton() && bLoc != null) {
            val bw = kotlin.math.round(bsW).toInt()
            val bh = kotlin.math.round(bsH).toInt()
            val bLp = (bottomActionBtn.layoutParams as? LayoutParams) ?: LayoutParams(bw, bh)
            bLp.width = bw
            bLp.height = bh
            bLp.leftMargin = kotlin.math.round(bLoc.centerX - bsW * 0.5f).toInt()
            bLp.topMargin = kotlin.math.round(bLoc.centerY - bsH * 0.5f).toInt()
            bottomActionBtn.layoutParams = bLp
            bottomActionBtn.textSize = (8.6f * bubbleScale).coerceIn(7.0f, 11.2f)
            bottomActionBtn.visibility = View.VISIBLE
        } else {
            bottomActionBtn.visibility = View.GONE
        }

        val allSats = listOf(quickScanBtn, autoBadge, peekBadge, enBadge, folderBadge)
        allSats.forEach { it.visibility = View.GONE }

        if (isExpanded) {
            val sW = kotlin.math.round(satW).toInt()
            val sH = kotlin.math.round(satH).toInt()
            for (i in activeSats.indices) {
                val satView = activeSats[i]
                val pt = result.satelliteLocals.getOrNull(i) ?: continue
                val lp = (satView.layoutParams as? LayoutParams) ?: LayoutParams(sW, sH)
                lp.width = sW
                lp.height = sH
                lp.leftMargin = kotlin.math.round(pt.centerX - satW * 0.5f).toInt()
                lp.topMargin = kotlin.math.round(pt.centerY - satH * 0.5f).toInt()
                satView.layoutParams = lp
                satView.textSize = (9.8f * bubbleScale).coerceIn(8.0f, 12.5f)
                satView.visibility = View.VISIBLE
            }
        }
        requestLayout()
    }

    private fun setExpanded(expanded: Boolean) {
        if (isExpanded == expanded) return
        isExpanded = expanded
        recomputeAndApplyLayout(notifyWindow = true)
        if (expanded) {
            for (sat in getActiveSatellites()) {
                sat.scaleX = 0.78f
                sat.scaleY = 0.78f
                sat.alpha = 0f
                sat.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(130L).start()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDragAndTap() {
        var downRawX = 0f
        var downRawY = 0f
        var lastRawX = 0f
        var lastRawY = 0f
        var dragging = false
        var longPressFired = false

        val longPressRunnable = Runnable {
            if (!dragging) {
                longPressFired = true
                if (isExpanded) setExpanded(false)
                onClearLongPressed()
            }
        }

        handleContainer.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    alpha = 1.0f
                    downRawX = event.rawX
                    downRawY = event.rawY
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    dragging = false
                    longPressFired = false
                    v.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val totalDx = event.rawX - downRawX
                    val totalDy = event.rawY - downRawY
                    if (!dragging && (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop)) {
                        dragging = true
                        v.removeCallbacks(longPressRunnable)
                        if (isExpanded) setExpanded(false)
                        onDragStart()
                    }
                    if (dragging) {
                        val dx = (event.rawX - lastRawX).toInt()
                        val dy = (event.rawY - lastRawY).toInt()
                        lastRawX = event.rawX
                        lastRawY = event.rawY
                        if (dx != 0 || dy != 0) onDragBy(dx, dy, event.rawX, event.rawY)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(longPressRunnable)
                    alpha = if (dimmedForInactiveApp) 0.36f else 0.88f
                    if (dragging) {
                        onDragEnd(event.rawX, event.rawY)
                    } else if (!longPressFired) {
                        if (getActiveSatellites().isNotEmpty()) {
                            setExpanded(!isExpanded)
                        } else {
                            onScanClicked()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(longPressRunnable)
                    alpha = if (dimmedForInactiveApp) 0.36f else 0.88f
                    if (dragging) {
                        onDragEnd(event.rawX, event.rawY)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun updateHandleDot() {
        val dotColor = when {
            isRecActive -> Color.parseColor("#FB7185")
            isEnModeActive -> Color.parseColor("#A78BFA")
            isPeekActive -> Color.parseColor("#FBBF24")
            isAutoActive -> Color.parseColor("#34D399")
            else -> Color.TRANSPARENT
        }
        if (dotColor == Color.TRANSPARENT) {
            statusDot.visibility = View.GONE
        } else {
            statusDotBg.setColor(dotColor)
            statusDot.visibility = View.VISIBLE
        }
    }

    private fun updateCenterLabelSize() {
        scanButton.textSize = when {
            isEnModeActive -> (13.5f * bubbleScale).coerceIn(10.5f, 18f)
            else -> (16.5f * bubbleScale).coerceIn(13f, 21f)
        }
    }

    private fun syncBottomActionStyle() {
        val strokePx = (1.1f * density).toInt()
        when (bottomActionPref) {
            BubbleBottomAction.SCAN -> {
                bottomActionBtn.text = "SCAN"
                if (isScanning) {
                    bottomActionBg.setColor(Color.parseColor("#2A2110"))
                    bottomActionBg.setStroke(strokePx, Color.parseColor("#FBBF24"))
                    bottomActionBtn.setTextColor(Color.parseColor("#FBBF24"))
                } else {
                    bottomActionBg.setColor(Color.argb(240, 17, 37, 51))
                    bottomActionBg.setStroke(strokePx, Color.parseColor("#38BDF8"))
                    bottomActionBtn.setTextColor(Color.parseColor("#38BDF8"))
                }
            }
            BubbleBottomAction.PEEK -> {
                if (isPeekActive) {
                    bottomActionBg.setColor(Color.parseColor("#2A2110"))
                    bottomActionBg.setStroke(strokePx, Color.parseColor("#FBBF24"))
                    bottomActionBtn.setTextColor(Color.parseColor("#FBBF24"))
                    bottomActionBtn.text = "PEEK ●"
                } else {
                    bottomActionBg.setColor(Color.argb(238, 18, 21, 27))
                    bottomActionBg.setStroke(strokePx, Color.parseColor("#64748B"))
                    bottomActionBtn.setTextColor(Color.parseColor("#E2E8F0"))
                    bottomActionBtn.text = "PEEK"
                }
            }
            BubbleBottomAction.AUTO -> {
                if (isAutoActive) {
                    bottomActionBg.setColor(Color.parseColor("#0D2B22"))
                    bottomActionBg.setStroke(strokePx, Color.parseColor("#34D399"))
                    bottomActionBtn.setTextColor(Color.parseColor("#34D399"))
                    bottomActionBtn.text = "AUTO ●"
                } else {
                    bottomActionBg.setColor(Color.argb(238, 18, 21, 27))
                    bottomActionBg.setStroke(strokePx, Color.parseColor("#64748B"))
                    bottomActionBtn.setTextColor(Color.parseColor("#E2E8F0"))
                    bottomActionBtn.text = "AUTO"
                }
            }
            BubbleBottomAction.EN -> {
                if (isEnModeActive) {
                    bottomActionBg.setColor(Color.parseColor("#23193E"))
                    bottomActionBg.setStroke(strokePx, Color.parseColor("#A78BFA"))
                    bottomActionBtn.setTextColor(Color.parseColor("#DDD6FE"))
                    bottomActionBtn.text = "EN ●"
                } else {
                    bottomActionBg.setColor(Color.argb(238, 18, 21, 27))
                    bottomActionBg.setStroke(strokePx, Color.parseColor("#64748B"))
                    bottomActionBtn.setTextColor(Color.parseColor("#E2E8F0"))
                    bottomActionBtn.text = "EN"
                }
            }
            BubbleBottomAction.REC -> {
                if (isRecActive) {
                    bottomActionBg.setColor(Color.parseColor("#3B1522"))
                    bottomActionBg.setStroke(strokePx, Color.parseColor("#FB7185"))
                    bottomActionBtn.setTextColor(Color.parseColor("#FDA4AF"))
                    bottomActionBtn.text = if (recCapturedCount > 0) "REC $recCapturedCount" else "REC ●"
                } else {
                    bottomActionBg.setColor(Color.argb(238, 18, 21, 27))
                    bottomActionBg.setStroke(strokePx, Color.parseColor("#64748B"))
                    bottomActionBtn.setTextColor(Color.parseColor("#E2E8F0"))
                    bottomActionBtn.text = "REC"
                }
            }
            BubbleBottomAction.NONE -> Unit
        }
    }

    fun setAppDimmed(dimmed: Boolean) {
        dimmedForInactiveApp = dimmed
        alpha = if (dimmed) 0.36f else 0.88f
    }

    fun setScanningState(scanning: Boolean) {
        isScanning = scanning
        if (scanning) {
            handleBg.setStroke((2.0f * density).toInt(), Color.parseColor("#FBBF24"))
            scanButton.setTextColor(Color.parseColor("#FBBF24"))
            quickScanBtn.setTextColor(Color.parseColor("#FBBF24"))
            quickScanBg.setStroke((1.1f * density).toInt(), Color.parseColor("#FBBF24"))
        } else {
            handleBg.setStroke(
                (1.4f * density).toInt(),
                if (isEnModeActive) Color.parseColor("#A78BFA") else Color.parseColor("#38BDF8")
            )
            scanButton.setTextColor(Color.parseColor("#F3F5F8"))
            quickScanBtn.setTextColor(Color.parseColor("#38BDF8"))
            quickScanBg.setStroke((1.1f * density).toInt(), Color.parseColor("#38BDF8"))
        }
        syncBottomActionStyle()
    }

    fun setAutoState(enabled: Boolean) {
        isAutoActive = enabled
        if (enabled) {
            autoBg.setColor(Color.parseColor("#0D2B22"))
            autoBg.setStroke((1.1f * density).toInt(), Color.parseColor("#34D399"))
            autoBadge.setTextColor(Color.parseColor("#34D399"))
            autoBadge.text = "AUTO ●"
        } else {
            autoBg.setColor(Color.argb(238, 18, 21, 27))
            autoBg.setStroke((1.0f * density).toInt(), Color.parseColor("#242933"))
            autoBadge.setTextColor(Color.parseColor("#9CA3AF"))
            autoBadge.text = "AUTO"
        }
        updateHandleDot()
        syncBottomActionStyle()
    }

    fun setPeekState(enabled: Boolean) {
        isPeekActive = enabled
        if (enabled) {
            peekBg.setColor(Color.parseColor("#2A2110"))
            peekBg.setStroke((1.1f * density).toInt(), Color.parseColor("#FBBF24"))
            peekBadge.setTextColor(Color.parseColor("#FBBF24"))
            peekBadge.text = "PEEK ●"
        } else {
            peekBg.setColor(Color.argb(238, 18, 21, 27))
            peekBg.setStroke((1.0f * density).toInt(), Color.parseColor("#242933"))
            peekBadge.setTextColor(Color.parseColor("#9CA3AF"))
            peekBadge.text = "PEEK"
        }
        updateHandleDot()
        syncBottomActionStyle()
    }

    fun setEnglishModeState(enabled: Boolean) {
        isEnModeActive = enabled
        if (enabled) {
            enBg.setColor(Color.parseColor("#23193E"))
            enBg.setStroke((1.1f * density).toInt(), Color.parseColor("#A78BFA"))
            enBadge.setTextColor(Color.parseColor("#DDD6FE"))
            enBadge.text = "EN ●"
            scanButton.text = "EN"
        } else {
            enBg.setColor(Color.argb(238, 18, 21, 27))
            enBg.setStroke((1.0f * density).toInt(), Color.parseColor("#242933"))
            enBadge.setTextColor(Color.parseColor("#9CA3AF"))
            enBadge.text = "EN"
            scanButton.text = "あ"
        }
        if (!isScanning) {
            handleBg.setStroke(
                (1.4f * density).toInt(),
                if (enabled) Color.parseColor("#A78BFA") else Color.parseColor("#38BDF8")
            )
        }
        updateCenterLabelSize()
        updateHandleDot()
        syncBottomActionStyle()
    }

    fun setRecordingFolderState(active: Boolean, capturedCount: Int = 0) {
        isRecActive = active
        recCapturedCount = if (active) capturedCount else 0
        if (active) {
            folderBg.setColor(Color.parseColor("#3B1522"))
            folderBg.setStroke((1.1f * density).toInt(), Color.parseColor("#FB7185"))
            folderBadge.setTextColor(Color.parseColor("#FDA4AF"))
            folderBadge.text = if (capturedCount > 0) "REC $capturedCount" else "REC ●"
        } else {
            folderBg.setColor(Color.argb(238, 18, 21, 27))
            folderBg.setStroke((1.0f * density).toInt(), Color.parseColor("#242933"))
            folderBadge.setTextColor(Color.parseColor("#9CA3AF"))
            folderBadge.text = "REC"
        }
        updateHandleDot()
        syncBottomActionStyle()
    }

    fun applyAppearancePrefs(
        bottomAction: BubbleBottomAction,
        showAuto: Boolean,
        showPeek: Boolean,
        showEnglish: Boolean,
        scale: Float,
        showFolder: Boolean = OverlayPrefs.isShowFolderBadge(context)
    ) {
        bottomActionPref = bottomAction
        showAutoPref = showAuto
        showPeekPref = showPeek
        showEnPref = showEnglish
        showFolderPref = showFolder
        bubbleScale = scale.coerceIn(0.70f, 1.30f)
        updateCenterLabelSize()
        syncBottomActionStyle()
        recomputeAndApplyLayout(notifyWindow = true)
    }
}
