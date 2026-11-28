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

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.android.systemui.qs.LunarisQsMotion
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val HALF_PI = (PI * 0.5).toFloat()
private const val LAYER_GAP_RATIO = 0.2f
private const val LAYER_GAP_DECAY = 0.9
private const val MAX_LAYERED_ROWS = 12
private const val MAX_SHADE_OVERSCROLL_DRAG_DP = 340f
private const val MAX_SHADE_OVERSCROLL_VISUAL_DP = 40f
private const val MAX_SCROLL_OVERSCROLL_DRAG_DP = 280f
private const val MAX_SCROLL_OVERSCROLL_VISUAL_DP = 44f
private const val MAX_PAGER_OVERSCROLL_DRAG_DP = 260f
private const val MAX_PAGER_OVERSCROLL_VISUAL_DP = 38f
private const val OVERSCROLL_REBOUND_DAMPING = 0.78f
private const val OVERSCROLL_REBOUND_STIFFNESS = 320f
private const val ENTRANCE_SETTLE_DAMPING = 0.72f
private const val ENTRANCE_SETTLE_STIFFNESS = 380f
private const val ENTRANCE_BASE_PULL_DP = 48f
private const val ENTRANCE_SETTLE_OVERSHOOT_DP = 28f
private const val VELOCITY_UNIT_PX_PER_SEC = 6666f
private const val MAX_VELOCITY_PX_PER_SEC = 20000f

internal val LocalOnePlusQsVerticalPagerEdges =
    staticCompositionLocalOf<(() -> Pair<Boolean, Boolean>)?> { null }

internal object OnePlusQsPhysics {
    private val GAP_FACTORS =
        FloatArray(MAX_LAYERED_ROWS + 1) { row ->
            if (row == 0) {
                1f
            } else {
                var cumulative = 1f
                for (i in 1..row) {
                    cumulative +=
                        if (i == 1) LAYER_GAP_RATIO
                        else (LAYER_GAP_RATIO * LAYER_GAP_DECAY.pow(i - 1)).toFloat()
                }
                cumulative
            }
        }

    fun dampedOverscroll(rawDragPx: Float, maxDragPx: Float, maxVisualPx: Float): Float {
        if (rawDragPx == 0f || maxDragPx <= 0f || maxVisualPx <= 0f) return 0f
        val dir = sign(rawDragPx)
        val fraction = (abs(rawDragPx) / maxDragPx).coerceIn(0f, 1f)
        return dir * maxVisualPx * sin(fraction * HALF_PI)
    }

    fun rawDragFromDamped(dampedPx: Float, maxDragPx: Float, maxVisualPx: Float): Float {
        if (dampedPx == 0f || maxDragPx <= 0f || maxVisualPx <= 0f) return 0f
        val dir = sign(dampedPx)
        val ratio = (abs(dampedPx) / maxVisualPx).coerceIn(0f, 0.9999f)
        return dir * maxDragPx * (asin(ratio) / HALF_PI)
    }

    fun gapFactorForRow(row: Int): Float {
        if (row <= 0) return 1f
        return GAP_FACTORS[row.coerceAtMost(MAX_LAYERED_ROWS)]
    }

    fun layeredRowOffset(row: Int, totalRows: Int, baseOffsetPx: Float): Float {
        if (baseOffsetPx == 0f) return 0f
        val effectiveRow =
            if (baseOffsetPx >= 0f) {
                row.coerceAtLeast(0)
            } else {
                (totalRows.coerceAtLeast(1) - 1 - row).coerceAtLeast(0)
            }
        return baseOffsetPx * gapFactorForRow(effectiveRow)
    }

    fun entranceAlpha(expansion: Float, row: Int, totalRows: Int): Float {
        val clamped = expansion.coerceIn(0f, 1f)
        val depth = (row.coerceAtLeast(0).toFloat() / totalRows.coerceAtLeast(1)).coerceIn(0f, 1f)
        val delay = 0.02f + 0.08f * depth
        return smoothStep((clamped - delay) / 0.48f)
    }

