/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.featurepods.popups.ui.compose

import androidx.compose.animation.core.Animatable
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.android.internal.util.lunaris.LunarisBarSettings
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipId
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.canSwipeDismissExpanded
import com.android.systemui.statusbar.featurepods.popups.ui.model.isNotificationPopup
import com.android.systemui.statusbar.featurepods.popups.ui.model.isWeatherAlertPopup
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val STAGGER_MILLIS = 28
private const val MAX_STAGGERED_CARDS = 5
private const val SPRING_THRESHOLD = 0.0005f

@Stable
private class StackedCardMotion {
    private val width = LunarisBarOriginalSpring(0f)
    private val height = LunarisBarOriginalSpring(0f)
    private val content = Animatable(0f)
    val widthState = width.asState()
    val heightState = height.asState()

    var restPosition by mutableStateOf<Offset?>(null)
    var restSize by mutableStateOf(IntSize.Zero)

    val isResting: Boolean
        get() = width.value == 1f && height.value == 1f

    val contentAlpha: Float
        get() =
            content.value * ((minOf(width.value, height.value) - 0.48f) / 0.4f).coerceIn(0f, 1f)

    fun widthFrom(origin: Rect): Float =
        mix(origin.width, restSize.width.toFloat(), width.value).coerceAtLeast(1f)

    fun heightFrom(origin: Rect): Float =
        mix(origin.height, restSize.height.toFloat(), height.value).coerceAtLeast(1f)

    inline fun frameFrom(originInColumn: () -> Rect): Rect {
        val rest = restPosition ?: return Rect.Zero
        if (isResting) {
            return Rect(rest.x, rest.y, rest.x + restSize.width, rest.y + restSize.height)
        }
        val origin = originInColumn()
        val w = widthFrom(origin)
        val centerX =
            mix(origin.center.x, rest.x + restSize.width / 2f, width.value.coerceIn(0f, 1f))
        val top = mix(origin.top, rest.y, height.value.coerceIn(0f, 1f))
        return Rect(centerX - w / 2f, top, centerX + w / 2f, top + heightFrom(origin))
    }

    fun surfaceAlpha(lead: Boolean, isVisible: Boolean, handoffFraction: Float): Float =
        when {
            !lead -> (maxOf(width.value, height.value) / 0.16f).coerceIn(0f, 1f)
            isVisible -> 1f
            else ->
                1f - lunarisBarOriginalReturnFraction(width.value, height.value, handoffFraction)
        }

    suspend fun snapTo(target: Float) {
        width.snapTo(target)
        height.snapTo(target)
        content.snapTo(target)
    }

    suspend fun animateTo(isVisible: Boolean, lead: Boolean, settings: LunarisBarSettings) {
        val target = if (isVisible) 1f else 0f
        val haste = if (isVisible || lead) 1f else 1.4f
        coroutineScope {
            launch {
                width.animateTo(
                    target,
                    lunarisBarOriginalSpring(
                        settings,
                        (if (isVisible) 400f else 530f) * haste,
                        if (isVisible) 0.78f else 0.86f,
                        SPRING_THRESHOLD,
                    ),
                )
            }
            launch {
                height.animateTo(
                    target,
                    lunarisBarOriginalSpring(
                        settings,
                        (if (isVisible) 340f else 480f) * haste,
                        if (isVisible) 0.82f else 0.88f,
                        SPRING_THRESHOLD,
                    ),
                )
            }
            launch {
                content.animateTo(
                    target,
                    tween(
                        ((if (isVisible) 170 else 100) / settings.animationSpeed).roundToInt(),
                        delayMillis =
                            if (isVisible) (70 / settings.animationSpeed).roundToInt() else 0,
                    ),
                )
            }
        }
    }

