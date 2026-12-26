/*
 * Copyright (C) 2025-2026 AxionOS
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

package com.android.systemui.qs.panels.ui.compose

import android.content.Context
import android.graphics.drawable.Drawable
import android.service.quicksettings.Tile.STATE_ACTIVE
import android.service.quicksettings.Tile.STATE_INACTIVE
import android.service.quicksettings.Tile.STATE_UNAVAILABLE
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.android.compose.modifiers.thenIf
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.qs.composefragment.mist.LocalBlurEnabled
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsTileStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsBluetoothTileStyle
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults.longPressLabelSettings
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LargeTileLabels
import com.android.systemui.qs.panels.ui.compose.infinitegrid.SmallTileContent
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TileColors
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TileLabel
import com.android.systemui.qs.panels.ui.compose.infinitegrid.bounceScale
import com.android.systemui.qs.panels.ui.viewmodel.AccessibilityUiState
import com.android.systemui.qs.ui.compose.borderOnFocus

val LocalTileScale = staticCompositionLocalOf { 1f }
val LocalAxQsTileStyle = staticCompositionLocalOf { AxQsTileStyle.PILL }
val LocalLunarisQsBluetoothTileStyle =
    staticCompositionLocalOf { LunarisQsBluetoothTileStyle.CLASSIC }
val LocalAxTileAnimationStyle = staticCompositionLocalOf { 0 }
val LocalAxTileHaptic = staticCompositionLocalOf { true }
val LocalAxBrightnessSliderHaptic = staticCompositionLocalOf { true }
val LocalAxVolumeSliderHaptic = staticCompositionLocalOf { true }
val LocalAxHeaderClockStyle = staticCompositionLocalOf { 0 }
val LocalAxFullColorDualTargetTiles = staticCompositionLocalOf { false }

@Composable
fun computeTileScale(): Float {
    val sw = LocalConfiguration.current.smallestScreenWidthDp
    return (sw / 411f).coerceAtMost(1f)
}

object AxTileDefaults {
    val LargeIconSize = 26.dp
    val IconSize = 24.dp
    val TileHeight = 72.dp
    val TileSpacing = 20.dp
    val InactiveCornerRadius = 50.dp
    val DividerWidth = 1.dp
    val DividerHeight = 16.dp
    val DividerLabelSpacing = 10.dp
    val LargeTileStartPadding = 16.dp
    val LargeTileEndPadding = 16.dp

    @Composable
    fun dividerColor(state: Int): Color {
        val activeGradient = rememberLunarisQsGradient()
        val tileBgGradient = rememberLunarisQsTileBackgroundGradient()
        return when (state) {
            STATE_ACTIVE -> {
                val fg =
                    if (activeGradient.tileBrush() != null) activeGradient.contentColor
                    else MaterialTheme.colorScheme.onPrimary
                fg.copy(alpha = 0.2f)
            }
            STATE_INACTIVE -> {
                val fg =
                    if (tileBgGradient.enabled) tileBgGradient.contentColor
                    else MaterialTheme.colorScheme.onSurface
                fg.copy(alpha = 0.15f)
            }
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.1f)
        }
    }

    @Composable
    @ReadOnlyComposable
    fun backgroundColor(): Color {
        return when {
            !LocalBlurEnabled.current -> MaterialTheme.colorScheme.surfaceBright
            LocalLunarisQsCosTileBackground.current -> LocalAndroidColorScheme.current.surfaceEffect2
            else -> LocalAndroidColorScheme.current.surfaceEffect1
        }
    }

    @Composable
    @ReadOnlyComposable
    fun sliderTileInnerBackgroundColor(): Color {
        if (!LocalBlurEnabled.current) {
            return insetTileNoBlurBackgroundColor()
        }
        val background = backgroundColor()
        return background.copy(alpha = (background.alpha + 0.02f).coerceAtMost(1f))
    }

    @Composable
    @ReadOnlyComposable
    fun folderPreviewTileBackgroundColor(): Color {
        return when {
            !LocalBlurEnabled.current -> insetTileNoBlurBackgroundColor()
            LocalLunarisQsCosTileBackground.current -> LocalAndroidColorScheme.current.surfaceEffect1
            else -> sliderTileInnerBackgroundColor()
        }
    }

    @Composable
    @ReadOnlyComposable
    private fun insetTileNoBlurBackgroundColor(): Color {
        val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
        return colorResource(
            if (isDark) android.R.color.system_neutral1_900
            else android.R.color.system_neutral1_300
        )
    }
}

private fun usesPillShape(span: AxQsSpan, style: AxQsTileStyle, state: Int): Boolean =
    span.rows == 1 && style.usesPillShape(isActive = state == STATE_ACTIVE)

private val AxQsRoundedSquareCornerSize =
    object : CornerSize {
        override fun toPx(shapeSize: Size, density: Density): Float =
            with(density) { AxQsControlCornerRadius.toPx() }
                .coerceAtMost(
                    shapeSize.minDimension * (AxQsControlCornerRadius / AxTileDefaults.TileHeight)
                )
    }

internal val AxQsRoundedSquareShape = RoundedCornerShape(AxQsRoundedSquareCornerSize)

internal fun axQsTileShape(
    span: AxQsSpan,
    style: AxQsTileStyle = AxQsTileStyle.PILL,
    state: Int = STATE_INACTIVE,
): RoundedCornerShape =
    if (usesPillShape(span, style, state)) CircleShape
    else AxQsRoundedSquareShape

@Composable
internal fun animateAxQsInsetTileShape(active: Boolean): RoundedCornerShape {
    val pill = LocalAxQsTileStyle.current.usesPillShape(active)
    val corner = animateIntAsState(if (pill) 50 else 25, label = "AxQsInsetTileShape")
    return remember(corner) {
        val cornerSize =
            object : CornerSize {
                override fun toPx(shapeSize: Size, density: Density): Float =
                    shapeSize.minDimension * (corner.value / 100f)
            }
        RoundedCornerShape(cornerSize)
    }
}

@Composable
internal fun animateAxQsTileShape(span: AxQsSpan, state: Int): RoundedCornerShape {
    val pillProgress =
        animateFloatAsState(
            targetValue = if (usesPillShape(span, LocalAxQsTileStyle.current, state)) 1f else 0f,
            label = "AxQsTileShape",
        )
    return remember(pillProgress) {
        val corner =
            object : CornerSize {
                override fun toPx(shapeSize: Size, density: Density): Float {
                    val pillRadius = shapeSize.minDimension / 2f
                    val squareRadius = AxQsRoundedSquareCornerSize.toPx(shapeSize, density)
                    return squareRadius +
                        (pillRadius - squareRadius) * pillProgress.value.coerceIn(0f, 1f)
                }
            }
        RoundedCornerShape(corner)
    }
}

@Composable
fun AxLargeTileContent(
    label: String,
    secondaryLabel: String?,
    iconProvider: Context.() -> Icon,
    sideDrawable: Drawable?,
    colors: TileColors,
    squishiness: () -> Float,
    tileState: Int,
    span: AxQsSpan,
    isDualTarget: Boolean,
    modifier: Modifier = Modifier,
    isVisible: () -> Boolean = { true },
    accessibilityUiState: AccessibilityUiState? = null,
    iconShape: RoundedCornerShape = RoundedCornerShape(AxTileDefaults.InactiveCornerRadius),
    textScale: () -> Float = { 1f },
    toggleClick: (() -> Unit)? = null,
    toggleInteractionSource: MutableInteractionSource? = null,
    onLongClick: (() -> Unit)? = null,
    showDialogIndicator: Boolean = false,
    deviceArtwork: Drawable? = null,
    centeredDeviceArtwork: Boolean = false,
    labelsAtBottom: Boolean = false,
) {
    val iconOnlyActiveColor = usesIconOnlyActiveColor(span)
    if (centeredDeviceArtwork && span.columns == 2 && span.rows == 2) {
        AxCenteredDeviceTileContent(
            label = label,
            secondaryLabel = secondaryLabel,
            iconProvider = iconProvider,
            deviceArtwork = deviceArtwork,
            colors = colors,
            tileState = tileState,
            isVisible = isVisible,
            accessibilityUiState = accessibilityUiState,
            textScale = textScale,
            toggleClick = toggleClick,
            toggleInteractionSource = toggleInteractionSource,
            onLongClick = onLongClick,
            iconOnlyActiveColor = iconOnlyActiveColor,
            modifier = modifier,
        )
        return
    }

    if (span.rows == 1) {
        val useDualTargetStyle = isDualTarget && colors.iconBackground != Color.Transparent
        val scale = LocalTileScale.current
        val dualTargetBgModifier =
            if (useDualTargetStyle) {
                val iconBaseColor =
                    if (tileState != STATE_UNAVAILABLE) {
                        AxTileColorsDefaults.inactiveDualTargetTileColors().iconBackground
                    } else {
                        colors.iconBackground
                    }
                val animatedIconBackgroundColor =
                    animateColorAsState(
                        targetValue = iconBaseColor,
                        label = "AxQsDualTargetIconBackgroundColor",
                    )
                val iconActiveReveal =
                    animateLunarisQsActiveReveal(
                        active = tileState == STATE_ACTIVE,
                        label = "AxQsDualTargetIconActiveReveal",
                    )
                val activeGradient = rememberLunarisQsGradient()
                val activeTileBrush = activeGradient.tileBrush()
                val activeIconBrush =
                    activeTileBrush ?: SolidColor(MaterialTheme.colorScheme.primary)
                val revealProgressProvider =
                    remember(iconActiveReveal) { { iconActiveReveal.value } }
                val iconBgColorProvider =
                    remember(animatedIconBackgroundColor) { { animatedIconBackgroundColor.value } }
                Modifier.clip(iconShape)
                    .lunarisQsActiveColorReveal(
                        brush = activeIconBrush,
                        shape = iconShape,
                        progress = revealProgressProvider,
                        inactiveColor = iconBgColorProvider,
                        activeHasAlpha = activeTileBrush != null && activeGradient.hasAlpha,
                    )
            } else {
                Modifier
            }
        val iconTargetModifier =
            if (useDualTargetStyle) {
                Modifier.size(CommonTileDefaults.ToggleTargetSize * scale)
            } else {
                Modifier.fillMaxHeight().width(48.dp)
            }
        val longPressLabel = if (onLongClick != null) longPressLabelSettings() else null
        val focusBorderColor = MaterialTheme.colorScheme.secondary
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                modifier.padding(
                    start = 8.dp * scale,
                    end = AxTileDefaults.LargeTileEndPadding * scale,
                ),
        ) {
            Box(
                modifier =
                    iconTargetModifier
                        .then(dualTargetBgModifier)
                        .thenIf(toggleClick != null) {
                            Modifier.borderOnFocus(color = focusBorderColor, iconShape.topEnd)
                                .combinedClickable(
                                    interactionSource = toggleInteractionSource,
                                    onClick = toggleClick!!,
                                    onLongClick = onLongClick,
                                    onLongClickLabel = longPressLabel,
                                    hapticFeedbackEnabled = false,
                                )
                        },
                contentAlignment = Alignment.Center,
            ) {
                if (deviceArtwork != null && span == AxQsSpan.TileWideDefault) {
                    Image(
                        painter = rememberDrawablePainter(deviceArtwork),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier =
                            Modifier.size(40.dp * scale)
                                .clip(CircleShape)
                                .background(Color.White),
                    )
                } else {
                    SmallTileContent(
                        iconProvider = iconProvider,
                        color = colors.icon,
                        size = { AxTileDefaults.LargeIconSize * scale },
                    )
                }
            }

            if (isDualTarget && !useDualTargetStyle) {
                Box(
                    Modifier.width(AxTileDefaults.DividerWidth)
                        .height(AxTileDefaults.DividerHeight * scale)
                        .background(AxTileDefaults.dividerColor(tileState))
                )
            }
            Spacer(Modifier.width(AxTileDefaults.DividerLabelSpacing * scale))

            LargeTileLabels(
                label = label,
                secondaryLabel = secondaryLabel,
                colors = colors,
                accessibilityUiState = accessibilityUiState,
                isVisible = isVisible,
                modifier =
                    Modifier.weight(1f)
                        .bounceScale(TransformOrigin(0f, .5f), textScale),
            )
        }
        return
    }

    val scale = LocalTileScale.current
    val layoutDirection = LocalLayoutDirection.current
    val textOrigin = if (layoutDirection == LayoutDirection.Ltr) 0f else 1f

    Column(
        modifier =
            modifier.padding(
                start = AxTileDefaults.LargeTileStartPadding * scale,
                top = AxTileDefaults.LargeTileEndPadding * scale,
                end = AxTileDefaults.LargeTileEndPadding * scale,
                bottom = AxTileDefaults.LargeTileEndPadding * scale,
            )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            AxLargeTileIcon(
                iconProvider = iconProvider,
                colors = colors,
                tileState = tileState,
                scale = scale,
                toggleClick = toggleClick,
                toggleInteractionSource = toggleInteractionSource,
                onLongClick = onLongClick,
                deviceArtwork = deviceArtwork,
                iconOnlyActiveColor = iconOnlyActiveColor,
                modifier = Modifier.size(CommonTileDefaults.ToggleTargetSize),
            )
            if (span.columns > 1 && (showDialogIndicator || sideDrawable != null)) {
                val indicatorColor by
                    animateColorAsState(
                        if (iconOnlyActiveColor) colors.label else colors.icon,
                        label = "AxLargeTileIndicatorColor",
                    )
                val indicatorModifier =
                    Modifier.size(32.dp * scale)
                        .background(indicatorColor.copy(alpha = ICON_CHIP_ALPHA), CircleShape)
                        .padding(8.dp * scale)
                if (sideDrawable != null) {
                    Image(
                        painter = rememberDrawablePainter(sideDrawable),
                        contentDescription = null,
                        modifier = indicatorModifier,
                    )
                } else {
                    MaterialIcon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = indicatorColor,
                        modifier = indicatorModifier,
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        LargeTileLabels(
            label = label,
            secondaryLabel = secondaryLabel,
            colors = colors,
            fillHeight = !labelsAtBottom,
            accessibilityUiState = accessibilityUiState,
            isVisible = isVisible,
            modifier =
                Modifier.fillMaxWidth()
                    .bounceScale(TransformOrigin(textOrigin, 1f), textScale),
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun AxCenteredDeviceTileContent(
    label: String,
    secondaryLabel: String?,
    iconProvider: Context.() -> Icon,
    deviceArtwork: Drawable?,
    colors: TileColors,
    tileState: Int,
    isVisible: () -> Boolean,
    accessibilityUiState: AccessibilityUiState?,
    textScale: () -> Float,
    toggleClick: (() -> Unit)?,
    toggleInteractionSource: MutableInteractionSource?,
    onLongClick: (() -> Unit)?,
    iconOnlyActiveColor: Boolean,
    modifier: Modifier = Modifier,
) {
    val scale = LocalTileScale.current
    val animatedLabelColor = animateColorAsState(colors.label, label = "BluetoothTileLabelColor")
    val animatedSecondaryLabelColor =
        animateColorAsState(colors.secondaryLabel, label = "BluetoothTileSecondaryLabelColor")
    val longPressLabel = if (onLongClick != null) longPressLabelSettings() else null
    val focusBorderColor = MaterialTheme.colorScheme.secondary
    val iconShape = RoundedCornerShape(12.dp)

    Column(
        modifier =
            modifier.fillMaxSize()
                .padding(horizontal = 16.dp * scale, vertical = 12.dp * scale),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier.fillMaxWidth().weight(1f).thenIf(toggleClick != null) {
                    Modifier.borderOnFocus(color = focusBorderColor, iconShape.topEnd)
                        .combinedClickable(
                            interactionSource = toggleInteractionSource,
                            onClick = toggleClick!!,
                            onLongClick = onLongClick,
                            onLongClickLabel = longPressLabel,
                            hapticFeedbackEnabled = false,
                        )
                },
            contentAlignment = Alignment.Center,
        ) {
            if (iconOnlyActiveColor) {
                val activeGradient = rememberLunarisQsGradient()
                val activeTileBrush = activeGradient.tileBrush()
                val activeIconBrush =
                    activeTileBrush ?: SolidColor(MaterialTheme.colorScheme.primary)
                val tileBgGradient = rememberLunarisQsTileBackgroundGradient()
                val iconBaseColor =
                    if (tileState == STATE_UNAVAILABLE) {
                        colors.iconBackground
                    } else if (tileBgGradient.enabled) {
                        tileBgGradient.insetTileColor()
                    } else {
                        LocalAndroidColorScheme.current.surfaceEffect2
                    }
                Box(
                    Modifier.size(64.dp * scale)
                        .lunarisQsAnimatedIconBackground(
                            inactiveColor = iconBaseColor,
                            active = tileState == STATE_ACTIVE,
                            activeBrush = activeIconBrush,
                            activeHasAlpha = activeTileBrush != null && activeGradient.hasAlpha,
                        )
                )
            }
            if (deviceArtwork != null) {
                Image(
                    painter = rememberDrawablePainter(deviceArtwork),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(8.dp * scale),
                )
            } else {
                SmallTileContent(
                    iconProvider = iconProvider,
                    color = colors.icon,
                    size = { 48.dp * scale },
                )
            }
        }
        Spacer(Modifier.height(8.dp * scale))
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .bounceScale(TransformOrigin(.5f, 1f), textScale),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp * scale),
        ) {
            TileLabel(
                text = label,
                style = MaterialTheme.typography.titleSmallEmphasized.copy(textAlign = TextAlign.Center),
                color = { animatedLabelColor.value },
                isVisible = isVisible,
            )
            if (!secondaryLabel.isNullOrEmpty()) {
                TileLabel(
                    text = secondaryLabel,
                    style = MaterialTheme.typography.labelMedium.copy(textAlign = TextAlign.Center),
                    color = { animatedSecondaryLabelColor.value },
                    isVisible = isVisible,
                    modifier =
                        Modifier.thenIf(
                            accessibilityUiState?.stateDescription?.contains(secondaryLabel) == true
                        ) {
                            Modifier.clearAndSetSemantics {}
                        },
                )
            }
        }
    }
}

@Composable
private fun AxLargeTileIcon(
    iconProvider: Context.() -> Icon,
    colors: TileColors,
    tileState: Int,
    scale: Float,
    toggleClick: (() -> Unit)?,
    toggleInteractionSource: MutableInteractionSource?,
    onLongClick: (() -> Unit)?,
    deviceArtwork: Drawable?,
    iconOnlyActiveColor: Boolean,
    modifier: Modifier = Modifier,
) {
    val longPressLabel = if (onLongClick != null) longPressLabelSettings() else null
    val focusBorderColor = MaterialTheme.colorScheme.secondary
    val tileBgGradient = rememberLunarisQsTileBackgroundGradient()
    val chipColor =
        if (iconOnlyActiveColor) {
            if (tileState == STATE_UNAVAILABLE) {
                colors.iconBackground
            } else if (tileBgGradient.enabled) {
                tileBgGradient.insetTileColor()
            } else {
                LocalAndroidColorScheme.current.surfaceEffect2
            }
        } else if (deviceArtwork != null) {
            Color.White
        } else if (colors.iconBackground == Color.Transparent) {
            colors.icon.copy(alpha = ICON_CHIP_ALPHA)
        } else {
            colors.iconBackground
        }
    val iconBackgroundModifier =
        if (iconOnlyActiveColor) {
            val activeGradient = rememberLunarisQsGradient()
            val activeTileBrush = activeGradient.tileBrush()
            val activeIconBrush =
                activeTileBrush ?: SolidColor(MaterialTheme.colorScheme.primary)
            Modifier.lunarisQsAnimatedIconBackground(
                inactiveColor = chipColor,
                active = tileState == STATE_ACTIVE,
                activeBrush = activeIconBrush,
                activeHasAlpha = activeTileBrush != null && activeGradient.hasAlpha,
            )
        } else {
            val animatedChipColor =
                animateColorAsState(chipColor, label = "AxLargeTileIconChipColor")
            Modifier.drawBehind { drawCircle(animatedChipColor.value) }
        }
    Box(
        modifier = modifier.then(iconBackgroundModifier)
                .thenIf(toggleClick != null) {
                    Modifier.borderOnFocus(color = focusBorderColor, CircleShape.topEnd)
                        .combinedClickable(
                            interactionSource = toggleInteractionSource,
                            onClick = toggleClick!!,
                            onLongClick = onLongClick,
                            onLongClickLabel = longPressLabel,
                            hapticFeedbackEnabled = false,
                        )
                },
        contentAlignment = Alignment.Center,
    ) {
        if (deviceArtwork != null) {
            Image(
                painter = rememberDrawablePainter(deviceArtwork),
                contentDescription = null,
                modifier = Modifier.size(40.dp).clip(CircleShape),
            )
        } else {
            SmallTileContent(
                iconProvider = iconProvider,
                color = colors.icon,
                size = { AxTileDefaults.LargeIconSize * scale },
            )
        }
    }
}

private const val ICON_CHIP_ALPHA = 0.12f
