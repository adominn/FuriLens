package com.furigana.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Interactive full-screen overlay for visually positioning and resizing the
 * Focus Scan Zone directly on top of Gakumas (or any game).
 */
@SuppressLint("ViewConstructor")
class ScanRegionOverlayView(
    context: Context,
    initialFractions: FloatArray,
    private val onSaved: (left: Float, top: Float, right: Float, bottom: Float) -> Unit,
    private val onCancelled: () -> Unit
) : FrameLayout(context) {

    private val density = context.resources.displayMetrics.density
    private var leftFrac = initialFractions[0]
    private var topFrac = initialFractions[1]
    private var rightFrac = initialFractions[2]
    private var bottomFrac = initialFractions[3]

    private val dimPaint = Paint().apply {
        color = Color.argb(145, 5, 8, 16)
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.FILL
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13f * density
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    private enum class DragMode { NONE, MOVE, LEFT, TOP, RIGHT, BOTTOM, TL, TR, BL, BR }

    private var dragMode = DragMode.NONE
    private var lastX = 0f
    private var lastY = 0f
    private val boxRect = RectF()

    init {
        setWillNotDraw(false)
        addActionBar()
    }

    private fun addActionBar() {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 19, 26, 38))
                cornerRadius = 16f * density
                setStroke((1f * density).toInt(), Color.parseColor("#38BDF8"))
            }
            setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
        }

        val btnReset = makePillButton("Default", Color.parseColor("#334155"), Color.WHITE) {
            leftFrac = 0.02f; topFrac = 0.38f; rightFrac = 0.98f; bottomFrac = 0.98f
            invalidate()
        }
        val btnCancel = makePillButton("Cancel", Color.parseColor("#334155"), Color.parseColor("#CBD5E1")) {
            onCancelled()
        }
        val btnSave = makePillButton("Save Zone", Color.parseColor("#38BDF8"), Color.parseColor("#07131E")) {
            onSaved(leftFrac, topFrac, rightFrac, bottomFrac)
        }

        bar.addView(btnReset)
        bar.addView(btnCancel)
        bar.addView(btnSave)

        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = (44 * density).toInt()
        }
        addView(bar, lp)
    }

    private fun makePillButton(label: String, bgColor: Int, txtColor: Int, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(txtColor)
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = 10f * density
            }
            setPadding((14 * density).toInt(), (8 * density).toInt(), (14 * density).toInt(), (8 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = (4 * density).toInt()
                marginEnd = (4 * density).toInt()
            }
            setOnClickListener { onClick() }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        boxRect.set(w * leftFrac, h * topFrac, w * rightFrac, h * bottomFrac)

        // Dim regions outside the focus scan box
        canvas.drawRect(0f, 0f, w, boxRect.top, dimPaint)
        canvas.drawRect(0f, boxRect.bottom, w, h, dimPaint)
        canvas.drawRect(0f, boxRect.top, boxRect.left, boxRect.bottom, dimPaint)
        canvas.drawRect(boxRect.right, boxRect.top, w, boxRect.bottom, dimPaint)

        // Cyan frame + 4 corner handles
        canvas.drawRect(boxRect, borderPaint)
        val hr = 9f * density
        canvas.drawCircle(boxRect.left, boxRect.top, hr, handlePaint)
        canvas.drawCircle(boxRect.right, boxRect.top, hr, handlePaint)
        canvas.drawCircle(boxRect.left, boxRect.bottom, hr, handlePaint)
        canvas.drawCircle(boxRect.right, boxRect.bottom, hr, handlePaint)

        canvas.drawText(
            "Drag box or corners over dialogue / cards",
            boxRect.centerX(),
            boxRect.centerY(),
            hintPaint
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val x = event.x
        val y = event.y
        val hit = 34f * density

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = x
                lastY = y
                boxRect.set(w * leftFrac, h * topFrac, w * rightFrac, h * bottomFrac)
                val nearL = abs(x - boxRect.left) <= hit
                val nearR = abs(x - boxRect.right) <= hit
                val nearT = abs(y - boxRect.top) <= hit
                val nearB = abs(y - boxRect.bottom) <= hit

                dragMode = when {
                    nearL && nearT -> DragMode.TL
                    nearR && nearT -> DragMode.TR
                    nearL && nearB -> DragMode.BL
                    nearR && nearB -> DragMode.BR
                    nearL && y in boxRect.top..boxRect.bottom -> DragMode.LEFT
                    nearR && y in boxRect.top..boxRect.bottom -> DragMode.RIGHT
                    nearT && x in boxRect.left..boxRect.right -> DragMode.TOP
                    nearB && x in boxRect.left..boxRect.right -> DragMode.BOTTOM
                    boxRect.contains(x, y) -> DragMode.MOVE
                    else -> DragMode.NONE
                }
                return dragMode != DragMode.NONE
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragMode == DragMode.NONE) return false
                val dx = (x - lastX) / w
                val dy = (y - lastY) / h
                lastX = x
                lastY = y
                val minSpan = 0.16f

                when (dragMode) {
                    DragMode.MOVE -> {
                        val bw = rightFrac - leftFrac
                        val bh = bottomFrac - topFrac
                        leftFrac = (leftFrac + dx).coerceIn(0f, 1f - bw)
                        topFrac = (topFrac + dy).coerceIn(0f, 1f - bh)
                        rightFrac = leftFrac + bw
                        bottomFrac = topFrac + bh
                    }
                    DragMode.LEFT -> leftFrac = (leftFrac + dx).coerceIn(0f, rightFrac - minSpan)
                    DragMode.RIGHT -> rightFrac = (rightFrac + dx).coerceIn(leftFrac + minSpan, 1f)
                    DragMode.TOP -> topFrac = (topFrac + dy).coerceIn(0f, bottomFrac - minSpan)
                    DragMode.BOTTOM -> bottomFrac = (bottomFrac + dy).coerceIn(topFrac + minSpan, 1f)
                    DragMode.TL -> {
                        leftFrac = (leftFrac + dx).coerceIn(0f, rightFrac - minSpan)
                        topFrac = (topFrac + dy).coerceIn(0f, bottomFrac - minSpan)
                    }
                    DragMode.TR -> {
                        rightFrac = (rightFrac + dx).coerceIn(leftFrac + minSpan, 1f)
                        topFrac = (topFrac + dy).coerceIn(0f, bottomFrac - minSpan)
                    }
                    DragMode.BL -> {
                        leftFrac = (leftFrac + dx).coerceIn(0f, rightFrac - minSpan)
                        bottomFrac = (bottomFrac + dy).coerceIn(topFrac + minSpan, 1f)
                    }
                    DragMode.BR -> {
                        rightFrac = (rightFrac + dx).coerceIn(leftFrac + minSpan, 1f)
                        bottomFrac = (bottomFrac + dy).coerceIn(topFrac + minSpan, 1f)
                    }
                    DragMode.NONE -> {}
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragMode = DragMode.NONE
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
