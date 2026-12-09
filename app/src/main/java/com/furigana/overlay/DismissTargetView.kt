package com.furigana.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Bottom-center "✕ Close" drop target shown while dragging the floating あ bubble.
 * Highlights with a subtle scale-up + haptic buzz when the bubble hovers over it.
 */
class DismissTargetView(context: Context) : FrameLayout(context) {

    private val density = context.resources.displayMetrics.density
    private var isHighlighted = false

    private val pillBg = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 28f * density
        setColor(Color.argb(218, 127, 29, 29))
        setStroke((1.5f * density).toInt(), Color.parseColor("#F87171"))
    }

    private val pillLabel = TextView(context).apply {
        text = "✕  Close"
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        background = pillBg
        elevation = 8f * density
        setPadding(
            (24 * density).toInt(),
            (12 * density).toInt(),
            (24 * density).toInt(),
            (12 * density).toInt()
        )
        layoutParams = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
    }

    init {
        clipChildren = false
        clipToPadding = false
        val pad = (12 * density).toInt()
        setPadding(pad, pad, pad, pad)
        addView(pillLabel)
    }

    fun setHighlighted(highlighted: Boolean) {
        if (isHighlighted == highlighted) return
        isHighlighted = highlighted
        if (highlighted) {
            pillBg.setColor(Color.argb(248, 220, 38, 38))
            pillBg.setStroke((2f * density).toInt(), Color.parseColor("#FECACA"))
            pillLabel.animate().scaleX(1.12f).scaleY(1.12f).setDuration(110).start()
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        } else {
            pillBg.setColor(Color.argb(218, 127, 29, 29))
            pillBg.setStroke((1.5f * density).toInt(), Color.parseColor("#F87171"))
            pillLabel.animate().scaleX(1.0f).scaleY(1.0f).setDuration(110).start()
        }
    }
}
