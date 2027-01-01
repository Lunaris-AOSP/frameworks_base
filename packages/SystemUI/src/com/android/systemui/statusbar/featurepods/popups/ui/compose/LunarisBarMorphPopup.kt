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

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipId
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupContentModel
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun LunarisBarMorphPopup(
    isVisible: Boolean,
    chipBoundsInScreen: Rect?,
    topInsetPx: Int,
    onDismissRequest: () -> Unit,
    onHidden: () -> Unit,
    fastEnter: Boolean,
    popupContent: PopupContentModel?,
    chipId: PopupChipId,
    compactOrigin: Boolean,
    cardSwipe: ExpandedCardSwipeDismiss? = null,
    secondaryContent: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val settings = LocalLunarisBarState.current.settings
    val colors = LocalLunarisBarColors.current
    val morph = LocalLunarisBarMorphState.current
    val density = LocalDensity.current
    val view = LocalView.current
    val scene = remember(morph) { LunarisBarMorphScene(morph) }
    val screenLocation = remember(view) { IntArray(2) }
    val margin = with(density) { 12.dp.roundToPx() }
    val gap = with(density) { 8.dp.roundToPx() }
    val fallback = with(density) { 32.dp.toPx() }
    val blurRadius = with(density) { 12.dp.toPx() }
    val reveal = remember { Animatable(0f) }
    var opened by remember { mutableStateOf(false) }
    var secondarySize by remember { mutableStateOf(IntSize.Zero) }
    val currentHidden by rememberUpdatedState(onHidden)
    val currentDismiss by rememberUpdatedState(onDismissRequest)
    val visible by rememberUpdatedState(isVisible)
    val currentChipId by rememberUpdatedState(chipId)
    val contentShown by remember { derivedStateOf { reveal.value >= 0.5f } }

    val rootSize = scene.rootSize
    val cardSize = scene.cardSize
    val screenOffset = scene.screenOffset ?: Offset.Zero
    val origin =
        chipBoundsInScreen?.takeUnless { it.isEmpty }?.translate(-screenOffset)
            ?: Rect(
                rootSize.width / 2f - fallback,
                (topInsetPx - gap - fallback).coerceAtLeast(0f),
                rootSize.width / 2f + fallback,
                (topInsetPx - gap).toFloat(),
            )
    val targetTop = origin.top.roundToInt().coerceAtLeast(0)
    val destination =
        Rect(
            Offset(
                lunarisBarPopupLeft(
                        origin.center.x,
                        cardSize.width.toFloat(),
                        rootSize.width.toFloat(),
                        margin.toFloat(),
                    )
                    .roundToInt()
                    .toFloat(),
                targetTop.toFloat(),
            ),
            Size(cardSize.width.toFloat(), cardSize.height.toFloat()),
        )
    val ready =
        scene.screenOffset != null &&
            rootSize.width > 0 &&
            cardSize.width > 0 &&
            cardSize.height > 0
    val targetRadiusDp = lunarisBarExpandedRadiusDp(settings, popupContent, chipId)
    val pillRadiusDp = if (compactOrigin) 100.dp else settings.cornerRadius.dp
    val shape =
        with(density) {
            LunarisBarMorphShape(
                originHeight = origin.height,
                targetHeight = destination.height,
                originRadius = minOf(pillRadiusDp.toPx(), origin.height / 2f),
                targetRadius = targetRadiusDp.toPx(),
                originRoundness = if (compactOrigin) 1f else 0f,
                targetRoundness =
                    if (settings.isCustomRadius && settings.expandedShape == 2) 0f else 1f,
            )
        }
    val currentShape by rememberUpdatedState(shape)
    val currentOrigin by rememberUpdatedState(origin)
    val currentDestination by rememberUpdatedState(destination)
    SideEffect { scene.origin = origin }

    LaunchedEffect(
        ready,
        isVisible,
        fastEnter,
        settings.animationSpeed,
        settings.bounce,
        cardSwipe?.isDismissed,
    ) {
        if (cardSwipe?.isActive == true) {
            if (!isVisible && cardSwipe.isDismissed) {
                morph.coveredChipId = null
                currentHidden()
            }
            return@LaunchedEffect
        }
        if (!ready) {
            if (!isVisible) currentHidden()
            return@LaunchedEffect
        }
        val geometry =
            scene.geometry ?: LunarisBarMorphGeometry(currentOrigin).also { scene.geometry = it }
        if (!isVisible) opened = false
        if (!opened) scene.travelling = true
        fun spec(stiffness: Float, damping: Float) =
            when {
                !isVisible -> lunarisBarOriginalSpring(settings, 560f, 1f, 0.5f)
                fastEnter -> lunarisBarOriginalSpring(settings, 900f, 1f, 0.5f)
                else -> lunarisBarOriginalSpring(settings, stiffness, damping, 0.5f)
            }
        suspend fun animateTo(target: () -> Rect) {
            coroutineScope {
                launch { geometry.width.animateTo({ target().width }, spec(330f, 0.72f)) }
                launch { geometry.height.animateTo({ target().height }, spec(280f, 0.78f)) }
                launch { geometry.centerX.animateTo({ target().center.x }, spec(330f, 0.72f)) }
                launch { geometry.top.animateTo({ target().top }, spec(400f, 1f)) }
            }
        }
        if (isVisible) {
            animateTo { currentDestination }
            opened = true
            scene.travelling = false
            snapshotFlow { currentDestination }.collect { animateTo { currentDestination } }
        } else {
            animateTo { currentOrigin }
            morph.coveredChipId = null
            withFrameNanos {}
            withFrameNanos {}
            if (!visible) currentHidden()
        }
    }

    LaunchedEffect(ready, isVisible, fastEnter, cardSwipe?.isDismissed) {
        if (cardSwipe?.isActive == true) return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        fun duration(value: Int) = (value / settings.animationSpeed).roundToInt()
        if (isVisible) {
            reveal.animateTo(
                1f,
                tween(
                    duration(if (fastEnter) 120 else 240),
                    delayMillis = if (fastEnter || reveal.value > 0f) 0 else duration(90),
                    easing = LinearOutSlowInEasing,
                ),
            )
        } else {
            reveal.animateTo(0f, tween(duration(110), easing = FastOutSlowInEasing))
        }
    }

    val started = scene.geometry != null
    LaunchedEffect(started, isVisible, chipId) {
        morph.expandedChipId = chipId.takeIf { started && isVisible }
        if (!started || !isVisible) return@LaunchedEffect
        if (morph.coveredChipId == null) {
            withFrameNanos {}
            withFrameNanos {}
        }
        morph.coveredChipId = chipId
    }
    LaunchedEffect(scene) {
        snapshotFlow {
                val offset = scene.screenOffset
                if (offset == null || scene.geometry == null) null
                else (if (visible) currentDestination else scene.frame).translate(offset)
            }
            .collect { morph.cardBounds = it }
    }
    DisposableEffect(morph) {
        onDispose {
            morph.cardBounds = null
            morph.coveredChipId = null
            morph.expandedChipId = null
        }
    }

    fun surfaceAlpha(): Float =
        when {
            scene.geometry == null -> 0f
            morph.statusBarVisible && morph.hasSolidPill(currentChipId) -> 1f
            else -> lunarisBarMorphEase(scene.heightFraction / 0.35f)
        }

    fun secondaryBounds(): Rect {
        if (secondarySize.height <= 0) return Rect.Zero
        val frame = scene.frame
        val left =
            lunarisBarPopupLeft(
                frame.center.x,
                secondarySize.width.toFloat(),
                scene.rootSize.width.toFloat(),
                margin.toFloat(),
            )
        return Rect(
            Offset(left, frame.bottom + gap),
            Size(secondarySize.width.toFloat(), secondarySize.height.toFloat()),
        )
    }

    Layout(
        modifier =
            Modifier.fillMaxSize()
                .lunarisBarDepth(
                    radius = targetRadiusDp,
                    alpha = { surfaceAlpha() * scene.heightFraction * (cardSwipe?.alpha ?: 1f) },
                ) {
                    scene.frame.applyCardSwipe(cardSwipe)
                }
                .onGloballyPositioned {
                    view.getLocationOnScreen(screenLocation)
                    scene.screenOffset =
                        Offset(screenLocation[0].toFloat(), screenLocation[1].toFloat())
                    scene.rootSize = it.size
                }
                .pointerInput(scene, cardSwipe) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            for (change in event.changes) {
                                if (cardSwipe?.isActive == true) {
                                    change.consume()
                                    continue
                                }
                                if (
                                    change.changedToDownIgnoreConsumed() &&
                                        !scene.frame.contains(change.position) &&
                                        !secondaryBounds().contains(change.position)
                                ) {
                                    change.consume()
                                    currentDismiss()
                                }
                                if (!visible || reveal.value < 0.5f) change.consume()
                            }
                        }
                    }
                }
                .expandedCardSwipeDismiss(
                    cardSwipe,
                    isVisible && opened,
                    scene.frame,
                    scene.rootSize.width.toFloat(),
                ),
        content = {
            LunarisBarSurface(
                shape = shape,
                blurAlpha = if (settings.isCapsuleBlur) cardSwipe?.alpha ?: 1f else 1f,
            ) {
                Box(
                    Modifier.matchParentSize().drawBehind {
                        val pill = 1f - lunarisBarMorphEase(scene.widthFraction / 0.6f)
                        if (pill > 0f) drawRect(colors.miniSurface, alpha = pill)
                    }
                )
            }
            Box(if (contentShown) Modifier else Modifier.clearAndSetSemantics {}) {
                Box(
                    Modifier.graphicsLayer {
                        val progress = reveal.value
                        val radius = blurRadius * (1f - progress)
                        alpha = progress.coerceAtLeast(0.001f)
                        renderEffect =
                            if (progress <= 0f || radius < 0.5f) null
                            else BlurEffect(radius, radius, TileMode.Decal)
                    }
                ) {
                    Box(Modifier.onPlaced { scene.cardCoordinates = it }) {
                        CompositionLocalProvider(
                            LocalIslandPopupContentOnly provides true,
                            LocalIslandPopupRevealMillis provides Float.POSITIVE_INFINITY,
                            LocalLunarisBarMorphScene provides scene,
                        ) {
                            content()
                        }
                    }
                }
            }
            Box(if (contentShown) Modifier else Modifier.clearAndSetSemantics {}) {
                CompositionLocalProvider(
                    LocalIslandPopupContentOnly provides false,
                    LocalIslandPopupRevealMillis provides Float.POSITIVE_INFINITY,
                ) {
                    secondaryContent()
                }
            }
            Spacer(
                Modifier.drawBehind {
                    if (!scene.travelling) return@drawBehind
                    for (slot in LunarisBarMorphSlot.entries) {
                        val target = scene.target(currentChipId, slot) ?: continue
                        val placement = scene.placement(currentChipId, slot) ?: continue
                        val bounds = target.bounds
                        if (bounds.isEmpty || target.layer.size == IntSize.Zero) continue
                        val pivot = Offset(bounds.width / 2f, bounds.height / 2f)
                        target.layer.alpha = placement.cardAlpha
                        withTransform({
                            translate(placement.center.x - pivot.x, placement.center.y - pivot.y)
                            rotate(placement.cardRotation, pivot)
                            scale(
                                placement.size.width / bounds.width,
                                placement.size.height / bounds.height,
                                pivot,
                            )
                        }) {
                            drawLayer(target.layer)
                        }
                    }
                }
            )
            if (scene.travelling) {
                for (slot in LunarisBarMorphSlot.entries) {
                    val overlay = morph.source(chipId, slot)?.overlay ?: continue
                    Box(Modifier.layoutId(slot).clearAndSetSemantics {}) { overlay() }
                }
            }
        },
    ) { measurables, constraints ->
        val maxWidth =
            (constraints.maxWidth - 2 * margin).coerceAtLeast(1).let { available ->
                if (settings.isFullWidth) available else minOf(available, 360.dp.roundToPx())
            }
        val maxHeight = (constraints.maxHeight - targetTop - margin).coerceAtLeast(1)
        val card =
            measurables[1].measure(
                Constraints(
                    minWidth = if (settings.isFullWidth) maxWidth else 0,
                    maxWidth = maxWidth,
                    maxHeight = maxHeight,
                )
            )
        scene.cardSize = IntSize(card.width, card.height)
        val secondary =
            measurables[2].measure(
                Constraints(
                    maxWidth = maxWidth,
                    maxHeight = (maxHeight - card.height - gap).coerceAtLeast(0),
                )
            )
        secondarySize = IntSize(secondary.width, secondary.height)
        val frame = scene.frame
        val surface =
            measurables[0].measure(
                Constraints.fixed(
                    frame.width.roundToInt().coerceAtLeast(1),
                    frame.height.roundToInt().coerceAtLeast(1),
                )
            )
        val items =
            measurables[3].measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
        val pillItems =
            measurables.drop(4).map {
                it.layoutId as LunarisBarMorphSlot to it.measure(Constraints())
            }
        layout(constraints.maxWidth, constraints.maxHeight) {
            surface.placeWithLayer(0, 0) {
                val current = scene.frame.applyCardSwipe(cardSwipe)
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = current.left
                translationY = current.top
                scaleX = current.width / surface.width.coerceAtLeast(1)
                scaleY = current.height / surface.height.coerceAtLeast(1)
                alpha = surfaceAlpha() * (cardSwipe?.alpha ?: 1f)
            }
            card.placeWithLayer(0, 0) {
                val current = scene.frame
                val visual = current.applyCardSwipe(cardSwipe)
                val scale = scene.contentScale.coerceAtLeast(0.01f)
                val swipeScale = cardSwipe?.scale ?: 1f
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = visual.left
                translationY = visual.top
                scaleX = scale * swipeScale
                scaleY = scale * swipeScale
                alpha = surfaceAlpha().coerceAtLeast(0.001f) * (cardSwipe?.alpha ?: 1f)
                this.shape = LunarisBarMorphClip(currentShape, current.size, scale)
                clip = true
            }
            secondary.placeWithLayer(0, 0) {
                val current = secondaryBounds()
                val swipeScale = cardSwipe?.scale ?: 1f
                transformOrigin = TransformOrigin.Center
                translationX = current.left.roundToInt().toFloat() + (cardSwipe?.translationX ?: 0f)
                translationY = current.top.roundToInt().toFloat()
                scaleX = swipeScale
                scaleY = swipeScale
                alpha = (if (scene.geometry == null) 0f else reveal.value) * (cardSwipe?.alpha ?: 1f)
            }
            for ((slot, item) in pillItems) {
                item.placeWithLayer(0, 0) {
                    val placement = scene.placement(currentChipId, slot)
                    if (placement == null || item.height == 0) {
                        alpha = 0f
                    } else {
                        val contentScale = morph.source(currentChipId, slot)?.contentScale ?: 1f
                        val scale = placement.size.height / (item.height * contentScale)
                        translationX = placement.center.x - item.width / 2f
                        translationY = placement.center.y - item.height / 2f
                        scaleX = scale
                        scaleY = scale
                        rotationZ = placement.pillRotation
                        alpha = placement.pillAlpha * surfaceAlpha()
                    }
                }
            }
            items.placeWithLayer(0, 0) { alpha = surfaceAlpha() }
        }
    }
}