    fun entranceScale(expansion: Float, row: Int, totalRows: Int): Float {
        val clamped = expansion.coerceIn(0f, 1.06f)
        val depth = (row.coerceAtLeast(0).toFloat() / totalRows.coerceAtLeast(1)).coerceIn(0f, 1f)
        val localProgress = ((clamped - 0.03f * depth) / (1f - 0.03f * depth)).coerceIn(0f, 1.05f)
        val remaining = 1f - localProgress
        return (1f - 0.045f * remaining * abs(remaining)).coerceIn(0.93f, 1.012f)
    }

    fun entranceRelativeRowOffsetDp(
        rawExpansion: Float,
        settleOvershoot: Float,
        row: Int,
        totalRows: Int,
    ): Float {
        val clamped = rawExpansion.coerceIn(0f, 1f)
        val remaining = 1f - clamped
        val basePull = -ENTRANCE_BASE_PULL_DP * remaining.pow(1.65f)
        val incrementalPull = basePull * (gapFactorForRow(row.coerceAtLeast(0)) - 1f)
        val settleOffset =
            if (abs(settleOvershoot) > 0.0005f) {
                settleOvershoot *
                    ENTRANCE_SETTLE_OVERSHOOT_DP *
                    gapFactorForRow(row.coerceAtLeast(0).coerceAtMost(totalRows.coerceAtLeast(1)))
            } else 0f
        return incrementalPull + settleOffset
    }

