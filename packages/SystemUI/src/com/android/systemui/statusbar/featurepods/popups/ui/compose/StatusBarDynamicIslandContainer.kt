/*
 * Copyright (C) 2026 The Android Open Source Project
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
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.android.internal.util.lunaris.LunarisBarSettings
import com.android.systemui.islandevents.model.IslandEventOwner
import com.android.systemui.statusbar.featurepods.popups.data.repository.LunarisBarTransitionState
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipId
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupContentModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.SystemEventKind
import com.android.systemui.statusbar.featurepods.popups.ui.model.isAmbientPopup
import com.android.systemui.statusbar.featurepods.popups.ui.model.isConnectPopup
import com.android.systemui.statusbar.featurepods.popups.ui.model.isNotificationPopup
import com.android.systemui.statusbar.featurepods.popups.ui.model.isWeatherAlertPopup
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Number of concurrently active tasks at which the island starts showing an icon-only companion
 * "peek" chip beside the main one (ported from SmartIsland's secondary bubble). Matches
 * SmartIsland, which reveals its secondary bubble as soon as a second task exists (e.g. Media +
 * Flashlight); the companion then stands in for the two swipe-hint dots.
 */
private const val COMPANION_MIN_TASKS = 2
private const val STACKED_PILL_REVEAL_MILLIS = 500L

private val SwipeThreshold = 36.dp
private val SwipeUpThreshold = 8.dp

private fun isVerticalSwipe(x: Float, y: Float, upThreshold: Float, downThreshold: Float) =
    abs(y) > abs(x) && (y <= -upThreshold || y >= downThreshold)

/** Phone-only centered dynamic island that pages through active popup chips. */
@Composable
fun StatusBarDynamicIslandContainer(
    chips: List<PopupChipModel.Shown>,
    onMediaControlPopupVisibilityChanged: (Boolean) -> Unit,
    onIslandBoundsChanged: (android.graphics.Rect) -> Unit = {},
    modifier: Modifier = Modifier,
    onIslandActiveChanged: (Boolean) -> Unit = {},
    onIslandMotionChanged: (Boolean, Float) -> Unit = { _, _ -> },
    mediaTransitionChip: PopupChipModel.Shown? = null,
    collapseForShade: Boolean = false,
    onIslandSwipeBoundsChanged: ((Rect?, Boolean) -> Unit)? = null,
    eventTransitionChip: PopupChipModel.Shown? = null,
    isStatusBarVisible: Boolean = true,
) {
    LunarisBarTheme {
        val originalPopup = remember { LunarisBarOriginalPopupState() }
        val morph = remember { LunarisBarMorphState() }
        SideEffect { morph.statusBarVisible = isStatusBarVisible }
        val popupAnchor = remember { mutableStateOf<PopupChipModel.Shown?>(null) }
        val isPopupStacked =
            (chips.firstOrNull { it.isPopupShown } ?: popupAnchor.value)?.isPopupStacked
        var isStackRetained by remember { mutableStateOf(false) }
        LaunchedEffect(isPopupStacked) {
            if (isPopupStacked == null) delay(STACKED_PILL_REVEAL_MILLIS)
            isStackRetained = isPopupStacked == true
        }
        CompositionLocalProvider(
            LocalLunarisBarStackRequested provides (isPopupStacked ?: isStackRetained),
            LocalLunarisBarOriginalPopupState provides originalPopup,
            LocalLunarisBarMorphState provides morph,
        ) {
            LunarisBarContainer(
                popupAnchor,
                chips,
                onMediaControlPopupVisibilityChanged,
                onIslandBoundsChanged,
                modifier,
                onIslandActiveChanged,
                onIslandMotionChanged,
                mediaTransitionChip,
                collapseForShade,
                onIslandSwipeBoundsChanged,
                eventTransitionChip,
            )
        }
    }
}

