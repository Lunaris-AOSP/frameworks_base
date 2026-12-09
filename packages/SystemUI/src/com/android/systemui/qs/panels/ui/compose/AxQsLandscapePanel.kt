/*
 * Copyright 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import android.view.MotionEvent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clipScrollableContainer
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentScope
import com.android.compose.modifiers.padding as dynamicPadding
import com.android.systemui.qs.composefragment.ui.AxQsGridContent
import com.android.systemui.qs.panels.shared.model.AxQsGridItem

internal val LocalQsScrollGestureStart = staticCompositionLocalOf<((ScrollState) -> Unit)?> { null }

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun <T> ContentScope.AxQsLandscapePanel(
    controlItems: List<AxQsGridItem<T>>,
    tileItems: List<AxQsGridItem<T>>,
    controlColumns: Int,
    controlRows: Int?,
    tileColumns: Int,
    maxTileRows: Int,
    showTileLabels: Boolean,
    spacing: Dp,
    scrollState: ScrollState,
    autoHideTilePageIndicator: Boolean,
    isFullyVisible: () -> Boolean,
    modifier: Modifier = Modifier,
    controlContent: @Composable (AxQsGridItem<T>, Dp) -> Unit,
    tileContent: @Composable (AxQsGridItem<T>, Dp) -> Unit,
    tileLabel: @Composable (AxQsGridItem<T>) -> Unit,
) {
    val paneSpacing = spacing * 2
    val tileScrollState = rememberScrollState()
    val onScrollGestureStart = LocalQsScrollGestureStart.current
    val swipeOverflowState = rememberQsPanelSwipeOverflowState()
    val entranceOverflowState = rememberQsMiuiEntranceOverflowState()
    BoxWithConstraints(modifier.fillMaxSize()) {
        val paneWidth =
            if (controlItems.isNotEmpty() && tileItems.isNotEmpty()) {
                ((maxWidth - paneSpacing) / 2).coerceAtLeast(0.dp)
            } else maxWidth
        val controlCellHeight =
            axQsGridCellWidth(paneWidth, controlColumns, spacing).coerceAtLeast(0.dp)
        val visibleTileColumns =
            tileColumns.coerceIn(
                1,
                ((paneWidth + spacing) / (LandscapeMinCellSize + spacing))
                    .toInt()
                    .coerceAtLeast(1),
            )
        val visibleTileRows =
            axQsVisibleTileRows(tileItems.size, visibleTileColumns, maxTileRows)
        val pagerState = rememberPagerState {
            axQsTileGridPageCount(tileItems.size, visibleTileColumns, visibleTileRows)
        }
        val labelHeight = if (showTileLabels) AX_TILE_LABEL_HEIGHT else 0.dp
        val indicatorHeight = if (pagerState.pageCount > 1) 6.dp + spacing else 0.dp
        val tileRowCount = visibleTileRows.coerceAtLeast(1)
        val tileHeightBudget =
            ((maxHeight - indicatorHeight - spacing * (tileRowCount - 1)) / tileRowCount -
                labelHeight).coerceAtLeast(LandscapeMinCellSize)
        val tileCellSize =
            minOf(
                axQsGridCellWidth(paneWidth, visibleTileColumns, spacing).coerceAtLeast(0.dp),
                AX_TILE_MAX_SIZE,
                tileHeightBudget,
            )
        val tileGridWidth =
            tileCellSize * visibleTileColumns + spacing * (visibleTileColumns - 1)
        val tileIconSize = axQsTileIconSize(tileCellSize)
        val elementMotion = LocalLunarisQsElementMotion.current
        val overScrollOverflowState = rememberQsOverScrollOverflowState()
        val tilePaneScrollState =
            if (controlItems.isEmpty()) scrollState else tileScrollState
        val controlEdgeOverflow =
            rememberQsScrollEdgeOverflow(
                scrollState,
                top = { maxOf(entranceOverflowState.value, overScrollOverflowState.value) },
                bottom = { overScrollOverflowState.value },
            )
        val tileEdgeOverflow =
            rememberQsScrollEdgeOverflow(
                tilePaneScrollState,
                top = { maxOf(entranceOverflowState.value, overScrollOverflowState.value) },
                bottom = { overScrollOverflowState.value },
            )
        Row(
            modifier = Modifier.fillMaxSize().element(AxQsGridContent),
            horizontalArrangement = Arrangement.spacedBy(paneSpacing),
        ) {
            if (controlItems.isNotEmpty()) {
                Box(
                    Modifier.weight(1f)
                        .fillMaxHeight()
                        .qsTouchBounds()
                        .dynamicPadding(
                            start = {
                                -maxOf(swipeOverflowState.value, entranceOverflowState.value)
                                    .roundToPx()
                            },
                            end = {
                                -maxOf(swipeOverflowState.value, entranceOverflowState.value)
                                    .roundToPx()
                            },
                            top = { -controlEdgeOverflow.top.value.roundToPx() },
                            bottom = { -controlEdgeOverflow.bottom.value.roundToPx() },
                        )
                        .clipScrollableContainer(Orientation.Vertical)
                        .onePlusQsScrollOverscroll(elementMotion?.onePlusOverScroll, scrollState)
                        .verticalScroll(scrollState, overscrollEffect = null)
                        .motionEventSpy { event ->
                            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                                onScrollGestureStart?.invoke(scrollState)
                            }
                        }
                ) {
                    AxQsGrid(
                        items = controlItems,
                        columns = controlColumns,
                        rowHeight = controlCellHeight,
                        spacing = spacing,
                        maxRows = controlRows,
                        squareCells = true,
                        modifier =
                            Modifier.fillMaxWidth()
                                .dynamicPadding(
                                    start = {
                                        maxOf(swipeOverflowState.value, entranceOverflowState.value)
                                            .roundToPx()
                                    },
                                    end = {
                                        maxOf(swipeOverflowState.value, entranceOverflowState.value)
                                            .roundToPx()
                                    },
                                    top = { controlEdgeOverflow.top.value.roundToPx() },
                                    bottom = { controlEdgeOverflow.bottom.value.roundToPx() },
                                ),
                        content = { item -> controlContent(item, controlCellHeight) },
                    )
                }
            }
            if (tileItems.isNotEmpty()) {
                Box(
                    modifier =
                        Modifier.weight(1f)
                            .fillMaxHeight()
                            .qsTouchBounds()
                            .dynamicPadding(
                                start = {
                                    -maxOf(swipeOverflowState.value, entranceOverflowState.value)
                                        .roundToPx()
                                },
                                end = {
                                    -maxOf(swipeOverflowState.value, entranceOverflowState.value)
                                        .roundToPx()
                                },
                                top = { -tileEdgeOverflow.top.value.roundToPx() },
                                bottom = { -tileEdgeOverflow.bottom.value.roundToPx() },
                            )
                            .clipScrollableContainer(Orientation.Vertical)
                            .onePlusQsScrollOverscroll(
                                elementMotion?.onePlusOverScroll,
                                tilePaneScrollState,
                            )
                            .verticalScroll(
                                tilePaneScrollState,
                                overscrollEffect = null,
                            )
                            .motionEventSpy { event ->
                                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                                    onScrollGestureStart?.invoke(tilePaneScrollState)
                                }
                            },
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        Modifier.dynamicPadding(
                                start = {
                                    maxOf(swipeOverflowState.value, entranceOverflowState.value)
                                        .roundToPx()
                                },
                                end = {
                                    maxOf(swipeOverflowState.value, entranceOverflowState.value)
                                        .roundToPx()
                                },
                                top = { tileEdgeOverflow.top.value.roundToPx() },
                                bottom = { tileEdgeOverflow.bottom.value.roundToPx() },
                            )
                            .width(tileGridWidth)
                    ) {
                        AxQsTileGrid(
                            items = tileItems,
                            columns = visibleTileColumns,
                            rows = visibleTileRows,
                            spacing = spacing,
                            showLabels = showTileLabels,
                            circleCells = true,
                            pagerState = pagerState,
                            motionRowOffset = 0,
                            modifier = Modifier.fillMaxWidth(),
                            content = { item -> tileContent(item, tileIconSize) },
                            label = tileLabel,
                        )
                        AxQsPagerIndicator(
                            pagerState = pagerState,
                            autoHide = autoHideTilePageIndicator,
                            isVisible = isFullyVisible,
                            modifier =
                                Modifier.fillMaxWidth()
                                    .onePlusQsRowOverScroll(elementMotion, visibleTileRows)
                                    .padding(top = spacing),
                        )
                    }
                }
            }
        }
    }
}

private val LandscapeMinCellSize = 48.dp