private data class LunarisBarMorphShape(
    private val originHeight: Float,
    private val targetHeight: Float,
    private val originRadius: Float,
    private val targetRadius: Float,
    private val originRoundness: Float,
    private val targetRoundness: Float,
) : LunarisBarGlassShape {
    private fun fraction(size: Size): Float {
        val distance = targetHeight - originHeight
        return if (abs(distance) < 1f) 1f
        else ((size.height - originHeight) / distance).coerceIn(0f, 1f)
    }

    private fun radius(size: Size, fraction: Float): Float =
        (originRadius + (targetRadius - originRadius) * fraction)
            .coerceIn(0f, size.minDimension / 2f)

    private fun roundness(fraction: Float): Float =
        originRoundness + (targetRoundness - originRoundness) * (fraction * 4f).coerceAtMost(1f)

    override fun glassRadius(size: Size, density: Density): Float {
        val fraction = fraction(size)
        return lunarisBarGlassRadius(radius(size, fraction), roundness(fraction))
    }

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val fraction = fraction(size)
        val radius = radius(size, fraction)
        val roundness = roundness(fraction)
        if (roundness >= 0.999f) {
            return Outline.Rounded(
                RoundRect(0f, 0f, size.width, size.height, CornerRadius(radius))
            )
        }
        return LunarisBarOriginalShape(with(density) { radius.toDp() }, roundness)
            .createOutline(size, layoutDirection, density)
    }
}

private data class LunarisBarMorphClip(
    private val shape: Shape,
    private val frame: Size,
    private val scale: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path =
            when (val outline = shape.createOutline(frame, layoutDirection, density)) {
                is Outline.Rounded -> {
                    val radius = outline.roundRect.topLeftCornerRadius.x / scale
                    return Outline.Rounded(
                        RoundRect(
                            0f,
                            0f,
                            frame.width / scale,
                            frame.height / scale,
                            CornerRadius(radius),
                        )
                    )
                }
                is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
                is Outline.Generic -> Path().apply { addPath(outline.path) }
            }
        path.transform(Matrix().apply { scale(1f / scale, 1f / scale) })
        return Outline.Generic(path)
    }
}