@Composable
private fun LunarisBarContainer(
    popupAnchor: MutableState<PopupChipModel.Shown?>,
    chips: List<PopupChipModel.Shown>,
    onMediaControlPopupVisibilityChanged: (Boolean) -> Unit,
    onIslandBoundsChanged: (android.graphics.Rect) -> Unit,
    modifier: Modifier,
    onIslandActiveChanged: (Boolean) -> Unit,
    onIslandMotionChanged: (Boolean, Float) -> Unit,
    mediaTransitionChip: PopupChipModel.Shown?,
    collapseForShade: Boolean,
    onIslandSwipeBoundsChanged: ((Rect?, Boolean) -> Unit)?,
    eventTransitionChip: PopupChipModel.Shown?,
) {
    val state = LocalLunarisBarState.current
    val morph = LocalLunarisBarMorphState.current
    val settings = state.settings
    val context = LocalContext.current
    val view = LocalView.current
    val layoutDirection = LocalLayoutDirection.current
    val alignment = LunarisBarAlignment.fromSetting(settings.alignment)
    var hostLeft by remember { mutableFloatStateOf(0f) }
    val shadeReveal =
        animateFloatAsState(
            targetValue = if (collapseForShade) 0f else 1f,
            animationSpec =
                tween(
                    durationMillis =
                        if (settings.isReducedMotion || !ValueAnimator.areAnimatorsEnabled()) 0
                        else
                            ((if (collapseForShade) 240 else 320) /
                                    settings.animationSpeed.coerceAtLeast(0.1f))
                                .toInt(),
                    easing = FastOutSlowInEasing,
                ),
            label = "lunarisbar_shade_reveal",
        )
    val currentOnIslandBoundsChanged by rememberUpdatedState(onIslandBoundsChanged)
    val currentOnIslandActiveChanged by rememberUpdatedState(onIslandActiveChanged)
    val currentOnIslandSwipeBoundsChanged by rememberUpdatedState(onIslandSwipeBoundsChanged)
    val currentMediaVisibilityChanged by rememberUpdatedState(onMediaControlPopupVisibilityChanged)
    DisposableEffect(Unit) {
        onDispose {
            currentOnIslandBoundsChanged(android.graphics.Rect())
            currentOnIslandActiveChanged(false)
            currentOnIslandSwipeBoundsChanged?.invoke(null, false)
            currentMediaVisibilityChanged(false)
        }
    }
    val displayCutout = rememberDynamicIslandCutoutSpec()
    val widthScale = state.widthScale
    val heightScale = state.heightScale
    val camera =
        displayCutout.cutoutBounds?.takeIf {
            lunarisBarCutoutMatches(alignment, it.center.x, displayCutout.windowWidthPx.toFloat())
        }
    val configuredGap = settings.integer("camera_width", 25, 0, 120).dp * widthScale
    val cutoutSpec =
        remember(displayCutout, camera, configuredGap, alignment) {
            displayCutout.copy(
                cutoutBounds = camera,
                embeddedGapWidth =
                    if (camera != null) maxOf(configuredGap, displayCutout.embeddedGapWidth)
                    else if (alignment == LunarisBarAlignment.CENTER) configuredGap else 0.dp,
            )
        }
    var selectedChipId by remember { mutableStateOf<PopupChipId?>(null) }
    var popupAnchorChip by popupAnchor
    var popupVisible by remember { mutableStateOf(false) }
    var stackAnchorId by remember { mutableStateOf<PopupChipId?>(null) }
    var retainedStackedChips by remember { mutableStateOf<List<PopupChipModel.Shown>>(emptyList()) }
    var knownChipIds by remember { mutableStateOf<List<PopupChipId>>(emptyList()) }
    var mainChipBounds by remember { mutableStateOf<Rect?>(null) }
    var measuredMainChipId by remember { mutableStateOf<PopupChipId?>(null) }
    var companionChipBounds by remember { mutableStateOf<Rect?>(null) }
    var measuredCompanionChipId by remember { mutableStateOf<PopupChipId?>(null) }
    var popupOriginBounds by remember { mutableStateOf<Rect?>(null) }
    var lastDirection by remember { mutableIntStateOf(1) }
    var squishTrigger by remember { mutableIntStateOf(0) }
    var mediaArrival by remember { mutableStateOf(false) }
    val squish = rememberLunarisBarMediaTransitionSquish(squishTrigger, settings)
    val targetRequestVersion by LunarisBarTransitionState.targetRequestVersion.collectAsState()
    val currentSelectedChipId by rememberUpdatedState(selectedChipId)
    val currentChipsSize by rememberUpdatedState(chips.size)
    val currentMainChipBounds by rememberUpdatedState(mainChipBounds)
    val currentCompanionChipBounds by rememberUpdatedState(companionChipBounds)
    val currentPopupOriginBounds by rememberUpdatedState(popupOriginBounds)
    val currentReducedMotion by rememberUpdatedState(settings.isReducedMotion)

    fun withIslandLaunch(
        chip: PopupChipModel.Shown,
        dismissPopup: (() -> Unit)? = null,
    ): PopupChipModel.Shown {
        val content = chip.popupContent as? PopupContentModel.Media ?: return chip
        val launch = content.model.openAppFromIsland
        if (launch == null) {
            val fallbackOpen = content.model.openApp ?: return chip
            if (dismissPopup == null) return chip
            return chip.copy(
                popupContent =
                    content.copy(
                        model =
                            content.model.copy(
                                openApp = {
                                    dismissPopup()
                                    fallbackOpen()
                                }
                            )
                    )
            )
        }
        return chip.copy(
            popupContent =
                content.copy(
                    model =
                        content.model.copy(
                            openApp = {
                                val bounds =
                                    if (chip.isPopupShown || dismissPopup != null)
                                        currentPopupOriginBounds
                                    else if (
                                        chip.chipId == currentSelectedChipId ||
                                            currentChipsSize == 1
                                    )
                                        currentMainChipBounds
                                    else currentCompanionChipBounds
                                val controller =
                                    lunarisBarLaunchController(
                                        view,
                                        bounds,
                                        currentReducedMotion,
                                        onTransitionStart = { squishTrigger++ },
                                    )
                                (dismissPopup ?: chip.hidePopup)()
                                launch(controller)
                            }
                        )
                )
        )
    }

    @Composable
    fun rememberLaunchableChip(chip: PopupChipModel.Shown): PopupChipModel.Shown =
        remember(chip) { withIslandLaunch(chip) }

    LaunchedEffect(state.userId) {
        popupAnchorChip = null
        popupVisible = false
        stackAnchorId = null
        retainedStackedChips = emptyList()
        popupOriginBounds = null
        measuredMainChipId = null
        mainChipBounds = null
        measuredCompanionChipId = null
        companionChipBounds = null
        selectedChipId = null
        knownChipIds = emptyList()
        mediaArrival = false
        squishTrigger = 0
    }

    LaunchedEffect(chips, mediaTransitionChip, targetRequestVersion) {
        val currentChipIds = chips.map { it.chipId }
        val newestChipId =
            if (knownChipIds.isEmpty()) {
                PopupChipId.MediaControl.takeIf {
                    mediaTransitionChip != null && it in currentChipIds
                }
            } else {
                chips
                    .lastOrNull {
                        it.chipId !in knownChipIds && !it.popupContent.isAmbientPopup
                    }
                    ?.chipId
            }
        selectedChipId =
            when {
                newestChipId != null -> newestChipId
                chips.any { it.chipId == selectedChipId } -> selectedChipId
                else -> chips.firstOrNull()?.chipId
            }
        val media =
            (chips.firstOrNull { it.chipId == PopupChipId.MediaControl }?.popupContent
                    as? PopupContentModel.Media)
                ?.model
        val display = view.display
        val hasMediaRequest =
            mediaTransitionChip != null &&
                media != null &&
                display != null &&
                LunarisBarTransitionState.consumeTargetRequest(
                    media.packageName,
                    media.sourceUserId ?: -1,
                    display.displayId,
                    display.rotation,
                )
        if (currentChipIds != knownChipIds || hasMediaRequest) {
            mediaArrival = hasMediaRequest
        }
        if (hasMediaRequest) {
            selectedChipId = PopupChipId.MediaControl
            squishTrigger++
        }
        knownChipIds = currentChipIds
    }

    val selectedIndex = chips.indexOfFirst { it.chipId == selectedChipId }.coerceAtLeast(0)
    val selectedChip = chips.getOrNull(selectedIndex)
    val shownChip = chips.firstOrNull { it.isPopupShown }
    val visiblePillBounds =
        mainChipBounds
            ?.takeUnless { it.isEmpty }
            ?.takeIf { chips.any { it.chipId == measuredMainChipId } }
    val requiresFullIsland = chips.any { it.requiresFullIsland }
    var minimized by remember(camera, selectedChip?.chipId, requiresFullIsland) {
        mutableStateOf(false)
    }
    var minimizedBounds by remember(camera) { mutableStateOf<Rect?>(null) }
    val minimizeReveal =
        animateFloatAsState(
            targetValue = if (minimized) 0f else 1f,
            animationSpec = tween(
                durationMillis =
                    if (settings.isReducedMotion || !ValueAnimator.areAnimatorsEnabled()) 0
                    else (220f / settings.animationSpeed.coerceAtLeast(0.1f)).roundToInt(),
                easing = FastOutSlowInEasing,
            ),
            label = "lunarisbar_minimize_reveal",
        )
    val pillReveal = remember(shadeReveal, minimizeReveal) {
        derivedStateOf { minOf(shadeReveal.value, minimizeReveal.value) }
    }
    val showArcs by remember(minimizeReveal) { derivedStateOf { minimizeReveal.value < 1f } }
    val showPill by remember(minimizeReveal) { derivedStateOf { minimizeReveal.value > 0f } }
    val canMinimize =
        onIslandSwipeBoundsChanged != null && camera != null && !requiresFullIsland &&
            !collapseForShade && settings.text("gesture_swipe_up", "minimize") == "minimize"

    fun setMinimized(value: Boolean) {
        if (settings.isHapticsEnabled) view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        minimized = value
    }

    fun minimizeOnSwipeUp(): Boolean {
        if (shownChip != null) {
            shownChip.hidePopup()
            return true
        }
        if (!canMinimize) return false
        setMinimized(true)
        return true
    }

    val onSwipeUp by rememberUpdatedState({ minimizeOnSwipeUp() })

    val swipeBounds = visiblePillBounds?.takeIf { !minimized && !collapseForShade }
    val handlesSwipeDown =
        when (settings.text("gesture_swipe_down", "notifications")) {
            "notifications", "none" -> false
            else -> true
        }
    LaunchedEffect(swipeBounds, handlesSwipeDown) {
        currentOnIslandSwipeBoundsChanged?.invoke(swipeBounds, handlesSwipeDown)
    }
    val isPopupAnchorRedacted =
        chips.any {
            it.chipId == popupAnchorChip?.chipId && it.popupContent == PopupContentModel.None
        }

    val activePopupChip = shownChip ?: popupAnchorChip
    val connectPopupActive = activePopupChip?.popupContent?.isConnectPopup == true
    val connectCoveredChipId =
        selectedChip?.chipId.takeIf {
            connectPopupActive && shownChip != null && popupAnchorChip != null
        }
    val attachedChipId =
        if (connectPopupActive) connectCoveredChipId else popupAnchorChip?.chipId
    val stackedModeActive =
        isLunarisBarStacked &&
            activePopupChip != null &&
            !connectPopupActive &&
            !isPopupAnchorRedacted &&
            !activePopupChip.popupContent.isNotificationPopup &&
            !activePopupChip.popupContent.isWeatherAlertPopup &&
            (activePopupChip.popupContent as? PopupContentModel.SystemEvent)?.kind !=
                SystemEventKind.Unlock

    LaunchedEffect(shownChip, visiblePillBounds, isPopupAnchorRedacted, stackedModeActive) {
        if (isPopupAnchorRedacted) {
            popupAnchorChip = null
            popupVisible = false
            stackAnchorId = null
            retainedStackedChips = emptyList()
            popupOriginBounds = null
        } else if (shownChip != null) {
            if (stackedModeActive) {
                if (stackAnchorId == null) stackAnchorId = shownChip.chipId
            } else {
                stackAnchorId = null
            }
            val bannerPopup =
                shownChip.popupContent.isNotificationPopup ||
                    shownChip.popupContent.isWeatherAlertPopup
            if (
                popupAnchorChip == null ||
                    (bannerPopup && popupOriginBounds == null)
            ) {
                popupOriginBounds =
                    if (
                        shownChip.chipId != selectedChipId &&
                            shownChip.chipId == measuredCompanionChipId &&
                            companionChipBounds?.isEmpty == false
                    ) {
                        companionChipBounds
                    } else if (bannerPopup) {
                        visiblePillBounds
                    } else {
                        mainChipBounds
                    }
            }
            popupAnchorChip = shownChip
            popupVisible = true
        } else if (popupAnchorChip != null) {
            popupVisible = false
        }
    }

    val currentShownChip by rememberUpdatedState(shownChip)
    val dismissPopup: () -> Unit = remember {
        { (currentShownChip ?: popupAnchorChip)?.hidePopup() }
    }
    val stackedAnchorId =
        if (stackedModeActive && shownChip != null) stackAnchorId ?: shownChip.chipId else null
    val liveStackedChips =
        remember(chips, stackedAnchorId) {
            if (stackedAnchorId == null) return@remember emptyList<PopupChipModel.Shown>()
            val eligible =
                chips.filter { chip ->
                    (chip.popupContent as? PopupContentModel.SystemEvent)?.kind !=
                        SystemEventKind.Unlock &&
                        !(chip.popupContent == PopupContentModel.None &&
                            chip.chipId is PopupChipId.SystemEvent)
                }
            val ordered =
                buildList {
                    eligible.firstOrNull { it.chipId == stackedAnchorId }?.let { add(it) }
                    eligible.forEach { if (it.chipId != stackedAnchorId) add(it) }
                }
            ordered.map { chip ->
                withIslandLaunch(chip, dismissPopup = dismissPopup).copy(hidePopup = dismissPopup)
            }
        }

    LaunchedEffect(liveStackedChips, stackedModeActive, popupVisible) {
        if (stackedModeActive && popupVisible && liveStackedChips.isNotEmpty()) {
            retainedStackedChips = liveStackedChips
        } else if (!stackedModeActive && popupAnchorChip == null) {
            retainedStackedChips = emptyList()
        }
    }

    LaunchedEffect(chips, stackedModeActive, popupVisible) {
        onMediaControlPopupVisibilityChanged(
            if (stackedModeActive && popupVisible) {
                chips.any { it.chipId == PopupChipId.MediaControl }
            } else {
                chips.any { it.chipId == PopupChipId.MediaControl && it.isPopupShown }
            }
        )
    }

    val switchScaleAnim = remember { Animatable(1f) }
    var switchInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(
        selectedChipId,
        settings.isReducedMotion,
        mediaArrival,
        state.useOriginalMotion,
    ) {
        if (!switchInitialized) {
            switchInitialized = true
            return@LaunchedEffect
        }
        if (settings.isReducedMotion || state.useOriginalMotion) {
            switchScaleAnim.snapTo(1f)
            return@LaunchedEffect
        }
        if (selectedChipId == PopupChipId.MediaControl && mediaArrival) {
            switchScaleAnim.snapTo(1f)
            return@LaunchedEffect
        }
        switchScaleAnim.animateTo(0.92f, tween(40, easing = FastOutSlowInEasing))
        switchScaleAnim.animateTo(
            1f,
            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 650f),
        )
    }

    fun selectRelative(direction: Int) {
        if (chips.size <= 1) return
        mediaArrival = false
        lastDirection = if (direction >= 0) 1 else -1
        val newIndex = (selectedIndex + direction).mod(chips.size)
        val newChip = chips[newIndex]
        selectedChipId = newChip.chipId
        if (popupVisible) {
            newChip.showPopup()
        }
    }

    fun selectCard(id: String) {
        chips
            .firstOrNull { it.chipId == PopupChipId.Utility(id) }
            ?.let {
                mediaArrival = false
                selectedChipId = it.chipId
                popupOriginBounds = mainChipBounds
                it.showPopup()
            }
    }

    val showCompanion = settings.isCompanionEnabled && chips.size >= COMPANION_MIN_TASKS
    val companionOnRight =
        when (alignment) {
            LunarisBarAlignment.LEFT -> true
            LunarisBarAlignment.RIGHT -> false
            LunarisBarAlignment.CENTER -> lastDirection >= 0
        }
    val companionAtEnd = companionOnRight == (layoutDirection == LayoutDirection.Ltr)
    val balanceCompanion = alignment == LunarisBarAlignment.CENTER
    val companionChip =
        if (showCompanion) {
            chips.getOrNull((selectedIndex + lastDirection).mod(chips.size))
        } else {
            null
        }
    val morphPopupActive =
        activePopupChip != null &&
            !isPopupAnchorRedacted &&
            state.morphs(activePopupChip.popupContent)
    val showCompanionChip = (shownChip == null && popupAnchorChip == null) || morphPopupActive
    val companionDiameter = DynamicIslandCompanionDiameter * heightScale * settings.miniScale
    val companionBalance = companionDiameter + DynamicIslandCompanionGap
    val pillPlacement = remember { LunarisBarPillPlacement() }
    val density = LocalDensity.current
    fun mainSlotBounds(): Rect? {
        val pill = pillPlacement.boundsOnScreen() ?: return mainChipBounds
        val reserved =
            if (showCompanion) with(density) { companionBalance.toPx() } else 0f
        val height =
            mainChipBounds?.height?.takeIf { it > 0f }?.coerceAtMost(pill.height) ?: pill.height
        val width =
            (pill.width - reserved * if (balanceCompanion) 2 else 1).coerceAtLeast(height)
        val left =
            when (alignment) {
                LunarisBarAlignment.LEFT -> pill.left
                LunarisBarAlignment.RIGHT -> pill.right - width
                LunarisBarAlignment.CENTER -> pill.center.x - width / 2f
            }
        return Rect(Offset(left, pill.center.y - height / 2f), Size(width, height))
    }
    val effectivePageCount = if (showCompanion) 1 else chips.size
    val screenLocation = remember { IntArray(2) }
    val windowLocation = remember { IntArray(2) }
    val coverageRect = remember { android.graphics.Rect() }
    val lastPublishedCoverage = remember { android.graphics.Rect() }
    var hasPublishedCoverage by remember { mutableStateOf(false) }
    val isShadeRevealedState = remember { derivedStateOf { shadeReveal.value > 0f } }
    val isShadeRevealed = isShadeRevealedState.value
    fun publishIslandBounds(revealed: Boolean = isShadeRevealedState.value) {
        coverageRect.setEmpty()
        if (revealed) {
            val cardBounds = morph.cardBounds
            val includeMain =
                selectedChip != null &&
                    (!selectedChip.isPopupShown || morphPopupActive || connectPopupActive) &&
                    !stackedModeActive
            val includeCompanion =
                companionChip != null &&
                    showCompanionChip &&
                    (cardBounds == null || (shownChip == null && !popupVisible))
            if (includeMain || includeCompanion || cardBounds != null) {
                view.getLocationOnScreen(screenLocation)
                view.getLocationInWindow(windowLocation)
                val dx = screenLocation[0] - windowLocation[0]
                val dy = screenLocation[1] - windowLocation[1]
                fun include(bounds: Rect?) {
                    if (bounds == null || bounds.isEmpty) return
                    coverageRect.union(
                        (bounds.left - dx).toInt(),
                        (bounds.top - dy).toInt(),
                        (bounds.right - dx).toInt(),
                        (bounds.bottom - dy).toInt(),
                    )
                }
                if (minimized && !showPill && !collapseForShade && minimizedBounds != null) {
                    include(minimizedBounds)
                } else {
                    if (includeMain) include(mainChipBounds)
                    if (includeCompanion) include(companionChipBounds)
                }
                include(cardBounds)
            }
        }
        if (!hasPublishedCoverage || lastPublishedCoverage != coverageRect) {
            hasPublishedCoverage = true
            lastPublishedCoverage.set(coverageRect)
            currentOnIslandBoundsChanged(android.graphics.Rect(coverageRect))
        }
    }
    SideEffect {
        onIslandMotionChanged(settings.isReducedMotion, settings.animationSpeed)
        currentOnIslandActiveChanged(
            selectedChip != null || popupAnchorChip != null || mediaTransitionChip != null ||
                eventTransitionChip != null
        )
        publishIslandBounds(isShadeRevealed)
    }
    val currentPublishIslandBounds by rememberUpdatedState({ publishIslandBounds() })
    LaunchedEffect(morph) {
        snapshotFlow { morph.cardBounds }.collect { currentPublishIslandBounds() }
    }

    Box(
        modifier =
            modifier.fillMaxWidth().onGloballyPositioned { coordinates ->
                hostLeft = coordinates.positionInWindow().x
            },
        contentAlignment = Alignment.Center,
    ) {
        for (target in listOfNotNull(mediaTransitionChip, eventTransitionChip)) {
            val media = (target.popupContent as? PopupContentModel.Media)?.model
            val packageName = target.sourcePackageName ?: media?.packageName ?: continue
            val userId = target.sourceUserId ?: media?.sourceUserId ?: continue
            if (packageName.isEmpty()) continue
            val destinationCount =
                chips.size + if (chips.any { it.chipId == target.chipId }) 0 else 1
            val destinationCompanion =
                settings.isCompanionEnabled && destinationCount >= COMPANION_MIN_TASKS
            key(target.chipId, packageName, userId) {
                LunarisBarPositionedContent(cutoutSpec, alignment, settings, hostLeft) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (destinationCompanion && (balanceCompanion || !companionAtEnd)) {
                            Spacer(Modifier.width(companionBalance))
                        }
                        LunarisBarCloseTarget(
                            target,
                            cutoutSpec,
                            if (destinationCompanion) 1 else destinationCount,
                            IslandEventOwner(packageName, userId),
                            requestMediaArrival = media != null,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (destinationCompanion && (balanceCompanion || companionAtEnd)) {
                            Spacer(Modifier.width(companionBalance))
                        }
                    }
                }
            }
        }
        popupAnchorChip
            ?.takeUnless { isPopupAnchorRedacted }
            ?.let { anchoredChip ->
                val resolvedStackedChips =
                    if (stackedModeActive) {
                        liveStackedChips.ifEmpty { retainedStackedChips }
                    } else emptyList()
                val anchoredChipPresent = chips.any { it.chipId == anchoredChip.chipId }
                val chipIsCompanion =
                    anchoredChip.chipId == measuredCompanionChipId &&
                        anchoredChip.chipId != measuredMainChipId
                val liveChipBounds =
                    when {
                        !anchoredChipPresent -> null
                        anchoredChip.chipId == selectedChip?.chipId &&
                            anchoredChip.chipId == measuredMainChipId -> mainChipBounds
                        anchoredChip.chipId == companionChip?.chipId &&
                            anchoredChip.chipId == measuredCompanionChipId -> companionChipBounds
                        else -> null
                    }
                StatusBarPopup(
                    viewModel = rememberLaunchableChip(shownChip ?: anchoredChip),
                    isVisible = popupVisible,
                    chipIsCompanion = chipIsCompanion,
                    chipBoundsInScreen =
                        if (
                            (state.useOriginalMotion || state.morphs(anchoredChip.popupContent)) &&
                                !popupVisible
                        ) {
                            liveChipBounds ?: popupOriginBounds
                        } else popupOriginBounds,
                    canPage = chips.size > 1 && !stackedModeActive,
                    pageDirection = lastDirection,
                    onPage = { direction -> selectRelative(direction) },
                    onHidden = {
                        if (shownChip == null) {
                            popupAnchorChip = null
                            stackAnchorId = null
                            retainedStackedChips = emptyList()
                            popupOriginBounds = null
                        }
                    },
                    stackedChips = resolvedStackedChips,
                    isMediaAvailable = chips.any { it.chipId == PopupChipId.MediaControl },
                    isInterrupted =
                        collapseForShade || chips.none { it.chipId == anchoredChip.chipId },
                    mainSlotBounds = ::mainSlotBounds,
                )
            }

        if (selectedChip == null) return@Box
        if ((minimized || showArcs) && camera != null && !collapseForShade) {
            MinimizedIsland(
                camera = camera,
                description = selectedChip.contentDescription.orEmpty(),
                reveal = minimizeReveal,
                interactive = minimized,
                onBoundsChanged = { bounds ->
                    minimizedBounds = bounds
                    publishIslandBounds()
                },
                onRestore = { setMinimized(false) },
            )
        }
        if (minimized && !showPill) return@Box

        LunarisBarPositionedContent(
            cutoutSpec,
            alignment,
            settings,
            hostLeft,
            reveal = pillReveal,
            collapseBounds = displayCutout.cutoutBounds,
            placement = pillPlacement,
        ) {
            if (state.useOriginalMotion) {
                val threshold = with(LocalDensity.current) { SwipeThreshold.toPx() }
                val upThreshold = with(LocalDensity.current) { SwipeUpThreshold.toPx() }
                LunarisBarOriginalChips(
                    chips = chips,
                    selectedChip = selectedChip,
                    companionChip = companionChip,
                    companionOnRight = companionOnRight,
                    balanceCompanion = balanceCompanion,
                    diameter = companionDiameter,
                    collapseForShade = collapseForShade || minimized,
                    onGesture = { x, y ->
                        val vertical = isVerticalSwipe(x, y, upThreshold, threshold)
                        if (vertical && y < 0f && minimizeOnSwipeUp()) {
                            return@LunarisBarOriginalChips
                        }
                        val gesture =
                            when {
                                vertical ->
                                    if (y < 0f) "gesture_swipe_up" to "expand"
                                    else "gesture_swipe_down" to "notifications"
                                x <= -threshold -> "gesture_swipe_left" to "next_card"
                                x >= threshold -> "gesture_swipe_right" to "previous_card"
                                else -> null
                            }
                        if (gesture != null) {
                            val launchableChip = withIslandLaunch(selectedChip)
                            lunarisBarAction(
                                settings.text(gesture.first, gesture.second),
                                context,
                                launchableChip,
                                launchableChip.showPopup,
                                ::selectRelative,
                                ::selectCard,
                            )
                        }
                    },
                ) { chip, expansion, peek, onMainSizeChanged ->
                    val launchableChip = rememberLaunchableChip(chip)
                    LunarisBarChip(
                        viewModel =
                            if (chip.chipId == connectCoveredChipId) {
                                launchableChip.copy(isPopupShown = true)
                            } else launchableChip,
                        pageCount = effectivePageCount,
                        cutoutSpec = cutoutSpec,
                        onTap = { if (chip.isPopupShown) chip.hidePopup() else chip.showPopup() },
                        onPage = ::selectRelative,
                        onCard = ::selectCard,
                        popupAttached = attachedChipId == chip.chipId || stackedModeActive,
                        collapseForShade = collapseForShade || minimized,
                        shadeReveal = shadeReveal,
                        originalExpansion = expansion,
                        originalHidden =
                            peek &&
                                !showCompanionChip &&
                                (connectPopupActive || popupAnchorChip?.chipId != chip.chipId),
                        onMainSizeChanged = onMainSizeChanged,
                        onChipBoundsChanged = { bounds ->
                            if (collapseForShade || shadeReveal.value < 0.999f) return@LunarisBarChip
                            if (chip.chipId == selectedChip.chipId) {
                                measuredMainChipId = chip.chipId
                                mainChipBounds = bounds
                            } else if (chip.chipId == companionChip?.chipId) {
                                measuredCompanionChipId = chip.chipId
                                companionChipBounds = bounds
                            }
                            publishIslandBounds()
                        },
                    )
                }
                return@LunarisBarPositionedContent
            }
            Row(
                modifier =
                    Modifier.graphicsLayer {
                        scaleX = switchScaleAnim.value * (1f + 0.12f * squish.value)
                        scaleY = switchScaleAnim.value * (1f - 0.10f * squish.value)
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showCompanion && companionChip != null) {
                    if (companionAtEnd) {
                        if (balanceCompanion) Spacer(modifier = Modifier.width(companionBalance))
                    } else if (!showCompanionChip) {
                        Spacer(modifier = Modifier.size(companionDiameter))
                        Spacer(modifier = Modifier.width(DynamicIslandCompanionGap))
                    } else {
                        val launchableCompanion = rememberLaunchableChip(companionChip)
                        LunarisBarChip(
                            viewModel = launchableCompanion,
                            collapseForShade = collapseForShade || minimized,
                            shadeReveal = shadeReveal,
                            popupAttached = attachedChipId == companionChip.chipId,
                            pageCount = 1,
                            cutoutSpec = cutoutSpec,
                            companion = true,
                            onPage = ::selectRelative,
                            onCard = ::selectCard,
                            onTap = { companionChip.showPopup() },
                            onChipBoundsChanged = {
                                if (collapseForShade || shadeReveal.value < 0.999f)
                                    return@LunarisBarChip
                                measuredCompanionChipId = companionChip.chipId
                                companionChipBounds = it
                                publishIslandBounds()
                            },
                        )
                        Spacer(modifier = Modifier.width(DynamicIslandCompanionGap))
                    }
                }

                AnimatedContent(
                    targetState = selectedChip.chipId,
                    modifier = Modifier.weight(1f, fill = false),
                    contentAlignment =
                        when (alignment) {
                            LunarisBarAlignment.LEFT -> AbsoluteAlignment.CenterLeft
                            LunarisBarAlignment.RIGHT -> AbsoluteAlignment.CenterRight
                            LunarisBarAlignment.CENTER -> Alignment.Center
                        },
                    transitionSpec = {
                        val isMediaTransition =
                            targetState != initialState &&
                                targetState == PopupChipId.MediaControl &&
                                mediaArrival
                        if (isMediaTransition) {
                            val duration =
                                if (settings.isReducedMotion) 0
                                else (500 / settings.animationSpeed.coerceAtLeast(0.1f)).toInt()
                            (scaleIn(
                                    initialScale = 0.88f,
                                    animationSpec = tween(duration, easing = FastOutSlowInEasing),
                                ) + fadeIn(animationSpec = tween((duration * 0.75f).toInt())))
                                .togetherWith(
                                    scaleOut(
                                        targetScale = 0.90f,
                                        animationSpec =
                                            tween(duration, easing = FastOutSlowInEasing),
                                    ) + fadeOut(animationSpec = tween((duration * 0.5f).toInt()))
                                )
                        } else if (targetState == initialState) {
                            fadeIn(
                                animationSpec =
                                    tween(
                                        if (settings.isReducedMotion) 0
                                        else (150 / settings.animationSpeed).toInt()
                                    )
                            ) togetherWith
                                fadeOut(
                                    animationSpec =
                                        tween(
                                            if (settings.isReducedMotion) 0
                                            else (150 / settings.animationSpeed).toInt()
                                        )
                                )
                        } else {
                            val slideDirection =
                                if (
                                    chips.indexOfFirst { it.chipId == targetState } >
                                        chips.indexOfFirst { it.chipId == initialState }
                                ) {
                                    1
                                } else {
                                    -1
                                }
                            (slideInHorizontally(
                                animationSpec =
                                    tween(
                                        if (settings.isReducedMotion) 0
                                        else (220 / settings.animationSpeed).toInt()
                                    ),
                                initialOffsetX = { fullWidth -> slideDirection * fullWidth / 2 },
                            ) +
                                fadeIn(
                                    animationSpec =
                                        tween(
                                            if (settings.isReducedMotion) 0
                                            else (180 / settings.animationSpeed).toInt()
                                        )
                                )) togetherWith
                                (slideOutHorizontally(
                                    animationSpec =
                                        tween(
                                            if (settings.isReducedMotion) 0
                                            else (200 / settings.animationSpeed).toInt()
                                        ),
                                    targetOffsetX = { fullWidth -> -slideDirection * fullWidth / 3 },
                                ) +
                                    fadeOut(
                                        animationSpec =
                                            tween(
                                                if (settings.isReducedMotion) 0
                                                else (140 / settings.animationSpeed).toInt()
                                            )
                                    ))
                        }
                    },
                    label = "dynamic_island_chip",
                ) { chipId ->
                    val chip = chips.firstOrNull { it.chipId == chipId } ?: return@AnimatedContent
                    val launchableChip = rememberLaunchableChip(chip)
                    val currentChip by rememberUpdatedState(launchableChip)
                    var dragAccumulator by remember(chipId, chips.size) { mutableFloatStateOf(0f) }
                    var verticalDragAccumulator by
                        remember(chipId, chips.size) { mutableFloatStateOf(0f) }
                    val dragOffset = remember(chipId, chips.size) { Animatable(0f) }
                    val thresholdPx = with(LocalDensity.current) { SwipeThreshold.toPx() }
                    val upThresholdPx = with(LocalDensity.current) { SwipeUpThreshold.toPx() }
                    val maxFollowPx = with(LocalDensity.current) { 40.dp.toPx() }
                    val dragScope = rememberCoroutineScope()

                    LunarisBarChip(
                        viewModel =
                            if (chip.chipId == connectCoveredChipId) {
                                launchableChip.copy(isPopupShown = true)
                            } else launchableChip,
                        collapseForShade = collapseForShade || minimized,
                        shadeReveal = shadeReveal,
                        popupAttached = attachedChipId == chip.chipId || stackedModeActive,
                        pageCount = effectivePageCount,
                        cutoutSpec = cutoutSpec,
                        onChipBoundsChanged = { bounds ->
                            if (collapseForShade || shadeReveal.value < 0.999f)
                                return@LunarisBarChip
                            if (chipId == selectedChip.chipId) {
                                measuredMainChipId = chipId
                                mainChipBounds = bounds
                                publishIslandBounds()
                            }
                        },
                        onPage = ::selectRelative,
                        onCard = ::selectCard,
                        modifier =
                            Modifier.graphicsLayer { translationX = dragOffset.value }
                                .pointerInput(chips.size, chip.chipId, settings, collapseForShade, minimized) {
                                    if (collapseForShade || minimized) return@pointerInput
                                    detectDragGestures(
                                        onDragEnd = {
                                            val switched =
                                                when {
                                                    isVerticalSwipe(
                                                        dragAccumulator,
                                                        verticalDragAccumulator,
                                                        upThresholdPx,
                                                        thresholdPx,
                                                    ) -> {
                                                        if (verticalDragAccumulator >= 0 ||
                                                            !onSwipeUp()
                                                        ) {
                                                            lunarisBarAction(
                                                                settings.text(
                                                                    if (verticalDragAccumulator < 0)
                                                                        "gesture_swipe_up"
                                                                    else "gesture_swipe_down",
                                                                    if (verticalDragAccumulator < 0)
                                                                        "expand"
                                                                    else "notifications",
                                                                ),
                                                                context,
                                                                currentChip,
                                                                currentChip.showPopup,
                                                                ::selectRelative,
                                                                ::selectCard,
                                                            )
                                                        }
                                                        true
                                                    }
                                                    dragAccumulator <= -thresholdPx -> {
                                                        lunarisBarAction(
                                                            settings.text(
                                                                "gesture_swipe_left",
                                                                "next_card",
                                                            ),
                                                            context,
                                                            currentChip,
                                                            currentChip.showPopup,
                                                            ::selectRelative,
                                                            ::selectCard,
                                                        )
                                                        true
                                                    }
                                                    dragAccumulator >= thresholdPx -> {
                                                        lunarisBarAction(
                                                            settings.text(
                                                                "gesture_swipe_right",
                                                                "previous_card",
                                                            ),
                                                            context,
                                                            currentChip,
                                                            currentChip.showPopup,
                                                            ::selectRelative,
                                                            ::selectCard,
                                                        )
                                                        true
                                                    }
                                                    else -> false
                                                }
                                            dragAccumulator = 0f
                                            verticalDragAccumulator = 0f
                                            dragScope.launch {
                                                if (switched) {
                                                    dragOffset.snapTo(0f)
                                                } else {
                                                    dragOffset.animateTo(
                                                        targetValue = 0f,
                                                        animationSpec =
                                                            spring(
                                                                dampingRatio =
                                                                    Spring.DampingRatioMediumBouncy,
                                                                stiffness = Spring.StiffnessMedium,
                                                            ),
                                                    )
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            dragAccumulator = 0f
                                            verticalDragAccumulator = 0f
                                            dragScope.launch {
                                                dragOffset.animateTo(
                                                    targetValue = 0f,
                                                    animationSpec =
                                                        spring(
                                                            dampingRatio =
                                                                Spring.DampingRatioMediumBouncy,
                                                            stiffness = Spring.StiffnessMedium,
                                                        ),
                                                )
                                            }
                                        },
                                        onDrag = { change, dragAmount ->
                                            dragAccumulator += dragAmount.x
                                            verticalDragAccumulator += dragAmount.y
                                            val target =
                                                (dragAccumulator * 0.5f).coerceIn(
                                                    -maxFollowPx,
                                                    maxFollowPx,
                                                )
                                            dragScope.launch { dragOffset.snapTo(target) }
                                            if (
                                                abs(dragAccumulator) > 8f ||
                                                    abs(verticalDragAccumulator) > 8f
                                            ) {
                                                change.consume()
                                            }
                                        },
                                    )
                                },
                        onTap = { if (chip.isPopupShown) chip.hidePopup() else chip.showPopup() },
                    )
                }

                if (showCompanion && companionChip != null) {
                    if (companionAtEnd) {
                        Spacer(modifier = Modifier.width(DynamicIslandCompanionGap))
                        if (showCompanionChip) {
                            val launchableCompanion = rememberLaunchableChip(companionChip)
                            LunarisBarChip(
                                viewModel = launchableCompanion,
                                collapseForShade = collapseForShade || minimized,
                                shadeReveal = shadeReveal,
                                popupAttached = attachedChipId == companionChip.chipId,
                                pageCount = 1,
                                cutoutSpec = cutoutSpec,
                                companion = true,
                                onPage = ::selectRelative,
                                onCard = ::selectCard,
                                onTap = { companionChip.showPopup() },
                                onChipBoundsChanged = {
                                    if (collapseForShade || shadeReveal.value < 0.999f)
                                        return@LunarisBarChip
                                    measuredCompanionChipId = companionChip.chipId
                                    companionChipBounds = it
                                    publishIslandBounds()
                                },
                            )
                        } else {
                            Spacer(modifier = Modifier.size(companionDiameter))
                        }
                    } else if (balanceCompanion) {
                        Spacer(modifier = Modifier.width(companionBalance))
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimizedIsland(
    camera: Rect,
    description: String,
    reveal: State<Float>,
    interactive: Boolean,
    onBoundsChanged: (Rect) -> Unit,
    onRestore: () -> Unit,
) {
    val density = LocalDensity.current
    val width = with(density) { camera.width.toDp() + 12.dp }
    val height = with(density) { camera.height.toDp() + 12.dp }
    var origin by remember { mutableStateOf(Offset.Zero) }
    Layout(
        modifier = Modifier.fillMaxWidth().onGloballyPositioned { coordinates ->
            val position = coordinates.positionOnScreen()
            if (position.x.isFinite() && position.y.isFinite()) origin = position
        },
        content = {
            Canvas(
                Modifier.size(width, height)
                    .onGloballyPositioned { coordinates ->
                        val position = coordinates.positionOnScreen()
                        if (position.x.isFinite() && position.y.isFinite()) {
                            onBoundsChanged(
                                Rect(
                                    position,
                                    Size(
                                        coordinates.size.width.toFloat(),
                                        coordinates.size.height.toFloat(),
                                    ),
                                ),
                            )
                        }
                    }
                    .graphicsLayer { alpha = 1f - reveal.value }
                    .then(
                        if (interactive) {
                            Modifier.semantics { contentDescription = description }
                                .clickable(onClick = onRestore)
                        } else Modifier
                    )
            ) {
                val inset = 2.dp.toPx()
                if (size.width <= inset * 2 || size.height <= inset * 2) return@Canvas
                val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                for (index in 0..1) {
                    drawArc(
                        color = Color.Black,
                        startAngle = -48f + index * 180f,
                        sweepAngle = 96f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = stroke,
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val arcs = measurables.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, arcs.height) {
            arcs.place(
                (camera.center.x - origin.x - arcs.width / 2f).roundToInt(),
                (camera.center.y - origin.y - arcs.height / 2f).roundToInt(),
            )
        }
    }
}

private class LunarisBarPillPlacement {
    var host: LayoutCoordinates? = null
    var bounds = Rect.Zero

    fun boundsOnScreen(): Rect? {
        val coordinates = host?.takeIf { it.isAttached } ?: return null
        return bounds.takeUnless { it.isEmpty }?.translate(coordinates.positionOnScreen())
    }
}

@Composable
private fun LunarisBarPositionedContent(
    cutoutSpec: DynamicIslandCutoutSpec,
    alignment: LunarisBarAlignment,
    settings: LunarisBarSettings,
    hostLeft: Float,
    reveal: State<Float>? = null,
    collapseBounds: Rect? = null,
    placement: LunarisBarPillPlacement? = null,
    content: @Composable () -> Unit,
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    Layout(
        content = content,
        modifier =
            Modifier.onGloballyPositioned {
                origin = it.positionInWindow()
                placement?.host = it
            },
    ) { measurables, constraints ->
        val windowWidth =
            cutoutSpec.windowWidthPx.takeIf { it > 0 }?.toFloat() ?: constraints.maxWidth.toFloat()
        val camera = cutoutSpec.cutoutBounds
        val margin = (if (camera != null) 4.dp else 12.dp).toPx()
        val padding = (5.dp * settings.miniScale).toPx()
        val gap = cutoutSpec.embeddedGapWidth.toPx()
        val offset = settings.offsetX.dp.toPx()
        val edge =
            lunarisBarChipLeft(
                alignment,
                windowWidth,
                0f,
                camera?.center?.x,
                gap,
                padding,
                offset,
                margin,
            )
        val availableWidth =
            when (alignment) {
                    LunarisBarAlignment.LEFT -> windowWidth - margin - edge
                    LunarisBarAlignment.RIGHT -> edge - margin
                    LunarisBarAlignment.CENTER -> windowWidth - 2f * margin
                }
                .roundToInt()
                .coerceIn(1, constraints.maxWidth.coerceAtLeast(1))
        val placeable =
            measurables.single().measure(constraints.copy(minWidth = 0, maxWidth = availableWidth))
        val left =
            lunarisBarChipLeft(
                alignment,
                windowWidth,
                placeable.width.toFloat(),
                camera?.center?.x,
                gap,
                padding,
                offset,
                margin,
            )
        layout(constraints.maxWidth, placeable.height) {
            val expandedLeft = (left - hostLeft).roundToInt().toFloat()
            val expandedTop = settings.offsetY.dp.roundToPx().toFloat()
            val expandedX = expandedLeft.roundToInt()
            val expandedY = expandedTop.roundToInt()
            if (reveal == null) {
                placeable.place(expandedX, expandedY)
                return@layout
            }
            val expanded =
                Rect(
                    expandedLeft,
                    expandedTop,
                    expandedLeft + placeable.width,
                    expandedTop + placeable.height,
                )
            placement?.bounds = expanded
            val restDiameter = minOf(placeable.height.toFloat(), gap.coerceAtLeast(1f))
            val collapsed =
                collapseBounds?.takeUnless { it.isEmpty }?.translate(Offset(-origin.x, -origin.y))
                    ?: Rect(
                        expanded.center.x - restDiameter / 2f,
                        expanded.center.y - restDiameter / 2f,
                        expanded.center.x + restDiameter / 2f,
                        expanded.center.y + restDiameter / 2f,
                    )
            val placeableWidth = placeable.width.coerceAtLeast(1)
            val placeableHeight = placeable.height.coerceAtLeast(1)
            placeable.placeWithLayer(expandedX, expandedY) {
                val r = reveal.value
                transformOrigin = TransformOrigin(0f, 0f)
                if (r >= 0.9999f) {
                    translationX = expandedLeft - expandedX
                    translationY = expandedTop - expandedY
                    scaleX = 1f
                    scaleY = 1f
                    alpha = 1f
                } else {
                    val frame = lerp(collapsed, expanded, r)
                    translationX = frame.left - expandedX
                    translationY = frame.top - expandedY
                    scaleX = frame.width / placeableWidth
                    scaleY = frame.height / placeableHeight
                    alpha = r
                }
            }
        }
    }
}

@Composable
private fun rememberLunarisBarMediaTransitionSquish(
    trigger: Int,
    settings: LunarisBarSettings,
): State<Float> {
    val squish = remember { Animatable(0f, visibilityThreshold = 0.005f) }
    var lastTrigger by remember { mutableIntStateOf(0) }
    val speed = settings.animationSpeed.coerceAtLeast(0.1f)
    LaunchedEffect(trigger, settings.isReducedMotion, speed, settings.bounce) {
        val shouldAnimate = trigger != 0 && trigger != lastTrigger
        lastTrigger = trigger
        if (!shouldAnimate || settings.isReducedMotion || !ValueAnimator.areAnimatorsEnabled()) {
            squish.snapTo(0f)
            return@LaunchedEffect
        }
        val rebound =
            when (settings.bounce) {
                0 -> 0f
                2 -> -0.5f
                else -> -1f / 3f
            }
        squish.animateTo(
            targetValue = 0f,
            animationSpec =
                keyframes {
                    durationMillis = (650 / speed).toInt()
                    0f at 0 using FastOutSlowInEasing
                    1f at (190 / speed).toInt() using FastOutSlowInEasing
                    rebound at (400 / speed).toInt() using FastOutSlowInEasing
                    0f at (650 / speed).toInt()
                },
        )
    }
    return squish.asState()
}
