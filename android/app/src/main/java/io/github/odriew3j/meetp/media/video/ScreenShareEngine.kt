package io.github.odriew3j.meetp.media.video

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Mirrors the screen into 640x360 JPEG frames. The virtual display keeps the aspect
 * ratio and letterboxes by itself, so the picture is never stretched.
 *
 * Call [prepare], start the foreground service, and the service calls [onForegroundReady]:
 * Android only hands out a projection to an app that already runs a mediaProjection service.
 */
@Singleton
class ScreenShareEngine @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val main = Handler(Looper.getMainLooper())
    private var pending: (() -> Unit)? = null
    private var release: (() -> Unit)? = null

    val isActive: Boolean get() = pending != null || release != null

    fun prepare(
        resultCode: Int,
        data: Intent,
        onFrame: (ByteArray) -> Unit,
        onStarted: () -> Unit,
        onStopped: () -> Unit,
    ) {
        stop()
        pending = {
            runCatching { capture(resultCode, data, onFrame, onStopped) }
                .onSuccess { onStarted() }
                .onFailure {
                    stop()
                    onStopped()
                }
        }
    }

    fun onForegroundReady() {
        val start = pending ?: return
        pending = null
        start()
    }

    fun stop() {
        pending = null
        val cleanup = release ?: return
        release = null
        cleanup()
    }

    private fun capture(
        resultCode: Int,
        data: Intent,
        onFrame: (ByteArray) -> Unit,
        onStopped: () -> Unit,
    ) {
        val manager = context.getSystemService(MediaProjectionManager::class.java)
        val projection = checkNotNull(manager.getMediaProjection(resultCode, data))
        val thread = HandlerThread("screen-share").apply { start() }
        val worker = Handler(thread.looper)
        val reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 2)
        var display: VirtualDisplay? = null
        var lastJpeg: ByteArray? = null
        var lastSentAt = 0L

        // A still screen produces no new images, so repeat the last one for late viewers.
        val repeat = object : Runnable {
            override fun run() {
                if (SystemClock.elapsedRealtime() - lastSentAt >= REPEAT_MS) lastJpeg?.let(onFrame)
                worker.postDelayed(this, REPEAT_MS)
            }
        }
        val callback = object : MediaProjection.Callback() {
            // Fired when the user stops sharing from the system UI.
            override fun onStop() {
                if (release != null) {
                    stop()
                    onStopped()
                }
            }
        }

        release = {
            projection.unregisterCallback(callback)
            worker.post {
                worker.removeCallbacksAndMessages(null)
                display?.release()
                reader.close()
                projection.stop()
                thread.quitSafely()
            }
        }
        projection.registerCallback(callback, main)

        reader.setOnImageAvailableListener({ source ->
            source.acquireLatestImage()?.use { image ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastSentAt < FRAME_MS) return@use
                lastSentAt = now
                val plane = image.planes[0]
                val padded = Bitmap.createBitmap(
                    plane.rowStride / plane.pixelStride,
                    HEIGHT,
                    Bitmap.Config.ARGB_8888,
                )
                padded.copyPixelsFromBuffer(plane.buffer)
                val frame = Bitmap.createBitmap(padded, 0, 0, WIDTH, HEIGHT)
                val output = ByteArrayOutputStream()
                frame.compress(Bitmap.CompressFormat.JPEG, QUALITY, output)
                lastJpeg = output.toByteArray().also(onFrame)
            }
        }, worker)

        display = projection.createVirtualDisplay(
            "meetp-share",
            WIDTH,
            HEIGHT,
            context.resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            worker,
        )
        worker.postDelayed(repeat, REPEAT_MS)
    }

    private companion object {
        const val WIDTH = 640
        const val HEIGHT = 360
        const val QUALITY = 50
        const val FRAME_MS = 100L
        const val REPEAT_MS = 1_000L
    }
}