    private fun smoothStep(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}

@Stable
internal class OnePlusQsPanelMotion(
    private val rawExpansion: () -> Float,
    private val settleOffsetProvider: () -> Float,
) {
    val expansion: Float
        get() = rawExpansion()

    val settleOvershoot: Float
        get() = settleOffsetProvider()

    val isSettling: Boolean by derivedStateOf { abs(settleOffsetProvider()) > 0.002f }
}

@Composable
internal fun rememberOnePlusQsPanelMotion(
    expansion: () -> Float,
    isTracking: () -> Boolean,
    visible: () -> Boolean,
): OnePlusQsPanelMotion {
    val currentExpansion by rememberUpdatedState(expansion)
    val currentTracking by rememberUpdatedState(isTracking)
    val currentVisible by rememberUpdatedState(visible)
    var settleOffset by remember { mutableFloatStateOf(0f) }
    val settleAnim = remember { Animatable(0f) }

    LaunchedEffect(settleAnim) {
        var lastValue = currentExpansion().coerceIn(0f, 1f)
        var lastTimeNs = System.nanoTime()
        var estimatedVelocity = 0f
        var settleJob: Job? = null

        snapshotFlow {
            val targetBits = currentExpansion().coerceIn(0f, 1f).toRawBits().toLong() and 0xFFFFFFFFL
            val trackingBit = if (currentTracking()) 2L else 0L
            val visibleBit = if (currentVisible()) 1L else 0L
            (targetBits shl 2) or trackingBit or visibleBit
        }.collect { packed ->
            val target = Float.fromBits((packed ushr 2).toInt())
            val tracking = (packed and 2L) != 0L
            val isVisible = (packed and 1L) != 0L
            val nowNs = System.nanoTime()
            val dtSec = ((nowNs - lastTimeNs) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
            val delta = target - lastValue
            if (abs(delta) > 0.0001f) {
                val instantVel = (delta / dtSec).coerceIn(-8f, 8f)
                estimatedVelocity = estimatedVelocity * 0.4f + instantVel * 0.6f
            }
            val justArrivedOpen = target >= 0.999f && lastValue < 0.999f && isVisible
            lastValue = target
            lastTimeNs = nowNs

            when {
                !isVisible || target <= 0.001f -> {
                    settleJob?.cancel()
                    settleJob = null
                    estimatedVelocity = 0f
                    settleOffset = 0f
                }
                tracking -> {
                    settleJob?.cancel()
                    settleJob = null
                    settleOffset = 0f
                }
                justArrivedOpen && estimatedVelocity > 0.35f -> {
                    val launchVel = (estimatedVelocity * 0.22f).coerceIn(0.18f, 0.95f)
                    estimatedVelocity = 0f
                    settleJob?.cancel()
                    settleJob =
                        launch {
                            settleAnim.snapTo(0f)
                            settleAnim.animateTo(
                                targetValue = 0f,
                                animationSpec =
                                    spring(
                                        dampingRatio = ENTRANCE_SETTLE_DAMPING,
                                        stiffness = ENTRANCE_SETTLE_STIFFNESS,
                                        visibilityThreshold = 0.001f,
                                    ),
                                initialVelocity = launchVel,
                            ) {
                                settleOffset = value
                            }
                            settleOffset = 0f
                        }
                }
                target < 0.995f -> {
                    if (settleJob?.isActive == true) {
                        settleJob?.cancel()
                        settleJob = null
                        settleOffset = 0f
                    }
                }
            }
        }
    }

    return remember(settleAnim) {
        OnePlusQsPanelMotion(
            rawExpansion = { currentExpansion() },
            settleOffsetProvider = { settleOffset },
        )
    }
}

@Stable
internal class OnePlusQsOverScrollState(
    private val scope: CoroutineScope,
    private val maxScrollDragPx: Float,
    private val maxScrollVisualPx: Float,
    private val maxShadeDragPx: Float,
    private val maxShadeVisualPx: Float,
    private val shadeOverScrollPx: () -> Float,
    private val isShadeActive: () -> Boolean,
    private val isScrollActive: () -> Boolean,
) {
    private val reboundAnim = Animatable(0f)
    private var activeScrollOffsetPx by mutableFloatStateOf(0f)
    private var rawScrollDragPx = 0f
    private var reboundJob: Job? = null

    val shadeDampedPx: Float
        get() {
            if (!isShadeActive()) return 0f
            val raw = shadeOverScrollPx()
            if (raw == 0f) return 0f
            return OnePlusQsPhysics.dampedOverscroll(raw, maxShadeDragPx, maxShadeVisualPx)
        }

    val totalOffsetPx: Float
        get() =
            (activeScrollOffsetPx + shadeDampedPx).coerceIn(
                -maxScrollVisualPx * 1.15f,
                maxScrollVisualPx * 1.15f,
            )

    val isOverscrolling: Boolean by derivedStateOf {
        abs(activeScrollOffsetPx) > 0.5f || abs(shadeDampedPx) > 0.5f
    }

    fun rowOverScrollY(row: Int, totalRows: Int): Float {
        val base = totalOffsetPx
        if (abs(base) < 0.05f) return 0f
        return OnePlusQsPhysics.layeredRowOffset(row, totalRows, base)
    }

    fun headerOverScrollY(): Float {
        val base = totalOffsetPx
        if (base <= 0.05f) return 0f
        return base * 0.55f
    }

    fun resetImmediate() {
        reboundJob?.cancel()
        reboundJob = null
        rawScrollDragPx = 0f
        activeScrollOffsetPx = 0f
    }

    fun createScrollConnection(
        scrollState: ScrollState,
        verticalPagerEdges: (() -> Pair<Boolean, Boolean>)? = null,
    ): NestedScrollConnection =
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || !isScrollActive()) return Offset.Zero
                val current = activeScrollOffsetPx
                if (abs(current) < 0.5f) return Offset.Zero
                val dy = available.y
                val unwindingDown = current > 0f && dy < 0f
                val unwindingUp = current < 0f && dy > 0f
                if (!unwindingDown && !unwindingUp) return Offset.Zero

                catchReboundIfNeeded()
                val previousRaw = rawScrollDragPx
                val updatedRaw = previousRaw + dy
                val crossedZero =
                    (previousRaw > 0f && updatedRaw <= 0f) ||
                        (previousRaw < 0f && updatedRaw >= 0f)
                return if (crossedZero) {
                    rawScrollDragPx = 0f
                    activeScrollOffsetPx = 0f
                    Offset(0f, -previousRaw)
                } else {
                    rawScrollDragPx = updatedRaw
                    activeScrollOffsetPx =
                        OnePlusQsPhysics.dampedOverscroll(
                            rawScrollDragPx,
                            maxScrollDragPx,
                            maxScrollVisualPx,
                        )
                    Offset(0f, dy)
                }
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source != NestedScrollSource.UserInput || !isScrollActive()) return Offset.Zero
                val dy = available.y
                if (dy == 0f) return Offset.Zero

