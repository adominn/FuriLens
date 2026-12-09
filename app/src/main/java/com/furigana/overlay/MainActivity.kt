package com.furigana.overlay

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    // Tabs
    private lateinit var tabDashboard: View
    private lateinit var tabVocab: View
    private lateinit var tabQuiz: View
    private lateinit var tabSettings: View
    private lateinit var bottomNav: BottomNavigationView

    // Dashboard views
    private lateinit var tvServiceBadge: TextView
    private lateinit var cardPermissionBanner: View
    private lateinit var btnGrantOverlayBanner: MaterialButton
    private lateinit var cardAccessibilityBanner: View
    private lateinit var btnEnableA11yBanner: MaterialButton
    private lateinit var btnToggleService: MaterialButton
    private lateinit var tvMasteryPct: TextView
    private lateinit var progressMastery: LinearProgressIndicator
    private lateinit var tvMasteryDetail: TextView
    private lateinit var tvJlptBreakdown: TextView
    private lateinit var tvStatTotalWords: TextView
    private lateinit var tvStatDiscoveredToday: TextView
    private lateinit var tvStatUniqueKanji: TextView
    private lateinit var tvStatSeenToday: TextView
    private lateinit var tvStatEncounters: TextView
    private lateinit var weeklyChart: WeeklyActivityChartView
    private lateinit var btnViewAllWords: MaterialButton
    private lateinit var containerFocusWords: LinearLayout
    private lateinit var tvFocusEmpty: TextView

    // Settings views
    private lateinit var tvOverlayStatus: TextView
    private lateinit var btnGrantOverlay: MaterialButton
    private lateinit var tvA11yStatus: TextView
    private lateinit var btnEnableA11y: MaterialButton
    private lateinit var tvDictStatus: TextView
    private lateinit var tvPreviewRuby: TextView
    private lateinit var tvFontSizeLabel: TextView
    private lateinit var sliderFontScale: Slider
    private lateinit var tvIntervalLabel: TextView
    private lateinit var sliderInterval: Slider
    private lateinit var switchEventDriven: MaterialSwitch
    private lateinit var switchPillBg: MaterialSwitch
    private lateinit var switchHideMastered: MaterialSwitch
    private lateinit var switchEnglishOverlay: MaterialSwitch
    private lateinit var tvEnModelStatus: TextView
    private lateinit var btnDownloadEnModel: MaterialButton
    private lateinit var switchAutoDefault: MaterialSwitch
    private lateinit var switchSaveVocab: MaterialSwitch
    private lateinit var switchColorBoost: MaterialSwitch
    private lateinit var switchFocusZone: MaterialSwitch
    private lateinit var switchAppFilter: MaterialSwitch
    private lateinit var btnSelectApps: MaterialButton
    private lateinit var btnAdjustZone: MaterialButton
    private lateinit var btnAddCustomName: MaterialButton

    // Vocab tab views
    private lateinit var tvVocabStats: TextView
    private lateinit var btnExportCsv: MaterialButton
    private lateinit var btnSortVocab: MaterialButton
    private lateinit var etVocabSearch: TextInputEditText
    private lateinit var chipGroupFilter: ChipGroup
    private lateinit var btnClearAllVocab: MaterialButton
    private lateinit var rvVocab: RecyclerView
    private lateinit var tvVocabEmpty: TextView
    private lateinit var vocabAdapter: VocabAdapter

    private var currentFilter = VocabFilter.ALL
    private var currentSort = VocabSort.RECENT
    private var currentQuery = ""

    // Quiz tab views & state
    private lateinit var tvQuizProgressBadge: TextView
    private lateinit var chipGroupQuizPool: ChipGroup
    private lateinit var chipGroupQuizMode: ChipGroup
    private lateinit var containerQuizActive: View
    private lateinit var tvQuizMeta: TextView
    private lateinit var tvQuizPrompt: TextView
    private lateinit var tvQuizHint: TextView
    private lateinit var btnQuizHint: MaterialButton
    private lateinit var btnQuizSpeak: MaterialButton
    private lateinit var quizChoiceButtons: List<MaterialButton>
    private lateinit var containerQuizAnswerBar: View
    private lateinit var tvQuizFeedback: TextView
    private lateinit var btnQuizMarkLearned: MaterialButton
    private lateinit var btnQuizNext: MaterialButton
    private lateinit var cardQuizSummary: View
    private lateinit var tvQuizScoreBig: TextView
    private lateinit var tvQuizSummaryDetail: TextView
    private lateinit var btnQuizBulkMaster: MaterialButton
    private lateinit var btnQuizRestart: MaterialButton
    private lateinit var cardQuizEmpty: View
    private lateinit var tvQuizEmptyMsg: TextView

    private var quizPool = QuizPool.LEARNING
    private var quizMode = QuizMode.READING
    private var quizQuestions: List<QuizQuestion> = emptyList()
    private var quizIndex = 0
    private var quizScore = 0
    private var quizStreak = 0
    private var quizBestStreak = 0
    private var quizAnswered = false
    private val quizCorrectUnmastered = LinkedHashSet<String>()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        launchScreenCaptureConsent()
    }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(this, OverlayService::class.java).apply {
                action = OverlayService.ACTION_START
                putExtra(OverlayService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(OverlayService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
            btnToggleService.postDelayed({ refreshUiState() }, 300)
            Toast.makeText(this, "FuriLens active! Switch to Gakumas now.", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Screen capture permission is required to read kanji", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val rootContainer = findViewById<View>(R.id.rootContainer)
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        initJapaneseTts()
        bindViews()
        setupNavigation()
        setupDashboardAndSettings()
        setupVocabTab()
        setupQuizTab()
        warmUpDictionaries()
    }

    private fun initJapaneseTts() {
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.JAPANESE)
                ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
    }

    private fun speakJapanese(text: String) {
        if (ttsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ui_tts")
        } else {
            Toast.makeText(this, "Japanese TTS voice not available on device", Toast.LENGTH_SHORT).show()
        }
    }

    private fun bindViews() {
        tabDashboard = findViewById(R.id.tabDashboard)
        tabVocab = findViewById(R.id.tabVocab)
        tabQuiz = findViewById(R.id.tabQuiz)
        tabSettings = findViewById(R.id.tabSettings)
        bottomNav = findViewById(R.id.bottomNav)

        // Dashboard
        tvServiceBadge = findViewById(R.id.tvServiceBadge)
        cardPermissionBanner = findViewById(R.id.cardPermissionBanner)
        btnGrantOverlayBanner = findViewById(R.id.btnGrantOverlayBanner)
        cardAccessibilityBanner = findViewById(R.id.cardAccessibilityBanner)
        btnEnableA11yBanner = findViewById(R.id.btnEnableA11yBanner)
        btnToggleService = findViewById(R.id.btnToggleService)
        tvMasteryPct = findViewById(R.id.tvMasteryPct)
        progressMastery = findViewById(R.id.progressMastery)
        tvMasteryDetail = findViewById(R.id.tvMasteryDetail)
        tvJlptBreakdown = findViewById(R.id.tvJlptBreakdown)
        tvStatTotalWords = findViewById(R.id.tvStatTotalWords)
        tvStatDiscoveredToday = findViewById(R.id.tvStatDiscoveredToday)
        tvStatUniqueKanji = findViewById(R.id.tvStatUniqueKanji)
        tvStatSeenToday = findViewById(R.id.tvStatSeenToday)
        tvStatEncounters = findViewById(R.id.tvStatEncounters)
        weeklyChart = findViewById(R.id.weeklyChart)
        btnViewAllWords = findViewById(R.id.btnViewAllWords)
        containerFocusWords = findViewById(R.id.containerFocusWords)
        tvFocusEmpty = findViewById(R.id.tvFocusEmpty)

        // Settings
        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)
        btnGrantOverlay = findViewById(R.id.btnGrantOverlay)
        tvA11yStatus = findViewById(R.id.tvA11yStatus)
        btnEnableA11y = findViewById(R.id.btnEnableA11y)
        tvDictStatus = findViewById(R.id.tvDictStatus)
        tvPreviewRuby = findViewById(R.id.tvPreviewRuby)
        tvFontSizeLabel = findViewById(R.id.tvFontSizeLabel)
        sliderFontScale = findViewById(R.id.sliderFontScale)
        tvIntervalLabel = findViewById(R.id.tvIntervalLabel)
        sliderInterval = findViewById(R.id.sliderInterval)
        switchEventDriven = findViewById(R.id.switchEventDriven)
        switchPillBg = findViewById(R.id.switchPillBg)
        switchHideMastered = findViewById(R.id.switchHideMastered)
        switchEnglishOverlay = findViewById(R.id.switchEnglishOverlay)
        tvEnModelStatus = findViewById(R.id.tvEnModelStatus)
        btnDownloadEnModel = findViewById(R.id.btnDownloadEnModel)
        switchAutoDefault = findViewById(R.id.switchAutoDefault)
        switchSaveVocab = findViewById(R.id.switchSaveVocab)
        switchColorBoost = findViewById(R.id.switchColorBoost)
        switchFocusZone = findViewById(R.id.switchFocusZone)
        switchAppFilter = findViewById(R.id.switchAppFilter)
        btnSelectApps = findViewById(R.id.btnSelectApps)
        btnAdjustZone = findViewById(R.id.btnAdjustZone)
        btnAddCustomName = findViewById(R.id.btnAddCustomName)

        // Vocab
        tvVocabStats = findViewById(R.id.tvVocabStats)
        btnExportCsv = findViewById(R.id.btnExportCsv)
        btnSortVocab = findViewById(R.id.btnSortVocab)
        etVocabSearch = findViewById(R.id.etVocabSearch)
        chipGroupFilter = findViewById(R.id.chipGroupFilter)
        btnClearAllVocab = findViewById(R.id.btnClearAllVocab)
        rvVocab = findViewById(R.id.rvVocab)
        tvVocabEmpty = findViewById(R.id.tvVocabEmpty)

        // Quiz
        tvQuizProgressBadge = findViewById(R.id.tvQuizProgressBadge)
        chipGroupQuizPool = findViewById(R.id.chipGroupQuizPool)
        chipGroupQuizMode = findViewById(R.id.chipGroupQuizMode)
        containerQuizActive = findViewById(R.id.containerQuizActive)
        tvQuizMeta = findViewById(R.id.tvQuizMeta)
        tvQuizPrompt = findViewById(R.id.tvQuizPrompt)
        tvQuizHint = findViewById(R.id.tvQuizHint)
        btnQuizHint = findViewById(R.id.btnQuizHint)
        btnQuizSpeak = findViewById(R.id.btnQuizSpeak)
        quizChoiceButtons = listOf(
            findViewById(R.id.btnQuizChoice0),
            findViewById(R.id.btnQuizChoice1),
            findViewById(R.id.btnQuizChoice2),
            findViewById(R.id.btnQuizChoice3)
        )
        containerQuizAnswerBar = findViewById(R.id.containerQuizAnswerBar)
        tvQuizFeedback = findViewById(R.id.tvQuizFeedback)
        btnQuizMarkLearned = findViewById(R.id.btnQuizMarkLearned)
        btnQuizNext = findViewById(R.id.btnQuizNext)
        cardQuizSummary = findViewById(R.id.cardQuizSummary)
        tvQuizScoreBig = findViewById(R.id.tvQuizScoreBig)
        tvQuizSummaryDetail = findViewById(R.id.tvQuizSummaryDetail)
        btnQuizBulkMaster = findViewById(R.id.btnQuizBulkMaster)
        btnQuizRestart = findViewById(R.id.btnQuizRestart)
        cardQuizEmpty = findViewById(R.id.cardQuizEmpty)
        tvQuizEmptyMsg = findViewById(R.id.tvQuizEmptyMsg)
    }

    override fun onResume() {
        super.onResume()
        OverlayService.onStateChangedListener = {
            runOnUiThread { refreshUiState() }
        }
        notifyServicePaused(true)
        refreshUiState()
        switchFocusZone.isChecked = OverlayPrefs.isFocusZoneEnabled(this)
        switchHideMastered.isChecked = OverlayPrefs.isHideMasteredEnabled(this)
        switchEnglishOverlay.isChecked = OverlayPrefs.isEnglishOverlayMode(this)
        reloadDashboard()
        if (tabVocab.visibility == View.VISIBLE) {
            reloadVocabList()
        }
        if (tabQuiz.visibility == View.VISIBLE && quizQuestions.isEmpty()) {
            startNewQuizSession()
        }
    }

    override fun onPause() {
        super.onPause()
        OverlayService.onStateChangedListener = null
        notifyServicePaused(false)
    }

    override fun onStop() {
        super.onStop()
        notifyServicePaused(false)
    }

    override fun onDestroy() {
        notifyServicePaused(false)
        tts?.stop()
        tts?.shutdown()
        tts = null
        uiScope.cancel()
        super.onDestroy()
    }

    private fun notifyServicePaused(paused: Boolean) {
        if (!OverlayService.isHealthy()) return
        val intent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_SET_PAUSED
            putExtra(OverlayService.EXTRA_PAUSED, paused)
        }
        startService(intent)
    }

    private fun setupNavigation() {
        bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_dashboard -> {
                    tabDashboard.visibility = View.VISIBLE
                    tabVocab.visibility = View.GONE
                    tabQuiz.visibility = View.GONE
                    tabSettings.visibility = View.GONE
                    reloadDashboard()
                    true
                }
                R.id.nav_vocab -> {
                    tabDashboard.visibility = View.GONE
                    tabVocab.visibility = View.VISIBLE
                    tabQuiz.visibility = View.GONE
                    tabSettings.visibility = View.GONE
                    reloadVocabList()
                    true
                }
                R.id.nav_quiz -> {
                    tabDashboard.visibility = View.GONE
                    tabVocab.visibility = View.GONE
                    tabQuiz.visibility = View.VISIBLE
                    tabSettings.visibility = View.GONE
                    if (quizQuestions.isEmpty()) startNewQuizSession()
                    true
                }
                R.id.nav_settings -> {
                    tabDashboard.visibility = View.GONE
                    tabVocab.visibility = View.GONE
                    tabQuiz.visibility = View.GONE
                    tabSettings.visibility = View.VISIBLE
                    refreshEnModelUi()
                    true
                }
                else -> false
            }
        }
    }

    private fun setupDashboardAndSettings() {
        val openOverlaySettings = View.OnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }
        btnGrantOverlay.setOnClickListener(openOverlaySettings)
        btnGrantOverlayBanner.setOnClickListener(openOverlaySettings)

        val openA11ySettings = View.OnClickListener {
            Toast.makeText(
                this,
                "Open 'Installed apps' -> tap FuriLens -> turn ON",
                Toast.LENGTH_LONG
            ).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        btnEnableA11y.setOnClickListener(openA11ySettings)
        btnEnableA11yBanner.setOnClickListener(openA11ySettings)

        btnViewAllWords.setOnClickListener {
            bottomNav.selectedItemId = R.id.nav_vocab
        }

        btnToggleService.setOnClickListener {
            if (OverlayService.isHealthy()) {
                val stopIntent = Intent(this, OverlayService::class.java).apply {
                    action = OverlayService.ACTION_STOP
                }
                startService(stopIntent)
                btnToggleService.postDelayed({ refreshUiState() }, 250)
            } else {
                startOverlayFlow()
            }
        }

        // Font scale slider + live preview
        val savedPct = ((OverlayPrefs.getFontScale(this) * 100f) / 10f).roundToInt() * 10
        val clampedPct = savedPct.coerceIn(70, 150)
        sliderFontScale.value = clampedPct.toFloat()
        tvFontSizeLabel.text = "Furigana size: $clampedPct%"
        updatePreviewRuby(clampedPct / 100f, OverlayPrefs.isPillBackgroundEnabled(this))

        sliderFontScale.addOnChangeListener { _, value, _ ->
            val pct = value.roundToInt()
            OverlayPrefs.setFontScale(this, pct / 100f)
            tvFontSizeLabel.text = "Furigana size: $pct%"
            updatePreviewRuby(pct / 100f, switchPillBg.isChecked)
            notifyServiceRefreshSettings()
        }

        // Event-driven vs Timer interval
        val savedTenths = (OverlayPrefs.getAutoIntervalMs(this) / 100f).roundToInt()
        val clampedTenths = savedTenths.coerceIn(3, 20)
        sliderInterval.value = clampedTenths.toFloat()

        val eventDriven = OverlayPrefs.isEventDrivenAutoScan(this)
        switchEventDriven.isChecked = eventDriven
        updateIntervalSliderUi(eventDriven, clampedTenths)

        switchEventDriven.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setEventDrivenAutoScan(this, isChecked)
            updateIntervalSliderUi(isChecked, sliderInterval.value.roundToInt())
            notifyServiceRefreshSettings()
        }

        sliderInterval.addOnChangeListener { _, value, _ ->
            val tenths = value.roundToInt()
            OverlayPrefs.setAutoIntervalMs(this, tenths * 100L)
            updateIntervalSliderUi(switchEventDriven.isChecked, tenths)
        }

        switchPillBg.isChecked = OverlayPrefs.isPillBackgroundEnabled(this)
        switchPillBg.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setPillBackgroundEnabled(this, isChecked)
            updatePreviewRuby(sliderFontScale.value / 100f, isChecked)
            notifyServiceRefreshSettings()
        }

        switchHideMastered.isChecked = OverlayPrefs.isHideMasteredEnabled(this)
        switchHideMastered.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setHideMasteredEnabled(this, isChecked)
            notifyServiceRefreshSettings()
        }

        switchEnglishOverlay.isChecked = OverlayPrefs.isEnglishOverlayMode(this)
        switchEnglishOverlay.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setEnglishOverlayMode(this, isChecked)
            if (isChecked && !EnglishTranslator.isModelDownloaded) {
                triggerEnModelDownload()
            }
            notifyServiceRefreshSettings()
        }

        btnDownloadEnModel.setOnClickListener {
            triggerEnModelDownload()
        }

        switchAutoDefault.isChecked = OverlayPrefs.isAutoStartEnabled(this)
        switchAutoDefault.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setAutoStartEnabled(this, isChecked)
        }

        switchSaveVocab.isChecked = OverlayPrefs.isSaveVocabEnabled(this)
        switchSaveVocab.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setSaveVocabEnabled(this, isChecked)
        }

        switchColorBoost.isChecked = OverlayPrefs.isColorHeaderBoostEnabled(this)
        switchColorBoost.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setColorHeaderBoostEnabled(this, isChecked)
            notifyServiceRefreshSettings()
        }

        switchFocusZone.isChecked = OverlayPrefs.isFocusZoneEnabled(this)
        switchFocusZone.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setFocusZoneEnabled(this, isChecked)
            notifyServiceRefreshSettings()
        }

        switchAppFilter.isChecked = OverlayPrefs.isAppFilterEnabled(this)
        updateSelectedAppsButtonText()
        switchAppFilter.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setAppFilterEnabled(this, isChecked)
            if (isChecked && OverlayPrefs.getAllowedApps(this).isEmpty()) {
                showAppFilterPickerDialog()
            }
            notifyServiceRefreshSettings()
        }
        btnSelectApps.setOnClickListener {
            showAppFilterPickerDialog()
        }

        btnAdjustZone.setOnClickListener {
            if (!OverlayService.isHealthy()) {
                Toast.makeText(this, "Start Furigana Overlay first, then tap Adjust Focus Zone", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            // Minimize FuriLens so user can position the box directly over Gakumas!
            moveTaskToBack(true)
            val intent = Intent(this, OverlayService::class.java).apply {
                action = OverlayService.ACTION_EDIT_FOCUS_ZONE
            }
            startService(intent)
        }

        btnAddCustomName.setOnClickListener {
            showAddOrEditCustomReadingDialog(initialWord = "", initialReading = "")
        }
    }

    private fun updateSelectedAppsButtonText() {
        val count = OverlayPrefs.getAllowedApps(this).size
        btnSelectApps.text = if (count == 0) {
            "Choose Active Apps (all apps allowed)"
        } else {
            "Choose Active Apps ($count selected)"
        }
    }

    private fun showAppFilterPickerDialog() {
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val pm = packageManager
        val resolved = pm.queryIntentActivities(mainIntent, 0)
        val savedAllowed = OverlayPrefs.getAllowedApps(this)

        data class AppChoice(val label: String, val pkg: String, var selected: Boolean)

        val seen = HashSet<String>()
        val choices = resolved.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == packageName || !seen.add(pkg)) return@mapNotNull null
            val label = info.loadLabel(pm)?.toString()?.ifBlank { pkg } ?: pkg
            AppChoice(label = label, pkg = pkg, selected = pkg in savedAllowed)
        }.sortedWith(compareByDescending<AppChoice> { it.selected }.thenBy { it.label.lowercase(Locale.ROOT) })

        if (choices.isEmpty()) {
            Toast.makeText(this, "No launchable apps found", Toast.LENGTH_SHORT).show()
            return
        }

        val labels = choices.map { it.label }.toTypedArray()
        val checked = BooleanArray(choices.size) { choices[it].selected }

        AlertDialog.Builder(this)
            .setTitle("Active Apps for Auto-Scan")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("Save") { _, _ ->
                val newAllowed = LinkedHashSet<String>()
                for (i in choices.indices) {
                    if (checked[i]) newAllowed.add(choices[i].pkg)
                }
                OverlayPrefs.setAllowedApps(this, newAllowed)
                if (newAllowed.isNotEmpty() && !switchAppFilter.isChecked) {
                    switchAppFilter.isChecked = true
                    OverlayPrefs.setAppFilterEnabled(this, true)
                }
                updateSelectedAppsButtonText()
                notifyServiceRefreshSettings()
                Toast.makeText(
                    this,
                    if (newAllowed.isEmpty()) "Auto-scan active for all apps"
                    else "Auto-scan limited to ${newAllowed.size} selected app(s)",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showAddOrEditCustomReadingDialog(initialWord: String, initialReading: String) {
        val density = resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }

        val etWord = EditText(this).apply {
            hint = "Kanji / Name (e.g. 手毬)"
            setText(initialWord)
            isEnabled = initialWord.isBlank()
            isSingleLine = true
        }
        val etReading = EditText(this).apply {
            hint = "Hiragana reading (e.g. てまり)"
            setText(initialReading)
            isSingleLine = true
        }
        container.addView(etWord)
        container.addView(etReading)

        AlertDialog.Builder(this)
            .setTitle(if (initialWord.isBlank()) "Add Custom Reading" else "Edit Reading for 「$initialWord」")
            .setMessage("FuriLens will always use this reading when scanning future screens.")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val w = etWord.text.toString().trim()
                val r = etReading.text.toString().trim()
                if (w.isEmpty() || r.isEmpty()) {
                    Toast.makeText(this, "Please enter both kanji and reading", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                uiScope.launch(Dispatchers.IO) {
                    VocabDatabase.getInstance(this@MainActivity).saveCustomReading(w, r)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@MainActivity, "Saved 「$w」 → $r", Toast.LENGTH_SHORT).show()
                        reloadDashboard()
                        if (tabVocab.visibility == View.VISIBLE) reloadVocabList()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun exportVocabToCsv() {
        uiScope.launch(Dispatchers.IO) {
            try {
                val csv = VocabDatabase.getInstance(this@MainActivity).buildCsvExport()
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                val fileName = "FuriLens_Vocab_$stamp.csv"

                val savedPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val cv = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                        ?: throw IllegalStateException("Could not create Downloads file")
                    contentResolver.openOutputStream(uri)?.use { os ->
                        // Write UTF-8 BOM so Excel / Anki display Japanese cleanly
                        os.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
                        os.write(csv.toByteArray(Charsets.UTF_8))
                    }
                    "Downloads/$fileName"
                } else {
                    val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
                    val f = File(dir, fileName)
                    f.writeText("\uFEFF$csv", Charsets.UTF_8)
                    f.absolutePath
                }

                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Exported to $savedPath", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun updatePreviewRuby(scale: Float, pillEnabled: Boolean) {
        tvPreviewRuby.textSize = (11.5f * scale).coerceIn(8.5f, 18f)
        if (pillEnabled) {
            tvPreviewRuby.setBackgroundResource(R.drawable.bg_reading_chip)
            tvPreviewRuby.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        } else {
            tvPreviewRuby.setBackgroundColor(Color.TRANSPARENT)
            tvPreviewRuby.setTextColor(ContextCompat.getColor(this, R.color.accent_cyan))
        }
    }

    private fun updateIntervalSliderUi(eventDriven: Boolean, tenths: Int) {
        sliderInterval.isEnabled = !eventDriven
        sliderInterval.alpha = if (eventDriven) 0.4f else 1.0f
        tvIntervalLabel.text = if (eventDriven) {
            "Timer interval: off (scanning on screen change only)"
        } else {
            String.format(Locale.US, "Timer scan interval: %.1fs", tenths / 10f)
        }
    }

    private fun reloadDashboard() {
        uiScope.launch(Dispatchers.IO) {
            val summary = VocabDatabase.getInstance(this@MainActivity).getDashboardSummary()
            withContext(Dispatchers.Main) {
                val pct = if (summary.totalWords > 0) {
                    ((summary.masteredWords * 100f) / summary.totalWords).roundToInt()
                } else {
                    0
                }
                tvMasteryPct.text = "$pct%"
                progressMastery.setProgressCompat(pct, true)
                tvMasteryDetail.text = "${summary.masteredWords} learned · ${summary.learningWords} still learning"

                val jc = summary.jlptCounts
                tvJlptBreakdown.text =
                    "JLPT: N5:${jc["N5"] ?: 0} · N4:${jc["N4"] ?: 0} · N3:${jc["N3"] ?: 0} · N2:${jc["N2"] ?: 0} · N1:${jc["N1"] ?: 0}"

                tvStatTotalWords.text = summary.totalWords.toString()
                tvStatDiscoveredToday.text = "+${summary.discoveredToday} new today"
                tvStatUniqueKanji.text = summary.uniqueKanjiChars.toString()
                tvStatSeenToday.text = summary.seenToday.toString()
                tvStatEncounters.text = summary.totalEncounters.toString()

                weeklyChart.setData(summary.weeklyActivity)
                renderFocusWords(summary.focusWords)
            }
        }
    }

    private fun renderFocusWords(words: List<VocabEntry>) {
        containerFocusWords.removeAllViews()
        if (words.isEmpty()) {
            tvFocusEmpty.visibility = View.VISIBLE
            return
        }
        tvFocusEmpty.visibility = View.GONE
        val inflater = LayoutInflater.from(this)
        for (entry in words) {
            val row = inflater.inflate(R.layout.item_focus_word, containerFocusWords, false)
            row.findViewById<TextView>(R.id.tvFocusWord).text = entry.word
            row.findViewById<TextView>(R.id.tvFocusReading).text = entry.reading
            row.findViewById<TextView>(R.id.tvFocusSeen).text = "×${entry.seenCount}"
            row.findViewById<TextView>(R.id.tvFocusEnglish).text =
                entry.english.ifBlank { "(No offline English gloss)" }

            row.findViewById<TextView>(R.id.btnFocusSpeak).setOnClickListener {
                speakJapanese(entry.reading.ifBlank { entry.word })
            }

            row.findViewById<MaterialButton>(R.id.btnFocusLearned).setOnClickListener {
                uiScope.launch(Dispatchers.IO) {
                    VocabDatabase.getInstance(this@MainActivity).setMastered(entry.word, true)
                    withContext(Dispatchers.Main) {
                        reloadDashboard()
                        Toast.makeText(
                            this@MainActivity,
                            "Marked 「${entry.word}」 as learned!",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            containerFocusWords.addView(row)
        }
    }

    private fun setupVocabTab() {
        vocabAdapter = VocabAdapter(
            onToggleMastered = { entry ->
                uiScope.launch(Dispatchers.IO) {
                    VocabDatabase.getInstance(this@MainActivity)
                        .setMastered(entry.word, !entry.mastered)
                    withContext(Dispatchers.Main) { reloadVocabList() }
                }
            },
            onSpeakWord = { entry ->
                speakJapanese(entry.reading.ifBlank { entry.word })
            },
            onEditReading = { entry ->
                showAddOrEditCustomReadingDialog(entry.word, entry.reading)
            },
            onLongPressDelete = { entry ->
                AlertDialog.Builder(this)
                    .setTitle("Remove word?")
                    .setMessage("Delete 「${entry.word}」 (${entry.reading}) from your Word List?")
                    .setPositiveButton("Delete") { _, _ ->
                        uiScope.launch(Dispatchers.IO) {
                            VocabDatabase.getInstance(this@MainActivity).deleteWord(entry.word)
                            withContext(Dispatchers.Main) { reloadVocabList() }
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        )

        rvVocab.layoutManager = LinearLayoutManager(this)
        rvVocab.adapter = vocabAdapter

        btnExportCsv.setOnClickListener { exportVocabToCsv() }

        etVocabSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s?.toString() ?: ""
                reloadVocabList()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        chipGroupFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            currentFilter = when (checkedIds.firstOrNull()) {
                R.id.chipLearning -> VocabFilter.LEARNING
                R.id.chipMastered -> VocabFilter.MASTERED
                else -> VocabFilter.ALL
            }
            reloadVocabList()
        }

        btnSortVocab.setOnClickListener {
            currentSort = if (currentSort == VocabSort.RECENT) VocabSort.MOST_SEEN else VocabSort.RECENT
            btnSortVocab.text = if (currentSort == VocabSort.RECENT) "Recent" else "Most Seen"
            reloadVocabList()
        }

        btnClearAllVocab.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clean or Clear Word List?")
                .setMessage(
                    "• Clean OCR Noise: removes stray 1-character non-dictionary fragments (like 呼, 警, 未) while keeping all real words & learned kanji.\n\n" +
                        "• Clear All: deletes every saved word."
                )
                .setPositiveButton("Clean OCR Noise") { _, _ ->
                    uiScope.launch(Dispatchers.IO) {
                        OfflineDictionary.ensureLoaded(this@MainActivity)
                        val removed = VocabDatabase.getInstance(this@MainActivity).deleteNoiseEntries { w ->
                            OfflineDictionary.isKnownWordOrName(w)
                        }
                        withContext(Dispatchers.Main) {
                            reloadVocabList()
                            reloadDashboard()
                            Toast.makeText(
                                this@MainActivity,
                                if (removed == 0) "Word List is already clean!"
                                else "Removed $removed OCR noise fragment(s)!",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
                .setNeutralButton("Clear All") { _, _ ->
                    uiScope.launch(Dispatchers.IO) {
                        VocabDatabase.getInstance(this@MainActivity).clearAll()
                        withContext(Dispatchers.Main) {
                            reloadVocabList()
                            reloadDashboard()
                        }
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun reloadVocabList() {
        val query = currentQuery
        val filter = currentFilter
        val sort = currentSort
        uiScope.launch(Dispatchers.IO) {
            val db = VocabDatabase.getInstance(this@MainActivity)
            val entries = db.queryEntries(query, filter, sort)
            val stats = db.getStats()
            withContext(Dispatchers.Main) {
                tvVocabStats.text = "${stats.total} words · ${stats.learning} learning · ${stats.mastered} learned"
                vocabAdapter.submitList(entries)
                if (entries.isEmpty()) {
                    tvVocabEmpty.visibility = View.VISIBLE
                    tvVocabEmpty.text = if (stats.total == 0) {
                        "No kanji words saved yet.\n\nStart FuriLens and play Gakumas — every detected kanji word will appear here with its reading, JLPT level, audio, and English meaning."
                    } else {
                        "No words match your current filter/search."
                    }
                } else {
                    tvVocabEmpty.visibility = View.GONE
                }
            }
        }
    }

    private fun refreshEnModelUi() {
        uiScope.launch {
            val ready = EnglishTranslator.checkModelStatus()
            if (ready) {
                tvEnModelStatus.text = "Offline JA→EN model: Ready (~30 MB installed)"
                tvEnModelStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_emerald))
                btnDownloadEnModel.isEnabled = false
                btnDownloadEnModel.text = "Ready"
            } else if (EnglishTranslator.isDownloading) {
                tvEnModelStatus.text = "Offline JA→EN model: Downloading..."
                tvEnModelStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_amber))
                btnDownloadEnModel.isEnabled = false
                btnDownloadEnModel.text = "..."
            } else {
                tvEnModelStatus.text = "Offline JA→EN model: Not downloaded (~30 MB)"
                tvEnModelStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
                btnDownloadEnModel.isEnabled = true
                btnDownloadEnModel.text = "Download"
            }
        }
    }

    private fun triggerEnModelDownload() {
        tvEnModelStatus.text = "Offline JA→EN model: Downloading (~30 MB)..."
        tvEnModelStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
        btnDownloadEnModel.isEnabled = false
        btnDownloadEnModel.text = "..."
        uiScope.launch {
            val ok = EnglishTranslator.ensureModelDownloaded()
            if (ok) {
                Toast.makeText(this@MainActivity, "Offline JA→EN translation model ready!", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this@MainActivity, "Model download failed — check internet connection", Toast.LENGTH_LONG).show()
            }
            refreshEnModelUi()
        }
    }

    private fun setupQuizTab() {
        chipGroupQuizPool.setOnCheckedStateChangeListener { _, checkedIds ->
            quizPool = when (checkedIds.firstOrNull()) {
                R.id.chipQuizMastered -> QuizPool.MASTERED
                R.id.chipQuizAll -> QuizPool.ALL
                else -> QuizPool.LEARNING
            }
            startNewQuizSession()
        }

        chipGroupQuizMode.setOnCheckedStateChangeListener { _, checkedIds ->
            quizMode = when (checkedIds.firstOrNull()) {
                R.id.chipQuizModeMeaning -> QuizMode.MEANING
                else -> QuizMode.READING
            }
            startNewQuizSession()
        }

        btnQuizHint.setOnClickListener {
            tvQuizHint.visibility = View.VISIBLE
            btnQuizHint.visibility = View.INVISIBLE
        }

        btnQuizSpeak.setOnClickListener {
            val q = quizQuestions.getOrNull(quizIndex) ?: return@setOnClickListener
            speakJapanese(q.entry.reading.ifBlank { q.entry.word })
        }

        for (idx in quizChoiceButtons.indices) {
            quizChoiceButtons[idx].setOnClickListener {
                onQuizChoiceSelected(idx)
            }
        }

        btnQuizMarkLearned.setOnClickListener {
            val q = quizQuestions.getOrNull(quizIndex) ?: return@setOnClickListener
            val targetMastered = !q.entry.mastered
            uiScope.launch(Dispatchers.IO) {
                VocabDatabase.getInstance(this@MainActivity).setMastered(q.entry.word, targetMastered)
                withContext(Dispatchers.Main) {
                    val updatedEntry = q.entry.copy(mastered = targetMastered)
                    quizQuestions = quizQuestions.toMutableList().also { list ->
                        list[quizIndex] = q.copy(entry = updatedEntry)
                    }
                    if (targetMastered) {
                        quizCorrectUnmastered.remove(q.entry.word)
                    }
                    btnQuizMarkLearned.text = if (targetMastered) "✓ Learned" else "Mark Learned ✓"
                    Toast.makeText(
                        this@MainActivity,
                        if (targetMastered) "Marked 「${q.entry.word}」 as Learned!" else "Moved 「${q.entry.word}」 back to Learning",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        btnQuizNext.setOnClickListener {
            quizIndex++
            if (quizIndex >= quizQuestions.size) {
                showQuizSummary()
            } else {
                renderCurrentQuizQuestion()
            }
        }

        btnQuizBulkMaster.setOnClickListener {
            val wordsToMaster = quizCorrectUnmastered.toList()
            if (wordsToMaster.isEmpty()) return@setOnClickListener
            uiScope.launch(Dispatchers.IO) {
                VocabDatabase.getInstance(this@MainActivity).markWordsMasteredBatch(wordsToMaster)
                withContext(Dispatchers.Main) {
                    quizCorrectUnmastered.clear()
                    btnQuizBulkMaster.visibility = View.GONE
                    Toast.makeText(
                        this@MainActivity,
                        "Marked ${wordsToMaster.size} word(s) as Learned!",
                        Toast.LENGTH_SHORT
                    ).show()
                    reloadDashboard()
                }
            }
        }

        btnQuizRestart.setOnClickListener {
            startNewQuizSession()
        }
    }

    private fun startNewQuizSession() {
        val pool = quizPool
        val mode = quizMode
        uiScope.launch(Dispatchers.IO) {
            val allEntries = VocabDatabase.getInstance(this@MainActivity)
                .queryEntries(query = "", filter = VocabFilter.ALL, sort = VocabSort.MOST_SEEN)
            val generated = KanjiQuizEngine.generateSession(
                allEntries = allEntries,
                pool = pool,
                mode = mode,
                count = 10
            )
            withContext(Dispatchers.Main) {
                quizQuestions = generated
                quizIndex = 0
                quizScore = 0
                quizStreak = 0
                quizBestStreak = 0
                quizAnswered = false
                quizCorrectUnmastered.clear()

                if (generated.isEmpty()) {
                    containerQuizActive.visibility = View.GONE
                    cardQuizSummary.visibility = View.GONE
                    cardQuizEmpty.visibility = View.VISIBLE
                    tvQuizProgressBadge.text = "0 / 0 · 🔥 0"
                    tvQuizEmptyMsg.text = when (pool) {
                        QuizPool.MASTERED -> "No learned words yet.\n\nSwitch to the 'Learning' chip above to quiz your discovered kanji and mark them Learned!"
                        QuizPool.LEARNING -> "All caught up — no unmastered words in this mode!\n\nPlay Gakumas to discover more kanji or review your 'Learned' words."
                        QuizPool.ALL -> "No saved kanji words yet.\n\nStart FuriLens and play Gakumas — every detected kanji word will unlock here for quizzes!"
                    }
                } else {
                    cardQuizEmpty.visibility = View.GONE
                    cardQuizSummary.visibility = View.GONE
                    containerQuizActive.visibility = View.VISIBLE
                    renderCurrentQuizQuestion()
                }
            }
        }
    }

    private fun renderCurrentQuizQuestion() {
        val q = quizQuestions.getOrNull(quizIndex) ?: return
        quizAnswered = false

        tvQuizProgressBadge.text = "${quizIndex + 1} / ${quizQuestions.size} · 🔥 $quizStreak"
        val jlpt = OfflineDictionary.lookupJlptLevel(q.entry.word)
        val jlptTag = if (!jlpt.isNullOrBlank()) "$jlpt · " else ""
        val modePrompt = if (quizMode == QuizMode.READING) "Pick the hiragana reading" else "Pick the English meaning"
        tvQuizMeta.text = "$jlptTag seen ×${q.entry.seenCount} · $modePrompt"
        tvQuizPrompt.text = q.promptWord
        tvQuizHint.text = q.hintText
        tvQuizHint.visibility = View.GONE
        btnQuizHint.visibility = View.VISIBLE
        containerQuizAnswerBar.visibility = View.GONE
        btnQuizMarkLearned.text = if (q.entry.mastered) "✓ Learned" else "Mark Learned ✓"
        btnQuizNext.text = if (quizIndex == quizQuestions.lastIndex) "See Results →" else "Next Question →"

        val cardBg = ContextCompat.getColor(this, R.color.surface_card)
        val cardStroke = ContextCompat.getColor(this, R.color.surface_stroke)
        val textPrimary = ContextCompat.getColor(this, R.color.text_primary)

        for (i in quizChoiceButtons.indices) {
            val btn = quizChoiceButtons[i]
            val choiceText = q.choices.getOrNull(i)
            if (choiceText != null) {
                btn.visibility = View.VISIBLE
                btn.text = choiceText
                btn.isEnabled = true
                btn.backgroundTintList = ColorStateList.valueOf(cardBg)
                btn.strokeColor = ColorStateList.valueOf(cardStroke)
                btn.setTextColor(textPrimary)
            } else {
                btn.visibility = View.GONE
            }
        }
    }

    private fun onQuizChoiceSelected(selectedIdx: Int) {
        if (quizAnswered) return
        val q = quizQuestions.getOrNull(quizIndex) ?: return
        quizAnswered = true

        val isCorrect = selectedIdx == q.correctIndex
        if (isCorrect) {
            quizScore++
            quizStreak++
            if (quizStreak > quizBestStreak) quizBestStreak = quizStreak
            if (!q.entry.mastered) quizCorrectUnmastered.add(q.entry.word)
        } else {
            quizStreak = 0
        }

        tvQuizProgressBadge.text = "${quizIndex + 1} / ${quizQuestions.size} · 🔥 $quizStreak"

        val emerald = ContextCompat.getColor(this, R.color.accent_emerald)
        val emeraldDim = ContextCompat.getColor(this, R.color.accent_emerald_dim)
        val rose = ContextCompat.getColor(this, R.color.accent_rose)
        val roseDim = Color.parseColor("#3B1522")

        for (i in quizChoiceButtons.indices) {
            val btn = quizChoiceButtons[i]
            btn.isEnabled = false
            when {
                i == q.correctIndex -> {
                    btn.backgroundTintList = ColorStateList.valueOf(emeraldDim)
                    btn.strokeColor = ColorStateList.valueOf(emerald)
                    btn.setTextColor(emerald)
                }
                i == selectedIdx && !isCorrect -> {
                    btn.backgroundTintList = ColorStateList.valueOf(roseDim)
                    btn.strokeColor = ColorStateList.valueOf(rose)
                    btn.setTextColor(rose)
                }
            }
        }

        tvQuizHint.visibility = View.VISIBLE
        btnQuizHint.visibility = View.INVISIBLE
        containerQuizAnswerBar.visibility = View.VISIBLE

        if (isCorrect) {
            tvQuizFeedback.text = "✓ Correct!  ${q.entry.word} (${q.entry.reading})"
            tvQuizFeedback.setTextColor(emerald)
        } else {
            tvQuizFeedback.text = "✕ Answer: ${q.choices[q.correctIndex]}  ·  ${q.entry.reading}"
            tvQuizFeedback.setTextColor(rose)
        }
    }

    private fun showQuizSummary() {
        containerQuizActive.visibility = View.GONE
        cardQuizEmpty.visibility = View.GONE
        cardQuizSummary.visibility = View.VISIBLE

        val total = quizQuestions.size.coerceAtLeast(1)
        val pct = ((quizScore * 100f) / total).roundToInt()
        tvQuizScoreBig.text = "$quizScore / $total ($pct%)"
        tvQuizSummaryDetail.text = "Best streak: 🔥 $quizBestStreak"

        if (quizCorrectUnmastered.isNotEmpty()) {
            btnQuizBulkMaster.visibility = View.VISIBLE
            btnQuizBulkMaster.text = "Mark ${quizCorrectUnmastered.size} Correct Word(s) as Learned ✓"
        } else {
            btnQuizBulkMaster.visibility = View.GONE
        }
    }

    private fun warmUpDictionaries() {
        uiScope.launch {
            try {
                val j1 = launch { FuriganaEngine.warmUp() }
                val j2 = launch { OfflineDictionary.ensureLoaded(this@MainActivity) }
                val j3 = launch(Dispatchers.IO) {
                    val db = VocabDatabase.getInstance(this@MainActivity)
                    db.loadCustomReadingsIntoCache()
                    db.loadMasteredWordsIntoCache()
                }
                j1.join()
                j2.join()
                j3.join()
                refreshEnModelUi()

                val backfilled = withContext(Dispatchers.IO) {
                    VocabDatabase.getInstance(this@MainActivity).backfillMissingDefinitions { word, oldReading ->
                        OfflineDictionary.lookup(word, word, oldReading)
                    }
                }
                reloadDashboard()
                if (backfilled > 0 && tabVocab.visibility == View.VISIBLE) reloadVocabList()

                tvDictStatus.text = "Offline dictionaries: Ready (JMdict + JMnedict + JLPT)"
                tvDictStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_emerald))
            } catch (e: Exception) {
                tvDictStatus.text = "Dictionary error: ${e.message}"
                tvDictStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_rose))
            }
        }
    }

    private fun refreshUiState() {
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasA11y = FuriLensAccessibilityService.isEnabled
        val supportsA11yShot = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

        cardPermissionBanner.visibility = if (hasOverlay) View.GONE else View.VISIBLE
        cardAccessibilityBanner.visibility = if (hasOverlay && supportsA11yShot && !hasA11y) View.VISIBLE else View.GONE

        if (hasOverlay) {
            tvOverlayStatus.text = "Overlay permission: Granted"
            tvOverlayStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
            btnGrantOverlay.isEnabled = false
            btnGrantOverlay.text = "Granted"
        } else {
            tvOverlayStatus.text = "Overlay permission: Required"
            tvOverlayStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
            btnGrantOverlay.isEnabled = true
            btnGrantOverlay.text = "Grant"
        }

        if (hasA11y) {
            tvA11yStatus.text = "Persistent mode (screen-lock safe): Enabled"
            tvA11yStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
            btnEnableA11y.isEnabled = false
            btnEnableA11y.text = "Active"
        } else {
            tvA11yStatus.text = "Persistent mode (screen-lock safe): Off"
            tvA11yStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            btnEnableA11y.isEnabled = supportsA11yShot
            btnEnableA11y.text = if (supportsA11yShot) "Enable" else "Android 11+"
        }

        if (OverlayService.isHealthy()) {
            tvServiceBadge.text = if (OverlayService.isPersistentModeActive()) "● Persistent" else "● Active"
            tvServiceBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
            btnToggleService.text = "Stop Furigana Overlay"
            btnToggleService.setBackgroundColor(ContextCompat.getColor(this, R.color.accent_rose))
        } else {
            tvServiceBadge.text = "○ Standby"
            tvServiceBadge.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            btnToggleService.text = if (hasA11y) "Start Persistent Overlay" else "Start Furigana Overlay"
            btnToggleService.setBackgroundColor(ContextCompat.getColor(this, R.color.accent_cyan))
        }
    }

    private fun startOverlayFlow() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Please grant Overlay permission first", Toast.LENGTH_SHORT).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }

        launchScreenCaptureConsent()
    }

    private fun launchScreenCaptureConsent() {
        // If Persistent Accessibility Mode is enabled, start immediately with ZERO casting popup!
        if (FuriLensAccessibilityService.isEnabled) {
            val serviceIntent = Intent(this, OverlayService::class.java).apply {
                action = OverlayService.ACTION_START_ACCESSIBILITY
            }
            ContextCompat.startForegroundService(this, serviceIntent)
            btnToggleService.postDelayed({ refreshUiState() }, 250)
            Toast.makeText(this, "Persistent FuriLens active! Survives screen lock.", Toast.LENGTH_SHORT).show()
            return
        }

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(mpm.createScreenCaptureIntent())
    }

    private fun notifyServiceRefreshSettings() {
        if (!OverlayService.isHealthy()) return
        val refreshIntent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_REFRESH_SETTINGS
        }
        startService(refreshIntent)
    }
}
