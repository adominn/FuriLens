package com.furigana.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Interactive 1:1 physical-scale Live Preview for the Floating Radial Bubble inside Settings.
 * Always renders over a dark game-backdrop box so users can tune exact bubble size,
 * pick which quick button stays pinned beneath the bubble, and toggle radial menu badges
 * without leaving FuriLens.
 */
class BubblePreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    private val density = context.resources.displayMetrics.density

    private var previewScale = OverlayPrefs.getBubbleScale(context)
    private var bottomAction = OverlayPrefs.getBubbleBottomAction(context)
    private var showAuto = OverlayPrefs.isShowAutoBadge(context)
    private var showPeek = OverlayPrefs.isShowPeekBadge(context)
    private var showEn = OverlayPrefs.isShowEnglishBadge(context)
    private var showFolder = OverlayPrefs.isShowFolderBadge(context)
    private var previewExpanded = true

    private val captionView: TextView
    private val handleContainer: FrameLayout
    private val scanLabel: TextView
    private val statusDot: View
    private val bottomActionBtn: TextView
    private val bottomActionBg: GradientDrawable
    private val quickScanBtn: TextView
    private val autoBadge: TextView
    private val peekBadge: TextView
    private val enBadge: TextView
    private val folderBadge: TextView

    init {
        clipChildren = false
        clipToPadding = false
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 12f * density
            setColor(Color.parseColor("#111827"))
            setStroke((1f * density).toInt(), Color.parseColor("#242933"))
        }

        captionView = TextView(context).apply {
            text = "Actual size · Tap あ to toggle"
            textSize = 11f
            setTextColor(Color.parseColor("#9CA3AF"))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = (10 * density).toInt()
                topMargin = (7 * density).toInt()
            }
        }

        handleContainer = FrameLayout(context).apply {
            elevation = 6f * density
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(238, 18, 21, 27))
                setStroke((1.4f * density).toInt(), Color.parseColor("#38BDF8"))
            }
            setOnClickListener {
                previewExpanded = !previewExpanded
                layoutBubbleInBox()
            }
        }

        scanLabel = TextView(context).apply {
            text = "あ"
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F3F5F8"))
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        val dotSize = (5.5f * density).toInt()
        statusDot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#34D399"))
            }
            layoutParams = LayoutParams(dotSize, dotSize).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                bottomMargin = (4.5f * density).toInt()
                marginEnd = (4.5f * density).toInt()
            }
        }
        handleContainer.addView(scanLabel)
        handleContainer.addView(statusDot)

        bottomActionBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 11f * density
            setColor(Color.argb(240, 17, 37, 51))
            setStroke((1.1f * density).toInt(), Color.parseColor("#38BDF8"))
        }

        bottomActionBtn = TextView(context).apply {
            text = "SCAN"
            isSingleLine = true
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#38BDF8"))
            gravity = Gravity.CENTER
            background = bottomActionBg
        }

        quickScanBtn = makePill("Scan", "#38BDF8", "#112533", "#38BDF8")
        autoBadge = makePill("AUTO ●", "#34D399", "#0D2B22", "#34D399")
        peekBadge = makePill("PEEK", "#9CA3AF", "#EC12151B", "#242933")
        enBadge = makePill("EN", "#9CA3AF", "#EC12151B", "#242933")
        folderBadge = makePill("REC ●", "#FDA4AF", "#3B1522", "#FB7185")

        addView(captionView)
        addView(quickScanBtn)
        addView(autoBadge)
        addView(peekBadge)
        addView(enBadge)
        addView(folderBadge)
        addView(bottomActionBtn)
        addView(handleContainer)
    }

    @SuppressLint("Range")
    private fun makePill(label: String, textHex: String, fillHex: String, strokeHex: String): TextView =
        TextView(context).apply {
            text = label
            isSingleLine = true
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(textHex))
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14f * density
                setColor(Color.parseColor(fillHex))
                setStroke((1.0f * density).toInt(), Color.parseColor(strokeHex))
            }
            visibility = View.GONE
        }

    fun updatePreview(
        scale: Float,
        bottomButtonAction: BubbleBottomAction,
        showAutoBadge: Boolean,
        showPeekBadge: Boolean,
        showEnBadge: Boolean,
        showFolderBadge: Boolean = showFolder
    ) {
        previewScale = scale.coerceIn(0.70f, 1.30f)
        bottomAction = bottomButtonAction
        showAuto = showAutoBadge
        showPeek = showPeekBadge
        showEn = showEnBadge
        showFolder = showFolderBadge
        applyBottomActionPreviewStyle()
        layoutBubbleInBox()
    }

    private fun applyBottomActionPreviewStyle() {
        val strokePx = (1.1f * density).toInt()
        when (bottomAction) {
            BubbleBottomAction.SCAN -> {
                bottomActionBtn.text = "SCAN"
                bottomActionBtn.setTextColor(Color.parseColor("#38BDF8"))
                bottomActionBg.setColor(Color.argb(240, 17, 37, 51))
                bottomActionBg.setStroke(strokePx, Color.parseColor("#38BDF8"))
            }
            BubbleBottomAction.PEEK -> {
                bottomActionBtn.text = "PEEK"
                bottomActionBtn.setTextColor(Color.parseColor("#FBBF24"))
                bottomActionBg.setColor(Color.parseColor("#2A2110"))
                bottomActionBg.setStroke(strokePx, Color.parseColor("#FBBF24"))
            }
            BubbleBottomAction.AUTO -> {
                bottomActionBtn.text = "AUTO ●"
                bottomActionBtn.setTextColor(Color.parseColor("#34D399"))
                bottomActionBg.setColor(Color.parseColor("#0D2B22"))
                bottomActionBg.setStroke(strokePx, Color.parseColor("#34D399"))
            }
            BubbleBottomAction.EN -> {
                bottomActionBtn.text = "EN"
                bottomActionBtn.setTextColor(Color.parseColor("#DDD6FE"))
                bottomActionBg.setColor(Color.parseColor("#23193E"))
                bottomActionBg.setStroke(strokePx, Color.parseColor("#A78BFA"))
            }
            BubbleBottomAction.REC -> {
                bottomActionBtn.text = "REC ●"
                bottomActionBtn.setTextColor(Color.parseColor("#FDA4AF"))
                bottomActionBg.setColor(Color.parseColor("#3B1522"))
                bottomActionBg.setStroke(strokePx, Color.parseColor("#FB7185"))
            }
            BubbleBottomAction.NONE -> Unit
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post {
            applyBottomActionPreviewStyle()
            layoutBubbleInBox()
        }
    }

    private fun layoutBubbleInBox() {
        val boxW = width
        val boxH = height
        if (boxW <= 0 || boxH <= 0) return

        val hasBottom = BubbleSlotPlanner.hasBottomButton(bottomAction)
        val centerDiameter = 44f * previewScale * density
        val bsW = if (hasBottom) 46f * previewScale * density else 0f
        val bsH = if (hasBottom) 19f * previewScale * density else 0f
        val bsGap = if (hasBottom) 2.5f * previewScale * density else 0f
        val satW = 45f * previewScale * density
        val satH = 24f * previewScale * density
        val orbitRadius = 47f * previewScale * density

        val activeSats = BubbleSlotPlanner.resolveSatellites(
            bottomAction = bottomAction,
            showAuto = showAuto,
            showPeek = showPeek,
            showEn = showEn,
            showFolder = showFolder
        ).mapNotNull { action ->
            when (action) {
                BubbleBottomAction.SCAN -> quickScanBtn
                BubbleBottomAction.AUTO -> autoBadge
                BubbleBottomAction.PEEK -> peekBadge
                BubbleBottomAction.EN -> enBadge
                BubbleBottomAction.REC -> folderBadge
                BubbleBottomAction.NONE -> null
            }
        }

        val anchorX = boxW * 0.5f
        val anchorY = boxH * 0.56f
        val result = RadialBubbleLayout.compute(
            anchorCenterX = anchorX,
            anchorCenterY = anchorY,
            screenW = boxW,
            screenH = boxH,
            topInsetPx = (24 * density).toInt(),
            centerDiameterPx = centerDiameter,
            orbitRadiusPx = orbitRadius,
            satWidthPx = satW,
            satHeightPx = satH,
            satelliteCount = activeSats.size,
            expanded = previewExpanded && activeSats.isNotEmpty(),
            marginPx = 8f * density,
            shadowPadPx = 4f * density,
            bottomScanWidthPx = bsW,
            bottomScanHeightPx = bsH,
            bottomScanGapPx = bsGap
        )

        scanLabel.textSize = (16.5f * previewScale).coerceIn(13f, 21f)
        statusDot.visibility = if (showAuto || showPeek || showEn || showFolder || hasBottom) View.VISIBLE else View.GONE

        val cSize = kotlin.math.round(centerDiameter).toInt()
        handleContainer.layoutParams = (handleContainer.layoutParams as LayoutParams).apply {
            width = cSize
            height = cSize
            leftMargin = kotlin.math.round(result.windowLeft + result.centerLocalX - centerDiameter * 0.5f).toInt()
            topMargin = kotlin.math.round(result.windowTop + result.centerLocalY - centerDiameter * 0.5f).toInt()
        }

        val bLoc = result.bottomScanLocal
        if (hasBottom && bLoc != null) {
            val bw = kotlin.math.round(bsW).toInt()
            val bh = kotlin.math.round(bsH).toInt()
            bottomActionBtn.textSize = (8.6f * previewScale).coerceIn(7.0f, 11.2f)
            bottomActionBtn.layoutParams = (bottomActionBtn.layoutParams as LayoutParams).apply {
                width = bw
                height = bh
                leftMargin = kotlin.math.round(result.windowLeft + bLoc.centerX - bsW * 0.5f).toInt()
                topMargin = kotlin.math.round(result.windowTop + bLoc.centerY - bsH * 0.5f).toInt()
            }
            bottomActionBtn.visibility = View.VISIBLE
        } else {
            bottomActionBtn.visibility = View.GONE
        }

        listOf(quickScanBtn, autoBadge, peekBadge, enBadge, folderBadge).forEach { it.visibility = View.GONE }
        if (previewExpanded) {
            val sW = kotlin.math.round(satW).toInt()
            val sH = kotlin.math.round(satH).toInt()
            for (i in activeSats.indices) {
                val sat = activeSats[i]
                val pt = result.satelliteLocals.getOrNull(i) ?: continue
                sat.textSize = (9.8f * previewScale).coerceIn(8.0f, 12.5f)
                sat.layoutParams = (sat.layoutParams as LayoutParams).apply {
                    width = sW
                    height = sH
                    leftMargin = kotlin.math.round(result.windowLeft + pt.centerX - satW * 0.5f).toInt()
                    topMargin = kotlin.math.round(result.windowTop + pt.centerY - satH * 0.5f).toInt()
                }
                sat.visibility = View.VISIBLE
            }
        }
        captionView.text = if (previewExpanded) {
            "Actual size · Tap あ to preview collapsed"
        } else {
            "Actual size · Tap あ to preview radial menu"
        }
        requestLayout()
    }
}
