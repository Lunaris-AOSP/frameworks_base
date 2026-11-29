/*
 * Copyright (C) 2024-2026 Lunaris AOSP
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

import android.graphics.drawable.Drawable
import android.media.audiofx.Visualizer
import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val BAR_COUNT = 4

private const val STALE_SIGNAL_TIMEOUT_MS = 400L

private val PausedRestLevels = floatArrayOf(0.20f, 0.35f, 0.35f, 0.20f)

private val BeatSpring = spring<Float>(
    dampingRatio = 0.50f,
    stiffness = 280f,
)

private val SettleSpring = spring<Float>(
    dampingRatio = 0.72f,
    stiffness = 140f,
)

private data class IdleConfig(
    val minLevel: Float,
    val maxLevel: Float,
    val durationMs: Int,
    val phaseOffsetMs: Int,
)

private val IdleConfigs = arrayOf(
    IdleConfig(minLevel = 0.14f, maxLevel = 0.26f, durationMs = 2600, phaseOffsetMs = 300),
    IdleConfig(minLevel = 0.22f, maxLevel = 0.42f, durationMs = 2200, phaseOffsetMs = 0),
    IdleConfig(minLevel = 0.22f, maxLevel = 0.42f, durationMs = 2200, phaseOffsetMs = 150),
    IdleConfig(minLevel = 0.14f, maxLevel = 0.26f, durationMs = 2600, phaseOffsetMs = 450),
)

@Composable
fun AudioReactiveBars(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    artworkDrawable: Drawable? = null,
    barWidth: Dp = 2.5.dp,
    maxBarHeight: Dp = 13.dp,
    spacing: Dp = 1.6.dp,
    startPadding: Dp = 0.dp,
    active: Boolean = true,
) {
    var rawAccentColor by remember { mutableStateOf<Color?>(null) }

    LaunchedEffect(artworkDrawable) {
        rawAccentColor = null
        if (artworkDrawable == null) return@LaunchedEffect
        val extracted = withContext(Dispatchers.Default) {
            runCatching {
                val bmp = artworkDrawable.toBitmap(width = 64, height = 64)
                val palette = Palette.from(bmp).generate()
                palette.vibrantSwatch?.rgb
                    ?: palette.lightVibrantSwatch?.rgb
                    ?: palette.mutedSwatch?.rgb
                    ?: palette.dominantSwatch?.rgb
            }.getOrNull()
        }
        rawAccentColor = extracted?.let { Color(it) }
    }

    val accentColor by animateColorAsState(
        targetValue = rawAccentColor?.let { accent ->
            Color(
                red = color.red * 0.70f + accent.red * 0.30f,
                green = color.green * 0.70f + accent.green * 0.30f,
                blue = color.blue * 0.70f + accent.blue * 0.30f,
                alpha = color.alpha,
            )
        } ?: color,
        animationSpec = tween(durationMillis = 600),
        label = "visualizer_accent",
    )

    val levelsFlow = remember { MutableStateFlow(PausedRestLevels.copyOf()) }

    val animatedLevels: List<Animatable<Float, AnimationVector1D>> = remember {
        List(BAR_COUNT) { i -> Animatable(PausedRestLevels[i]) }
    }

    val lastCaptureUptimeMs = remember { AtomicLong(0L) }
    var reactiveActive by remember { mutableStateOf(false) }

    LaunchedEffect(isPlaying, active) {
        if (!isPlaying || !active) {
            reactiveActive = false
            levelsFlow.value = PausedRestLevels.copyOf()
            return@LaunchedEffect
        }
        val smoothed = PausedRestLevels.copyOf()
        val listener = object : Visualizer.OnDataCaptureListener {
            override fun onWaveFormDataCapture(
                visualizer: Visualizer?,
                waveform: ByteArray?,
                samplingRate: Int,
            ) {
                val safe = waveform ?: return
                if (safe.isEmpty()) return

                val half = safe.size / 2
                val windowSize = half / (BAR_COUNT / 2)
                val leftBand0 = safe.windowEnergy(0, windowSize)
                val leftBand1 = safe.windowEnergy(windowSize, half)
                smoothed[0] = (smoothed[0] * 0.55f + leftBand0 * 0.45f).coerceIn(0.08f, 1f)
                smoothed[1] = (smoothed[1] * 0.55f + leftBand1 * 0.45f).coerceIn(0.08f, 1f)
                smoothed[2] = (smoothed[2] * 0.55f + leftBand1 * 0.45f).coerceIn(0.08f, 1f)
                smoothed[3] = (smoothed[3] * 0.55f + leftBand0 * 0.45f).coerceIn(0.08f, 1f)
                lastCaptureUptimeMs.set(SystemClock.uptimeMillis())
                levelsFlow.value = smoothed.copyOf()
            }

            override fun onFftDataCapture(
                visualizer: Visualizer?,
                fft: ByteArray?,
                samplingRate: Int,
            ) = Unit
        }

        val visualizerRef = AtomicReference<Visualizer?>(null)
        try {
            val created = withContext(Dispatchers.IO) {
                runCatching {
                    val v = Visualizer(0)
                    visualizerRef.set(v)
                    val captureSizes = Visualizer.getCaptureSizeRange()
                    v.captureSize = captureSizes[1].coerceAtMost(256)
                    v.setDataCaptureListener(
                        listener,
                        Visualizer.getMaxCaptureRate() / 2,
                        /* waveform = */ true,
                        /* fft = */ false,
                    )
                    v.enabled = true
                    v
                }.getOrNull()
            }
            if (created == null) {
                levelsFlow.value = PausedRestLevels.copyOf()
                return@LaunchedEffect
            }
            awaitCancellation()
        } finally {
            val toRelease = visualizerRef.getAndSet(null)
            if (toRelease != null) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { toRelease.enabled = false }
                    runCatching { toRelease.release() }
                }
            }
        }
    }

    LaunchedEffect(active, isPlaying) {
        if (!active) return@LaunchedEffect
        if (!isPlaying) {
            coroutineScope {
                for (index in 0 until BAR_COUNT) {
                    launch {
                        animatedLevels[index].animateTo(
                            PausedRestLevels[index],
                            animationSpec = SettleSpring,
                        )
                    }
                }
            }
            return@LaunchedEffect
        }
        levelsFlow.collectLatest { targets ->
            coroutineScope {
                for (index in 0 until BAR_COUNT) {
                    val target = targets[index]
                    launch {
                        animatedLevels[index].animateTo(target, animationSpec = BeatSpring)
                    }
                }
            }
        }
    }

    val idleFloats = rememberIdleBarLevels(enabled = active && !(isPlaying && reactiveActive))

    LaunchedEffect(isPlaying, active) {
        if (!isPlaying || !active) {
            reactiveActive = false
            return@LaunchedEffect
        }
        while (true) {
            reactiveActive =
                (SystemClock.uptimeMillis() - lastCaptureUptimeMs.get()) < STALE_SIGNAL_TIMEOUT_MS
            kotlinx.coroutines.delay(120L)
        }
    }

    val totalWidth = barWidth * BAR_COUNT + spacing * (BAR_COUNT - 1)

    Canvas(
        modifier = modifier
            .padding(start = startPadding)
            .size(width = totalWidth, height = maxBarHeight),
    ) {
        val barPx = barWidth.toPx()
        val spacingPx = spacing.toPx()
        val maxH = size.height
        val radius = CornerRadius(barPx / 2f, barPx / 2f)
        val useReactive = isPlaying && reactiveActive

        for (index in 0 until BAR_COUNT) {
            val level =
                (if (useReactive) {
                    animatedLevels[index].value
                } else {
                    idleFloats?.get(index)?.value ?: PausedRestLevels[index]
                })
                    .coerceIn(0.08f, 1f)

            val barH = maxH * level
            val left = index * (barPx + spacingPx)
            val top = (maxH - barH) / 2f

            val peakAlpha = (0.65f + level * 0.35f).coerceIn(0.65f, 1.00f)
            val rootAlpha = (0.22f + level * 0.18f).coerceIn(0.22f, 0.40f)

            val brush = Brush.verticalGradient(
                colors = listOf(
                    accentColor.copy(alpha = peakAlpha * accentColor.alpha),
                    color.copy(alpha = rootAlpha * color.alpha),
                ),
                startY = top,
                endY = top + barH,
            )

            drawRoundRect(
                brush = brush,
                topLeft = Offset(left, top),
                size = Size(barPx, barH),
                cornerRadius = radius,
            )
        }
    }
}

