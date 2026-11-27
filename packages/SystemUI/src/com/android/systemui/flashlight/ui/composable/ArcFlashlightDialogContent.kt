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

package com.android.systemui.flashlight.ui.composable

import android.content.Context
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.flashlight.ui.viewmodel.FlashlightSliderViewModelInterface
import com.android.systemui.res.R
import java.text.NumberFormat
import java.util.function.Consumer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TAG = "ArcFlashlight"
private const val CARD_ASPECT_RATIO = 1f / 1.45f
private const val REF_CARD_HEIGHT_DP = 452f
private const val VERTICAL_FULL_SWIPE_DP = 266f
private const val ARC_RADIUS_REF_DP = 293.368f
private const val ARC_CENTER_Y_OFFSET_REF_DP = 29.568f
private const val ARC_SWEEP_RADIANS = 0.826248f
private const val ARC_CENTER_ANGLE_RAD = (3.0 * Math.PI / 2.0).toFloat()
private const val DEFAULT_HORIZONTAL_PROGRESS = 0.96f
private const val MIN_ACTIVE_VERTICAL_PROGRESS = 0.16f
private const val MAX_ACTIVE_VERTICAL_PROGRESS = 0.95f
private val ARC_DOT_SPACING = 12.dp
private val ARC_DOT_DIAMETER = 2.dp
private val CARD_CORNER_RADIUS = 28.dp
private val CARD_BLUR_RADIUS = 34.dp
private val CARD_BLUR_TINT_COLOR = 0x8F141311.toInt()
private val CARD_FALLBACK_BG_COLOR = 0xD8141311.toInt()
private val ICON_SIZE = 60.dp
private val ICON_BOTTOM_MARGIN = 50.dp
private val BUTTON_OFF_OFFSET_Y = 4.dp

