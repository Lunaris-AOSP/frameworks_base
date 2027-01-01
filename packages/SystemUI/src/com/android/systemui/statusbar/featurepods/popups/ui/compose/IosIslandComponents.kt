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

import android.media.AudioManager
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.SportsScore
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.res.R
import com.android.systemui.statusbar.featurepods.info.ui.compose.InfoGlyph
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipId
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupContentModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.SystemEventKind
import com.android.systemui.statusbar.featurepods.screenrecord.shared.model.ScreenRecordPopupModel
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

internal object IosColors {
    val SurfaceElevated = Color(0xFF1C1C1E)
    val NeutralCircle = Color(0xFF2C2C2E)
    val NeutralPill = Color(0xFF2C2C2E)
    val SecondaryText = Color(0xFF8E8E93)
    val Green = Color(0xFF30D158)
    val GreenSoftBg = Color(0x2E30D158)
    val Red = Color(0xFFFF3B30)
    val RedText = Color(0xFFFF453A)
    val RedSoftBg = Color(0x33FF453A)
    val Orange = Color(0xFFFF9F0A)
    val OrangeSoftBg = Color(0x3DFF9F0A)
    val Blue = Color(0xFF0A84FF)
    val BlueSoftBg = Color(0x2E0A84FF)
    val Cyan = Color(0xFF64D2FF)
    val Indigo = Color(0xFF5E5CE6)
    val Lavender = Color(0xFFA489FA)
    val Pink = Color(0xFFFF375F)
    val Purple = Color(0xFFBF5AF2)
    val Yellow = Color(0xFFFFD60A)
    val GlassElevated = Color(0x991C1C1E)
    val GlassNeutral = Color(0xA62C2C2E)
}

@Composable
internal fun iosPrimaryText(): Color = LocalLunarisBarColors.current.content

@Composable
internal fun iosSecondaryText(): Color {
    val colors = LocalLunarisBarColors.current
    if (colors.glass) return colors.content.copy(alpha = 0.8f)
    return if (colors.dark) IosColors.SecondaryText else colors.content.copy(alpha = 0.62f)
}

@Composable
internal fun iosNeutralContainer(): Color {
    val colors = LocalLunarisBarColors.current
    if (colors.glass) return IosColors.GlassNeutral
    return if (colors.dark) IosColors.NeutralCircle else colors.content.copy(alpha = 0.10f)
}

@Composable
internal fun iosElevatedContainer(): Color {
    val colors = LocalLunarisBarColors.current
    if (colors.glass) return IosColors.GlassElevated
    return if (colors.dark) IosColors.SurfaceElevated else colors.content.copy(alpha = 0.08f)
}