                val (allowTop, allowBottom) = verticalPagerEdges?.invoke() ?: (true to true)
                val atTopPullDown = allowTop && dy > 0f && scrollState.value == 0
                val atBottomPullUp =
                    allowBottom &&
                        dy < 0f &&
                        scrollState.maxValue > 0 &&
                        scrollState.value >= scrollState.maxValue
                if (!atTopPullDown && !atBottomPullUp) return Offset.Zero

                catchReboundIfNeeded()
                rawScrollDragPx =
                    (rawScrollDragPx + dy).coerceIn(-maxScrollDragPx, maxScrollDragPx)
                activeScrollOffsetPx =
                    OnePlusQsPhysics.dampedOverscroll(
                        rawScrollDragPx,
                        maxScrollDragPx,
                        maxScrollVisualPx,
                    )
                return Offset(0f, dy)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (abs(activeScrollOffsetPx) > 0.5f) {
                    launchRebound(available.y)
                    return Velocity(0f, available.y)
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (reboundJob?.isActive != true && abs(activeScrollOffsetPx) > 0.5f) {
                    launchRebound(available.y)
                    return Velocity(0f, available.y)
                }
                return Velocity.Zero
            }
        }

    private fun catchReboundIfNeeded() {
        if (reboundJob?.isActive == true) {
            reboundJob?.cancel()
            reboundJob = null
            rawScrollDragPx =
                OnePlusQsPhysics.rawDragFromDamped(
                    activeScrollOffsetPx,
                    maxScrollDragPx,
                    maxScrollVisualPx,
                )
        }
    }

    private fun launchRebound(velocityYPxPerSec: Float) {
        reboundJob?.cancel()
        val startOffset = activeScrollOffsetPx
        rawScrollDragPx = 0f
        val clampedVel =
            velocityYPxPerSec.coerceIn(-MAX_VELOCITY_PX_PER_SEC, MAX_VELOCITY_PX_PER_SEC)
        val scaledInitialVel = (clampedVel / VELOCITY_UNIT_PX_PER_SEC) * maxScrollVisualPx * 3.2f
        reboundJob =
            scope.launch {
                reboundAnim.snapTo(startOffset)
                reboundAnim.animateTo(
                    targetValue = 0f,
                    animationSpec =
                        spring(
                            dampingRatio = OVERSCROLL_REBOUND_DAMPING,
                            stiffness = OVERSCROLL_REBOUND_STIFFNESS,
                            visibilityThreshold = 0.25f,
                        ),
                    initialVelocity = scaledInitialVel,
                ) {
                    activeScrollOffsetPx = value
                }
                activeScrollOffsetPx = 0f
            }
    }
}