@Composable
fun ArcFlashlightDialogContent(
    viewModel: FlashlightSliderViewModelInterface,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentState = viewModel.currentFlashlightLevel ?: return
    val maxLevel = currentState.max.coerceAtLeast(1)
    val isEnabled = currentState.enabled
    val activeLevel = if (isEnabled) currentState.level.coerceIn(1, maxLevel) else 0
    val isAdjustable = viewModel.isFlashlightAdjustable && maxLevel > 1

    var lastNonZeroLevel by remember { mutableIntStateOf(currentState.level.coerceIn(1, maxLevel)) }
    LaunchedEffect(currentState.enabled, currentState.level) {
        if (currentState.enabled && currentState.level > 0) {
            lastNonZeroLevel = currentState.level.coerceIn(1, maxLevel)
        }
    }

    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember {
        mutableFloatStateOf(levelToVerticalProgress(activeLevel, maxLevel))
    }
    var lastHapticLevel by remember { mutableIntStateOf(activeLevel) }

    val modelProgress = levelToVerticalProgress(activeLevel, maxLevel)
    val targetProgress = if (isDragging) dragProgress else modelProgress
    val animatedProgress by
        animateFloatAsState(
            targetValue = targetProgress.coerceIn(0f, 1f),
            animationSpec =
                if (isDragging) {
                    spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessHigh,
                    )
                } else {
                    spring(
                        dampingRatio = 0.84f,
                        stiffness = Spring.StiffnessMediumLow,
                    )
                },
            label = "ArcFlashlightProgress",
        )

    val effectiveEnabled = if (isDragging) dragProgress > 0.05f else isEnabled

    val isLandscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val view = LocalView.current

    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val enterProgress by
        animateFloatAsState(
            targetValue = if (entered) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
            label = "ArcFlashlightEnter",
        )

    val onToggle: () -> Unit = {
        if (effectiveEnabled) {
            viewModel.setFlashlightLevel(0)
        } else {
            viewModel.setFlashlightLevel(lastNonZeroLevel.coerceIn(1, maxLevel))
        }
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    val scrimInteractionSource = remember { MutableInteractionSource() }
    val contentAnimModifier =
        Modifier.graphicsLayer {
            alpha = enterProgress.coerceIn(0f, 1f)
            val s = 0.92f + 0.08f * enterProgress
            scaleX = s
            scaleY = s
        }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(Color(0x59000000).copy(alpha = 0.35f * enterProgress.coerceIn(0f, 1f)))
                .clickable(
                    interactionSource = scrimInteractionSource,
                    indication = null,
                    onClick = onDismiss,
                )
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .sysuiResTag("lunaris_arc_flashlight_dialog")
    ) {
        if (isLandscape) {
            Row(
                modifier =
                    Modifier.fillMaxSize()
                        .then(contentAnimModifier)
                        .padding(horizontal = 32.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArcFlashlightHeader(
                    enabled = effectiveEnabled,
                    modifier = Modifier.widthIn(max = 220.dp),
                )
                ArcFlashlightCard(
                    enabled = effectiveEnabled,
                    verticalProgress = animatedProgress,
                    currentLevel = activeLevel,
                    maxLevel = maxLevel,
                    isAdjustable = isAdjustable,
                    onToggle = onToggle,
                    onDragStart = {
                        isDragging = true
                        dragProgress = levelToVerticalProgress(activeLevel, maxLevel)
                        lastHapticLevel = activeLevel
                    },
                    onDragProgress = { newProgress ->
                        dragProgress = newProgress.coerceIn(0f, 1f)
                        val newLevel = verticalProgressToLevel(dragProgress, maxLevel)
                        if (newLevel != lastHapticLevel) {
                            lastHapticLevel = newLevel
                            viewModel.setFlashlightLevelTemporary(newLevel)
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    },
                    onDragEnd = {
                        val finalLevel = verticalProgressToLevel(dragProgress, maxLevel)
                        isDragging = false
                        viewModel.setFlashlightLevel(finalLevel)
                    },
                    onAccessibilitySetLevel = { targetLevel ->
                        viewModel.setFlashlightLevel(targetLevel.coerceIn(0, maxLevel))
                    },
                    modifier =
                        Modifier.fillMaxHeight(0.88f)
                            .aspectRatio(CARD_ASPECT_RATIO, matchHeightConstraintsFirst = true),
                )
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize().then(contentAnimModifier)) {
                val maxCardW = (maxWidth - 48.dp).coerceIn(180.dp, 320.dp)
                val maxCardH = (maxHeight - 160.dp).coerceAtLeast(220.dp).coerceAtMost(464.dp)
                val cardWidth = minOf(maxCardW, maxCardH * CARD_ASPECT_RATIO)
                val cardHeight = cardWidth / CARD_ASPECT_RATIO

                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.weight(3f))
                    ArcFlashlightHeader(
                        enabled = effectiveEnabled,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 78.dp),
                    )
                    Spacer(Modifier.weight(3f).heightIn(max = 75.dp))
                    ArcFlashlightCard(
                        enabled = effectiveEnabled,
                        verticalProgress = animatedProgress,
                        currentLevel = activeLevel,
                        maxLevel = maxLevel,
                        isAdjustable = isAdjustable,
                        onToggle = onToggle,
                        onDragStart = {
                            isDragging = true
                            dragProgress = levelToVerticalProgress(activeLevel, maxLevel)
                            lastHapticLevel = activeLevel
                        },
                        onDragProgress = { newProgress ->
                            dragProgress = newProgress.coerceIn(0f, 1f)
                            val newLevel = verticalProgressToLevel(dragProgress, maxLevel)
                            if (newLevel != lastHapticLevel) {
                                lastHapticLevel = newLevel
                                viewModel.setFlashlightLevelTemporary(newLevel)
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                        },
                        onDragEnd = {
                            val finalLevel = verticalProgressToLevel(dragProgress, maxLevel)
                            isDragging = false
                            viewModel.setFlashlightLevel(finalLevel)
                        },
                        onAccessibilitySetLevel = { targetLevel ->
                            viewModel.setFlashlightLevel(targetLevel.coerceIn(0, maxLevel))
                        },
                        modifier = Modifier.size(cardWidth, cardHeight),
                    )
                    Spacer(Modifier.weight(2f))
                }
            }
        }
    }
}

private fun levelToVerticalProgress(level: Int, maxLevel: Int): Float {
    if (level <= 0) return 0f
    if (maxLevel <= 1) return MAX_ACTIVE_VERTICAL_PROGRESS
    val fraction = ((level - 1).toFloat() / (maxLevel - 1).toFloat()).coerceIn(0f, 1f)
    return MIN_ACTIVE_VERTICAL_PROGRESS +
        (MAX_ACTIVE_VERTICAL_PROGRESS - MIN_ACTIVE_VERTICAL_PROGRESS) * fraction
}

private fun verticalProgressToLevel(progress: Float, maxLevel: Int): Int {
    if (progress <= 0.05f) return 0
    if (maxLevel <= 1) return 1
    val normalized =
        ((progress - MIN_ACTIVE_VERTICAL_PROGRESS) /
                (MAX_ACTIVE_VERTICAL_PROGRESS - MIN_ACTIVE_VERTICAL_PROGRESS))
            .coerceIn(0f, 1f)
    return (1 + normalized * (maxLevel - 1)).roundToInt().coerceIn(1, maxLevel)
}

