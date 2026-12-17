package com.furigana.overlay

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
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
    private lateinit var tvOverlayCardTitle: TextView
    private lateinit var tvOverlayCardSub: TextView
    private lateinit var btnToggleService: MaterialButton
    private lateinit var cardSrsBanner: View
    private lateinit var tvSrsBannerTitle: TextView
    private lateinit var tvSrsBannerSub: TextView
    private lateinit var btnSrsReviewNow: MaterialButton
    private lateinit var tvMasteryPct: TextView
    private lateinit var progressMastery: LinearProgressIndicator
    private lateinit var tvMasteryDetail: TextView
    private lateinit var tvJlptBreakdown: TextView
    private enum class ActivityChartMode { WORDS_SEEN, LEARNED, NEW_KANJI }
    private enum class VocabViewMode { LIST, FOLDERS, CHART }
    private enum class QuizScreen { SETUP, ACTIVE, SUMMARY, HISTORY }

    private lateinit var tvStatTotalWords: TextView
    private lateinit var tvStatDiscoveredToday: TextView
    private lateinit var tvStatUniqueKanji: TextView
    private lateinit var tvStatUniqueKanjiSub: TextView
    private lateinit var tvStatSeenToday: TextView
    private lateinit var tvStatEncounters: TextView
    private lateinit var tvActivitySubtitle: TextView
    private lateinit var chipGroupActivityMode: ChipGroup
    private lateinit var weeklyChart: WeeklyActivityChartView
    private lateinit var btnViewAllWords: MaterialButton
    private lateinit var containerFocusWords: LinearLayout
    private lateinit var tvFocusEmpty: TextView
    private var activityChartMode = ActivityChartMode.WORDS_SEEN
    private var latestDashboardSummary: DashboardSummary? = null

    // Settings views
    private lateinit var tvOverlayStatus: TextView
    private lateinit var btnGrantOverlay: MaterialButton
    private lateinit var tvA11yStatus: TextView
    private lateinit var btnEnableA11y: MaterialButton
    private lateinit var tvDictStatus: TextView
    private lateinit var chipGroupAppTheme: ChipGroup
    private lateinit var chipGroupOverlayTheme: ChipGroup
    private lateinit var btnManagePacksBackup: MaterialButton
    private lateinit var btnOpenWelcomeGuide: MaterialButton
    private lateinit var bubblePreview: BubblePreviewView
    private lateinit var tvPreviewRuby: TextView
    private var updatingThemeUi = false
    private enum class SafJsonAction { EXPORT_BACKUP, RESTORE_BACKUP, EXPORT_PACK, IMPORT_PACK }
    private var pendingSafAction: SafJsonAction? = null
    private var pendingAnkiExportEntry: VocabEntry? = null
    private val stateSelectedTabKey = "state_selected_tab"
    private lateinit var tvFontSizeLabel: TextView
    private lateinit var sliderFontScale: Slider
    private lateinit var tvIntervalLabel: TextView
    private lateinit var sliderInterval: Slider
    private lateinit var switchEventDriven: MaterialSwitch
    private lateinit var switchPillBg: MaterialSwitch
    private lateinit var switchHideMastered: MaterialSwitch
    private lateinit var switchEnglishOverlay: MaterialSwitch
    private lateinit var switchEnUseOnline: MaterialSwitch
    private lateinit var tvEnModelStatus: TextView
    private lateinit var btnDownloadEnModel: MaterialButton
    private lateinit var switchEnUseGemini: MaterialSwitch
    private lateinit var tvGeminiKeyStatus: TextView
    private lateinit var btnSetGeminiKey: MaterialButton
    private lateinit var switchBubbleEdgeDock: MaterialSwitch
    private lateinit var chipGroupBubbleBottomAction: ChipGroup
    private var updatingBubbleBottomUi = false
    private lateinit var switchBubbleShowAuto: MaterialSwitch
    private lateinit var switchBubbleShowPeek: MaterialSwitch
    private lateinit var switchBubbleShowEn: MaterialSwitch
    private lateinit var switchBubbleShowFolder: MaterialSwitch
    private lateinit var switchFolderAskName: MaterialSwitch
    private lateinit var tvBubbleSizeLabel: TextView
    private lateinit var sliderBubbleScale: Slider
    private lateinit var switchAutoDefault: MaterialSwitch
    private lateinit var switchSaveVocab: MaterialSwitch
    private lateinit var switchColorBoost: MaterialSwitch
    private lateinit var switchFocusZone: MaterialSwitch
    private lateinit var switchAppFilter: MaterialSwitch
    private lateinit var btnSelectApps: MaterialButton
    private lateinit var btnAdjustZone: MaterialButton
    private lateinit var btnAddCustomName: MaterialButton
    private lateinit var switchQuizSuggestLearned: MaterialSwitch
    private lateinit var containerQuizGradThreshold: View
    private lateinit var tvQuizGradThresholdLabel: TextView
    private lateinit var etQuizGradThreshold: EditText
    private lateinit var sliderQuizGradThreshold: Slider
    private lateinit var switchSettingsQuizSkipCorrect: MaterialSwitch
    private lateinit var btnQuizResetAnswered: MaterialButton
    private var updatingGradThresholdUi = false
    private var updatingSkipCorrectUi = false

    // Vocab tab views
    private lateinit var tvVocabStats: TextView
    private lateinit var btnVocabTools: MaterialButton
    private lateinit var chipGroupVocabViewMode: ChipGroup
    private lateinit var chipViewFolders: Chip
    private lateinit var containerVocabListMode: View
    private lateinit var cardActiveFolderBanner: View
    private lateinit var tvActiveFolderName: TextView
    private lateinit var btnActiveFolderQuiz: MaterialButton
    private lateinit var btnClearFolderFilter: MaterialButton
    private lateinit var etVocabSearch: TextInputEditText
    private lateinit var btnVocabFilter: MaterialButton
    private lateinit var tvVocabActiveFilters: TextView
    private lateinit var rvVocab: RecyclerView
    private lateinit var tvVocabEmpty: TextView
    private lateinit var vocabAdapter: VocabAdapter

    // Vocab Session Folders views
    private lateinit var containerVocabFoldersMode: View
    private lateinit var btnCreateFolder: MaterialButton
    private lateinit var rvFolders: RecyclerView
    private lateinit var tvFoldersEmpty: TextView
    private lateinit var folderAdapter: FolderAdapter

    // Vocab JLPT chart views
    private lateinit var containerVocabChartMode: View
    private lateinit var chipGroupChartLevel: ChipGroup
    private lateinit var tvChartLevelTitle: TextView
    private lateinit var progressChartLevel: ProgressBar
    private lateinit var chipGroupChartStatus: ChipGroup
    private lateinit var rvKanjiChart: RecyclerView
    private lateinit var tvChartEmpty: TextView
    private lateinit var cardChartMultiSelect: View
    private lateinit var tvChartSelectedCount: TextView
    private lateinit var btnChartSelectAllFound: MaterialButton
    private lateinit var btnChartCancelSelect: MaterialButton
    private lateinit var btnChartApplyLearned: MaterialButton
    private lateinit var btnChartApplyLearning: MaterialButton
    private lateinit var kanjiChartAdapter: KanjiChartAdapter

    private var currentFilter = VocabFilter.ALL
    private var currentSort = VocabSort.RECENT
    private var currentQuery = ""
    private var currentVocabJlptFilter = "ALL"
    private var currentVocabViewMode = VocabViewMode.LIST
    private var activeVocabFolderId: Long? = null
    private var activeVocabFolderName: String? = null
    private var currentChartLevel = "N5"
    private var currentChartStatus: KanjiTileState? = null

    // Quiz Hub views & state
    private lateinit var tvQuizHeaderSub: TextView
    private lateinit var btnQuizSetup: MaterialButton
    private lateinit var btnQuizHistory: MaterialButton
    private lateinit var tvQuizProgressBadge: TextView

    private lateinit var containerQuizSetup: View
    private lateinit var cardQuizFolderBanner: View
    private lateinit var tvQuizFolderBannerName: TextView
    private lateinit var btnClearQuizFolder: MaterialButton
    private var activeQuizFolderId: Long? = null
    private var activeQuizFolderName: String? = null
    private lateinit var tvQuizPresetMatched: TextView
    private lateinit var tvQuizPresetSummary: TextView
    private lateinit var tvQuizPresetJlpt: TextView
    private lateinit var btnToggleQuizCustomize: MaterialButton
    private lateinit var containerQuizCustomize: View
    private lateinit var chipGroupQuizStatus: ChipGroup
    private lateinit var chipGroupQuizFocus: ChipGroup
    private lateinit var tvQuizFocusDesc: TextView
    private lateinit var chipGroupQuizJlpt: ChipGroup
    private lateinit var chipJlptAll: Chip
    private lateinit var jlptLevelChips: Map<String, Chip>
    private lateinit var chipGroupQuizMode: ChipGroup
    private lateinit var chipGroupQuizStyle: ChipGroup
    private lateinit var containerQuizCountSection: View
    private lateinit var chipGroupQuizCount: ChipGroup
    private lateinit var containerQuizTimeSection: View
    private lateinit var chipGroupQuizTimeLimit: ChipGroup
    private lateinit var switchQuizSkipCorrect: MaterialSwitch
    private lateinit var btnQuizStart: MaterialButton
    private lateinit var tvQuizSetupHint: TextView

    private lateinit var containerQuizActive: View
    private lateinit var progressQuizTimer: ProgressBar
    private lateinit var tvQuizMeta: TextView
    private lateinit var tvQuizPrompt: TextView
    private lateinit var tvQuizHint: TextView
    private lateinit var btnQuizHint: MaterialButton
    private lateinit var btnQuizSpeak: MaterialButton
    private lateinit var quizChoiceButtons: List<MaterialButton>
    private lateinit var containerQuizAnswerBar: View
    private lateinit var tvQuizFeedback: TextView
    private lateinit var tvQuizContextSentence: TextView
    private lateinit var tvQuizSrsUpdate: TextView
    private lateinit var chipQuizFocusDue: Chip
    private lateinit var btnQuizMarkLearned: MaterialButton
    private lateinit var btnQuizNext: MaterialButton

    private lateinit var cardQuizSummary: View
    private lateinit var tvQuizScoreBig: TextView
    private lateinit var tvQuizSummaryDetail: TextView
    private lateinit var containerQuizGraduates: View
    private lateinit var tvQuizGraduatesSub: TextView
    private lateinit var containerQuizGraduateList: LinearLayout
    private lateinit var btnQuizGraduateSelected: MaterialButton
    private lateinit var btnQuizChangeSetup: MaterialButton
    private lateinit var btnQuizRestart: MaterialButton

    private lateinit var containerQuizHistory: View
    private lateinit var tvHistorySessions: TextView
    private lateinit var tvHistoryAccuracy: TextView
    private lateinit var tvHistoryBestStreak: TextView
    private lateinit var btnClearQuizHistory: MaterialButton
    private lateinit var containerQuizHistoryList: LinearLayout
    private lateinit var tvHistoryEmpty: TextView

    private var quizStatusFilter = QuizStatusFilter.LEARNING
    private var quizFocus = QuizFocus.BALANCED
    private var quizMode = QuizMode.READING
    private var quizPlayStyle = QuizPlayStyle.NORMAL
    private var quizCountLimit = 10
    private var quizTimeLimitSec = 60
    private var quizJlptFilter: Set<String> = emptySet()
    private var quizSkipCorrect = false
    private var updatingJlptChips = false
    private var quizSubScreen = QuizScreen.SETUP

    private var quizQuestions: List<QuizQuestion> = emptyList()
    private var quizIndex = 0
    private var quizAttemptedCount = 0
    private var quizScore = 0
    private var quizStreak = 0
    private var quizBestStreak = 0
    private var quizAnswered = false
    private val quizGraduationCandidates = LinkedHashMap<String, VocabEntry>()
    private val quizGraduateCheckboxes = LinkedHashMap<String, CheckBox>()
    private var currentHistoryRowId = 0L
    private var quizSessionJob: Job? = null
    private var quizCountJob: Job? = null
    private var quizCountDownTimer: CountDownTimer? = null
    private var quizAutoAdvanceJob: Job? = null
    private var quizTimeRemainingMs = 0L

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        launchScreenCaptureConsent()
    }

    private val ankiPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        val pending = pendingAnkiExportEntry
        pendingAnkiExportEntry = null
        if (pending != null) {
            runAnkiExportNow(pending)
        }
    }

    private val createJsonDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val action = pendingSafAction
        pendingSafAction = null
        if (uri != null && action != null) {
            handleExportJsonUri(uri, action)
        }
    }

    private val openJsonDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val action = pendingSafAction
        pendingSafAction = null
        if (uri != null && action != null) {
            handleImportJsonUri(uri, action)
        }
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
        } else {
            Toast.makeText(this, "Screen capture permission is required to read kanji", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        applySavedThemePreference()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val isNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isNight
            isAppearanceLightNavigationBars = !isNight
        }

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
        maybeAutoStartPersistentOverlay()

        if (!OverlayPrefs.hasShownWelcomeGuide(this)) {
            if (Settings.canDrawOverlays(this)) {
                OverlayPrefs.setWelcomeGuideShown(this, true)
            } else {
                rootContainer.post { showWelcomeGuideSheet() }
            }
        }

        val savedTabId = savedInstanceState?.getInt(stateSelectedTabKey, R.id.nav_dashboard) ?: R.id.nav_dashboard
        if (savedTabId != R.id.nav_dashboard) {
            bottomNav.selectedItemId = savedTabId
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::bottomNav.isInitialized) {
            outState.putInt(stateSelectedTabKey, bottomNav.selectedItemId)
        }
    }

    private fun applySavedThemePreference() {
        val targetMode = when (OverlayPrefs.getAppThemeMode(this)) {
            "light" -> AppCompatDelegate.MODE_NIGHT_NO
            "system" -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            else -> AppCompatDelegate.MODE_NIGHT_YES
        }
        if (AppCompatDelegate.getDefaultNightMode() != targetMode) {
            AppCompatDelegate.setDefaultNightMode(targetMode)
        }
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
        tvOverlayCardTitle = findViewById(R.id.tvOverlayCardTitle)
        tvOverlayCardSub = findViewById(R.id.tvOverlayCardSub)
        btnToggleService = findViewById(R.id.btnToggleService)
        cardSrsBanner = findViewById(R.id.cardSrsBanner)
        tvSrsBannerTitle = findViewById(R.id.tvSrsBannerTitle)
        tvSrsBannerSub = findViewById(R.id.tvSrsBannerSub)
        btnSrsReviewNow = findViewById(R.id.btnSrsReviewNow)
        tvMasteryPct = findViewById(R.id.tvMasteryPct)
        progressMastery = findViewById(R.id.progressMastery)
        tvMasteryDetail = findViewById(R.id.tvMasteryDetail)
        tvJlptBreakdown = findViewById(R.id.tvJlptBreakdown)
        tvStatTotalWords = findViewById(R.id.tvStatTotalWords)
        tvStatDiscoveredToday = findViewById(R.id.tvStatDiscoveredToday)
        tvStatUniqueKanji = findViewById(R.id.tvStatUniqueKanji)
        tvStatUniqueKanjiSub = findViewById(R.id.tvStatUniqueKanjiSub)
        tvStatSeenToday = findViewById(R.id.tvStatSeenToday)
        tvStatEncounters = findViewById(R.id.tvStatEncounters)
        tvActivitySubtitle = findViewById(R.id.tvActivitySubtitle)
        chipGroupActivityMode = findViewById(R.id.chipGroupActivityMode)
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
        chipGroupAppTheme = findViewById(R.id.chipGroupAppTheme)
        chipGroupOverlayTheme = findViewById(R.id.chipGroupOverlayTheme)
        btnManagePacksBackup = findViewById(R.id.btnManagePacksBackup)
        btnOpenWelcomeGuide = findViewById(R.id.btnOpenWelcomeGuide)
        bubblePreview = findViewById(R.id.bubblePreview)
        tvPreviewRuby = findViewById(R.id.tvPreviewRuby)
        tvFontSizeLabel = findViewById(R.id.tvFontSizeLabel)
        sliderFontScale = findViewById(R.id.sliderFontScale)
        tvIntervalLabel = findViewById(R.id.tvIntervalLabel)
        sliderInterval = findViewById(R.id.sliderInterval)
        switchEventDriven = findViewById(R.id.switchEventDriven)
        switchPillBg = findViewById(R.id.switchPillBg)
        switchHideMastered = findViewById(R.id.switchHideMastered)
        switchEnglishOverlay = findViewById(R.id.switchEnglishOverlay)
        switchEnUseOnline = findViewById(R.id.switchEnUseOnline)
        tvEnModelStatus = findViewById(R.id.tvEnModelStatus)
        btnDownloadEnModel = findViewById(R.id.btnDownloadEnModel)
        switchEnUseGemini = findViewById(R.id.switchEnUseGemini)
        tvGeminiKeyStatus = findViewById(R.id.tvGeminiKeyStatus)
        btnSetGeminiKey = findViewById(R.id.btnSetGeminiKey)
        switchBubbleEdgeDock = findViewById(R.id.switchBubbleEdgeDock)
        chipGroupBubbleBottomAction = findViewById(R.id.chipGroupBubbleBottomAction)
        switchBubbleShowAuto = findViewById(R.id.switchBubbleShowAuto)
        switchBubbleShowPeek = findViewById(R.id.switchBubbleShowPeek)
        switchBubbleShowEn = findViewById(R.id.switchBubbleShowEn)
        switchBubbleShowFolder = findViewById(R.id.switchBubbleShowFolder)
        switchFolderAskName = findViewById(R.id.switchFolderAskName)
        tvBubbleSizeLabel = findViewById(R.id.tvBubbleSizeLabel)
        sliderBubbleScale = findViewById(R.id.sliderBubbleScale)
        switchAutoDefault = findViewById(R.id.switchAutoDefault)
        switchSaveVocab = findViewById(R.id.switchSaveVocab)
        switchColorBoost = findViewById(R.id.switchColorBoost)
        switchFocusZone = findViewById(R.id.switchFocusZone)
        switchAppFilter = findViewById(R.id.switchAppFilter)
        btnSelectApps = findViewById(R.id.btnSelectApps)
        btnAdjustZone = findViewById(R.id.btnAdjustZone)
        btnAddCustomName = findViewById(R.id.btnAddCustomName)
        switchQuizSuggestLearned = findViewById(R.id.switchQuizSuggestLearned)
        containerQuizGradThreshold = findViewById(R.id.containerQuizGradThreshold)
        tvQuizGradThresholdLabel = findViewById(R.id.tvQuizGradThresholdLabel)
        etQuizGradThreshold = findViewById(R.id.etQuizGradThreshold)
        sliderQuizGradThreshold = findViewById(R.id.sliderQuizGradThreshold)
        switchSettingsQuizSkipCorrect = findViewById(R.id.switchSettingsQuizSkipCorrect)
        btnQuizResetAnswered = findViewById(R.id.btnQuizResetAnswered)

        // Vocab
        tvVocabStats = findViewById(R.id.tvVocabStats)
        btnVocabTools = findViewById(R.id.btnVocabTools)
        chipGroupVocabViewMode = findViewById(R.id.chipGroupVocabViewMode)
        chipViewFolders = findViewById(R.id.chipViewFolders)
        containerVocabListMode = findViewById(R.id.containerVocabListMode)
        cardActiveFolderBanner = findViewById(R.id.cardActiveFolderBanner)
        tvActiveFolderName = findViewById(R.id.tvActiveFolderName)
        btnActiveFolderQuiz = findViewById(R.id.btnActiveFolderQuiz)
        btnClearFolderFilter = findViewById(R.id.btnClearFolderFilter)
        etVocabSearch = findViewById(R.id.etVocabSearch)
        btnVocabFilter = findViewById(R.id.btnVocabFilter)
        tvVocabActiveFilters = findViewById(R.id.tvVocabActiveFilters)
        rvVocab = findViewById(R.id.rvVocab)
        tvVocabEmpty = findViewById(R.id.tvVocabEmpty)

        // Vocab Session Folders
        containerVocabFoldersMode = findViewById(R.id.containerVocabFoldersMode)
        btnCreateFolder = findViewById(R.id.btnCreateFolder)
        rvFolders = findViewById(R.id.rvFolders)
        tvFoldersEmpty = findViewById(R.id.tvFoldersEmpty)

        // Vocab JLPT chart
        containerVocabChartMode = findViewById(R.id.containerVocabChartMode)
        chipGroupChartLevel = findViewById(R.id.chipGroupChartLevel)
        tvChartLevelTitle = findViewById(R.id.tvChartLevelTitle)
        progressChartLevel = findViewById(R.id.progressChartLevel)
        chipGroupChartStatus = findViewById(R.id.chipGroupChartStatus)
        rvKanjiChart = findViewById(R.id.rvKanjiChart)
        tvChartEmpty = findViewById(R.id.tvChartEmpty)
        cardChartMultiSelect = findViewById(R.id.cardChartMultiSelect)
        tvChartSelectedCount = findViewById(R.id.tvChartSelectedCount)
        btnChartSelectAllFound = findViewById(R.id.btnChartSelectAllFound)
        btnChartCancelSelect = findViewById(R.id.btnChartCancelSelect)
        btnChartApplyLearned = findViewById(R.id.btnChartApplyLearned)
        btnChartApplyLearning = findViewById(R.id.btnChartApplyLearning)

        // Quiz
        tvQuizHeaderSub = findViewById(R.id.tvQuizHeaderSub)
        btnQuizSetup = findViewById(R.id.btnQuizSetup)
        btnQuizHistory = findViewById(R.id.btnQuizHistory)
        tvQuizProgressBadge = findViewById(R.id.tvQuizProgressBadge)

        containerQuizSetup = findViewById(R.id.containerQuizSetup)
        cardQuizFolderBanner = findViewById(R.id.cardQuizFolderBanner)
        tvQuizFolderBannerName = findViewById(R.id.tvQuizFolderBannerName)
        btnClearQuizFolder = findViewById(R.id.btnClearQuizFolder)
        tvQuizPresetMatched = findViewById(R.id.tvQuizPresetMatched)
        tvQuizPresetSummary = findViewById(R.id.tvQuizPresetSummary)
        tvQuizPresetJlpt = findViewById(R.id.tvQuizPresetJlpt)
        btnToggleQuizCustomize = findViewById(R.id.btnToggleQuizCustomize)
        containerQuizCustomize = findViewById(R.id.containerQuizCustomize)
        chipGroupQuizStatus = findViewById(R.id.chipGroupQuizStatus)
        chipGroupQuizFocus = findViewById(R.id.chipGroupQuizFocus)
        chipQuizFocusDue = findViewById(R.id.chipQuizFocusDue)
        tvQuizFocusDesc = findViewById(R.id.tvQuizFocusDesc)
        chipGroupQuizJlpt = findViewById(R.id.chipGroupQuizJlpt)
        chipJlptAll = findViewById(R.id.chipJlptAll)
        jlptLevelChips = linkedMapOf(
            "N5" to findViewById(R.id.chipJlptN5),
            "N4" to findViewById(R.id.chipJlptN4),
            "N3" to findViewById(R.id.chipJlptN3),
            "N2" to findViewById(R.id.chipJlptN2),
            "N1" to findViewById(R.id.chipJlptN1),
            "OTHER" to findViewById(R.id.chipJlptOther)
        )
        chipGroupQuizMode = findViewById(R.id.chipGroupQuizMode)
        chipGroupQuizStyle = findViewById(R.id.chipGroupQuizStyle)
        containerQuizCountSection = findViewById(R.id.containerQuizCountSection)
        chipGroupQuizCount = findViewById(R.id.chipGroupQuizCount)
        containerQuizTimeSection = findViewById(R.id.containerQuizTimeSection)
        chipGroupQuizTimeLimit = findViewById(R.id.chipGroupQuizTimeLimit)
        switchQuizSkipCorrect = findViewById(R.id.switchQuizSkipCorrect)
        btnQuizStart = findViewById(R.id.btnQuizStart)
        tvQuizSetupHint = findViewById(R.id.tvQuizSetupHint)

        containerQuizActive = findViewById(R.id.containerQuizActive)
        progressQuizTimer = findViewById(R.id.progressQuizTimer)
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
        tvQuizContextSentence = findViewById(R.id.tvQuizContextSentence)
        tvQuizSrsUpdate = findViewById(R.id.tvQuizSrsUpdate)
        btnQuizMarkLearned = findViewById(R.id.btnQuizMarkLearned)
        btnQuizNext = findViewById(R.id.btnQuizNext)

        cardQuizSummary = findViewById(R.id.cardQuizSummary)
        tvQuizScoreBig = findViewById(R.id.tvQuizScoreBig)
        tvQuizSummaryDetail = findViewById(R.id.tvQuizSummaryDetail)
        containerQuizGraduates = findViewById(R.id.containerQuizGraduates)
        tvQuizGraduatesSub = findViewById(R.id.tvQuizGraduatesSub)
        containerQuizGraduateList = findViewById(R.id.containerQuizGraduateList)
        btnQuizGraduateSelected = findViewById(R.id.btnQuizGraduateSelected)
        btnQuizChangeSetup = findViewById(R.id.btnQuizChangeSetup)
        btnQuizRestart = findViewById(R.id.btnQuizRestart)

        containerQuizHistory = findViewById(R.id.containerQuizHistory)
        tvHistorySessions = findViewById(R.id.tvHistorySessions)
        tvHistoryAccuracy = findViewById(R.id.tvHistoryAccuracy)
        tvHistoryBestStreak = findViewById(R.id.tvHistoryBestStreak)
        btnClearQuizHistory = findViewById(R.id.btnClearQuizHistory)
        containerQuizHistoryList = findViewById(R.id.containerQuizHistoryList)
        tvHistoryEmpty = findViewById(R.id.tvHistoryEmpty)
    }

    override fun onResume() {
        super.onResume()
        OverlayService.onStateChangedListener = {
            runOnUiThread { refreshUiState() }
        }
        FuriLensAccessibilityService.onConnectionChangedListener = {
            runOnUiThread { refreshUiState() }
        }
        notifyServicePaused(true)
        refreshUiState()
        switchFocusZone.isChecked = OverlayPrefs.isFocusZoneEnabled(this)
        switchHideMastered.isChecked = OverlayPrefs.isHideMasteredEnabled(this)
        switchEnglishOverlay.isChecked = OverlayPrefs.isEnglishOverlayMode(this)
        switchEnUseOnline.isChecked = OverlayPrefs.isEnUseOnlineEnabled(this)
        switchEnUseGemini.isChecked = OverlayPrefs.isEnUseGeminiEnabled(this)
        refreshGeminiKeyUi()
        switchBubbleEdgeDock.isChecked = OverlayPrefs.isBubbleEdgeDockEnabled(this)
        switchBubbleShowAuto.isChecked = OverlayPrefs.isShowAutoBadge(this)
        switchBubbleShowPeek.isChecked = OverlayPrefs.isShowPeekBadge(this)
        switchBubbleShowEn.isChecked = OverlayPrefs.isShowEnglishBadge(this)
        val showFolder = OverlayPrefs.isShowFolderBadge(this)
        switchBubbleShowFolder.isChecked = showFolder
        switchFolderAskName.isChecked = OverlayPrefs.isAskFolderNameOnRecord(this)
        syncBubbleBottomActionUi(OverlayPrefs.getBubbleBottomAction(this))
        val savedBubblePct = ((OverlayPrefs.getBubbleScale(this) * 100f) / 5f).roundToInt() * 5
        val clampedBubblePct = savedBubblePct.coerceIn(70, 130)
        sliderBubbleScale.value = clampedBubblePct.toFloat()
        tvBubbleSizeLabel.text = "Bubble size: $clampedBubblePct%"
        syncThemeChipsUi()
        updateBubblePreview()
        syncQuizGradSettingsUi()
        reloadDashboard()
        if (tabVocab.visibility == View.VISIBLE) {
            when (currentVocabViewMode) {
                VocabViewMode.CHART -> reloadKanjiChart()
                VocabViewMode.FOLDERS -> reloadFoldersList()
                VocabViewMode.LIST -> reloadVocabList()
            }
        }
        if (tabQuiz.visibility == View.VISIBLE && quizSubScreen == QuizScreen.SETUP) {
            refreshQuizAvailableCount()
        }
    }

    override fun onPause() {
        super.onPause()
        cancelQuizTimers()
        if (quizSubScreen == QuizScreen.ACTIVE && quizPlayStyle == QuizPlayStyle.TIME_ATTACK) {
            setQuizScreen(QuizScreen.SETUP)
        }
        OverlayService.onStateChangedListener = null
        FuriLensAccessibilityService.onConnectionChangedListener = null
        notifyServicePaused(false)
    }

    override fun onStop() {
        super.onStop()
        notifyServicePaused(false)
    }

    override fun onDestroy() {
        cancelQuizTimers()
        notifyServicePaused(false)
        tts?.stop()
        tts?.shutdown()
        tts = null
        uiScope.cancel()
        super.onDestroy()
    }

    private fun cancelQuizTimers() {
        quizCountDownTimer?.cancel()
        quizCountDownTimer = null
        quizAutoAdvanceJob?.cancel()
        quizAutoAdvanceJob = null
    }

    private fun leaveQuizTabIfNeeded() {
        if (tabQuiz.visibility == View.VISIBLE) {
            cancelQuizTimers()
            if (quizSubScreen == QuizScreen.ACTIVE && quizPlayStyle == QuizPlayStyle.TIME_ATTACK) {
                setQuizScreen(QuizScreen.SETUP)
            }
        }
    }

    private fun notifyServicePaused(paused: Boolean) {
        if (!OverlayService.isHealthy()) return
        val intent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_SET_PAUSED
            putExtra(OverlayService.EXTRA_PAUSED, paused)
        }
        startService(intent)
    }

    private fun leaveVocabTabIfNeeded() {
        if (tabVocab.visibility == View.VISIBLE && ::kanjiChartAdapter.isInitialized) {
            kanjiChartAdapter.clearSelection()
        }
    }

    private fun setupNavigation() {
        bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_dashboard -> {
                    leaveQuizTabIfNeeded()
                    leaveVocabTabIfNeeded()
                    tabDashboard.visibility = View.VISIBLE
                    tabVocab.visibility = View.GONE
                    tabQuiz.visibility = View.GONE
                    tabSettings.visibility = View.GONE
                    reloadDashboard()
                    true
                }
                R.id.nav_vocab -> {
                    leaveQuizTabIfNeeded()
                    tabDashboard.visibility = View.GONE
                    tabVocab.visibility = View.VISIBLE
                    tabQuiz.visibility = View.GONE
                    tabSettings.visibility = View.GONE
                    when (currentVocabViewMode) {
                        VocabViewMode.CHART -> reloadKanjiChart()
                        VocabViewMode.FOLDERS -> reloadFoldersList()
                        VocabViewMode.LIST -> reloadVocabList()
                    }
                    true
                }
                R.id.nav_quiz -> {
                    leaveVocabTabIfNeeded()
                    tabDashboard.visibility = View.GONE
                    tabVocab.visibility = View.GONE
                    tabQuiz.visibility = View.VISIBLE
                    tabSettings.visibility = View.GONE
                    if (quizSubScreen == QuizScreen.SETUP) {
                        refreshQuizAvailableCount()
                    } else if (quizSubScreen == QuizScreen.HISTORY) {
                        loadQuizHistoryData()
                    }
                    true
                }
                R.id.nav_settings -> {
                    leaveQuizTabIfNeeded()
                    leaveVocabTabIfNeeded()
                    tabDashboard.visibility = View.GONE
                    tabVocab.visibility = View.GONE
                    tabQuiz.visibility = View.GONE
                    tabSettings.visibility = View.VISIBLE
                    syncQuizGradSettingsUi()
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

        btnSrsReviewNow.setOnClickListener {
            activeQuizFolderId = null
            activeQuizFolderName = null
            syncQuizFolderBannerUi()
            quizStatusFilter = QuizStatusFilter.LEARNING
            quizFocus = QuizFocus.DUE_REVIEWS
            OverlayPrefs.setQuizStatusFilter(this, quizStatusFilter)
            OverlayPrefs.setQuizFocus(this, quizFocus)
            restoreSavedQuizSetupUi()
            bottomNav.selectedItemId = R.id.nav_quiz
            startNewQuizSession()
        }

        btnManagePacksBackup.setOnClickListener {
            showPacksAndBackupSheet()
        }

        btnOpenWelcomeGuide.setOnClickListener {
            showWelcomeGuideSheet()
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

        // Font scale slider + Overlay Furigana theme + live preview
        val savedPct = ((OverlayPrefs.getFontScale(this) * 100f) / 10f).roundToInt() * 10
        val clampedPct = savedPct.coerceIn(70, 150)
        sliderFontScale.value = clampedPct.toFloat()
        tvFontSizeLabel.text = "Furigana size: $clampedPct%"

        val savedOverlayTheme = OverlayPrefs.getOverlayTheme(this)
        chipGroupOverlayTheme.check(
            when (savedOverlayTheme) {
                OverlayTheme.SAKURA -> R.id.chipOverlayThemeSakura
                OverlayTheme.AMBER -> R.id.chipOverlayThemeAmber
                OverlayTheme.WHITE -> R.id.chipOverlayThemeWhite
                OverlayTheme.CYAN -> R.id.chipOverlayThemeCyan
            }
        )
        updatePreviewRuby(clampedPct / 100f, OverlayPrefs.isPillBackgroundEnabled(this))

        chipGroupOverlayTheme.setOnCheckedStateChangeListener { _, checkedIds ->
            val theme = when (checkedIds.firstOrNull()) {
                R.id.chipOverlayThemeSakura -> OverlayTheme.SAKURA
                R.id.chipOverlayThemeAmber -> OverlayTheme.AMBER
                R.id.chipOverlayThemeWhite -> OverlayTheme.WHITE
                else -> OverlayTheme.CYAN
            }
            OverlayPrefs.setOverlayTheme(this, theme)
            updatePreviewRuby(sliderFontScale.value / 100f, switchPillBg.isChecked)
            notifyServiceRefreshSettings()
        }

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

        switchEnUseOnline.isChecked = OverlayPrefs.isEnUseOnlineEnabled(this)
        switchEnUseOnline.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setEnUseOnlineEnabled(this, isChecked)
            EnglishTranslator.clearCache()
        }

        switchEnUseGemini.isChecked = OverlayPrefs.isEnUseGeminiEnabled(this)
        refreshGeminiKeyUi()
        switchEnUseGemini.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setEnUseGeminiEnabled(this, isChecked)
            EnglishTranslator.clearCache()
            if (isChecked && OverlayPrefs.getGeminiApiKey(this).isBlank()) {
                showGeminiKeyDialog()
            }
            refreshGeminiKeyUi()
        }
        btnSetGeminiKey.setOnClickListener {
            showGeminiKeyDialog()
        }

        switchBubbleEdgeDock.isChecked = OverlayPrefs.isBubbleEdgeDockEnabled(this)
        switchBubbleEdgeDock.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setBubbleEdgeDockEnabled(this, isChecked)
            notifyServiceRefreshSettings()
        }

        switchBubbleShowAuto.isChecked = OverlayPrefs.isShowAutoBadge(this)
        switchBubbleShowAuto.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setShowAutoBadge(this, isChecked)
            updateBubblePreview()
            notifyServiceRefreshSettings()
        }

        switchBubbleShowPeek.isChecked = OverlayPrefs.isShowPeekBadge(this)
        switchBubbleShowPeek.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setShowPeekBadge(this, isChecked)
            updateBubblePreview()
            notifyServiceRefreshSettings()
        }

        syncBubbleBottomActionUi(OverlayPrefs.getBubbleBottomAction(this))
        chipGroupBubbleBottomAction.setOnCheckedStateChangeListener { _, checkedIds ->
            if (updatingBubbleBottomUi) return@setOnCheckedStateChangeListener
            val action = when (checkedIds.firstOrNull()) {
                R.id.chipBubbleBottomPeek -> BubbleBottomAction.PEEK
                R.id.chipBubbleBottomAuto -> BubbleBottomAction.AUTO
                R.id.chipBubbleBottomEn -> BubbleBottomAction.EN
                R.id.chipBubbleBottomRec -> BubbleBottomAction.REC
                R.id.chipBubbleBottomNone -> BubbleBottomAction.NONE
                else -> BubbleBottomAction.SCAN
            }
            OverlayPrefs.setBubbleBottomAction(this, action)
            syncBubbleBottomActionUi(action)
            updateBubblePreview()
            notifyServiceRefreshSettings()
        }

        switchBubbleShowEn.isChecked = OverlayPrefs.isShowEnglishBadge(this)
        switchBubbleShowEn.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setShowEnglishBadge(this, isChecked)
            updateBubblePreview()
            notifyServiceRefreshSettings()
        }

        val initShowFolder = OverlayPrefs.isShowFolderBadge(this)
        switchBubbleShowFolder.isChecked = initShowFolder
        switchFolderAskName.isChecked = OverlayPrefs.isAskFolderNameOnRecord(this)
        syncBubbleBottomActionUi(OverlayPrefs.getBubbleBottomAction(this))

        switchBubbleShowFolder.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setShowFolderBadge(this, isChecked)
            syncBubbleBottomActionUi(OverlayPrefs.getBubbleBottomAction(this))
            updateBubblePreview()
            notifyServiceRefreshSettings()
        }

        switchFolderAskName.setOnCheckedChangeListener { _, isChecked ->
            OverlayPrefs.setAskFolderNameOnRecord(this, isChecked)
        }

        val initialBubblePct = ((OverlayPrefs.getBubbleScale(this) * 100f) / 5f).roundToInt() * 5
        val clampedInitBubblePct = initialBubblePct.coerceIn(70, 130)
        sliderBubbleScale.value = clampedInitBubblePct.toFloat()
        tvBubbleSizeLabel.text = "Bubble size: $clampedInitBubblePct%"
        sliderBubbleScale.addOnChangeListener { _, value, _ ->
            val pct = value.roundToInt().coerceIn(70, 130)
            OverlayPrefs.setBubbleScale(this, pct / 100f)
            tvBubbleSizeLabel.text = "Bubble size: $pct%"
            updateBubblePreview()
            notifyServiceRefreshSettings()
        }

        syncThemeChipsUi()
        chipGroupAppTheme.setOnCheckedStateChangeListener { _, checkedIds ->
            if (updatingThemeUi) return@setOnCheckedStateChangeListener
            val mode = when (checkedIds.firstOrNull()) {
                R.id.chipThemeLight -> "light"
                R.id.chipThemeSystem -> "system"
                else -> "dark"
            }
            if (mode != OverlayPrefs.getAppThemeMode(this)) {
                OverlayPrefs.setAppThemeMode(this, mode)
                applySavedThemePreference()
            }
        }
        updateBubblePreview()

        chipGroupActivityMode.setOnCheckedStateChangeListener { _, checkedIds ->
            activityChartMode = when (checkedIds.firstOrNull()) {
                R.id.chipActivityLearned -> ActivityChartMode.LEARNED
                R.id.chipActivityNewKanji -> ActivityChartMode.NEW_KANJI
                else -> ActivityChartMode.WORDS_SEEN
            }
            applyActivityChart()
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

        setupQuizGradSettings()
    }

    private fun syncQuizGradSettingsUi() {
        updatingGradThresholdUi = true
        try {
            val enabled = OverlayPrefs.isQuizGraduateEnabled(this)
            val threshold = OverlayPrefs.getQuizGraduateThreshold(this)
            switchQuizSuggestLearned.isChecked = enabled
            containerQuizGradThreshold.visibility = if (enabled) View.VISIBLE else View.GONE
            tvQuizGradThresholdLabel.text = "Streak needed: ${threshold}× right in a row"
            sliderQuizGradThreshold.value = threshold.coerceIn(1, 10).toFloat()
            val text = threshold.toString()
            if (etQuizGradThreshold.text?.toString() != text) {
                etQuizGradThreshold.setText(text)
            }
        } finally {
            updatingGradThresholdUi = false
        }
        updatingSkipCorrectUi = true
        try {
            quizSkipCorrect = OverlayPrefs.isQuizSkipCorrectEnabled(this)
            switchSettingsQuizSkipCorrect.isChecked = quizSkipCorrect
            if (::switchQuizSkipCorrect.isInitialized) {
                switchQuizSkipCorrect.isChecked = quizSkipCorrect
            }
        } finally {
            updatingSkipCorrectUi = false
        }
    }

    private fun setQuizSkipCorrect(enabled: Boolean) {
        quizSkipCorrect = enabled
        OverlayPrefs.setQuizSkipCorrectEnabled(this, enabled)
        updatingSkipCorrectUi = true
        try {
            if (::switchQuizSkipCorrect.isInitialized) {
                switchQuizSkipCorrect.isChecked = enabled
            }
            if (::switchSettingsQuizSkipCorrect.isInitialized) {
                switchSettingsQuizSkipCorrect.isChecked = enabled
            }
        } finally {
            updatingSkipCorrectUi = false
        }
        refreshQuizAvailableCount()
    }

    private fun setupQuizGradSettings() {
        syncQuizGradSettingsUi()

        switchSettingsQuizSkipCorrect.setOnCheckedChangeListener { _, isChecked ->
            if (updatingSkipCorrectUi) return@setOnCheckedChangeListener
            setQuizSkipCorrect(isChecked)
        }

        btnQuizResetAnswered.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Reset Quiz Answered Progress?")
                .setMessage("This lets words you previously answered right appear in quizzes again. Your Learned status and Quiz History will stay intact.")
                .setPositiveButton("Reset") { _, _ ->
                    uiScope.launch(Dispatchers.IO) {
                        val updated = VocabDatabase.getInstance(this@MainActivity).resetQuizCorrectStreaks()
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                this@MainActivity,
                                if (updated == 0) "No answered-right progress to reset"
                                else "Reset answered progress for $updated word(s)",
                                Toast.LENGTH_SHORT
                            ).show()
                            refreshQuizAvailableCount()
                        }
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        switchQuizSuggestLearned.setOnCheckedChangeListener { _, isChecked ->
            if (updatingGradThresholdUi) return@setOnCheckedChangeListener
            OverlayPrefs.setQuizGraduateEnabled(this, isChecked)
            containerQuizGradThreshold.visibility = if (isChecked) View.VISIBLE else View.GONE
        }

        sliderQuizGradThreshold.addOnChangeListener { _, value, _ ->
            if (updatingGradThresholdUi) return@addOnChangeListener
            val threshold = value.roundToInt().coerceIn(1, 10)
            OverlayPrefs.setQuizGraduateThreshold(this, threshold)
            updatingGradThresholdUi = true
            try {
                tvQuizGradThresholdLabel.text = "Streak needed: ${threshold}× right in a row"
                val text = threshold.toString()
                etQuizGradThreshold.setText(text)
                etQuizGradThreshold.setSelection(text.length)
            } finally {
                updatingGradThresholdUi = false
            }
        }

        etQuizGradThreshold.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (updatingGradThresholdUi) return
                val raw = s?.toString()?.trim()?.toIntOrNull() ?: return
                val clamped = raw.coerceIn(1, 99)
                OverlayPrefs.setQuizGraduateThreshold(this@MainActivity, clamped)
                updatingGradThresholdUi = true
                try {
                    tvQuizGradThresholdLabel.text = "Streak needed: ${clamped}× right in a row"
                    sliderQuizGradThreshold.value = clamped.coerceIn(1, 10).toFloat()
                    if (raw != clamped) {
                        val fixed = clamped.toString()
                        etQuizGradThreshold.setText(fixed)
                        etQuizGradThreshold.setSelection(fixed.length)
                    }
                } finally {
                    updatingGradThresholdUi = false
                }
            }
        })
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

        val readingsSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, (12 * density).toInt(), 0, 0)
        }
        val tvReadingsTitle = TextView(this).apply {
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
        }
        val chipGroupQuickReadings = ChipGroup(this).apply {
            setPadding(0, (6 * density).toInt(), 0, 0)
        }
        readingsSection.addView(tvReadingsTitle)
        readingsSection.addView(chipGroupQuickReadings)
        container.addView(readingsSection)

        val dialog = AlertDialog.Builder(this)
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
            .create()
        dialog.show()

        if (initialWord.isNotBlank()) {
            uiScope.launch(Dispatchers.IO) {
                OfflineDictionary.ensureLoaded(this@MainActivity)
                val cleanWord = initialWord.trim()
                val isSingleKanji = cleanWord.length == 1 && FuriganaAligner.isKanji(cleanWord[0])
                val kanjiReadings = if (isSingleKanji) OfflineDictionary.lookupKanjiReadings(cleanWord) else null
                val altWordReadings = if (!isSingleKanji) {
                    OfflineDictionary.lookupAlternateWordReadings(cleanWord, initialReading)
                } else {
                    emptyList()
                }
                withContext(Dispatchers.Main) {
                    if (!dialog.isShowing) return@withContext
                    if (kanjiReadings != null && kanjiReadings.totalCount > 0) {
                        val summary = OfflineDictionary.formatKanjiReadingsSummary(
                            onReadings = kanjiReadings.onReadings,
                            kunReadings = kanjiReadings.kunReadings,
                            showEvenIfOnlyPrimary = true,
                            maxOn = 8,
                            maxKun = 12
                        )
                        tvReadingsTitle.text = if (summary.isNotBlank()) {
                            "$summary\nTap a reading to use & hear it:"
                        } else {
                            "Tap a reading to use & hear it:"
                        }
                        val seenNormalized = HashSet<String>()
                        val allCandidates = (kanjiReadings.onReadings + kanjiReadings.kunReadings).take(14)
                        for (raw in allCandidates) {
                            val clean = raw.replace(".", "").replace("-", "").trim()
                            if (clean.isEmpty() || !seenNormalized.add(clean)) continue
                            val chip = Chip(this@MainActivity).apply {
                                text = raw
                                isCheckable = false
                                textSize = 12f
                                setEnsureMinTouchTargetSize(false)
                                setOnClickListener {
                                    etReading.setText(clean)
                                    etReading.setSelection(clean.length)
                                    speakJapanese(clean)
                                }
                            }
                            chipGroupQuickReadings.addView(chip)
                        }
                        if (chipGroupQuickReadings.childCount > 0) {
                            readingsSection.visibility = View.VISIBLE
                        }
                    } else if (altWordReadings.isNotEmpty()) {
                        tvReadingsTitle.text = "Other dictionary readings (tap to use):"
                        for (alt in altWordReadings) {
                            val chip = Chip(this@MainActivity).apply {
                                text = alt
                                isCheckable = false
                                textSize = 12f
                                setEnsureMinTouchTargetSize(false)
                                setOnClickListener {
                                    etReading.setText(alt)
                                    etReading.setSelection(alt.length)
                                    speakJapanese(alt)
                                }
                            }
                            chipGroupQuickReadings.addView(chip)
                        }
                        readingsSection.visibility = View.VISIBLE
                    }
                }
            }
        }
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
        val theme = OverlayPrefs.getOverlayTheme(this)
        val density = resources.displayMetrics.density
        tvPreviewRuby.textSize = (11.5f * scale).coerceIn(8.5f, 18f)
        if (pillEnabled && !theme.forceTransparentPill) {
            tvPreviewRuby.background = GradientDrawable().apply {
                cornerRadius = 6f * density
                setColor(theme.pillBgColor)
                setStroke((1f * density).toInt(), theme.pillBorderColor)
            }
            tvPreviewRuby.setTextColor(theme.textColor)
        } else {
            tvPreviewRuby.setBackgroundColor(Color.TRANSPARENT)
            tvPreviewRuby.setTextColor(
                if (theme == OverlayTheme.WHITE) ContextCompat.getColor(this, R.color.text_primary)
                else theme.previewAccentColor
            )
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
                latestDashboardSummary = summary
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
                tvStatUniqueKanjiSub.text = "${summary.uniqueKanjiSeenToday} seen today · +${summary.newUniqueKanjiToday} new"
                tvStatSeenToday.text = summary.seenToday.toString()
                tvStatEncounters.text = summary.totalEncounters.toString()

                when {
                    summary.srsDueCount > 0 -> {
                        cardSrsBanner.visibility = View.VISIBLE
                        val estMin = SrsScheduler.estimateMinutes(summary.srsDueCount)
                        tvSrsBannerTitle.text = if (summary.srsDueCount == 1) {
                            "1 Review Due"
                        } else {
                            "${summary.srsDueCount} Reviews Due"
                        }
                        tvSrsBannerSub.text = "Quick refresh before you forget · ~$estMin min"
                    }
                    summary.learningWords > 0 -> {
                        cardSrsBanner.visibility = View.VISIBLE
                        val ready = minOf(summary.learningWords, 10)
                        tvSrsBannerTitle.text = "Daily Quick Review"
                        tvSrsBannerSub.text = "$ready frequent words ready · ~1 min"
                    }
                    else -> {
                        cardSrsBanner.visibility = View.GONE
                    }
                }

                applyActivityChart()
                renderFocusWords(summary.focusWords)
            }
        }
    }

    private fun syncThemeChipsUi() {
        updatingThemeUi = true
        try {
            val id = when (OverlayPrefs.getAppThemeMode(this)) {
                "light" -> R.id.chipThemeLight
                "system" -> R.id.chipThemeSystem
                else -> R.id.chipThemeDark
            }
            chipGroupAppTheme.check(id)
        } finally {
            updatingThemeUi = false
        }
    }

    private fun syncBubbleBottomActionUi(action: BubbleBottomAction) {
        updatingBubbleBottomUi = true
        try {
            val chipId = when (action) {
                BubbleBottomAction.PEEK -> R.id.chipBubbleBottomPeek
                BubbleBottomAction.AUTO -> R.id.chipBubbleBottomAuto
                BubbleBottomAction.EN -> R.id.chipBubbleBottomEn
                BubbleBottomAction.REC -> R.id.chipBubbleBottomRec
                BubbleBottomAction.NONE -> R.id.chipBubbleBottomNone
                BubbleBottomAction.SCAN -> R.id.chipBubbleBottomScan
            }
            if (chipGroupBubbleBottomAction.checkedChipId != chipId) {
                chipGroupBubbleBottomAction.check(chipId)
            }
        } finally {
            updatingBubbleBottomUi = false
        }

        fun applyBadgeSwitchState(
            sw: MaterialSwitch,
            normalText: String,
            pinnedText: String,
            isPinned: Boolean
        ) {
            sw.text = if (isPinned) pinnedText else normalText
            sw.isEnabled = !isPinned
            sw.alpha = if (isPinned) 0.50f else 1f
        }

        applyBadgeSwitchState(
            switchBubbleShowAuto,
            normalText = "Show AUTO badge (toggle auto-scan)",
            pinnedText = "AUTO badge (pinned to bottom button)",
            isPinned = action == BubbleBottomAction.AUTO
        )
        applyBadgeSwitchState(
            switchBubbleShowPeek,
            normalText = "Show PEEK badge (tap kanji for meaning & audio)",
            pinnedText = "PEEK badge (pinned to bottom button)",
            isPinned = action == BubbleBottomAction.PEEK
        )
        applyBadgeSwitchState(
            switchBubbleShowEn,
            normalText = "Show EN badge (Full-English Cover mode)",
            pinnedText = "EN badge (pinned to bottom button)",
            isPinned = action == BubbleBottomAction.EN
        )
        applyBadgeSwitchState(
            switchBubbleShowFolder,
            normalText = "Show REC badge (save session kanji to folder)",
            pinnedText = "REC badge (pinned to bottom button)",
            isPinned = action == BubbleBottomAction.REC
        )

        val folderAccessible = switchBubbleShowFolder.isChecked || action == BubbleBottomAction.REC
        switchFolderAskName.isEnabled = folderAccessible
        switchFolderAskName.alpha = if (folderAccessible) 1f else 0.45f
    }

    private fun updateBubblePreview() {
        bubblePreview.updatePreview(
            scale = OverlayPrefs.getBubbleScale(this),
            bottomButtonAction = OverlayPrefs.getBubbleBottomAction(this),
            showAutoBadge = switchBubbleShowAuto.isChecked,
            showPeekBadge = switchBubbleShowPeek.isChecked,
            showEnBadge = switchBubbleShowEn.isChecked,
            showFolderBadge = switchBubbleShowFolder.isChecked
        )
    }

    private fun applyActivityChart() {
        val summary = latestDashboardSummary ?: return
        when (activityChartMode) {
            ActivityChartMode.WORDS_SEEN -> {
                tvActivitySubtitle.text = "Words encountered per day"
                weeklyChart.setBarColors(
                    ContextCompat.getColor(this, R.color.chart_bar_words_muted),
                    ContextCompat.getColor(this, R.color.accent_cyan)
                )
                weeklyChart.setData(summary.weeklyActivity)
            }
            ActivityChartMode.LEARNED -> {
                tvActivitySubtitle.text = "Distinct kanji marked Learned per day"
                weeklyChart.setBarColors(
                    ContextCompat.getColor(this, R.color.chart_bar_learned_muted),
                    ContextCompat.getColor(this, R.color.accent_emerald)
                )
                weeklyChart.setData(summary.weeklyLearnedKanji)
            }
            ActivityChartMode.NEW_KANJI -> {
                tvActivitySubtitle.text = "Kanji discovered for the first time per day"
                weeklyChart.setBarColors(
                    ContextCompat.getColor(this, R.color.chart_bar_new_muted),
                    ContextCompat.getColor(this, R.color.accent_amber)
                )
                weeklyChart.setData(summary.weeklyNewKanji)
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
                val curFolderId = activeVocabFolderId
                val curFolderName = activeVocabFolderName
                if (curFolderId != null) {
                    AlertDialog.Builder(this)
                        .setTitle("Remove word?")
                        .setMessage("Remove 「${entry.word}」 (${entry.reading}) from \"$curFolderName\" (keeps it in main Word List) or delete everywhere?")
                        .setPositiveButton("Remove from Folder") { _, _ ->
                            uiScope.launch(Dispatchers.IO) {
                                VocabDatabase.getInstance(this@MainActivity).removeWordFromFolder(curFolderId, entry.word)
                                withContext(Dispatchers.Main) {
                                    reloadVocabList()
                                    reloadFoldersList()
                                }
                            }
                        }
                        .setNeutralButton("Delete Everywhere") { _, _ ->
                            uiScope.launch(Dispatchers.IO) {
                                VocabDatabase.getInstance(this@MainActivity).deleteWord(entry.word)
                                withContext(Dispatchers.Main) {
                                    reloadVocabList()
                                    reloadFoldersList()
                                }
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                } else {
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
            },
            onExportAnki = { entry ->
                exportVocabEntryToAnki(entry)
            }
        )

        rvVocab.layoutManager = LinearLayoutManager(this)
        rvVocab.adapter = vocabAdapter

        folderAdapter = FolderAdapter(
            onOpen = { folder -> openFolderInWordList(folder) },
            onQuiz = { folder -> launchQuizForFolder(folder) },
            onRename = { folder -> showRenameFolderDialog(folder) },
            onDelete = { folder -> confirmDeleteFolder(folder) }
        )
        rvFolders.layoutManager = LinearLayoutManager(this)
        rvFolders.adapter = folderAdapter

        btnCreateFolder.setOnClickListener { showCreateFolderDialog() }
        btnClearFolderFilter.setOnClickListener {
            activeVocabFolderId = null
            activeVocabFolderName = null
            cardActiveFolderBanner.visibility = View.GONE
            reloadVocabList()
        }
        btnActiveFolderQuiz.setOnClickListener {
            val fid = activeVocabFolderId ?: return@setOnClickListener
            val fname = activeVocabFolderName ?: "Session"
            uiScope.launch(Dispatchers.IO) {
                val count = VocabDatabase.getInstance(this@MainActivity).getFolderWordCount(fid)
                withContext(Dispatchers.Main) {
                    launchQuizForFolder(VocabFolder(id = fid, name = fname, createdAt = 0L, updatedAt = 0L, wordCount = count))
                }
            }
        }

        kanjiChartAdapter = KanjiChartAdapter(
            onTileClick = { item -> showKanjiTileDialog(item) },
            onLockedHold = { item ->
                Toast.makeText(
                    this,
                    "Discover 「${item.info.kanji}」 in-game first before marking Learned",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onSelectionChanged = { updateChartMultiSelectBar() }
        )
        rvKanjiChart.layoutManager = GridLayoutManager(this, 5)
        rvKanjiChart.adapter = kanjiChartAdapter
        rvKanjiChart.itemAnimator = null

        btnChartSelectAllFound.setOnClickListener {
            kanjiChartAdapter.selectAllFoundOrUnlocked()
        }
        btnChartCancelSelect.setOnClickListener {
            kanjiChartAdapter.clearSelection()
        }
        btnChartApplyLearned.setOnClickListener {
            applyChartBatchMastered(mastered = true)
        }
        btnChartApplyLearning.setOnClickListener {
            applyChartBatchMastered(mastered = false)
        }

        btnVocabTools.setOnClickListener { showVocabToolsSheet() }
        btnVocabFilter.setOnClickListener { showVocabFilterSheet() }
        updateVocabFilterSummaryUi()

        chipGroupVocabViewMode.setOnCheckedStateChangeListener { _, checkedIds ->
            val newMode = when (checkedIds.firstOrNull()) {
                R.id.chipViewFolders -> VocabViewMode.FOLDERS
                R.id.chipViewJlptChart -> VocabViewMode.CHART
                else -> VocabViewMode.LIST
            }
            if (newMode != VocabViewMode.CHART && ::kanjiChartAdapter.isInitialized) {
                kanjiChartAdapter.clearSelection()
            }
            currentVocabViewMode = newMode
            containerVocabListMode.visibility = if (newMode == VocabViewMode.LIST) View.VISIBLE else View.GONE
            containerVocabFoldersMode.visibility = if (newMode == VocabViewMode.FOLDERS) View.VISIBLE else View.GONE
            containerVocabChartMode.visibility = if (newMode == VocabViewMode.CHART) View.VISIBLE else View.GONE
            when (newMode) {
                VocabViewMode.CHART -> reloadKanjiChart()
                VocabViewMode.FOLDERS -> reloadFoldersList()
                VocabViewMode.LIST -> reloadVocabList()
            }
        }

        etVocabSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s?.toString() ?: ""
                reloadVocabList()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        chipGroupChartLevel.setOnCheckedStateChangeListener { _, checkedIds ->
            if (::kanjiChartAdapter.isInitialized) kanjiChartAdapter.clearSelection()
            currentChartLevel = when (checkedIds.firstOrNull()) {
                R.id.chipChartN4 -> "N4"
                R.id.chipChartN3 -> "N3"
                R.id.chipChartN2 -> "N2"
                R.id.chipChartN1 -> "N1"
                else -> "N5"
            }
            reloadKanjiChart()
        }

        chipGroupChartStatus.setOnCheckedStateChangeListener { _, checkedIds ->
            if (::kanjiChartAdapter.isInitialized) kanjiChartAdapter.clearSelection()
            currentChartStatus = when (checkedIds.firstOrNull()) {
                R.id.chipChartStatusFound -> KanjiTileState.FOUND
                R.id.chipChartStatusLearned -> KanjiTileState.LEARNED
                R.id.chipChartStatusLocked -> KanjiTileState.LOCKED
                else -> null
            }
            reloadKanjiChart()
        }
    }

    private fun updateVocabFilterSummaryUi() {
        val statusName = when (currentFilter) {
            VocabFilter.ALL -> "All"
            VocabFilter.LEARNING -> "Learning"
            VocabFilter.MASTERED -> "Learned"
        }
        val jlptName = if (currentVocabJlptFilter == "ALL") "All Levels" else currentVocabJlptFilter
        val sortName = if (currentSort == VocabSort.RECENT) "Recent" else "Most Seen"
        var activeCount = 0
        if (currentFilter != VocabFilter.ALL) activeCount++
        if (currentVocabJlptFilter != "ALL") activeCount++
        if (currentSort != VocabSort.RECENT) activeCount++

        btnVocabFilter.text = if (activeCount > 0) "Filter ($activeCount)" else "Filter"
        btnVocabFilter.setTextColor(
            ContextCompat.getColor(
                this,
                if (activeCount > 0) R.color.accent_cyan else R.color.text_primary
            )
        )
        tvVocabActiveFilters.text = "Showing: $statusName · $jlptName · $sortName"
    }

    private fun showVocabFilterSheet() {
        val dialog = BottomSheetDialog(this)
        val density = resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (14 * density).toInt(), pad, (22 * density).toInt())
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.surface_card))
        }

        fun addSectionTitle(text: String) {
            root.addView(TextView(this).apply {
                this.text = text
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
                setPadding(0, (12 * density).toInt(), 0, (6 * density).toInt())
            })
        }

        fun makeChip(label: String, checked: Boolean, onClick: () -> Unit): Chip =
            Chip(this).apply {
                text = label
                isCheckable = true
                isChecked = checked
                chipBackgroundColor = ContextCompat.getColorStateList(this@MainActivity, R.color.selector_chip_bg)
                chipStrokeColor = ContextCompat.getColorStateList(this@MainActivity, R.color.selector_chip_stroke)
                chipStrokeWidth = 1f * density
                setTextColor(ContextCompat.getColorStateList(this@MainActivity, R.color.selector_chip_text))
                setOnClickListener { onClick() }
            }

        root.addView(TextView(this).apply {
            text = "Filter & Sort Library"
            textSize = 17f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
        })

        addSectionTitle("STATUS")
        val cgStatus = ChipGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        listOf(
            "All" to VocabFilter.ALL,
            "Learning" to VocabFilter.LEARNING,
            "Learned" to VocabFilter.MASTERED
        ).forEach { (label, value) ->
            cgStatus.addView(makeChip(label, currentFilter == value) {
                currentFilter = value
                updateVocabFilterSummaryUi()
                reloadVocabList()
            })
        }
        root.addView(cgStatus)

        addSectionTitle("JLPT LEVEL")
        val cgJlpt = ChipGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        listOf(
            "All Levels" to "ALL",
            "N5" to "N5",
            "N4" to "N4",
            "N3" to "N3",
            "N2" to "N2",
            "N1" to "N1",
            "Other" to "OTHER"
        ).forEach { (label, code) ->
            cgJlpt.addView(makeChip(label, currentVocabJlptFilter == code) {
                currentVocabJlptFilter = code
                updateVocabFilterSummaryUi()
                reloadVocabList()
            })
        }
        root.addView(cgJlpt)

        addSectionTitle("SORT ORDER")
        val cgSort = ChipGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        listOf(
            "Recent" to VocabSort.RECENT,
            "Most Seen" to VocabSort.MOST_SEEN
        ).forEach { (label, value) ->
            cgSort.addView(makeChip(label, currentSort == value) {
                currentSort = value
                updateVocabFilterSummaryUi()
                reloadVocabList()
            })
        }
        root.addView(cgSort)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (16 * density).toInt(), 0, 0)
        }
        val btnReset = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Reset"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (6 * density).toInt()
            }
            setOnClickListener {
                currentFilter = VocabFilter.ALL
                currentVocabJlptFilter = "ALL"
                currentSort = VocabSort.RECENT
                updateVocabFilterSummaryUi()
                reloadVocabList()
                dialog.dismiss()
            }
        }
        val btnDone = MaterialButton(this).apply {
            text = "Done"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (6 * density).toInt()
            }
            setOnClickListener { dialog.dismiss() }
        }
        btnRow.addView(btnReset)
        btnRow.addView(btnDone)
        root.addView(btnRow)

        dialog.setContentView(root)
        dialog.show()
    }

    private fun showVocabToolsSheet() {
        val dialog = BottomSheetDialog(this)
        val density = resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (14 * density).toInt(), pad, (20 * density).toInt())
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.surface_card))
        }

        root.addView(TextView(this).apply {
            text = "Library Tools"
            textSize = 17f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            setPadding(0, 0, 0, (10 * density).toInt())
        })

        fun addToolButton(label: String, isDanger: Boolean = false, onClick: () -> Unit) {
            root.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = label
                textSize = 13.5f
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        if (isDanger) R.color.accent_rose else R.color.text_primary
                    )
                )
                strokeColor = ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, R.color.surface_stroke))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (46 * density).toInt()
                ).apply { topMargin = (6 * density).toInt() }
                setOnClickListener {
                    dialog.dismiss()
                    onClick()
                }
            })
        }

        addToolButton("Reading Packs & Backup") { showPacksAndBackupSheet() }
        addToolButton("Export Word List to CSV") { exportVocabToCsv() }
        addToolButton("+ Add Custom Name / Kanji Reading") {
            showAddOrEditCustomReadingDialog(initialWord = "", initialReading = "")
        }
        addToolButton("Clean Stray 1-Character Symbols") {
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
                        if (removed == 0) "Your Word List is already clean!"
                        else "Removed $removed stray symbol(s)",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        addToolButton("Clear All Saved Words", isDanger = true) {
            AlertDialog.Builder(this)
                .setTitle("Clear All Words?")
                .setMessage("This deletes every saved word and learned status.")
                .setPositiveButton("Clear All") { _, _ ->
                    uiScope.launch(Dispatchers.IO) {
                        VocabDatabase.getInstance(this@MainActivity).clearAll()
                        withContext(Dispatchers.Main) {
                            reloadVocabList()
                            reloadFoldersList()
                            reloadDashboard()
                        }
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        dialog.setContentView(root)
        dialog.show()
    }

    private fun exportVocabEntryToAnki(entry: VocabEntry) {
        if (AnkiDroidExporter.isAnkiDroidInstalled(this) && !AnkiDroidExporter.hasAnkiPermission(this)) {
            pendingAnkiExportEntry = entry
            ankiPermissionLauncher.launch(AnkiDroidExporter.ANKI_PERMISSION)
            return
        }
        runAnkiExportNow(entry)
    }

    private fun runAnkiExportNow(entry: VocabEntry) {
        uiScope.launch(Dispatchers.IO) {
            val jlpt = OfflineDictionary.lookupJlptLevel(entry.word)
            val result = AnkiDroidExporter.exportCard(
                context = this@MainActivity,
                word = entry.word,
                reading = entry.reading,
                english = entry.english,
                exampleSentence = entry.exampleSentence,
                jlptLevel = jlpt
            )
            withContext(Dispatchers.Main) {
                val msg = when (result) {
                    is AnkiExportResult.ExportedToAnki -> "Added 「${entry.word}」 to AnkiDroid (${result.deckName})"
                    is AnkiExportResult.CopiedTsvFallback -> result.message
                }
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showWelcomeGuideSheet() {
        val dialog = BottomSheetDialog(this)
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (16 * density).toInt(), pad, (24 * density).toInt())
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.surface_card))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val logoCard = com.google.android.material.card.MaterialCardView(this).apply {
            radius = 14f * density
            cardElevation = 0f
            setCardBackgroundColor(Color.parseColor("#08111A"))
            strokeWidth = (1f * density).toInt()
            strokeColor = ContextCompat.getColor(this@MainActivity, R.color.surface_stroke)
            layoutParams = LinearLayout.LayoutParams((52 * density).toInt(), (52 * density).toInt()).apply {
                marginEnd = (12 * density).toInt()
            }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_brand_logo)
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT
                )
            })
        }
        header.addView(logoCard)

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = "Welcome to FuriLens"
            textSize = 19f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
        })
        titleCol.addView(TextView(this).apply {
            text = "Offline furigana & kanji learning over any Japanese game, manga, or lyrics."
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
        })
        header.addView(titleCol)
        root.addView(header)

        fun addSection(label: String) {
            root.addView(TextView(this).apply {
                text = label
                textSize = 11f
                letterSpacing = 0.08f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
                setPadding(0, (16 * density).toInt(), 0, (6 * density).toInt())
            })
        }

        addSection("1 · QUICK SETUP")
        val hasOverlay = Settings.canDrawOverlays(this)
        val a11yReady = FuriLensAccessibilityService.isEnabled ||
            FuriLensAccessibilityService.isEnabledInSystemSettings(this)

        fun addPermRow(title: String, done: Boolean, actionLabel: String, onClick: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, (4 * density).toInt(), 0, (4 * density).toInt())
            }
            row.addView(TextView(this).apply {
                text = if (done) "✓  $title" else "•  $title"
                textSize = 13.5f
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        if (done) R.color.accent_emerald else R.color.text_primary
                    )
                )
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (!done) {
                row.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    text = actionLabel
                    textSize = 12f
                    insetTop = 0
                    insetBottom = 0
                    minWidth = 0
                    setPadding((12 * density).toInt(), 0, (12 * density).toInt(), 0)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (34 * density).toInt())
                    setOnClickListener {
                        OverlayPrefs.setWelcomeGuideShown(this@MainActivity, true)
                        dialog.dismiss()
                        onClick()
                    }
                })
            }
            root.addView(row)
        }

        addPermRow("Display over other apps", hasOverlay, "Allow") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            addPermRow("Seamless reading (one-tap start)", a11yReady, "Turn On") {
                Toast.makeText(this, "Open 'Installed apps' -> tap FuriLens -> turn ON", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        addSection("2 · FLOATING BUBBLE")
        val tips = listOf(
            "あ / SCAN" to "Tap SCAN to read the screen anytime, or tap あ to open quick controls.",
            "AUTO & PEEK" to "Auto-scan new lines automatically, or tap PEEK to inspect any kanji's meaning & audio.",
            "EN" to "Swap Japanese text with natural English right in place.",
            "REC" to "Save all kanji seen during a chapter or song into a folder to review and quiz later."
        )
        for ((badge, desc) in tips) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, (4 * density).toInt(), 0, (4 * density).toInt())
            }
            row.addView(TextView(this).apply {
                text = badge
                textSize = 12.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_cyan))
            })
            row.addView(TextView(this).apply {
                text = desc
                textSize = 12.5f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
            })
            root.addView(row)
        }

        root.addView(MaterialButton(this).apply {
            text = "Get Started"
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (46 * density).toInt()
            ).apply { topMargin = (16 * density).toInt() }
            setOnClickListener {
                OverlayPrefs.setWelcomeGuideShown(this@MainActivity, true)
                dialog.dismiss()
            }
        })

        dialog.setOnCancelListener {
            OverlayPrefs.setWelcomeGuideShown(this, true)
        }
        scroll.addView(root)
        dialog.setContentView(scroll)
        dialog.show()
    }

    private fun showPacksAndBackupSheet() {
        val dialog = BottomSheetDialog(this)
        val density = resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (14 * density).toInt(), pad, (22 * density).toInt())
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.surface_card))
        }

        root.addView(TextView(this).apply {
            text = "Reading Packs & Backup"
            textSize = 17f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
        })
        root.addView(TextView(this).apply {
            text = "Import game name packs or back up your saved words, folders, and quiz progress."
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
            setPadding(0, (4 * density).toInt(), 0, (12 * density).toInt())
        })

        fun addSheetBtn(label: String, isPrimary: Boolean = false, onClick: () -> Unit) {
            val style = if (isPrimary) com.google.android.material.R.attr.materialButtonStyle
            else com.google.android.material.R.attr.materialButtonOutlinedStyle
            root.addView(MaterialButton(this, null, style).apply {
                text = label
                textSize = 13.5f
                if (!isPrimary) {
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                    strokeColor = ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, R.color.surface_stroke))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (46 * density).toInt()
                ).apply { topMargin = (8 * density).toInt() }
                setOnClickListener {
                    dialog.dismiss()
                    onClick()
                }
            })
        }

        val pack = ReadingPackManager.BUILT_IN_GAKUMAS_PACK
        addSheetBtn("Install ${pack.name} (${pack.entries.size} terms)", isPrimary = true) {
            uiScope.launch(Dispatchers.IO) {
                val count = VocabDatabase.getInstance(this@MainActivity).saveCustomReadingsBatch(pack.entries)
                withContext(Dispatchers.Main) {
                    reloadVocabList()
                    Toast.makeText(
                        this@MainActivity,
                        "Installed $count Gakumas readings!",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        addSheetBtn("Import Community Reading Pack (.json)") {
            pendingSafAction = SafJsonAction.IMPORT_PACK
            openJsonDocumentLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
        addSheetBtn("Export My Custom Readings Pack (.json)") {
            val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
            pendingSafAction = SafJsonAction.EXPORT_PACK
            createJsonDocumentLauncher.launch("FuriLens_ReadingPack_$stamp.json")
        }
        addSheetBtn("Export Full Backup (Words, Folders & Progress)") {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            pendingSafAction = SafJsonAction.EXPORT_BACKUP
            createJsonDocumentLauncher.launch("FuriLens_Backup_$stamp.json")
        }
        addSheetBtn("Restore Backup (.json)") {
            pendingSafAction = SafJsonAction.RESTORE_BACKUP
            openJsonDocumentLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }

        dialog.setContentView(root)
        dialog.show()
    }

    private fun handleExportJsonUri(uri: Uri, action: SafJsonAction) {
        uiScope.launch(Dispatchers.IO) {
            try {
                val db = VocabDatabase.getInstance(this@MainActivity)
                val (payload, summaryMsg) = when (action) {
                    SafJsonAction.EXPORT_BACKUP -> {
                        val snap = db.exportBackupSnapshot()
                        val folderPart = if (snap.folders.isNotEmpty()) ", ${snap.folders.size} folders" else ""
                        BackupManager.serialize(snap) to
                            "Backed up ${snap.vocab.size} words, ${snap.customReadings.size} readings$folderPart"
                    }
                    SafJsonAction.EXPORT_PACK -> {
                        val custom = db.getAllCustomReadings()
                        val pack = ReadingPack(
                            name = "My FuriLens Reading Pack",
                            game = "Custom",
                            entries = custom
                        )
                        ReadingPackManager.serializePack(pack) to
                            "Exported ${custom.size} custom readings"
                    }
                    else -> return@launch
                }
                contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(payload.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("Could not write file")
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, summaryMsg, Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun handleImportJsonUri(uri: Uri, action: SafJsonAction) {
        uiScope.launch(Dispatchers.IO) {
            try {
                val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: throw IllegalStateException("Could not read file")
                val db = VocabDatabase.getInstance(this@MainActivity)
                val msg = when (action) {
                    SafJsonAction.RESTORE_BACKUP -> {
                        val snap = BackupManager.deserialize(text)
                            ?: throw IllegalArgumentException("Not a valid FuriLens backup JSON")
                        val stats = db.restoreBackupSnapshot(snap)
                        val folderPart = if (stats.foldersRestored > 0) ", ${stats.foldersRestored} folders" else ""
                        "Restored ${stats.vocabRestored} words, ${stats.customReadingsRestored} readings, ${stats.historyRestored} quiz runs$folderPart"
                    }
                    SafJsonAction.IMPORT_PACK -> {
                        val pack = ReadingPackManager.parsePack(text)
                            ?: throw IllegalArgumentException("Not a valid Reading Pack JSON")
                        val count = db.saveCustomReadingsBatch(pack.entries)
                        "Imported ${pack.name}: $count reading(s)"
                    }
                    else -> return@launch
                }
                withContext(Dispatchers.Main) {
                    reloadDashboard()
                    reloadVocabList()
                    reloadFoldersList()
                    refreshQuizAvailableCount()
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Import failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun refreshGeminiKeyUi() {
        val key = OverlayPrefs.getGeminiApiKey(this)
        if (key.isBlank()) {
            tvGeminiKeyStatus.text = "Gemini API key: Not added (using standard translation)"
            tvGeminiKeyStatus.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            btnSetGeminiKey.text = "Add Key"
        } else {
            val preview = if (key.length > 8) "${key.take(4)}••••${key.takeLast(4)}" else "••••"
            tvGeminiKeyStatus.text = "Gemini key: $preview"
            tvGeminiKeyStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
            btnSetGeminiKey.text = "Edit Key"
        }
    }

    private fun showGeminiKeyDialog() {
        val density = resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (8 * density).toInt(), pad, 0)
        }
        val input = EditText(this).apply {
            hint = "AQ.... or AIza..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setText(OverlayPrefs.getGeminiApiKey(this@MainActivity))
            setSelection(text.length)
        }
        container.addView(input)

        AlertDialog.Builder(this)
            .setTitle("Gemini API Key (Optional)")
            .setMessage("Optional personal key for more natural Full-English translations and Peek ✨ Explain. Saved only on this device.")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val entered = input.text?.toString()?.trim().orEmpty()
                OverlayPrefs.setGeminiApiKey(this, entered)
                EnglishTranslator.clearCache()
                if (entered.isBlank()) {
                    OverlayPrefs.setEnUseGeminiEnabled(this, false)
                    switchEnUseGemini.isChecked = false
                }
                refreshGeminiKeyUi()
            }
            .setNeutralButton("Clear") { _, _ ->
                OverlayPrefs.setGeminiApiKey(this, "")
                OverlayPrefs.setEnUseGeminiEnabled(this, false)
                switchEnUseGemini.isChecked = false
                refreshGeminiKeyUi()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun updateChartMultiSelectBar() {
        if (!kanjiChartAdapter.isSelectionMode) {
            cardChartMultiSelect.visibility = View.GONE
            return
        }
        val selected = kanjiChartAdapter.getSelectedItems()
        cardChartMultiSelect.visibility = View.VISIBLE
        tvChartSelectedCount.text = "${selected.size} kanji selected"

        val hasUnlearned = selected.any { item -> item.matchedWords.any { !it.mastered } }
        val hasLearned = selected.any { item -> item.matchedWords.any { it.mastered } }

        btnChartApplyLearned.isEnabled = hasUnlearned
        btnChartApplyLearned.alpha = if (hasUnlearned) 1.0f else 0.45f
        btnChartApplyLearning.visibility = if (hasLearned) View.VISIBLE else View.GONE
    }

    private fun applyChartBatchMastered(mastered: Boolean) {
        val selected = kanjiChartAdapter.getSelectedItems()
        if (selected.isEmpty()) {
            Toast.makeText(this, "Tap unlocked tiles to select them first", Toast.LENGTH_SHORT).show()
            return
        }
        val wordsToUpdate = selected
            .flatMap { it.matchedWords }
            .filter { it.mastered != mastered }
            .map { it.word }
            .distinct()

        if (wordsToUpdate.isEmpty()) {
            kanjiChartAdapter.clearSelection()
            return
        }

        uiScope.launch(Dispatchers.IO) {
            VocabDatabase.getInstance(this@MainActivity).setWordsMasteredBatch(wordsToUpdate, mastered)
            withContext(Dispatchers.Main) {
                kanjiChartAdapter.clearSelection()
                reloadKanjiChart()
                reloadDashboard()
                Toast.makeText(
                    this@MainActivity,
                    if (mastered) {
                        "Marked ${wordsToUpdate.size} word(s) across ${selected.size} kanji as Learned!"
                    } else {
                        "Moved ${wordsToUpdate.size} word(s) back to Learning"
                    },
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun reloadFoldersList() {
        uiScope.launch(Dispatchers.IO) {
            val db = VocabDatabase.getInstance(this@MainActivity)
            val folders = db.listFolders()
            val stats = db.getStats()
            withContext(Dispatchers.Main) {
                chipViewFolders.text = if (folders.isNotEmpty()) "Folders (${folders.size})" else "Folders"
                if (currentVocabViewMode == VocabViewMode.FOLDERS) {
                    tvVocabStats.text = "${folders.size} folder(s) · ${stats.total} total words"
                }
                folderAdapter.submitList(folders)
                tvFoldersEmpty.visibility = if (folders.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun showCreateFolderDialog() {
        val density = resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (8 * density).toInt(), pad, 0)
        }
        val stamp = SimpleDateFormat("MMM d HH:mm", Locale.US).format(Date())
        val input = EditText(this).apply {
            hint = "Folder name (e.g. Kotone Commu 5)"
            setText("Session · $stamp")
            setSelection(0, text.length)
            isSingleLine = true
        }
        container.addView(input)

        AlertDialog.Builder(this)
            .setTitle("New Session Folder")
            .setMessage("Create a folder you can resume anytime from the REC bubble.")
            .setView(container)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text?.toString()?.trim().orEmpty().ifEmpty { "Session · $stamp" }
                uiScope.launch(Dispatchers.IO) {
                    VocabDatabase.getInstance(this@MainActivity).createFolder(name)
                    withContext(Dispatchers.Main) {
                        reloadFoldersList()
                        Toast.makeText(this@MainActivity, "Created folder \"$name\"", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showRenameFolderDialog(folder: VocabFolder) {
        val density = resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (8 * density).toInt(), pad, 0)
        }
        val input = EditText(this).apply {
            hint = "Folder name"
            setText(folder.name)
            setSelection(0, text.length)
            isSingleLine = true
        }
        container.addView(input)

        AlertDialog.Builder(this)
            .setTitle("Rename Folder")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val newName = input.text?.toString()?.trim().orEmpty()
                if (newName.isEmpty()) return@setPositiveButton
                uiScope.launch(Dispatchers.IO) {
                    VocabDatabase.getInstance(this@MainActivity).renameFolder(folder.id, newName)
                    withContext(Dispatchers.Main) {
                        if (activeVocabFolderId == folder.id) {
                            activeVocabFolderName = newName
                            tvActiveFolderName.text = "● Folder: $newName"
                        }
                        if (activeQuizFolderId == folder.id) {
                            activeQuizFolderName = newName
                            syncQuizFolderBannerUi()
                        }
                        reloadFoldersList()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDeleteFolder(folder: VocabFolder) {
        AlertDialog.Builder(this)
            .setTitle("Delete folder \"${folder.name}\"?")
            .setMessage("This removes the folder grouping only. All ${folder.wordCount} kanji word(s) will remain safely in your main Word List.")
            .setPositiveButton("Delete Folder") { _, _ ->
                uiScope.launch(Dispatchers.IO) {
                    VocabDatabase.getInstance(this@MainActivity).deleteFolder(folder.id)
                    withContext(Dispatchers.Main) {
                        if (activeVocabFolderId == folder.id) {
                            activeVocabFolderId = null
                            activeVocabFolderName = null
                            cardActiveFolderBanner.visibility = View.GONE
                        }
                        if (activeQuizFolderId == folder.id) {
                            activeQuizFolderId = null
                            activeQuizFolderName = null
                            syncQuizFolderBannerUi()
                        }
                        reloadFoldersList()
                        Toast.makeText(this@MainActivity, "Deleted folder \"${folder.name}\"", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openFolderInWordList(folder: VocabFolder) {
        activeVocabFolderId = folder.id
        activeVocabFolderName = folder.name
        tvActiveFolderName.text = "● Folder: ${folder.name}"
        cardActiveFolderBanner.visibility = View.VISIBLE
        if (currentVocabViewMode != VocabViewMode.LIST) {
            chipGroupVocabViewMode.check(R.id.chipViewWordList)
        } else {
            reloadVocabList()
        }
    }

    private fun launchQuizForFolder(folder: VocabFolder) {
        if (folder.wordCount <= 0) {
            Toast.makeText(
                this,
                "\"${folder.name}\" has no kanji words yet — tap REC on the bubble to capture words first.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        activeQuizFolderId = folder.id
        activeQuizFolderName = folder.name
        syncQuizFolderBannerUi()
        // Default to All status inside a session folder so every captured word is ready to drill
        quizStatusFilter = QuizStatusFilter.ALL
        chipGroupQuizStatus.check(R.id.chipQuizStatusAll)
        setQuizScreen(QuizScreen.SETUP)
        bottomNav.selectedItemId = R.id.nav_quiz
        refreshQuizAvailableCount()
    }

    private fun syncQuizFolderBannerUi() {
        val fname = activeQuizFolderName
        if (activeQuizFolderId != null && !fname.isNullOrBlank()) {
            cardQuizFolderBanner.visibility = View.VISIBLE
            tvQuizFolderBannerName.text = "● Quizzing folder: $fname"
        } else {
            cardQuizFolderBanner.visibility = View.GONE
        }
    }

    private fun reloadVocabList() {
        val query = currentQuery
        val filter = currentFilter
        val sort = currentSort
        val jlptFilter = currentVocabJlptFilter
        val folderId = activeVocabFolderId
        val folderName = activeVocabFolderName
        uiScope.launch(Dispatchers.IO) {
            OfflineDictionary.ensureLoaded(this@MainActivity)
            val db = VocabDatabase.getInstance(this@MainActivity)
            val baseEntries = db.queryEntries(query, filter, sort, folderId = folderId)
            val entries = when (jlptFilter) {
                "ALL" -> baseEntries
                "OTHER" -> baseEntries.filter { OfflineDictionary.lookupJlptLevel(it.word) == null }
                else -> baseEntries.filter { OfflineDictionary.lookupJlptLevel(it.word) == jlptFilter }
            }
            val altReadingsMap = HashMap<String, String>(entries.size)
            val examplesMap = HashMap<String, ExampleSentenceInfo>(entries.size)
            for (e in entries) {
                val line = OfflineDictionary.formatOtherReadingsLine(e.word, e.reading, maxKun = 6)
                if (line.isNotEmpty()) {
                    altReadingsMap[e.word] = line
                }
                val ex = ExampleSentenceProvider.resolveForVocab(
                    word = e.word,
                    minedSentence = e.exampleSentence,
                    compoundFallback = { w -> OfflineDictionary.findPrefixCompounds(w, limit = 2) }
                )
                if (ex != null) {
                    examplesMap[e.word] = ex
                }
            }
            val stats = db.getStats()
            val folderCount = db.listFolders().size
            withContext(Dispatchers.Main) {
                chipViewFolders.text = if (folderCount > 0) "Folders ($folderCount)" else "Folders"
                val baseSummary = "${stats.total} words · ${stats.learning} learning · ${stats.mastered} learned"
                tvVocabStats.text = when {
                    folderId != null -> "Folder \"${folderName ?: ""}\" · ${entries.size} shown"
                    jlptFilter != "ALL" || query.isNotBlank() || filter != VocabFilter.ALL ->
                        "$baseSummary · ${entries.size} shown"
                    else -> baseSummary
                }
                vocabAdapter.submitList(entries, altReadingsMap, examplesMap)
                if (entries.isEmpty()) {
                    tvVocabEmpty.visibility = View.VISIBLE
                    tvVocabEmpty.text = when {
                        folderId != null ->
                            "No kanji words in \"${folderName ?: "this folder"}\" match your current filter.\n\nResume this folder from the REC bubble to capture words here."
                        stats.total == 0 ->
                            "No kanji words saved yet.\n\nStart FuriLens while reading or playing — every kanji you see will appear here with readings, JLPT level, audio, and English meaning."
                        else -> "No words match your current filter/search."
                    }
                } else {
                    tvVocabEmpty.visibility = View.GONE
                }
            }
        }
    }

    private fun reloadKanjiChart() {
        val level = currentChartLevel
        val statusFilter = currentChartStatus
        uiScope.launch(Dispatchers.IO) {
            OfflineDictionary.ensureLoaded(this@MainActivity)
            val kanjiList = OfflineDictionary.getJlptKanjiChart(level)
            val db = VocabDatabase.getInstance(this@MainActivity)
            val allVocab = db.queryEntries("", VocabFilter.ALL, VocabSort.RECENT)
            val stats = db.getStats()

            val allTiles = KanjiChartAdapter.buildChartItems(kanjiList, allVocab)
            val foundUnlearnedCount = allTiles.count { it.state == KanjiTileState.FOUND }
            val learnedCount = allTiles.count { it.state == KanjiTileState.LEARNED }
            val unlockedCount = foundUnlearnedCount + learnedCount
            val lockedCount = allTiles.size - unlockedCount
            val visibleTiles = if (statusFilter == null) {
                allTiles
            } else {
                allTiles.filter { it.state == statusFilter }
            }

            withContext(Dispatchers.Main) {
                if (level != currentChartLevel || statusFilter != currentChartStatus) {
                    return@withContext
                }
                tvVocabStats.text = "${stats.total} words · ${stats.learning} learning · ${stats.mastered} learned"
                tvChartLevelTitle.text = "$level Progress · $unlockedCount / ${allTiles.size} found ($learnedCount learned)"
                val pct = if (allTiles.isNotEmpty()) {
                    ((unlockedCount * 100f) / allTiles.size).toInt().coerceIn(0, 100)
                } else 0
                progressChartLevel.progress = pct

                findViewById<Chip>(R.id.chipChartStatusAll).text = "All (${allTiles.size})"
                findViewById<Chip>(R.id.chipChartStatusFound).text = "Found ($foundUnlearnedCount)"
                findViewById<Chip>(R.id.chipChartStatusLearned).text = "Learned ($learnedCount)"
                findViewById<Chip>(R.id.chipChartStatusLocked).text = "Locked ($lockedCount)"

                kanjiChartAdapter.submitList(visibleTiles)
                tvChartEmpty.visibility = if (visibleTiles.isEmpty()) View.VISIBLE else View.GONE
                if (visibleTiles.isEmpty()) {
                    tvChartEmpty.text = when (statusFilter) {
                        KanjiTileState.FOUND -> "No in-progress $level kanji yet. Encounter $level kanji in-game to unlock tiles!"
                        KanjiTileState.LEARNED -> "No learned $level kanji yet. Tap a found tile or pass it in Quiz to mark Learned."
                        KanjiTileState.LOCKED -> "Amazing! You've discovered every kanji in $level!"
                        null -> "No kanji loaded for $level."
                    }
                }
            }
        }
    }

    private fun showKanjiTileDialog(item: KanjiChartItem) {
        val density = resources.displayMetrics.density
        val padH = (20 * density).toInt()
        val padV = (12 * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, padV, padH, padV)
        }

        val info = item.info
        val primaryReading = KanjiChartAdapter.extractPrimaryReading(info.reading)
        val fullReadingSummary = OfflineDictionary.formatKanjiReadingsSummary(
            onReadings = info.onReadings,
            kunReadings = info.kunReadings,
            showEvenIfOnlyPrimary = true,
            maxOn = 8,
            maxKun = 12
        ).ifBlank { info.reading }
        val isLocked = item.state == KanjiTileState.LOCKED

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }

        val tvReadingLabel = TextView(this).apply {
            text = when {
                isLocked -> "Reading hidden (${info.strokes} strokes)"
                fullReadingSummary.isNotBlank() -> "$fullReadingSummary\n${info.strokes} strokes"
                else -> "${info.strokes} strokes"
            }
            setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    if (isLocked) R.color.text_secondary else R.color.accent_cyan
                )
            )
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerRow.addView(tvReadingLabel)

        val btnListen = MaterialButton(
            this,
            null,
            com.google.android.material.R.attr.materialButtonOutlinedStyle
        ).apply {
            text = "🔊 Listen"
            textSize = 12f
            visibility = if (isLocked) View.GONE else View.VISIBLE
            setOnClickListener {
                speakJapanese(primaryReading.ifBlank { info.kanji })
            }
        }
        headerRow.addView(btnListen)
        root.addView(headerRow)

        val tvMeaning = TextView(this).apply {
            setPadding(0, (8 * density).toInt(), 0, 0)
            textSize = 14.5f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            if (isLocked) {
                text = "Not encountered in-game yet. Play with FuriLens overlay active to unlock this tile automatically."
            } else {
                text = "Meaning: ${info.english.ifBlank { "—" }}"
            }
        }
        root.addView(tvMeaning)

        if (isLocked) {
            val btnReveal = MaterialButton(
                this,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                text = "Reveal Reading & Meaning"
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_cyan))
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                lp.topMargin = (12 * density).toInt()
                layoutParams = lp
                setOnClickListener {
                    tvReadingLabel.text = "${fullReadingSummary.ifBlank { "—" }}\n${info.strokes} strokes"
                    tvReadingLabel.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_cyan))
                    tvMeaning.text = "Meaning: ${info.english.ifBlank { "—" }}"
                    btnListen.visibility = View.VISIBLE
                    visibility = View.GONE
                }
            }
            root.addView(btnReveal)
        } else {
            val tvWordsHeader = TextView(this).apply {
                text = "Seen ${item.totalSeenCount}× across ${item.matchedWords.size} saved word(s):"
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
                textSize = 12.5f
                setPadding(0, (14 * density).toInt(), 0, (4 * density).toInt())
            }
            root.addView(tvWordsHeader)

            val previewWords = item.matchedWords.take(5).joinToString("\n") { w ->
                val mark = if (w.mastered) " ✓" else ""
                val en = w.english.substringBefore(';').trim()
                val enPart = if (en.isNotEmpty()) " — $en" else ""
                "• ${w.word} (${w.reading})$enPart [×${w.seenCount}]$mark"
            }
            val extraCount = (item.matchedWords.size - 5).coerceAtLeast(0)
            val tvWordsBody = TextView(this).apply {
                text = if (extraCount > 0) "$previewWords\n…and $extraCount more" else previewWords
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                textSize = 13f
                setLineSpacing(4 * density, 1f)
            }
            root.addView(tvWordsBody)
        }

        val stateBadge = when (item.state) {
            KanjiTileState.LEARNED -> "Learned ✓"
            KanjiTileState.FOUND -> "Found"
            KanjiTileState.LOCKED -> "Locked"
        }

        val builder = AlertDialog.Builder(this)
            .setTitle("${info.kanji}  ·  ${info.level} ($stateBadge)")
            .setView(root)
            .setNegativeButton("Close", null)

        if (!isLocked) {
            val hasUnmastered = item.matchedWords.any { !it.mastered }
            builder.setPositiveButton(if (hasUnmastered) "Mark Learned" else "Mark Learning") { _, _ ->
                val newMastered = hasUnmastered
                uiScope.launch(Dispatchers.IO) {
                    val db = VocabDatabase.getInstance(this@MainActivity)
                    for (entry in item.matchedWords) {
                        if (entry.mastered != newMastered) {
                            db.setMastered(entry.word, newMastered)
                        }
                    }
                    withContext(Dispatchers.Main) {
                        reloadKanjiChart()
                        reloadDashboard()
                    }
                }
            }
            builder.setNeutralButton("View in List") { _, _ ->
                activeVocabFolderId = null
                activeVocabFolderName = null
                cardActiveFolderBanner.visibility = View.GONE
                currentVocabJlptFilter = "ALL"
                currentFilter = VocabFilter.ALL
                updateVocabFilterSummaryUi()
                etVocabSearch.setText(info.kanji)
                findViewById<Chip>(R.id.chipViewWordList).isChecked = true
            }
        }

        builder.show()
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
        restoreSavedQuizSetupUi()
        syncQuizFolderBannerUi()

        btnClearQuizFolder.setOnClickListener {
            activeQuizFolderId = null
            activeQuizFolderName = null
            syncQuizFolderBannerUi()
            refreshQuizAvailableCount()
        }

        btnToggleQuizCustomize.setOnClickListener {
            val expand = containerQuizCustomize.visibility != View.VISIBLE
            containerQuizCustomize.visibility = if (expand) View.VISIBLE else View.GONE
            btnToggleQuizCustomize.text = if (expand) "Hide Filters ▴" else "Customize Filters ▾"
        }

        btnQuizSetup.setOnClickListener {
            quizSessionJob?.cancel()
            cancelQuizTimers()
            setQuizScreen(QuizScreen.SETUP)
            refreshQuizAvailableCount()
        }

        btnQuizHistory.setOnClickListener {
            if (quizSubScreen == QuizScreen.HISTORY) {
                setQuizScreen(QuizScreen.SETUP)
                refreshQuizAvailableCount()
            } else {
                loadQuizHistoryData()
                setQuizScreen(QuizScreen.HISTORY)
            }
        }

        chipGroupQuizStatus.setOnCheckedStateChangeListener { _, checkedIds ->
            quizStatusFilter = when (checkedIds.firstOrNull()) {
                R.id.chipQuizStatusLearned -> QuizStatusFilter.MASTERED
                R.id.chipQuizStatusAll -> QuizStatusFilter.ALL
                else -> QuizStatusFilter.LEARNING
            }
            OverlayPrefs.setQuizStatusFilter(this, quizStatusFilter)
            refreshQuizAvailableCount()
        }

        chipGroupQuizFocus.setOnCheckedStateChangeListener { _, checkedIds ->
            quizFocus = when (checkedIds.firstOrNull()) {
                R.id.chipQuizFocusDue -> QuizFocus.DUE_REVIEWS
                R.id.chipQuizFocusRecent -> QuizFocus.RECENT
                R.id.chipQuizFocusMostSeen -> QuizFocus.MOST_SEEN
                R.id.chipQuizFocusMissed -> QuizFocus.MISSED
                else -> QuizFocus.BALANCED
            }
            OverlayPrefs.setQuizFocus(this, quizFocus)
            updateQuizFocusDescription()
            refreshQuizAvailableCount()
        }

        chipJlptAll.setOnCheckedChangeListener { _, isChecked ->
            if (updatingJlptChips) return@setOnCheckedChangeListener
            updatingJlptChips = true
            try {
                if (isChecked) {
                    jlptLevelChips.values.forEach { it.isChecked = false }
                    quizJlptFilter = emptySet()
                } else if (jlptLevelChips.values.none { it.isChecked }) {
                    chipJlptAll.isChecked = true
                    quizJlptFilter = emptySet()
                }
                OverlayPrefs.setQuizJlptFilter(this, quizJlptFilter)
            } finally {
                updatingJlptChips = false
            }
            refreshQuizAvailableCount()
        }

        for ((_, chip) in jlptLevelChips) {
            chip.setOnCheckedChangeListener { _, _ ->
                if (updatingJlptChips) return@setOnCheckedChangeListener
                updatingJlptChips = true
                try {
                    val selected = LinkedHashSet<String>()
                    for ((code, c) in jlptLevelChips) {
                        if (c.isChecked) selected.add(code)
                    }
                    if (selected.isEmpty()) {
                        chipJlptAll.isChecked = true
                        quizJlptFilter = emptySet()
                    } else {
                        chipJlptAll.isChecked = false
                        quizJlptFilter = selected
                    }
                    OverlayPrefs.setQuizJlptFilter(this, quizJlptFilter)
                } finally {
                    updatingJlptChips = false
                }
                refreshQuizAvailableCount()
            }
        }

        chipGroupQuizMode.setOnCheckedStateChangeListener { _, checkedIds ->
            quizMode = when (checkedIds.firstOrNull()) {
                R.id.chipQuizModeMeaning -> QuizMode.MEANING
                R.id.chipQuizModeMixed -> QuizMode.MIXED
                else -> QuizMode.READING
            }
            OverlayPrefs.setQuizMode(this, quizMode)
            refreshQuizAvailableCount()
        }

        chipGroupQuizStyle.setOnCheckedStateChangeListener { _, checkedIds ->
            quizPlayStyle = when (checkedIds.firstOrNull()) {
                R.id.chipQuizStyleTimeAttack -> QuizPlayStyle.TIME_ATTACK
                else -> QuizPlayStyle.NORMAL
            }
            OverlayPrefs.setQuizPlayStyle(this, quizPlayStyle)
            val isTimeAttack = quizPlayStyle == QuizPlayStyle.TIME_ATTACK
            containerQuizCountSection.visibility = if (isTimeAttack) View.GONE else View.VISIBLE
            containerQuizTimeSection.visibility = if (isTimeAttack) View.VISIBLE else View.GONE
            refreshQuizAvailableCount()
        }

        chipGroupQuizCount.setOnCheckedStateChangeListener { _, checkedIds ->
            quizCountLimit = when (checkedIds.firstOrNull()) {
                R.id.chipCount5 -> 5
                R.id.chipCount20 -> 20
                R.id.chipCount30 -> 30
                R.id.chipCountAll -> 0
                else -> 10
            }
            OverlayPrefs.setQuizCount(this, quizCountLimit)
            refreshQuizAvailableCount()
        }

        chipGroupQuizTimeLimit.setOnCheckedStateChangeListener { _, checkedIds ->
            quizTimeLimitSec = when (checkedIds.firstOrNull()) {
                R.id.chipTime30 -> 30
                R.id.chipTime90 -> 90
                R.id.chipTime120 -> 120
                else -> 60
            }
            OverlayPrefs.setQuizTimeAttackSeconds(this, quizTimeLimitSec)
            refreshQuizAvailableCount()
        }

        switchQuizSkipCorrect.setOnCheckedChangeListener { _, isChecked ->
            if (updatingSkipCorrectUi) return@setOnCheckedChangeListener
            setQuizSkipCorrect(isChecked)
        }

        btnQuizStart.setOnClickListener {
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
                    if (quizIndex in quizQuestions.indices && quizQuestions[quizIndex].entry.word == q.entry.word) {
                        val updatedEntry = q.entry.copy(mastered = targetMastered)
                        quizQuestions = quizQuestions.toMutableList().also { list ->
                            list[quizIndex] = q.copy(entry = updatedEntry)
                        }
                        if (targetMastered) {
                            quizGraduationCandidates.remove(q.entry.word)
                        }
                        btnQuizMarkLearned.text = if (targetMastered) "✓ Learned" else "Mark Learned ✓"
                    }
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

        btnQuizGraduateSelected.setOnClickListener {
            val wordsToGraduate = quizGraduateCheckboxes.entries
                .filter { it.value.isChecked }
                .map { it.key }
            if (wordsToGraduate.isEmpty()) {
                Toast.makeText(this, "No words checked", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val rowId = currentHistoryRowId
            uiScope.launch(Dispatchers.IO) {
                val db = VocabDatabase.getInstance(this@MainActivity)
                db.markWordsMasteredBatch(wordsToGraduate)
                db.updateQuizHistoryGraduated(rowId, wordsToGraduate.size)
                withContext(Dispatchers.Main) {
                    containerQuizGraduates.visibility = View.GONE
                    quizGraduationCandidates.clear()
                    Toast.makeText(
                        this@MainActivity,
                        "Marked ${wordsToGraduate.size} word(s) as Learned!",
                        Toast.LENGTH_SHORT
                    ).show()
                    reloadDashboard()
                }
            }
        }

        btnQuizChangeSetup.setOnClickListener {
            setQuizScreen(QuizScreen.SETUP)
            refreshQuizAvailableCount()
        }

        btnQuizRestart.setOnClickListener {
            startNewQuizSession()
        }

        btnClearQuizHistory.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear Quiz History?")
                .setMessage("This removes your saved quiz session log (your discovered words and learned status stay intact).")
                .setPositiveButton("Clear") { _, _ ->
                    uiScope.launch(Dispatchers.IO) {
                        VocabDatabase.getInstance(this@MainActivity).clearQuizHistory()
                        withContext(Dispatchers.Main) { loadQuizHistoryData() }
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        setQuizScreen(QuizScreen.SETUP)
        refreshQuizAvailableCount()
    }

    private fun restoreSavedQuizSetupUi() {
        quizStatusFilter = OverlayPrefs.getQuizStatusFilter(this)
        quizFocus = OverlayPrefs.getQuizFocus(this)
        quizMode = OverlayPrefs.getQuizMode(this)
        quizPlayStyle = OverlayPrefs.getQuizPlayStyle(this)
        quizCountLimit = OverlayPrefs.getQuizCount(this)
        quizTimeLimitSec = OverlayPrefs.getQuizTimeAttackSeconds(this)
        quizJlptFilter = OverlayPrefs.getQuizJlptFilter(this)

        chipGroupQuizStatus.check(
            when (quizStatusFilter) {
                QuizStatusFilter.MASTERED -> R.id.chipQuizStatusLearned
                QuizStatusFilter.ALL -> R.id.chipQuizStatusAll
                QuizStatusFilter.LEARNING -> R.id.chipQuizStatusLearning
            }
        )

        chipGroupQuizFocus.check(
            when (quizFocus) {
                QuizFocus.DUE_REVIEWS -> R.id.chipQuizFocusDue
                QuizFocus.RECENT -> R.id.chipQuizFocusRecent
                QuizFocus.MOST_SEEN -> R.id.chipQuizFocusMostSeen
                QuizFocus.MISSED -> R.id.chipQuizFocusMissed
                QuizFocus.BALANCED -> R.id.chipQuizFocusBalanced
            }
        )
        updateQuizFocusDescription()

        updatingJlptChips = true
        try {
            if (quizJlptFilter.isEmpty()) {
                chipJlptAll.isChecked = true
                jlptLevelChips.values.forEach { it.isChecked = false }
            } else {
                chipJlptAll.isChecked = false
                for ((code, chip) in jlptLevelChips) {
                    chip.isChecked = code in quizJlptFilter
                }
            }
        } finally {
            updatingJlptChips = false
        }

        chipGroupQuizMode.check(
            when (quizMode) {
                QuizMode.MEANING -> R.id.chipQuizModeMeaning
                QuizMode.MIXED -> R.id.chipQuizModeMixed
                QuizMode.READING -> R.id.chipQuizModeReading
            }
        )

        val isTimeAttack = quizPlayStyle == QuizPlayStyle.TIME_ATTACK
        chipGroupQuizStyle.check(
            if (isTimeAttack) R.id.chipQuizStyleTimeAttack else R.id.chipQuizStyleNormal
        )
        containerQuizCountSection.visibility = if (isTimeAttack) View.GONE else View.VISIBLE
        containerQuizTimeSection.visibility = if (isTimeAttack) View.VISIBLE else View.GONE

        chipGroupQuizCount.check(
            when (quizCountLimit) {
                5 -> R.id.chipCount5
                20 -> R.id.chipCount20
                30 -> R.id.chipCount30
                0 -> R.id.chipCountAll
                else -> R.id.chipCount10
            }
        )

        chipGroupQuizTimeLimit.check(
            when (quizTimeLimitSec) {
                30 -> R.id.chipTime30
                90 -> R.id.chipTime90
                120 -> R.id.chipTime120
                else -> R.id.chipTime60
            }
        )

        updatingSkipCorrectUi = true
        try {
            quizSkipCorrect = OverlayPrefs.isQuizSkipCorrectEnabled(this)
            switchQuizSkipCorrect.isChecked = quizSkipCorrect
            if (::switchSettingsQuizSkipCorrect.isInitialized) {
                switchSettingsQuizSkipCorrect.isChecked = quizSkipCorrect
            }
        } finally {
            updatingSkipCorrectUi = false
        }
    }

    private fun updateQuizFocusDescription() {
        tvQuizFocusDesc.text = when (quizFocus) {
            QuizFocus.DUE_REVIEWS -> "Smart memory schedule: brings words back right before you forget (4h → 1d → 3d → 7d → 14d → 30d)"
            QuizFocus.BALANCED -> "Smart weighted mix favoring kanji you encounter often"
            QuizFocus.RECENT -> "Prioritizes kanji most recently seen in-game"
            QuizFocus.MOST_SEEN -> "Prioritizes highest encounter count kanji first"
            QuizFocus.MISSED -> "Only kanji you missed in past quizzes, worst first"
        }
    }

    private fun setQuizScreen(screen: QuizScreen) {
        quizSubScreen = screen
        containerQuizSetup.visibility = if (screen == QuizScreen.SETUP) View.VISIBLE else View.GONE
        containerQuizActive.visibility = if (screen == QuizScreen.ACTIVE) View.VISIBLE else View.GONE
        cardQuizSummary.visibility = if (screen == QuizScreen.SUMMARY) View.VISIBLE else View.GONE
        containerQuizHistory.visibility = if (screen == QuizScreen.HISTORY) View.VISIBLE else View.GONE

        tvQuizProgressBadge.visibility = if (screen == QuizScreen.ACTIVE) View.VISIBLE else View.GONE
        btnQuizSetup.visibility = if (screen == QuizScreen.SETUP) View.GONE else View.VISIBLE
        btnQuizHistory.visibility = if (screen == QuizScreen.ACTIVE) View.GONE else View.VISIBLE
        btnQuizHistory.text = if (screen == QuizScreen.HISTORY) "Back" else "History"

        val activeStyleSuffix = if (quizPlayStyle == QuizPlayStyle.TIME_ATTACK) " · ${quizTimeLimitSec}s" else ""
        val folderPrefix = activeQuizFolderName?.let { "[$it] " } ?: ""
        tvQuizHeaderSub.text = when (screen) {
            QuizScreen.SETUP -> "Customize status, priority, & style"
            QuizScreen.ACTIVE -> "$folderPrefix${quizStatusDisplayName(quizStatusFilter)} · ${quizFocusDisplayName(quizFocus)} · ${quizModeDisplayName(quizMode)}$activeStyleSuffix"
            QuizScreen.SUMMARY -> "Session complete"
            QuizScreen.HISTORY -> "Past sessions & accuracy"
        }
    }

    private fun quizStatusDisplayName(status: QuizStatusFilter): String = when (status) {
        QuizStatusFilter.LEARNING -> "Learning"
        QuizStatusFilter.MASTERED -> "Learned"
        QuizStatusFilter.ALL -> "All Words"
    }

    private fun quizFocusDisplayName(focus: QuizFocus): String = when (focus) {
        QuizFocus.DUE_REVIEWS -> "Due Reviews"
        QuizFocus.BALANCED -> "Balanced"
        QuizFocus.RECENT -> "Recent"
        QuizFocus.MOST_SEEN -> "Most Seen"
        QuizFocus.MISSED -> "Missed"
    }

    private fun quizModeDisplayName(mode: QuizMode): String = when (mode) {
        QuizMode.READING -> "Reading"
        QuizMode.MEANING -> "Meaning"
        QuizMode.MIXED -> "Mixed"
    }

    private fun formatJlptFilterSummary(levels: Set<String>): String {
        if (levels.isEmpty()) return "All"
        val order = listOf("N5", "N4", "N3", "N2", "N1", "OTHER")
        return order.filter { it in levels }.joinToString(",")
    }

    private fun refreshQuizAvailableCount() {
        val status = quizStatusFilter
        val focus = quizFocus
        val mode = quizMode
        val jlpt = quizJlptFilter
        val playStyle = quizPlayStyle
        val countLimit = quizCountLimit
        val timeLimitSec = quizTimeLimitSec
        val skipCorrect = quizSkipCorrect
        val folderId = activeQuizFolderId
        val folderName = activeQuizFolderName

        quizCountJob?.cancel()
        quizCountJob = uiScope.launch(Dispatchers.IO) {
            OfflineDictionary.ensureLoaded(this@MainActivity)
            val allEntries = VocabDatabase.getInstance(this@MainActivity)
                .queryEntries(query = "", filter = VocabFilter.ALL, sort = VocabSort.MOST_SEEN, folderId = folderId)
            val nowMs = System.currentTimeMillis()
            val scheduledDueCount = allEntries.count { SrsScheduler.isScheduledDue(it, nowMs) }
            val eligibleCount = KanjiQuizEngine.filterEligibleEntries(
                allEntries = allEntries,
                statusFilter = status,
                focus = focus,
                mode = mode,
                jlptFilter = jlpt,
                jlptLookup = { OfflineDictionary.lookupJlptLevel(it) },
                excludeAnsweredRight = skipCorrect,
                nowMs = nowMs
            ).size

            withContext(Dispatchers.Main) {
                chipQuizFocusDue.text = if (scheduledDueCount > 0) "Due Reviews ($scheduledDueCount)" else "Due Reviews"
                val styleText = if (playStyle == QuizPlayStyle.TIME_ATTACK) {
                    "${timeLimitSec}s Time Attack"
                } else {
                    if (countLimit <= 0) "All questions" else "$countLimit questions"
                }
                val folderTag = if (folderId != null && !folderName.isNullOrBlank()) "Folder: $folderName · " else ""
                tvQuizPresetSummary.text =
                    "$folderTag${quizStatusDisplayName(status)} · ${quizFocusDisplayName(focus)} · ${quizModeDisplayName(mode)} · $styleText"
                tvQuizPresetJlpt.text = "JLPT: ${formatJlptFilterSummary(jlpt)}" +
                    if (skipCorrect) " · Skipping mastered-right" else ""

                btnQuizStart.isEnabled = eligibleCount > 0
                if (eligibleCount == 0) {
                    tvQuizPresetMatched.text = "0 matched"
                    btnQuizStart.text = "No Matching Words"
                    tvQuizSetupHint.visibility = View.VISIBLE
                    tvQuizSetupHint.text = when {
                        skipCorrect -> "All matching words were already answered right! Turn off 'Skip words answered right' or reset progress in Settings."
                        focus == QuizFocus.MISSED -> "No missed words yet — answer any quiz first, or pick another priority."
                        status == QuizStatusFilter.MASTERED -> "No learned words match this filter yet."
                        else -> "No words match this status, priority & JLPT level — try selecting 'All' levels."
                    }
                } else {
                    tvQuizSetupHint.visibility = View.GONE
                    tvQuizPresetMatched.text = "$eligibleCount matched"
                    if (playStyle == QuizPlayStyle.TIME_ATTACK) {
                        btnQuizStart.text = "Start ${timeLimitSec}s Time Attack"
                    } else {
                        val sessionLen = if (countLimit <= 0) {
                            eligibleCount.coerceAtMost(100)
                        } else {
                            minOf(eligibleCount, countLimit)
                        }
                        btnQuizStart.text = "Start Quiz ($sessionLen Qs)"
                    }
                }
            }
        }
    }

    private fun startNewQuizSession() {
        val status = quizStatusFilter
        val focus = quizFocus
        val mode = quizMode
        val jlpt = quizJlptFilter
        val playStyle = quizPlayStyle
        val countLimit = if (playStyle == QuizPlayStyle.TIME_ATTACK) 0 else quizCountLimit
        val skipCorrect = quizSkipCorrect
        val folderId = activeQuizFolderId

        cancelQuizTimers()
        quizSessionJob?.cancel()
        quizSessionJob = uiScope.launch(Dispatchers.IO) {
            try {
                OfflineDictionary.ensureLoaded(this@MainActivity)
                val allEntries = VocabDatabase.getInstance(this@MainActivity)
                    .queryEntries(query = "", filter = VocabFilter.ALL, sort = VocabSort.MOST_SEEN, folderId = folderId)
                val generated = KanjiQuizEngine.generateSession(
                    allEntries = allEntries,
                    statusFilter = status,
                    focus = focus,
                    mode = mode,
                    count = countLimit,
                    jlptFilter = jlpt,
                    jlptLookup = { OfflineDictionary.lookupJlptLevel(it) },
                    excludeAnsweredRight = skipCorrect
                )
                withContext(Dispatchers.Main) {
                    quizQuestions = generated
                    quizIndex = 0
                    quizAttemptedCount = 0
                    quizScore = 0
                    quizStreak = 0
                    quizBestStreak = 0
                    quizAnswered = false
                    currentHistoryRowId = 0L
                    quizGraduationCandidates.clear()
                    quizGraduateCheckboxes.clear()

                    if (generated.isEmpty()) {
                        progressQuizTimer.visibility = View.GONE
                        setQuizScreen(QuizScreen.SETUP)
                        refreshQuizAvailableCount()
                        Toast.makeText(
                            this@MainActivity,
                            "No matching words found for the selected filters",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        setQuizScreen(QuizScreen.ACTIVE)
                        if (playStyle == QuizPlayStyle.TIME_ATTACK) {
                            startTimeAttackTimer()
                        } else {
                            progressQuizTimer.visibility = View.GONE
                        }
                        renderCurrentQuizQuestion()
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("FuriLensQuiz", "Failed to start quiz session", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@MainActivity,
                        "Could not load quiz: ${e.message ?: "unexpected error"}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun startTimeAttackTimer() {
        quizCountDownTimer?.cancel()
        val totalMs = quizTimeLimitSec * 1000L
        quizTimeRemainingMs = totalMs
        progressQuizTimer.visibility = View.VISIBLE
        progressQuizTimer.max = 1000
        progressQuizTimer.progress = 1000
        progressQuizTimer.progressTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_cyan))
        tvQuizProgressBadge.text = "⏱ ${quizTimeLimitSec}s · ✓ $quizScore · 🔥 $quizStreak"

        quizCountDownTimer = object : CountDownTimer(totalMs, 100L) {
            override fun onTick(millisUntilFinished: Long) {
                quizTimeRemainingMs = millisUntilFinished
                val frac = ((millisUntilFinished * 1000f) / totalMs).roundToInt().coerceIn(0, 1000)
                progressQuizTimer.progress = frac
                val secsLeft = ((millisUntilFinished + 999L) / 1000L).toInt().coerceAtLeast(1)
                val tintColor = when {
                    secsLeft <= 6 -> R.color.accent_rose
                    secsLeft <= 15 -> R.color.accent_amber
                    else -> R.color.accent_cyan
                }
                progressQuizTimer.progressTintList = ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, tintColor))
                tvQuizProgressBadge.text = "⏱ ${secsLeft}s · ✓ $quizScore · 🔥 $quizStreak"
            }

            override fun onFinish() {
                quizTimeRemainingMs = 0L
                progressQuizTimer.progress = 0
                if (quizSubScreen == QuizScreen.ACTIVE && quizPlayStyle == QuizPlayStyle.TIME_ATTACK) {
                    showQuizSummary(timedOut = true)
                }
            }
        }.start()
    }

    private fun renderCurrentQuizQuestion() {
        val q = quizQuestions.getOrNull(quizIndex) ?: return
        quizAnswered = false

        if (quizPlayStyle == QuizPlayStyle.TIME_ATTACK) {
            val secsLeft = ((quizTimeRemainingMs + 999L) / 1000L).toInt().coerceAtLeast(0)
            tvQuizProgressBadge.text = "⏱ ${secsLeft}s · ✓ $quizScore · 🔥 $quizStreak"
        } else {
            tvQuizProgressBadge.text = "${quizIndex + 1} / ${quizQuestions.size} · 🔥 $quizStreak"
        }
        val jlpt = OfflineDictionary.lookupJlptLevel(q.entry.word)
        val jlptTag = if (!jlpt.isNullOrBlank()) "$jlpt · " else ""
        val modePrompt = when (q.questionMode) {
            QuizMode.MEANING -> "Pick the English meaning"
            else -> "Pick the hiragana reading"
        }
        tvQuizMeta.text = "$jlptTag seen ×${q.entry.seenCount} · $modePrompt"
        tvQuizPrompt.text = q.promptWord
        tvQuizHint.text = q.hintText
        tvQuizHint.visibility = View.GONE
        btnQuizHint.visibility = if (q.hintText.isNotBlank()) View.VISIBLE else View.INVISIBLE
        containerQuizAnswerBar.visibility = View.GONE
        tvQuizContextSentence.visibility = View.GONE
        tvQuizSrsUpdate.visibility = View.GONE
        btnQuizMarkLearned.visibility = if (quizPlayStyle == QuizPlayStyle.TIME_ATTACK) View.GONE else View.VISIBLE
        btnQuizNext.visibility = if (quizPlayStyle == QuizPlayStyle.TIME_ATTACK) View.GONE else View.VISIBLE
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
        quizAttemptedCount++

        val isCorrect = selectedIdx == q.correctIndex
        if (isCorrect) {
            quizScore++
            quizStreak++
            if (quizStreak > quizBestStreak) quizBestStreak = quizStreak
        } else {
            quizStreak = 0
        }

        if (quizPlayStyle == QuizPlayStyle.TIME_ATTACK) {
            val secsLeft = ((quizTimeRemainingMs + 999L) / 1000L).toInt().coerceAtLeast(0)
            tvQuizProgressBadge.text = "⏱ ${secsLeft}s · ✓ $quizScore · 🔥 $quizStreak"
        } else {
            tvQuizProgressBadge.text = "${quizIndex + 1} / ${quizQuestions.size} · 🔥 $quizStreak"
        }

        val emerald = ContextCompat.getColor(this, R.color.accent_emerald)
        val emeraldDim = ContextCompat.getColor(this, R.color.accent_emerald_dim)
        val rose = ContextCompat.getColor(this, R.color.accent_rose)
        val roseDim = ContextCompat.getColor(this, R.color.quiz_wrong_bg)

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

        tvQuizHint.visibility = if (q.hintText.isNotBlank()) View.VISIBLE else View.GONE
        btnQuizHint.visibility = View.INVISIBLE
        containerQuizAnswerBar.visibility = View.VISIBLE

        if (isCorrect) {
            tvQuizFeedback.text = "✓ Correct!  ${q.entry.word} (${q.entry.reading})"
            tvQuizFeedback.setTextColor(emerald)
        } else {
            val rightAns = q.choices.getOrElse(q.correctIndex) { q.entry.reading }
            tvQuizFeedback.text = "✕ Answer: $rightAns  ·  ${q.entry.reading}"
            tvQuizFeedback.setTextColor(rose)
        }

        val resolvedContext = ExampleSentenceProvider.resolveForVocab(
            word = q.entry.word,
            minedSentence = q.entry.exampleSentence
        )
        if (resolvedContext != null) {
            tvQuizContextSentence.visibility = View.VISIBLE
            tvQuizContextSentence.text = if (resolvedContext.english.isNotBlank()) {
                "「${resolvedContext.japanese}」 — ${resolvedContext.english}"
            } else {
                "「${resolvedContext.japanese}」"
            }
        } else {
            tvQuizContextSentence.visibility = View.GONE
        }

        val threshold = OverlayPrefs.getEffectiveQuizGraduateThreshold(this)
        val entrySnap = q.entry
        uiScope.launch(Dispatchers.IO) {
            val (newStreak, srsUpdate) = VocabDatabase.getInstance(this@MainActivity)
                .recordQuizAnswerWithSrs(entrySnap.word, isCorrect)
            withContext(Dispatchers.Main) {
                if (quizQuestions.getOrNull(quizIndex)?.entry?.word == entrySnap.word) {
                    tvQuizSrsUpdate.visibility = View.VISIBLE
                    tvQuizSrsUpdate.text = if (isCorrect) {
                        "Memory Lv.${srsUpdate.newStage} · Next review in ${srsUpdate.intervalLabel}"
                    } else {
                        "We'll review this again in ${srsUpdate.intervalLabel}"
                    }
                }
                if (isCorrect && !entrySnap.mastered && threshold > 0 && newStreak >= threshold) {
                    if (!VocabDatabase.isWordMasteredCached(entrySnap.word)) {
                        quizGraduationCandidates[entrySnap.word] =
                            entrySnap.copy(quizCorrectStreak = newStreak)
                    }
                }
            }
        }

        if (quizPlayStyle == QuizPlayStyle.TIME_ATTACK) {
            quizAutoAdvanceJob?.cancel()
            quizAutoAdvanceJob = uiScope.launch {
                delay(450L)
                if (quizSubScreen != QuizScreen.ACTIVE || quizPlayStyle != QuizPlayStyle.TIME_ATTACK) {
                    return@launch
                }
                quizIndex++
                if (quizIndex >= quizQuestions.size) {
                    showQuizSummary(timedOut = false)
                } else {
                    renderCurrentQuizQuestion()
                }
            }
        }
    }

    private fun showQuizSummary(timedOut: Boolean = false) {
        cancelQuizTimers()
        progressQuizTimer.visibility = View.GONE
        setQuizScreen(QuizScreen.SUMMARY)

        val total = if (quizPlayStyle == QuizPlayStyle.TIME_ATTACK) {
            quizAttemptedCount
        } else {
            quizQuestions.size.coerceAtLeast(1)
        }
        val pct = if (total > 0) ((quizScore * 100f) / total).roundToInt() else 0
        tvQuizScoreBig.text = "$quizScore / $total ($pct%)"
        tvQuizSummaryDetail.text = if (quizPlayStyle == QuizPlayStyle.TIME_ATTACK) {
            if (timedOut) {
                "⏱ Time's up (${quizTimeLimitSec}s) · Best streak: 🔥 $quizBestStreak"
            } else {
                "⚡ Cleared all $total words with ${quizTimeRemainingMs / 1000}s left · Best streak: 🔥 $quizBestStreak"
            }
        } else {
            "Best streak: 🔥 $quizBestStreak"
        }

        val gradThreshold = OverlayPrefs.getEffectiveQuizGraduateThreshold(this)
        val candidates = quizGraduationCandidates.values.filter {
            !VocabDatabase.isWordMasteredCached(it.word)
        }
        containerQuizGraduateList.removeAllViews()
        quizGraduateCheckboxes.clear()

        if (candidates.isNotEmpty() && gradThreshold > 0) {
            containerQuizGraduates.visibility = View.VISIBLE
            tvQuizGraduatesSub.text =
                "You got these right ${gradThreshold}× in a row. Check any you want to graduate:"
            val textPrimary = ContextCompat.getColor(this, R.color.text_primary)
            val cyan = ContextCompat.getColor(this, R.color.accent_cyan)
            for (entry in candidates) {
                val gloss = KanjiQuizEngine.conciseGloss(entry.english)
                val label = if (gloss.isNotBlank()) {
                    "  ${entry.word} (${entry.reading}) · $gloss"
                } else {
                    "  ${entry.word} (${entry.reading})"
                }
                val cb = CheckBox(this).apply {
                    text = label
                    isChecked = true
                    textSize = 13.5f
                    setTextColor(textPrimary)
                    buttonTintList = ColorStateList.valueOf(cyan)
                    setPadding(4, 10, 4, 10)
                }
                quizGraduateCheckboxes[entry.word] = cb
                containerQuizGraduateList.addView(cb)
            }
            btnQuizGraduateSelected.text = "Mark ${candidates.size} Selected as Learned ✓"
        } else {
            containerQuizGraduates.visibility = View.GONE
        }

        val folderPrefix = activeQuizFolderName?.let { "[$it] " } ?: ""
        val poolName = "$folderPrefix${quizStatusDisplayName(quizStatusFilter)} · ${quizFocusDisplayName(quizFocus)}"
        val jlptSummary = formatJlptFilterSummary(quizJlptFilter)
        val modeName = if (quizPlayStyle == QuizPlayStyle.TIME_ATTACK) {
            "${quizModeDisplayName(quizMode)} · ${quizTimeLimitSec}s"
        } else {
            quizModeDisplayName(quizMode)
        }
        val scoreSnap = quizScore
        val bestSnap = quizBestStreak
        uiScope.launch(Dispatchers.IO) {
            val rowId = VocabDatabase.getInstance(this@MainActivity).saveQuizHistory(
                pool = poolName,
                jlptFilter = jlptSummary,
                mode = modeName,
                score = scoreSnap,
                total = total,
                bestStreak = bestSnap,
                wordsGraduated = 0
            )
            withContext(Dispatchers.Main) {
                currentHistoryRowId = rowId
            }
        }
    }

    private fun loadQuizHistoryData() {
        uiScope.launch(Dispatchers.IO) {
            val db = VocabDatabase.getInstance(this@MainActivity)
            val stats = db.getQuizLifetimeStats()
            val history = db.getQuizHistory(40)
            withContext(Dispatchers.Main) {
                tvHistorySessions.text = stats.totalSessions.toString()
                val avgPct = if (stats.totalQuestions > 0) {
                    ((stats.totalCorrect * 100f) / stats.totalQuestions).roundToInt()
                } else {
                    0
                }
                tvHistoryAccuracy.text = "$avgPct%"
                tvHistoryBestStreak.text = stats.bestStreakEver.toString()

                containerQuizHistoryList.removeAllViews()
                if (history.isEmpty()) {
                    tvHistoryEmpty.visibility = View.VISIBLE
                } else {
                    tvHistoryEmpty.visibility = View.GONE
                    val density = resources.displayMetrics.density
                    val sdf = SimpleDateFormat("MMM d · HH:mm", Locale.US)
                    val cardBg = ContextCompat.getColor(this@MainActivity, R.color.surface_card)
                    val cardStroke = ContextCompat.getColor(this@MainActivity, R.color.surface_stroke)
                    val textPrimary = ContextCompat.getColor(this@MainActivity, R.color.text_primary)
                    val textSecondary = ContextCompat.getColor(this@MainActivity, R.color.text_secondary)
                    val emerald = ContextCompat.getColor(this@MainActivity, R.color.accent_emerald)
                    val cyan = ContextCompat.getColor(this@MainActivity, R.color.accent_cyan)

                    for (h in history) {
                        val rowCard = com.google.android.material.card.MaterialCardView(this@MainActivity).apply {
                            setCardBackgroundColor(cardBg)
                            strokeColor = cardStroke
                            strokeWidth = (1f * density).toInt()
                            radius = 12f * density
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply {
                                bottomMargin = (8 * density).toInt()
                            }
                        }

                        val inner = LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = android.view.Gravity.CENTER_VERTICAL
                            val p = (12 * density).toInt()
                            setPadding(p, p, p, p)
                        }

                        val leftCol = LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        }

                        val pct = if (h.total > 0) ((h.score * 100f) / h.total).roundToInt() else 0
                        val tvTop = TextView(this@MainActivity).apply {
                            text = "${h.pool} · ${h.jlptFilter} · ${h.mode}"
                            setTextColor(textPrimary)
                            textSize = 13.5f
                            setTypeface(null, android.graphics.Typeface.BOLD)
                        }
                        val gradNote = if (h.wordsGraduated > 0) " · +${h.wordsGraduated} learned" else ""
                        val tvSub = TextView(this@MainActivity).apply {
                            text = "${sdf.format(Date(h.completedAt))} · 🔥 ${h.bestStreak}$gradNote"
                            setTextColor(textSecondary)
                            textSize = 11.5f
                        }
                        leftCol.addView(tvTop)
                        leftCol.addView(tvSub)

                        val tvScore = TextView(this@MainActivity).apply {
                            text = "${h.score}/${h.total} ($pct%)"
                            setTextColor(if (pct >= 80) emerald else cyan)
                            textSize = 14f
                            setTypeface(null, android.graphics.Typeface.BOLD)
                        }

                        inner.addView(leftCol)
                        inner.addView(tvScore)
                        rowCard.addView(inner)
                        containerQuizHistoryList.addView(rowCard)
                    }
                }
            }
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
        val a11yBound = FuriLensAccessibilityService.isEnabled
        val a11ySettingOn = FuriLensAccessibilityService.isEnabledInSystemSettings(this)
        val supportsA11yShot = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

        cardPermissionBanner.visibility = if (hasOverlay) View.GONE else View.VISIBLE
        // Only show the Accessibility banner when it is genuinely OFF in Android Settings
        cardAccessibilityBanner.visibility =
            if (hasOverlay && supportsA11yShot && !a11yBound && !a11ySettingOn) View.VISIBLE else View.GONE

        if (hasOverlay) {
            tvOverlayStatus.text = "Display over apps: Allowed"
            tvOverlayStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
            btnGrantOverlay.isEnabled = false
            btnGrantOverlay.text = "Allowed"
        } else {
            tvOverlayStatus.text = "Display over apps: Needed"
            tvOverlayStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
            btnGrantOverlay.isEnabled = true
            btnGrantOverlay.text = "Allow"
        }

        if (a11yBound) {
            tvA11yStatus.text = "Seamless reading: On"
            tvA11yStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
            btnEnableA11y.isEnabled = false
            btnEnableA11y.text = "On"
        } else if (a11ySettingOn) {
            tvA11yStatus.text = "Seamless reading: Turning on..."
            tvA11yStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
            btnEnableA11y.isEnabled = true
            btnEnableA11y.text = "Open"
        } else {
            tvA11yStatus.text = "Seamless reading: Off"
            tvA11yStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            btnEnableA11y.isEnabled = supportsA11yShot
            btnEnableA11y.text = if (supportsA11yShot) "Turn On" else "Android 11+"
        }

        if (OverlayService.isHealthy()) {
            tvServiceBadge.text = "● Active"
            tvServiceBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
            tvOverlayCardTitle.text = "Reader Active"
            tvOverlayCardSub.text = "Floating bubble is ready on screen"
            btnToggleService.text = "Stop"
            btnToggleService.setTextColor(ContextCompat.getColor(this, R.color.accent_rose))
            btnToggleService.setBackgroundColor(ContextCompat.getColor(this, R.color.surface_elevated))
        } else {
            tvServiceBadge.text = "○ Ready"
            tvServiceBadge.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            tvOverlayCardTitle.text = "Reader Ready"
            tvOverlayCardSub.text = "Tap Start to show the floating bubble"
            btnToggleService.text = "Start"
            btnToggleService.setTextColor(ContextCompat.getColor(this, R.color.on_primary_ink))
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

    private fun maybeAutoStartPersistentOverlay() {
        if (OverlayService.isHealthy() || !Settings.canDrawOverlays(this)) return
        if (FuriLensAccessibilityService.isEnabled) {
            startAccessibilityOverlayService(startPausedForOwnUi = true)
            return
        }
        if (FuriLensAccessibilityService.isEnabledInSystemSettings(this)) {
            uiScope.launch {
                delay(350)
                if (FuriLensAccessibilityService.isEnabled && !OverlayService.isHealthy()) {
                    startAccessibilityOverlayService(startPausedForOwnUi = true)
                }
            }
        }
    }

    private fun launchScreenCaptureConsent() {
        if (FuriLensAccessibilityService.isEnabled) {
            startAccessibilityOverlayService(startPausedForOwnUi = true)
            return
        }

        if (FuriLensAccessibilityService.isEnabledInSystemSettings(this)) {
            uiScope.launch {
                delay(350)
                if (FuriLensAccessibilityService.isEnabled) {
                    startAccessibilityOverlayService(startPausedForOwnUi = true)
                } else {
                    refreshUiState()
                    val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    screenCaptureLauncher.launch(mpm.createScreenCaptureIntent())
                }
            }
            return
        }

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(mpm.createScreenCaptureIntent())
    }

    private fun startAccessibilityOverlayService(startPausedForOwnUi: Boolean = true) {
        val serviceIntent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_START_ACCESSIBILITY
            putExtra(OverlayService.EXTRA_PAUSED, startPausedForOwnUi)
        }
        ContextCompat.startForegroundService(this, serviceIntent)
        btnToggleService.postDelayed({ refreshUiState() }, 250)
    }

    private fun notifyServiceRefreshSettings() {
        if (!OverlayService.isHealthy()) return
        val refreshIntent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_REFRESH_SETTINGS
        }
        startService(refreshIntent)
    }
}
