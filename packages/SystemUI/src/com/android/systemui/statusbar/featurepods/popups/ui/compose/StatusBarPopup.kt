/*
 * Copyright (C) 2024 The Android Open Source Project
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

import android.content.Context
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import com.android.systemui.res.R
import com.android.systemui.statusbar.featurepods.flashlight.ui.compose.FlashlightPopup
import com.android.systemui.statusbar.featurepods.info.ui.compose.InfoPopup
import com.android.systemui.statusbar.featurepods.media.ui.compose.LyricsCard
import com.android.systemui.statusbar.featurepods.media.ui.compose.MediaControlPopup
import com.android.systemui.statusbar.featurepods.media.ui.compose.RedesignedMediaPopup
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipId
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupContentModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.SystemEventKind
import com.android.systemui.statusbar.featurepods.popups.ui.model.canSwipeDismissExpanded
import com.android.systemui.statusbar.featurepods.popups.ui.model.isConnectPopup
import com.android.systemui.statusbar.featurepods.popups.ui.model.isNotificationPopup
import com.android.systemui.statusbar.featurepods.popups.ui.model.isWeatherAlertPopup
import kotlinx.coroutines.launch

/** Displays an island card that grows from, and returns to, the tapped capsule. */
@Composable
fun StatusBarPopup(
    viewModel: PopupChipModel.Shown,
    isVisible: Boolean,
    chipBoundsInScreen: Rect? = null,
    canPage: Boolean = false,
    pageDirection: Int = 1,
    onPage: (Int) -> Unit = {},
    onHidden: () -> Unit = {},
    chipIsCompanion: Boolean = false,
    stackedChips: List<PopupChipModel.Shown> = emptyList(),
    isMediaAvailable: Boolean = false,
    isInterrupted: Boolean = false,
    mainSlotBounds: () -> Rect? = { chipBoundsInScreen },
) {
    LunarisBarContentTheme(viewModel.popupContent, viewModel.chipId, isExpandedCard = true) {
        LunarisBarPopupWindow(
            viewModel,
            isVisible,
            chipBoundsInScreen,
            canPage,
            pageDirection,
            onPage,
            onHidden,
            chipIsCompanion,
            stackedChips,
            isMediaAvailable,
            isInterrupted,
            mainSlotBounds,
        )
    }
}