@Composable
private fun ArcFlashlightHeader(
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text =
                stringResource(
                    if (enabled) R.string.lunaris_arc_flashlight_on
                    else R.string.lunaris_arc_flashlight_off
                ),
            color = Color(0xF2FFFFFF),
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ArcFlashlightCard(
    enabled: Boolean,
    verticalProgress: Float,
    currentLevel: Int,
    maxLevel: Int,
    isAdjustable: Boolean,
    onToggle: () -> Unit,
    onDragStart: () -> Unit,
    onDragProgress: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onAccessibilitySetLevel: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val shape = RoundedCornerShape(CARD_CORNER_RADIUS)
    val beamRenderer =
        remember {
            runCatching { ColorOsFlashlightShader() }
                .onFailure { Log.w(TAG, "Failed to create ColorOS flashlight shader", it) }
                .getOrNull()
        }

    val buttonTranslationY by
        animateDpAsState(
            targetValue = if (enabled) 0.dp else BUTTON_OFF_OFFSET_Y,
            animationSpec =
                spring(
                    dampingRatio = 0.65f,
                    stiffness = 420f,
                ),
            label = "ArcFlashlightButtonSlide",
        )
    val onEffectAlpha by
        animateFloatAsState(
            targetValue = if (enabled) 1f else 0f,
            animationSpec =
                spring(
                    dampingRatio = 0.78f,
                    stiffness = 380f,
                ),
            label = "ArcFlashlightOnEffectAlpha",
        )

    val currentOnToggle by rememberUpdatedState(onToggle)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDragProgress by rememberUpdatedState(onDragProgress)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentProgress by rememberUpdatedState(verticalProgress)

    val label = stringResource(R.string.quick_settings_flashlight_label)
    val toggleLabel =
        stringResource(
            if (enabled) R.string.flashlight_strength_turn_off
            else R.string.flashlight_strength_turn_on
        )
    val stateDesc =
        if (enabled) {
            listOf(
                    stringResource(R.string.switch_bar_on),
                    NumberFormat.getPercentInstance().format(currentLevel.toDouble() / maxLevel),
                )
                .joinToString(", ")
        } else {
            stringResource(R.string.switch_bar_off)
        }

    val cornerRadiusPx = with(density) { CARD_CORNER_RADIUS.toPx() }
    val blurRadiusPx = with(density) { CARD_BLUR_RADIUS.toPx().roundToInt() }

    BoxWithConstraints(
        modifier =
            modifier
                .clip(shape)
                .border(0.5.dp, Color(0x16FFFFFF), shape)
                .clearAndSetSemantics {
                    contentDescription = label
                    stateDescription = stateDesc
                    role = Role.Switch
                    toggleableState = if (enabled) ToggleableState.On else ToggleableState.Off
                    if (isAdjustable) {
                        progressBarRangeInfo =
                            ProgressBarRangeInfo(
                                currentLevel.toFloat(),
                                0f..maxLevel.toFloat(),
                                maxLevel - 1,
                            )
                        setProgress { target ->
                            onAccessibilitySetLevel(target.roundToInt())
                            true
                        }
                    }
                    onClick(label = toggleLabel) {
                        currentOnToggle()
                        true
                    }
                }
                .pointerInput(isAdjustable, maxLevel) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val startY = down.position.y
                        val startX = down.position.x
                        var dragging = false
                        var startDragProgress = currentProgress
                        val touchSlop = viewConfiguration.touchSlop
                        val refHeightPx = with(density) { REF_CARD_HEIGHT_DP.dp.toPx() }
                        val cardScale =
                            if (refHeightPx > 0f) size.height / refHeightPx else 1f
                        val fullSwipePx =
                            with(density) { VERTICAL_FULL_SWIPE_DP.dp.toPx() } *
                                cardScale.coerceAtLeast(0.4f)

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    if (!dragging) {
                                        currentOnToggle()
                                    }
                                    break
                                }
                                val dy = change.position.y - startY
                                val dx = change.position.x - startX
                                if (
                                    !dragging &&
                                        isAdjustable &&
                                        abs(dy) > touchSlop &&
                                        abs(dy) >= abs(dx) * 0.5f
                                ) {
                                    dragging = true
                                    startDragProgress = currentProgress
                                    currentOnDragStart()
                                }
                                if (dragging) {
                                    change.consume()
                                    val deltaProgress = -dy / fullSwipePx.coerceAtLeast(1f)
                                    currentOnDragProgress(
                                        (startDragProgress + deltaProgress).coerceIn(0f, 1f)
                                    )
                                }
                            }
                        } finally {
                            if (dragging) {
                                currentOnDragEnd()
                            }
                        }
                    }
                }
    ) {
        val heightScale = (maxHeight / REF_CARD_HEIGHT_DP.dp).coerceIn(0.6f, 1.15f)
        val scaledIconSize = ICON_SIZE * heightScale
        val scaledIconBottomMargin = ICON_BOTTOM_MARGIN * heightScale

        AndroidView(
            factory = { ctx ->
                ArcFlashlightCardBlurView(
                    context = ctx,
                    cornerRadiusPx = cornerRadiusPx,
                    blurRadiusPx = blurRadiusPx,
                )
            },
            update = { view ->
                view.updateParams(cornerRadiusPx = cornerRadiusPx, blurRadiusPx = blurRadiusPx)
            },
            modifier = Modifier.matchParentSize(),
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val iconSizePx = scaledIconSize.toPx()
            val iconBottomPx = scaledIconBottomMargin.toPx()
            val iconTopPx = size.height - iconBottomPx - iconSizePx
            val refHeightPx = REF_CARD_HEIGHT_DP.dp.toPx()
            val uDensity =
                if (refHeightPx > 0f) (size.height / refHeightPx) * this.density else this.density

            drawColorOsDashedArc(iconTopPx = iconTopPx, uDensity = uDensity)
            drawColorOsFlashlightEffect(
                verticalProgress = verticalProgress,
                horizontalProgress = DEFAULT_HORIZONTAL_PROGRESS,
                onAlpha = onEffectAlpha,
                iconTopPx = iconTopPx,
                iconSizePx = iconSizePx,
                uDensity = uDensity,
                beamRenderer = beamRenderer,
            )
        }

        Box(
            modifier =
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = scaledIconBottomMargin)
                    .size(scaledIconSize),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.lunaris_arc_flashlight_shell),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
            )
            Image(
                painter = painterResource(R.drawable.lunaris_arc_flashlight_button),
                contentDescription = null,
                modifier =
                    Modifier.fillMaxSize().graphicsLayer {
                        translationY = buttonTranslationY.toPx() * heightScale
                    },
            )
            Image(
                painter = painterResource(R.drawable.lunaris_arc_flashlight_button_inner),
                contentDescription = null,
                modifier =
                    Modifier.fillMaxSize()
                        .alpha(onEffectAlpha)
                        .graphicsLayer {
                            translationY = buttonTranslationY.toPx() * heightScale
                        },
            )
        }
    }
}

