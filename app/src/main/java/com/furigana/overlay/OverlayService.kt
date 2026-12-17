package com.furigana.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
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
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import kotlin.math.abs
import androidx.core.animation.doOnEnd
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
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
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
    private var furiganaWindowManager: WindowManager? = null
    private var bubbleView: FloatingBubbleView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var peekPopupView: PeekPopupView? = null
    private var peekPopupParams: WindowManager.LayoutParams? = null
    private var sessionFolderPopupView: SessionFolderPopupView? = null
    private var peekTouchView: View? = null
    private var peekTouchParams: WindowManager.LayoutParams? = null
    private var dismissTargetView: DismissTargetView? = null
    private var zoneEditorView: ScanRegionOverlayView? = null

    @Volatile
    private var activeFolderId: Long? = null
    @Volatile
    private var activeFolderName: String? = null
    private val activeFolderWords: MutableSet<String> = Collections.synchronizedSet(HashSet())

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var autoScanEnabled = false
    private var inspectModeEnabled = false
    private var englishModeEnabled = false
    private var pausedForOwnUi = false
    private var autoScanJob: Job? = null
    private var eventDebounceJob: Job? = null
    private var pendingRescanJob: Job? = null
    private var emptyEnRecheckJob: Job? = null
    private var firstPendingChangeMs = 0L
    private var ignoreScreenEventsUntilMs = 0L
    private var screenChangeSeq = 0L
    private var pendingAutoRescan = false
    private var pendingCleanVerify = false
    private var lastPostRenderFingerprint: ByteArray? = null
    private var lastCleanFingerprint: ByteArray? = null
    private var lastScreenWords: Set<String> = emptySet()
    private var lastAllItems: List<FuriganaItem> = emptyList()
    private var lastRenderedItems: List<FuriganaItem> = emptyList()
    private var lastTranslatedBlocks: List<TranslatedBlock> = emptyList()
    private var lastEnScanCompletedMs = 0L
    private var enConsecutiveEmptyScans = 0
    private var bubbleAnchorCenterX = 0f
    private var bubbleAnchorCenterY = 0f
    private var bubbleDragging = false
    private var bubbleSnapAnimator: ValueAnimator? = null

    private fun getStatusBarHeightPx(): Int {
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) resources.getDimensionPixelSize(resId)
        else (34 * resources.displayMetrics.density).toInt()
    }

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
        if (!allowed && (lastRenderedItems.isNotEmpty() || lastAllItems.isNotEmpty() || lastTranslatedBlocks.isNotEmpty())) {
            furiganaView?.clearFurigana()
            lastAllItems = emptyList()
            lastRenderedItems = emptyList()
            lastTranslatedBlocks = emptyList()
            lastPostRenderFingerprint = null
            lastCleanFingerprint = null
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
                    pendingRescanJob?.cancel()
                    emptyEnRecheckJob?.cancel()
                    furiganaView?.clearFurigana()
                    lastAllItems = emptyList()
                    lastRenderedItems = emptyList()
                    lastTranslatedBlocks = emptyList()
                    lastPostRenderFingerprint = null
                    lastCleanFingerprint = null
                    screenChangeSeq++
                }
                Intent.ACTION_USER_PRESENT, Intent.ACTION_SCREEN_ON -> {
                    lastPostRenderFingerprint = null
                    lastCleanFingerprint = null
                    if (!pausedForOwnUi && isDeviceAwakeAndUnlocked()) {
                        furiganaView?.visibility = View.VISIBLE
                        bubbleView?.visibility = View.VISIBLE
                        if (autoScanEnabled && hasActiveCaptureBackend()) {
                            serviceScope.launch {
                                delay(450)
                                if (isDeviceAwakeAndUnlocked() && !pausedForOwnUi && autoScanEnabled && !inspectModeEnabled) {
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
                    lastAllItems = emptyList()
                    lastRenderedItems = emptyList()
                    lastTranslatedBlocks = emptyList()
                    lastPostRenderFingerprint = null
                    lastCleanFingerprint = null
                    screenChangeSeq++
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

                val startPaused = intent.getBooleanExtra(EXTRA_PAUSED, false)
                startForegroundWithSpecialUseType()
                captureManager?.release()
                captureManager = null
                useAccessibilityCapture = true
                finishServiceStartup()
                if (startPaused) {
                    setPausedForOwnUi(true)
                }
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

    @SuppressLint("ClickableViewAccessibility")
    private fun setupOverlayViews() {
        if (furiganaView != null) return

        val fView = FuriganaOverlayView(this).apply {
            onItemTapped = { item, anchor -> showPeekPopup(item, anchor) }
            onEmptySpaceTapped = {
                dismissPeekPopup()
            }
        }
        val a11yService = if (useAccessibilityCapture) FuriLensAccessibilityService.instance else null
        var overlayType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        var hostWm: WindowManager = windowManager
        if (a11yService != null) {
            val a11yWm = a11yService.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            if (a11yWm != null) {
                hostWm = a11yWm
                overlayType = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            }
        }

        val fParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = 1.0f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        try {
            hostWm.addView(fView, fParams)
            furiganaWindowManager = hostWm
        } catch (_: Exception) {
            fParams.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            windowManager.addView(fView, fParams)
            furiganaWindowManager = windowManager
        }
        furiganaView = fView
        furiganaParams = fParams

        // Dedicated full-screen Peek touch interceptor added BEFORE bubbleView so bubbleView
        // and PeekPopupView ALWAYS remain above it in Z-order. Becomes touchable synchronously
        // the instant Peek is enabled (0ms delay, zero accidental clicks leaking to the game).
        val pTouchParams = WindowManager.LayoutParams(
            0,
            0,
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
        val pTouchView = View(this).apply {
            visibility = View.GONE
            setOnTouchListener { _, event ->
                if (!inspectModeEnabled) return@setOnTouchListener false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> true
                    MotionEvent.ACTION_UP -> {
                        handlePeekScreenTap(event.rawX, event.rawY)
                        true
                    }
                    else -> true
                }
            }
        }
        try {
            windowManager.addView(pTouchView, pTouchParams)
            peekTouchView = pTouchView
            peekTouchParams = pTouchParams
        } catch (_: Exception) {}

        val density = resources.displayMetrics.density
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val statusBarPx = getStatusBarHeightPx()
        lateinit var bView: FloatingBubbleView
        lateinit var bParams: WindowManager.LayoutParams

        bView = FloatingBubbleView(
            context = this,
            onScanClicked = {
                triggerManualScan()
            },
            onClearLongPressed = {
                dismissPeekPopup()
                if (inspectModeEnabled) setInspectMode(false)
                furiganaView?.clearFurigana()
                lastAllItems = emptyList()
                lastRenderedItems = emptyList()
                lastTranslatedBlocks = emptyList()
                lastPostRenderFingerprint = null
                lastCleanFingerprint = null
                screenChangeSeq++
            },
            onAutoToggled = { toggleAutoScan() },
            onPeekToggled = { setInspectMode(!inspectModeEnabled) },
            onEnglishToggled = { toggleEnglishMode() },
            onFolderToggled = { handleFolderBubbleTap() },
            onOutsideScreenTapped = { onOutsideScreenTap() },
            onDragStart = {
                bubbleDragging = true
                bubbleSnapAnimator?.cancel()
                showDismissTarget()
            },
            onDragBy = { dx, dy, rawX, rawY ->
                val curScreenW = resources.displayMetrics.widthPixels
                val curScreenH = resources.displayMetrics.heightPixels
                bubbleAnchorCenterX += dx
                bubbleAnchorCenterY += dy
                val collapsed = bView.getCollapsedBounds(bubbleAnchorCenterX, bubbleAnchorCenterY, curScreenW, curScreenH)
                bubbleAnchorCenterX = collapsed.windowLeft + collapsed.centerLocalX
                bubbleAnchorCenterY = collapsed.windowTop + collapsed.centerLocalY
                bParams.width = collapsed.windowWidth
                bParams.height = collapsed.windowHeight
                bParams.x = collapsed.windowLeft
                bParams.y = collapsed.windowTop
                bView.setAnchorCenter(bubbleAnchorCenterX, bubbleAnchorCenterY, curScreenW, curScreenH)
                try { windowManager.updateViewLayout(bView, bParams) } catch (_: Exception) {}
                dismissTargetView?.setHighlighted(isInDismissDropZone(rawX, rawY))
            },
            onDragEnd = { rawX, rawY ->
                bubbleDragging = false
                val shouldClose = isInDismissDropZone(rawX, rawY)
                hideDismissTarget()
                if (shouldClose) {
                    updatePeekTouchInterceptor(false)
                    isRunning = false
                    activeInstance = null
                    onStateChangedListener?.invoke()
                    stopSelf()
                } else {
                    if (OverlayPrefs.isBubbleEdgeDockEnabled(this)) {
                        snapBubbleToNearestEdge()
                    }
                }
            },
            onRequestWindowRelayout = { winX, winY, winW, winH ->
                if (bubbleParams != null && bubbleView != null) {
                    bParams.x = winX
                    bParams.y = winY
                    bParams.width = winW
                    bParams.height = winH
                    try { windowManager.updateViewLayout(bView, bParams) } catch (_: Exception) {}
                }
            }
        )

        bView.setScreenMetrics(screenW, screenH, statusBarPx)
        bView.applyAppearancePrefs(
            bottomAction = OverlayPrefs.getBubbleBottomAction(this),
            showAuto = OverlayPrefs.isShowAutoBadge(this),
            showPeek = OverlayPrefs.isShowPeekBadge(this),
            showEnglish = OverlayPrefs.isShowEnglishBadge(this),
            scale = OverlayPrefs.getBubbleScale(this),
            showFolder = OverlayPrefs.isShowFolderBadge(this)
        )
        val rawInitX = (screenW - 36f * density).coerceAtLeast(24f * density)
        val rawInitY = screenH * 0.42f
        val initBounds = bView.getCollapsedBounds(rawInitX, rawInitY, screenW, screenH)
        bubbleAnchorCenterX = initBounds.windowLeft + initBounds.centerLocalX
        bubbleAnchorCenterY = initBounds.windowTop + initBounds.centerLocalY

        bParams = WindowManager.LayoutParams(
            initBounds.windowWidth,
            initBounds.windowHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initBounds.windowLeft
            y = initBounds.windowTop
        }

        bView.setAnchorCenter(bubbleAnchorCenterX, bubbleAnchorCenterY, screenW, screenH)
        windowManager.addView(bView, bParams)
        bubbleView = bView
        bubbleParams = bParams
    }

    private fun snapBubbleToNearestEdge() {
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val dockRight = bubbleAnchorCenterX >= screenW / 2f
        val pad = 8f * resources.displayMetrics.density
        val targetCollapsed = view.getCollapsedBounds(
            cx = if (dockRight) screenW - pad else pad,
            cy = bubbleAnchorCenterY,
            widthPx = screenW,
            heightPx = screenH
        )
        val targetCenterX = targetCollapsed.windowLeft + targetCollapsed.centerLocalX

        bubbleSnapAnimator?.cancel()
        val startCenterX = bubbleAnchorCenterX
        bubbleSnapAnimator = ValueAnimator.ofFloat(startCenterX, targetCenterX).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val cx = anim.animatedValue as Float
                val bounds = view.getCollapsedBounds(cx, bubbleAnchorCenterY, screenW, screenH)
                bubbleAnchorCenterX = bounds.windowLeft + bounds.centerLocalX
                bubbleAnchorCenterY = bounds.windowTop + bounds.centerLocalY
                params.width = bounds.windowWidth
                params.height = bounds.windowHeight
                params.x = bounds.windowLeft
                params.y = bounds.windowTop
                view.setAnchorCenter(bubbleAnchorCenterX, bubbleAnchorCenterY, screenW, screenH)
                try { windowManager.updateViewLayout(view, params) } catch (_: Exception) {}
            }
            doOnEnd {
                val bounds = view.getCollapsedBounds(targetCenterX, bubbleAnchorCenterY, screenW, screenH)
                bubbleAnchorCenterX = bounds.windowLeft + bounds.centerLocalX
                bubbleAnchorCenterY = bounds.windowTop + bounds.centerLocalY
                params.width = bounds.windowWidth
                params.height = bounds.windowHeight
                params.x = bounds.windowLeft
                params.y = bounds.windowTop
                view.setAnchorCenter(bubbleAnchorCenterX, bubbleAnchorCenterY, screenW, screenH)
                try { windowManager.updateViewLayout(view, params) } catch (_: Exception) {}
            }
            start()
        }
    }

    private fun applyBubblePrefsAndClamp() {
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val topInset = getStatusBarHeightPx()
        view.setScreenMetrics(screenW, screenH, topInset)
        view.applyAppearancePrefs(
            bottomAction = OverlayPrefs.getBubbleBottomAction(this),
            showAuto = OverlayPrefs.isShowAutoBadge(this),
            showPeek = OverlayPrefs.isShowPeekBadge(this),
            showEnglish = OverlayPrefs.isShowEnglishBadge(this),
            scale = OverlayPrefs.getBubbleScale(this),
            showFolder = OverlayPrefs.isShowFolderBadge(this)
        )
        val bounds = view.getCollapsedBounds(bubbleAnchorCenterX, bubbleAnchorCenterY, screenW, screenH)
        bubbleAnchorCenterX = bounds.windowLeft + bounds.centerLocalX
        bubbleAnchorCenterY = bounds.windowTop + bounds.centerLocalY
        if (OverlayPrefs.isBubbleEdgeDockEnabled(this)) {
            snapBubbleToNearestEdge()
        } else {
            view.collapseIfExpanded()
            params.width = bounds.windowWidth
            params.height = bounds.windowHeight
            params.x = bounds.windowLeft
            params.y = bounds.windowTop
            view.setAnchorCenter(bubbleAnchorCenterX, bubbleAnchorCenterY, screenW, screenH)
            try { windowManager.updateViewLayout(view, params) } catch (_: Exception) {}
        }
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

    private fun updatePeekTouchInterceptor(active: Boolean) {
        val view = peekTouchView ?: return
        val params = peekTouchParams ?: return
        val shouldIntercept = active && !pausedForOwnUi
        if (shouldIntercept) {
            params.width = WindowManager.LayoutParams.MATCH_PARENT
            params.height = WindowManager.LayoutParams.MATCH_PARENT
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            view.visibility = View.VISIBLE
        } else {
            params.width = 0
            params.height = 0
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            view.visibility = View.GONE
        }
        try { windowManager.updateViewLayout(view, params) } catch (_: Exception) {}
    }

    private fun handlePeekScreenTap(x: Float, y: Float) {
        if (!inspectModeEnabled) return
        val density = resources.displayMetrics.density

        // Tap the top "Peek · Tap kanji  ✕" pill to exit Peek mode in one tap
        val statusRect = furiganaView?.getPeekStatusPillRect()
        if (statusRect != null && PeekHitTester.isPointInRect(
                x, y,
                statusRect.left, statusRect.top, statusRect.right, statusRect.bottom,
                padPx = 10f * density
            )
        ) {
            setInspectMode(false)
            return
        }

        val placed = furiganaView?.getPlacedPairsSnapshot().orEmpty()
        val placedByItem = HashMap<FuriganaItem, RectF>(placed.size)
        for ((item, pillRect) in placed) {
            placedByItem[item] = pillRect
        }
        val sourceItems = if (lastAllItems.isNotEmpty()) lastAllItems else placed.map { it.first }
        val candidates = sourceItems.mapIndexed { idx, item ->
            val pill = placedByItem[item]
            PeekHitTester.Candidate(
                index = idx,
                kanjiLeft = item.bounds.left,
                kanjiTop = item.bounds.top,
                kanjiRight = item.bounds.right,
                kanjiBottom = item.bounds.bottom,
                pillLeft = pill?.left ?: Float.NaN,
                pillTop = pill?.top ?: Float.NaN,
                pillRight = pill?.right ?: Float.NaN,
                pillBottom = pill?.bottom ?: Float.NaN
            )
        }
        val hitIdx = PeekHitTester.findBestTargetIndex(x, y, candidates, slopPx = 16f * density)
        if (hitIdx != null) {
            val hitItem = sourceItems[hitIdx]
            val anchor = placedByItem[hitItem] ?: hitItem.bounds
            showPeekPopup(hitItem, anchor)
        } else if (peekPopupView != null) {
            dismissPeekPopup()
        }
    }

    private fun setInspectMode(enabled: Boolean) {
        if (enabled && englishModeEnabled) {
            Toast.makeText(this, "Tap EN to return to Furigana mode before using Peek", Toast.LENGTH_SHORT).show()
            return
        }
        if (enabled && lastRenderedItems.isEmpty() && lastAllItems.isEmpty()) {
            Toast.makeText(this, "Scan kanji first, then tap PEEK", Toast.LENGTH_SHORT).show()
            return
        }
        inspectModeEnabled = enabled
        bubbleView?.setPeekState(enabled)
        furiganaView?.setInspectMode(enabled)

        val fView = furiganaView
        if (enabled) {
            // Freeze all auto-scan triggers immediately so entering Peek NEVER triggers a rescan
            // or drops touches through to the game underneath.
            eventDebounceJob?.cancel()
            eventDebounceJob = null
            pendingRescanJob?.cancel()
            pendingRescanJob = null
            emptyEnRecheckJob?.cancel()
            emptyEnRecheckJob = null
            firstPendingChangeMs = 0L
            pendingAutoRescan = false
            pendingCleanVerify = false
            captureManager?.setSuppressEvents(true)
            updatePeekTouchInterceptor(true)
            if (fView != null && lastAllItems.isNotEmpty()) {
                fView.setFuriganaItems(lastAllItems)
            }
        } else {
            updatePeekTouchInterceptor(false)
            dismissPeekPopup()
            fView?.setFuriganaItems(lastRenderedItems)
            ignoreScreenEventsUntilMs = SystemClock.uptimeMillis() + 300L
            captureManager?.setSuppressEvents(sessionFolderPopupView != null)
        }
    }

    private fun showPeekPopup(item: FuriganaItem, anchorRect: RectF) {
        dismissPeekPopup()
        val lookupWord = item.baseWord.ifBlank { item.kanji }

        serviceScope.launch(Dispatchers.IO) {
            OfflineDictionary.ensureLoaded(this@OverlayService)
            val db = VocabDatabase.getInstance(this@OverlayService)
            val dict = OfflineDictionary.lookup(lookupWord, item.kanji, item.fullReading)
            val jlpt = OfflineDictionary.lookupJlptLevel(lookupWord)
            val mastered = db.isWordMastered(lookupWord)
            val shownReading = VocabDatabase.getCachedCustomReading(lookupWord)
                ?: item.fullReading.ifBlank { dict.reading }

            val isSingleKanji = lookupWord.length == 1 && FuriganaAligner.isKanji(lookupWord[0])
            val singleReadings = if (isSingleKanji) OfflineDictionary.lookupKanjiReadings(lookupWord) else null
            val altWordReadings = if (!isSingleKanji) {
                OfflineDictionary.lookupAlternateWordReadings(lookupWord, shownReading)
            } else {
                emptyList()
            }

            val pages = mutableListOf(
                PeekEntryPage(
                    word = lookupWord,
                    reading = shownReading,
                    english = dict.english,
                    jlptLevel = jlpt,
                    isMastered = mastered,
                    isStandaloneKanji = false,
                    onReadings = singleReadings?.onReadings ?: emptyList(),
                    kunReadings = singleReadings?.kunReadings ?: emptyList(),
                    altWordReadings = altWordReadings
                )
            )

            val distinctKanji = lookupWord.filter { FuriganaAligner.isKanji(it) }.toList().distinct()
            if (distinctKanji.size >= 2) {
                for (ch in distinctKanji) {
                    val chStr = ch.toString()
                    val kEntry = OfflineDictionary.lookupKanjiEntry(chStr)
                    val chReadings = OfflineDictionary.lookupKanjiReadings(chStr)
                    val wEntry = if (kEntry == null) OfflineDictionary.lookupWordEntry(chStr) else null
                    val kReading = VocabDatabase.getCachedCustomReading(chStr)
                        ?: kEntry?.reading?.ifBlank { null }
                        ?: wEntry?.reading.orEmpty()
                    val kEnglish = kEntry?.english?.ifBlank { null }
                        ?: wEntry?.english.orEmpty()
                    val kJlpt = OfflineDictionary.lookupJlptLevel(chStr)
                    val kMastered = db.isWordMastered(chStr)
                    pages.add(
                        PeekEntryPage(
                            word = chStr,
                            reading = kReading,
                            english = kEnglish,
                            jlptLevel = kJlpt,
                            isMastered = kMastered,
                            isStandaloneKanji = true,
                            onReadings = chReadings?.onReadings ?: emptyList(),
                            kunReadings = chReadings?.kunReadings ?: emptyList()
                        )
                    )
                }
            }

            val dbEntry = db.getWordEntry(lookupWord)
            val minedSentence = item.sourceSentence.ifBlank { dbEntry?.exampleSentence.orEmpty() }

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
                    val preferTop = (anchorRect.top - 220 * density).toInt()
                    val preferBelow = (item.bounds.bottom + 14 * density).toInt()
                    y = if (anchorRect.top > screenH * 0.45f) {
                        preferTop.coerceAtLeast((48 * density).toInt())
                    } else {
                        preferBelow.coerceAtMost((screenH - 250 * density).toInt().coerceAtLeast(48))
                    }
                }

                val popup = PeekPopupView(
                    context = this@OverlayService,
                    pagesInput = pages,
                    sourceSentence = minedSentence,
                    onSpeak = { speakJapanese(it) },
                    onToggleMastered = { w, isLearned ->
                        serviceScope.launch(Dispatchers.IO) {
                            VocabDatabase.getInstance(this@OverlayService).setMastered(w, isLearned)
                            withContext(Dispatchers.Main) {
                                lastAllItems = lastAllItems.map { cur ->
                                    if (cur.baseWord == w || cur.kanji == w) cur.copy(isMastered = isLearned) else cur
                                }
                                val hideMasteredNow = OverlayPrefs.isHideMasteredEnabled(this@OverlayService)
                                lastRenderedItems = if (hideMasteredNow) {
                                    lastAllItems.filterNot { it.isMastered }
                                } else {
                                    lastAllItems
                                }
                                if (inspectModeEnabled) {
                                    furiganaView?.setFuriganaItems(lastAllItems)
                                } else {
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
                                triggerManualScan()
                            }
                        }
                    },
                    onExportAnki = { page, sent ->
                        serviceScope.launch(Dispatchers.IO) {
                            val res = AnkiDroidExporter.exportCard(
                                context = this@OverlayService,
                                word = page.word,
                                reading = page.reading,
                                english = page.english,
                                exampleSentence = sent,
                                jlptLevel = page.jlptLevel
                            )
                            withContext(Dispatchers.Main) {
                                val msg = when (res) {
                                    is AnkiExportResult.ExportedToAnki -> "Added 「${page.word}」 to AnkiDroid (${res.deckName})"
                                    is AnkiExportResult.CopiedTsvFallback -> res.message
                                }
                                Toast.makeText(this@OverlayService, msg, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onRequestBreakdown = { sentence, callback ->
                        serviceScope.launch(Dispatchers.Default) {
                            OfflineDictionary.ensureLoaded(this@OverlayService)
                            val tokens = KuromojiSentenceBreakdown.analyze(sentence)
                            withContext(Dispatchers.Main) {
                                callback(tokens)
                            }
                        }
                    },
                    onRequestAiExplain = { sentence, page, callback ->
                        val apiKey = OverlayPrefs.getGeminiApiKey(this@OverlayService)
                        serviceScope.launch(Dispatchers.IO) {
                            val res = AiGrammarClient.explainInContext(
                                sentence = sentence,
                                targetWord = page.word,
                                targetReading = page.reading,
                                apiKey = apiKey
                            )
                            withContext(Dispatchers.Main) {
                                callback(res)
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
        captureManager?.setSuppressEvents(inspectModeEnabled || sessionFolderPopupView != null)
    }

    private fun handleFolderBubbleTap() {
        if (activeFolderId != null) {
            stopSessionRecording()
            return
        }
        if (sessionFolderPopupView != null) {
            dismissSessionFolderPopup()
            return
        }
        if (!OverlayPrefs.isAskFolderNameOnRecord(this)) {
            val defaultName = buildDefaultSessionFolderName()
            serviceScope.launch {
                val created = withContext(Dispatchers.IO) {
                    VocabDatabase.getInstance(this@OverlayService).createFolder(defaultName)
                }
                startSessionRecording(created)
            }
            return
        }
        showSessionFolderPopup()
    }

    private fun buildDefaultSessionFolderName(): String {
        val stamp = SimpleDateFormat("MMM d HH:mm", Locale.US).format(Date())
        val pkg = FuriLensAccessibilityService.currentForegroundPackage
        val appLabel = if (!pkg.isNullOrBlank() && pkg != packageName && pkg != "com.android.systemui") {
            try {
                val appInfo = packageManager.getApplicationInfo(pkg, 0)
                packageManager.getApplicationLabel(appInfo)?.toString()?.trim()?.take(24)
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
        val prefix = appLabel?.takeIf { it.isNotEmpty() } ?: "Session"
        return "$prefix · $stamp"
    }

    private fun showSessionFolderPopup() {
        dismissPeekPopup()
        dismissSessionFolderPopup()
        bubbleView?.collapseIfExpanded()
        captureManager?.setSuppressEvents(true)

        val defaultName = buildDefaultSessionFolderName()
        serviceScope.launch {
            val recentFolders = withContext(Dispatchers.IO) {
                try {
                    VocabDatabase.getInstance(this@OverlayService).listFolders(limit = 5)
                } catch (_: Exception) {
                    emptyList()
                }
            }
            if (pausedForOwnUi || activeFolderId != null) {
                captureManager?.setSuppressEvents(peekPopupView != null)
                return@launch
            }

            val density = resources.displayMetrics.density
            val screenW = resources.displayMetrics.widthPixels
            val popupW = minOf(screenW - (32 * density).toInt(), (360 * density).toInt())
                .coerceAtLeast((260 * density).toInt())

            val popup = SessionFolderPopupView(
                context = this@OverlayService,
                defaultName = defaultName,
                recentFolders = recentFolders,
                onStartNewFolder = { chosenName ->
                    dismissSessionFolderPopup()
                    serviceScope.launch {
                        val created = withContext(Dispatchers.IO) {
                            VocabDatabase.getInstance(this@OverlayService).createFolder(chosenName)
                        }
                        startSessionRecording(created)
                    }
                },
                onResumeExistingFolder = { existing ->
                    dismissSessionFolderPopup()
                    startSessionRecording(existing)
                },
                onCancel = {
                    dismissSessionFolderPopup()
                }
            )

            val params = WindowManager.LayoutParams(
                popupW,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = getStatusBarHeightPx() + (52 * density).toInt()
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
            }
            try {
                windowManager.addView(popup, params)
                sessionFolderPopupView = popup
                popup.post { popup.focusNameInput() }
            } catch (_: Exception) {
                captureManager?.setSuppressEvents(peekPopupView != null)
            }
        }
    }

    private fun dismissSessionFolderPopup() {
        sessionFolderPopupView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        sessionFolderPopupView = null
        captureManager?.setSuppressEvents(peekPopupView != null)
    }

    private fun startSessionRecording(folder: VocabFolder) {
        activeFolderId = folder.id
        activeFolderName = folder.name
        activeFolderWords.clear()
        val visibleSnapshot = lastAllItems.toList()
        bubbleView?.setRecordingFolderState(true, folder.wordCount)
        Toast.makeText(this, "Recording to \"${folder.name}\"", Toast.LENGTH_SHORT).show()

        serviceScope.launch(Dispatchers.IO) {
            try {
                val db = VocabDatabase.getInstance(this@OverlayService)
                val existingWords = db.queryEntries(folderId = folder.id).map { it.word }
                activeFolderWords.addAll(existingWords)

                if (visibleSnapshot.isNotEmpty()) {
                    OfflineDictionary.ensureLoaded(this@OverlayService)
                    val captures = visibleSnapshot.mapNotNull { item ->
                        val base = item.baseWord.trim().ifEmpty { item.kanji.trim() }
                        if (base.isEmpty()) return@mapNotNull null
                        if (base.length == 1 && !OfflineDictionary.isKnownWordOrName(base)) {
                            return@mapNotNull null
                        }
                        if (base in activeFolderWords) return@mapNotNull null
                        val dict = OfflineDictionary.lookup(base, item.kanji, item.reading)
                        val customR = VocabDatabase.getCachedCustomReading(base)
                        val reading = customR ?: item.reading.ifBlank { dict.reading }
                        WordCapture(base, reading, dict.english, item.sourceSentence)
                    }.distinctBy { it.word }
                    if (captures.isNotEmpty()) {
                        db.ensureEntriesAndLinkToFolder(folder.id, captures)
                        activeFolderWords.addAll(captures.map { it.word })
                    }
                }
                val totalCount = activeFolderWords.size
                withContext(Dispatchers.Main) {
                    if (activeFolderId == folder.id) {
                        bubbleView?.setRecordingFolderState(true, totalCount)
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun stopSessionRecording() {
        val name = activeFolderName ?: "Session"
        val count = activeFolderWords.size
        activeFolderId = null
        activeFolderName = null
        activeFolderWords.clear()
        bubbleView?.setRecordingFolderState(false)
        Toast.makeText(this, "Saved $count words to \"$name\"", Toast.LENGTH_SHORT).show()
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
                lastCleanFingerprint = null
                screenChangeSeq++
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
            dismissSessionFolderPopup()
            if (inspectModeEnabled) setInspectMode(false) else updatePeekTouchInterceptor(false)
            eventDebounceJob?.cancel()
            pendingRescanJob?.cancel()
            emptyEnRecheckJob?.cancel()
            pendingAutoRescan = false
            pendingCleanVerify = false
            furiganaView?.clearFurigana()
            lastAllItems = emptyList()
            lastRenderedItems = emptyList()
            lastTranslatedBlocks = emptyList()
            lastPostRenderFingerprint = null
            lastCleanFingerprint = null
            screenChangeSeq++
            captureManager?.resetEventFingerprint()
        } else {
            lastPostRenderFingerprint = null
            lastCleanFingerprint = null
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
        screenChangeSeq++
        emptyEnRecheckJob?.cancel()
        emptyEnRecheckJob = null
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
        emptyEnRecheckJob?.cancel()
        emptyEnRecheckJob = null
        furiganaView?.clearFurigana()
        lastAllItems = emptyList()
        lastRenderedItems = emptyList()
        lastTranslatedBlocks = emptyList()
        lastPostRenderFingerprint = null
        lastCleanFingerprint = null
        lastEnScanCompletedMs = 0L
        enConsecutiveEmptyScans = 0
        screenChangeSeq++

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
            triggerManualScan()
        }
    }

    private fun hasModalPopupOpen(): Boolean =
        peekPopupView != null || sessionFolderPopupView != null || zoneEditorView != null

    private fun applyAutoScanMode() {
        autoScanJob?.cancel()
        autoScanJob = null
        eventDebounceJob?.cancel()
        eventDebounceJob = null
        pendingRescanJob?.cancel()
        pendingRescanJob = null
        emptyEnRecheckJob?.cancel()
        emptyEnRecheckJob = null
        firstPendingChangeMs = 0L
        pendingAutoRescan = false
        pendingCleanVerify = false
        captureManager?.setEventDrivenListener(false, null)
        FuriLensAccessibilityService.onWindowEventCallback = null

        if (!autoScanEnabled) return

        lastPostRenderFingerprint = null
        lastCleanFingerprint = null
        captureManager?.resetEventFingerprint()

        if (useAccessibilityCapture) {
            // Accessibility mode:
            // 1. Instant trigger on Android window/UI events (lyrics, manga, menus)
            FuriLensAccessibilityService.onWindowEventCallback = { pkg, isStateChange ->
                if (pkg != packageName) {
                    serviceScope.launch { onScreenChangeEvent(isStateChange = isStateChange) }
                }
            }
            // 2. Lightweight adaptive diff loop for Unity games like Gakumas (which render inside
            //    a single SurfaceView without Android View accessibility events). Automatically pauses
            //    with zero screenshots whenever the phone is locked or Peek mode is active!
            val intervalMs = if (OverlayPrefs.isEventDrivenAutoScan(this)) {
                ScanTimingPolicy.ACCESSIBILITY_EVENT_POLL_INTERVAL_MS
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
                serviceScope.launch { onScreenChangeEvent(isStateChange = false) }
            }
            if (!inspectModeEnabled) {
                serviceScope.launch { performScan(isAuto = true) }
            }
        } else {
            autoScanJob = serviceScope.launch {
                while (isActive && autoScanEnabled) {
                    performAutoTick()
                    delay(OverlayPrefs.getAutoIntervalMs(this@OverlayService))
                }
            }
        }
    }

    private fun onOutsideScreenTap() {
        if (bubbleDragging) return
        if (!ScanTimingPolicy.shouldAllowAutoTrigger(
                autoScanEnabled = autoScanEnabled,
                pausedForOwnUi = pausedForOwnUi,
                deviceUnlocked = isDeviceAwakeAndUnlocked(),
                inspectModeEnabled = inspectModeEnabled,
                hasModalPopup = hasModalPopupOpen()
            )
        ) return
        val allowed = isCurrentAppAllowedForAutoScan()
        syncAppFilterVisualState(allowed)
        if (!allowed) return

        // User explicitly tapped the game/app (e.g. advancing dialogue): invalidate any in-flight
        // stale translation and schedule a snappy post-tap check that sees underneath opaque EN cards.
        screenChangeSeq++
        emptyEnRecheckJob?.cancel()
        emptyEnRecheckJob = null

        if (scanMutex.isLocked) {
            pendingAutoRescan = true
            if (englishModeEnabled) pendingCleanVerify = true
            return
        }

        scheduleDebouncedScan(isOutsideTap = true, verifyCleanDiff = englishModeEnabled)
    }

    private fun onScreenChangeEvent(isStateChange: Boolean = false) {
        if (!ScanTimingPolicy.shouldAllowAutoTrigger(
                autoScanEnabled = autoScanEnabled,
                pausedForOwnUi = pausedForOwnUi,
                deviceUnlocked = isDeviceAwakeAndUnlocked(),
                inspectModeEnabled = inspectModeEnabled,
                hasModalPopup = hasModalPopupOpen()
            )
        ) return
        if (SystemClock.uptimeMillis() < ignoreScreenEventsUntilMs) return
        val allowed = isCurrentAppAllowedForAutoScan()
        syncAppFilterVisualState(allowed)
        if (!allowed) return

        if (isStateChange) {
            screenChangeSeq++
        }
        emptyEnRecheckJob?.cancel()
        emptyEnRecheckJob = null

        if (scanMutex.isLocked) {
            pendingAutoRescan = true
            if (englishModeEnabled) pendingCleanVerify = true
            return
        }

        scheduleDebouncedScan(isOutsideTap = false, verifyCleanDiff = englishModeEnabled)
    }

    private fun scheduleDebouncedScan(isOutsideTap: Boolean, verifyCleanDiff: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (firstPendingChangeMs == 0L) firstPendingChangeMs = now

        val elapsedSinceFirst = now - firstPendingChangeMs
        val debounceMs = ScanTimingPolicy.computeDebounceMs(
            englishMode = englishModeEnabled,
            elapsedSinceFirstMs = elapsedSinceFirst,
            isOutsideTap = isOutsideTap
        )

        eventDebounceJob?.cancel()
        eventDebounceJob = serviceScope.launch {
            delay(debounceMs)
            firstPendingChangeMs = 0L
            performScan(isAuto = true, verifyCleanDiff = verifyCleanDiff)
        }
    }

    private fun schedulePendingRescanIfNeeded(shouldRun: Boolean, verifyCleanDiff: Boolean) {
        if (!shouldRun) return
        if (!ScanTimingPolicy.shouldAllowAutoTrigger(
                autoScanEnabled = autoScanEnabled,
                pausedForOwnUi = pausedForOwnUi,
                deviceUnlocked = isDeviceAwakeAndUnlocked(),
                inspectModeEnabled = inspectModeEnabled,
                hasModalPopup = hasModalPopupOpen()
            )
        ) return
        pendingRescanJob?.cancel()
        pendingRescanJob = serviceScope.launch {
            delay(ScanTimingPolicy.PENDING_RESCAN_DELAY_MS)
            if (ScanTimingPolicy.shouldAllowAutoTrigger(
                    autoScanEnabled = autoScanEnabled,
                    pausedForOwnUi = pausedForOwnUi,
                    deviceUnlocked = isDeviceAwakeAndUnlocked(),
                    inspectModeEnabled = inspectModeEnabled,
                    hasModalPopup = hasModalPopupOpen()
                )
            ) {
                performScan(isAuto = true, verifyCleanDiff = verifyCleanDiff)
            }
        }
    }

    private fun scheduleEmptyEnRecheck() {
        emptyEnRecheckJob?.cancel()
        emptyEnRecheckJob = serviceScope.launch {
            delay(ScanTimingPolicy.EMPTY_EN_RECHECK_DELAY_MS)
            if (englishModeEnabled && ScanTimingPolicy.shouldAllowAutoTrigger(
                    autoScanEnabled = autoScanEnabled,
                    pausedForOwnUi = pausedForOwnUi,
                    deviceUnlocked = isDeviceAwakeAndUnlocked(),
                    inspectModeEnabled = inspectModeEnabled,
                    hasModalPopup = hasModalPopupOpen()
                )
            ) {
                performScan(isAuto = true, verifyCleanDiff = false)
            }
        }
    }

    private suspend fun performAutoTick() {
        if (!ScanTimingPolicy.shouldAllowAutoTrigger(
                autoScanEnabled = autoScanEnabled,
                pausedForOwnUi = pausedForOwnUi,
                deviceUnlocked = isDeviceAwakeAndUnlocked(),
                inspectModeEnabled = inspectModeEnabled,
                hasModalPopup = hasModalPopupOpen()
            )
        ) return
        val allowed = isCurrentAppAllowedForAutoScan()
        syncAppFilterVisualState(allowed)
        if (!allowed) return
        if (!hasActiveCaptureBackend() || scanMutex.isLocked) return

        if (englishModeEnabled) {
            val sinceLastEn = SystemClock.uptimeMillis() - lastEnScanCompletedMs
            if (lastEnScanCompletedMs != 0L && sinceLastEn < ScanTimingPolicy.EN_PASSIVE_COOLDOWN_MS) return
        }

        val peekFrame = captureFrameFromActiveBackend() ?: return
        val peekFp = withContext(Dispatchers.Default) {
            ScreenCaptureManager.computeFingerprint(peekFrame.bitmap)
        }

        val changed = if (englishModeEnabled) {
            ScreenCaptureManager.hasSignificantChange(
                prev = lastPostRenderFingerprint,
                curr = peekFp,
                globalThreshold = ScanTimingPolicy.EN_PASSIVE_GLOBAL_THRESHOLD,
                tileThreshold = ScanTimingPolicy.EN_PASSIVE_TILE_THRESHOLD
            )
        } else {
            ScreenCaptureManager.hasSignificantChange(lastPostRenderFingerprint, peekFp)
        }
        if (!changed) {
            peekFrame.bitmap.recycle()
            return
        }

        // In Accessibility Furigana mode (without Peek borders or EN cards), reuse peekFrame directly.
        // In EN Cover mode, hide overlay briefly for a crisp unobstructed capture.
        if (useAccessibilityCapture && !englishModeEnabled && !inspectModeEnabled) {
            performScanWithExistingFrame(peekFrame, isAuto = true)
        } else {
            peekFrame.bitmap.recycle()
            performScan(isAuto = true, verifyCleanDiff = englishModeEnabled)
        }
    }

    private suspend fun performScan(isAuto: Boolean, verifyCleanDiff: Boolean = false) {
        if (pausedForOwnUi || !isDeviceAwakeAndUnlocked() || zoneEditorView != null) return
        if (isAuto && (inspectModeEnabled || hasModalPopupOpen())) return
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
        if (!scanMutex.tryLock()) {
            if (isAuto) {
                pendingAutoRescan = true
                if (verifyCleanDiff) pendingCleanVerify = true
            }
            return
        }
        var shouldScheduleFollowUp = false
        var followUpCleanVerify = false
        try {
            bubbleView?.setScanningState(true)

            val hideForCleanCapture = !isAuto || englishModeEnabled || inspectModeEnabled
            if (hideForCleanCapture && useAccessibilityCapture) {
                // Wait out any remaining Accessibility takeScreenshot() cooldown BEFORE hiding
                // the overlay so the overlay is hidden only for the brief ~55ms capture instant.
                val coolWait = FuriLensAccessibilityService.instance?.remainingCooldownMs() ?: 0L
                if (coolWait > 0L) delay(coolWait)
                if (pausedForOwnUi || !isDeviceAwakeAndUnlocked() || zoneEditorView != null) return
                if (isAuto && (inspectModeEnabled || hasModalPopupOpen())) return
            }

            val capturedSeq = screenChangeSeq
            val capturedEnMode = englishModeEnabled

            val excludeRects = if (!hideForCleanCapture) {
                furiganaView?.getRenderedPillRects() ?: emptyList()
            } else {
                captureManager?.setSuppressEvents(true)
                ignoreScreenEventsUntilMs = SystemClock.uptimeMillis() + 400L
                if (inspectModeEnabled) updatePeekTouchInterceptor(false)
                furiganaView?.visibility = View.INVISIBLE
                delay(55)
                emptyList()
            }

            val captured = captureFrameFromActiveBackend()
            if (hideForCleanCapture && !pausedForOwnUi) {
                furiganaView?.visibility = View.VISIBLE
                if (inspectModeEnabled) updatePeekTouchInterceptor(true)
            }

            if (captured != null) {
                processCapturedFrame(
                    captured = captured,
                    excludeRects = excludeRects,
                    isAuto = isAuto,
                    isCleanCapture = hideForCleanCapture,
                    verifyCleanDiff = verifyCleanDiff,
                    capturedSeq = capturedSeq,
                    capturedEnMode = capturedEnMode
                )
            } else if (!isAuto) {
                Toast.makeText(this, "Could not capture screen — try tapping Scan again", Toast.LENGTH_SHORT).show()
            }
        } finally {
            captureManager?.setSuppressEvents(inspectModeEnabled || hasModalPopupOpen())
            if (!pausedForOwnUi) {
                furiganaView?.visibility = View.VISIBLE
                if (inspectModeEnabled) updatePeekTouchInterceptor(true)
            }
            bubbleView?.setScanningState(false)
            shouldScheduleFollowUp = pendingAutoRescan
            followUpCleanVerify = pendingCleanVerify
            pendingAutoRescan = false
            pendingCleanVerify = false
            scanMutex.unlock()
            schedulePendingRescanIfNeeded(shouldScheduleFollowUp, followUpCleanVerify)
        }
    }

    private suspend fun performScanWithExistingFrame(frame: CapturedFrame, isAuto: Boolean) {
        if (!scanMutex.tryLock()) {
            frame.bitmap.recycle()
            if (isAuto) pendingAutoRescan = true
            return
        }
        var shouldScheduleFollowUp = false
        var followUpCleanVerify = false
        try {
            if (isAuto && (inspectModeEnabled || pausedForOwnUi || hasModalPopupOpen())) {
                frame.bitmap.recycle()
                return
            }
            val capturedSeq = screenChangeSeq
            val capturedEnMode = englishModeEnabled
            bubbleView?.setScanningState(true)
            val excludeRects = furiganaView?.getRenderedPillRects() ?: emptyList()
            processCapturedFrame(
                captured = frame,
                excludeRects = excludeRects,
                isAuto = isAuto,
                isCleanCapture = false,
                verifyCleanDiff = false,
                capturedSeq = capturedSeq,
                capturedEnMode = capturedEnMode
            )
        } finally {
            bubbleView?.setScanningState(false)
            shouldScheduleFollowUp = pendingAutoRescan
            followUpCleanVerify = pendingCleanVerify
            pendingAutoRescan = false
            pendingCleanVerify = false
            scanMutex.unlock()
            schedulePendingRescanIfNeeded(shouldScheduleFollowUp, followUpCleanVerify)
        }
    }

    private suspend fun processCapturedFrame(
        captured: CapturedFrame,
        excludeRects: List<RectF>,
        isAuto: Boolean,
        isCleanCapture: Boolean,
        verifyCleanDiff: Boolean,
        capturedSeq: Long,
        capturedEnMode: Boolean
    ) {
        val useZone = OverlayPrefs.isFocusZoneEnabled(this@OverlayService)
        val zone = OverlayPrefs.getFocusZoneFractions(this@OverlayService)
        val colorBoost = OverlayPrefs.isColorHeaderBoostEnabled(this@OverlayService)

        // Compute pre-overlay fingerprint before recycling captured bitmap
        val preFp = if (useAccessibilityCapture || isCleanCapture) {
            withContext(Dispatchers.Default) {
                ScreenCaptureManager.computeFingerprint(captured.bitmap)
            }
        } else null

        val cleanGlobalDiff = if (isCleanCapture && preFp != null && lastCleanFingerprint != null) {
            FrameDiffDetector.measureGlobalDiff(lastCleanFingerprint, preFp)
        } else 0f

        // On tap-triggered clean EN checks, skip OCR/network entirely if the underlying game screen
        // did not actually change (e.g. tapping a dead/non-interactive spot).
        if (isAuto && verifyCleanDiff && isCleanCapture && capturedEnMode &&
            preFp != null && lastCleanFingerprint != null && lastTranslatedBlocks.isNotEmpty()
        ) {
            val cleanChanged = ScreenCaptureManager.hasSignificantChange(
                prev = lastCleanFingerprint,
                curr = preFp,
                globalThreshold = ScanTimingPolicy.EN_CLEAN_DIFF_GLOBAL_THRESHOLD,
                tileThreshold = ScanTimingPolicy.EN_CLEAN_DIFF_TILE_THRESHOLD
            )
            if (!cleanChanged) {
                captured.bitmap.recycle()
                return
            }
        }

        var sampledColors: List<Pair<Int, Int>> = emptyList()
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
            val analyzed = try {
                FuriganaEngine.analyzeBitmap(
                    bitmap = prepared.bitmap,
                    scaleX = prepared.scaleX,
                    scaleY = prepared.scaleY,
                    excludeRects = excludeRects,
                    offsetX = prepared.offsetX,
                    offsetY = prepared.offsetY,
                    ignoreTopPx = getStatusBarHeightPx().toFloat()
                )
            } finally {
                if (prepared.ownsBitmap) prepared.bitmap.recycle()
            }
            if (capturedEnMode && analyzed.textBlocks.isNotEmpty()) {
                sampledColors = withContext(Dispatchers.Default) {
                    analyzed.textBlocks.map { region ->
                        BackgroundColorSampler.sampleForScreenRect(
                            bitmap = captured.bitmap,
                            screenBounds = region.bounds,
                            scaleX = captured.scaleX,
                            scaleY = captured.scaleY
                        )
                    }
                }
            }
            analyzed
        } catch (_: Exception) {
            null
        } finally {
            captured.bitmap.recycle()
        } ?: return

        if (!ScanTimingPolicy.shouldCommitScanResult(
                isAuto = isAuto,
                pausedForOwnUi = pausedForOwnUi,
                inspectModeEnabled = inspectModeEnabled,
                capturedEnglishMode = capturedEnMode,
                currentEnglishMode = englishModeEnabled,
                capturedChangeSeq = capturedSeq,
                currentChangeSeq = screenChangeSeq
            )
        ) {
            if (isAuto && screenChangeSeq != capturedSeq) {
                pendingAutoRescan = true
                if (englishModeEnabled) pendingCleanVerify = true
            }
            return
        }

        val shouldUpdateOverlay: Boolean
        if (capturedEnMode) {
            val prevBlocksBeforePrune = lastTranslatedBlocks
            var prunedStaleBlocks = false

            val detectedBoxes = scanResult.textBlocks.mapNotNull { region ->
                val cleaned = EnglishCoverStability.cleanOcrNoiseForTranslation(region.text)
                if (EnglishCoverStability.isTrivialNoise(cleaned)) null else {
                    EnglishCoverStability.DetectedBox(
                        originalText = cleaned,
                        centerX = region.bounds.centerX(),
                        centerY = region.bounds.centerY()
                    )
                }
            }

            if (detectedBoxes.isEmpty() && lastTranslatedBlocks.isNotEmpty() && isAuto) {
                enConsecutiveEmptyScans++
                val sceneCut = cleanGlobalDiff >= ScanTimingPolicy.EN_SCENE_CUT_GLOBAL_THRESHOLD
                val emptyAction = ScanTimingPolicy.decideEmptyEnAction(
                    isAuto = true,
                    consecutiveEmptyScans = enConsecutiveEmptyScans,
                    sceneCutDetected = sceneCut
                )
                if (emptyAction == ScanTimingPolicy.EmptyEnAction.RECHECK_SOON) {
                    scheduleEmptyEnRecheck()
                    return
                }
            } else if (detectedBoxes.isNotEmpty() && lastTranslatedBlocks.isNotEmpty()) {
                // Immediately drop stale dialogue cards BEFORE slow online/Gemini translation runs,
                // while keeping unchanged static HUD cards (Skip, Log, etc.) flicker-free.
                val retained = EnglishCoverStability.retainUnchangedTranslatedBlocks(
                    prev = lastTranslatedBlocks,
                    detectedNow = detectedBoxes
                )
                if (retained.size < lastTranslatedBlocks.size) {
                    prunedStaleBlocks = true
                    lastTranslatedBlocks = retained
                    furiganaView?.setTranslatedBlocks(retained)
                }
            }

            val rawTexts = scanResult.textBlocks.map { it.text }
            val translatedTexts = EnglishTranslator.translateBatch(rawTexts, this@OverlayService)

            // Re-verify freshness after slow network translation: if user already tapped to a newer
            // screen while waiting for HTTP translation, discard stale results and rescan immediately!
            if (!ScanTimingPolicy.shouldCommitScanResult(
                    isAuto = isAuto,
                    pausedForOwnUi = pausedForOwnUi,
                    inspectModeEnabled = inspectModeEnabled,
                    capturedEnglishMode = capturedEnMode,
                    currentEnglishMode = englishModeEnabled,
                    capturedChangeSeq = capturedSeq,
                    currentChangeSeq = screenChangeSeq
                )
            ) {
                if (prunedStaleBlocks) lastCleanFingerprint = null
                if (isAuto && screenChangeSeq != capturedSeq) {
                    pendingAutoRescan = true
                    pendingCleanVerify = !prunedStaleBlocks
                }
                return
            }

            val translated = scanResult.textBlocks.mapIndexedNotNull { idx, region ->
                val cleanedOriginal = EnglishCoverStability.cleanOcrNoiseForTranslation(region.text)
                val en = translatedTexts.getOrElse(idx) { "" }
                if (en.isBlank() || EnglishCoverStability.isTrivialNoise(cleanedOriginal)) null else {
                    val (bg, fg) = sampledColors.getOrElse(idx) {
                        BackgroundColorSampler.DEFAULT_BG_COLOR to BackgroundColorSampler.LIGHT_TEXT_COLOR
                    }
                    TranslatedBlock(
                        originalText = cleanedOriginal,
                        translatedText = en,
                        bounds = region.bounds,
                        bgColor = bg,
                        textColor = fg,
                        sourceLineHeightPx = region.sourceLineHeightPx
                    )
                }
            }
            if (translated.isEmpty() && prevBlocksBeforePrune.isNotEmpty() && isAuto) {
                val sceneCut = cleanGlobalDiff >= ScanTimingPolicy.EN_SCENE_CUT_GLOBAL_THRESHOLD
                val emptyAction = ScanTimingPolicy.decideEmptyEnAction(
                    isAuto = true,
                    consecutiveEmptyScans = enConsecutiveEmptyScans.coerceAtLeast(1),
                    sceneCutDetected = sceneCut
                )
                if (emptyAction == ScanTimingPolicy.EmptyEnAction.RECHECK_SOON) {
                    enConsecutiveEmptyScans = enConsecutiveEmptyScans.coerceAtLeast(1)
                    scheduleEmptyEnRecheck()
                    return
                }
                shouldUpdateOverlay = true
            } else {
                if (translated.isNotEmpty()) enConsecutiveEmptyScans = 0
                shouldUpdateOverlay = !isAuto ||
                    prunedStaleBlocks ||
                    !EnglishCoverStability.isSameTranslatedScene(prevBlocksBeforePrune, translated)
            }
            if (shouldUpdateOverlay) {
                captureManager?.setSuppressEvents(true)
                lastAllItems = emptyList()
                lastRenderedItems = emptyList()
                lastTranslatedBlocks = translated
                furiganaView?.setTranslatedBlocks(translated)
                if (translated.isEmpty()) enConsecutiveEmptyScans = 0
            }
            if (isCleanCapture && preFp != null) {
                lastCleanFingerprint = preFp
            }
            lastEnScanCompletedMs = SystemClock.uptimeMillis()
        } else {
            val hideMastered = OverlayPrefs.isHideMasteredEnabled(this@OverlayService)
            val allWithMastered = scanResult.furiganaItems.map { item ->
                val learned = VocabDatabase.isWordMasteredCached(item.baseWord) ||
                    VocabDatabase.isWordMasteredCached(item.kanji)
                if (learned) item.copy(isMastered = true) else item
            }
            val prevAllItems = lastAllItems
            lastAllItems = allWithMastered
            val displayItems = if (hideMastered) {
                allWithMastered.filterNot { it.isMastered }
            } else {
                allWithMastered
            }

            val prevCompare = if (inspectModeEnabled) prevAllItems else lastRenderedItems
            val currCompare = if (inspectModeEnabled) allWithMastered else displayItems
            shouldUpdateOverlay = !isAuto || !isSameKanjiScene(prevCompare, currCompare)
            if (shouldUpdateOverlay) {
                captureManager?.setSuppressEvents(true)
                lastTranslatedBlocks = emptyList()
                lastRenderedItems = displayItems
                furiganaView?.setFuriganaItems(if (inspectModeEnabled) allWithMastered else displayItems)
            }
            if (isCleanCapture && preFp != null) {
                lastCleanFingerprint = preFp
            }
        }

        if (OverlayPrefs.isSaveVocabEnabled(this@OverlayService) || activeFolderId != null) {
            recordNewWordsAsync(scanResult.detectedWords)
        }

        if (autoScanEnabled || isAuto) {
            if (useAccessibilityCapture) {
                // Save fingerprint after overlay visibility/content settles so EN cards don't
                // trigger an endless rescan loop on static game screens.
                if (shouldUpdateOverlay || capturedEnMode) {
                    ignoreScreenEventsUntilMs = SystemClock.uptimeMillis() + 300L
                    delay(100)
                    if (screenChangeSeq != capturedSeq) {
                        pendingAutoRescan = true
                        if (englishModeEnabled) pendingCleanVerify = true
                        return
                    }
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
                if (capturedEnMode) {
                    ignoreScreenEventsUntilMs = SystemClock.uptimeMillis() + 300L
                }
                delay(if (shouldUpdateOverlay) 85 else 10)
                val postFrame = captureManager?.captureLatestFrame()
                if (postFrame != null) {
                    val postFp = withContext(Dispatchers.Default) {
                        try { ScreenCaptureManager.computeFingerprint(postFrame.bitmap) } finally { postFrame.bitmap.recycle() }
                    }
                    lastPostRenderFingerprint = postFp
                    captureManager?.updateEventFingerprint(postFp)
                }
                captureManager?.setSuppressEvents(inspectModeEnabled || hasModalPopupOpen())
            }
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
        val folderIdSnap = activeFolderId
        val extraFolderLinks = if (folderIdSnap != null) {
            val newSet = newlyAppeared.mapTo(HashSet()) { it.baseForm }
            detectedWords.filter { it.baseForm !in newSet && it.baseForm !in activeFolderWords }
        } else {
            emptyList()
        }
        if (newlyAppeared.isEmpty() && extraFolderLinks.isEmpty()) return

        serviceScope.launch(Dispatchers.IO) {
            try {
                OfflineDictionary.ensureLoaded(this@OverlayService)
                fun toWordCapture(w: DetectedWord): WordCapture? {
                    // Filter out 1-character mid-animation OCR noise (like stray 呼, 警, 未)
                    // unless it is a real standalone JMdict/JMnedict word (like 桜, 光, 銀)
                    if (w.baseForm.length == 1 && !OfflineDictionary.isKnownWordOrName(w.baseForm)) {
                        return null
                    }
                    val dict = OfflineDictionary.lookup(w.baseForm, w.surface, w.surfaceReading)
                    val customR = VocabDatabase.getCachedCustomReading(w.baseForm)
                    val reading = customR ?: w.surfaceReading.ifBlank { dict.reading }
                    return WordCapture(w.baseForm, reading, dict.english, w.sourceSentence)
                }

                val db = VocabDatabase.getInstance(this@OverlayService)
                val batch = newlyAppeared.mapNotNull(::toWordCapture)
                if (batch.isNotEmpty()) {
                    // Always record globally (seen_count, Words Seen Today, Recent, Unique Kanji)
                    // AND link to activeFolderId inside the same transaction when REC is active.
                    db.recordBatchWithContext(batch, activeFolderId = folderIdSnap)
                    if (folderIdSnap != null) {
                        activeFolderWords.addAll(batch.map { it.word })
                    }
                }
                if (folderIdSnap != null && extraFolderLinks.isNotEmpty()) {
                    val linkBatch = extraFolderLinks.mapNotNull(::toWordCapture).distinctBy { it.word }
                    if (linkBatch.isNotEmpty()) {
                        db.ensureEntriesAndLinkToFolder(folderIdSnap, linkBatch)
                        activeFolderWords.addAll(linkBatch.map { it.word })
                    }
                }
                if (folderIdSnap != null && activeFolderId == folderIdSnap) {
                    val totalCount = activeFolderWords.size
                    withContext(Dispatchers.Main) {
                        if (activeFolderId == folderIdSnap) {
                            bubbleView?.setRecordingFolderState(true, totalCount)
                        }
                    }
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

        val title = getString(R.string.notification_title)
        val text = getString(R.string.notification_text)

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
        dismissSessionFolderPopup()
        if (inspectModeEnabled) setInspectMode(false) else updatePeekTouchInterceptor(false)
        eventDebounceJob?.cancel()
        pendingRescanJob?.cancel()
        emptyEnRecheckJob?.cancel()
        pendingAutoRescan = false
        pendingCleanVerify = false
        hideDismissTarget()
        closeFocusZoneEditor()
        furiganaView?.clearFurigana()
        lastAllItems = emptyList()
        lastRenderedItems = emptyList()
        lastTranslatedBlocks = emptyList()
        lastPostRenderFingerprint = null
        lastCleanFingerprint = null
        lastEnScanCompletedMs = 0L
        enConsecutiveEmptyScans = 0
        screenChangeSeq++
        captureManager?.ensureDisplayReady()

        val params = bubbleParams
        val view = bubbleView
        if (params != null && view != null) {
            val screenW = resources.displayMetrics.widthPixels
            val screenH = resources.displayMetrics.heightPixels
            val topInset = getStatusBarHeightPx()
            view.collapseIfExpanded()
            view.setScreenMetrics(screenW, screenH, topInset)
            val bounds = view.getCollapsedBounds(bubbleAnchorCenterX, bubbleAnchorCenterY, screenW, screenH)
            bubbleAnchorCenterX = bounds.windowLeft + bounds.centerLocalX
            bubbleAnchorCenterY = bounds.windowTop + bounds.centerLocalY
            params.width = bounds.windowWidth
            params.height = bounds.windowHeight
            params.x = bounds.windowLeft
            params.y = bounds.windowTop
            view.setAnchorCenter(bubbleAnchorCenterX, bubbleAnchorCenterY, screenW, screenH)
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
        pendingRescanJob?.cancel()
        emptyEnRecheckJob?.cancel()
        bubbleSnapAnimator?.cancel()
        bubbleSnapAnimator = null
        captureManager?.setEventDrivenListener(false, null)
        FuriLensAccessibilityService.onWindowEventCallback = null
        serviceScope.cancel()

        if (screenReceiverRegistered) {
            try { unregisterReceiver(screenStateReceiver) } catch (_: Exception) {}
            screenReceiverRegistered = false
        }

        dismissPeekPopup()
        dismissSessionFolderPopup()
        activeFolderId = null
        activeFolderName = null
        activeFolderWords.clear()
        peekTouchView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        peekTouchView = null
        peekTouchParams = null
        hideDismissTarget()
        closeFocusZoneEditor()
        furiganaView?.let {
            try { (furiganaWindowManager ?: windowManager).removeView(it) } catch (_: Exception) {}
        }
        bubbleView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        furiganaView = null
        furiganaWindowManager = null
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
