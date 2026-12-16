package com.furigana.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import kotlin.math.max

/**
 * Clean, lightweight 7-day kanji discovery/activity bar chart rendered natively on Canvas.
 */
class WeeklyActivityChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = context.resources.displayMetrics.density
    private var days: List<DayActivity> = emptyList()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.surface_elevated)
        style = Paint.Style.FILL
    }

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.chart_bar_words_muted)
        style = Paint.Style.FILL
    }

    private val todayBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_cyan)
        style = Paint.Style.FILL
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_muted)
        textSize = 11f * density
        textAlign = Paint.Align.CENTER
    }

    private val todayLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_cyan)
        textSize = 11f * density
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    private val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_secondary)
        textSize = 10f * density
        textAlign = Paint.Align.CENTER
    }

    private val rect = RectF()

    fun setData(data: List<DayActivity>) {
        days = data
        invalidate()
    }

    fun setBarColors(barColor: Int, todayBarColor: Int) {
        barPaint.color = barColor
        todayBarPaint.color = todayBarColor
        todayLabelPaint.color = todayBarColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (days.isEmpty()) return

        val w = width.toFloat()
        val h = height.toFloat()
        val topPad = 18f * density
        val bottomPad = 22f * density
        val chartH = (h - topPad - bottomPad).coerceAtLeast(16f * density)

        val maxVal = max(1, days.maxOf { it.count })
        val colW = w / days.size
        val barW = (colW * 0.42f).coerceIn(14f * density, 28f * density)
        val radius = 6f * density

        for (i in days.indices) {
            val d = days[i]
            val cx = colW * i + colW / 2f
            val left = cx - barW / 2f
            val right = cx + barW / 2f
            val bottom = topPad + chartH

            // Subtle background track
            rect.set(left, topPad, right, bottom)
            canvas.drawRoundRect(rect, radius, radius, trackPaint)

            // Actual bar fill
            if (d.count > 0) {
                val frac = d.count.toFloat() / maxVal.toFloat()
                val fillH = (chartH * frac).coerceAtLeast(8f * density)
                rect.set(left, bottom - fillH, right, bottom)
                canvas.drawRoundRect(rect, radius, radius, if (d.isToday) todayBarPaint else barPaint)
                canvas.drawText(d.count.toString(), cx, bottom - fillH - 5f * density, countPaint)
            } else {
                canvas.drawText("0", cx, bottom - 5f * density, countPaint)
            }

            // Day label
            canvas.drawText(d.label, cx, h - 4f * density, if (d.isToday) todayLabelPaint else labelPaint)
        }
    }
}