@Composable
internal fun rememberOnePlusQsOverScrollState(
    shadeOverScrollPx: () -> Float,
    isShadeActive: () -> Boolean,
    isScrollActive: () -> Boolean,
): OnePlusQsOverScrollState {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val currentShadeOverScroll by rememberUpdatedState(shadeOverScrollPx)
    val currentShadeActive by rememberUpdatedState(isShadeActive)
    val currentScrollActive by rememberUpdatedState(isScrollActive)
    val state =
        remember(scope, density) {
            OnePlusQsOverScrollState(
                scope = scope,
                maxScrollDragPx = with(density) { MAX_SCROLL_OVERSCROLL_DRAG_DP.dp.toPx() },
                maxScrollVisualPx = with(density) { MAX_SCROLL_OVERSCROLL_VISUAL_DP.dp.toPx() },
                maxShadeDragPx = with(density) { MAX_SHADE_OVERSCROLL_DRAG_DP.dp.toPx() },
                maxShadeVisualPx = with(density) { MAX_SHADE_OVERSCROLL_VISUAL_DP.dp.toPx() },
                shadeOverScrollPx = { currentShadeOverScroll() },
                isShadeActive = { currentShadeActive() },
                isScrollActive = { currentScrollActive() },
            )
        }
    LaunchedEffect(state) {
        snapshotFlow { currentScrollActive() }.collect { active ->
            if (!active) state.resetImmediate()
        }
    }
    return state
}

@Composable
internal fun Modifier.onePlusQsScrollOverscroll(
    overScrollState: OnePlusQsOverScrollState?,
    scrollState: ScrollState,
): Modifier {
    if (overScrollState == null) return this
    val pagerEdges = LocalOnePlusQsVerticalPagerEdges.current
    val connection =
        remember(overScrollState, scrollState, pagerEdges) {
            overScrollState.createScrollConnection(scrollState, pagerEdges)
        }
    return nestedScroll(connection)
}

internal fun Modifier.onePlusQsRowOverScroll(
    motion: LunarisQsElementMotion?,
    row: Int,
): Modifier {
    val overScroll = motion?.onePlusOverScroll ?: return this
    val totalRows = (motion.controlRows + motion.tileRows).coerceAtLeast(1)
    return graphicsLayer {
        translationY = overScroll.rowOverScrollY(row, totalRows)
    }
}

internal fun Modifier.onePlusQsHeaderOverScroll(
    motion: LunarisQsElementMotion?,
): Modifier {
    val overScroll = motion?.onePlusOverScroll ?: return this
    return graphicsLayer {
        translationY = overScroll.headerOverScrollY()
    }
}

internal fun Modifier.onePlusQsElementEntrance(
    motion: LunarisQsElementMotion,
    onePlus: OnePlusQsPanelMotion,
    row: Int,
): Modifier {
    val totalRows = (motion.controlRows + motion.tileRows).coerceAtLeast(1)
    val depth = ((row + 1f) / (totalRows + 1f)).coerceIn(0f, 1f)
    val overScroll = motion.onePlusOverScroll
    return graphicsLayer {
        val raw = onePlus.expansion
        val settle = onePlus.settleOvershoot
        alpha = OnePlusQsPhysics.entranceAlpha(raw, row, totalRows)
        val scale = OnePlusQsPhysics.entranceScale(raw + settle * 0.15f, row, totalRows)
        scaleX = scale
        scaleY = scale
        transformOrigin = TransformOrigin(0.5f, 0f)
        val entranceY =
            OnePlusQsPhysics.entranceRelativeRowOffsetDp(
                rawExpansion = raw,
                settleOvershoot = settle,
                row = row,
                totalRows = totalRows,
            ).dp.toPx()
        val overScrollY = overScroll?.rowOverScrollY(row, totalRows) ?: 0f
        translationY = entranceY + overScrollY
        val swipe = motion.swipeProgress()
        translationX =
            if (swipe >= 0f) {
                LunarisQsMotion.panelRowOffset(
                    swipe,
                    motion.swipeFromQs(),
                    depth,
                    motion.panelWidth(),
                )
            } else 0f
    }
}

