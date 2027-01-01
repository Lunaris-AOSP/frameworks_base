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

import android.animation.ValueAnimator
import android.os.BatteryManager
import android.widget.TextClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.android.internal.util.lunaris.LunarisBarSettings
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.qs.composefragment.cosStatusGlow
import com.android.systemui.statusbar.featurepods.info.ui.compose.InfoChipLeading
import com.android.systemui.statusbar.featurepods.info.ui.compose.InfoChipTrailing
import com.android.systemui.statusbar.featurepods.info.ui.compose.accent
import com.android.systemui.statusbar.featurepods.popups.ui.model.BluetoothBatteryComponent
import com.android.systemui.statusbar.featurepods.popups.ui.model.LUNARIS_BAR_HOME_CARD_ID
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupContentModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.SystemEventKind
import com.android.systemui.statusbar.featurepods.screenrecord.shared.model.ScreenRecordPopupModel
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun LunarisBarChip(
    viewModel: PopupChipModel.Shown,
    pageCount: Int,
    cutoutSpec: DynamicIslandCutoutSpec,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    onChipBoundsChanged: (Rect) -> Unit = {},
    popupAttached: Boolean = viewModel.isPopupShown,
    onPage: (Int) -> Unit = {},
    companion: Boolean = false,
    onCard: (String) -> Unit = {},
    measuring: Boolean = false,
    collapseForShade: Boolean = false,
    shadeReveal: State<Float>? = null,
    originalExpansion: State<Float>? = null,
    originalHidden: Boolean = false,
    onMainSizeChanged: (IntSize) -> Unit = {},
) {
    LunarisBarContentTheme(viewModel.popupContent, viewModel.chipId) {
        LunarisBarChipContent(
            viewModel,
            pageCount,
            cutoutSpec,
            onTap,
            modifier,
            onChipBoundsChanged,
            popupAttached,
            onPage,
            companion,
            onCard,
            measuring,
            collapseForShade,
            shadeReveal,
            originalExpansion,
            originalHidden,
            onMainSizeChanged,
        )
    }
}

