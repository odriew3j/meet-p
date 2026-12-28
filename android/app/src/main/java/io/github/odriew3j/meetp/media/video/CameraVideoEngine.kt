package io.github.odriew3j.meetp.media.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.os.SystemClock
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Captures camera frames as upright 320x240 JPEGs at about 10 fps.
 *
 * Only the latest frame is kept: on a slow device stale frames are dropped, never queued.
 * [start] and [stop] must be called on the main thread.
 */
@Singleton
class CameraVideoEngine @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }
    private val executor = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null

    @Volatile
    private var generation = 0
    private var lastFrameAt = 0L

    fun start(front: Boolean, onFrame: (ByteArray, Bitmap) -> Unit, onError: () -> Unit) {
        stop()
        val mine = generation
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (mine != generation) return@addListener
            runCatching {
                val cameras = future.get()
                val preferred =
                    if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                val other =
                    if (front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                val selector = if (cameras.hasCamera(preferred)) preferred else other
                val useCase = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(640, 480),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                ),
                            )
                            .build(),
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                useCase.setAnalyzer(executor) { image -> analyze(image, mine, onFrame) }
                owner.registry.currentState = Lifecycle.State.RESUMED
                cameras.bindToLifecycle(owner, selector, useCase)
                provider = cameras
                analysis = useCase
            }.onFailure { onError() }
        }, ContextCompat.getMainExecutor(context))
    }

    fun stop() {
        generation++
        analysis?.let {
            it.clearAnalyzer()
            provider?.unbind(it)
        }
        analysis = null
    }

    private fun analyze(image: ImageProxy, mine: Int, onFrame: (ByteArray, Bitmap) -> Unit) {
        image.use {
            val now = SystemClock.elapsedRealtime()
            if (mine != generation || now - lastFrameAt < FRAME_INTERVAL_MS) return
            lastFrameAt = now

            val source = image.toBitmap()
            val rotation = image.imageInfo.rotationDegrees
            val sideways = rotation % 180 != 0
            val width = if (sideways) source.height else source.width
            val height = if (sideways) source.width else source.height
            // Rotate upright, then center-crop into the fixed 320x240 frame.
            val scale = maxOf(WIDTH / width.toFloat(), HEIGHT / height.toFloat())
            val matrix = Matrix().apply {
                postTranslate(-source.width / 2f, -source.height / 2f)
                postRotate(rotation.toFloat())
                postScale(scale, scale)
                postTranslate(WIDTH / 2f, HEIGHT / 2f)
            }
            val output = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            Canvas(output).drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
            val jpeg = ByteArrayOutputStream()
            output.compress(Bitmap.CompressFormat.JPEG, QUALITY, jpeg)
            onFrame(jpeg.toByteArray(), output)
        }
    }

    private companion object {
        const val WIDTH = 320
        const val HEIGHT = 240
        const val QUALITY = 50
        const val FRAME_INTERVAL_MS = 100L
    }
}
