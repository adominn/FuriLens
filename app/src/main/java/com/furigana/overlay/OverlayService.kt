package com.furigana.overlay

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.RectF
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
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
 * 1. Crash-proof MediaProjection screen capture (single VirtualDisplay + resize)
 * 2. Full-screen touch-through furigana overlay + Tap-to-Peek inspect mode
 * 3. Draggable floating control bubble (あ Scan, AUTO, PEEK)
 * 4. Optional Focus Scan Zone editor + Colored-Header Contrast Boost
 * 5. In-game Peek Meaning & Custom Reading Override popup with Japanese TTS
 */
class OverlayService : Service() {

    companion object {
        const val ACTION_START = "com.furigana.overlay.ACTION_START"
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

        fun isHealthy(): Boolean {
            val inst = activeInstance ?: return false
            return isRunning && inst.captureManager?.isAlive == true && inst.bubbleView != null
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val scanMutex = Mutex()

    private lateinit var windowManager: WindowManager
    private var captureManager: ScreenCaptureManager? = null
    private var furiganaView: FuriganaOverlayView? = null
    private var furiganaParams: WindowManager.LayoutParams? = null
    private var bubbleView: FloatingBubbleView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var peekPopupView: PeekPopupView? = null
    private var peekPopupParams: WindowManager.LayoutParams? = null
    private var zoneEditorView: ScanRegionOverlayView? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var autoScanEnabled = false
    private var inspectModeEnabled = false
    private var pausedForOwnUi = false
    private var autoScanJob: Job? = null
    private var eventDebounceJob: Job? = null
    private var firstPendingChangeMs = 0L
    private var lastPostRenderFingerprint: ByteArray? = null
    private var lastScreenWords: Set<String> = emptySet()
    private var lastRenderedItems: List<FuriganaItem> = emptyList()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        initJapaneseTts()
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
            if (captureManager?.isAlive != true) stopSelf()
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SCAN_NOW -> {
                if (captureManager?.isAlive != true) { stopSelf(); return START_NOT_STICKY }
                if (pausedForOwnUi) setPausedForOwnUi(false)
                if (inspectModeEnabled) setInspectMode(false)
                triggerManualScan()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_AUTO -> {
                if (captureManager?.isAlive != true) { stopSelf(); return START_NOT_STICKY }
                if (pausedForOwnUi) setPausedForOwnUi(false)
                toggleAutoScan()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_SETTINGS -> {
                if (captureManager?.isAlive != true) { stopSelf(); return START_NOT_STICKY }
                furiganaView?.updateSettings()
                if (autoScanEnabled) applyAutoScanMode()
                return START_NOT_STICKY
            }
            ACTION_SET_PAUSED -> {
                if (captureManager?.isAlive != true) { stopSelf(); return START_NOT_STICKY }
                val paused = intent.getBooleanExtra(EXTRA_PAUSED, false)
                setPausedForOwnUi(paused)
                return START_NOT_STICKY
            }
            ACTION_EDIT_FOCUS_ZONE -> {
                if (captureManager?.isAlive != true) {
                    Toast.makeText(this, "Start the overlay first to adjust the Focus Zone", Toast.LENGTH_SHORT).show()
                    return START_NOT_STICKY
                }
                if (pausedForOwnUi) setPausedForOwnUi(false)
                openFocusZoneEditor()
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

                captureManager?.release()
                captureManager = ScreenCaptureManager(this, projection) {
                    serviceScope.launch { stopSelf() }
                }
                if (captureManager?.isAlive != true) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                pausedForOwnUi = false
                setupOverlayViews()
                furiganaView?.visibility = View.VISIBLE
                bubbleView?.visibility = View.VISIBLE
                activeInstance = this
                isRunning = true

                // Warm up offline engines & custom readings cache off main thread
                serviceScope.launch { try { FuriganaEngine.warmUp() } catch (_: Exception) {} }
                serviceScope.launch {
                    try {
                        OfflineDictionary.ensureLoaded(this@OverlayService)
                        withContext(Dispatchers.IO) {
                            VocabDatabase.getInstance(this@OverlayService).loadCustomReadingsIntoCache()
                        }
                    } catch (_: Exception) {}
                }

                if (OverlayPrefs.isAutoStartEnabled(this) && !autoScanEnabled) {
                    toggleAutoScan()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundWithProjectionType() {
        val notification = buildNotification()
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

    private fun setupOverlayViews() {
        if (furiganaView != null) return

        // 1. Full-screen transparent furigana canvas (touch-through except in Peek Mode)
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

        // 2. Draggable floating control bubble (あ + AUTO + PEEK)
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
                lastPostRenderFingerprint = null
                Toast.makeText(this, "Furigana cleared", Toast.LENGTH_SHORT).show()
            },
            onAutoToggled = { toggleAutoScan() },
            onPeekToggled = { setInspectMode(!inspectModeEnabled) },
            onDragBy = { dx, dy ->
                val params = bubbleParams ?: return@FloatingBubbleView
                val view = bubbleView ?: return@FloatingBubbleView
                val maxX = (resources.displayMetrics.widthPixels - view.width).coerceAtLeast(0)
                val maxY = (resources.displayMetrics.heightPixels - view.height).coerceAtLeast(0)
                params.x = (params.x + dx).coerceIn(0, maxX)
                params.y = (params.y + dy).coerceIn(0, maxY)
                try { windowManager.updateViewLayout(view, params) } catch (_: Exception) {}
            }
        )
        windowManager.addView(bView, bParams)
        bubbleView = bView
        bubbleParams = bParams
    }

    private fun setInspectMode(enabled: Boolean) {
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
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    // Place card neatly above or below tapped kanji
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
                        }
                    },
                    onSaveCustomReading = { w, newReading ->
                        serviceScope.launch(Dispatchers.IO) {
                            VocabDatabase.getInstance(this@OverlayService).saveCustomReading(w, newReading)
                            withContext(Dispatchers.Main) {
                                Toast.makeText(
                                    this@OverlayService,
                                    "Saved 「$w」 → $newReading",
                                    Toast.LENGTH_SHORT
                                ).show()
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
        peekPopupView?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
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
            onCancelled = {
                closeFocusZoneEditor()
            }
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
        zoneEditorView?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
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
            lastPostRenderFingerprint = null
            captureManager?.resetEventFingerprint()
        } else {
            lastPostRenderFingerprint = null
            captureManager?.resetEventFingerprint()
            if (autoScanEnabled) {
                serviceScope.launch {
                    delay(260)
                    if (!pausedForOwnUi && autoScanEnabled && !inspectModeEnabled) {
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

    private fun applyAutoScanMode() {
        autoScanJob?.cancel()
        autoScanJob = null
        eventDebounceJob?.cancel()
        eventDebounceJob = null
        firstPendingChangeMs = 0L
        captureManager?.setEventDrivenListener(false, null)

        if (!autoScanEnabled) return

        lastPostRenderFingerprint = null
        captureManager?.resetEventFingerprint()

        if (OverlayPrefs.isEventDrivenAutoScan(this)) {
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
        if (!autoScanEnabled || pausedForOwnUi || inspectModeEnabled || zoneEditorView != null) return
        val now = SystemClock.uptimeMillis()
        if (firstPendingChangeMs == 0L) firstPendingChangeMs = now

        val elapsedSinceFirst = now - firstPendingChangeMs
        val debounceMs = if (elapsedSinceFirst >= 600L) 20L else 170L

        eventDebounceJob?.cancel()
        eventDebounceJob = serviceScope.launch {
            delay(debounceMs)
            firstPendingChangeMs = 0L
            performScan(isAuto = true)
        }
    }

    private suspend fun performAutoTick() {
        if (pausedForOwnUi || inspectModeEnabled || zoneEditorView != null) return
        val manager = captureManager ?: return
        if (scanMutex.isLocked) return

        val peekFrame = manager.captureLatestFrame() ?: return
        val peekFp = withContext(Dispatchers.Default) {
            try {
                ScreenCaptureManager.computeFingerprint(peekFrame.bitmap)
            } finally {
                peekFrame.bitmap.recycle()
            }
        }

        if (!ScreenCaptureManager.hasSignificantChange(lastPostRenderFingerprint, peekFp)) {
            return
        }

        delay(50)
        performScan(isAuto = true)
    }

    private suspend fun performScan(isAuto: Boolean) {
        if (pausedForOwnUi || inspectModeEnabled || zoneEditorView != null) return
        val manager = captureManager ?: return
        if (!scanMutex.tryLock()) return
        try {
            bubbleView?.setScanningState(true)

            val excludeRects = if (isAuto) {
                furiganaView?.getRenderedPillRects() ?: emptyList()
            } else {
                furiganaView?.visibility = View.INVISIBLE
                delay(90)
                emptyList()
            }

            val captured = manager.captureLatestFrame()
            if (!isAuto && !pausedForOwnUi) {
                furiganaView?.visibility = View.VISIBLE
            }

            if (captured != null) {
                val useZone = OverlayPrefs.isFocusZoneEnabled(this@OverlayService)
                val zone = OverlayPrefs.getFocusZoneFractions(this@OverlayService)
                val colorBoost = OverlayPrefs.isColorHeaderBoostEnabled(this@OverlayService)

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
                    ScanResult(emptyList(), emptyList())
                } finally {
                    captured.bitmap.recycle()
                }

                val shouldUpdateOverlay = !isAuto || !isSameKanjiScene(lastRenderedItems, scanResult.furiganaItems)
                if (shouldUpdateOverlay) {
                    manager.setSuppressEvents(true)
                    lastRenderedItems = scanResult.furiganaItems
                    furiganaView?.setFuriganaItems(scanResult.furiganaItems)
                }

                if (OverlayPrefs.isSaveVocabEnabled(this@OverlayService)) {
                    recordNewWordsAsync(scanResult.detectedWords)
                }

                if (autoScanEnabled || isAuto) {
                    delay(if (shouldUpdateOverlay) 90 else 10)
                    val postFrame = manager.captureLatestFrame()
                    if (postFrame != null) {
                        lastPostRenderFingerprint = withContext(Dispatchers.Default) {
                            try {
                                ScreenCaptureManager.computeFingerprint(postFrame.bitmap)
                            } finally {
                                postFrame.bitmap.recycle()
                            }
                        }
                    }
                    manager.setSuppressEvents(false)
                }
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
                val batch = newlyAppeared.map { w ->
                    val dict = OfflineDictionary.lookup(w.baseForm, w.surface, w.surfaceReading)
                    val customR = VocabDatabase.getCachedCustomReading(w.baseForm)
                    val reading = customR ?: dict.reading.ifBlank { w.surfaceReading }
                    Triple(w.baseForm, reading, dict.english)
                }
                VocabDatabase.getInstance(this@OverlayService).recordBatch(batch)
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

    private fun buildNotification(): Notification {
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

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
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
        closeFocusZoneEditor()
        furiganaView?.clearFurigana()
        lastRenderedItems = emptyList()
        lastPostRenderFingerprint = null
        captureManager?.ensureDisplayReady()

        val params = bubbleParams ?: return
        val view = bubbleView ?: return
        val maxX = (resources.displayMetrics.widthPixels - view.width).coerceAtLeast(0)
        val maxY = (resources.displayMetrics.heightPixels - view.height).coerceAtLeast(0)
        params.x = params.x.coerceIn(0, maxX)
        params.y = params.y.coerceIn(0, maxY)
        try { windowManager.updateViewLayout(view, params) } catch (_: Exception) {}
    }

    override fun onDestroy() {
        isRunning = false
        activeInstance = null
        autoScanEnabled = false
        inspectModeEnabled = false
        pausedForOwnUi = false
        autoScanJob?.cancel()
        eventDebounceJob?.cancel()
        captureManager?.setEventDrivenListener(false, null)
        serviceScope.cancel()

        dismissPeekPopup()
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
        super.onDestroy()
    }
}