    private fun mix(start: Float, end: Float, fraction: Float): Float =
        start + (end - start) * fraction
}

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
    val shadowPadDp = if (settings.isExpandedDepth) LunarisBarDepthExtent else 12.dp
    val shadowPadPx = with(density) { shadowPadDp.roundToPx() }
    val fallback = with(density) { 32.dp.toPx() }
    val itemMaxHeight = LocalConfiguration.current.screenHeightDp.dp
    val screenLocation = remember(view) { IntArray(2) }
    var screenOffset by remember { mutableStateOf<Offset?>(null) }
    var stackHeightPx by remember { mutableIntStateOf(0) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var columnPosition by remember { mutableStateOf(Offset.Zero) }
    var settled by remember { mutableStateOf(false) }
    val motions = remember { HashMap<PopupChipId, StackedCardMotion>() }
    val cards = chips.map { motions.getOrPut(it.chipId) { StackedCardMotion() } }
    val swipes =
        chips.map { chip ->
            val isNotification = chip.popupContent.isNotificationPopup
            val canDismiss =
                (settings.isExpandedSwipeDismiss || chip.popupContent.isWeatherAlertPopup) &&
                    (chip.canSwipeDismissExpanded ||
                        (isNotification && chip.dismissNotification != null))
            key(chip.chipId) {
                rememberExpandedCardSwipeDismiss(
                    chipId = chip.chipId.takeIf { canDismiss },
                    visible = isVisible,
                    onDismiss = {
                        if (isNotification) chip.dismissNotification?.invoke()
                        else chip.dismiss()
                    },
                )
            }
        }
    val lead = cards.first()
    val leadSwipe = swipes.firstOrNull()
    val currentSwipes by rememberUpdatedState(swipes)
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
    val scrollState = rememberScrollState()
    val overflows = scrollState.maxValue in 1 until Int.MAX_VALUE
    val stackInsetPx = if (overflows) margin else shadowPadPx
    val targetTopPx = targetTop.roundToInt()
    val topPadPx = if (settled) minOf(stackInsetPx, targetTopPx) else targetTopPx
    val ready = screenOffset != null && rootSize.width > 0 && stackHeightPx > 0
    val handoffFraction =
        (with(density) { 3.dp.toPx() } / abs(cardWidthPx - origin.width).coerceAtLeast(1f))
            .coerceIn(0.005f, 0.12f)
    val currentOrigin by rememberUpdatedState(origin)
    val originInColumn = remember { { currentOrigin.translate(-columnPosition) } }

    LaunchedEffect(
        lead,
        ready,
        isVisible,
        settings.isReducedMotion,
        settings.animationSpeed,
        settings.bounce,
        leadSwipe?.isDismissed,
    ) {
        if (leadSwipe?.isActive == true) {
            if (!isVisible && leadSwipe.isDismissed) currentHidden()
            return@LaunchedEffect
        }
        if (!ready) {
            if (!isVisible) currentHidden()
            return@LaunchedEffect
        }
        if (settings.isReducedMotion) {
            lead.snapTo(if (isVisible) 1f else 0f)
        } else {
            settled = false
            lead.animateTo(isVisible, lead = true, settings)
        }
        if (currentVisible) settled = true else currentHidden()
    }

    val semanticsVisible by remember(lead) { derivedStateOf { lead.contentAlpha >= 0.5f } }
    SideEffect {
        motions.keys.retainAll { id -> chips.any { it.chipId == id } }
        if (original) {
            originalPopup.chipId = anchorChipId
            originalPopup.stacked = true
            originalPopup.visible = isVisible
            originalPopup.width = lead.widthState
            originalPopup.height = lead.heightState
            originalPopup.handoffFraction = handoffFraction
            originalPopup.returnProgress = 0f
        }
    }
    DisposableEffect(originalPopup, lead) {
        onDispose {
            if (originalPopup.width === lead.widthState) {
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
            targetTop + stackHeightPx,
        )
    val currentFrame by rememberUpdatedState(stackFrame)
    val leftPadDp = with(density) { targetLeft.coerceAtLeast(0f).toDp() }
    val rightPadDp =
        with(density) {
            (rootSize.width - targetLeft - cardWidthPx).coerceAtLeast(0f).toDp()
        }
    val topPadDp = with(density) { topPadPx.toDp() }
    var depth: Modifier = Modifier
    chips.forEachIndexed { index, chip ->
        val card = cards[index]
        val cardSwipe = swipes[index]
        depth =
            depth.lunarisBarDepth(
                radius = lunarisBarExpandedRadiusDp(settings, chip.popupContent, chip.chipId),
                alpha = {
                    card.surfaceAlpha(index == 0, isVisible, handoffFraction) *
                        card.heightState.value *
                        (cardSwipe?.alpha ?: 1f)
                },
            ) {
                card.frameFrom(originInColumn).applyCardSwipe(cardSwipe)
            }
    }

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
                                if (currentSwipes.any { it?.isActive == true }) {
                                    change.consume()
                                    continue
                                }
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
                        .onGloballyPositioned { columnPosition = it.positionInRoot() }
                        .then(depth)
                        .then(
                            if (!semanticsVisible) Modifier.clearAndSetSemantics {} else Modifier
                        ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                chips.forEachIndexed { index, chip ->
                    key(chip.chipId) {
                        val card = cards[index]
                        val cardSwipe = swipes[index]
                        if (index > 0) {
                            LaunchedEffect(
                                card,
                                ready,
                                isVisible,
                                settings.isReducedMotion,
                                settings.animationSpeed,
                                settings.bounce,
                            ) {
                                if (!ready) return@LaunchedEffect
                                if (settings.isReducedMotion) {
                                    card.snapTo(if (isVisible) 1f else 0f)
                                    return@LaunchedEffect
                                }
                                if (isVisible) {
                                    val stagger =
                                        index.coerceAtMost(MAX_STAGGERED_CARDS) * STAGGER_MILLIS
                                    delay((stagger / settings.animationSpeed).toLong())
                                }
                                card.animateTo(isVisible, lead = false, settings)
                            }
                        }
                        val shape =
                            remember(
                                settings.isCustomRadius,
                                settings.expandedShape,
                                settings.cornerRadius,
                                chip.popupContent,
                                chip.chipId,
                            ) {
                                lunarisBarExpandedShape(settings, chip.popupContent, chip.chipId)
                            }
                        LunarisBarContentTheme(
                            chip.popupContent,
                            chip.chipId,
                            isExpandedCard = true,
                        ) {
                            StackedCard(
                                motion = card,
                                originInColumn = originInColumn,
                                surfaceAlpha = {
                                    card.surfaceAlpha(index == 0, isVisible, handoffFraction)
                                },
                                shape = shape,
                                cardSwipe = cardSwipe,
                                isVisible = isVisible,
                                exitWidth = rootSize.width.toFloat(),
                                modifier =
                                    Modifier.zIndex(-index.toFloat())
                                        .fillMaxWidth()
                                        .heightIn(max = itemMaxHeight),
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
        },
    ) { measurables, constraints ->
        val placeTop = targetTopPx - topPadPx
        val maxHeight = (constraints.maxHeight - placeTop).coerceAtLeast(1)
        val placeable =
            measurables[0].measure(
                Constraints(
                    minWidth = constraints.maxWidth,
                    maxWidth = constraints.maxWidth,
                    maxHeight = maxHeight,
                )
            )
        stackHeightPx = (placeable.height - topPadPx - stackInsetPx).coerceAtLeast(0)
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (ready && (!settings.isReducedMotion || lead.heightState.value > 0f)) {
                placeable.place(0, placeTop)
            }
        }
    }
}

@Composable
private fun StackedCard(
    motion: StackedCardMotion,
    originInColumn: () -> Rect,
    surfaceAlpha: () -> Float,
    shape: Shape,
    cardSwipe: ExpandedCardSwipeDismiss?,
    isVisible: Boolean,
    exitWidth: Float,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val contentColor = LocalLunarisBarColors.current.content
    val settings = LocalLunarisBarState.current.settings
    val localBounds = Rect(0f, 0f, motion.restSize.width.toFloat(), motion.restSize.height.toFloat())
    Layout(
        modifier =
            modifier
                .onGloballyPositioned { motion.restPosition = it.positionInParent() }
                .expandedCardSwipeDismiss(
                    cardSwipe,
                    isVisible && motion.isResting,
                    localBounds,
                    exitWidth,
                ),
        content = {
            LunarisBarSurface(
                shape = shape,
                blurAlpha = if (settings.isCapsuleBlur) cardSwipe?.alpha ?: 1f else 1f,
            ) {}
            Box(propagateMinConstraints = true) {
                CompositionLocalProvider(
                    LocalContentColor provides contentColor,
                    LocalIslandPopupContentOnly provides true,
                    LocalIslandPopupRevealMillis provides Float.POSITIVE_INFINITY,
                    content = content,
                )
            }
        },
    ) { measurables, constraints ->
        val card = measurables[1].measure(constraints)
        motion.restSize = IntSize(card.width, card.height)
        val surface =
            measurables[0].measure(
                if (motion.isResting) Constraints.fixed(card.width, card.height)
                else {
                    val origin = originInColumn()
                    Constraints.fixed(
                        motion.widthFrom(origin).roundToInt().coerceAtLeast(1),
                        motion.heightFrom(origin).roundToInt().coerceAtLeast(1),
                    )
                }
            )
        layout(card.width, card.height) {
            surface.placeWithLayer(0, 0) {
                val swipeAlpha = cardSwipe?.alpha ?: 1f
                if (motion.isResting) {
                    val swipeScale = cardSwipe?.scale ?: 1f
                    transformOrigin = TransformOrigin.Center
                    translationX = cardSwipe?.translationX ?: 0f
                    scaleX = swipeScale
                    scaleY = swipeScale
                    alpha = surfaceAlpha() * swipeAlpha
                    return@placeWithLayer
                }
                val rest = motion.restPosition
                val frame = motion.frameFrom(originInColumn).applyCardSwipe(cardSwipe)
                alpha = if (rest == null) 0f else surfaceAlpha() * swipeAlpha
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = frame.left - (rest?.x ?: 0f)
                translationY = frame.top - (rest?.y ?: 0f)
                scaleX = frame.width / surface.width.coerceAtLeast(1)
                scaleY = frame.height / surface.height.coerceAtLeast(1)
            }
            card.placeWithLayer(0, 0) {
                val swipeAlpha = cardSwipe?.alpha ?: 1f
                alpha = motion.contentAlpha * swipeAlpha
                if (alpha == 0f) return@placeWithLayer
                clip = true
                if (motion.isResting) {
                    val swipeScale = cardSwipe?.scale ?: 1f
                    transformOrigin = TransformOrigin.Center
                    translationX = cardSwipe?.translationX ?: 0f
                    scaleX = swipeScale
                    scaleY = swipeScale
                    this.shape = shape
                    return@placeWithLayer
                }
                val rest = motion.restPosition
                val frame = motion.frameFrom(originInColumn).applyCardSwipe(cardSwipe)
                if (rest == null) alpha = 0f
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = frame.left - (rest?.x ?: 0f)
                translationY = frame.top - (rest?.y ?: 0f)
                scaleX = frame.width / card.width.coerceAtLeast(1)
                scaleY = frame.height / card.height.coerceAtLeast(1)
                this.shape = lunarisBarScaledShape(shape, frame.width, frame.height)
            }
        }
    }
}
