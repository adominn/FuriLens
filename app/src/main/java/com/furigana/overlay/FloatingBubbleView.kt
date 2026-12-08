package com.furigana.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Compact, draggable floating pill with:
 * - Main "あ" button: Tap = Scan Now, Long-Press = Clear Overlay, Drag = Move anywhere
 * - Compact "AUTO" badge: Tap = Toggle Auto-Scan ON/OFF
 */
@SuppressLint("ViewConstructor")
class FloatingBubbleView(
    context: Context,
    private val onScanClicked: () -> Unit,
    private val onClearLongPressed: () -> Unit,
    private val onAutoToggled: () -> Unit,
    private val onPeekToggled: () -> Unit,
    private val onDragBy: (dx: Int, dy: Int) -> Unit
) : LinearLayout(context) {

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val scanButton: TextView
    private val autoBadge: TextView
    private val peekBadge: TextView

    private val scanBg = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.argb(230, 15, 23, 42))
        setStroke((2f * density).toInt(), Color.parseColor("#38BDF8"))
    }

    private val autoBg = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 10f * density
        setColor(Color.argb(220, 30, 41, 59))
        setStroke((1.2f * density).toInt(), Color.parseColor("#475569"))
    }

    private val peekBg = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 10f * density
        setColor(Color.argb(220, 30, 41, 59))
        setStroke((1.2f * density).toInt(), Color.parseColor("#475569"))
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        alpha = 0.84f

        val bubbleSize = (46 * density).toInt()
        scanButton = TextView(context).apply {
            text = "あ"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = scanBg
            elevation = 6f * density
            layoutParams = LayoutParams(bubbleSize, bubbleSize)
        }

        autoBadge = TextView(context).apply {
            text = "AUTO"
            textSize = 9.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.CENTER
            background = autoBg
            setPadding((7 * density).toInt(), (2.5f * density).toInt(), (7 * density).toInt(), (2.5f * density).toInt())
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (4 * density).toInt()
            }
            setOnClickListener { onAutoToggled() }
        }

        peekBadge = TextView(context).apply {
            text = "PEEK"
            textSize = 9.0f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.CENTER
            background = peekBg
            setPadding((7 * density).toInt(), (2.5f * density).toInt(), (7 * density).toInt(), (2.5f * density).toInt())
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (3 * density).toInt()
            }
            setOnClickListener { onPeekToggled() }
        }

        addView(scanButton)
        addView(autoBadge)
        addView(peekBadge)

        setupDragAndTap()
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
                onClearLongPressed()
            }
        }

        scanButton.setOnTouchListener { v, event ->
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
                    }
                    if (dragging) {
                        val dx = (event.rawX - lastRawX).toInt()
                        val dy = (event.rawY - lastRawY).toInt()
                        lastRawX = event.rawX
                        lastRawY = event.rawY
                        if (dx != 0 || dy != 0) onDragBy(dx, dy)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(longPressRunnable)
                    alpha = 0.82f
                    if (!dragging && !longPressFired) {
                        onScanClicked()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(longPressRunnable)
                    alpha = 0.82f
                    true
                }
                else -> false
            }
        }
    }

    fun setScanningState(scanning: Boolean) {
        if (scanning) {
            scanBg.setStroke((2.5f * density).toInt(), Color.parseColor("#FBBF24"))
            scanButton.setTextColor(Color.parseColor("#FBBF24"))
        } else {
            scanBg.setStroke((2f * density).toInt(), Color.parseColor("#38BDF8"))
            scanButton.setTextColor(Color.WHITE)
        }
    }

    fun setAutoState(enabled: Boolean) {
        if (enabled) {
            autoBg.setColor(Color.argb(235, 6, 78, 59))
            autoBg.setStroke((1.5f * density).toInt(), Color.parseColor("#34D399"))
            autoBadge.setTextColor(Color.parseColor("#A7F3D0"))
            autoBadge.text = "AUTO ●"
        } else {
            autoBg.setColor(Color.argb(220, 30, 41, 59))
            autoBg.setStroke((1.2f * density).toInt(), Color.parseColor("#475569"))
            autoBadge.setTextColor(Color.parseColor("#94A3B8"))
            autoBadge.text = "AUTO"
        }
    }

    fun setPeekState(enabled: Boolean) {
        if (enabled) {
            peekBg.setColor(Color.argb(240, 69, 44, 10))
            peekBg.setStroke((1.5f * density).toInt(), Color.parseColor("#FBBF24"))
            peekBadge.setTextColor(Color.parseColor("#FDE68A"))
            peekBadge.text = "PEEK ●"
        } else {
            peekBg.setColor(Color.argb(220, 30, 41, 59))
            peekBg.setStroke((1.2f * density).toInt(), Color.parseColor("#475569"))
            peekBadge.setTextColor(Color.parseColor("#94A3B8"))
            peekBadge.text = "PEEK"
        }
    }
}
