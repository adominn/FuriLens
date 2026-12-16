package com.furigana.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

data class PeekEntryPage(
    val word: String,
    val reading: String,
    val english: String,
    val jlptLevel: String?,
    var isMastered: Boolean,
    val isStandaloneKanji: Boolean = false,
    val onReadings: List<String> = emptyList(),
    val kunReadings: List<String> = emptyList(),
    val altWordReadings: List<String> = emptyList()
)

/**
 * Floating dark popup card shown on top of the game when the user taps a kanji in Peek Mode.
 * Displays kanji, reading, JLPT level, English gloss, TTS audio button, Mark Learned toggle,
 * an inline "Fix Reading" editor, a Left/Right breakdown pager when tapping multi-kanji compounds,
 * and supports dragging anywhere on screen to peek underneath.
 */
@SuppressLint("ViewConstructor")
class PeekPopupView(
    context: Context,
    pagesInput: List<PeekEntryPage>,
    private val sourceSentence: String = "",
    private val onSpeak: (String) -> Unit,
    private val onToggleMastered: (String, Boolean) -> Unit,
    private val onSaveCustomReading: (String, String) -> Unit,
    private val onExportAnki: (PeekEntryPage, String) -> Unit = { _, _ -> },
    private val onRequestBreakdown: (String, (List<SentenceTokenInfo>) -> Unit) -> Unit = { _, cb -> cb(emptyList()) },
    private val onRequestAiExplain: (String, PeekEntryPage, (Result<GrammarExplanation>) -> Unit) -> Unit = { _, _, cb ->
        cb(Result.failure(IllegalStateException("NO_API_KEY")))
    },
    private val onRequestKeyboardFocus: (Boolean) -> Unit,
    private val onDragBy: (dx: Int, dy: Int) -> Unit,
    private val onDismiss: () -> Unit
) : LinearLayout(context) {

    private val pages: List<PeekEntryPage> = pagesInput.ifEmpty {
        listOf(PeekEntryPage("", "", "", null, isMastered = false))
    }
    private var currentPageIndex = 0

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var isDragging = false

    private val tvWord: TextView
    private val tvReading: TextView
    private val tvJlpt: TextView
    private val tvOtherReadings: TextView
    private val tvEng: TextView
    private val tvPagerLabel: TextView
    private val btnLearned: TextView
    private val btnAnki: TextView
    private val btnBreakdown: TextView
    private val btnAiExplain: TextView
    private val breakdownDrawer: LinearLayout
    private val tokenScrollView: HorizontalScrollView
    private val tokenChipRow: LinearLayout
    private val tvTokenDetail: TextView
    private val explainDrawer: LinearLayout
    private val tvExplainBody: TextView
    private var breakdownLoaded = false
    private var explainLoadedForWord: String? = null
    private val editRow: LinearLayout
    private val etReadingView: EditText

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

        tvWord = TextView(context).apply {
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }

        tvReading = TextView(context).apply {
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

        tvJlpt = TextView(context).apply {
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

        header.addView(tvWord)
        header.addView(tvReading)
        header.addView(tvJlpt)

        val spacer = View(context).apply {
            layoutParams = LayoutParams(0, 1, 1f)
        }
        header.addView(spacer)

        val btnAudio = TextView(context).apply {
            text = "🔊"
            textSize = 16f
            setPadding((6 * density).toInt(), (4 * density).toInt(), (6 * density).toInt(), (4 * density).toInt())
            setOnClickListener {
                val cur = pages[currentPageIndex]
                onSpeak(cur.reading.ifBlank { cur.word })
            }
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

        // Other On/Kun or alternate word readings
        tvOtherReadings = TextView(context).apply {
            textSize = 12f
            visibility = View.GONE
            setLineSpacing(2f * density, 1f)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (5 * density).toInt()
            }
        }
        addView(tvOtherReadings)

        // English definition
        tvEng = TextView(context).apply {
            textSize = 13.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (6 * density).toInt()
            }
        }
        addView(tvEng)

        // Compound kanji breakdown pager bar (shown whenever word has 2+ kanji)
        tvPagerLabel = TextView(context).apply {
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        if (pages.size > 1) {
            val pagerBar = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#0E1522"))
                    cornerRadius = 10f * density
                    setStroke((1f * density).toInt(), Color.parseColor("#222E42"))
                }
                setPadding((6 * density).toInt(), (4 * density).toInt(), (6 * density).toInt(), (4 * density).toInt())
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (8 * density).toInt()
                }
            }

            val btnPrev = makePagerArrow("◀") {
                currentPageIndex = (currentPageIndex - 1 + pages.size) % pages.size
                bindCurrentPage()
            }
            val btnNext = makePagerArrow("▶") {
                currentPageIndex = (currentPageIndex + 1) % pages.size
                bindCurrentPage()
            }

            pagerBar.addView(btnPrev)
            pagerBar.addView(tvPagerLabel)
            pagerBar.addView(btnNext)
            addView(pagerBar)
        }

        // Inline Fix Reading editor (hidden until "Fix Reading" is tapped)
        editRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (10 * density).toInt()
            }
        }
        val etReading = EditText(context).apply {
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
                onSaveCustomReading(pages[currentPageIndex].word, newReading)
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

        btnLearned = makeChipBtn("", Color.parseColor("#1B2436"), Color.parseColor("#E2E8F0")) {}
        btnLearned.setOnClickListener {
            val cur = pages[currentPageIndex]
            cur.isMastered = !cur.isMastered
            updateLearnedButtonUi(cur.isMastered)
            onToggleMastered(cur.word, cur.isMastered)
        }

        val btnFix = makeChipBtn("✎ Fix Reading", Color.parseColor("#1B2436"), Color.parseColor("#FBBF24")) {
            editRow.visibility = View.VISIBLE
            onRequestKeyboardFocus(true)
            etReading.setText(pages[currentPageIndex].reading)
            etReading.requestFocus()
            etReading.selectAll()
        }

        actions.addView(btnFix)
        actions.addView(btnLearned)
        addView(actions)

        // Phase 3 Study Strip: + Anki · Breakdown (Offline Kuromoji) · ✨ Explain (Optional BYOK Gemini)
        val studyStrip = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.START
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (8 * density).toInt()
            }
        }

        btnAnki = makeCompactToolChip("+ Anki", Color.parseColor("#0D2B22"), Color.parseColor("#34D399"), Color.parseColor("#1D5A47")) {
            val cur = pages[currentPageIndex]
            onExportAnki(cur, sourceSentence)
            btnAnki.text = "✓ Anki"
        }
        btnBreakdown = makeCompactToolChip("Breakdown", Color.parseColor("#112533"), Color.parseColor("#38BDF8"), Color.parseColor("#1F4660")) {
            toggleBreakdownDrawer()
        }
        btnAiExplain = makeCompactToolChip("✨ Explain", Color.parseColor("#23193E"), Color.parseColor("#C4B5FD"), Color.parseColor("#4C3882")) {
            toggleAiExplainDrawer()
        }

        studyStrip.addView(btnAnki)
        studyStrip.addView(btnBreakdown)
        studyStrip.addView(btnAiExplain)
        addView(studyStrip)

        // Slice 3 Drawer: Offline Kuromoji Sentence & Particle Breakdown
        breakdownDrawer = LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0C121D"))
                cornerRadius = 10f * density
                setStroke((1f * density).toInt(), Color.parseColor("#1E3348"))
            }
            setPadding((9 * density).toInt(), (8 * density).toInt(), (9 * density).toInt(), (8 * density).toInt())
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (8 * density).toInt()
            }
        }
        tokenChipRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tokenScrollView = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(tokenChipRow)
        }
        tvTokenDetail = TextView(context).apply {
            textSize = 11.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            setLineSpacing(2f * density, 1f)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (6 * density).toInt()
            }
        }
        breakdownDrawer.addView(tokenScrollView)
        breakdownDrawer.addView(tvTokenDetail)
        addView(breakdownDrawer)

        // Slice 4 Drawer: Optional BYOK Gemini ✨ Explain
        explainDrawer = LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#18132B"))
                cornerRadius = 10f * density
                setStroke((1f * density).toInt(), Color.parseColor("#4C3882"))
            }
            setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (8 * density).toInt()
            }
        }
        tvExplainBody = TextView(context).apply {
            textSize = 11.8f
            setTextColor(Color.parseColor("#E2E8F0"))
            setLineSpacing(2.5f * density, 1f)
        }
        explainDrawer.addView(tvExplainBody)
        addView(explainDrawer)

        bindCurrentPage()
    }

    private fun bindCurrentPage() {
        val page = pages[currentPageIndex]
        tvWord.text = page.word
        tvReading.text = page.reading.ifBlank { "—" }

        if (!page.jlptLevel.isNullOrBlank()) {
            tvJlpt.text = page.jlptLevel
            tvJlpt.visibility = View.VISIBLE
        } else {
            tvJlpt.visibility = View.GONE
        }

        bindOtherReadings(page)

        tvEng.text = page.english.ifBlank { "(No offline English gloss)" }

        if (pages.size > 1) {
            tvPagerLabel.text = if (!page.isStandaloneKanji) {
                "Compound Word · ${currentPageIndex + 1} / ${pages.size}"
            } else {
                "Kanji '${page.word}' · ${currentPageIndex + 1} / ${pages.size}"
            }
            tvPagerLabel.setTextColor(
                if (page.isStandaloneKanji) Color.parseColor("#38BDF8") else Color.parseColor("#CBD5E1")
            )
        }

        if (editRow.visibility == View.VISIBLE) {
            editRow.visibility = View.GONE
            onRequestKeyboardFocus(false)
        }
        etReadingView.setText(page.reading)
        btnAnki.text = "+ Anki"
        updateLearnedButtonUi(page.isMastered)
    }

    private fun toggleBreakdownDrawer() {
        val opening = breakdownDrawer.visibility != View.VISIBLE
        if (!opening) {
            breakdownDrawer.visibility = View.GONE
            return
        }
        explainDrawer.visibility = View.GONE
        breakdownDrawer.visibility = View.VISIBLE
        if (breakdownLoaded) return

        val sentenceToAnalyze = sourceSentence.ifBlank { pages[currentPageIndex].word }
        tvTokenDetail.text = "Analyzing \"$sentenceToAnalyze\" offline..."
        onRequestBreakdown(sentenceToAnalyze) { tokens ->
            breakdownLoaded = true
            tokenChipRow.removeAllViews()
            if (tokens.isEmpty()) {
                tvTokenDetail.text = "No tokens available for this span."
                return@onRequestBreakdown
            }
            val currentWord = pages[0].word
            var initialIdx = tokens.indexOfFirst { it.surface == currentWord || it.baseForm == currentWord }
            if (initialIdx < 0) initialIdx = 0

            val chipViews = ArrayList<TextView>(tokens.size)
            fun selectChip(idx: Int) {
                for (i in chipViews.indices) {
                    val active = i == idx
                    val tok = tokens[i]
                    val (bgCol, strokeCol) = tokenColors(tok.category, active)
                    (chipViews[i].background as? GradientDrawable)?.apply {
                        setColor(bgCol)
                        setStroke((1.1f * density).toInt(), strokeCol)
                    }
                }
                tvTokenDetail.text = KuromojiSentenceBreakdown.formatDetailLine(tokens[idx])
            }

            for (i in tokens.indices) {
                val tok = tokens[i]
                val (bgCol, strokeCol) = tokenColors(tok.category, i == initialIdx)
                val chip = TextView(context).apply {
                    text = "${tok.surface} · ${tok.posLabel}"
                    textSize = 11f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.parseColor("#F1F5F9"))
                    background = GradientDrawable().apply {
                        setColor(bgCol)
                        cornerRadius = 8f * density
                        setStroke((1.1f * density).toInt(), strokeCol)
                    }
                    setPadding((8 * density).toInt(), (4 * density).toInt(), (8 * density).toInt(), (4 * density).toInt())
                    layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = (6 * density).toInt()
                    }
                    setOnClickListener { selectChip(i) }
                }
                chipViews.add(chip)
                tokenChipRow.addView(chip)
            }
            selectChip(initialIdx)
        }
    }

    private fun tokenColors(category: TokenPosCategory, selected: Boolean): Pair<Int, Int> {
        if (selected) return Color.parseColor("#16405C") to Color.parseColor("#38BDF8")
        return when (category) {
            TokenPosCategory.PARTICLE -> Color.parseColor("#2B2312") to Color.parseColor("#FBBF24")
            TokenPosCategory.AUX -> Color.parseColor("#23193E") to Color.parseColor("#A78BFA")
            TokenPosCategory.VERB -> Color.parseColor("#0D2B22") to Color.parseColor("#34D399")
            else -> Color.parseColor("#162030") to Color.parseColor("#334155")
        }
    }

    private fun toggleAiExplainDrawer() {
        val opening = explainDrawer.visibility != View.VISIBLE
        if (!opening) {
            explainDrawer.visibility = View.GONE
            return
        }
        breakdownDrawer.visibility = View.GONE
        explainDrawer.visibility = View.VISIBLE
        val cur = pages[currentPageIndex]
        if (explainLoadedForWord == cur.word) return

        val sentence = sourceSentence.ifBlank { cur.word }
        tvExplainBody.text = "✨ Analyzing sentence nuance..."
        onRequestAiExplain(sentence, cur) { result ->
            result.onSuccess { exp ->
                explainLoadedForWord = cur.word
                val ssb = SpannableStringBuilder()
                if (exp.naturalEnglish.isNotBlank()) {
                    appendStyledLabel(ssb, "Natural EN: ", Color.parseColor("#C4B5FD"))
                    appendColoredValue(ssb, exp.naturalEnglish, Color.parseColor("#F8FAFC"))
                }
                if (exp.nuance.isNotBlank()) {
                    if (ssb.isNotEmpty()) ssb.append('\n')
                    appendStyledLabel(ssb, "Nuance: ", Color.parseColor("#38BDF8"))
                    appendColoredValue(ssb, exp.nuance, Color.parseColor("#CBD5E1"))
                }
                if (exp.grammarNote.isNotBlank()) {
                    if (ssb.isNotEmpty()) ssb.append('\n')
                    appendStyledLabel(ssb, "Grammar: ", Color.parseColor("#34D399"))
                    appendColoredValue(ssb, exp.grammarNote, Color.parseColor("#CBD5E1"))
                }
                tvExplainBody.text = ssb
            }.onFailure { err ->
                if (err.message == "NO_API_KEY") {
                    tvExplainBody.text =
                        "Add a free Gemini API key in Settings → Smart Scanning to enable ✨ Explain, or tap Breakdown for instant offline analysis."
                } else {
                    tvExplainBody.text =
                        "AI Explain unavailable right now (${err.message ?: "offline"}). Tap Breakdown for instant offline grammar analysis."
                }
            }
        }
    }

    private fun makeCompactToolChip(
        label: String,
        bgColor: Int,
        textColor: Int,
        strokeColor: Int,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        textSize = 11.5f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(textColor)
        background = GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = 9f * density
            setStroke((1f * density).toInt(), strokeColor)
        }
        setPadding((9 * density).toInt(), (5 * density).toInt(), (9 * density).toInt(), (5 * density).toInt())
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (6 * density).toInt()
        }
        setOnClickListener { onClick() }
    }

    private fun bindOtherReadings(page: PeekEntryPage) {
        if (page.onReadings.isNotEmpty() || page.kunReadings.isNotEmpty()) {
            val shouldShow = OfflineDictionary.formatKanjiReadingsSummary(
                onReadings = page.onReadings,
                kunReadings = page.kunReadings,
                primaryReading = page.reading,
                showEvenIfOnlyPrimary = false
            ).isNotEmpty()
            if (shouldShow) {
                val ssb = SpannableStringBuilder()
                if (page.onReadings.isNotEmpty()) {
                    appendStyledLabel(ssb, "On ", Color.parseColor("#38BDF8"))
                    val onText = page.onReadings.take(5).joinToString("、") +
                        if (page.onReadings.size > 5) "…" else ""
                    appendColoredValue(ssb, onText, Color.parseColor("#E2E8F0"))
                }
                if (page.kunReadings.isNotEmpty()) {
                    if (ssb.isNotEmpty()) ssb.append("   ")
                    appendStyledLabel(ssb, "Kun ", Color.parseColor("#34D399"))
                    val kunText = page.kunReadings.take(8).joinToString("、") +
                        if (page.kunReadings.size > 8) "…" else ""
                    appendColoredValue(ssb, kunText, Color.parseColor("#E2E8F0"))
                }
                tvOtherReadings.text = ssb
                tvOtherReadings.visibility = View.VISIBLE
                return
            }
        } else if (page.altWordReadings.isNotEmpty()) {
            val ssb = SpannableStringBuilder()
            appendStyledLabel(ssb, "Also ", Color.parseColor("#94A3B8"))
            appendColoredValue(ssb, page.altWordReadings.joinToString("、"), Color.parseColor("#E2E8F0"))
            tvOtherReadings.text = ssb
            tvOtherReadings.visibility = View.VISIBLE
            return
        }
        tvOtherReadings.visibility = View.GONE
    }

    private fun appendStyledLabel(ssb: SpannableStringBuilder, label: String, color: Int) {
        val start = ssb.length
        ssb.append(label)
        val end = ssb.length
        ssb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        ssb.setSpan(ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun appendColoredValue(ssb: SpannableStringBuilder, value: String, color: Int) {
        val start = ssb.length
        ssb.append(value)
        ssb.setSpan(ForegroundColorSpan(color), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun updateLearnedButtonUi(isMastered: Boolean) {
        btnLearned.text = if (isMastered) "✓ Learned" else "Mark Learned"
        (btnLearned.background as? GradientDrawable)?.setColor(
            if (isMastered) Color.parseColor("#0D332B") else Color.parseColor("#1B2436")
        )
        btnLearned.setTextColor(
            if (isMastered) Color.parseColor("#34D399") else Color.parseColor("#E2E8F0")
        )
    }

    private fun makePagerArrow(label: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#38BDF8"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#162336"))
                cornerRadius = 8f * density
            }
            setPadding((14 * density).toInt(), (4 * density).toInt(), (14 * density).toInt(), (4 * density).toInt())
            setOnClickListener { onClick() }
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (etReadingView.isShown) {
            val loc = IntArray(2)
            etReadingView.getLocationOnScreen(loc)
            if (ev.rawX >= loc[0] && ev.rawX <= loc[0] + etReadingView.width &&
                ev.rawY >= loc[1] && ev.rawY <= loc[1] + etReadingView.height
            ) {
                return false
            }
        }
        if (tokenScrollView.isShown) {
            val loc = IntArray(2)
            tokenScrollView.getLocationOnScreen(loc)
            if (ev.rawX >= loc[0] && ev.rawX <= loc[0] + tokenScrollView.width &&
                ev.rawY >= loc[1] && ev.rawY <= loc[1] + tokenScrollView.height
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
