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

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitDragOrCancellation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipId
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Stable
internal class ExpandedCardSwipeDismiss(
    private val scope: CoroutineScope,
    private val reducedMotion: Boolean,
    private val speed: Float,
    private val fadeFallbackPx: Float,
    private val onDismiss: () -> Unit,
    private val onHaptic: () -> Unit,
) {
    var translationX by mutableFloatStateOf(0f)
        private set
    var alpha by mutableFloatStateOf(1f)
        private set
    var scale by mutableFloatStateOf(1f)
        private set
    var isDismissing by mutableStateOf(false)
        private set
    var isDismissed by mutableStateOf(false)
        private set

    private var animJob: Job? = null
    private var lastCardWidth = fadeFallbackPx

    val isActive: Boolean
        get() = isDismissing || isDismissed

    fun startDrag(): Float {
        animJob?.cancel()
        return translationX
    }

    fun updateDrag(nextX: Float, cardWidth: Float) {
        if (isDismissing || isDismissed) return
        lastCardWidth = cardWidth.coerceAtLeast(fadeFallbackPx)
        applyDragVisuals(nextX)
    }

    fun springBack() {
        if (isDismissing || isDismissed) return
        animJob?.cancel()
        if (reducedMotion || translationX == 0f) {
            translationX = 0f
            alpha = 1f
            scale = 1f
            return
        }
        val startX = translationX
        animJob =
            scope.launch {
                Animatable(startX).animateTo(
                    0f,
                    spring(
                        dampingRatio = 0.78f,
                        stiffness = Spring.StiffnessMedium * speed * speed,
                    ),
                ) {
                    applyDragVisuals(value)
                }
                translationX = 0f
                alpha = 1f
                scale = 1f
            }
    }

    fun dismissOut(direction: Float, exitDistance: Float, velocityX: Float) {
        if (isDismissing || isDismissed) return
        isDismissing = true
        onHaptic()
        animJob?.cancel()
        if (reducedMotion) {
            alpha = 0f
            isDismissed = true
            onDismiss()
            return
        }
        val startX = translationX
        val startAlpha = alpha
        val startScale = scale
        val targetX = direction * maxOf(exitDistance, abs(startX) + fadeFallbackPx)
        val travel = abs(targetX - startX).coerceAtLeast(1f)
        val directionalSpeed = (velocityX * direction).coerceAtLeast(0f)
        val baseMs = 220f
        val velocityMs = if (directionalSpeed > 1f) (travel / directionalSpeed) * 1000f else baseMs
        val durationMs =
            (minOf(baseMs, velocityMs).coerceIn(110f, baseMs) / speed.coerceAtLeast(0.1f))
                .roundToInt()
                .coerceAtLeast(1)
        val easing = if (directionalSpeed >= 400f) LinearOutSlowInEasing else FastOutSlowInEasing
        animJob =
            scope.launch {
                Animatable(0f).animateTo(1f, tween(durationMs, easing = easing)) {
                    translationX = startX + (targetX - startX) * value
                    alpha = (startAlpha * (1f - value)).coerceIn(0f, 1f)
                    scale = startScale + (0.88f - startScale) * value
                }
                alpha = 0f
                isDismissed = true
                onDismiss()
            }
    }

    fun resetImmediate() {
        animJob?.cancel()
        translationX = 0f
        alpha = 1f
        scale = 1f
        isDismissing = false
        isDismissed = false
    }

    private fun applyDragVisuals(nextX: Float) {
        translationX = nextX
        val fadeDistance = (lastCardWidth * 0.9f).coerceAtLeast(1f)
        val progress = (abs(nextX) / fadeDistance).coerceIn(0f, 1f)
        alpha = (1f - progress * 0.65f).coerceIn(0.25f, 1f)
        scale = 1f - progress * 0.06f
    }
}

internal fun Rect.applyCardSwipe(swipe: ExpandedCardSwipeDismiss?): Rect {
    if (swipe == null || (swipe.translationX == 0f && swipe.scale == 1f)) return this
    val cx = center.x + swipe.translationX
    val cy = center.y
    val w = width * swipe.scale
    val h = height * swipe.scale
    return Rect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
}