private fun DrawScope.drawColorOsDashedArc(
    iconTopPx: Float,
    uDensity: Float,
) {
    if (size.width <= 0f || size.height <= 0f || uDensity <= 0f) return

    val radius = ARC_RADIUS_REF_DP * uDensity
    val strokeWidth = ARC_DOT_DIAMETER.toPx()
    val dotSpacing = ARC_DOT_SPACING.toPx()

    val effectiveSweep = ARC_SWEEP_RADIANS - (strokeWidth / radius) * 2f
    if (effectiveSweep <= 0f) return

    val arcLength = radius * effectiveSweep - strokeWidth * 2f
    if (arcLength <= 0f) return

    val dotCount = max(2, (arcLength / dotSpacing.coerceAtLeast(1f)).toInt() + 1)
    val finalSweep = arcLength / radius
    val startAngle = ARC_CENTER_ANGLE_RAD - finalSweep * 0.5f

    val centerX = size.width * 0.5f
    val centerY = iconTopPx + ARC_CENTER_Y_OFFSET_REF_DP * uDensity
    val dotRadius = strokeWidth * 0.5f
    val dotColor = Color(0x42FFFFFF)

    for (i in 0 until dotCount) {
        val t = if (dotCount == 1) 0.5f else i.toFloat() / (dotCount - 1)
        val angle = (startAngle + t * finalSweep).toDouble()
        val x = centerX + radius * cos(angle).toFloat()
        val y = centerY + radius * sin(angle).toFloat()
        drawCircle(color = dotColor, radius = dotRadius, center = Offset(x, y))
    }
}