@Composable
private fun rememberIdleBarLevels(enabled: Boolean): Array<State<Float>>? {
    if (!enabled) return null
    val idleTransition = rememberInfiniteTransition(label = "visualizer_idle")
    return Array(BAR_COUNT) { index ->
        val cfg = IdleConfigs[index]
        val start = if (index % 2 == 0) cfg.minLevel else cfg.maxLevel
        val end = if (index % 2 == 0) cfg.maxLevel else cfg.minLevel
        idleTransition.animateFloat(
            initialValue = start,
            targetValue = end,
            animationSpec = InfiniteRepeatableSpec(
                animation = tween(
                    durationMillis = cfg.durationMs,
                    delayMillis = cfg.phaseOffsetMs,
                    easing = FastOutSlowInEasing,
                ),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "idle_$index",
        )
    }
}

private fun ByteArray.windowEnergy(start: Int, end: Int): Float {
    if (start >= end || start < 0 || end > size) return 0.12f
    var sum = 0f
    var count = 0
    for (i in start until end) {
        val unsigned = this[i].toInt() and 0xFF
        val amplitude = unsigned - 128
        val n = abs(amplitude) / 128f
        sum += n * n
        count++
    }
    if (count == 0) return 0.12f
    return sqrt(sqrt(sum / count)).coerceIn(0.08f, 1f)
}