@Composable
internal fun rememberExpandedCardSwipeDismiss(
    chipId: PopupChipId?,
    visible: Boolean,
    onDismiss: () -> Unit,
): ExpandedCardSwipeDismiss? {
    if (chipId == null) return null
    val settings = LocalLunarisBarState.current.settings
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val currentDismiss by rememberUpdatedState(onDismiss)
    val currentHaptics by rememberUpdatedState(settings.isHapticsEnabled)
    val swipe =
        remember(chipId, density, settings.isReducedMotion, settings.animationSpeed) {
            ExpandedCardSwipeDismiss(
                scope = scope,
                reducedMotion = settings.isReducedMotion,
                speed = settings.animationSpeed,
                fadeFallbackPx = with(density) { 240.dp.toPx() },
                onDismiss = { currentDismiss() },
                onHaptic = {
                    if (currentHaptics) {
                        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    }
                },
            )
        }
    LaunchedEffect(swipe, visible) {
        if (visible && swipe.isActive) swipe.resetImmediate()
    }
    return swipe
}

@Composable
internal fun Modifier.expandedCardSwipeDismiss(
    swipe: ExpandedCardSwipeDismiss?,
    enabled: Boolean,
    frame: Rect,
    exitWidth: Float,
): Modifier {
    if (swipe == null || !enabled) return this
    val currentFrame by rememberUpdatedState(frame)
    val currentExitWidth by rememberUpdatedState(exitWidth)
    return pointerInput(swipe) {
        val minThreshold = 56.dp.toPx()
        val maxThreshold = 96.dp.toPx()
        val flickDistance = 16.dp.toPx()
        val flickVelocity = 650.dp.toPx()
        val exitPadding = 64.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (swipe.isActive || !currentFrame.applyCardSwipe(swipe).contains(down.position)) {
                return@awaitEachGesture
            }
            var aborted = false
            var displacementX = 0f
            var startX = 0f
            var slopX = 0f
            val velocityTracker = VelocityTracker().apply { addPointerInputChange(down) }
            val start =
                awaitTouchSlopOrCancellation(down.id) { change, overSlop ->
                    if (!aborted && abs(overSlop.x) > abs(overSlop.y) * 1.1f) {
                        startX = swipe.startDrag()
                        displacementX =
                            if (change.id == down.id) change.position.x - down.position.x
                            else overSlop.x
                        slopX = displacementX - overSlop.x
                        if (change.id != down.id) velocityTracker.resetTracking()
                        velocityTracker.addPointerInputChange(change)
                        swipe.updateDrag(startX + (displacementX - slopX), currentFrame.width)
                        change.consume()
                    } else {
                        aborted = true
                    }
                }
            if (start == null || aborted) return@awaitEachGesture
            var pointer = start.id
            var lastMove = start.uptimeMillis
            var change = awaitDragOrCancellation(pointer)
            while (change != null && change.pressed) {
                if (change.id != pointer) velocityTracker.resetTracking()
                pointer = change.id
                displacementX += change.positionChange().x
                velocityTracker.addPointerInputChange(change)
                lastMove = change.uptimeMillis
                swipe.updateDrag(startX + (displacementX - slopX), currentFrame.width)
                change.consume()
                change = awaitDragOrCancellation(pointer)
            }
            if (change == null) {
                swipe.springBack()
                return@awaitEachGesture
            }
            val totalX = startX + (displacementX - slopX)
            val distance = abs(totalX)
            val threshold = (currentFrame.width * 0.28f).coerceIn(minThreshold, maxThreshold)
            val recentMove = change.uptimeMillis - lastMove < 80L
            val velocityX = if (recentMove) velocityTracker.calculateVelocity().x else 0f
            val dir = sign(totalX).takeIf { it != 0f } ?: sign(velocityX)
            val directionalVelocity = velocityX * dir
            val isFlick = distance >= flickDistance && directionalVelocity >= flickVelocity
            val isFlickBack = directionalVelocity <= -flickVelocity
            if (dir != 0f && !isFlickBack && (distance >= threshold || isFlick)) {
                val exitDistance = maxOf(currentFrame.width + exitPadding, currentExitWidth)
                swipe.dismissOut(dir, exitDistance, velocityX)
            } else {
                swipe.springBack()
            }
        }
    }
}
