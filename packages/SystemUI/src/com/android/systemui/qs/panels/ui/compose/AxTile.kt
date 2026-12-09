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
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.service.quicksettings.Tile.STATE_ACTIVE
import android.service.quicksettings.Tile.STATE_INACTIVE
import android.service.quicksettings.Tile.STATE_UNAVAILABLE
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.trace
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.Expandable
import com.android.compose.animation.bounceable
import com.android.compose.animation.rememberExpandableController
import com.android.compose.animation.scene.ContentScope
import com.android.compose.modifiers.thenIf
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.mechanics.compose.modifier.verticalFadeContentReveal
import com.android.mechanics.compose.modifier.verticalTactileSurfaceReveal
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.qs.composefragment.mist.LocalBlurEnabled
import com.android.systemui.qs.flags.QsDetailedView
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.LunarisQsDataUsage
import com.android.systemui.qs.panels.shared.model.LunarisQsBluetoothTileStyle
import com.android.systemui.qs.panels.ui.compose.AxTileDefaults.InactiveCornerRadius
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults.longPressLabelMoreDetails
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults.longPressLabelSettings
import com.android.systemui.qs.panels.ui.compose.infinitegrid.SmallTileContent
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TileColors
import com.android.systemui.qs.panels.ui.compose.infinitegrid.bounceScale
import com.android.systemui.qs.panels.ui.compose.infinitegrid.verticalSquish
import com.android.systemui.qs.panels.ui.viewmodel.AccessibilityUiState
import com.android.systemui.qs.panels.ui.viewmodel.DetailsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.IconProvider
import com.android.systemui.qs.panels.ui.viewmodel.TileUiState
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toIconProvider
import com.android.systemui.qs.panels.ui.viewmodel.toUiState
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.tileimpl.QSTileImpl
import com.android.systemui.qs.tiles.WeatherTile
import com.android.systemui.qs.ui.composable.QuickSettingsShade
import com.android.systemui.qs.ui.compose.borderOnFocus
import com.android.systemui.res.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@Composable
fun ContentScope.AxTile(
    tile: TileViewModel,
    iconOnly: Boolean,
    squishiness: () -> Float,
    coroutineScope: CoroutineScope,
    bounceableInfo: BounceableInfo?,
    interactionSource: MutableInteractionSource?,
    modifier: Modifier = Modifier,
    isVisible: () -> Boolean = { true },
    requestToggleTextFeedback: (TileSpec) -> Unit = {},
    detailsViewModel: DetailsViewModel?,
    enableRevealEffect: Boolean = false,
    span: AxQsSpan = if (iconOnly) AxQsSpan.TileDefault else AxQsSpan.TileWideDefault,
    fillHeight: Boolean = span.rows > 1,
    compactIconSize: Dp = AxTileDefaults.IconSize,
    tileShapeOverride: RoundedCornerShape? = null,
    deviceArtwork: Drawable? = null,
    strokeStyle: Boolean = LocalLunarisQsTileStrokeStyle.current,
    inactiveBackgroundColor: Color? = null,
    networkDataUsage: StateFlow<LunarisQsDataUsage>? = null,
) {
    trace(tile.spec.spec) {
        val networkTile =
            tile.spec.spec == "wifi" || tile.spec.spec == "cell" || tile.spec.spec == "internet"
        val compact = span.columns == 1 && !(networkTile && span.rows == 2)
        val currentBounceableInfo by rememberUpdatedState(bounceableInfo)
        val res = axResources()

        val rawTileState by tile.state.collectAsStateWithLifecycle(initialValue = tile.currentState)
        val baseUiState = remember(rawTileState, res) { rawTileState.toUiState(res) }
        val uiState =
            if (supportsNetworkDataUsage(tile.spec.spec, span)) {
                val usage =
                    if (networkDataUsage != null) {
                        val data by networkDataUsage.collectAsStateWithLifecycle()
                        data
                    } else {
                        LunarisQsDataUsage()
                    }
                baseUiState.withNetworkDataUsage(tile.spec.spec, usage, res)
            } else {
                baseUiState
            }
        val isClickable = uiState.state != STATE_UNAVAILABLE
        val pressInteractionSource =
            interactionSource ?: remember(tile) { MutableInteractionSource() }
        val isDualTarget = uiState.handlesSecondaryClick
        val toggleInteractionSource =
            if (isDualTarget && !compact) remember(tile) { MutableInteractionSource() } else null

        val icon = remember(rawTileState) { rawTileState.toIconProvider() }

        val useDualTargetStyle =
            !LocalAxFullColorDualTargetTiles.current &&
                !compact &&
                span.rows == 1 &&
                isDualTarget
        val iconOnlyActiveColor = usesIconOnlyActiveColor(span) && !compact
        val colors =
            AxTileColorsDefaults.getColorForState(
                uiState = uiState,
                iconOnly = compact,
                useDualTargetStyle = useDualTargetStyle,
                inactiveBackgroundColor = inactiveBackgroundColor,
                iconOnlyActiveColor = iconOnlyActiveColor,
            )
        val view = LocalView.current
        val hapticEnabled = LocalAxTileHaptic.current

        val rim =
            lunarisQsRim(uiState.state != STATE_UNAVAILABLE && inactiveBackgroundColor == null)
        val tileShape =
            rim.surfaceShape(tileShapeOverride ?: animateAxQsTileShape(span, uiState.state))
        val isActive = uiState.state == STATE_ACTIVE
        val useTileActiveReveal = !useDualTargetStyle && !iconOnlyActiveColor
        val useStrokeStyle =
            strokeStyle && useTileActiveReveal && uiState.state != STATE_UNAVAILABLE
        val activeReveal =
            if (useTileActiveReveal) {
                animateLunarisQsActiveReveal(
                    active = isActive,
                    label = "AxTileActiveReveal",
                )
            } else {
                null
            }
        val activeGradient = rememberLunarisQsGradient()
        val tileBgGradient = rememberLunarisQsTileBackgroundGradient()
        val tileBgBrush =
            if (inactiveBackgroundColor == null && uiState.state != STATE_UNAVAILABLE) {
                tileBgGradient.backgroundBrush()
            } else {
                null
            }
        val activeTileBrush = activeGradient.tileBrush()
        val activeHasAlpha = activeTileBrush != null && activeGradient.hasAlpha
        val modifierDrawsBase =
            if (useTileActiveReveal && activeReveal != null) {
                tileBgBrush != null || activeHasAlpha
            } else {
                tileBgBrush != null
            }
        val baseBackgroundColor = animateColorAsState(
            if (useTileActiveReveal && uiState.state != STATE_UNAVAILABLE) {
                inactiveBackgroundColor ?: AxTileDefaults.backgroundColor()
            } else {
                colors.background
            },
            label = "QSTileBackgroundColor",
        )
        val activeBackgroundColor = rememberUpdatedState(colors.background)
        val useActiveExpandableColor =
            rememberUpdatedState(useTileActiveReveal && !useStrokeStyle && isActive)
        val modifierDrawsBaseState = rememberUpdatedState(modifierDrawsBase)
        val expandableColor = remember(activeReveal) {
            {
                if (modifierDrawsBaseState.value) {
                    Color.Transparent
                } else if (
                    activeReveal != null &&
                        useActiveExpandableColor.value &&
                        activeReveal.value >= ACTIVE_REVEAL_FULL_THRESHOLD
                ) {
                    activeBackgroundColor.value
                } else {
                    baseBackgroundColor.value
                }
            }
        }
        val backgroundModifier =
            if (useTileActiveReveal && activeReveal != null) {
                val activeBrush =
                    activeTileBrush ?: SolidColor(MaterialTheme.colorScheme.primary)
                val strokeInsetWidth =
                    if (strokeStyle) {
                        LocalLunarisQsTileStrokeWidth.current * LocalTileScale.current
                    } else {
                        0.dp
                    }
                val revealProgressProvider = remember(activeReveal) { { activeReveal.value } }
                val baseColorProvider =
                    remember(baseBackgroundColor) { { baseBackgroundColor.value } }
                Modifier.lunarisQsActiveColorReveal(
                    brush = activeBrush,
                    shape = tileShape,
                    progress = revealProgressProvider,
                    insetWidth = strokeInsetWidth,
                    skipWhenFull =
                        !modifierDrawsBase &&
                            !useStrokeStyle &&
                            isActive &&
                            activeBrush is SolidColor &&
                            activeBrush.value == colors.background,
                    inactiveBrush = if (modifierDrawsBase) tileBgBrush else null,
                    inactiveColor =
                        if (modifierDrawsBase && tileBgBrush == null) baseColorProvider else null,
                    activeHasAlpha = activeHasAlpha,
                )
            } else if (tileBgBrush != null) {
                Modifier.background(tileBgBrush, tileShape)
            } else {
                Modifier
            }

        val surfaceRevealModifier: Modifier
        val contentRevealModifier: Modifier
        if (enableRevealEffect) {
            val marginBottom =
                with(LocalDensity.current) { QuickSettingsShade.Dimensions.Padding.toPx() }
            surfaceRevealModifier =
                Modifier.verticalTactileSurfaceReveal(deltaY = marginBottom, label = tile.spec.spec)
            contentRevealModifier =
                Modifier.verticalFadeContentReveal(deltaY = marginBottom, label = tile.spec.spec)
        } else {
            surfaceRevealModifier = Modifier
            contentRevealModifier = Modifier
        }

        AxTileExpandable(
            color = expandableColor,
            shape = tileShape,
            squishiness = squishiness,
            modifier =
                modifier
                    .then(surfaceRevealModifier)
                    .fillMaxWidth()
                    .lunarisTilePressAnimation(
                        interactionSource = pressInteractionSource,
                        secondaryInteractionSource = toggleInteractionSource,
                        enabled = isClickable,
                    )
                    .thenIf(currentBounceableInfo != null) {
                        Modifier.bounceable(
                            currentBounceableInfo!!.bounceable,
                            currentBounceableInfo!!.previousTile,
                            currentBounceableInfo!!.nextTile,
                            orientation = Orientation.Horizontal,
                            bounceEnd = currentBounceableInfo!!.bounceEnd,
                        )
                    }
                    .borderOnFocus(color = MaterialTheme.colorScheme.secondary, tileShape.topEnd),
        ) { expandable ->
            val useLongClickToSettings = !(compact && isDualTarget && isClickable)
            val longClick: (() -> Unit)? =
                {
                    if (hapticEnabled) {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    }

                    if (useLongClickToSettings) {
                        tile.settingsClick(expandable)
                    } else {
                        tile.mainClick(expandable)
                    }
                }
                .takeIf { !useLongClickToSettings || uiState.handlesLongClick }

            val bounceContainer = uiState.isToggleable && (compact || !isDualTarget)
            val contentBounceable = currentBounceableInfo?.bounceable
            AxTileContainer(
                interactionSource = pressInteractionSource,
                onClick = onClick@{
                    if (!isClickable) return@onClick

                    if (hapticEnabled) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }

                    val hasDetails =
                        QsDetailedView.isEnabled &&
                            detailsViewModel?.onTileClicked(tile.spec) == true
                    if (hasDetails) return@onClick

                    if (compact && isDualTarget) {
                        tile.toggleClick()
                    } else {
                        tile.mainClick(expandable)
                    }

                    if (!bounceContainer && contentBounceable != null) {
                        coroutineScope.launch {
                            contentBounceable.animateContentBounce(compact)
                        }
                    }
                    if (uiState.isToggleable && compact) {
                        requestToggleTextFeedback(tile.spec)
                    }
                },
                onLongClick = longClick,
                accessibilityUiState = uiState.accessibilityUiState,
                iconOnly = compact,
                isDualTarget = isDualTarget,
                fillHeight = fillHeight,
                modifier =
                    contentRevealModifier
                        .then(backgroundModifier)
                        .lunarisQsRim(rim, tileShape, squishiness = squishiness)
                        .lunarisQsCosTileBorder(
                            shape = tileShape,
                            enabled =
                                LocalLunarisQsCosTileBackground.current &&
                                    uiState.state != STATE_UNAVAILABLE,
                        ),
            ) {
                val iconProvider: Context.() -> Icon = remember(icon) { { getAxTileIcon(icon = icon) } }
                AnimatedContent(
                    targetState = compact,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                    label = "AxTileLayout",
                    modifier = Modifier.fillMaxSize(),
                ) { isCompact ->
                    Box(Modifier.fillMaxSize()) {
                        if (isCompact) {
                            val iconModifier =
                                Modifier.align(Alignment.Center)
                                    .thenIf(contentBounceable != null) {
                                        Modifier.bounceScale {
                                            contentBounceable!!.iconBounceScale
                                        }
                                    }
                            val weatherIcon =
                                if (
                                    tile.spec.spec == WeatherTile.TILE_SPEC &&
                                        span == AxQsSpan.TileDefault
                                ) {
                                    iconProvider(LocalContext.current) as? Icon.Loaded
                                } else {
                                    null
                                }
                            if (weatherIcon != null) {
                                val drawable = remember(weatherIcon.drawable, res) {
                                    weatherIcon.drawable.constantState?.newDrawable(res)
                                        ?: weatherIcon.drawable
                                }
                                Image(
                                    painter = rememberDrawablePainter(drawable),
                                    contentDescription = null,
                                    modifier = iconModifier.size(compactIconSize),
                                )
                            } else {
                                SmallTileContent(
                                    iconProvider = iconProvider,
                                    color = colors.icon,
                                    size = { compactIconSize },
                                    modifier = iconModifier,
                                )
                            }
                        } else {
                            val iconShape =
                                if (useDualTargetStyle) {
                                    tileShape
                                } else if (span.rows == 1) {
                                    AxTileColorsDefaults.animateIconShapeAsState(uiState.state).value
                                } else {
                                    RoundedCornerShape(AxTileDefaults.InactiveCornerRadius)
                                }
                            val secondaryClick: (() -> Unit)? =
                                {
                                    if (hapticEnabled) {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    }
                                    tile.toggleClick()
                                }
                                .takeIf { isDualTarget && isClickable }
                            AxLargeTileContent(
                                label = uiState.label,
                                secondaryLabel = uiState.secondaryLabel,
                                labelsAtBottom =
                                    networkTile && span.rows == 2 && span.columns in 1..2,
                                iconProvider = iconProvider,
                                sideDrawable = uiState.sideDrawable,
                                showDialogIndicator = uiState.showDialogIndicator,
                                deviceArtwork = deviceArtwork.takeIf { uiState.state == STATE_ACTIVE },
                                centeredDeviceArtwork =
                                    tile.spec.spec == "bt" &&
                                        LocalLunarisQsBluetoothTileStyle.current ==
                                            LunarisQsBluetoothTileStyle.CENTERED_ARTWORK,
                                colors = colors,
                                iconShape = iconShape,
                                tileState = uiState.state,
                                toggleClick = secondaryClick,
                                toggleInteractionSource = toggleInteractionSource,
                                onLongClick = longClick,
                                accessibilityUiState = uiState.accessibilityUiState,
                                squishiness = squishiness,
                                span = span,
                                isDualTarget = isDualTarget,
                                isVisible = isVisible,
                                textScale =
                                    if (contentBounceable != null) {
                                        { contentBounceable.textBounceScale }
                                    } else {
                                        { 1f }
                                    },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun supportsNetworkDataUsage(spec: String, span: AxQsSpan): Boolean =
    ((spec == "wifi" || spec == "cell" || spec == "internet") &&
        span.rows == 2 && span.columns in 1..2) ||
        (spec == "internet" && span == AxQsSpan.TileWideDefault)

private fun TileUiState.withNetworkDataUsage(
    spec: String,
    data: LunarisQsDataUsage,
    resources: Resources,
): TileUiState {
    if (state != STATE_ACTIVE) return this
    val title: String
    val summary: String
    when (spec) {
        "wifi" -> {
            title = resources.getString(R.string.quick_settings_wifi_label)
            val networkName =
                data.wifiNetworkName
                    ?: label.takeIf { it != title }
                    ?: secondaryLabel
            summary =
                listOfNotNull(
                        networkName.takeIf { it.isNotBlank() },
                        data.wifiUsage.takeIf { data.enabled },
                    )
                    .joinToString(" · ")
        }
        "cell" -> {
            title = label
            summary =
                if (data.enabled) {
                    listOfNotNull(data.mobileNetworkName, data.mobileUsage).joinToString(" · ")
                } else {
                    ""
                }
        }
        "internet" -> {
            title = if (data.enabled) data.internetNetworkName ?: label else label
            summary = if (data.enabled) data.internetUsage.orEmpty() else ""
        }
        else -> return this
    }
    return copy(
        label = title,
        secondaryLabel = summary,
        accessibilityUiState =
            accessibilityUiState.copy(
                contentDescription = title,
                stateDescription =
                    listOfNotNull(
                            accessibilityUiState.stateDescription.takeIf { it.isNotBlank() },
                            summary.takeIf {
                                it.isNotBlank() && !accessibilityUiState.stateDescription.contains(it)
                            },
                        )
                        .joinToString(", "),
            ),
    )
}

@Composable
private fun AxTileExpandable(
    color: () -> Color,
    shape: Shape,
    squishiness: () -> Float,
    modifier: Modifier = Modifier,
    content: @Composable (com.android.systemui.animation.Expandable) -> Unit,
) {
    Expandable(
        controller = rememberExpandableController(color = color, shape = shape),
        modifier = modifier.clip(shape).verticalSquish(squishiness),
        useModifierBasedImplementation = true,
        content = content,
    )
}

@Composable
fun AxTileContainer(
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    accessibilityUiState: AccessibilityUiState,
    iconOnly: Boolean,
    isDualTarget: Boolean,
    interactionSource: MutableInteractionSource?,
    modifier: Modifier = Modifier,
    fillHeight: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val tileHeight = AxTileDefaults.TileHeight * LocalTileScale.current
    Box(
        modifier =
            modifier
                .thenIf(fillHeight) { Modifier.fillMaxHeight() }
                .thenIf(!fillHeight) { Modifier.height(tileHeight) }
                .fillMaxWidth()
                .axTileCombinedClickable(
                    onClick = onClick ?: {},
                    onLongClick = onLongClick,
                    accessibilityUiState = accessibilityUiState,
                    interactionSource = interactionSource,
                    iconOnly = iconOnly,
                    isDualTarget = isDualTarget,
                ),
        content = content,
    )
}

@Composable
private fun Modifier.axTileCombinedClickable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    accessibilityUiState: AccessibilityUiState,
    interactionSource: MutableInteractionSource?,
    iconOnly: Boolean,
    isDualTarget: Boolean,
): Modifier {
    val longPressLabel =
        if (iconOnly && isDualTarget) longPressLabelMoreDetails() else longPressLabelSettings()
    return combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick,
            onClickLabel = accessibilityUiState.clickLabel,
            onLongClickLabel = longPressLabel,
            hapticFeedbackEnabled = false,
            interactionSource = interactionSource,
        )
        .semantics {
            val accessibilityRole =
                if (iconOnly && isDualTarget) {
                    Role.Switch
                } else {
                    accessibilityUiState.accessibilityRole
                }
            if (accessibilityRole == Role.Switch) {
                accessibilityUiState.toggleableState?.let { toggleableState = it }
            }
            role = accessibilityRole
            stateDescription = accessibilityUiState.stateDescription
        }
        .thenIf(iconOnly) {
            Modifier.semantics { contentDescription = accessibilityUiState.contentDescription }
        }
}

private fun Context.getAxTileIcon(icon: IconProvider): Icon {
    return icon.icon?.let {
        if (it is QSTileImpl.ResourceIcon) {
            Icon.Resource(it.resId, null)
        } else {
            Icon.Loaded(it.getDrawable(this), null)
        }
    } ?: Icon.Resource(R.drawable.ic_error_outline, null)
}

object AxTileColorsDefaults {
    val ActiveIconCornerRadius = 16.dp
    val ActiveTileCornerRadius = 24.dp

    @Composable
    @ReadOnlyComposable
    fun backgroundTileColors(): Color = AxTileDefaults.backgroundColor()

    @Composable
    fun activeTileColors(): TileColors {
        val gradient = rememberLunarisQsGradient()
        val brush = gradient.tileBrush()
        val foreground =
            if (brush != null) gradient.contentColor else MaterialTheme.colorScheme.onPrimary
        return TileColors(
            background = MaterialTheme.colorScheme.primary,
            iconBackground = Color.Transparent,
            label = foreground,
            secondaryLabel = foreground,
            icon = foreground,
            outline = MaterialTheme.colorScheme.primary,
            backgroundGradient = brush,
        )
    }

    @Composable
    fun inactiveTileColors(): TileColors {
        val tileBgGradient = rememberLunarisQsTileBackgroundGradient()
        val foreground =
            if (tileBgGradient.enabled) tileBgGradient.contentColor
            else MaterialTheme.colorScheme.onSurface
        return TileColors(
            background = backgroundTileColors(),
            iconBackground = Color.Transparent,
            label = foreground,
            secondaryLabel = foreground,
            icon = foreground,
            outline = foreground,
            backgroundGradient = tileBgGradient.backgroundBrush(),
        )
    }

    @Composable
    fun activeDualTargetTileColors(): TileColors {
        val gradient = rememberLunarisQsGradient()
        val brush = gradient.tileBrush()
        val tileBgGradient = rememberLunarisQsTileBackgroundGradient()
        val labelColor =
            if (tileBgGradient.enabled) tileBgGradient.contentColor
            else MaterialTheme.colorScheme.onSurface
        return TileColors(
            background = backgroundTileColors(),
            iconBackground = MaterialTheme.colorScheme.primary,
            label = labelColor,
            secondaryLabel = labelColor,
            icon =
                if (brush != null) gradient.contentColor else MaterialTheme.colorScheme.onPrimary,
            outline = MaterialTheme.colorScheme.primary,
            iconBackgroundGradient = brush,
            backgroundGradient = tileBgGradient.backgroundBrush(),
        )
    }

    @Composable
    fun inactiveDualTargetTileColors(): TileColors {
        val tileBgGradient = rememberLunarisQsTileBackgroundGradient()
        val foreground =
            if (tileBgGradient.enabled) tileBgGradient.contentColor
            else MaterialTheme.colorScheme.onSurface
        return TileColors(
            background = backgroundTileColors(),
            iconBackground =
                when {
                    tileBgGradient.enabled -> tileBgGradient.insetTileColor()
                    LocalBlurEnabled.current && LocalLunarisQsCosTileBackground.current ->
                        LocalAndroidColorScheme.current.surfaceEffect1
                    else -> LocalAndroidColorScheme.current.surfaceEffect2
                },
            label = foreground,
            secondaryLabel = foreground,
            icon = foreground,
            outline = MaterialTheme.colorScheme.primary,
            backgroundGradient = tileBgGradient.backgroundBrush(),
        )
    }

    @Composable
    @ReadOnlyComposable
    fun unavailableTileColors(): TileColors {
        val blurEnabled = LocalBlurEnabled.current
        if (blurEnabled) {
            val surfaceColor = MaterialTheme.colorScheme.surface.copy(alpha = .18f)
            val onSurfaceVariantColor =
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .38f)
            return TileColors(
                background = surfaceColor,
                iconBackground = surfaceColor,
                label = onSurfaceVariantColor,
                secondaryLabel = onSurfaceVariantColor,
                icon = onSurfaceVariantColor,
                outline = onSurfaceVariantColor,
            )
        } else {
            val bgColor = MaterialTheme.colorScheme.surfaceBright.copy(alpha = .38f)
            val textColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .38f)
            return TileColors(
                background = bgColor,
                iconBackground = bgColor,
                label = textColor,
                secondaryLabel = textColor,
                icon = textColor,
                outline = textColor,
            )
        }
    }

    @Composable
    fun getColorForState(
        uiState: TileUiState,
        iconOnly: Boolean,
        useDualTargetStyle: Boolean = false,
        inactiveBackgroundColor: Color? = null,
        iconOnlyActiveColor: Boolean = false,
    ): TileColors {
        if (iconOnlyActiveColor && !iconOnly) {
            val tileBgGradient = rememberLunarisQsTileBackgroundGradient()
            val colors =
                when (uiState.state) {
                    STATE_ACTIVE -> activeDualTargetTileColors()
                    STATE_INACTIVE ->
                        inactiveTileColors().copy(
                            iconBackground =
                                if (tileBgGradient.enabled) tileBgGradient.insetTileColor()
                                else LocalAndroidColorScheme.current.surfaceEffect2
                        )
                    else -> unavailableTileColors()
                }
            return colors.copy(background = inactiveBackgroundColor ?: backgroundTileColors())
        }
        return when (uiState.state) {
            STATE_ACTIVE ->
                if (useDualTargetStyle && uiState.handlesSecondaryClick && !iconOnly) {
                    activeDualTargetTileColors()
                } else {
                    activeTileColors()
                }
            STATE_INACTIVE -> {
                val colors =
                    if (useDualTargetStyle && uiState.handlesSecondaryClick && !iconOnly) {
                        inactiveDualTargetTileColors()
                    } else {
                        inactiveTileColors()
                    }
                colors.copy(background = inactiveBackgroundColor ?: colors.background)
            }
            else -> unavailableTileColors()
        }
    }

    @Composable
    fun animateIconShapeAsState(state: Int): State<RoundedCornerShape> {
        return animateShapeAsState(
            state = state,
            activeCornerRadius = ActiveIconCornerRadius,
            label = "AxQSTileCornerRadius",
        )
    }

    @Composable
    fun animateTileShapeAsState(state: Int): State<RoundedCornerShape> {
        return animateShapeAsState(
            state = state,
            activeCornerRadius = ActiveTileCornerRadius,
            label = "AxQSTileIconCornerRadius",
        )
    }

    @Composable
    fun animateShapeAsState(
        state: Int,
        activeCornerRadius: Dp,
        label: String,
    ): State<RoundedCornerShape> {
        val animatedCornerRadius by
            animateDpAsState(
                targetValue =
                    if (state == STATE_ACTIVE) {
                        activeCornerRadius
                    } else {
                        InactiveCornerRadius
                    },
                label = label,
            )

        return remember {
            val corner =
                object : CornerSize {
                    override fun toPx(shapeSize: Size, density: Density): Float {
                        return with(density) { animatedCornerRadius.toPx() }
                    }
                }
            mutableStateOf(RoundedCornerShape(corner))
        }
    }
}

@Composable
@ReadOnlyComposable
private fun axResources(): Resources {
    LocalConfiguration.current
    return LocalResources.current
}
