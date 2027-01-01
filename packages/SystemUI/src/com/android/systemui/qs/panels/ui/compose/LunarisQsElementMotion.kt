/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.ui.graphics.ContainerState
import com.android.compose.ui.graphics.container
import com.android.compose.ui.graphics.drawInContainer
import com.android.systemui.qs.LunarisQsMotion

internal class LunarisQsElementMotion(
    val expansion: () -> Float,
    val swipeProgress: () -> Float,
    val swipeFromQs: () -> Boolean,
    val panelWidth: () -> Float,
    val controlRows: Int,
    val tileRows: Int,
    val miuiAnimation: MiuiQsPanelMotion? = null,
    val onePlusAnimation: OnePlusQsPanelMotion? = null,
    val onePlusOverScroll: OnePlusQsOverScrollState? = null,
    val swipeOverscroll: () -> Float = { 0f },
    val swipeMidLag: () -> Float = { 0f },
    val swipeTailLag: () -> Float = { 0f },
) {
    private val totalMotionRows: Int
        get() = (controlRows + tileRows).coerceAtLeast(1)

    fun panelRowStretch(row: Int): Float =
        LunarisQsMotion.panelJellyStretch(
            swipeMidLag(), swipeTailLag(), swipeOverscroll(),
            LunarisQsMotion.panelTileSwipeDepth(row, totalMotionRows),
        )

    fun panelRowTranslation(row: Int): Float {
        val midLag = swipeMidLag()
        val tailLag = swipeTailLag()
        val overscroll = swipeOverscroll()
        if (midLag == 0f && tailLag == 0f && overscroll == 0f) return 0f
        val depth = LunarisQsMotion.panelTileSwipeDepth(row, totalMotionRows)
        return LunarisQsMotion.panelTileLagOffset(midLag, tailLag, overscroll, depth, panelWidth())
    }
}

internal val LocalLunarisQsElementMotion = staticCompositionLocalOf<LunarisQsElementMotion?> { null }

@Composable
internal fun Modifier.qsTouchBounds(): Modifier {
    val containerState = remember { ContainerState() }
    return container(containerState).clipToBounds().drawInContainer(containerState)
}

@Composable
internal fun rememberQsPanelSwipeOverflowState(): State<Dp> {
    val motion = LocalLunarisQsElementMotion.current
    val density = LocalDensity.current
    return remember(motion, density) {
        derivedStateOf {
            if (motion != null && motion.swipeProgress() >= 0f) {
                with(density) { (motion.panelWidth() * 0.25f).toDp() }
            } else 0.dp
        }
    }
}

@Composable
internal fun qsPanelSwipeOverflow(): Dp = rememberQsPanelSwipeOverflowState().value

@Composable
internal fun rememberQsMiuiEntranceOverflowState(): State<Dp> {
    val motion = LocalLunarisQsElementMotion.current?.miuiAnimation
    val density = LocalDensity.current
    return remember(motion, density) {
        derivedStateOf {
            if (motion?.animationsRunning == true) {
                val viewport = motion.viewportSize()
                val bounds = motion.bounds
                val fraction = if (motion.reveal) 0.15f else 0.5f
                with(density) {
                    (maxOf(viewport.width, viewport.height, bounds.width, bounds.height) * fraction)
                        .toDp()
                }
            } else 0.dp
        }
    }
}

@Composable
internal fun qsMiuiEntranceOverflow(): Dp = rememberQsMiuiEntranceOverflowState().value

@Composable
internal fun rememberQsOverScrollOverflowState(): State<Dp> {
    val motion = LocalLunarisQsElementMotion.current
    return remember(motion) {
        derivedStateOf {
            if (
                motion?.onePlusOverScroll?.isOverscrolling == true ||
                    motion?.onePlusAnimation?.isSettling == true
            ) 128.dp
            else 0.dp
        }
    }
}

@Composable
internal fun qsOverScrollOverflow(): Dp = rememberQsOverScrollOverflowState().value

internal class QsScrollEdgeOverflow(val top: State<Dp>, val bottom: State<Dp>)

@Composable
internal fun rememberQsScrollEdgeOverflow(
    scrollState: ScrollState,
    top: () -> Dp,
    bottom: () -> Dp,
): QsScrollEdgeOverflow {
    val currentTop by rememberUpdatedState(top)
    val currentBottom by rememberUpdatedState(bottom)
    return remember(scrollState) {
        QsScrollEdgeOverflow(
            top = derivedStateOf { if (scrollState.value <= 0) currentTop() else 0.dp },
            bottom =
                derivedStateOf {
                    if (scrollState.value >= scrollState.maxValue) currentBottom() else 0.dp
                },
        )
    }
}

internal fun Modifier.lunarisQsElementMotion(
    motion: LunarisQsElementMotion?,
    row: Int,
): Modifier {
    if (motion == null) return this
    val onePlus = motion.onePlusAnimation
    if (onePlus != null) {
        return onePlusQsElementEntrance(motion, onePlus, row)
    }
    val totalRows = (motion.controlRows + motion.tileRows).coerceAtLeast(1)
    val depth = ((row + 1f) / (totalRows + 1f)).coerceIn(0f, 1f)
    val overScroll = motion.onePlusOverScroll
    return graphicsLayer {
        val expansion = motion.expansion()
        alpha = LunarisQsMotion.entranceAlpha(expansion, depth)
        val entranceY =
            (LunarisQsMotion.entranceTranslation(expansion, depth) -
                LunarisQsMotion.entranceTranslation(expansion, 0f)).dp.toPx()
        val overScrollY = overScroll?.rowOverScrollY(row, totalRows) ?: 0f
        translationY = entranceY + overScrollY
        translationX = motion.panelRowTranslation(row)
        val stretch = motion.panelRowStretch(row)
        scaleX = LunarisQsMotion.panelJellyScaleX(stretch)
        scaleY = LunarisQsMotion.panelJellyScaleY(stretch)
    }
}

internal fun Modifier.lunarisQsPanelSwipeMotion(
    motion: LunarisQsElementMotion?,
    depthProvider: () -> Float,
): Modifier {
    if (motion == null) return this
    return graphicsLayer {
        val midLag = motion.swipeMidLag()
        val tailLag = motion.swipeTailLag()
        val overscroll = motion.swipeOverscroll()
        if (midLag == 0f && tailLag == 0f && overscroll == 0f) {
            translationX = 0f
            scaleX = 1f
            scaleY = 1f
        } else {
            val depth = depthProvider().coerceIn(0f, 1f)
            translationX =
                LunarisQsMotion.panelTileLagOffset(
                    midLag, tailLag, overscroll, depth, motion.panelWidth(),
                )
            val stretch = LunarisQsMotion.panelJellyStretch(midLag, tailLag, overscroll, depth)
            scaleX = LunarisQsMotion.panelJellyScaleX(stretch)
            scaleY = LunarisQsMotion.panelJellyScaleY(stretch)
            transformOrigin = TransformOrigin.Center
        }
    }
}