@Composable
internal fun IosCircleButton(
    icon: ImageVector,
    contentDescription: String?,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    iconSize: Dp = 22.dp,
    enabled: Boolean = true,
) {
    val settings = LocalLunarisBarState.current.settings
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by
        animateFloatAsState(
            targetValue = if (pressed) 0.90f else 1f,
            animationSpec =
                spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
            label = "ios_circle_scale",
        )
    val animatedBg by
        animateColorAsState(
            targetValue = containerColor,
            animationSpec = tween(180),
            label = "ios_circle_bg",
        )
    val animatedFg by
        animateColorAsState(
            targetValue = contentColor,
            animationSpec = tween(180),
            label = "ios_circle_fg",
        )

    Box(
        modifier =
            modifier
                .size(size)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(animatedBg)
                .clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = {
                        if (settings.isHapticsEnabled) {
                            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        }
                        onClick()
                    },
                ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = animatedFg,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
internal fun IosStopRecordButton(
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
) {
    val settings = LocalLunarisBarState.current.settings
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by
        animateFloatAsState(
            targetValue = if (pressed) 0.88f else 1f,
            animationSpec =
                spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
            label = "ios_stop_scale",
        )
    val primary = iosPrimaryText()
    val innerSize = size * 0.44f

    Box(
        modifier =
            modifier
                .size(size)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .border(2.dp, primary.copy(alpha = 0.92f), CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = {
                        if (settings.isHapticsEnabled) {
                            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        }
                        onClick()
                    },
                )
                .semantics {
                    if (contentDescription != null) {
                        this.contentDescription = contentDescription
                    }
                    role = Role.Button
                },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier.size(innerSize)
                    .clip(RoundedCornerShape(4.dp))
                    .background(IosColors.Red)
        )
    }
}

@Composable
internal fun IosPillButton(
    label: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    height: Dp = 46.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
    fullWidth: Boolean = false,
) {
    val settings = LocalLunarisBarState.current.settings
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by
        animateFloatAsState(
            targetValue = if (pressed) 0.95f else 1f,
            animationSpec =
                spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
            label = "ios_pill_scale",
        )
    val animatedBg by
        animateColorAsState(
            targetValue = containerColor,
            animationSpec = tween(180),
            label = "ios_pill_bg",
        )
    val animatedFg by
        animateColorAsState(
            targetValue = contentColor,
            animationSpec = tween(180),
            label = "ios_pill_fg",
        )

    Row(
        modifier =
            modifier
                .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = height)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(animatedBg)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = {
                        if (settings.isHapticsEnabled) {
                            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        }
                        onClick()
                    },
                )
                .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = animatedFg,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = label,
            color = animatedFg,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun IosCircularProgressRing(
    progress: Float?,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    strokeWidth: Dp = 3.5.dp,
    trackColor: Color = color.copy(alpha = 0.24f),
    indeterminate: Boolean = false,
    centerContent: @Composable BoxScope.() -> Unit = {},
) {
    val animatedProgress by
        animateFloatAsState(
            targetValue = (progress ?: 0f).coerceIn(0f, 1f),
            animationSpec = tween(350, easing = FastOutSlowInEasing),
            label = "ios_ring_progress",
        )
    val spin =
        if (indeterminate) {
            val transition = rememberInfiniteTransition(label = "ios_ring_spin")
            val angle by
                transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec =
                        infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
                    label = "ios_ring_angle",
                )
            angle
        } else 0f

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val stroke = strokeWidth.toPx()
            val inset = stroke / 2f
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            val startAngle = if (indeterminate) -90f + spin else -90f
            val sweepAngle = if (indeterminate) 110f else 360f * animatedProgress
            if (sweepAngle > 0.5f) {
                drawArc(
                    color = color,
                    startAngle = startAngle,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        centerContent()
    }
}

@Composable
internal fun IosBatteryRingBadge(
    level: Int,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    strokeWidth: Dp = 3.5.dp,
    fontSize: TextUnit = 12.sp,
    showPercentSign: Boolean = true,
) {
    val clamped = level.coerceIn(0, 100)
    val ringColor = if (clamped <= 20) IosColors.Red else IosColors.Green
    IosCircularProgressRing(
        progress = clamped / 100f,
        color = ringColor,
        modifier = modifier,
        size = size,
        strokeWidth = strokeWidth,
    ) {
        Text(
            text = if (showPercentSign) "$clamped%" else "$clamped",
            color = ringColor,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}

@Composable
internal fun IosPulsingDot(
    color: Color = IosColors.Red,
    size: Dp = 8.dp,
    animated: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val alpha =
        if (animated && !LocalLunarisBarState.current.settings.isReducedMotion) {
            val transition = rememberInfiniteTransition(label = "ios_pulse_dot")
            val animatedAlpha by
                transition.animateFloat(
                    initialValue = 1f,
                    targetValue = 0.35f,
                    animationSpec =
                        infiniteRepeatable(
                            tween(700, easing = FastOutSlowInEasing),
                            RepeatMode.Reverse,
                        ),
                    label = "ios_pulse_dot_alpha",
                )
            animatedAlpha
        } else 1f
    Box(
        modifier =
            modifier.size(size).graphicsLayer { this.alpha = alpha }.clip(CircleShape).background(color)
    )
}

@Composable
internal fun IosLiveWaveform(
    color: Color = IosColors.Red,
    isAnimating: Boolean = true,
    barCount: Int = 13,
    showTrailingDots: Boolean = true,
    modifier: Modifier = Modifier.height(26.dp),
) {
    val reduced = LocalLunarisBarState.current.settings.isReducedMotion
    val phase =
        if (isAnimating && !reduced) {
            val transition = rememberInfiniteTransition(label = "ios_live_wave")
            val animatedPhase by
                transition.animateFloat(
                    initialValue = 0f,
                    targetValue = (2.0 * PI).toFloat(),
                    animationSpec =
                        infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
                    label = "ios_live_wave_phase",
                )
            animatedPhase
        } else 0f

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cy = h / 2f
        val barWidth = 2.2.dp.toPx()
        val gap = 2.6.dp.toPx()
        val barsTotalWidth = barCount * barWidth + (barCount - 1) * gap
        val startX = 0f
        for (i in 0 until barCount) {
            val centerRatio = 1f - (kotlin.math.abs(i - (barCount - 1) / 2f) / (barCount / 2f))
            val envelope = 0.32f + 0.68f * centerRatio
            val wave =
                if (isAnimating && !reduced) {
                    val s1 = sin(phase + i * 0.72f)
                    val s2 = sin(phase * 1.7f - i * 0.45f)
                    0.35f + 0.65f * ((s1 * 0.6f + s2 * 0.4f + 1f) / 2f)
                } else {
                    0.45f
                }
            val barH = (h * envelope * wave).coerceAtLeast(3.dp.toPx())
            val x = startX + i * (barWidth + gap) + barWidth / 2f
            if (x > w) break
            drawLine(
                color = color,
                start = Offset(x, cy - barH / 2f),
                end = Offset(x, cy + barH / 2f),
                strokeWidth = barWidth,
                cap = StrokeCap.Round,
            )
        }
        if (showTrailingDots) {
            val dotSpacing = 4.2.dp.toPx()
            val dotRadius = 0.9.dp.toPx()
            var x = barsTotalWidth + 5.dp.toPx()
            val maxDotX = w - dotRadius
            val span = (maxDotX - x).coerceAtLeast(1f)
            while (x < maxDotX) {
                val fade = (1f - ((x - (barsTotalWidth + 5.dp.toPx())) / span)).coerceIn(0.12f, 0.55f)
                drawCircle(
                    color = color.copy(alpha = fade),
                    radius = dotRadius,
                    center = Offset(x, cy),
                )
                x += dotSpacing
            }
        }
    }
}

private val MinimalWaveBaseHeights = floatArrayOf(0.24f, 0.62f, 0.96f, 0.50f, 0.80f, 0.34f)

@Composable
internal fun IosMinimalWaveformGlyph(
    colors: List<Color>,
    size: Dp,
    animated: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalLunarisBarState.current.settings.isReducedMotion
    val phase =
        if (animated && !reduced) {
            val transition = rememberInfiniteTransition(label = "ios_min_wave")
            val animatedPhase by
                transition.animateFloat(
                    initialValue = 0f,
                    targetValue = (2.0 * PI).toFloat(),
                    animationSpec =
                        infiniteRepeatable(tween(950, easing = LinearEasing), RepeatMode.Restart),
                    label = "ios_min_wave_phase",
                )
            animatedPhase
        } else 0f
    val brush =
        remember(colors) {
            if (colors.size >= 2) Brush.horizontalGradient(colors)
            else Brush.horizontalGradient(listOf(colors.first(), colors.first()))
        }

    Canvas(modifier = modifier.size(size)) {
        val barCount = MinimalWaveBaseHeights.size
        val barWidth = this.size.width / 12.5f
        val gap = (this.size.width - barCount * barWidth) / (barCount + 1)
        val cy = this.size.height / 2f
        for (i in 0 until barCount) {
            val mod =
                if (animated && !reduced) 0.55f + 0.45f * ((sin(phase + i * 1.05f) + 1f) / 2f)
                else 1f
            val h = (this.size.height * MinimalWaveBaseHeights[i] * mod).coerceAtLeast(barWidth)
            val x = gap + i * (barWidth + gap) + barWidth / 2f
            drawLine(
                brush = brush,
                start = Offset(x, cy - h / 2f),
                end = Offset(x, cy + h / 2f),
                strokeWidth = barWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
internal fun IosUnlockGlyph(
    isFingerprint: Boolean,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    if (isFingerprint) {
        Icon(
            painter = painterResource(R.drawable.dynamic_island_fingerprint),
            contentDescription = null,
            tint = IosColors.Green,
            modifier = modifier.size(size),
        )
    } else {
        IosFaceUnlockGlyph(size = size, modifier = modifier)
    }
}

@Composable
private fun IosFaceUnlockGlyph(
    color: Color = IosColors.Green,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val cornerPaths = remember { Array(4) { Path() } }
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = (w * 0.105f).coerceAtLeast(1.4.dp.toPx())
        val pad = sw
        val arm = w * 0.22f
        val r = w * 0.14f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        cornerPaths[0].apply {
            rewind()
            moveTo(pad, pad + arm)
            lineTo(pad, pad + r)
            quadraticTo(pad, pad, pad + r, pad)
            lineTo(pad + arm, pad)
        }
        cornerPaths[1].apply {
            rewind()
            moveTo(w - pad - arm, pad)
            lineTo(w - pad - r, pad)
            quadraticTo(w - pad, pad, w - pad, pad + r)
            lineTo(w - pad, pad + arm)
        }
        cornerPaths[2].apply {
            rewind()
            moveTo(pad, h - pad - arm)
            lineTo(pad, h - pad - r)
            quadraticTo(pad, h - pad, pad + r, h - pad)
            lineTo(pad + arm, h - pad)
        }
        cornerPaths[3].apply {
            rewind()
            moveTo(w - pad - arm, h - pad)
            lineTo(w - pad - r, h - pad)
            quadraticTo(w - pad, h - pad, w - pad, h - pad - r)
            lineTo(w - pad, h - pad - arm)
        }
        for (p in cornerPaths) drawPath(p, color, style = stroke)
        drawLine(color, Offset(w * 0.36f, h * 0.34f), Offset(w * 0.36f, h * 0.44f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.64f, h * 0.34f), Offset(w * 0.64f, h * 0.44f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.50f, h * 0.36f), Offset(w * 0.50f, h * 0.53f), sw, StrokeCap.Round)
        drawArc(
            color = color,
            startAngle = 25f,
            sweepAngle = 130f,
            useCenter = false,
            topLeft = Offset(w * 0.34f, h * 0.46f),
            size = Size(w * 0.32f, h * 0.24f),
            style = stroke,
        )
    }
}

@Composable
internal fun IosScreenMirroringGlyph(
    color: Color = IosColors.Blue,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = (w * 0.095f).coerceAtLeast(1.4.dp.toPx())
        val cr = CornerRadius(w * 0.10f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.10f, h * 0.18f),
            size = Size(w * 0.56f, h * 0.42f),
            cornerRadius = cr,
            style = stroke,
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.34f, h * 0.40f),
            size = Size(w * 0.56f, h * 0.42f),
            cornerRadius = cr,
            style = stroke,
        )
    }
}

@Composable
internal fun IosTimerRingGlyph(
    color: Color = IosColors.Orange,
    progress: Float? = null,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = (w * 0.10f).coerceAtLeast(1.5.dp.toPx())
        val inset = sw
        val arcSize = Size(w - inset * 2f, h - inset * 2f)
        drawArc(
            color = color.copy(alpha = 0.28f),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = sw, cap = StrokeCap.Round),
        )
        drawArc(
            color = color,
            startAngle = -90f,
            sweepAngle = 360f * (progress?.coerceIn(0.08f, 1f) ?: 0.78f),
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = sw, cap = StrokeCap.Round),
        )
        val cx = w / 2f
        val cy = h / 2f
        drawLine(
            color = color,
            start = Offset(cx, cy),
            end = Offset(cx - w * 0.14f, cy - h * 0.18f),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
        drawCircle(color = color, radius = sw * 0.65f, center = Offset(cx, cy))
    }
}