@Composable
internal fun Modifier.onePlusVerticalPagerEdgeOverscroll(
    pagerState: PagerState,
): Modifier {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val maxDragPx = remember(density) { with(density) { MAX_PAGER_OVERSCROLL_DRAG_DP.dp.toPx() } }
    val maxVisualPx = remember(density) { with(density) { MAX_PAGER_OVERSCROLL_VISUAL_DP.dp.toPx() } }
    var activeOffsetPx by remember { mutableFloatStateOf(0f) }
    val reboundAnim = remember { Animatable(0f) }
    val connection =
        remember(pagerState, scope, maxDragPx, maxVisualPx) {
            object : NestedScrollConnection {
                private var rawDrag = 0f
                private var reboundJob: Job? = null

                private fun catchIfRebounding() {
                    if (reboundJob?.isActive == true) {
                        reboundJob?.cancel()
                        reboundJob = null
                        rawDrag =
                            OnePlusQsPhysics.rawDragFromDamped(
                                activeOffsetPx,
                                maxDragPx,
                                maxVisualPx,
                            )
                    }
                }

                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput) return Offset.Zero
                    val cur = activeOffsetPx
                    if (abs(cur) < 0.5f) return Offset.Zero
                    val dy = available.y
                    if ((cur > 0f && dy < 0f) || (cur < 0f && dy > 0f)) {
                        catchIfRebounding()
                        val prev = rawDrag
                        val next = prev + dy
                        if ((prev > 0f && next <= 0f) || (prev < 0f && next >= 0f)) {
                            rawDrag = 0f
                            activeOffsetPx = 0f
                            return Offset(0f, -prev)
                        }
                        rawDrag = next
                        activeOffsetPx =
                            OnePlusQsPhysics.dampedOverscroll(rawDrag, maxDragPx, maxVisualPx)
                        return Offset(0f, dy)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source != NestedScrollSource.UserInput) return Offset.Zero
                    val dy = available.y
                    if (dy == 0f) return Offset.Zero
                    val atFirstEdge =
                        dy > 0f && pagerState.currentPage == 0 && !pagerState.canScrollBackward
                    val atLastEdge =
                        dy < 0f &&
                            pagerState.currentPage >= pagerState.pageCount - 1 &&
                            !pagerState.canScrollForward
                    if (!atFirstEdge && !atLastEdge) return Offset.Zero
                    catchIfRebounding()
                    rawDrag = (rawDrag + dy).coerceIn(-maxDragPx, maxDragPx)
                    activeOffsetPx =
                        OnePlusQsPhysics.dampedOverscroll(rawDrag, maxDragPx, maxVisualPx)
                    return Offset(0f, dy)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (abs(activeOffsetPx) > 0.5f) {
                        rebound(available.y)
                        return Velocity(0f, available.y)
                    }
                    return Velocity.Zero
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    if (reboundJob?.isActive != true && abs(activeOffsetPx) > 0.5f) {
                        rebound(available.y)
                        return Velocity(0f, available.y)
                    }
                    return Velocity.Zero
                }

                private fun rebound(velocityY: Float) {
                    reboundJob?.cancel()
                    val startOffset = activeOffsetPx
                    rawDrag = 0f
                    val clampedVel =
                        velocityY.coerceIn(-MAX_VELOCITY_PX_PER_SEC, MAX_VELOCITY_PX_PER_SEC)
                    val scaledVel = (clampedVel / VELOCITY_UNIT_PX_PER_SEC) * maxVisualPx * 3.0f
                    reboundJob =
                        scope.launch {
                            reboundAnim.snapTo(startOffset)
                            reboundAnim.animateTo(
                                targetValue = 0f,
                                animationSpec =
                                    spring(
                                        dampingRatio = OVERSCROLL_REBOUND_DAMPING,
                                        stiffness = OVERSCROLL_REBOUND_STIFFNESS,
                                        visibilityThreshold = 0.25f,
                                    ),
                                initialVelocity = scaledVel,
                            ) {
                                activeOffsetPx = value
                            }
                            activeOffsetPx = 0f
                        }
                }
            }
        }
    return nestedScroll(connection).graphicsLayer { translationY = activeOffsetPx }
}
