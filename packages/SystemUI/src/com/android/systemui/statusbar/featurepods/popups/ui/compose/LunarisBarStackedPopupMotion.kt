/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.featurepods.popups.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipId
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipModel
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun LunarisBarStackedPopupMotion(
    chips: List<PopupChipModel.Shown>,
    anchorChipId: PopupChipId,
    isVisible: Boolean,
    chipBoundsInScreen: Rect?,
    topInsetPx: Int,
    onDismissRequest: () -> Unit,
    onHidden: () -> Unit,
    onReplyInputExpanded: (PopupChipId, Boolean) -> Unit,
) {
    val state = LocalLunarisBarState.current
    val settings = state.settings
    val original = state.useOriginalMotion
    val originalPopup = LocalLunarisBarOriginalPopupState.current
    val density = LocalDensity.current
    val view = LocalView.current
    val margin = with(density) { 12.dp.roundToPx() }
    val gap = with(density) { 8.dp.roundToPx() }
    val shadowPadDp = 12.dp
    val shadowPadPx = with(density) { shadowPadDp.roundToPx() }
    val fallback = with(density) { 32.dp.toPx() }
    val slideOffsetPx = with(density) { 26.dp.toPx() }
    val itemMaxHeight = LocalConfiguration.current.screenHeightDp.dp
    val screenLocation = remember(view) { IntArray(2) }
    var screenOffset by remember { mutableStateOf<Offset?>(null) }
    var stackHeightPx by remember { mutableIntStateOf(0) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    val progress = remember { Animatable(0f) }
    val alpha = remember { Animatable(0f) }
    val currentHidden by rememberUpdatedState(onHidden)
    val currentDismiss by rememberUpdatedState(onDismissRequest)
    val currentVisible by rememberUpdatedState(isVisible)

    val origin =
        chipBoundsInScreen?.translate(-(screenOffset ?: Offset.Zero))
            ?: Rect(
                rootSize.width / 2f - fallback,
                (topInsetPx - gap - fallback).coerceAtLeast(0f),
                rootSize.width / 2f + fallback,
                (topInsetPx - gap).toFloat(),
            )
    val targetTop =
        (if (settings.expandedMode == 0) origin.top
            else maxOf(origin.bottom + gap, topInsetPx.toFloat()))
            .coerceIn(0f, (rootSize.height - margin).coerceAtLeast(0).toFloat())
    val availableWidthPx = (rootSize.width - 2 * margin).coerceAtLeast(1)
    val cardWidthPx =
        if (settings.isFullWidth) availableWidthPx
        else minOf(availableWidthPx, with(density) { 360.dp.roundToPx() })
    val targetLeft =
        lunarisBarPopupLeft(
            origin.center.x,
            cardWidthPx.toFloat(),
            rootSize.width.toFloat(),
            margin.toFloat(),
        )
    val topPadPx = minOf(shadowPadPx, targetTop.roundToInt().coerceAtLeast(0))
    val visibleStackHeightPx = (stackHeightPx - topPadPx - shadowPadPx).coerceAtLeast(0)
    val ready = screenOffset != null && rootSize.width > 0 && visibleStackHeightPx > 0

    LaunchedEffect(
        ready,
        isVisible,
        settings.isReducedMotion,
        settings.animationSpeed,
        settings.bounce,
    ) {
        if (!ready) {
            if (!isVisible) currentHidden()
            return@LaunchedEffect
        }
        val target = if (isVisible) 1f else 0f
        if (settings.isReducedMotion) {
            progress.snapTo(target)
            alpha.snapTo(target)
        } else {
            val speed = settings.animationSpeed.coerceAtLeast(0.1f)
            val damping =
                when {
                    !isVisible || settings.bounce == 0 -> 1f
                    settings.bounce == 2 -> 0.74f
                    else -> 0.84f
                }
            val stiffness = (if (isVisible) 420f else 560f) * speed * speed
            val fadeMillis = ((if (isVisible) 180 else 140) / speed).roundToInt().coerceAtLeast(1)
            coroutineScope {
                launch {
                    progress.animateTo(
                        target,
                        spring(
                            dampingRatio = damping,
                            stiffness = stiffness,
                            visibilityThreshold = 0.002f,
                        ),
                    )
                }
                launch {
                    alpha.animateTo(
                        target,
                        tween(durationMillis = fadeMillis, easing = FastOutSlowInEasing),
                    )
                }
            }
        }
        if (!currentVisible) currentHidden()
    }

    val originalState = remember { derivedStateOf { progress.value.coerceIn(0f, 1f) } }
    val semanticsVisible by remember { derivedStateOf { alpha.value >= 0.5f } }
    SideEffect {
        if (original) {
            val previousReturn =
                if (originalPopup.chipId == anchorChipId && !originalPopup.visible)
                    originalPopup.returnProgress
                else 0f
            originalPopup.chipId = anchorChipId
            originalPopup.stacked = true
            originalPopup.visible = isVisible
            originalPopup.width = originalState
            originalPopup.height = originalState
            originalPopup.handoffFraction = 0.12f
            originalPopup.returnProgress =
                if (isVisible) 0f
                else
                    maxOf(
                        previousReturn,
                        lunarisBarOriginalReturnFraction(
                            originalState.value,
                            originalState.value,
                            0.12f,
                        ),
                    )
        }
    }
    DisposableEffect(originalPopup, originalState) {
        onDispose {
            if (originalPopup.width === originalState) {
                originalPopup.chipId = null
                originalPopup.stacked = false
                originalPopup.width = null
                originalPopup.height = null
                originalPopup.visible = false
                originalPopup.returnProgress = 0f
            }
        }
    }

    val stackFrame =
        Rect(
            targetLeft,
            targetTop,
            targetLeft + cardWidthPx,
            targetTop + visibleStackHeightPx,
        )
    val currentFrame by rememberUpdatedState(stackFrame)
    val compactShape =
        remember(settings.expandedShape, settings.cornerRadius) {
            lunarisBarCompactShape(settings)
        }
    val leftPadDp = with(density) { targetLeft.coerceAtLeast(0f).toDp() }
    val rightPadDp =
        with(density) {
            (rootSize.width - targetLeft - cardWidthPx).coerceAtLeast(0f).toDp()
        }
    val topPadDp = with(density) { topPadPx.toDp() }

    Layout(
        modifier =
            Modifier.fillMaxSize()
                .onGloballyPositioned {
                    view.getLocationOnScreen(screenLocation)
                    screenOffset = Offset(screenLocation[0].toFloat(), screenLocation[1].toFloat())
                    rootSize = it.size
                }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            for (change in event.changes) {
                                if (
                                    change.changedToDownIgnoreConsumed() &&
                                        !currentFrame.contains(change.position)
                                ) {
                                    change.consume()
                                    currentDismiss()
                                }
                                if (!currentVisible) change.consume()
                            }
                        }
                    }
                },
        content = {
            val scrollState = rememberScrollState()
            Column(
                modifier =
                    Modifier.fillMaxWidth()
                        .verticalScroll(scrollState)
                        .absolutePadding(
                            left = leftPadDp,
                            right = rightPadDp,
                            top = topPadDp,
                            bottom = shadowPadDp,
                        )
                        .then(
                            if (!semanticsVisible) Modifier.clearAndSetSemantics {} else Modifier
                        ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                chips.forEachIndexed { index, chip ->
                    key(chip.chipId) {
                        val itemProgress = remember {
                            Animatable(if (settings.isReducedMotion) 1f else 0f)
                        }
                        LaunchedEffect(
                            isVisible,
                            settings.isReducedMotion,
                            settings.animationSpeed,
                            settings.bounce,
                        ) {
                            if (settings.isReducedMotion) {
                                itemProgress.snapTo(if (isVisible) 1f else 0f)
                                return@LaunchedEffect
                            }
                            val speed = settings.animationSpeed.coerceAtLeast(0.1f)
                            if (isVisible) {
                                val stagger = ((index.coerceAtMost(5) * 32) / speed).roundToInt()
                                if (stagger > 0) delay(stagger.toLong())
                                val damping =
                                    when (settings.bounce) {
                                        0 -> 1f
                                        2 -> 0.72f
                                        else -> 0.82f
                                    }
                                itemProgress.animateTo(
                                    1f,
                                    spring(
                                        dampingRatio = damping,
                                        stiffness = 440f * speed * speed,
                                        visibilityThreshold = 0.002f,
                                    ),
                                )
                            } else {
                                itemProgress.animateTo(
                                    0f,
                                    tween(
                                        durationMillis = (150 / speed).roundToInt().coerceAtLeast(1),
                                        easing = FastOutSlowInEasing,
                                    ),
                                )
                            }
                        }
                        Box(
                            modifier =
                                Modifier.fillMaxWidth()
                                    .heightIn(max = itemMaxHeight)
                                    .graphicsLayer {
                                        val cardFraction =
                                            (itemProgress.value * progress.value)
                                                .coerceIn(0f, 1.15f)
                                        val cardAlpha =
                                            (itemProgress.value * alpha.value).coerceIn(0f, 1f)
                                        val cardScale = 0.90f + 0.10f * cardFraction
                                        this.alpha = cardAlpha
                                        scaleX = cardScale
                                        scaleY = cardScale
                                        translationY =
                                            (1f - cardFraction.coerceAtMost(1f)) * -slideOffsetPx
                                        transformOrigin = TransformOrigin(0.5f, 0f)
                                    }
                        ) {
                            LunarisBarContentTheme(chip.popupContent, chip.chipId) {
                                LunarisBarSurface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = compactShape,
                                ) {
                                    CompositionLocalProvider(
                                        LocalIslandPopupContentOnly provides true,
                                        LocalIslandPopupRevealMillis provides Float.POSITIVE_INFINITY,
                                    ) {
                                        LunarisBarCompactPopupContent(
                                            viewModel = chip,
                                            onDismiss = currentDismiss,
                                            onReplyInputExpanded = { expanded ->
                                                onReplyInputExpanded(chip.chipId, expanded)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val placeTop = (targetTop.roundToInt() - topPadPx).coerceAtLeast(0)
        val maxHeight = (constraints.maxHeight - placeTop).coerceAtLeast(1)
        val placeable =
            measurables[0].measure(
                Constraints(
                    minWidth = constraints.maxWidth,
                    maxWidth = constraints.maxWidth,
                    maxHeight = maxHeight,
                )
            )
        stackHeightPx = placeable.height
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (ready && alpha.value > 0f) {
                placeable.place(0, placeTop)
            }
        }
    }
}