private fun DrawScope.drawColorOsFlashlightEffect(
    verticalProgress: Float,
    horizontalProgress: Float,
    onAlpha: Float,
    iconTopPx: Float,
    iconSizePx: Float,
    uDensity: Float,
    beamRenderer: ColorOsFlashlightShader?,
) {
    val v = verticalProgress.coerceIn(0f, 1f)
    val h = horizontalProgress.coerceIn(0f, 1f)
    if (v <= 0.001f && onAlpha <= 0.001f) return

    val arcPosY = evalArcPosY(v)
    val arcRadius = evalSegment(v, 0.05f, 1f, 570f, 278f)
    val arcAngleRangeBase = evalSegment(h, 0f, 1f, 0.14f, 0.60f)
    val arcAngleRangeMutil = evalSegment(v, 0.05f, 1f, 0.246f, 0.717f)
    val arcAngleTotal = arcAngleRangeBase * arcAngleRangeMutil

    val flashRadX = evalSegment(h, 0f, 1f, 14f, 60f)
    val flashRadY = evalSegment(v, 0.05f, 1f, 0f, 85f)
    val flashAlphaX = evalSegment(v, 0.05f, 1f, 0f, 0.162f)
    val flashAlphaY = evalSegment(v, 0.05f, 0.35f, 0f, 0.60f)
    val flashAlphaZ = evalSegment(v, 0.05f, 0.70f, 0f, 0.85f)
    val flashFadePara = evalSegment(v, 0.05f, 0.35f, 0f, 0.75f)
    val flashInRatio = evalSegment(v, 0.35f, 1f, 0.65f, 0.80f)
    val flashInRatioXY = evalSegment(h, 0f, 1f, 0.96f, 0.86f)
    val flashInFadeRange = evalSegment(h, 0f, 1f, 12.004f, 8.6f)
    val flashInFadePara = evalSegment(h, 0f, 1f, 0.45f, 0.92f)
    val flashFadeParaDis = evalSegment(v, 0.05f, 1f, 0.362f, 0.60f)
    val flashDisRange = evalSegment(h, 0f, 1f, 2.2f, 3.0f)
    val flashDisRangeX = evalSegment(v, 0.05f, 0.50f, 1.0f, 1.2f)

    val arcVisAlpha = (onAlpha * evalSegment(v, 0.02f, 0.14f, 0f, 1f)).coerceIn(0f, 1f)
    val flashVisAlpha = onAlpha.coerceIn(0f, 1f)

    if (beamRenderer != null) {
        var drawn = false
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            if (native.isHardwareAccelerated) {
                beamRenderer.draw(
                    canvas = native,
                    width = size.width,
                    height = size.height,
                    originX = size.width * 0.5f,
                    originYGl = size.height - iconTopPx,
                    uDensity = uDensity,
                    flashVisAlpha = flashVisAlpha,
                    arcVisAlpha = arcVisAlpha,
                    flashAlphaX = flashAlphaX,
                    flashAlphaY = flashAlphaY,
                    flashAlphaZ = flashAlphaZ,
                    flashRadX = flashRadX,
                    flashRadY = flashRadY,
                    flashFadePara = flashFadePara,
                    flashInRatio = flashInRatio,
                    flashInRatioXY = flashInRatioXY,
                    flashInFadeRange = flashInFadeRange,
                    flashInFadePara = flashInFadePara,
                    flashFadeParaDis = flashFadeParaDis,
                    flashDisRange = flashDisRange,
                    flashDisRangeX = flashDisRangeX,
                    arcRadius = arcRadius,
                    arcWidth = 2.2f,
                    arcAngleTotal = arcAngleTotal,
                    arcPosY = arcPosY,
                )
                drawn = true
            }
        }
        if (drawn) return
    }

    val centerX = size.width * 0.5f
    if (flashVisAlpha > 0.001f && flashRadY > 1f) {
        val beamRadius = (flashRadY * 2.5f * uDensity).coerceAtLeast(1f)
        val beamCenter = Offset(centerX, iconTopPx - flashRadY * 1.15f * uDensity)
        drawCircle(
            brush =
                Brush.radialGradient(
                    colorStops =
                        arrayOf(
                            0.0f to Color.White.copy(alpha = 0.85f * flashVisAlpha),
                            0.55f to Color(0xFFDF771F).copy(alpha = 0.25f * flashVisAlpha),
                            1.0f to Color.Transparent,
                        ),
                    center = beamCenter,
                    radius = beamRadius,
                ),
            radius = beamRadius,
            center = beamCenter,
        )
    }

    if (arcVisAlpha > 0.001f) {
        val arcR = arcRadius * uDensity
        val arcW = 2.2f * uDensity
        val arcCenterY = iconTopPx - arcPosY * uDensity + arcR + arcW
        val sweepDeg = Math.toDegrees((arcAngleTotal * 2f).toDouble()).toFloat()
        drawArc(
            color = Color.White.copy(alpha = arcVisAlpha),
            startAngle = 270f - sweepDeg * 0.5f,
            sweepAngle = sweepDeg,
            useCenter = false,
            topLeft = Offset(centerX - arcR, arcCenterY - arcR),
            size = androidx.compose.ui.geometry.Size(arcR * 2f, arcR * 2f),
            style = Stroke(width = arcW * 2f, cap = StrokeCap.Round),
        )
    }

    if (onAlpha > 0.001f) {
        val haloR = iconSizePx * 0.7f
        val haloCenter = Offset(centerX, iconTopPx - iconSizePx * 0.05f)
        drawCircle(
            brush =
                Brush.radialGradient(
                    colorStops =
                        arrayOf(
                            0.0f to Color.White.copy(alpha = 0.5f * onAlpha),
                            1.0f to Color.Transparent,
                        ),
                    center = haloCenter,
                    radius = haloR,
                ),
            radius = haloR,
            center = haloCenter,
        )
    }
}