@Composable
internal fun IosTransferArrowGlyph(
    isUpload: Boolean,
    color: Color = IosColors.Blue,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val head = remember { Path() }
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = (w * 0.16f).coerceAtLeast(1.5.dp.toPx())
        val cx = w / 2f
        val tip = if (isUpload) h * 0.12f else h * 0.88f
        val headBaseY = if (isUpload) h * 0.44f else h * 0.56f
        drawLine(color, Offset(cx, h * 0.12f), Offset(cx, h * 0.88f), sw, StrokeCap.Round)
        head.apply {
            rewind()
            moveTo(w * 0.18f, headBaseY)
            lineTo(cx, tip)
            lineTo(w * 0.82f, headBaseY)
        }
        drawPath(
            head,
            color,
            style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
internal fun IosMinimalChipGlyph(
    viewModel: PopupChipModel.Shown,
    size: Dp,
    animated: Boolean = true,
    batteryPercentOverride: Int? = null,
    showRingNumber: Boolean = true,
    modifier: Modifier = Modifier,
): Boolean {
    when (val content = viewModel.popupContent) {
        is PopupContentModel.ScreenRecord -> {
            Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
                val isPaused =
                    (content.model as? ScreenRecordPopupModel.Recording)?.isPaused == true
                IosPulsingDot(
                    color = IosColors.Red,
                    size = size * 0.60f,
                    animated = animated && !isPaused,
                )
            }
            return true
        }
        is PopupContentModel.Alarm -> {
            IosTimerRingGlyph(color = IosColors.Red, progress = 0.82f, size = size, modifier = modifier)
            return true
        }
        is PopupContentModel.Stopwatch -> {
            IosTimerRingGlyph(color = IosColors.Orange, progress = 0.72f, size = size, modifier = modifier)
            return true
        }
        is PopupContentModel.Flashlight -> {
            Icon(
                imageVector = Icons.Filled.FlashlightOn,
                contentDescription = null,
                tint = IosColors.Yellow,
                modifier = modifier.size(size * 0.85f),
            )
            return true
        }
        is PopupContentModel.LiveScore -> {
            if (viewModel.icons.isEmpty()) {
                Icon(
                    imageVector = Icons.Filled.SportsScore,
                    contentDescription = null,
                    tint = IosColors.Green,
                    modifier = modifier.size(size * 0.85f),
                )
                return true
            }
            return false
        }
        is PopupContentModel.Media -> {
            if (content.model.artworkIcon == null) {
                IosMinimalWaveformGlyph(
                    colors = listOf(IosColors.Pink, IosColors.Purple),
                    size = size,
                    animated = animated && content.model.isPlaying,
                    modifier = modifier,
                )
                return true
            }
            return false
        }
        PopupContentModel.None -> {
            if (viewModel.sourceNotificationKey != null) return false
            if (viewModel.chipId == PopupChipId.ShareScreenPrivacyIndicator) {
                IosScreenMirroringGlyph(color = IosColors.Blue, size = size, modifier = modifier)
            } else {
                Icon(
                    imageVector = Icons.Filled.PrivacyTip,
                    contentDescription = null,
                    tint = IosColors.Green,
                    modifier = modifier.size(size * 0.85f),
                )
            }
            return true
        }
        is PopupContentModel.SystemEvent -> {
            when (content.kind) {
                SystemEventKind.Call -> {
                    Icon(
                        imageVector = Icons.Filled.Call,
                        contentDescription = null,
                        tint = IosColors.Green,
                        modifier = modifier.size(size * 0.82f),
                    )
                    return true
                }
                SystemEventKind.Charging -> {
                    val pct =
                        batteryPercentOverride
                            ?: content.progress?.let { (it * 100f).roundToInt() }
                            ?: content.prominentText?.filter { it.isDigit() }?.toIntOrNull()
                    if (pct != null) {
                        if (showRingNumber) {
                            IosBatteryRingBadge(
                                level = pct,
                                size = size,
                                strokeWidth = 2.dp,
                                fontSize = (size.value * if (pct >= 100) 0.30f else 0.37f).sp,
                                showPercentSign = false,
                                modifier = modifier,
                            )
                        } else {
                            val ringColor = if (pct <= 20) IosColors.Red else IosColors.Green
                            IosCircularProgressRing(
                                progress = pct / 100f,
                                color = ringColor,
                                size = size,
                                strokeWidth = 2.dp,
                                modifier = modifier,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Bolt,
                                    contentDescription = null,
                                    tint = ringColor,
                                    modifier = Modifier.size(size * 0.56f),
                                )
                            }
                        }
                        return true
                    }
                    return false
                }
                SystemEventKind.Bluetooth -> {
                    val pct =
                        batteryPercentOverride
                            ?: content.progress?.let { (it * 100f).roundToInt() }
                    if (pct != null) {
                        if (showRingNumber) {
                            IosBatteryRingBadge(
                                level = pct,
                                size = size,
                                strokeWidth = 2.dp,
                                fontSize = (size.value * if (pct >= 100) 0.30f else 0.37f).sp,
                                showPercentSign = false,
                                modifier = modifier,
                            )
                        } else {
                            val ringColor = if (pct <= 20) IosColors.Red else IosColors.Green
                            IosCircularProgressRing(
                                progress = pct / 100f,
                                color = ringColor,
                                size = size,
                                strokeWidth = 2.dp,
                                modifier = modifier,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Bluetooth,
                                    contentDescription = null,
                                    tint = ringColor,
                                    modifier = Modifier.size(size * 0.54f),
                                )
                            }
                        }
                        return true
                    }
                    return false
                }
                SystemEventKind.Timer -> {
                    val progress = rememberTimerProgress(content) ?: content.progress
                    IosTimerRingGlyph(
                        color = IosColors.Orange,
                        progress = progress,
                        size = size,
                        modifier = modifier,
                    )
                    return true
                }
                SystemEventKind.Recording -> {
                    IosMinimalWaveformGlyph(
                        colors = listOf(IosColors.Red),
                        size = size,
                        animated = animated && content.pulse,
                        modifier = modifier,
                    )
                    return true
                }
                SystemEventKind.Unlock -> {
                    IosUnlockGlyph(
                        isFingerprint = content.isFingerprintUnlock,
                        size = size,
                        modifier = modifier,
                    )
                    return true
                }
                SystemEventKind.Ringer -> {
                    val icon =
                        when (content.ringerMode) {
                            AudioManager.RINGER_MODE_SILENT -> Icons.Filled.NotificationsOff
                            AudioManager.RINGER_MODE_VIBRATE -> Icons.Filled.Vibration
                            else -> Icons.Filled.Notifications
                        }
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = modifier.size(size * 0.82f),
                    )
                    return true
                }
                SystemEventKind.Dnd -> {
                    Icon(
                        imageVector = Icons.Filled.Bedtime,
                        contentDescription = null,
                        tint = IosColors.Lavender,
                        modifier = modifier.size(size * 0.85f),
                    )
                    return true
                }
                SystemEventKind.Hotspot -> {
                    Icon(
                        imageVector = Icons.Filled.WifiTethering,
                        contentDescription = null,
                        tint = IosColors.Green,
                        modifier = modifier.size(size * 0.85f),
                    )
                    return true
                }
                SystemEventKind.Vpn -> {
                    Icon(
                        imageVector = Icons.Filled.VpnLock,
                        contentDescription = null,
                        tint = IosColors.Indigo,
                        modifier = modifier.size(size * 0.82f),
                    )
                    return true
                }
                SystemEventKind.NowPlaying -> {
                    IosMinimalWaveformGlyph(
                        colors = listOf(Color.White),
                        size = size,
                        animated = animated,
                        modifier = modifier,
                    )
                    return true
                }
                SystemEventKind.Ongoing -> {
                    if (content.live != null) {
                        LiveActivityChipGlyph(content.live, size, animated, modifier)
                        return true
                    }
                    if (content.progress != null || content.indeterminate) {
                        val spinning =
                            content.indeterminate &&
                                animated &&
                                !LocalLunarisBarState.current.settings.isReducedMotion
                        IosCircularProgressRing(
                            progress = content.progress.takeIf { !content.indeterminate } ?: 0.3f,
                            color = IosColors.Blue,
                            size = size,
                            strokeWidth = 2.dp,
                            indeterminate = spinning,
                            modifier = modifier,
                        ) {
                            IosTransferArrowGlyph(
                                isUpload = content.isUpload,
                                color = IosColors.Blue,
                                size = size * 0.5f,
                            )
                        }
                        return true
                    }
                    return false
                }
                SystemEventKind.Notification,
                SystemEventKind.RecentApps -> return false
            }
        }
        is PopupContentModel.Info -> {
            InfoGlyph(content.model, size, LocalLunarisBarColors.current.miniContent, modifier)
            return true
        }
        is PopupContentModel.Utility -> return false
    }
}
