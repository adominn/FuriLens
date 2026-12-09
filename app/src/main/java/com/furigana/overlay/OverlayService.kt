package com.furigana.overlay

import android.app.Activity
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.RectF
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import kotlin.math.abs
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Foreground service hosting:
 * 1. Dual screen capture backend:
 *    - Persistent AccessibilityService.takeScreenshot() (survives screen lock/unlock, zero popups!)
 *    - Fallback MediaProjection capture (single VirtualDisplay + resize)
 * 2. Full-screen touch-through furigana overlay + Tap-to-Peek inspect mode
 * 3. Draggable floating control bubble (あ Scan, AUTO, PEEK)
 * 4. Optional Focus Scan Zone editor + Colored-Header Contrast Boost
 */
class OverlayService : Service() {

    companion object {
        const val ACTION_START = "com.furigana.overlay.ACTION_START"
        const val ACTION_START_ACCESSIBILITY = "com.furigana.overlay.ACTION_START_ACCESSIBILITY"
        const val ACTION_STOP = "com.furigana.overlay.ACTION_STOP"
        const val ACTION_SCAN_NOW = "com.furigana.overlay.ACTION_SCAN_NOW"
        const val ACTION_TOGGLE_AUTO = "com.furigana.overlay.ACTION_TOGGLE_AUTO"
        const val ACTION_REFRESH_SETTINGS = "com.furigana.overlay.ACTION_REFRESH_SETTINGS"
        const val ACTION_SET_PAUSED = "com.furigana.overlay.ACTION_SET_PAUSED"
        const val ACTION_EDIT_FOCUS_ZONE = "com.furigana.overlay.ACTION_EDIT_FOCUS_ZONE"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_PAUSED = "extra_paused"

        private const val CHANNEL_ID = "furilens_overlay_channel"
        private const val NOTIFICATION_ID = 1001

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        private var activeInstance: OverlayService? = null

        @Volatile
        var onStateChangedListener: (() -> Unit)? = null

        fun isHealthy(): Boolean {
            val inst = activeInstance ?: return false
            return isRunning && inst.hasActiveCaptureBackend() && inst.bubbleView != null
        }

        fun isPersistentModeActive(): Boolean {
            val inst = activeInstance ?: return false
            return isHealthy() && inst.useAccessibilityCapture
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val scanMutex = Mutex()

    private lateinit var windowManager: WindowManager
    private var captureManager: ScreenCaptureManager? = null
    private var useAccessibilityCapture = false

    private var furiganaView: FuriganaOverlayView? = null
    private var furiganaParams: WindowManager.LayoutParams? = null
    private var bubbleView: FloatingBubbleView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var peekPopupView: PeekPopupView? = null
    private var peekPopupParams: WindowManager.LayoutParams? = null
    private var dismissTargetView: DismissTargetView? = null
    private var zoneEditorView: ScanRegionOverlayView? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var autoScanEnabled = false
    private var inspectModeEnabled = false
    private var englishModeEnabled = false
    private var pausedForOwnUi = false
    private var autoScanJob: Job? = null
    private var eventDebounceJob: Job? = null
    private var firstPendingChangeMs = 0L
    private var ignoreScreenEventsUntilMs = 0L
    private var lastPostRenderFingerprint: ByteArray? = null
    private var lastScreenWords: Set<String> = emptySet()
    private var lastRenderedItems: List<FuriganaItem> = emptyList()
    private var lastTranslatedBlocks: List<TranslatedBlock> = emptyList()

    private fun isDeviceAwakeAndUnlocked(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val interactive = pm?.isInteractive ?: true
        val locked = km?.isKeyguardLocked ?: false
        return interactive && !locked
    }

    private fun isCurrentAppAllowedForAutoScan(): Boolean {
        if (!OverlayPrefs.isAppFilterEnabled(this)) return true
        if (!useAccessibilityCapture) return true
        val allowed = OverlayPrefs.getAllowedApps(this)
        if (allowed.isEmpty()) return true
        val currentPkg = FuriLensAccessibilityService.currentForegroundPackage ?: return true
        return currentPkg in allowed
    }

    private fun syncAppFilterVisualState(allowed: Boolean) {
        bubbleView?.setAppDimmed(!allowed)
        if (!allowed && (lastRenderedItems.isNotEmpty() || lastTranslatedBlocks.isNotEmpty())) {
            furiganaView?.clearFurigana()
            lastRenderedItems = emptyList()
            lastTranslatedBlocks = emptyList()
            lastPostRenderFingerprint = null
        }
    }

    private var screenReceiverRegistered = false
    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    dismissPeekPopup()
                    hideDismissTarget()
                    if (inspectModeEnabled) setInspectMode(false)
                    eventDebounceJob?.cancel()
                    furiganaView?.clearFurigana()
                    lastRenderedItems = emptyList()
                    lastTranslatedBlocks = emptyList()
                    lastPostRenderFingerprint = null
                }
                Intent.ACTION_USER_PRESENT, Intent.ACTION_SCREEN_ON -> {
                    lastPostRenderFingerprint = null
                    if (!pausedForOwnUi && isDeviceAwakeAndUnlocked()) {
                        furiganaView?.visibility = View.VISIBLE
                        bubbleView?.visibility = View.VISIBLE
                        if (autoScanEnabled && hasActiveCaptureBackend()) {
                            serviceScope.launch {
                                delay(450)
                                if (isDeviceAwakeAndUnlocked() && !pausedForOwnUi && autoScanEnabled) {
                                    performScan(isAuto = true)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun hasActiveCaptureBackend(): Boolean =
        (useAccessibilityCapture && FuriLensAccessibilityService.isEnabled) ||
            (captureManager?.isAlive == true)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        initJapaneseTts()
        registerScreenReceiver()
    }

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenStateReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenStateReceiver, filter)
        }
        screenReceiverRegistered = true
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
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "peek_tts")
        } else {
            Toast.makeText(this, "Japanese TTS voice not available on device", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            if (!hasActiveCaptureBackend()) stopSelf()
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_STOP -> {
                isRunning = false
                activeInstance = null
                onStateChangedListener?.invoke()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SCAN_NOW -> {
                if (!hasActiveCaptureBackend()) { stopSelf(); return START_NOT_STICKY }
                if (pausedForOwnUi) setPausedForOwnUi(false)
                if (inspectModeEnabled) setInspectMode(false)
                triggerManualScan()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_AUTO -> {
                if (!hasActiveCaptureBackend()) { stopSelf(); return START_NOT_STICKY }
                if (pausedForOwnUi) setPausedForOwnUi(false)
                toggleAutoScan()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_SETTINGS -> {
                if (!hasActiveCaptureBackend()) { stopSelf(); return START_NOT_STICKY }
                furiganaView?.updateSettings()
                applyBubblePrefsAndClamp()
                val newEnMode = OverlayPrefs.isEnglishOverlayMode(this)
                if (newEnMode != englishModeEnabled) {
                    englishModeEnabled = newEnMode
                    bubbleView?.setEnglishModeState(englishModeEnabled)
                    lastRenderedItems = emptyList()
                    lastTranslatedBlocks = emptyList()
                    lastPostRenderFingerprint = null
                }
                syncAppFilterVisualState(isCurrentAppAllowedForAutoScan())
                if (autoScanEnabled) applyAutoScanMode()
                return START_NOT_STICKY
            }
            ACTION_SET_PAUSED -> {
                if (!hasActiveCaptureBackend()) { stopSelf(); return START_NOT_STICKY }
                val paused = intent.getBooleanExtra(EXTRA_PAUSED, false)
                setPausedForOwnUi(paused)
                return START_NOT_STICKY
            }
            ACTION_EDIT_FOCUS_ZONE -> {
                if (!hasActiveCaptureBackend()) {
                    Toast.makeText(this, "Start the overlay first to adjust the Focus Zone", Toast.LENGTH_SHORT).show()
                    return START_NOT_STICKY
                }
                if (pausedForOwnUi) setPausedForOwnUi(false)
                openFocusZoneEditor()
                return START_NOT_STICKY
            }
            ACTION_START_ACCESSIBILITY -> {
                if (!FuriLensAccessibilityService.isEnabled) {
                    Toast.makeText(this, "Enable FuriLens in Accessibility Settings first", Toast.LENGTH_SHORT).show()
                    stopSelf()
                    return START_NOT_STICKY
                }

                startForegroundWithSpecialUseType()
                captureManager?.release()
                captureManager = null
                useAccessibilityCapture = true
                finishServiceStartup()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                startForegroundWithProjectionType()

                val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                val projection = mpm.getMediaProjection(resultCode, resultData)
                if (projection == null) {
                    Toast.makeText(this, "Screen capture permission failed", Toast.LENGTH_SHORT).show()
                    stopSelf()
                    return START_NOT_STICKY
                }

                useAccessibilityCapture = false
                captureManager?.release()
                captureManager = ScreenCaptureManager(this, projection) {
                    serviceScope.launch { stopSelf() }
                }
                if (captureManager?.isAlive != true) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                finishServiceStartup()
            }
        }
        return START_NOT_STICKY
    }

    private fun finishServiceStartup() {
        pausedForOwnUi = false
        englishModeEnabled = OverlayPrefs.isEnglishOverlayMode(this)
        setupOverlayViews()
        bubbleView?.setEnglishModeState(englishModeEnabled)
        furiganaView?.visibility = View.VISIBLE
        bubbleView?.visibility = View.VISIBLE
        activeInstance = this
        isRunning = true
        onStateChangedListener?.invoke()

        serviceScope.launch { try { FuriganaEngine.warmUp() } catch (_: Exception) {} }
        serviceScope.launch {
            try {
                OfflineDictionary.ensureLoaded(this@OverlayService)
                withContext(Dispatchers.IO) {
                    val db = VocabDatabase.getInstance(this@OverlayService)
                    db.loadCustomReadingsIntoCache()
                    db.loadMasteredWordsIntoCache()
                }
                EnglishTranslator.checkModelStatus()
            } catch (_: Exception) {}
        }

        if (OverlayPrefs.isAutoStartEnabled(this)) {
            autoScanEnabled = true
            bubbleView?.setAutoState(true)
            applyAutoScanMode()
        }
    }

    private fun startForegroundWithProjectionType() {
        val notification = buildNotification(persistent = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startForegroundWithSpecialUseType() {
        val notification = buildNotification(persistent = true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun setupOverlayViews() {
        if (furiganaView != null) return

        val fView = FuriganaOverlayView(this).apply {
            onItemTapped = { item, anchor -> showPeekPopup(item, anchor) }
            onEmptySpaceTapped = {
                dismissPeekPopup()
                setInspectMode(false)
            }
        }
        val fParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        windowManager.addView(fView, fParams)
        furiganaView = fView
        furiganaParams = fParams

        val density = resources.displayMetrics.density
        val bParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (14 * density).toInt()
            y = (resources.displayMetrics.heightPixels * 0.40f).toInt()
        }

        val bView = FloatingBubbleView(
            context = this,
            onScanClicked = {
                if (inspectModeEnabled) setInspectMode(false)
                triggerManualScan()
            },
            onClearLongPressed = {
                dismissPeekPopup()
                if (inspectModeEnabled) setInspectMode(false)
                furiganaView?.clearFurigana()
                lastRenderedItems = emptyList()
                lastTranslatedBlocks = emptyList()
                lastPostRenderFingerprint = null
                Toast.makeText(this, "Overlay cleared", Toast.LENGTH_SHORT).show()
            },
            onAutoToggled = { toggleAutoScan() },
            onPeekToggled = { setInspectMode(!inspectModeEnabled) },
            onEnglishToggled = { toggleEnglishMode() },
            onDragStart = { showDismissTarget() },
            onDragBy = { dx, dy, rawX, rawY ->
                val params = bubbleParams ?: return@FloatingBubbleView
                val view = bubbleView ?: return@FloatingBubbleView
                val maxX = (resources.displayMetrics.widthPixels - view.width).coerceAtLeast(0)
                val maxY = (resources.displayMetrics.heightPixels - view.height).coerceAtLeast(0)
                params.x = (params.x + dx).coerceIn(0, maxX)
                params.y = (params.y + dy).coerceIn(0, maxY)
                try { windowManager.updateViewLayout(view, params) } catch (_: Exception) {}
                dismissTargetView?.setHighlighted(isInDismissDropZone(rawX, rawY))
            },
            onDragEnd = { rawX, rawY ->
                val shouldClose = isInDismissDropZone(rawX, rawY)
                hideDismissTarget()
                if (shouldClose) {
                    isRunning = false
                    activeInstance = null
                    onStateChangedListener?.invoke()
                    Toast.makeText(this, "FuriLens overlay closed", Toast.LENGTH_SHORT).show()
                    stopSelf()
                }
            }
        )
        bView.applyAppearancePrefs(
            showAuto = OverlayPrefs.isShowAutoBadge(this),
            showPeek = OverlayPrefs.isShowPeekBadge(this),
            showEnglish = OverlayPrefs.isShowEnglishBadge(this),
            compact = OverlayPrefs.isCompactBubbleEnabled(this)
        )
        windowManager.addView(bView, bParams)
        bubbleView = bView
        bubbleParams = bParams
    }

    private fun applyBubblePrefsAndClamp() {
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        view.applyAppearancePrefs(
            showAuto = OverlayPrefs.isShowAutoBadge(this),
            showPeek = OverlayPrefs.isShowPeekBadge(this),
            showEnglish = OverlayPrefs.isShowEnglishBadge(this),
            compact = OverlayPrefs.isCompactBubbleEnabled(this)
        )
        val maxX = (resources.displayMetrics.widthPixels - view.width).coerceAtLeast(0)
        val maxY = (resources.displayMetrics.heightPixels - view.height).coerceAtLeast(0)
        params.x = params.x.coerceIn(0, maxX)
        params.y = params.y.coerceIn(0, maxY)
        try { windowManager.updateViewLayout(view, params) } catch (_: Exception) {}
    }

    private fun showDismissTarget() {
        if (dismissTargetView != null) return
        val density = resources.displayMetrics.density
        val target = DismissTargetView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (36 * density).toInt()
        }
        try {
            windowManager.addView(target, params)
            dismissTargetView = target
        } catch (_: Exception) {}
    }

    private fun hideDismissTarget() {
        dismissTargetView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        dismissTargetView = null
    }

    private fun isInDismissDropZone(rawX: Float, rawY: Float): Boolean {
        val density = resources.displayMetrics.density
        val screenW = resources.displayMetrics.widthPixels.toFloat()
        val screenH = resources.displayMetrics.heightPixels.toFloat()
        val bottomThreshold = minOf(screenH * 0.82f, screenH - 120f * density)
        val halfWidth = maxOf(screenW * 0.28f, 110f * density)
        return rawY >= bottomThreshold && abs(rawX - screenW / 2f) <= halfWidth
    }

    private suspend fun captureFrameFromActiveBackend(): CapturedFrame? {
        return if (useAccessibilityCapture) {
            FuriLensAccessibilityService.instance?.captureScreenFrame()
        } else {
            captureManager?.captureLatestFrame()
        }
    }

    private fun setInspectMode(enabled: Boolean) {
        if (enabled && englishModeEnabled) {
            Toast.makeText(this, "Tap EN to return to Furigana mode before using Peek", Toast.LENGTH_SHORT).show()
            return
        }
        if (enabled && lastRenderedItems.isEmpty()) {
            Toast.makeText(this, "Tap あ to scan kanji first, then tap PEEK", Toast.LENGTH_SHORT).show()
            return
        }
        inspectModeEnabled = enabled
        bubbleView?.setPeekState(enabled)
        furiganaView?.setInspectMode(enabled)
        captureManager?.setSuppressEvents(enabled)

        val fView = furiganaView
        val fParams = furiganaParams
        if (fView != null && fParams != null) {
            if (enabled) {
                fParams.flags = fParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                Toast.makeText(this, "Peek Mode: tap any kanji for English & audio", Toast.LENGTH_SHORT).show()
            } else {
                dismissPeekPopup()
                fParams.flags = fParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            }
            try { windowManager.updateViewLayout(fView, fParams) } catch (_: Exception) {}
        }
    }

    private fun showPeekPopup(item: FuriganaItem, anchorRect: RectF) {
        dismissPeekPopup()
        val lookupWord = item.baseWord.ifBlank { item.kanji }

        serviceScope.launch(Dispatchers.IO) {
            OfflineDictionary.ensureLoaded(this@OverlayService)
            val dict = OfflineDictionary.lookup(lookupWord, item.kanji, item.fullReading)
            val jlpt = OfflineDictionary.lookupJlptLevel(lookupWord)
            val mastered = VocabDatabase.getInstance(this@OverlayService).isWordMastered(lookupWord)
            val shownReading = VocabDatabase.getCachedCustomReading(lookupWord)
                ?: dict.reading.ifBlank { item.fullReading }

            withContext(Dispatchers.Main) {
                if (!inspectModeEnabled) return@withContext
                val density = resources.displayMetrics.density
                val screenW = resources.displayMetrics.widthPixels
                val screenH = resources.displayMetrics.heightPixels
                val popupW = (screenW - (32 * density).toInt()).coerceAtMost((340 * density).toInt())

                val pParams = WindowManager.LayoutParams(
                    popupW,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = ((screenW - popupW) / 2).coerceAtLeast(0)
                    val preferTop = (anchorRect.top - 190 * density).toInt()
                    val preferBelow = (item.bounds.bottom + 14 * density).toInt()
                    y = if (anchorRect.top > screenH * 0.45f) {
                        preferTop.coerceAtLeast((48 * density).toInt())
                    } else {
                        preferBelow.coerceAtMost((screenH - 220 * density).toInt().coerceAtLeast(48))
                    }
                }

                val popup = PeekPopupView(
                    context = this@OverlayService,
                    word = lookupWord,
                    reading = shownReading,
                    english = dict.english,
                    jlptLevel = jlpt,
                    isMastered = mastered,
                    onSpeak = { speakJapanese(it) },
                    onToggleMastered = { w, isLearned ->
                        serviceScope.launch(Dispatchers.IO) {
                            VocabDatabase.getInstance(this@OverlayService).setMastered(w, isLearned)
                            if (isLearned && OverlayPrefs.isHideMasteredEnabled(this@OverlayService)) {
                                withContext(Dispatchers.Main) {
                                    lastRenderedItems = lastRenderedItems.filterNot {
                                        it.baseWord == w || it.kanji == w
                                    }
                                    furiganaView?.setFuriganaItems(lastRenderedItems)
                                }
                            }
                        }
                    },
                    onSaveCustomReading = { w, newReading ->
                        serviceScope.launch(Dispatchers.IO) {
                            VocabDatabase.getInstance(this@OverlayService).saveCustomReading(w, newReading)
                            withContext(Dispatchers.Main) {
                                Toast.makeText(this@OverlayService, "Saved 「$w」 → $newReading", Toast.LENGTH_SHORT).show()
                                dismissPeekPopup()
                                setInspectMode(false)
                                triggerManualScan()
                            }
                        }
                    },
                    onRequestKeyboardFocus = { needFocus ->
                        val v = peekPopupView ?: return@PeekPopupView
                        val lp = peekPopupParams ?: return@PeekPopupView
                        if (needFocus) {
                            lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                        } else {
                            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        }
                        try { windowManager.updateViewLayout(v, lp) } catch (_: Exception) {}
                    },
                    onDragBy = { dx, dy ->
                        val v = peekPopupView ?: return@PeekPopupView
                        val lp = peekPopupParams ?: return@PeekPopupView
                        val maxX = (resources.displayMetrics.widthPixels - v.width).coerceAtLeast(0)
                        val maxY = (resources.displayMetrics.heightPixels - v.height).coerceAtLeast(0)
                        lp.x = (lp.x + dx).coerceIn(0, maxX)
                        lp.y = (lp.y + dy).coerceIn(0, maxY)
                        try { windowManager.updateViewLayout(v, lp) } catch (_: Exception) {}
                    },
                    onDismiss = {
                        dismissPeekPopup()
                        setInspectMode(false)
                    }
                )

                windowManager.addView(popup, pParams)
                peekPopupView = popup
                peekPopupParams = pParams
            }
        }
    }

    private fun dismissPeekPopup() {
        peekPopupView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        peekPopupView = null
        peekPopupParams = null
    }

    private fun openFocusZoneEditor() {
        closeFocusZoneEditor()
        val initial = OverlayPrefs.getFocusZoneFractions(this)
        val editor = ScanRegionOverlayView(
            context = this,
            initialFractions = initial,
            onSaved = { l, t, r, b ->
                OverlayPrefs.setFocusZoneFractions(this, l, t, r, b)
                OverlayPrefs.setFocusZoneEnabled(this, true)
                closeFocusZoneEditor()
                furiganaView?.updateSettings()
                lastRenderedItems = emptyList()
                lastPostRenderFingerprint = null
                Toast.makeText(this, "Focus Scan Zone saved!", Toast.LENGTH_SHORT).show()
                triggerManualScan()
            },
            onCancelled = { closeFocusZoneEditor() }
        )
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        windowManager.addView(editor, params)
        zoneEditorView = editor
    }

    private fun closeFocusZoneEditor() {
        zoneEditorView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        zoneEditorView = null
    }

    private fun setPausedForOwnUi(paused: Boolean) {
        pausedForOwnUi = paused
        val vis = if (paused) View.GONE else View.VISIBLE
        if (paused) {
            dismissPeekPopup()
            if (inspectModeEnabled) setInspectMode(false)
            eventDebounceJob?.cancel()
            furiganaView?.clearFurigana()
            lastRenderedItems = emptyList()
            lastTranslatedBlocks = emptyList()
            lastPostRenderFingerprint = null
            captureManager?.resetEventFingerprint()
        } else {
            lastPostRenderFingerprint = null
            captureManager?.resetEventFingerprint()
            if (autoScanEnabled && isDeviceAwakeAndUnlocked()) {
                serviceScope.launch {
                    delay(260)
                    if (!pausedForOwnUi && isDeviceAwakeAndUnlocked() && autoScanEnabled && !inspectModeEnabled) {
                        performScan(isAuto = true)
                    }
                }
            }
        }
        furiganaView?.visibility = vis
        bubbleView?.visibility = vis
    }

    private fun triggerManualScan() {
        serviceScope.launch { performScan(isAuto = false) }
    }

    private fun toggleAutoScan() {
        autoScanEnabled = !autoScanEnabled
        bubbleView?.setAutoState(autoScanEnabled)
        applyAutoScanMode()
    }

    private fun toggleEnglishMode() {
        englishModeEnabled = !englishModeEnabled
        OverlayPrefs.setEnglishOverlayMode(this, englishModeEnabled)
        bubbleView?.setEnglishModeState(englishModeEnabled)
        if (englishModeEnabled && inspectModeEnabled) {
            setInspectMode(false)
        }
        furiganaView?.clearFurigana()
        lastRenderedItems = emptyList()
        lastTranslatedBlocks = emptyList()
        lastPostRenderFingerprint = null

        if (englishModeEnabled) {
            serviceScope.launch {
                val ready = EnglishTranslator.checkModelStatus()
                if (!ready) {
                    Toast.makeText(
                        this@OverlayService,
                        "Downloading offline English model (~30 MB) once...",
                        Toast.LENGTH_LONG
                    ).show()
                    val ok = EnglishTranslator.ensureModelDownloaded()
                    if (ok && englishModeEnabled) {
                        Toast.makeText(
                            this@OverlayService,
                            "Offline English model ready!",
                            Toast.LENGTH_SHORT
                        ).show()
                        performScan(isAuto = false)
                    } else if (!ok) {
                        Toast.makeText(
                            this@OverlayService,
                            "Could not download offline English model (check internet)",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } else {
                    performScan(isAuto = false)
                }
            }
        } else {
            Toast.makeText(this, "Switched back to Furigana mode", Toast.LENGTH_SHORT).show()
            triggerManualScan()
        }
    }

    private fun applyAutoScanMode() {
        autoScanJob?.cancel()
        autoScanJob = null
        eventDebounceJob?.cancel()
        eventDebounceJob = null
        firstPendingChangeMs = 0L
        captureManager?.setEventDrivenListener(false, null)
        FuriLensAccessibilityService.onWindowEventCallback = null

        if (!autoScanEnabled) return

        lastPostRenderFingerprint = null
        captureManager?.resetEventFingerprint()

        if (useAccessibilityCapture) {
            // Accessibility mode:
            // 1. Instant trigger on Android window/UI events (lyrics, manga, menus)
            FuriLensAccessibilityService.onWindowEventCallback = { pkg ->
                if (pkg != packageName) {
                    serviceScope.launch { onScreenChangeEvent() }
                }
            }
            // 2. Lightweight adaptive diff loop for Unity games like Gakumas (which render inside
            //    a single SurfaceView without Android View accessibility events). Automatically pauses
            //    with zero screenshots whenever the phone is locked!
            val intervalMs = if (OverlayPrefs.isEventDrivenAutoScan(this)) {
                700L
            } else {
                OverlayPrefs.getAutoIntervalMs(this).coerceAtLeast(450L)
            }
            autoScanJob = serviceScope.launch {
                while (isActive && autoScanEnabled) {
                    performAutoTick()
                    delay(intervalMs)
                }
            }
        } else if (OverlayPrefs.isEventDrivenAutoScan(this)) {
            captureManager?.setEventDrivenListener(true) {
                serviceScope.launch { onScreenChangeEvent() }
            }
            serviceScope.launch { performScan(isAuto = true) }
        } else {
            autoScanJob = serviceScope.launch {
                while (isActive && autoScanEnabled) {
                    performAutoTick()
                    delay(OverlayPrefs.getAutoIntervalMs(this@OverlayService))
                }
            }
        }
    }

    private fun onScreenChangeEvent() {
        if (!autoScanEnabled || pausedForOwnUi || !isDeviceAwakeAndUnlocked() || inspectModeEnabled || zoneEditorView != null) return
        if (SystemClock.uptimeMillis() < ignoreScreenEventsUntilMs) return
        val allowed = isCurrentAppAllowedForAutoScan()
        syncAppFilterVisualState(allowed)
        if (!allowed) return
        val now = SystemClock.uptimeMillis()
        if (firstPendingChangeMs == 0L) firstPendingChangeMs = now

        val elapsedSinceFirst = now - firstPendingChangeMs
        val debounceMs = if (elapsedSinceFirst >= 600L) 20L else 180L

        eventDebounceJob?.cancel()
        eventDebounceJob = serviceScope.launch {
            delay(debounceMs)
            firstPendingChangeMs = 0L
            performScan(isAuto = true)
        }
    }

    private suspend fun performAutoTick() {
        if (pausedForOwnUi || !isDeviceAwakeAndUnlocked() || inspectModeEnabled || zoneEditorView != null) return
        val allowed = isCurrentAppAllowedForAutoScan()
        syncAppFilterVisualState(allowed)
        if (!allowed) return
        if (!hasActiveCaptureBackend() || scanMutex.isLocked) return

        val peekFrame = captureFrameFromActiveBackend() ?: return
        val peekFp = withContext(Dispatchers.Default) {
            ScreenCaptureManager.computeFingerprint(peekFrame.bitmap)
        }

        if (!ScreenCaptureManager.hasSignificantChange(lastPostRenderFingerprint, peekFp)) {
            peekFrame.bitmap.recycle()
            return
        }

        // In Accessibility Furigana mode we can reuse peekFrame directly via excludeRects.
        // In EN Cover mode, our opaque cards cover the Japanese text underneath, so we must
        // briefly hide furiganaView in performScan() to capture the unobstructed game frame!
        if (useAccessibilityCapture && !englishModeEnabled) {
            performScanWithExistingFrame(peekFrame, isAuto = true)
        } else {
            peekFrame.bitmap.recycle()
            delay(50)
            performScan(isAuto = true)
        }
    }

    private suspend fun performScan(isAuto: Boolean) {
        if (pausedForOwnUi || !isDeviceAwakeAndUnlocked() || inspectModeEnabled || zoneEditorView != null) return
        if (isAuto) {
            val allowed = isCurrentAppAllowedForAutoScan()
            syncAppFilterVisualState(allowed)
            if (!allowed) return
        }
        if (!hasActiveCaptureBackend()) {
            if (!isAuto) {
                Toast.makeText(this, "Screen capture paused — restart overlay in FuriLens", Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (!scanMutex.tryLock()) return
        try {
            bubbleView?.setScanningState(true)

            val hideForCleanCapture = !isAuto || englishModeEnabled
            val excludeRects = if (!hideForCleanCapture) {
                furiganaView?.getRenderedPillRects() ?: emptyList()
            } else {
                captureManager?.setSuppressEvents(true)
                ignoreScreenEventsUntilMs = SystemClock.uptimeMillis() + 450L
                furiganaView?.visibility = View.INVISIBLE
                delay(75)
                emptyList()
            }

            val captured = captureFrameFromActiveBackend()
            if (hideForCleanCapture && !pausedForOwnUi) {
                furiganaView?.visibility = View.VISIBLE
            }

            if (captured != null) {
                processCapturedFrame(captured, excludeRects, isAuto)
            } else if (!isAuto) {
                Toast.makeText(this, "Could not capture screen — try tapping あ again", Toast.LENGTH_SHORT).show()
            }
        } finally {
            captureManager?.setSuppressEvents(inspectModeEnabled)
            if (!pausedForOwnUi) {
                furiganaView?.visibility = View.VISIBLE
            }
            bubbleView?.setScanningState(false)
            scanMutex.unlock()
        }
    }

    private suspend fun performScanWithExistingFrame(frame: CapturedFrame, isAuto: Boolean) {
        if (!scanMutex.tryLock()) {
            frame.bitmap.recycle()
            return
        }
        try {
            bubbleView?.setScanningState(true)
            val excludeRects = furiganaView?.getRenderedPillRects() ?: emptyList()
            processCapturedFrame(frame, excludeRects, isAuto)
        } finally {
            bubbleView?.setScanningState(false)
            scanMutex.unlock()
        }
    }

    private suspend fun processCapturedFrame(
        captured: CapturedFrame,
        excludeRects: List<RectF>,
        isAuto: Boolean
    ) {
        val useZone = OverlayPrefs.isFocusZoneEnabled(this@OverlayService)
        val zone = OverlayPrefs.getFocusZoneFractions(this@OverlayService)
        val colorBoost = OverlayPrefs.isColorHeaderBoostEnabled(this@OverlayService)

        // Compute pre-overlay fingerprint before recycling captured bitmap (used in Accessibility mode)
        val preFp = if (useAccessibilityCapture) {
            withContext(Dispatchers.Default) {
                ScreenCaptureManager.computeFingerprint(captured.bitmap)
            }
        } else null

        val scanResult = try {
            val prepared = withContext(Dispatchers.Default) {
                ImageEnhancer.prepareForOcr(
                    frame = captured,
                    useFocusZone = useZone,
                    zoneLeftFrac = zone[0],
                    zoneTopFrac = zone[1],
                    zoneRightFrac = zone[2],
                    zoneBottomFrac = zone[3],
                    boostColoredHeaders = colorBoost
                )
            }
            try {
                FuriganaEngine.analyzeBitmap(
                    bitmap = prepared.bitmap,
                    scaleX = prepared.scaleX,
                    scaleY = prepared.scaleY,
                    excludeRects = excludeRects,
                    offsetX = prepared.offsetX,
                    offsetY = prepared.offsetY
                )
            } finally {
                if (prepared.ownsBitmap) prepared.bitmap.recycle()
            }
        } catch (_: Exception) {
            null
        } finally {
            captured.bitmap.recycle()
        } ?: return

        val shouldUpdateOverlay: Boolean
        if (englishModeEnabled) {
            val translated = scanResult.textBlocks.mapNotNull { region ->
                val en = EnglishTranslator.translateToEnglish(region.text)
                if (en.isBlank()) null else TranslatedBlock(region.text, en, region.bounds)
            }
            shouldUpdateOverlay = !isAuto || !isSameTranslatedScene(lastTranslatedBlocks, translated)
            if (shouldUpdateOverlay) {
                captureManager?.setSuppressEvents(true)
                lastRenderedItems = emptyList()
                lastTranslatedBlocks = translated
                furiganaView?.setTranslatedBlocks(translated)
            }
        } else {
            val hideMastered = OverlayPrefs.isHideMasteredEnabled(this@OverlayService)
            val displayItems = if (hideMastered) {
                scanResult.furiganaItems.filterNot { item ->
                    VocabDatabase.isWordMasteredCached(item.baseWord) ||
                        VocabDatabase.isWordMasteredCached(item.kanji)
                }
            } else {
                scanResult.furiganaItems
            }

            shouldUpdateOverlay = !isAuto || !isSameKanjiScene(lastRenderedItems, displayItems)
            if (shouldUpdateOverlay) {
                captureManager?.setSuppressEvents(true)
                lastTranslatedBlocks = emptyList()
                lastRenderedItems = displayItems
                furiganaView?.setFuriganaItems(displayItems)
            }
        }

        if (OverlayPrefs.isSaveVocabEnabled(this@OverlayService)) {
            recordNewWordsAsync(scanResult.detectedWords)
        }

        if (autoScanEnabled || isAuto) {
            if (useAccessibilityCapture) {
                // Save fingerprint after overlay visibility/content settles so EN cards don't
                // trigger an endless rescan loop on static game screens.
                if (shouldUpdateOverlay || englishModeEnabled) {
                    ignoreScreenEventsUntilMs = SystemClock.uptimeMillis() + 350L
                    delay(110)
                    val postFrame = captureFrameFromActiveBackend()
                    if (postFrame != null) {
                        lastPostRenderFingerprint = withContext(Dispatchers.Default) {
                            try { ScreenCaptureManager.computeFingerprint(postFrame.bitmap) } finally { postFrame.bitmap.recycle() }
                        }
                    } else if (preFp != null) {
                        lastPostRenderFingerprint = preFp
                    }
                } else if (preFp != null) {
                    lastPostRenderFingerprint = preFp
                }
            } else {
                if (englishModeEnabled) {
                    ignoreScreenEventsUntilMs = SystemClock.uptimeMillis() + 350L
                }
                delay(if (shouldUpdateOverlay) 90 else 10)
                val postFrame = captureManager?.captureLatestFrame()
                if (postFrame != null) {
                    lastPostRenderFingerprint = withContext(Dispatchers.Default) {
                        try { ScreenCaptureManager.computeFingerprint(postFrame.bitmap) } finally { postFrame.bitmap.recycle() }
                    }
                }
                captureManager?.setSuppressEvents(false)
            }
        }
    }

    private fun isSameTranslatedScene(
        prev: List<TranslatedBlock>,
        curr: List<TranslatedBlock>
    ): Boolean {
        if (prev.size != curr.size) return false
        if (prev.isEmpty()) return true
        val tolPx = 48f
        for (item in curr) {
            val matched = prev.any { p ->
                (p.originalText == item.originalText || p.translatedText == item.translatedText) &&
                    abs(p.bounds.centerX() - item.bounds.centerX()) <= tolPx &&
                    abs(p.bounds.centerY() - item.bounds.centerY()) <= tolPx
            }
            if (!matched) return false
        }
        return true
    }

    private fun isSameKanjiScene(prev: List<FuriganaItem>, curr: List<FuriganaItem>): Boolean {
        if (prev.size != curr.size) return false
        if (prev.isEmpty()) return true
        val tolPx = 36f
        for (item in curr) {
            val matched = prev.any { p ->
                p.kanji == item.kanji &&
                    p.reading == item.reading &&
                    kotlin.math.abs(p.bounds.centerX() - item.bounds.centerX()) <= tolPx &&
                    kotlin.math.abs(p.bounds.centerY() - item.bounds.centerY()) <= tolPx
            }
            if (!matched) return false
        }
        return true
    }

    private fun recordNewWordsAsync(detectedWords: List<DetectedWord>) {
        val currentSet = detectedWords.mapTo(HashSet()) { it.baseForm }
        val newlyAppeared = detectedWords.filter { it.baseForm !in lastScreenWords }
        lastScreenWords = currentSet
        if (newlyAppeared.isEmpty()) return

        serviceScope.launch(Dispatchers.IO) {
            try {
                OfflineDictionary.ensureLoaded(this@OverlayService)
                val batch = newlyAppeared.mapNotNull { w ->
                    // Filter out 1-character mid-animation OCR noise (like stray 呼, 警, 未)
                    // unless it is a real standalone JMdict/JMnedict word (like 桜, 光, 銀)
                    if (w.baseForm.length == 1 && !OfflineDictionary.isKnownWordOrName(w.baseForm)) {
                        return@mapNotNull null
                    }
                    val dict = OfflineDictionary.lookup(w.baseForm, w.surface, w.surfaceReading)
                    val customR = VocabDatabase.getCachedCustomReading(w.baseForm)
                    val reading = customR ?: dict.reading.ifBlank { w.surfaceReading }
                    Triple(w.baseForm, reading, dict.english)
                }
                if (batch.isNotEmpty()) {
                    VocabDatabase.getInstance(this@OverlayService).recordBatch(batch)
                }
            } catch (_: Exception) {}
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(persistent: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val scanIntent = PendingIntent.getService(
            this, 1, Intent(this, OverlayService::class.java).setAction(ACTION_SCAN_NOW), PendingIntent.FLAG_IMMUTABLE
        )
        val autoIntent = PendingIntent.getService(
            this, 2, Intent(this, OverlayService::class.java).setAction(ACTION_TOGGLE_AUTO), PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 3, Intent(this, OverlayService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (persistent) "FuriLens (Persistent Mode)" else getString(R.string.notification_title)
        val text = if (persistent) {
            "Survives screen lock & rotation. Tap あ to scan or PEEK for meaning."
        } else {
            getString(R.string.notification_text)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.action_scan), scanIntent)
            .addAction(0, getString(R.string.action_toggle_auto), autoIntent)
            .addAction(0, getString(R.string.action_stop), stopIntent)
            .build()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        dismissPeekPopup()
        hideDismissTarget()
        closeFocusZoneEditor()
        furiganaView?.clearFurigana()
        lastRenderedItems = emptyList()
        lastTranslatedBlocks = emptyList()
        lastPostRenderFingerprint = null
        captureManager?.ensureDisplayReady()

        val params = bubbleParams
        val view = bubbleView
        if (params != null && view != null) {
            val maxX = (resources.displayMetrics.widthPixels - view.width).coerceAtLeast(0)
            val maxY = (resources.displayMetrics.heightPixels - view.height).coerceAtLeast(0)
            params.x = params.x.coerceIn(0, maxX)
            params.y = params.y.coerceIn(0, maxY)
            try { windowManager.updateViewLayout(view, params) } catch (_: Exception) {}
        }

        // After rotating into landscape/portrait (e.g. Gakumas live view), trigger a fresh scan
        if (autoScanEnabled && !pausedForOwnUi && isDeviceAwakeAndUnlocked() && hasActiveCaptureBackend()) {
            serviceScope.launch {
                delay(450)
                if (autoScanEnabled && !pausedForOwnUi && isDeviceAwakeAndUnlocked()) {
                    performScan(isAuto = true)
                }
            }
        }
    }

    override fun onDestroy() {
        isRunning = false
        activeInstance = null
        autoScanEnabled = false
        inspectModeEnabled = false
        pausedForOwnUi = false
        useAccessibilityCapture = false
        autoScanJob?.cancel()
        eventDebounceJob?.cancel()
        captureManager?.setEventDrivenListener(false, null)
        FuriLensAccessibilityService.onWindowEventCallback = null
        serviceScope.cancel()

        if (screenReceiverRegistered) {
            try { unregisterReceiver(screenStateReceiver) } catch (_: Exception) {}
            screenReceiverRegistered = false
        }

        dismissPeekPopup()
        hideDismissTarget()
        closeFocusZoneEditor()
        furiganaView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        bubbleView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        furiganaView = null
        bubbleView = null

        tts?.stop()
        tts?.shutdown()
        tts = null

        captureManager?.release()
        captureManager = null
        onStateChangedListener?.invoke()
        super.onDestroy()
    }
}
