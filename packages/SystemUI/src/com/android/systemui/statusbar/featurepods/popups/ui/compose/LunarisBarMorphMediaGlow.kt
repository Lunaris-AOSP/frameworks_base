/*
 * Copyright (C) 2026 Lunaris AOSP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.statusbar.featurepods.popups.ui.compose

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.LruCache
import android.view.Display
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val NO_VIBRANT_COLOR = 0
private const val ARTWORK_SAMPLE_SIZE = 24
private const val WAVE_DURATION_MS = 1150f
private const val ACCENT_TRANSITION_MS = 500f
private const val LIVENESS_TRANSITION_MS = 600f
private const val PAUSE_GRACE_MS = 700L

private val morphGlowColors = LruCache<String, Int>(32)

@Composable
internal fun LunarisBarMorphMediaGlow(
    artwork: Drawable?,
    trackKey: String,
    isPlaying: Boolean,
    reducedMotion: Boolean,
    darkSurface: Boolean,
    fallbackColor: Color,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val renderer = remember { MorphMediaGlowRenderer() }
    val artworkKey =
        remember(trackKey, artwork) {
            artwork?.let {
                val id =
                    (it as? BitmapDrawable)?.bitmap?.takeUnless { bmp -> bmp.isRecycled }?.generationId
                        ?: System.identityHashCode(it)
                "$trackKey#$id"
            }
        }
    val cachedColor = remember(artworkKey) { artworkKey?.let { morphGlowColors.get(it) } }
    var extractedColor by remember(artworkKey) { mutableStateOf(cachedColor) }

    LaunchedEffect(artworkKey) {
        if (artwork == null || artworkKey == null) {
            extractedColor = NO_VIBRANT_COLOR
            return@LaunchedEffect
        }
        if (extractedColor != null) return@LaunchedEffect
        val resolved =
            withContext(Dispatchers.Default) {
                runCatching { extractVibrantGlowColor(artwork) }.getOrDefault(NO_VIBRANT_COLOR)
            }
        morphGlowColors.put(artworkKey, resolved)
        extractedColor = resolved
    }

    val fallbackArgb = fallbackColor.toArgb()
    val resolvedAccent =
        when (val color = extractedColor) {
            null -> null
            NO_VIBRANT_COLOR -> fallbackArgb
            else -> color
        }

    val animate = !reducedMotion && ValueAnimator.areAnimatorsEnabled()
    val frameNanos = remember { mutableLongStateOf(0L) }
    val bindVersion = remember { mutableIntStateOf(0) }

    LaunchedEffect(trackKey, resolvedAccent, isPlaying, fallbackArgb) {
        renderer.bind(
            trackKey = trackKey,
            accentColor = resolvedAccent,
            fallbackColor = fallbackArgb,
            isPlaying = isPlaying,
            now = SystemClock.uptimeMillis(),
        )
        bindVersion.intValue++
    }

    LaunchedEffect(animate, view) {
        if (!animate) {
            renderer.resetFrameClock()
            bindVersion.intValue++
            return@LaunchedEffect
        }
        while (true) {
            if (view.isShown && view.display?.state == Display.STATE_ON) {
                withFrameNanos { frameNanos.longValue = it }
            } else {
                renderer.resetFrameClock()
                delay(250)
            }
        }
    }

    Canvas(modifier = modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        frameNanos.longValue
        bindVersion.intValue
        val now = SystemClock.uptimeMillis()
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val save = native.save()
            native.clipRect(0f, 0f, size.width, size.height)
            renderer.draw(
                canvas = native,
                width = size.width,
                height = size.height,
                now = now,
                animate = animate,
                density = density,
                darkSurface = darkSurface,
                isRtl = isRtl,
            )
            native.restoreToCount(save)
        }
    }
}

private class MorphMediaGlowRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hsv = FloatArray(3)
    private val toneHsv = FloatArray(3)
    private val tones = IntArray(3)
    private val blobColors = IntArray(3)
    private val blobStops = floatArrayOf(0f, 0.55f, 1f)
    private val waveColors = IntArray(5)
    private val waveStops = FloatArray(5)
    private val phase = FloatArray(3)
    private val rates = floatArrayOf(0.55f, 0.80f, 0.65f)
    private val lanes = floatArrayOf(0.16f, 0.52f, 0.86f)
    private val radiiX = floatArrayOf(0.50f, 0.42f, 0.50f)
    private val radiiY = floatArrayOf(0.46f, 0.34f, 0.44f)
    private val peaks = floatArrayOf(0.95f, 0.55f, 0.90f)
    private val blobs = arrayOfNulls<Shader>(3)
    private var base: Shader? = null
    private var shaderAccent = 0
    private var shaderHeight = 0f
    private var shaderDarkSurface = true

    private var trackKey: String? = null
    private var primed = false
    private var colorPrimed = false
    private var waveStart = -1150L
    private var accentStart = -500L
    private var accentFrom = AndroidColor.WHITE
    private var accentTo = AndroidColor.WHITE
    private var playing = false
    private var pauseStart = 0L
    private var liveFrom = 1f
    private var liveStart = 0L
    private var lastFrame = 0L

    fun bind(
        trackKey: String,
        accentColor: Int?,
        fallbackColor: Int,
        isPlaying: Boolean,
        now: Long,
    ) {
        val trackChanged = primed && this.trackKey != trackKey
        if (trackChanged) {
            waveStart = now
            this.trackKey = trackKey
        } else if (!primed) {
            waveStart = now - WAVE_DURATION_MS.toLong()
            this.trackKey = trackKey
        }

        if (!colorPrimed) {
            val target = accentColor ?: fallbackColor
            accentFrom = target
            accentTo = target
            accentStart = now - ACCENT_TRANSITION_MS.toLong()
            if (accentColor != null) colorPrimed = true
        } else if (accentColor != null && accentTo != accentColor) {
            accentFrom = currentAccent(now)
            accentTo = accentColor
            accentStart = now
        }

        if (!primed || playing != isPlaying) {
            liveFrom = if (primed) liveness(now) else if (isPlaying) 1f else 0f
            liveStart = now
            pauseStart = if (isPlaying) 0L else now
            playing = isPlaying
        }
        primed = true
    }

    fun resetFrameClock() {
        lastFrame = 0L
    }

    private fun liveness(now: Long): Float {
        val start = if (playing) liveStart else pauseStart + PAUSE_GRACE_MS
        val t = ease(((now - start) / LIVENESS_TRANSITION_MS).coerceIn(0f, 1f))
        return liveFrom + ((if (playing) 1f else 0f) - liveFrom) * t
    }

    private fun currentAccent(now: Long): Int =
        blendArgb(
            accentFrom,
            accentTo,
            ease(((now - accentStart) / ACCENT_TRANSITION_MS).coerceIn(0f, 1f)),
        )

    fun draw(
        canvas: AndroidCanvas,
        width: Float,
        height: Float,
        now: Long,
        animate: Boolean,
        density: Float,
        darkSurface: Boolean,
        isRtl: Boolean,
    ) {
        val dt =
            if (lastFrame == 0L || !animate) 0f
            else ((now - lastFrame) / 1000f).coerceIn(0f, 0.05f)
        lastFrame = now
        val live = if (animate) liveness(now) else if (playing) 1f else 0f
        val glow = 0.72f + 0.28f * live
        val tone = if (animate) currentAccent(now) else accentTo
        if (
            base == null ||
                shaderAccent != tone ||
                shaderHeight != height ||
                shaderDarkSurface != darkSurface
        ) {
            buildShaders(tone, height, darkSurface)
        }
        paint.shader = base
        paint.alpha = (255 * glow).roundToInt()
        canvas.drawRect(0f, height * 0.4f, width, height, paint)
        for (i in phase.indices) {
            if (animate) {
                phase[i] =
                    (phase[i] + rates[i] * dt * (0.15f + 0.85f * live)) %
                        (2f * Math.PI.toFloat())
            }
            val p = phase[i]
            val breathe = sin(3f * p + i * 2f) * 0.18f + 0.82f
            val save = canvas.save()
            canvas.translate(
                (lanes[i] + sin(p) * 0.12f) * width,
                height * (0.95f - sin(p * 2f + i) * 0.07f),
            )
            canvas.scale(radiiX[i] * width * breathe, radiiY[i] * height * breathe)
            paint.shader = blobs[i]
            paint.alpha = (glow * 255 * peaks[i] * (0.2f * breathe + 0.8f)).roundToInt()
            canvas.drawCircle(0f, 0f, 1f, paint)
            canvas.restoreToCount(save)
        }
        paint.shader = null
        paint.alpha = 255
        if (animate) drawWave(canvas, width, height, now, tone, density, darkSurface, isRtl)
    }

    private fun buildShaders(accent: Int, height: Float, darkSurface: Boolean) {
        shaderAccent = accent
        shaderHeight = height
        shaderDarkSurface = darkSurface
        AndroidColor.colorToHSV(accent, hsv)
        tones[0] = blendArgb(accent, AndroidColor.WHITE, if (darkSurface) 0.12f else 0.06f)
        toneHsv[0] = (hsv[0] + 28f) % 360f
        toneHsv[1] = (hsv[1] + 0.05f).coerceAtMost(1f)
        toneHsv[2] = if (darkSurface) 1f else hsv[2].coerceIn(0.65f, 0.92f)
        tones[1] = AndroidColor.HSVToColor(toneHsv)
        toneHsv[0] = (hsv[0] + 332f) % 360f
        toneHsv[1] = hsv[1]
        toneHsv[2] =
            if (darkSurface) hsv[2].coerceAtLeast(0.7f) else hsv[2].coerceIn(0.55f, 0.85f)
        tones[2] = AndroidColor.HSVToColor(toneHsv)
        base =
            if (darkSurface) {
                LinearGradient(
                    0f,
                    height * 0.4f,
                    0f,
                    height,
                    withAlpha(blendArgb(accent, AndroidColor.BLACK, 0.45f), 0f),
                    withAlpha(blendArgb(accent, AndroidColor.BLACK, 0.25f), 0.5f),
                    Shader.TileMode.CLAMP,
                )
            } else {
                LinearGradient(
                    0f,
                    height * 0.4f,
                    0f,
                    height,
                    withAlpha(accent, 0f),
                    withAlpha(accent, 0.22f),
                    Shader.TileMode.CLAMP,
                )
            }
        val innerAlpha = if (darkSurface) 0.85f else 0.50f
        val midAlpha = if (darkSurface) 0.35f else 0.20f
        for (i in tones.indices) {
            blobColors[0] = withAlpha(tones[i], innerAlpha)
            blobColors[1] = withAlpha(tones[i], midAlpha)
            blobColors[2] = withAlpha(tones[i], 0f)
            blobs[i] =
                RadialGradient(
                    0f,
                    0f,
                    1f,
                    blobColors,
                    blobStops,
                    Shader.TileMode.CLAMP,
                )
        }
    }

    private fun drawWave(
        canvas: AndroidCanvas,
        width: Float,
        height: Float,
        now: Long,
        tone: Int,
        density: Float,
        darkSurface: Boolean,
        isRtl: Boolean,
    ) {
        val t = (now - waveStart) / WAVE_DURATION_MS
        if (t !in 0f..<1f) return
        val centerX = if (isRtl) width - 43f * density else 43f * density
        val centerY = 41f * density
        val e = 1f - (1f - t).pow(3)
        val ring =
            25f * density +
                hypot(maxOf(centerX, width - centerX), maxOf(centerY, height - centerY)) * e
        val band = (28f + 56f * e) * density
        val outer = ring + band
        val inner = ((ring - band) / outer).coerceIn(0f, 1f)
        val color = if (darkSurface) blendArgb(tone, AndroidColor.WHITE, 0.35f) else tone
        val bloom = (1f - 3f * t).coerceIn(0f, 1f)
        val alphaScale = if (darkSurface) 1f else 0.45f
        val transparent = withAlpha(color, 0f)
        waveColors[0] = withAlpha(color, 0.45f * bloom * bloom * alphaScale)
        waveColors[1] = transparent
        waveColors[2] = transparent
        waveColors[3] = withAlpha(color, 0.55f * (1f - t).pow(2) * alphaScale)
        waveColors[4] = transparent
        waveStops[0] = 0f
        waveStops[1] = minOf(inner, maxOf(0.001f, 50f * density / outer))
        waveStops[2] = inner
        waveStops[3] = ring / outer
        waveStops[4] = 1f
        paint.shader =
            RadialGradient(
                centerX,
                centerY,
                outer,
                waveColors,
                waveStops,
                Shader.TileMode.CLAMP,
            )
        if (darkSurface) paint.blendMode = BlendMode.PLUS
        canvas.drawRect(0f, 0f, width, height, paint)
        paint.shader = null
        paint.blendMode = null
    }
}

private fun extractVibrantGlowColor(image: Drawable): Int {
    val pixels = sampleArtworkPixels(image) ?: return NO_VIBRANT_COLOR
    val scores = FloatArray(12)
    val channels = Array(12) { FloatArray(3) }
    val hsv = FloatArray(3)
    for (pixel in pixels) {
        AndroidColor.colorToHSV(pixel, hsv)
        if (AndroidColor.alpha(pixel) < 128 || hsv[1] < 0.22f || hsv[2] < 0.3f) continue
        val score = hsv[1] * hsv[2]
        val bucket = (hsv[0] / 30f).toInt().coerceIn(0, 11)
        scores[bucket] += score
        channels[bucket][0] += AndroidColor.red(pixel) * score
        channels[bucket][1] += AndroidColor.green(pixel) * score
        channels[bucket][2] += AndroidColor.blue(pixel) * score
    }
    val best = scores.indices.maxByOrNull { scores[it] } ?: return NO_VIBRANT_COLOR
    if (scores[best] <= 0.5f) return NO_VIBRANT_COLOR
    AndroidColor.colorToHSV(
        AndroidColor.rgb(
            (channels[best][0] / scores[best]).roundToInt(),
            (channels[best][1] / scores[best]).roundToInt(),
            (channels[best][2] / scores[best]).roundToInt(),
        ),
        hsv,
    )
    hsv[1] = (hsv[1] * 1.15f).coerceAtMost(1f)
    hsv[2] = hsv[2].coerceAtLeast(0.85f)
    var color = AndroidColor.HSVToColor(hsv)
    repeat(12) {
        if (AndroidColor.luminance(color) < 0.22f) {
            color = blendArgb(color, AndroidColor.WHITE, 0.12f)
        }
    }
    return color
}

private fun sampleArtworkPixels(image: Drawable): IntArray? {
    val fromBitmapDrawable = (image as? BitmapDrawable)?.bitmap
    val bitmap =
        fromBitmapDrawable
            ?: image.constantState
                ?.newDrawable()
                ?.mutate()
                ?.toBitmap(ARTWORK_SAMPLE_SIZE, ARTWORK_SAMPLE_SIZE)
            ?: return null
    if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
    val scaled =
        if (bitmap.width == ARTWORK_SAMPLE_SIZE && bitmap.height == ARTWORK_SAMPLE_SIZE) bitmap
        else Bitmap.createScaledBitmap(bitmap, ARTWORK_SAMPLE_SIZE, ARTWORK_SAMPLE_SIZE, true)
    val readable =
        if (scaled.config == Bitmap.Config.HARDWARE) {
            scaled.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            scaled
        }
    if (readable == null) {
        if (scaled !== bitmap) scaled.recycle()
        if (fromBitmapDrawable == null) bitmap.recycle()
        return null
    }
    val pixels = IntArray(ARTWORK_SAMPLE_SIZE * ARTWORK_SAMPLE_SIZE)
    readable.getPixels(pixels, 0, ARTWORK_SAMPLE_SIZE, 0, 0, ARTWORK_SAMPLE_SIZE, ARTWORK_SAMPLE_SIZE)
    if (readable !== bitmap && readable !== scaled) readable.recycle()
    if (scaled !== bitmap) scaled.recycle()
    if (fromBitmapDrawable == null) bitmap.recycle()
    return pixels
}

private fun ease(t: Float): Float =
    if (t < 0.5f) 4f * t * t * t else 1f - (2f - 2f * t).pow(3) / 2f

private fun withAlpha(color: Int, fraction: Float): Int =
    (color and 0x00ffffff) or
        ((AndroidColor.alpha(color) * fraction.coerceIn(0f, 1f)).roundToInt() shl 24)

private fun blendArgb(a: Int, b: Int, t: Float): Int =
    AndroidColor.argb(
        (AndroidColor.alpha(a) + (AndroidColor.alpha(b) - AndroidColor.alpha(a)) * t).roundToInt(),
        (AndroidColor.red(a) + (AndroidColor.red(b) - AndroidColor.red(a)) * t).roundToInt(),
        (AndroidColor.green(a) + (AndroidColor.green(b) - AndroidColor.green(a)) * t).roundToInt(),
        (AndroidColor.blue(a) + (AndroidColor.blue(b) - AndroidColor.blue(a)) * t).roundToInt(),
    )
