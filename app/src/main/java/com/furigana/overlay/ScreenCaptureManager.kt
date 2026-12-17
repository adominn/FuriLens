package com.furigana.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class CapturedFrame(
    val bitmap: Bitmap,
    val scaleX: Float,
    val scaleY: Float
)

/**
 * Manages Android MediaProjection + ImageReader capture.
 *
 * Android 14+ compliant: creates VirtualDisplay EXACTLY ONCE per MediaProjection session
 * and uses virtualDisplay.resize() + virtualDisplay.setSurface() on rotation/size changes
 * (never calling createVirtualDisplay() twice, which throws SecurityException on Android 14+).
 */
class ScreenCaptureManager(
    private val context: Context,
    private val mediaProjection: MediaProjection,
    private val onProjectionStopped: () -> Unit
) {
    companion object {
        private const val TAG = "FuriLensCapture"
        private const val FINGERPRINT_SIZE = FrameDiffDetector.FRAME_SIZE

        fun computeFingerprint(bitmap: Bitmap): ByteArray {
            val scaled = Bitmap.createScaledBitmap(bitmap, FINGERPRINT_SIZE, FINGERPRINT_SIZE, false)
            val pixels = IntArray(FINGERPRINT_SIZE * FINGERPRINT_SIZE)
            scaled.getPixels(pixels, 0, FINGERPRINT_SIZE, 0, 0, FINGERPRINT_SIZE, FINGERPRINT_SIZE)
            if (scaled !== bitmap) scaled.recycle()

            val luma = ByteArray(pixels.size)
            for (i in pixels.indices) {
                val p = pixels[i]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                luma[i] = ((r * 77 + g * 150 + b * 29) shr 8).toByte()
            }
            return luma
        }

        fun hasSignificantChange(
            prev: ByteArray?,
            curr: ByteArray,
            globalThreshold: Float = 3.5f,
            tileThreshold: Float = 9.0f
        ): Boolean =
            FrameDiffDetector.hasChange(
                prev = prev,
                curr = curr,
                globalThreshold = globalThreshold,
                tileThreshold = tileThreshold
            )
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handlerThread = HandlerThread("FuriLensCapture").apply { start() }
    private val handler = Handler(handlerThread.looper)

    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null

    private var screenWidth = 0
    private var screenHeight = 0
    private var captureWidth = 0
    private var captureHeight = 0
    private var densityDpi = 0

    @Volatile
    private var released = false

    @Volatile
    private var eventDrivenEnabled = false

    @Volatile
    private var suppressEvents = false

    @Volatile
    private var onScreenChangedCallback: (() -> Unit)? = null

    @Volatile
    private var lastEventFingerprint: ByteArray? = null
    private var lastEventCheckMs = 0L
    private val readerLock = Any()
    private val cacheLock = Any()
    private var cachedFrame: CapturedFrame? = null

    val isAlive: Boolean
        get() = !released && virtualDisplay != null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection stopped by system/user")
            release()
            onProjectionStopped()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (!released && width > 0 && height > 0) {
                resizeDisplayIfNeeded(width, height)
            }
        }
    }

    init {
        mediaProjection.registerCallback(projectionCallback, handler)
        initVirtualDisplayOnce()
    }

    fun setEventDrivenListener(enabled: Boolean, onChanged: (() -> Unit)? = null) {
        eventDrivenEnabled = enabled
        onScreenChangedCallback = if (enabled) onChanged else null
        lastEventFingerprint = null
        if (enabled) {
            drainReaderAsync()
        }
    }

    fun setSuppressEvents(suppress: Boolean) {
        suppressEvents = suppress
        if (!suppress && eventDrivenEnabled) {
            drainReaderAsync()
        }
    }

    fun resetEventFingerprint() {
        lastEventFingerprint = null
        if (eventDrivenEnabled) {
            drainReaderAsync()
        }
    }

    fun updateEventFingerprint(fp: ByteArray) {
        lastEventFingerprint = fp
    }

    private fun drainReaderAsync() {
        handler.post {
            synchronized(readerLock) {
                try {
                    imageReader?.acquireLatestImage()?.close()
                } catch (_: Exception) {}
            }
        }
    }

    private fun readDisplaySize(): Triple<Int, Int, Int> {
        val dpi = context.resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            Triple(bounds.width(), bounds.height(), dpi)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            Triple(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
        }
    }

    private fun computeCaptureDims(w: Int, h: Int): Pair<Int, Int> {
        // Keep up to 1440px short-side (native WQHD+) so small caption kanji stay crisp
        val maxShortSide = 1440
        val shortSide = minOf(w, h)
        val scale = if (shortSide > maxShortSide) maxShortSide.toFloat() / shortSide else 1f
        val cw = (w * scale).roundToInt().coerceAtLeast(1)
        val ch = (h * scale).roundToInt().coerceAtLeast(1)
        return Pair(cw, ch)
    }

    private fun createConfiguredReader(cw: Int, ch: Int): ImageReader {
        val reader = ImageReader.newInstance(cw, ch, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ r ->
            if (released) return@setOnImageAvailableListener
            if (!eventDrivenEnabled) return@setOnImageAvailableListener

            val now = SystemClock.uptimeMillis()
            if (suppressEvents || (now - lastEventCheckMs < 110L)) {
                synchronized(readerLock) {
                    try { r.acquireLatestImage()?.close() } catch (_: Exception) {}
                }
                return@setOnImageAvailableListener
            }
            lastEventCheckMs = now

            val frame = acquireBitmapFromReader(r) ?: return@setOnImageAvailableListener
            val fp = computeFingerprint(frame.bitmap)
            synchronized(cacheLock) {
                cachedFrame?.bitmap?.recycle()
                cachedFrame = frame
            }
            if (FrameDiffDetector.hasChange(lastEventFingerprint, fp)) {
                lastEventFingerprint = fp
                onScreenChangedCallback?.invoke()
            }
        }, handler)
        return reader
    }

    @Synchronized
    private fun initVirtualDisplayOnce() {
        if (released || virtualDisplay != null) return
        val (w, h, dpi) = readDisplaySize()
        if (w <= 0 || h <= 0) return

        val (cw, ch) = computeCaptureDims(w, h)
        screenWidth = w
        screenHeight = h
        captureWidth = cw
        captureHeight = ch
        densityDpi = dpi

        val reader = createConfiguredReader(cw, ch)
        imageReader = reader
        try {
            virtualDisplay = mediaProjection.createVirtualDisplay(
                "FuriLensDisplay",
                cw,
                ch,
                dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create initial VirtualDisplay", e)
            release()
            onProjectionStopped()
        }
    }

    /**
     * Safely resizes the existing VirtualDisplay and swaps its ImageReader surface on
     * orientation or window-size changes — NEVER calls createVirtualDisplay() a second time!
     */
    @Synchronized
    fun ensureDisplayReady() {
        if (released) return
        val (w, h, _) = readDisplaySize()
        if (w > 0 && h > 0) {
            resizeDisplayIfNeeded(w, h)
        }
    }

    @Synchronized
    private fun resizeDisplayIfNeeded(newW: Int, newH: Int) {
        if (released) return
        val vd = virtualDisplay ?: return
        if (newW == screenWidth && newH == screenHeight && imageReader != null) return

        val dpi = context.resources.displayMetrics.densityDpi
        val (newCw, newCh) = computeCaptureDims(newW, newH)
        Log.i(TAG, "Resizing VirtualDisplay: ${screenWidth}x${screenHeight} -> ${newW}x${newH} (capture ${newCw}x${newCh})")

        try {
            val newReader = createConfiguredReader(newCw, newCh)
            val oldReader: ImageReader?
            synchronized(readerLock) {
                screenWidth = newW
                screenHeight = newH
                captureWidth = newCw
                captureHeight = newCh
                densityDpi = dpi
                oldReader = imageReader
                imageReader = newReader
            }
            synchronized(cacheLock) {
                cachedFrame?.bitmap?.recycle()
                cachedFrame = null
            }
            lastEventFingerprint = null

            vd.resize(newCw, newCh, dpi)
            vd.setSurface(newReader.surface)

            // Close old reader safely after surface swap
            handler.post {
                synchronized(readerLock) {
                    try { oldReader?.close() } catch (_: Exception) {}
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error resizing VirtualDisplay", e)
        }
    }

    suspend fun captureLatestFrame(): CapturedFrame? = withContext(Dispatchers.Default) {
        if (released || virtualDisplay == null) return@withContext null
        ensureDisplayReady()

        for (attempt in 0 until 4) {
            val reader = synchronized(readerLock) { imageReader } ?: return@withContext null
            val captured = acquireBitmapFromReader(reader)
            if (captured != null) {
                return@withContext captured
            }
            delay(30)
        }

        synchronized(cacheLock) {
            val cached = cachedFrame
            if (cached != null && !cached.bitmap.isRecycled) {
                val copy = cached.bitmap.copy(Bitmap.Config.ARGB_8888, false)
                return@withContext CapturedFrame(copy, cached.scaleX, cached.scaleY)
            }
        }
        null
    }

    private fun acquireBitmapFromReader(reader: ImageReader): CapturedFrame? = synchronized(readerLock) {
        if (released || reader !== imageReader) return@synchronized null
        val cw = captureWidth
        val ch = captureHeight
        val sw = screenWidth
        val sh = screenHeight
        if (cw <= 0 || ch <= 0) return@synchronized null

        val image = try {
            reader.acquireLatestImage()
        } catch (_: IllegalStateException) {
            null
        } ?: return@synchronized null

        return@synchronized try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * cw

            val rawWidth = cw + rowPadding / pixelStride
            val fullBitmap = Bitmap.createBitmap(rawWidth, ch, Bitmap.Config.ARGB_8888)
            fullBitmap.copyPixelsFromBuffer(buffer)

            val cropped = if (rawWidth != cw) {
                Bitmap.createBitmap(fullBitmap, 0, 0, cw, ch).also {
                    fullBitmap.recycle()
                }
            } else {
                fullBitmap
            }

            val scaleX = sw.toFloat() / cw.toFloat()
            val scaleY = sh.toFloat() / ch.toFloat()
            CapturedFrame(cropped, scaleX, scaleY)
        } catch (_: Exception) {
            null
        } finally {
            image.close()
        }
    }

    @Synchronized
    fun release() {
        if (released) return
        released = true
        eventDrivenEnabled = false
        onScreenChangedCallback = null
        synchronized(cacheLock) {
            cachedFrame?.bitmap?.recycle()
            cachedFrame = null
        }
        try {
            mediaProjection.unregisterCallback(projectionCallback)
        } catch (_: Exception) {}
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {}
        virtualDisplay = null
        synchronized(readerLock) {
            try { imageReader?.close() } catch (_: Exception) {}
            imageReader = null
        }
        try {
            mediaProjection.stop()
        } catch (_: Exception) {}
        handlerThread.quitSafely()
    }
}
