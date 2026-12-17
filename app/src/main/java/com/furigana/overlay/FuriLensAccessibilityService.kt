package com.furigana.overlay

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Persistent screen-capture backend using Android 11+ AccessibilityService.takeScreenshot().
 *
 * Unlike MediaProjection, this permission survives locking/unlocking the phone, app switches,
 * rotation, and reboots — with zero "Start casting / Entire screen" popups.
 */
class FuriLensAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "FuriLensA11y"
        private const val MIN_SHOT_INTERVAL_MS = 380L

        @Volatile
        var instance: FuriLensAccessibilityService? = null
            private set

        @Volatile
        var currentForegroundPackage: String? = null
            private set

        @Volatile
        var onWindowEventCallback: ((packageName: String?, isStateChange: Boolean) -> Unit)? = null

        @Volatile
        var onConnectionChangedListener: (() -> Unit)? = null

        private val IGNORED_SYSTEM_PACKAGES = setOf(
            "com.android.systemui",
            "com.furigana.overlay",
            "android",
            "com.samsung.android.app.cocktailbarservice",
            "com.samsung.android.game.gametools",
            "com.samsung.android.honeyboard",
            "com.google.android.inputmethod.latin"
        )

        val isEnabled: Boolean
            get() = instance != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

        fun isEnabledInSystemSettings(context: Context): Boolean {
            if (instance != null) return true
            return try {
                val expectedClass = FuriLensAccessibilityService::class.java.name
                val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                val enabledList = am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                if (enabledList?.any { info ->
                        val si = info.resolveInfo?.serviceInfo
                        si?.packageName == context.packageName && si.name == expectedClass
                    } == true
                ) {
                    return true
                }

                val settingValue = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: return false
                val fullName = "${context.packageName}/$expectedClass"
                val shortName = "${context.packageName}/.FuriLensAccessibilityService"
                val splitter = TextUtils.SimpleStringSplitter(':')
                splitter.setString(settingValue)
                while (splitter.hasNext()) {
                    val s = splitter.next()
                    if (s.equals(fullName, ignoreCase = true) || s.equals(shortName, ignoreCase = true)) {
                        return true
                    }
                }
                false
            } catch (_: Exception) {
                false
            }
        }
    }

    private val screenshotExecutor = Executors.newSingleThreadExecutor()
    private val shotMutex = Mutex()
    @Volatile
    private var lastShotMs = 0L

    fun remainingCooldownMs(): Long {
        val elapsed = SystemClock.uptimeMillis() - lastShotMs
        return (MIN_SHOT_INTERVAL_MS - elapsed).coerceAtLeast(0L)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "FuriLensAccessibilityService connected (persistent mode ready)")
        onConnectionChangedListener?.invoke()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            !pkg.isNullOrBlank() &&
            pkg !in IGNORED_SYSTEM_PACKAGES
        ) {
            currentForegroundPackage = pkg
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            onWindowEventCallback?.invoke(
                pkg,
                event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            )
        }
    }

    override fun onInterrupt() {
        // Nothing to clean up on interrupt
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        currentForegroundPackage = null
        onWindowEventCallback = null
        screenshotExecutor.shutdownNow()
        onConnectionChangedListener?.invoke()
        super.onDestroy()
    }

    private fun isScreenUnlockedAndAwake(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val interactive = pm?.isInteractive ?: true
        val locked = km?.isKeyguardLocked ?: false
        return interactive && !locked
    }

    /**
     * Captures a full-screen ARGB_8888 Bitmap scaled cleanly to max 1080px short-side
     * (preserving exact coordinate scale factors back to full display pixels).
     * Automatically respects Android's ~333ms takeScreenshot() rate limit and skips while locked.
     */
    suspend fun captureScreenFrame(): CapturedFrame? = withContext(Dispatchers.Default) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@withContext null
        if (!isScreenUnlockedAndAwake()) return@withContext null

        shotMutex.lock()
        try {
            val now = SystemClock.uptimeMillis()
            val waitMs = MIN_SHOT_INTERVAL_MS - (now - lastShotMs)
            if (waitMs > 0) delay(waitMs)
            if (!isScreenUnlockedAndAwake()) return@withContext null

            var result = requestScreenshotOnce()
            if (result == null) {
                // Brief single retry if Android reported INTERVAL_TIME_SHORT
                delay(380)
                if (isScreenUnlockedAndAwake()) {
                    result = requestScreenshotOnce()
                }
            }
            lastShotMs = SystemClock.uptimeMillis()
            result
        } finally {
            shotMutex.unlock()
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun requestScreenshotOnce(): CapturedFrame? =
        suspendCancellableCoroutine { cont ->
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    screenshotExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val frame = convertScreenshotResult(screenshot)
                            if (cont.isActive) cont.resume(frame)
                        }

                        override fun onFailure(errorCode: Int) {
                            Log.w(TAG, "takeScreenshot failed with errorCode=$errorCode")
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            } catch (e: Exception) {
                Log.e(TAG, "takeScreenshot exception", e)
                if (cont.isActive) cont.resume(null)
            }
        }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun convertScreenshotResult(screenshot: ScreenshotResult): CapturedFrame? {
        val hardwareBuffer = screenshot.hardwareBuffer
        return try {
            val hwBitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshot.colorSpace)
                ?: return null
            val swBitmap = try {
                hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
            } finally {
                hwBitmap.recycle()
            } ?: return null

            val origW = swBitmap.width
            val origH = swBitmap.height
            if (origW <= 0 || origH <= 0) {
                swBitmap.recycle()
                return null
            }

            // Keep up to 1440px short-side (native WQHD+) so small UI text strokes stay crisp
            val maxShortSide = 1440
            val shortSide = minOf(origW, origH)
            if (shortSide > maxShortSide) {
                val scale = maxShortSide.toFloat() / shortSide.toFloat()
                val targetW = (origW * scale).roundToInt().coerceAtLeast(1)
                val targetH = (origH * scale).roundToInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(swBitmap, targetW, targetH, true)
                swBitmap.recycle()
                CapturedFrame(
                    bitmap = scaled,
                    scaleX = origW.toFloat() / targetW.toFloat(),
                    scaleY = origH.toFloat() / targetH.toFloat()
                )
            } else {
                CapturedFrame(bitmap = swBitmap, scaleX = 1f, scaleY = 1f)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to convert HardwareBuffer screenshot", e)
            null
        } finally {
            try {
                hardwareBuffer.close()
            } catch (_: Exception) {}
        }
    }
}