@Composable
private fun LunarisBarPopupWindow(
    viewModel: PopupChipModel.Shown,
    isVisible: Boolean,
    chipBoundsInScreen: Rect?,
    canPage: Boolean,
    pageDirection: Int,
    onPage: (Int) -> Unit,
    onHidden: () -> Unit,
    chipIsCompanion: Boolean,
    stackedChips: List<PopupChipModel.Shown>,
    isMediaAvailable: Boolean,
    isInterrupted: Boolean,
    mainSlotBounds: () -> Rect?,
) {
    val density = LocalDensity.current
    val settings = LocalLunarisBarState.current.settings
    val stacked = isLunarisBarStacked
    val notification = viewModel.popupContent.isNotificationPopup
    val weatherAlert = viewModel.popupContent.isWeatherAlertPopup
    val banner = notification || weatherAlert
    val unlock =
        (viewModel.popupContent as? PopupContentModel.SystemEvent)?.kind == SystemEventKind.Unlock
    val connect = viewModel.popupContent.isConnectPopup
    val passive = banner || connect
    val stackedMode = stacked && !passive && !unlock && stackedChips.isNotEmpty()
    var notificationReplyExpanded by remember(viewModel.chipId, stackedMode) { mutableStateOf(false) }
    var notificationStageExpanded by
        remember(viewModel.chipId, stackedMode) {
            mutableStateOf(false)
        }
    val currentPassive by rememberUpdatedState(passive)
    val currentChipId by rememberUpdatedState(viewModel.chipId)
    val currentOnExpandedChanged by rememberUpdatedState(viewModel.onNotificationPopupExpandedChanged)
    LaunchedEffect(isVisible, viewModel.chipId) {
        if (!isVisible && notificationStageExpanded) {
            notificationStageExpanded = false
            currentOnExpandedChanged(false)
        }
    }
    DisposableEffect(viewModel.chipId) {
        onDispose { currentOnExpandedChanged(false) }
    }
    val topInsetPx =
        with(density) {
            dimensionResource(R.dimen.status_bar_height).roundToPx() + 8.dp.roundToPx()
        }
    val currentHidePopup by rememberUpdatedState(viewModel.hidePopup)
    val detached =
        rememberLunarisBarPopupDetached(
            detachOnOpen =
                isMediaAvailable &&
                    !passive &&
                    viewModel.popupContent !is PopupContentModel.SystemEvent,
            isMediaShown = viewModel.chipId == PopupChipId.MediaControl,
        )
    val watchOutsideForNotification = notification && isVisible && !notificationReplyExpanded
    LunarisBarPopupHost(
        detached = detached,
        popupPositionProvider =
            remember {
                object : PopupPositionProvider {
                    override fun calculatePosition(
                        anchorBounds: IntRect,
                        windowSize: IntSize,
                        layoutDirection: LayoutDirection,
                        popupContentSize: IntSize,
                    ) = IntOffset.Zero
                }
            },
        windowFlags =
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                if (passive) {
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        (if (watchOutsideForNotification)
                            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        else 0) or
                        if (notificationReplyExpanded) 0
                        else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                } else {
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                        if (notificationReplyExpanded) 0
                        else WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                },
        dismissible = !passive || notificationReplyExpanded,
        dismissOnOutsideTouch = !passive || watchOutsideForNotification,
        onDismissRequest = { currentHidePopup() },
    ) {
        val popupView = LocalView.current
        DisposableEffect(popupView, passive) {
            val windowView = popupView.rootView
            val params = windowView.layoutParams as? WindowManager.LayoutParams
            val trustedOverlayFlag = WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY
            val originalTrustedOverlay = (params?.privateFlags ?: 0) and trustedOverlayFlag
            val manager =
                windowView.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            if (!detached && params != null && windowView.isAttachedToWindow) {
                params.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                params.setFitInsetsTypes(0)
                params.windowAnimations = 0
                if (passive) {
                    params.privateFlags = params.privateFlags or trustedOverlayFlag
                }
                manager.updateViewLayout(windowView, params)
            }
            val observer = popupView.viewTreeObserver
            val listener =
                ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
                    if (!hasFocus && !currentPassive) currentHidePopup()
                }
            observer.addOnWindowFocusChangeListener(listener)
            onDispose {
                if (observer.isAlive) observer.removeOnWindowFocusChangeListener(listener)
                if (!detached && passive && params != null && windowView.isAttachedToWindow) {
                    params.privateFlags =
                        (params.privateFlags and trustedOverlayFlag.inv()) or originalTrustedOverlay
                    manager.updateViewLayout(windowView, params)
                }
            }
        }
        if (connect) {
            val connectChip = remember { arrayOf(viewModel) }
            if (viewModel.autoPopupRequest != null) connectChip[0] = viewModel
            key(connectChip[0].autoPopupRequest) {
                LunarisBarConnectPopup(
                    content = connectChip[0].popupContent as PopupContentModel.SystemEvent,
                    isVisible = isVisible,
                    isInterrupted = isInterrupted,
                    mainSlotBounds = mainSlotBounds,
                    topInsetPx = topInsetPx,
                    onDismissRequest = { currentHidePopup() },
                    onHidden = onHidden,
                )
            }
            return@LunarisBarPopupHost
        }
        if (stackedMode) {
            LunarisBarStackedPopupMotion(
                chips = stackedChips,
                anchorChipId = viewModel.chipId,
                isVisible = isVisible,
                chipBoundsInScreen = chipBoundsInScreen,
                topInsetPx = topInsetPx,
                onDismissRequest = { currentHidePopup() },
                onHidden = onHidden,
                onReplyInputExpanded = { chipId, expanded ->
                    notificationReplyExpanded = expanded
                    stackedChips
                        .firstOrNull { it.chipId == chipId }
                        ?.onNotificationPopupReplyChanged
                        ?.invoke(expanded)
                },
            )
            return@LunarisBarPopupHost
        }
        val currentDismissNotification by rememberUpdatedState(viewModel.dismissNotification)
        val currentDismissChip by rememberUpdatedState(viewModel.dismiss)
        val swipeToDismiss = settings.isExpandedSwipeDismiss
        val canSwipeDismiss = !banner && swipeToDismiss && viewModel.canSwipeDismissExpanded
        val canSwipePage = !banner && !swipeToDismiss && canPage
        val dismissBanner: () -> Unit = {
            if (weatherAlert) {
                currentDismissChip()
            } else {
                currentHidePopup()
                currentDismissNotification?.invoke()
            }
        }
        LunarisBarPopupMotion(
            isVisible = isVisible,
            chipBoundsInScreen = chipBoundsInScreen,
            topInsetPx = topInsetPx,
            onDismissRequest = { currentHidePopup() },
            onHidden = onHidden,
            allowOutsideInteraction = banner,
            notificationChipId = viewModel.chipId.takeIf { banner },
            dismissibleChipId = viewModel.chipId.takeIf { canSwipeDismiss },
            chipId = viewModel.chipId,
            popupContent = viewModel.popupContent,
            compactOrigin = chipIsCompanion,
            notificationCompactStage = notification && !notificationStageExpanded,
            onNotificationSwipeDismiss = dismissBanner,
            onNotificationSwipeCollapse = if (notification) ({ currentHidePopup() }) else null,
            onCardSwipeDismiss = { currentDismissChip() },
            onNotificationTouchChanged = viewModel.onNotificationPopupTouchChanged,
            fastEnter = unlock,
            useRedesignedMediaBackground =
                !stacked &&
                    !LocalLunarisBarState.current.useMorphMotion &&
                    LocalLunarisBarState.current.alternativeMedia &&
                    (viewModel.popupContent as? PopupContentModel.Media)?.useRedesignedMedia ==
                        true,
            secondaryContent = {
                if (!stacked) {
                    val media = viewModel.popupContent as? PopupContentModel.Media
                    if (
                        media != null &&
                            (!media.model.lyrics.isNullOrBlank() ||
                                !media.model.syncedLyrics.isNullOrBlank())
                    ) {
                        LyricsCard(model = media.model, useRedesignedMedia = false)
                    }
                }
            },
        ) {
            val pagerScope = rememberCoroutineScope()
            val pageFollow = remember(viewModel.chipId) { Animatable(0f) }
            var pageAccumulator by remember(viewModel.chipId) { mutableFloatStateOf(0f) }
            var followJob by
                remember(viewModel.chipId) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
            val dismissLabel = stringResource(R.string.lunaris_bar_swipe_dismiss)
            val pageThresholdPx = with(density) { 56.dp.toPx() }
            val maxFollowPx = with(density) { 40.dp.toPx() }
            val currentOnPage by rememberUpdatedState(onPage)

            Box(modifier = Modifier.wrapContentSize()) {
                Box(
                    modifier =
                        Modifier.then(
                                if (canSwipePage) {
                                    Modifier.pointerInput(viewModel.chipId) {
                                        detectHorizontalDragGestures(
                                            onDragEnd = {
                                                val direction =
                                                    when {
                                                        pageAccumulator <= -pageThresholdPx -> 1
                                                        pageAccumulator >= pageThresholdPx -> -1
                                                        else -> 0
                                                    }
                                                pageAccumulator = 0f
                                                followJob?.cancel()
                                                followJob =
                                                    pagerScope.launch {
                                                        pageFollow.animateTo(
                                                            0f,
                                                            spring(
                                                                dampingRatio =
                                                                    Spring.DampingRatioNoBouncy,
                                                                stiffness = Spring.StiffnessMedium,
                                                            ),
                                                        )
                                                    }
                                                if (direction != 0) currentOnPage(direction)
                                            },
                                            onDragCancel = {
                                                pageAccumulator = 0f
                                                followJob?.cancel()
                                                followJob =
                                                    pagerScope.launch {
                                                        pageFollow.animateTo(
                                                            0f,
                                                            spring(
                                                                dampingRatio =
                                                                    Spring.DampingRatioMediumBouncy,
                                                                stiffness = Spring.StiffnessMedium,
                                                            ),
                                                        )
                                                    }
                                            },
                                            onHorizontalDrag = { change, dragAmount ->
                                                pageAccumulator += dragAmount
                                                val target =
                                                    (pageAccumulator * 0.5f).coerceIn(
                                                        -maxFollowPx,
                                                        maxFollowPx,
                                                    )
                                                followJob?.cancel()
                                                followJob =
                                                    pagerScope.launch { pageFollow.snapTo(target) }
                                                change.consume()
                                            },
                                        )
                                    }
                                } else {
                                    Modifier
                                }
                            )
                            .then(
                                if (banner)
                                    Modifier.semantics {
                                        stateDescription = dismissLabel
                                        dismiss {
                                            dismissBanner()
                                            true
                                        }
                                    }
                                else if (canSwipeDismiss)
                                    Modifier.semantics {
                                        stateDescription = dismissLabel
                                        dismiss {
                                            currentDismissChip()
                                            true
                                        }
                                    }
                                else Modifier
                            )
                            .graphicsLayer { translationX = pageFollow.value }
                ) {
                    AnimatedContent(
                        targetState = viewModel,
                        contentAlignment = Alignment.TopCenter,
                        contentKey = {
                            if (it.popupContent.isNotificationPopup) SystemEventKind.Notification
                            else it.chipId
                        },
                        transitionSpec = {
                            val dir = if (pageDirection >= 0) 1 else -1
                            (slideInHorizontally(
                                animationSpec =
                                    tween(
                                        if (settings.isReducedMotion) 0
                                        else (280 / settings.animationSpeed).toInt()
                                    )
                            ) { w ->
                                dir * w
                            } +
                                fadeIn(
                                    animationSpec =
                                        tween(
                                            if (settings.isReducedMotion) 0
                                            else (200 / settings.animationSpeed).toInt()
                                        )
                                )) togetherWith
                                (slideOutHorizontally(
                                    animationSpec =
                                        tween(
                                            if (settings.isReducedMotion) 0
                                            else (240 / settings.animationSpeed).toInt()
                                        )
                                ) { w ->
                                    -dir * w
                                } +
                                    fadeOut(
                                        animationSpec =
                                            tween(
                                                if (settings.isReducedMotion) 0
                                                else (140 / settings.animationSpeed).toInt()
                                            )
                                    )) using
                                null
                        },
                        label = "island_popup_pager",
                    ) { chip ->
                        key(chip.chipId) {
                            CompositionLocalProvider(
                                LocalLunarisBarMorphChipId provides chip.chipId
                            ) {
                                IslandPopupContent(
                                    viewModel = chip,
                                    notificationExpanded =
                                        chip.chipId == currentChipId && notificationStageExpanded,
                                    onNotificationExpandedChange = { expanded ->
                                        if (chip.chipId == currentChipId) {
                                            notificationStageExpanded = expanded
                                        }
                                        chip.onNotificationPopupExpandedChanged(expanded)
                                    },
                                    onReplyInputExpanded = { expanded ->
                                        if (chip.chipId == currentChipId)
                                            notificationReplyExpanded = expanded
                                        chip.onNotificationPopupReplyChanged(expanded)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Renders the per-feature card for [viewModel]; the swipe pager slides between these. */
@Composable
private fun IslandPopupContent(
    viewModel: PopupChipModel.Shown,
    notificationExpanded: Boolean = false,
    onNotificationExpandedChange: (Boolean) -> Unit = {},
    onReplyInputExpanded: (Boolean) -> Unit = {},
) {
    if (isLunarisBarStacked) {
        LunarisBarCompactPopupContent(
            viewModel = viewModel,
            onDismiss = viewModel.hidePopup,
            onReplyInputExpanded = onReplyInputExpanded,
            notificationExpanded = notificationExpanded,
            onNotificationExpandedChange = onNotificationExpandedChange,
        )
        return
    }
    when (val popupContent = viewModel.popupContent) {
        is PopupContentModel.Utility ->
            LunarisBarUtilityCard(popupContent.card, viewModel.hidePopup)
        is PopupContentModel.Media -> {
            val model = popupContent.model
            val seekBarStyle = popupContent.seekBarStyle
            if (LocalLunarisBarState.current.useMorphMotion) {
                LunarisBarCompactMediaPopup(
                    model = model,
                    seekBarStyle = seekBarStyle,
                    onDismiss = viewModel.hidePopup,
                    morph = true,
                )
            } else if (!LocalLunarisBarState.current.alternativeMedia) {
                LunarisBarMediaPopup(model = model, seekBarStyle = seekBarStyle)
            } else if (popupContent.useRedesignedMedia) {
                RedesignedMediaPopup(model = model, seekBarStyle = seekBarStyle)
            } else {
                MediaControlPopup(model = model, seekBarStyle = seekBarStyle)
            }
        }
        is PopupContentModel.ScreenRecord -> LunarisBarScreenRecordPopup(model = popupContent.model)
        is PopupContentModel.LiveScore -> LunarisBarLiveScorePopup(model = popupContent.model)
        is PopupContentModel.Flashlight -> {
            if (LocalLunarisBarState.current.alternativeFlashlight) {
                FlashlightPopup(
                    model = popupContent.model,
                    hapticsViewModelFactory = popupContent.hapticsViewModelFactory,
                    modifier =
                        if (LocalLunarisBarState.current.settings.isFullWidth)
                            Modifier.fillMaxWidth()
                        else Modifier,
                )
            } else {
                LunarisBarFlashlightPopup(model = popupContent.model)
            }
        }
        is PopupContentModel.Info -> InfoPopup(popupContent, onDismiss = viewModel.hidePopup)
        is PopupContentModel.Stopwatch -> LunarisBarStopwatchPopup(model = popupContent.model)
        is PopupContentModel.Alarm -> LunarisBarAlarmPopup(model = popupContent.model)
        is PopupContentModel.SystemEvent ->
            SystemEventPopup(
                model = popupContent,
                onDismiss = viewModel.hidePopup,
                onReplyInputExpanded = onReplyInputExpanded,
                notificationExpanded = notificationExpanded,
                onNotificationExpandedChange = onNotificationExpandedChange,
                onDismissNotification = {
                    viewModel.hidePopup()
                    viewModel.dismissNotification?.invoke()
                },
            )
        PopupContentModel.None -> LunarisBarPrivacyPopup(viewModel)
    }
}