private fun evalArcPosY(v: Float): Float =
    when {
        v <= 0.05f -> evalSegment(v, 0f, 0.05f, 2f, 5.5f)
        v <= 0.95f -> evalSegment(v, 0.05f, 0.95f, 5.5f, 266f)
        else -> evalSegment(v, 0.95f, 1f, 266f, 280.5f)
    }

private fun evalSegment(
    t: Float,
    t0: Float,
    t1: Float,
    v0: Float,
    v1: Float,
): Float {
    if (t <= t0) return v0
    if (t >= t1 || t1 <= t0) return v1
    val u = ((t - t0) / (t1 - t0)).coerceIn(0f, 1f)
    val eased = u * u * (3f - 2f * u)
    return v0 + (v1 - v0) * eased
}

private class ColorOsFlashlightShader {
    private val shader = RuntimeShader(SOURCE)
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = this@ColorOsFlashlightShader.shader }

    fun draw(
        canvas: android.graphics.Canvas,
        width: Float,
        height: Float,
        originX: Float,
        originYGl: Float,
        uDensity: Float,
        flashVisAlpha: Float,
        arcVisAlpha: Float,
        flashAlphaX: Float,
        flashAlphaY: Float,
        flashAlphaZ: Float,
        flashRadX: Float,
        flashRadY: Float,
        flashFadePara: Float,
        flashInRatio: Float,
        flashInRatioXY: Float,
        flashInFadeRange: Float,
        flashInFadePara: Float,
        flashFadeParaDis: Float,
        flashDisRange: Float,
        flashDisRangeX: Float,
        arcRadius: Float,
        arcWidth: Float,
        arcAngleTotal: Float,
        arcPosY: Float,
    ) {
        shader.setFloatUniform("uResolution", width, height)
        shader.setFloatUniform("uFlashOrigin", originX, originYGl)
        shader.setFloatUniform("uDensity", uDensity)
        shader.setFloatUniform("uAlpha", flashVisAlpha, arcVisAlpha)
        shader.setFloatUniform("uFlashAlpha", flashAlphaX, flashAlphaY, flashAlphaZ)
        shader.setFloatUniform("uFlashRad", flashRadX, flashRadY)
        shader.setFloatUniform(
            "uFlashParams",
            flashFadePara,
            flashInRatio,
            flashInRatioXY,
            flashInFadeRange,
        )
        shader.setFloatUniform(
            "uFlashParams2",
            flashInFadePara,
            flashFadeParaDis,
            flashDisRange,
            flashDisRangeX,
        )
        shader.setFloatUniform("uArcParams", arcRadius, arcWidth, arcAngleTotal, arcPosY)
        canvas.drawRect(0f, 0f, width, height, paint)
    }

    companion object {
        private val SOURCE =
            """
            uniform float2 uResolution;
            uniform float2 uFlashOrigin;
            uniform float uDensity;
            uniform float2 uAlpha;
            uniform float3 uFlashAlpha;
            uniform float2 uFlashRad;
            uniform float4 uFlashParams;
            uniform float4 uFlashParams2;
            uniform float4 uArcParams;

            const float MINRANGE = 4.0;
            const float DISPERSION_SCALE = 0.85;
            const float4 FLASH_COLOR_OUT = float4(0.8745098, 0.4666667, 0.1215686, 0.51);

            float revSmooth(float hi, float lo, float x) {
                float t = clamp((x - hi) / min(lo - hi, -0.0001), 0.0, 1.0);
                return t * t * (3.0 - 2.0 * t);
            }

            float smoothMax(float a, float b, float k) {
                float h = clamp(0.5 + 0.5 * (a - b) / k, 0.0, 1.0);
                return mix(b, a, h) + k * h * (1.0 - h);
            }

            float smoothMin(float a, float b, float k) {
                float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
                return mix(b, a, h) - k * h * (1.0 - h);
            }

            float sdEllipseFade(float2 p, float2 rad, float rangeVal) {
                float2 pTran1 = p * float2(rad.y / rad.x, 1.0);
                float d1 = length(pTran1) - rad.y;
                float dWeight1 = max(d1, 0.0);

                float2 rad2 = ((rad.y + rangeVal * 0.5) / rad.y) * rad;
                float rawRad2X = rad2.x;
                rad2.x = smoothMax(rawRad2X, rad.x + rangeVal * 0.5, 10.0);
                rad2.x = smoothMin(rad2.x, 2.0 * rawRad2X, 10.0);

                float2 pTran2 = (p - float2(0.0, rangeVal * 0.5 - MINRANGE)) * float2(rad2.y / rad2.x, 1.0);
                float d2 = length(pTran2) - rad2.y;
                float dWeight2 = -min(d2, 0.0);

                float weight = dWeight1 / max(dWeight1 + dWeight2, 0.001);
                weight = smoothstep(0.0, 1.0, weight);
                return mix(d1, d2 + rangeVal, weight);
            }

            float sdArc(float2 p, float2 sc, float ra, float rb) {
                p.x = abs(p.x);
                return ((sc.y * p.x > sc.x * p.y) ? length(p - sc * ra) : abs(length(p) - ra)) - rb;
            }

            float noise(float2 p) {
                return fract(sin(dot(p.yx, float2(79.1214, 78.233))) * 43760.5453);
            }

            float softLight(float a, float b) {
                float l = b - (1.0 - 2.0 * a) * b * (1.0 - b);
                float h = b + (2.0 * a - 1.0) * (sqrt(max(b, 0.0)) - b);
                return mix(l, h, step(0.5, a));
            }

            half4 main(float2 xy) {
                float2 fragCoord = float2(xy.x, uResolution.y - xy.y);
                float2 rad = max(uFlashRad * uDensity, float2(0.001));
                float2 basePos = fragCoord - uFlashOrigin;
                float2 p = basePos - float2(0.0, rad.y);

                float4 flashColor = float4(0.0);
                if (uAlpha.x > 0.001 && rad.y > 0.01) {
                    float rangeValue = 2.0 * rad.y;
                    float len = length(basePos);

                    float4 valueD = float4(0.0);
                    float4 valueB = float4(0.0);
                    float4 valueIn = float4(0.0);

                    float rangeValueD = uFlashParams2.z * uFlashParams2.w * rad.y;
                    float dDis = sdEllipseFade(p, rad, rangeValueD);
                    if (dDis < rangeValueD && dDis > 0.0 && uFlashAlpha.z > 0.001) {
                        float lenSmoothD = revSmooth(1.2 * rangeValueD, 0.0, len);
                        lenSmoothD *= lenSmoothD;
                        lenSmoothD *= lenSmoothD;
                        lenSmoothD *= smoothstep(max(0.1 * rad.y, 0.0001), max(rad.y, 0.001), len);

                        float offsetD = max((1.0 - DISPERSION_SCALE) * 0.5, 0.0) * rangeValueD;
                        float rangeD = 0.5 * DISPERSION_SCALE * rangeValueD;

                        float mid1 = rangeD;
                        float left1 = mid1 + rangeD;
                        float right1 = mid1 - rangeD;

                        float mid2 = mid1 + offsetD;
                        float left2 = mid2 + rangeD;
                        float right2 = mid2 - rangeD;

                        float mid3 = mid2 + offsetD;
                        float left3 = mid3 + rangeD;
                        float right3 = mid3 - rangeD;

                        float vD1 = revSmooth(left1, mid1, dDis) - revSmooth(mid1, right1, dDis);
                        float vD2 = revSmooth(left2, mid2, dDis) - revSmooth(mid2, right2, dDis);
                        float vD3 = revSmooth(left3, mid3, dDis) - revSmooth(mid3, right3, dDis);

                        float4 colorD = float4(vD3, vD2, vD1, max(vD1, max(vD2, vD3)));
                        float4 colorDPow = colorD * colorD;
                        colorDPow *= colorDPow;
                        valueD = mix(colorDPow, colorD, uFlashParams2.y) * lenSmoothD;
                    }

                    float d = sdEllipseFade(p, rad, rangeValue);
                    if (d < rangeValue && uFlashAlpha.y > 0.001) {
                        float val = revSmooth(rangeValue, 0.0, d);
                        float valPow = val * val;
                        valPow *= valPow;

                        float lenB = length(float2(p.x * rad.y / rad.x, p.y + rad.y));
                        val = mix(valPow, val, uFlashParams.x) * revSmooth(4.0 * rangeValue, 0.2 * rangeValue, lenB);

                        float alphaMix = revSmooth(2.0 * rangeValue, 0.0, lenB) * val;
                        float3 rgbB = mix(float3(1.0), FLASH_COLOR_OUT.rgb, (1.0 - alphaMix) * FLASH_COLOR_OUT.a);
                        valueB = float4(rgbB * val, val);
                    }

                    float2 radIn = max(rad * uFlashParams.y * float2(uFlashParams.z, 1.0), float2(0.001));
                    float rangeValueIn = uFlashParams.w * radIn.y;
                    float2 pIn = basePos - float2(0.0, radIn.y);
                    float dInB = sdEllipseFade(pIn, radIn, rangeValueIn);
                    if (uFlashAlpha.x > 0.001 && dInB < rangeValueIn) {
                        float val = revSmooth(rangeValueIn, 0.0, dInB);
                        float valPow = val * val;
                        valPow *= valPow;

                        float lenB = length(float2(pIn.x * radIn.y / radIn.x, pIn.y + radIn.y));
                        val = mix(valPow, val, uFlashParams2.x) * revSmooth(1.5 * rangeValueIn, 0.0, lenB);
                        valueIn = float4(val);
                    }

                    valueD *= uFlashAlpha.z;
                    valueB *= uFlashAlpha.y;
                    valueIn *= uFlashAlpha.x;

                    valueB.rgb += valueIn.rgb;
                    valueB.a = valueB.a * (1.0 - valueIn.a) + valueIn.a;

                    flashColor.a = valueB.a * (1.0 - valueD.a) + valueD.a;
                    flashColor.rgb = valueB.rgb * (1.0 - valueD.a) + valueD.rgb;
                }

                float4 arcColor = float4(0.0);
                if (uAlpha.y > 0.001) {
                    float arcRadius = uArcParams.x * uDensity;
                    float arcWidth = uArcParams.y * uDensity;
                    float arcAngleRange = uArcParams.z;
                    float2 pos = basePos - float2(0.0, uArcParams.w * uDensity) + float2(0.0, arcRadius + arcWidth);

                    if (abs(length(pos) - arcRadius) < arcWidth + 4.0) {
                        float arcA = 1.5707963 - arcAngleRange;
                        float2 sc = float2(cos(arcA), sin(arcA));
                        float sdf = sdArc(pos, sc, arcRadius, arcWidth);
                        float valInner = revSmooth(1.8, -1.8, sdf);
                        arcColor = float4(valInner);
                    }
                }

                flashColor *= uAlpha.x;
                arcColor *= uAlpha.y;

                float4 reColor;
                reColor.rgb = flashColor.rgb * (1.0 - arcColor.a) + arcColor.rgb;
                reColor.a = flashColor.a * (1.0 - arcColor.a) + arcColor.a;
                reColor = clamp(reColor, float4(0.0), float4(1.0));

                if (reColor.a < 0.001) {
                    return half4(0.0);
                }

                float2 uvPos = fragCoord * 0.01;
                float n1 = clamp((noise(uvPos) - 0.5) * 0.05 + 0.5, 0.0, 1.0);
                float n2 = clamp((noise(uvPos + 0.013) - 0.5) * 0.043 + 0.5, 0.0, 1.0);
                float n3 = clamp((noise(uvPos + 0.025) - 0.5) * 0.047 + 0.5, 0.0, 1.0);
                reColor.r = clamp(softLight(n1, reColor.r), 0.0, 1.0);
                reColor.g = clamp(softLight(n2, reColor.g), 0.0, 1.0);
                reColor.b = clamp(softLight(n3, reColor.b), 0.0, 1.0);
                reColor.rgb = min(reColor.rgb, float3(reColor.a));
                return half4(reColor);
            }
            """
                .trimIndent()
    }
}

