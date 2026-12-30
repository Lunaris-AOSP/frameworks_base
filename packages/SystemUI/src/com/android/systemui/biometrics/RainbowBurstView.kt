/*
 * Copyright (C) 2024-2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.biometrics

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BLASTBufferQueue
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RenderNode
import android.graphics.Shader
import android.hardware.HardwareBuffer
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import android.view.Choreographer
import android.view.RoundedCorner
import android.view.Surface
import android.view.SurfaceControl
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManagerGlobal
import android.window.ScreenCaptureInternal
import android.window.ScreenCaptureInternal.ScreenshotHardwareBuffer
import com.android.systemui.surfaceeffects.ripple.RainbowBurstShader
import java.util.function.ObjIntConsumer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

internal class RainbowBurstView(context: Context) : View(context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val preDrawListener = ViewTreeObserver.OnPreDrawListener { onPreDraw() }
    private val setupTimeout = Runnable { finish(success = false) }
    private val deadline = Runnable { finish(success = true) }

    private var session: Session? = null
    private var onEnd: Runnable? = null
    private var onFailure: Runnable? = null
    private var originX = 0f
    private var originY = 0f
    private var sensorRadius = 0f
    private var durationMs = RainbowBurstShader.DURATION_MS
    private var highFrameRate = false
    private var played = false

    @Volatile
    var drawnProgress = 0f
        private set

    init {
        isFocusable = false
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun play(
        x: Float,
        y: Float,
        sensorRadiusPx: Float,
        durationMs: Long = RainbowBurstShader.DURATION_MS,
        highFrameRate: Boolean = false,
        onEnd: Runnable?,
        onFailure: Runnable?,
    ) {
        check(!played) { "Use a new RainbowBurstView for each animation" }
        played = true
        this.onEnd = onEnd
        this.onFailure = onFailure
        originX = x
        originY = y
        sensorRadius = sensorRadiusPx
        this.highFrameRate = highFrameRate
        this.durationMs = max(1L, (durationMs * ValueAnimator.getDurationScale()).roundToLong())

        if (!ValueAnimator.areAnimatorsEnabled() || !isHardwareAccelerated) {
            finish(success = false)
            return
        }
        mainHandler.postDelayed(setupTimeout, SETUP_TIMEOUT_MS)
        mainHandler.postDelayed(deadline, this.durationMs + DEADLINE_GRACE_MS)
        viewTreeObserver.addOnPreDrawListener(preDrawListener)
        invalidate()
    }

    fun cancel() {
        mainHandler.removeCallbacks(setupTimeout)
        mainHandler.removeCallbacks(deadline)
        viewTreeObserver.removeOnPreDrawListener(preDrawListener)
        onEnd = null
        onFailure = null
        session?.stop()
    }

    private fun finish(success: Boolean) {
        val callback = if (success) onEnd else onFailure
        cancel()
        callback?.run()
    }

    private fun resolveCornerRadius(viewWidth: Int): Float {
        val insets = rootWindowInsets
        val topLeft = insets?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0
        val bottomLeft = insets?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0
        val radius = max(topLeft, bottomLeft)
        return if (radius > 0) radius.toFloat() else viewWidth * RainbowBurstShader.DEFAULT_CORNER_RATIO
    }

    private fun onPreDraw(): Boolean {
        if (onEnd == null && onFailure == null) return true
        val currentSession = session
        if (currentSession != null) {
            val location = IntArray(2)
            getLocationOnScreen(location)
            val currentDisplay = display
            if (
                width != currentSession.viewWidth ||
                    height != currentSession.viewHeight ||
                    location[0] != currentSession.crop.left ||
                    location[1] != currentSession.crop.top ||
                    currentDisplay == null ||
                    currentDisplay.displayId != currentSession.displayId ||
                    currentDisplay.rotation != currentSession.rotation
            ) {
                finish(success = true)
            }
            return true
        }
        val root = viewRootImpl
        if (root == null || width <= 0 || height <= 0 || !root.surfaceControl.isValid) {
            return true
        }
        try {
            val newSession = Session(root.surfaceControl, resolveCornerRadius(width))
            session = newSession
            newSession.start()
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to start rainbow burst surface", t)
            finish(success = false)
        }
        return true
    }

    override fun onDetachedFromWindow() {
        cancel()
        super.onDetachedFromWindow()
    }

    private inner class Session(
        rootSurfaceControl: SurfaceControl,
        private val cornerRadius: Float,
    ) : Choreographer.FrameCallback {
        val viewWidth = width
        val viewHeight = height
        val crop: Rect
        val displayId: Int
        val rotation: Int

        private val surfacePosition = IntArray(2)
        private val localOriginX: Float
        private val localOriginY: Float
        private val requestedFrameRate: Float
        private val parent: SurfaceControl
        private val thread = HandlerThread(TAG)
        private val captureConsumer = ObjIntConsumer<ScreenshotHardwareBuffer> { cap, status ->
            onCapture(cap, status)
        }
        private val shaderMatrix = Matrix()

        private var handler: Handler? = null
        @Volatile private var stopped = false
        private var layer: SurfaceControl? = null
        private var bufferQueue: BLASTBufferQueue? = null
        private var surface: Surface? = null
        private var renderer: HardwareRenderer? = null
        private var renderNode: RenderNode? = null
        private var shader: RainbowBurstShader? = null
        private var paint: Paint? = null
        private var captureArgs: ScreenCaptureInternal.CaptureArgs? = null
        private var choreographer: Choreographer? = null

        private var firstFrame = true
        private var firstFrameNs = 0L
        private var lastDrawNs = 0L
        private var backgroundReady = false
        private var lastBackgroundNs = 0L
        private var pendingBuffer: HardwareBuffer? = null
        private var pendingColorSpace: ColorSpace? = null
        private var currentBitmap: Bitmap? = null
        private var drawnBitmap: Bitmap? = null
        private val retiredBitmaps = ArrayList<Bitmap>(2)
        private var captureInFlight = false
        private var captureFailed = false
        private var cleaned = false

        init {
            val location = IntArray(2)
            getLocationOnScreen(location)
            crop = Rect(location[0], location[1], location[0] + viewWidth, location[1] + viewHeight)
            getLocationInSurface(surfacePosition)
            localOriginX = originX - location[0]
            localOriginY = originY - location[1]

            val currentDisplay = display ?: throw IllegalStateException("Display unavailable")
            displayId = currentDisplay.displayId
            rotation = currentDisplay.rotation
            var refreshRate = 60f
            if (highFrameRate) {
                val currentMode = currentDisplay.mode
                for (mode in currentDisplay.supportedModes) {
                    if (
                        mode.physicalWidth == currentMode.physicalWidth &&
                            mode.physicalHeight == currentMode.physicalHeight
                    ) {
                        refreshRate = max(refreshRate, mode.refreshRate)
                    }
                }
            }
            requestedFrameRate = refreshRate
            parent = SurfaceControl(rootSurfaceControl, TAG)
        }

        fun start() {
            thread.start()
            handler = Handler(thread.looper).also { it.post { initialize() } }
        }

        @Synchronized
        fun stop() {
            if (stopped) return
            stopped = true
            layer?.let { currentLayer ->
                SurfaceControl.Transaction().use { tx -> tx.hide(currentLayer).apply() }
            }
            val currentHandler = handler
            if (currentHandler != null) {
                currentHandler.post { cleanup() }
            } else {
                parent.release()
            }
        }

        private fun initialize() {
            try {
                val builtLayer: SurfaceControl
                synchronized(this) {
                    if (stopped) return
                    builtLayer =
                        SurfaceControl.Builder()
                            .setName(TAG)
                            .setParent(parent)
                            .setBLASTLayer()
                            .setHidden(true)
                            .build()
                    layer = builtLayer
                    SurfaceControl.Transaction().use { tx ->
                        tx.setLayer(builtLayer, 1)
                            .setPosition(
                                builtLayer,
                                surfacePosition[0].toFloat(),
                                surfacePosition[1].toFloat(),
                            )
                            .setWindowCrop(builtLayer, viewWidth, viewHeight)
                            .apply()
                    }
                }

                val queue = BLASTBufferQueue(TAG, false)
                queue.update(builtLayer, viewWidth, viewHeight, PixelFormat.RGBA_8888)
                bufferQueue = queue

                val blastSurface = queue.createSurface()
                blastSurface.setFrameRate(
                    requestedFrameRate,
                    Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                    Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS,
                )
                surface = blastSurface

                val node =
                    RenderNode(TAG).apply {
                        setPosition(0, 0, viewWidth, viewHeight)
                        setClipToBounds(true)
                        setForceDarkAllowed(false)
                    }
                renderNode = node

                renderer =
                    HardwareRenderer().apply {
                        setContentRoot(node)
                        setSurface(blastSurface, true)
                        setLightSourceAlpha(0f, 0f)
                        setLightSourceGeometry(0f, 0f, 0f, 0f)
                    }

                val burstShader =
                    RainbowBurstShader().apply {
                        setGeometry(
                            viewWidth.toFloat(),
                            viewHeight.toFloat(),
                            localOriginX,
                            localOriginY,
                            sensorRadius,
                            cornerRadius,
                        )
                        setProgress(0f)
                    }
                shader = burstShader
                paint = Paint().apply { this.shader = burstShader }

                val frameScale = min(1f, TEXTURE_LIMIT / max(viewWidth, viewHeight).toFloat())
                captureArgs =
                    ScreenCaptureInternal.CaptureArgs.Builder()
                        .setSourceCrop(crop)
                        .setFrameScale(frameScale)
                        .setPixelFormat(PixelFormat.RGBA_8888)
                        .setExcludeLayers(arrayOf(builtLayer))
                        .build()

                requestBackground()
                choreographer = Choreographer.getInstance().also { it.postFrameCallback(this) }
            } catch (t: Throwable) {
                fail(t)
            } finally {
                if (stopped) cleanup()
            }
        }

        @Synchronized
        private fun onCapture(capture: ScreenshotHardwareBuffer?, status: Int) {
            val buffer = capture?.hardwareBuffer
            captureInFlight = false
            if (stopped || cleaned || status != 0 || buffer == null) {
                buffer?.close()
                if (!stopped && !cleaned) captureFailed = true
                return
            }
            pendingBuffer?.close()
            pendingBuffer = buffer
            pendingColorSpace = capture.colorSpace
        }

        @Throws(RemoteException::class)
        private fun requestBackground() {
            synchronized(this) {
                if (stopped || captureInFlight) return
                captureInFlight = true
            }
            val args = captureArgs ?: return
            val wm =
                WindowManagerGlobal.getWindowManagerService()
                    ?: throw IllegalStateException("WindowManagerService unavailable")
            wm.captureDisplay(
                displayId,
                args,
                ScreenCaptureInternal.ScreenCaptureListener(captureConsumer),
            )
        }

        private fun updateBackground() {
            val buffer: HardwareBuffer?
            val colorSpace: ColorSpace?
            synchronized(this) {
                if (captureFailed) throw IllegalStateException("Live background unavailable")
                buffer = pendingBuffer
                colorSpace = pendingColorSpace
                pendingBuffer = null
                pendingColorSpace = null
            }
            if (buffer == null) return
            val bitmap =
                try {
                    Bitmap.wrapHardwareBuffer(buffer, colorSpace)
                } finally {
                    buffer.close()
                }
            if (bitmap == null) return

            val bitmapShader =
                BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
                    shaderMatrix.setScale(
                        viewWidth.toFloat() / bitmap.width.toFloat(),
                        viewHeight.toFloat() / bitmap.height.toFloat(),
                    )
                    setLocalMatrix(shaderMatrix)
                }
            shader?.setContentShader(bitmapShader)
            currentBitmap?.let { previous ->
                if (previous !== drawnBitmap && !previous.isRecycled) {
                    previous.recycle()
                }
            }
            currentBitmap = bitmap
            backgroundReady = true
            lastBackgroundNs = System.nanoTime()
        }

        override fun doFrame(frameTimeNanos: Long) {
            if (stopped) return
            try {
                if (!backgroundReady) {
                    updateBackground()
                    requestBackground()
                    if (!backgroundReady) {
                        choreographer?.postFrameCallback(this)
                        return
                    }
                }

                if (firstFrame) {
                    firstFrameNs = frameTimeNanos
                }
                val elapsedNs = max(0L, frameTimeNanos - firstFrameNs)
                val progress = min(1f, elapsedNs / (durationMs * 1_000_000f))

                val shouldDraw =
                    highFrameRate ||
                        firstFrame ||
                        progress >= 1f ||
                        frameTimeNanos - lastDrawNs >= FRAME_60HZ_NS

                if (!shouldDraw) {
                    choreographer?.postFrameCallback(this)
                    return
                }

                if (!firstFrame) {
                    updateBackground()
                    if (System.nanoTime() - lastBackgroundNs > SETUP_TIMEOUT_MS * 1_000_000L) {
                        throw IllegalStateException("Live background capture stalled")
                    }
                }
                if (progress < 1f) {
                    requestBackground()
                }

                lastDrawNs = frameTimeNanos
                val activeShader = shader ?: return
                val activePaint = paint ?: return
                val activeNode = renderNode ?: return
                val activeRenderer = renderer ?: return

                val previousDrawn = drawnBitmap
                val activeBitmap = currentBitmap
                activeShader.setProgress(progress)
                drawnProgress = progress
                val canvas = activeNode.beginRecording(viewWidth, viewHeight)
                canvas.drawRect(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat(), activePaint)
                activeNode.endRecording()

                val request = activeRenderer.createRenderRequest().setVsyncTime(frameTimeNanos)
                if (firstFrame) request.setWaitForPresent(true)
                request.syncAndDraw()

                for (i in retiredBitmaps.indices) {
                    if (!retiredBitmaps[i].isRecycled) retiredBitmaps[i].recycle()
                }
                retiredBitmaps.clear()
                if (previousDrawn != null && previousDrawn !== activeBitmap) {
                    retiredBitmaps.add(previousDrawn)
                }
                drawnBitmap = activeBitmap

                if (firstFrame) {
                    firstFrame = false
                    synchronized(this) {
                        if (!stopped) {
                            layer?.let { currentLayer ->
                                SurfaceControl.Transaction().use { tx ->
                                    tx.show(currentLayer).apply()
                                }
                            }
                        }
                    }
                    mainHandler.post {
                        if (!stopped) mainHandler.removeCallbacks(setupTimeout)
                    }
                }

                if (progress < 1f) {
                    choreographer?.postFrameCallback(this)
                } else {
                    mainHandler.post { if (!stopped) finish(success = true) }
                }
            } catch (t: Throwable) {
                fail(t)
            }
        }

        private fun fail(t: Throwable) {
            Log.w(TAG, "Rainbow burst backdrop unavailable; using overlay fallback", t)
            mainHandler.post { if (!stopped) finish(success = false) }
            cleanup()
        }

        private fun cleanup() {
            choreographer?.removeFrameCallback(this)
            choreographer = null

            renderer?.destroy()
            renderer = null
            renderNode = null
            paint = null
            shader = null

            currentBitmap?.let { if (!it.isRecycled) it.recycle() }
            currentBitmap = null
            drawnBitmap?.let { if (!it.isRecycled) it.recycle() }
            drawnBitmap = null
            for (i in retiredBitmaps.indices) {
                if (!retiredBitmaps[i].isRecycled) retiredBitmaps[i].recycle()
            }
            retiredBitmaps.clear()

            surface?.release()
            surface = null

            bufferQueue?.destroy()
            bufferQueue = null

            synchronized(this) {
                layer?.let { currentLayer ->
                    SurfaceControl.Transaction().use { tx -> tx.remove(currentLayer).apply() }
                    currentLayer.release()
                    layer = null
                }
                pendingBuffer?.close()
                pendingBuffer = null
                pendingColorSpace = null
                if (!cleaned) {
                    parent.release()
                    cleaned = true
                }
            }
            thread.quitSafely()
        }
    }

    companion object {
        private const val TAG = "RainbowBurstView"
        private const val SETUP_TIMEOUT_MS = 250L
        private const val DEADLINE_GRACE_MS = 120L
        private const val TEXTURE_LIMIT = 2048f
        private const val FRAME_60HZ_NS = 15_000_000L
    }
}