@Composable
private fun LunarisBarChipContent(
    viewModel: PopupChipModel.Shown,
    pageCount: Int,
    cutoutSpec: DynamicIslandCutoutSpec,
    onTap: () -> Unit,
    modifier: Modifier,
    onChipBoundsChanged: (Rect) -> Unit,
    popupAttached: Boolean,
    onPage: (Int) -> Unit,
    companion: Boolean,
    onCard: (String) -> Unit,
    measuring: Boolean,
    collapseForShade: Boolean,
    shadeReveal: State<Float>?,
    originalExpansion: State<Float>?,
    originalHidden: Boolean,
    onMainSizeChanged: (IntSize) -> Unit,
) {
    val state = LocalLunarisBarState.current
    val settings = state.settings
    val original = state.useOriginalMotion && !measuring
    val morph = state.morphs(viewModel.popupContent) && !measuring
    val morphState = LocalLunarisBarMorphState.current
    val originalPopup = LocalLunarisBarOriginalPopupState.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scope = rememberCoroutineScope()
    var tapStretch by remember { mutableStateOf(false) }
    var tapJob by remember { mutableStateOf<Job?>(null) }
    var tapVersion by remember { mutableIntStateOf(0) }
    val press by
        animateFloatAsState(
            if (original && (isPressed || tapStretch)) 1f else 0f,
            lunarisBarOriginalSpring(settings, if (isPressed || tapStretch) 1100f else 500f, 0.78f),
            label = "lunarisbar_original_press",
        )
    val arrival = remember { LunarisBarOriginalSpring(if (original) 0f else 1f) }
    LaunchedEffect(original, settings.animationSpeed, settings.bounce) {
        if (original) arrival.animateTo(1f, lunarisBarOriginalSpring(settings, 500f, 0.72f))
        else arrival.snapTo(1f)
    }
    val isShadeCollapsed by remember(shadeReveal) { derivedStateOf { shadeReveal?.value == 0f } }
    val isShadeFullyRevealed by
        remember(shadeReveal) {
            derivedStateOf { shadeReveal == null || shadeReveal.value >= 0.999f }
        }
    val mainContentVisible by
        remember(originalExpansion) {
            derivedStateOf { originalExpansion == null || originalExpansion.value > 0.35f }
        }
    val alignment = LunarisBarAlignment.fromSetting(settings.alignment)
    val layoutDirection = LocalLayoutDirection.current
    val colors = LocalLunarisBarColors.current
    val context = LocalContext.current
    val view = LocalView.current
    val screenLocation = remember { IntArray(2) }
    val windowLocation = remember { IntArray(2) }
    val lastCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val boundsDeferred = remember { booleanArrayOf(false) }
    val currentOnChipBoundsChanged by rememberUpdatedState(onChipBoundsChanged)
    fun publishBounds(coordinates: LayoutCoordinates) {
        view.getLocationOnScreen(screenLocation)
        view.getLocationInWindow(windowLocation)
        currentOnChipBoundsChanged(
            coordinates
                .boundsInWindow()
                .translate(
                    androidx.compose.ui.geometry.Offset(
                        (screenLocation[0] - windowLocation[0]).toFloat(),
                        (screenLocation[1] - windowLocation[1]).toFloat(),
                    )
                )
        )
    }
    LaunchedEffect(isShadeFullyRevealed, collapseForShade, measuring) {
        if (!measuring && !collapseForShade && isShadeFullyRevealed && boundsDeferred[0]) {
            boundsDeferred[0] = false
            lastCoordinates[0]?.takeIf { it.isAttached }?.let(::publishBounds)
        }
    }
    val media = (viewModel.popupContent as? PopupContentModel.Media)?.model
    val utility = (viewModel.popupContent as? PopupContentModel.Utility)?.card
    val resting =
        utility?.id == LUNARIS_BAR_HOME_CARD_ID ||
            (utility != null && !utility.enabled("mini_enabled", true) && !companion) ||
            (media != null && !settings.enabled("media_mini", true) && !companion)
    val battery = if (utility?.type == "battery") rememberLunarisBarBattery() else null
    val batteryScale =
        (battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
    val batteryLevel =
        (battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0) * 100 / batteryScale
    val temperature = (battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
    @Composable
    fun batteryPart(key: String, fallback: Int, modifier: Modifier = Modifier) {
        when (utility!!.integer(key, fallback, 0, 2)) {
            0 ->
                CircularProgressIndicator(
                    progress = { batteryLevel / 100f },
                    modifier = modifier.size(20.dp),
                    color = colors.miniContent,
                    strokeWidth = 3.dp,
                )
            1 ->
                Text(
                    "$batteryLevel%",
                    modifier = modifier,
                    color = colors.miniContent,
                    style = MaterialTheme.typography.labelMedium,
                )
            else ->
                Text(
                    if (utility.enabled("fahrenheit", false))
                        "${(temperature * 1.8f + 32f).toInt()}°F"
                    else "${temperature.toInt()}°C",
                    modifier = modifier,
                    color = colors.miniContent,
                    style = MaterialTheme.typography.labelMedium,
                )
        }
    }
    val widthScale = state.widthScale
    val heightScale = state.heightScale
    val scale = settings.miniScale
    val sideCamera =
        !companion && alignment != LunarisBarAlignment.CENTER && cutoutSpec.cutoutBounds != null
    val gapAtStart =
        (alignment == LunarisBarAlignment.LEFT) == (layoutDirection == LayoutDirection.Ltr)
    val cameraGap = if (companion) 0.dp else cutoutSpec.embeddedGapWidth
    val appear =
        remember(companion) { Animatable(if (companion && !settings.isReducedMotion) 0.3f else 1f) }
    LaunchedEffect(companion, settings.isReducedMotion, measuring) {
        if (settings.isReducedMotion || measuring) appear.snapTo(1f)
        else appear.animateTo(1f, spring(dampingRatio = 0.68f, stiffness = 480f))
    }
    val hideForPopup =
        viewModel.isPopupShown ||
            (isLunarisBarStacked && popupAttached) ||
            (original && (popupAttached || originalHidden)) ||
            (morph && popupAttached) ||
            (!state.alternativeAnimation &&
                settings.animationStyle == LunarisBarSettings.ANIMATION_STYLE_COLOR_OS &&
                !settings.isReducedMotion &&
                popupAttached)
    val originalContentActive =
        (!original || (!hideForPopup && !resting)) && !(morph && popupAttached)
    if (morph) LunarisBarMorphPillEffect(viewModel.chipId, solid = !resting && !collapseForShade)
    val besideExpanded = morph && morphState.isBesideExpanded(viewModel.chipId)
    val besideAlpha =
        animateFloatAsState(
            if (besideExpanded) 0f else 1f,
            tween(((if (besideExpanded) 120 else 200) / settings.animationSpeed).toInt()),
            label = "lunarisbar_beside_expanded",
        )
    val chipInteractive =
        !collapseForShade && !besideExpanded && !(morph && popupAttached) && (!original || !hideForPopup)
    val compactGlow = original && resting && originalExpansion != null
    val collapse by
        animateFloatAsState(
            if (hideForPopup && !(original && (popupAttached || viewModel.isPopupShown))) 0f
            else 1f,
            tween(if (settings.isReducedMotion) 0 else (240 / settings.animationSpeed).toInt()),
            label = "lunarisbar_compact",
        )
    var rotation by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(
        media?.isPlaying,
        settings.isArtworkRotating,
        settings.isReducedMotion,
        popupAttached,
        measuring,
        isShadeCollapsed,
        mainContentVisible,
        originalContentActive,
    ) {
        if (
            measuring ||
                isShadeCollapsed ||
                !mainContentVisible ||
                !originalContentActive ||
                media?.isPlaying != true ||
                !settings.isArtworkRotating ||
                settings.isReducedMotion ||
                popupAttached
        )
            return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) rotation = (rotation + (now - last) / 1e9f * 18f) % 360f
                last = now
            }
        }
    }
    val currentPerform by
        rememberUpdatedState<(String) -> Unit>({ action ->
            lunarisBarAction(action, context, viewModel, onTap, onPage, onCard)
        })
    fun perform(action: String) {
        if (settings.isHapticsEnabled)
            view.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
        if (!original) {
            currentPerform(action)
            return
        }
        tapJob?.cancel()
        tapVersion++
        val version = tapVersion
        tapStretch = true
        tapJob =
            scope.launch {
                try {
                    delay((55 / settings.animationSpeed).roundToInt().toLong())
                    originalPopup.launchChipId = viewModel.chipId
                    originalPopup.launchScaleX = 1f + 0.028f * press
                    originalPopup.launchScaleY = 1f - 0.018f * press
                    currentPerform(action)
                } finally {
                    if (version == tapVersion) tapStretch = false
                }
            }
    }
    val ownMedia = media != null && settings.enabled("media_mini_custom", false)
    val event = viewModel.popupContent as? PopupContentModel.SystemEvent
    val info = (viewModel.popupContent as? PopupContentModel.Info)?.model
    val bluetoothBatteryLevel =
        event
            ?.takeIf {
                it.kind == SystemEventKind.Bluetooth &&
                    settings.enabled("feature_bluetooth_show_battery", true)
            }
            ?.let { bluetoothEvent ->
                val batteries = bluetoothEvent.bluetoothBatteries.filter { it.level in 0..100 }
                val earbuds = batteries.filter { it.component != BluetoothBatteryComponent.Case }
                earbuds.takeIf { it.isNotEmpty() }?.let { it.sumOf { it.level } / it.size }
                    ?: batteries
                        .firstOrNull { it.component == BluetoothBatteryComponent.Case }
                        ?.level
                    ?: bluetoothEvent.progress
                        ?.takeIf { it in 0f..1f }
                        ?.let { (it * 100).roundToInt() }
            }
    val bluetoothBatteryText = bluetoothBatteryLevel?.let { "$it%" }
    val progress =
        if (event?.kind == SystemEventKind.Bluetooth) bluetoothBatteryLevel?.div(100f)
        else event?.progress
    val progressGlow =
        settings.enabled("progress_glow", false) &&
            !settings.isReducedMotion &&
            !measuring &&
            ValueAnimator.areAnimatorsEnabled() &&
            (event?.kind == SystemEventKind.Notification ||
                event?.kind == SystemEventKind.Ongoing) &&
            (event.indeterminate || (event.progress != null && event.progress < 1f))
    val progressGlowShades =
        rememberLunarisBarGlowShades(
            enabled = progressGlow,
            icon = (viewModel.icons.firstOrNull()?.icon as? IconModel.Loaded)?.drawable,
            iconKey =
                viewModel.sourcePackageName?.let { it to viewModel.sourceUserId }
                    ?: viewModel.chipId,
            fallback = colors.accent,
        )
    val recording = (viewModel.popupContent as? PopupContentModel.ScreenRecord)?.model
    val statusGlowEnabled =
        settings.enabled("status_glow", true) &&
            !progressGlow &&
            !settings.isReducedMotion &&
            !measuring &&
            (!resting || compactGlow)
    val dynamicGlowEnabled =
        statusGlowEnabled &&
            (media != null ||
                event?.kind == SystemEventKind.Notification ||
                (event?.kind == SystemEventKind.Ongoing && event.live == null))
    val statusGlowShades =
        rememberLunarisBarGlowShades(
            enabled = dynamicGlowEnabled,
            icon =
                if (media != null) (media.artworkIcon as? IconModel.Loaded)?.drawable
                else (viewModel.icons.firstOrNull()?.icon as? IconModel.Loaded)?.drawable,
            iconKey =
                if (media != null) viewModel.statusGlowKey()
                else viewModel.sourcePackageName?.let { it to viewModel.sourceUserId }
                    ?: viewModel.chipId,
            fallback = colors.accent,
        )
    val statusGlowColor =
        when {
            media != null -> statusGlowShades?.light ?: colors.accent
            info != null -> info.accent.on(Color.White)
            recording != null || event?.kind == SystemEventKind.Recording -> Color(0xFFFF6B63)
            event?.kind == SystemEventKind.Charging ||
                event?.kind == SystemEventKind.Bluetooth ||
                event?.kind == SystemEventKind.Hotspot ||
                event?.kind == SystemEventKind.Call ||
                event?.kind == SystemEventKind.Unlock -> Color(0xFF6EE787)
            event?.kind == SystemEventKind.Timer ||
                viewModel.popupContent is PopupContentModel.Stopwatch -> IosColors.Orange
            viewModel.popupContent is PopupContentModel.Alarm -> Color(0xFFFF6B63)
            viewModel.popupContent is PopupContentModel.Flashlight -> IosColors.Yellow
            event?.kind == SystemEventKind.Vpn -> IosColors.Indigo
            event?.kind == SystemEventKind.Dnd -> IosColors.Lavender
            event?.kind == SystemEventKind.RecentApps -> IosColors.Blue
            event?.live != null -> event.live.type.accent
            viewModel.popupContent is PopupContentModel.LiveScore -> Color(0xFF6EE787)
            event?.kind == SystemEventKind.Notification ||
                event?.kind == SystemEventKind.Ongoing -> statusGlowShades?.light ?: Color.White
            else -> Color.White
        }
    val statusIconTint =
        when {
            recording != null -> IslandAccents.Recording
            event?.kind == SystemEventKind.Charging -> IslandAccents.Battery
            else -> null
        }
    val pulseIcon =
        !settings.isReducedMotion &&
            (!original || !originalHidden) &&
            !measuring &&
            !isShadeCollapsed &&
            !viewModel.isPopupShown &&
            !popupAttached &&
            ((recording is ScreenRecordPopupModel.Recording && !recording.isPaused) ||
                (event?.kind == SystemEventKind.Charging && event.pulse))
    val styledFeature = viewModel.popupContent.lunarisBarFeature(viewModel.chipId) != null
    val ownLeft = ownMedia || (styledFeature && settings.integer("left_palette", -1, -1, 20) >= 0)
    val ownRight = ownMedia || (styledFeature && settings.integer("right_palette", -1, -1, 20) >= 0)
    val shape =
        lunarisBarIconShape(
            settings.integer(if (ownMedia) "media_mini_left_shape" else "mini_shape", 2, 0, 31)
        )
    val rightShape =
        lunarisBarIconShape(
            settings.integer(if (ownMedia) "media_mini_right_shape" else "right_shape", 2, 0, 31)
        )
    val leftPalette =
        rememberLunarisBarPalette(
            settings.integer(
                if (media != null) "media_mini_left_palette" else "left_palette",
                0,
                0,
                20,
            ),
            lunarisBarPartColors(
                if (media != null) "media_mini_left" else "left",
                colors.miniSurface to colors.miniContent,
            ),
        )
    val rightPalette =
        rememberLunarisBarPalette(
            settings.integer(
                if (media != null) "media_mini_right_palette" else "right_palette",
                0,
                0,
                20,
            ),
            lunarisBarPartColors(
                if (media != null) "media_mini_right" else "right",
                colors.miniSurface to colors.miniContent,
            ),
        )
    val legacy =
        if (
            state.alternativeAnimation && !settings.isReducedMotion && !measuring && !morph
        )
            rememberDynamicIslandCollapseState(viewModel.isPopupShown, popupAttached)
        else null
    val artwork = media?.artworkIcon ?: viewModel.icons.firstOrNull()?.icon
    val isNotificationPill =
        event?.kind == SystemEventKind.Notification &&
            event.progress == null &&
            !event.indeterminate
    val showCompactNotificationBadge =
        isNotificationPill ||
            (viewModel.popupContent == PopupContentModel.None &&
                viewModel.notificationCount != null)
    val notificationAppIcon =
        event?.appIcon ?: viewModel.icons.firstOrNull()?.icon
    val notificationCount =
        (viewModel.notificationCount ?: event?.notificationCount ?: 1).coerceAtLeast(1)
    val dimensions =
        (if (resting) settings.integer("camera_height", 24, 8, 64).dp else 32.dp) *
            heightScale *
            scale
    val iconSize = (if (companion) 18.dp else 20.dp) * heightScale * scale
    @Composable
    fun ChipSurface(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
        if (original && originalExpansion != null) {
            LunarisBarOriginalChipSurface(
                progress = originalExpansion,
                diameter = DynamicIslandCompanionDiameter * heightScale * scale,
                resting = resting,
                modifier = modifier,
                onMainSizeChanged = onMainSizeChanged,
                compactContent = {
                    Box(
                        Modifier.fillMaxSize()
                            .combinedClickable(
                                enabled = chipInteractive && originalExpansion.value < 0.5f,
                                interactionSource = interactionSource,
                                indication = LocalIndication.current,
                                onClick = { perform("expand") },
                            ),
                        contentAlignment = androidx.compose.ui.Alignment.Center,
                    ) {
                        if (utility != null) {
                            androidx.compose.material3.Icon(
                                lunarisBarUtilityGlyph(utility.type),
                                null,
                                Modifier.size(18.dp * heightScale * scale)
                                    .lunarisBarStatusPulse(pulseIcon && !mainContentVisible)
                                    .clip(shape),
                                tint = colors.miniContent,
                            )
                        } else if (showCompactNotificationBadge) {
                            NotificationChipAppIconWithBadge(
                                appIcon = notificationAppIcon,
                                count = notificationCount,
                                iconSize = 18.dp * heightScale * scale,
                                shape = shape,
                                badgeBg = IosColors.Red,
                                badgeFg = Color.White,
                                borderColor = colors.miniSurface.copy(alpha = 1f),
                                ownRight = false,
                                rightBg = colors.miniSurface,
                                rightFg = colors.miniContent,
                            )
                        } else if (
                            !IosMinimalChipGlyph(
                                viewModel = viewModel,
                                size = 20.dp * heightScale * scale,
                                animated = !measuring && !isShadeCollapsed && !mainContentVisible,
                                batteryPercentOverride = bluetoothBatteryLevel,
                            ) && artwork != null
                        ) {
                            Icon(
                                artwork,
                                Modifier.size(18.dp * heightScale * scale)
                                    .lunarisBarStatusPulse(pulseIcon && !mainContentVisible)
                                    .clip(shape),
                                tint =
                                    if (statusIconTint != null) statusIconTint
                                    else if (
                                        media != null ||
                                            viewModel.icons.firstOrNull()?.tint == false
                                    )
                                        Color.Unspecified
                                    else colors.miniContent,
                            )
                        }
                    }
                },
            ) {
                Box { content() }
            }
        } else {
            LunarisBarSurface(
                mini = true,
                resting = resting,
                shape =
                    if (companion) CircleShape else LunarisBarSquircle(settings.cornerRadius.dp),
                modifier = modifier,
                content = content,
            )
        }
    }
    val glowCornerRadius =
        if (originalExpansion != null) {
            val compactRadius = DynamicIslandCompanionDiameter * heightScale * scale / 2f
            compactRadius +
                (settings.cornerRadius.dp - compactRadius) *
                    originalExpansion.value.coerceIn(0f, 1f)
        } else if (companion) 100.dp else settings.cornerRadius.dp
    ChipSurface(
        modifier =
            modifier
                .then(
                    if (companion)
                        Modifier.size(DynamicIslandCompanionDiameter * heightScale * scale)
                    else Modifier
                )
                .then(
                    if (measuring) Modifier
                    else
                        Modifier.onGloballyPositioned { coordinates ->
                            lastCoordinates[0] = coordinates
                            if (!collapseForShade && isShadeFullyRevealed) {
                                boundsDeferred[0] = false
                                publishBounds(coordinates)
                            } else {
                                boundsDeferred[0] = true
                            }
                        }
                )
                .graphicsLayer {
                    val returning =
                        if (original) originalPopup.returningChip(viewModel.chipId) else 0f
                    val reveal = if (original && popupAttached) returning else collapse
                    alpha =
                        if (legacy != null) 1f
                        else if (morph)
                            if (morphState.coveredChipId == viewModel.chipId) 0f else 1f
                        else if (original && popupAttached) returning
                        else if (settings.enabled("mini_fade", true)) reveal
                        else if (hideForPopup) 0f else 1f
                    alpha *= besideAlpha.value
                    if (original) {
                        val rebound = 4f * returning * (1f - returning)
                        scaleX =
                            (0.84f + 0.16f * arrival.value) *
                                (1f + 0.028f * press + 0.024f * rebound)
                        scaleY =
                            (0.76f + 0.24f * arrival.value) *
                                (1f - 0.018f * press - 0.012f * rebound)
                    } else {
                        scaleX =
                            appear.value *
                                (if (legacy != null || morph) 1f else 0.78f + 0.22f * collapse)
                        scaleY = scaleX
                    }
                    transformOrigin =
                        TransformOrigin(
                            0.5f,
                            when (settings.scaleAlignment) {
                                1 -> 0f
                                2 -> 1f
                                else -> 0.5f
                            },
                        )
                }
                .lunarisBarProgressGlow(
                    enabled = progressGlow,
                    visible =
                        !collapseForShade &&
                            !isShadeCollapsed &&
                            !hideForPopup &&
                            !popupAttached &&
                            !besideExpanded &&
                            (!original || !originalHidden),
                    cornerRadius = glowCornerRadius,
                    shades = progressGlowShades,
                    darkSurface = colors.miniSurface.luminance() <= 0.6f,
                    speed = settings.animationSpeed,
                    morph = legacy,
                    alpha = {
                        (legacy?.surfaceAlpha ?: collapse) * (shadeReveal?.value ?: 1f) * besideAlpha.value
                    },
                )
                .then(
                    if (legacy != null)
                        Modifier.islandCompactMorph(legacy, colors.outline, drawBackground = false)
                    else Modifier
                )
                .cosStatusGlow(
                    trigger = viewModel.statusGlowKey(),
                    cornerRadius = glowCornerRadius,
                    enabled = statusGlowEnabled,
                    visible =
                        !collapseForShade &&
                            !viewModel.isPopupShown &&
                            !popupAttached &&
                            !besideExpanded &&
                            (!original || !originalHidden) &&
                            (!compactGlow || originalExpansion!!.value < 0.995f),
                    color = statusGlowColor,
                    alpha = {
                        (legacy?.surfaceAlpha ?: collapse) *
                            (shadeReveal?.value ?: 1f) *
                            besideAlpha.value *
                            if (compactGlow) 1f - originalExpansion!!.value.coerceIn(0f, 1f) else 1f
                    },
                )
                .then(
                    if ((original && hideForPopup) || besideExpanded) Modifier.clearAndSetSemantics {}
                    else
                        Modifier.semantics {
                            contentDescription =
                                if (event?.kind == SystemEventKind.Bluetooth)
                                    listOfNotNull(event.title, event.text, bluetoothBatteryText)
                                        .distinct()
                                        .filter { it.isNotBlank() }
                                        .joinToString(": ")
                                else viewModel.contentDescription ?: viewModel.chipText.orEmpty()
                        }
                )
    ) {
        LunarisBarChipRow(
            centerCamera = !companion && !resting && alignment == LunarisBarAlignment.CENTER,
            spacing = 5.dp * scale,
            companion = companion,
            modifier =
                Modifier.graphicsLayer {
                        if (legacy != null) {
                            alpha = legacy.contentAlpha
                            scaleX = legacy.contentScale
                            scaleY = legacy.contentScale
                        }
                    }
                    .then(
                        if (companion) Modifier.fillMaxSize()
                        else Modifier.defaultMinSize(minHeight = dimensions)
                    )
                    .widthIn(max = 240.dp * widthScale + cameraGap)
                    .combinedClickable(
                        enabled =
                            chipInteractive &&
                                (originalExpansion == null || originalExpansion.value >= 0.5f),
                        interactionSource = if (original) interactionSource else null,
                        indication = LocalIndication.current,
                        onClick = {
                            perform(
                                if (companion) "expand" else settings.text("gesture_tap", "expand")
                            )
                        },
                        onDoubleClick =
                            settings
                                .text("gesture_double_tap", "none")
                                .takeUnless { it == "none" || companion }
                                ?.let { action -> { perform(action) } },
                        onLongClick =
                            if (companion) null
                            else ({ perform(settings.text("gesture_long_press", "open_app")) }),
                    )
                    .padding(
                        start =
                            if (companion) 0.dp
                            else
                                5.dp * scale +
                                    if (sideCamera && !resting && gapAtStart) cameraGap else 0.dp,
                        end =
                            if (companion) 0.dp
                            else
                                5.dp * scale +
                                    if (sideCamera && !resting && !gapAtStart) cameraGap else 0.dp,
                        top = if (companion) 0.dp else 3.dp * scale,
                        bottom = if (companion) 0.dp else 3.dp * scale,
                    ),
        ) {
            if (resting) {
                Spacer(
                    Modifier.width(
                        if (cutoutSpec.cutoutBounds != null) cameraGap
                        else settings.integer("camera_width", 25, 0, 120).dp
                    )
                )
            } else {
                val equalizerShown =
                    media != null &&
                        !companion &&
                        settings.enabled("media_mini", true) &&
                        settings.integer("media_mini_right", 1, 0, 1) == 1 &&
                        settings.isEqualizerEnabled &&
                        media.isPlaying
                val equalizerColor = if (ownMedia) rightPalette.second else colors.miniContent
                @Composable
                fun LeadingPart(modifier: Modifier) {
                    if (utility != null && (companion || utility.type != "battery")) {
                        androidx.compose.material3.Icon(
                            lunarisBarUtilityGlyph(utility.type),
                            null,
                            modifier = modifier.size(iconSize).clip(shape),
                            tint = colors.miniContent,
                        )
                    } else if (companion) {
                        if (showCompactNotificationBadge) {
                            NotificationChipAppIconWithBadge(
                                appIcon = notificationAppIcon,
                                count = notificationCount,
                                iconSize = iconSize,
                                shape = shape,
                                badgeBg = IosColors.Red,
                                badgeFg = Color.White,
                                borderColor = colors.miniSurface.copy(alpha = 1f),
                                ownRight = false,
                                rightBg = colors.miniSurface,
                                rightFg = colors.miniContent,
                                modifier = modifier,
                            )
                        } else if (
                            !IosMinimalChipGlyph(
                                viewModel = viewModel,
                                size = iconSize,
                                animated = mainContentVisible && !measuring && !isShadeCollapsed,
                                batteryPercentOverride = bluetoothBatteryLevel,
                                modifier = modifier,
                            ) && artwork != null
                        ) {
                            Icon(
                                artwork,
                                modifier =
                                    modifier
                                        .size(iconSize)
                                        .lunarisBarStatusPulse(pulseIcon && mainContentVisible)
                                        .clip(shape),
                                tint =
                                    if (statusIconTint != null) statusIconTint
                                    else if (
                                        media != null ||
                                            viewModel.icons.firstOrNull()?.tint == false
                                    )
                                        Color.Unspecified
                                    else colors.miniContent,
                            )
                        }
                    } else if (utility?.type == "battery") batteryPart("battery_left", 0, modifier)
                    else if (
                        (!styledFeature || settings.integer("left_content", 0, 0, 2) != 2) &&
                            (media == null || settings.enabled("media_mini", true))
                    ) {
                        if (info != null) {
                            InfoChipLeading(
                                info = info,
                                size = iconSize,
                                color = if (ownLeft) leftPalette.second else colors.miniContent,
                                modifier =
                                    if (ownLeft)
                                        modifier
                                            .background(leftPalette.first, shape)
                                            .padding(horizontal = 4.dp)
                                    else modifier,
                            )
                            return
                        }
                        if (isNotificationPill) {
                            val senderIcon = event?.icon
                            if (senderIcon != null) {
                                Icon(
                                    senderIcon,
                                    modifier =
                                        modifier
                                            .size(iconSize)
                                            .clip(CircleShape)
                                            .then(
                                                if (ownLeft)
                                                    Modifier.background(
                                                        leftPalette.first,
                                                        CircleShape,
                                                    )
                                                else Modifier
                                            ),
                                    tint =
                                        if (senderIcon is IconModel.Loaded) Color.Unspecified
                                        else if (ownLeft) leftPalette.second
                                        else colors.miniContent,
                                )
                            } else {
                                Box(
                                    modifier =
                                        modifier
                                            .size(iconSize)
                                            .clip(CircleShape)
                                            .background(
                                                if (ownLeft) leftPalette.first
                                                else colors.miniContent.copy(alpha = 0.16f)
                                            ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    androidx.compose.material3.Icon(
                                        imageVector = Icons.Filled.Person,
                                        contentDescription = null,
                                        tint =
                                            if (ownLeft) leftPalette.second
                                            else colors.miniContent,
                                        modifier = Modifier.size(iconSize * 0.66f),
                                    )
                                }
                            }
                            return
                        }
                        val handledIosGlyph =
                            !ownLeft &&
                                IosMinimalChipGlyph(
                                    viewModel = viewModel,
                                    size = iconSize,
                                    animated =
                                        mainContentVisible && !measuring && !isShadeCollapsed,
                                    batteryPercentOverride = bluetoothBatteryLevel,
                                    showRingNumber = false,
                                    modifier = modifier,
                                )
                        if (!handledIosGlyph && artwork != null) {
                            Icon(
                                artwork,
                                modifier =
                                    modifier
                                        .size(iconSize)
                                        .lunarisBarStatusPulse(pulseIcon && mainContentVisible)
                                        .graphicsLayer {
                                            rotationZ = if (media != null) rotation else 0f
                                        }
                                        .clip(shape)
                                        .then(
                                            if (ownLeft)
                                                Modifier.background(leftPalette.first, shape)
                                            else Modifier
                                        )
                                        .then(
                                            if (
                                                media != null &&
                                                    settings.enabled("media_thin_border", true)
                                            )
                                                Modifier.border(
                                                    0.5.dp,
                                                    colors.miniContent.copy(alpha = 0.35f),
                                                    shape,
                                                )
                                            else Modifier
                                        ),
                                tint =
                                    if (statusIconTint != null) statusIconTint
                                    else if (
                                        media != null ||
                                            viewModel.icons.firstOrNull()?.tint == false
                                    )
                                        androidx.compose.ui.graphics.Color.Unspecified
                                    else if (ownLeft) leftPalette.second else colors.miniContent,
                            )
                        }
                    }
                }
                @Composable
                fun TrailingPart(modifier: Modifier, textInset: Dp = 5.dp) {
                    if (!companion && media != null && settings.enabled("media_mini", true)) {
                        val appIcon = media.appIcon
                        if (equalizerShown) {
                            if (measuring) {
                                Spacer(modifier.size(width = 16.1.dp, height = 14.dp))
                            } else {
                                AudioReactiveBars(
                                    isPlaying = !settings.isReducedMotion,
                                    color = equalizerColor,
                                    modifier = modifier,
                                    artworkDrawable =
                                        (media.artworkIcon as? IconModel.Loaded)?.drawable,
                                    active =
                                        !isShadeCollapsed &&
                                            mainContentVisible &&
                                            originalContentActive,
                                )
                            }
                        } else if (appIcon != null) {
                            Box(
                                modifier =
                                    modifier
                                        .size(iconSize)
                                        .then(
                                            if (ownMedia)
                                                Modifier.clip(rightShape)
                                                    .background(rightPalette.first)
                                            else Modifier
                                        ),
                                contentAlignment = androidx.compose.ui.Alignment.Center,
                            ) {
                                Icon(
                                    appIcon,
                                    modifier =
                                        Modifier.size(iconSize * if (ownMedia) 0.7f else 0.8f),
                                    tint = Color.Unspecified,
                                )
                            }
                        }
                    } else if (!companion && utility?.type == "battery") {
                        batteryPart("battery_right", 1, modifier)
                    } else if (!companion && utility?.type == "clock") {
                        AndroidView(
                            factory = { TextClock(it) },
                            modifier = modifier,
                            update = {
                                it.format12Hour =
                                    if (utility.enabled("seconds", false)) "h:mm:ss" else "h:mm"
                                it.format24Hour =
                                    if (utility.enabled("seconds", false)) "HH:mm:ss" else "HH:mm"
                                it.timeZone =
                                    utility.text("timezone", "").takeIf { zone ->
                                        zone.isNotBlank()
                                    }
                                it.setTextColor(colors.miniContent.toArgb())
                                it.textSize = 12f
                            },
                        )
                    } else if (
                        !companion &&
                            isNotificationPill &&
                            (!styledFeature || settings.integer("right_content", 0, 0, 3) != 3)
                    ) {
                        NotificationChipAppIconWithBadge(
                            appIcon = notificationAppIcon,
                            count = notificationCount,
                            iconSize = iconSize,
                            shape = rightShape,
                            badgeBg = IosColors.Red,
                            badgeFg = Color.White,
                            borderColor = colors.miniSurface.copy(alpha = 1f),
                            ownRight = ownRight,
                            rightBg = rightPalette.first,
                            rightFg = rightPalette.second,
                            modifier = modifier,
                        )
                    } else if (
                        !companion &&
                            styledFeature &&
                            settings.integer("right_content", 0, 0, 3) == 1
                    ) {
                        (event?.icon ?: viewModel.icons.firstOrNull()?.icon)?.let {
                            Icon(
                                it,
                                modifier =
                                    modifier
                                        .size(iconSize)
                                        .lunarisBarStatusPulse(pulseIcon && mainContentVisible)
                                        .clip(rightShape)
                                        .then(
                                            if (ownRight) Modifier.background(rightPalette.first)
                                            else Modifier
                                        ),
                                tint =
                                    if (statusIconTint != null) statusIconTint
                                    else if (it is IconModel.Loaded) Color.Unspecified
                                    else if (ownRight) rightPalette.second else colors.miniContent,
                            )
                        }
                    } else if (
                        !companion &&
                            event != null &&
                            settings.integer("right_content", 0, 0, 3) == 2 &&
                            progress != null
                    ) {
                        CircularProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = modifier.size(24.dp),
                            color = if (ownRight) rightPalette.second else colors.miniContent,
                            strokeWidth = 3.dp,
                        )
                    } else if (
                        !companion &&
                            (!styledFeature || settings.integer("right_content", 0, 0, 3) != 3)
                    ) {
                        val value =
                            when {
                                viewModel.popupContent is PopupContentModel.Flashlight ->
                                    viewModel.chipText
                                recording is ScreenRecordPopupModel.Recording ->
                                    screenRecordDurationText(recording)
                                event?.kind ==
                                    com.android.systemui.statusbar.featurepods.popups.ui.model
                                        .SystemEventKind
                                        .Timer -> rememberTimerText(event)
                                event?.kind ==
                                    com.android.systemui.statusbar.featurepods.popups.ui.model
                                        .SystemEventKind
                                        .Bluetooth -> bluetoothBatteryText
                                event?.kind in
                                    listOf(
                                        com.android.systemui.statusbar.featurepods.popups.ui.model
                                            .SystemEventKind
                                            .Charging,
                                        com.android.systemui.statusbar.featurepods.popups.ui.model
                                            .SystemEventKind
                                            .Notification,
                                        com.android.systemui.statusbar.featurepods.popups.ui.model
                                            .SystemEventKind
                                            .Ongoing,
                                        com.android.systemui.statusbar.featurepods.popups.ui.model
                                            .SystemEventKind
                                            .Hotspot,
                                    ) -> viewModel.chipText
                                else -> rememberChipText(viewModel)
                            }
                        val valueColor =
                            when {
                                ownRight -> rightPalette.second
                                event?.kind == SystemEventKind.Dnd -> IosColors.Lavender
                                else -> colors.miniContent
                            }
                        val valueModifier =
                            if (ownRight)
                                modifier
                                    .widthIn(max = 116.dp)
                                    .background(rightPalette.first, rightShape)
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                                    .padding(end = 5.dp)
                            else
                                Modifier.widthIn(max = 111.dp + textInset)
                                    .padding(end = textInset)
                                    .then(modifier)
                        if (info != null)
                            InfoChipTrailing(
                                info = info,
                                size = iconSize,
                                color = valueColor,
                                accented = !ownRight,
                                modifier = valueModifier,
                            )
                        else if (event?.live != null)
                            LiveActivityChipText(
                                live = event.live,
                                fallback = value,
                                color = valueColor,
                                animated = mainContentVisible && !measuring && !isShadeCollapsed,
                                modifier = valueModifier,
                            )
                        else if (!value.isNullOrBlank())
                            Text(
                                value,
                                color = valueColor,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = valueModifier,
                            )
                    }
                }
                LeadingPart(
                    rememberLunarisBarMorphSource(
                        chipId = viewModel.chipId,
                        slot = LunarisBarMorphSlot.Leading,
                        enabled = morph,
                        contentScale =
                            if (recording != null && (companion || !ownLeft)) 0.6f else 1f,
                        rotation = { if (media != null && !companion) rotation else 0f },
                        overlay = { LeadingPart(Modifier) },
                    )
                )
                val recordingStatus =
                    (recording as? ScreenRecordPopupModel.Recording)?.takeIf {
                        !companion &&
                            (it.isAudioMuted != null || it.isCameraOn == true) &&
                            (!styledFeature || settings.integer("right_content", 0, 0, 3) != 3)
                    }
                val trailingModifier =
                    rememberLunarisBarMorphSource(
                        chipId = viewModel.chipId,
                        slot = LunarisBarMorphSlot.Trailing,
                        enabled = morph,
                        overlay =
                            if (equalizerShown && equalizerColor == colors.content) null
                            else ({ TrailingPart(Modifier, 0.dp) }),
                    )
                if (recordingStatus != null) TrailingPart(trailingModifier)
                if (!companion && alignment == LunarisBarAlignment.CENTER) {
                    Spacer(Modifier.layoutId(LunarisBarCameraGap).width(cameraGap))
                }
                if (recordingStatus == null) TrailingPart(trailingModifier)
                if (recordingStatus != null) {
                    recordingStatus.isAudioMuted?.let { muted ->
                        androidx.compose.material3.Icon(
                            if (muted) Icons.Filled.MicOff else Icons.Filled.Mic,
                            null,
                            Modifier.size(iconSize * 0.8f),
                            tint = if (muted) IosColors.RedText else colors.miniContent,
                        )
                    }
                    if (recordingStatus.isCameraOn == true) {
                        ScreenRecordCameraPreview(
                            frames =
                                recordingStatus.cameraFrames.takeIf {
                                    !measuring &&
                                        !isShadeCollapsed &&
                                        !popupAttached &&
                                        mainContentVisible &&
                                        originalContentActive
                                },
                            shape = CircleShape,
                            modifier = Modifier.size(iconSize),
                        )
                    }
                }
                if (!companion && pageCount > 1) {
                    Box(
                        Modifier.size(4.dp)
                            .background(colors.miniContent.copy(alpha = 0.65f), CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationChipAppIconWithBadge(
    appIcon: IconModel?,
    count: Int,
    iconSize: Dp,
    shape: Shape,
    badgeBg: Color,
    badgeFg: Color,
    borderColor: Color,
    ownRight: Boolean,
    rightBg: Color,
    rightFg: Color,
    modifier: Modifier = Modifier,
) {
    val badgeText = if (count > 99) "99+" else count.coerceAtLeast(1).toString()
    val badgeMinSize = (iconSize * 0.56f).coerceIn(10.dp, 14.dp)
    val badgeFontSp = (iconSize.value * 0.36f).coerceIn(6.5f, 9f)
    Box(
        modifier = modifier.size(width = iconSize * 1.18f, height = iconSize * 1.14f),
        contentAlignment = Alignment.TopStart,
    ) {
        if (appIcon != null) {
            Icon(
                appIcon,
                modifier =
                    Modifier.align(Alignment.TopStart)
                        .size(iconSize * 0.88f)
                        .clip(shape)
                        .then(if (ownRight) Modifier.background(rightBg, shape) else Modifier),
                tint =
                    if (appIcon is IconModel.Loaded) Color.Unspecified
                    else if (ownRight) rightFg else badgeFg,
            )
        } else {
            androidx.compose.material3.Icon(
                imageVector = Icons.Filled.Notifications,
                contentDescription = null,
                tint = if (ownRight) rightFg else badgeFg,
                modifier = Modifier.align(Alignment.TopStart).size(iconSize * 0.84f),
            )
        }
        Box(
            modifier =
                Modifier.align(Alignment.BottomEnd)
                    .defaultMinSize(minWidth = badgeMinSize, minHeight = badgeMinSize)
                    .background(badgeBg, CircleShape)
                    .border(1.dp, borderColor, CircleShape)
                    .padding(horizontal = if (badgeText.length > 1) 2.5.dp else 1.5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = badgeText,
                color = badgeFg,
                fontSize = badgeFontSp.sp,
                lineHeight = (badgeFontSp + 1f).sp,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun Modifier.lunarisBarStatusPulse(enabled: Boolean): Modifier {
    if (!enabled) return this
    val transition = rememberInfiniteTransition(label = "lunarisbar_status_icon")
    val pulseAlpha by
        transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.45f,
            animationSpec =
                infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "lunarisbar_status_icon_alpha",
        )
    return graphicsLayer { alpha = pulseAlpha }
}

private fun PopupChipModel.Shown.statusGlowKey(): Any =
    when (val content = popupContent) {
        is PopupContentModel.Media ->
            Triple(chipId, content.model.songName?.toString(), content.model.artistName?.toString())
        is PopupContentModel.SystemEvent -> Triple(chipId, content.kind, content.title)
        else -> chipId
    }