private class ArcFlashlightCardBlurView(
    context: Context,
    private var cornerRadiusPx: Float,
    private var blurRadiusPx: Int,
) : View(context) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var blurDrawable: BackgroundBlurDrawable? = null
    private val fallbackDrawable =
        GradientDrawable().apply {
            setColor(CARD_FALLBACK_BG_COLOR)
            cornerRadius = cornerRadiusPx
        }
    private val blurEnabledListener = Consumer<Boolean> { enabled -> applyBlurState(enabled) }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        background = fallbackDrawable
    }

    fun updateParams(cornerRadiusPx: Float, blurRadiusPx: Int) {
        if (this.cornerRadiusPx == cornerRadiusPx && this.blurRadiusPx == blurRadiusPx) return
        this.cornerRadiusPx = cornerRadiusPx
        this.blurRadiusPx = blurRadiusPx
        fallbackDrawable.cornerRadius = cornerRadiusPx
        applyBlurState(windowManager?.isCrossWindowBlurEnabled == true)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        blurDrawable =
            viewRootImpl?.createBackgroundBlurDrawable()?.apply {
                setApplyRenderNodeAlpha(true)
            }
        windowManager?.addCrossWindowBlurEnabledListener(blurEnabledListener)
        applyBlurState(windowManager?.isCrossWindowBlurEnabled == true)
    }

    override fun onDetachedFromWindow() {
        windowManager?.removeCrossWindowBlurEnabledListener(blurEnabledListener)
        blurDrawable?.setBlurRadius(0)
        blurDrawable = null
        background = fallbackDrawable
        super.onDetachedFromWindow()
    }

    private fun applyBlurState(enabled: Boolean) {
        val drawable = blurDrawable
        if (enabled && drawable != null && blurRadiusPx > 0) {
            drawable.setCornerRadius(cornerRadiusPx)
            drawable.setBlurRadius(blurRadiusPx)
            drawable.setColor(CARD_BLUR_TINT_COLOR)
            background = drawable
        } else {
            drawable?.setBlurRadius(0)
            fallbackDrawable.cornerRadius = cornerRadiusPx
            background = fallbackDrawable
        }
    }
}
