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
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Floating dark popup card shown on top of the game when the user taps a kanji in Peek Mode.
 * Displays kanji, reading, JLPT level, English gloss, TTS audio button, Mark Learned toggle,
 * an inline "Fix Reading" editor, and supports dragging anywhere on screen to peek underneath.
 */
@SuppressLint("ViewConstructor")
class PeekPopupView(
    context: Context,
    private val word: String,
    private val reading: String,
    private val english: String,
    private val jlptLevel: String?,
    private val isMastered: Boolean,
    private val onSpeak: (String) -> Unit,
    private val onToggleMastered: (String, Boolean) -> Unit,
    private val onSaveCustomReading: (String, String) -> Unit,
    private val onRequestKeyboardFocus: (Boolean) -> Unit,
    private val onDragBy: (dx: Int, dy: Int) -> Unit,
    private val onDismiss: () -> Unit
) : LinearLayout(context) {

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var masteredState = isMastered

    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var isDragging = false
    private lateinit var etReadingView: EditText

    init {
        orientation = VERTICAL
        background = GradientDrawable().apply {
            setColor(Color.argb(245, 19, 26, 38))
            cornerRadius = 16f * density
            setStroke((1.5f * density).toInt(), Color.parseColor("#38BDF8"))
        }
        elevation = 10f * density
        val pad = (14 * density).toInt()
        setPadding(pad, (8 * density).toInt(), pad, pad)

        // Subtle drag handle bar at top so user knows the card can be dragged anywhere
        val dragHandle = View(context).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#64748B"))
                cornerRadius = 3f * density
            }
            layoutParams = LayoutParams((38 * density).toInt(), (4 * density).toInt()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = (8 * density).toInt()
            }
        }
        addView(dragHandle)

        // Header row: Kanji + Reading + JLPT + Audio + Close
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val tvWord = TextView(context).apply {
            text = word
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }

        val tvReading = TextView(context).apply {
            text = reading
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#38BDF8"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#163047"))
                cornerRadius = 8f * density
            }
            setPadding((7 * density).toInt(), (2 * density).toInt(), (7 * density).toInt(), (2 * density).toInt())
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = (8 * density).toInt()
            }
        }

        header.addView(tvWord)
        header.addView(tvReading)

        if (!jlptLevel.isNullOrBlank()) {
            val tvJlpt = TextView(context).apply {
                text = jlptLevel
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FBBF24"))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#2B2312"))
                    cornerRadius = 6f * density
                }
                setPadding((6 * density).toInt(), (2 * density).toInt(), (6 * density).toInt(), (2 * density).toInt())
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginStart = (6 * density).toInt()
                }
            }
            header.addView(tvJlpt)
        }

        val spacer = View(context).apply {
            layoutParams = LayoutParams(0, 1, 1f)
        }
        header.addView(spacer)

        val btnAudio = TextView(context).apply {
            text = "🔊"
            textSize = 16f
            setPadding((6 * density).toInt(), (4 * density).toInt(), (6 * density).toInt(), (4 * density).toInt())
            setOnClickListener { onSpeak(reading.ifBlank { word }) }
        }
        val btnClose = TextView(context).apply {
            text = "✕"
            textSize = 16f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding((8 * density).toInt(), (4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt())
            setOnClickListener { onDismiss() }
        }
        header.addView(btnAudio)
        header.addView(btnClose)
        addView(header)

        // English definition
        val tvEng = TextView(context).apply {
            text = english.ifBlank { "(No offline English gloss)" }
            textSize = 13.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (6 * density).toInt()
            }
        }
        addView(tvEng)

        // Inline Fix Reading editor (hidden until "Fix Reading" is tapped)
        val editRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (10 * density).toInt()
            }
        }
        val etReading = EditText(context).apply {
            setText(reading)
            hint = "Hiragana (e.g. てまり)"
            textSize = 13.5f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0B0F17"))
                cornerRadius = 8f * density
                setStroke((1f * density).toInt(), Color.parseColor("#334155"))
            }
            setPadding((10 * density).toInt(), (7 * density).toInt(), (10 * density).toInt(), (7 * density).toInt())
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        etReadingView = etReading
        val btnSaveFix = makeChipBtn("Save", Color.parseColor("#38BDF8"), Color.parseColor("#07131E")) {
            val newReading = etReading.text.toString().trim()
            if (newReading.isNotEmpty()) {
                onSaveCustomReading(word, newReading)
            }
        }
        editRow.addView(etReading)
        editRow.addView(btnSaveFix)
        addView(editRow)

        // Action row: Mark Learned + Fix Reading
        val actions = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.END
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (10 * density).toInt()
            }
        }

        val btnLearned = makeChipBtn(
            if (masteredState) "✓ Learned" else "Mark Learned",
            if (masteredState) Color.parseColor("#0D332B") else Color.parseColor("#1B2436"),
            if (masteredState) Color.parseColor("#34D399") else Color.parseColor("#E2E8F0")
        ) {}
        btnLearned.setOnClickListener {
            masteredState = !masteredState
            btnLearned.text = if (masteredState) "✓ Learned" else "Mark Learned"
            (btnLearned.background as? GradientDrawable)?.setColor(
                if (masteredState) Color.parseColor("#0D332B") else Color.parseColor("#1B2436")
            )
            btnLearned.setTextColor(
                if (masteredState) Color.parseColor("#34D399") else Color.parseColor("#E2E8F0")
            )
            onToggleMastered(word, masteredState)
        }

        val btnFix = makeChipBtn("✎ Fix Reading", Color.parseColor("#1B2436"), Color.parseColor("#FBBF24")) {
            editRow.visibility = View.VISIBLE
            onRequestKeyboardFocus(true)
            etReading.requestFocus()
            etReading.selectAll()
        }

        actions.addView(btnFix)
        actions.addView(btnLearned)
        addView(actions)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        // Don't hijack cursor drags inside the inline reading EditText
        if (::etReadingView.isInitialized && etReadingView.isShown) {
            val loc = IntArray(2)
            etReadingView.getLocationOnScreen(loc)
            if (ev.rawX >= loc[0] && ev.rawX <= loc[0] + etReadingView.width &&
                ev.rawY >= loc[1] && ev.rawY <= loc[1] + etReadingView.height
            ) {
                return false
            }
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                lastRawX = ev.rawX
                lastRawY = ev.rawY
                isDragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(ev.rawX - downRawX) > touchSlop || abs(ev.rawY - downRawY) > touchSlop) {
                    isDragging = true
                    lastRawX = ev.rawX
                    lastRawY = ev.rawY
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                isDragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isDragging && (abs(event.rawX - downRawX) > touchSlop || abs(event.rawY - downRawY) > touchSlop)) {
                    isDragging = true
                }
                if (isDragging) {
                    val dx = (event.rawX - lastRawX).toInt()
                    val dy = (event.rawY - lastRawY).toInt()
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    if (dx != 0 || dy != 0) onDragBy(dx, dy)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun makeChipBtn(label: String, bg: Int, fg: Int, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(fg)
            background = GradientDrawable().apply {
                setColor(bg)
                cornerRadius = 9f * density
            }
            setPadding((11 * density).toInt(), (6 * density).toInt(), (11 * density).toInt(), (6 * density).toInt())
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = (6 * density).toInt()
            }
            setOnClickListener { onClick() }
        }
    }
}
