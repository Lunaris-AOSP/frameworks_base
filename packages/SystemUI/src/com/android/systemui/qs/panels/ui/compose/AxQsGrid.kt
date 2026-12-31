/*
 * Copyright 2025-2026 AxionOS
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

import android.view.MotionEvent
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.android.compose.modifiers.padding
import com.android.systemui.qs.panels.shared.model.AxQsGridItem
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.android.systemui.qs.panels.shared.model.AxQsSpan

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun <T> AxQsGrid(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    rowHeight: Dp,
    spacing: Dp,
    modifier: Modifier = Modifier,
    maxRows: Int? = null,
    squareCells: Boolean = false,
    minimumRows: Int = 0,
    animateItemBounds: Boolean = false,
    useLookaheadScope: Boolean = false,
    staticItemId: String? = null,
    anchoredItemId: String? = null,
    motionRowOffset: Int = 0,
    miuiEntranceVisible: () -> Boolean = { true },
    onItemBounds: ((String, Rect) -> Unit)? = null,
    onCells: ((List<AxQsGridCell>) -> Unit)? = null,
    content: @Composable (AxQsGridItem<T>) -> Unit,
) {
    require(columns > 0)
    val placements =
        remember(items, columns, maxRows, anchoredItemId) {
            packItems(items, columns, maxRows, anchoredItemId)
        }
    val elementMotion = LocalLunarisQsElementMotion.current
    val miuiMotion = elementMotion?.miuiAnimation
    val miuiGeometry = if (miuiMotion != null) remember(miuiMotion) { MiuiQsGridGeometry() } else null
    val layoutDirection = LocalLayoutDirection.current
    if (miuiMotion != null && miuiGeometry != null) {
        DisposableEffect(miuiMotion, miuiGeometry) {
            onDispose { miuiMotion.removeGrid(miuiGeometry) }
        }
    }
    val gridLayout: @Composable (LookaheadScope?) -> Unit = { lookaheadScope ->
        val totalRows =
            if (elementMotion != null) (elementMotion.controlRows + elementMotion.tileRows).coerceAtLeast(1)
            else 1
        Layout(
            content = {
                placements.forEach { placement ->
                    key(placement.item.id) {
                        val itemModifier =
                            if (animateItemBounds && lookaheadScope != null && placement.item.id != staticItemId) {
                                if (anchoredItemId != null) {
                                    Modifier.animateBounds(
                                        lookaheadScope,
                                        boundsTransform = ResizeBoundsTransform,
                                    )
                                } else {
                                    Modifier.animateBounds(lookaheadScope)
                                }
                            } else {
                                Modifier
                            }
                        val rowIndex = motionRowOffset + placement.row
                        val entranceModifier =
                            if (elementMotion != null && miuiMotion != null && miuiGeometry != null) {
                                Modifier.miuiQsElementMotion(
                                    miuiMotion, miuiGeometry, placement.item.id,
                                    canAnimate = miuiEntranceVisible,
                                    rowTranslationX = {
                                        elementMotion.panelRowTranslation(rowIndex)
                                    },
                                    rowStretch = { elementMotion.panelRowStretch(rowIndex) },
                                    rowTranslationY = {
                                        elementMotion.onePlusOverScroll?.rowOverScrollY(
                                            rowIndex,
                                            totalRows,
                                        ) ?: 0f
                                    },
                                )
                            } else {
                                Modifier.lunarisQsElementMotion(elementMotion, rowIndex)
                            }
                        Box(itemModifier.fillMaxSize().then(entranceModifier)) {
                            content(placement.item)
                        }
                    }
                }
            },
            modifier =
                if (miuiMotion != null && miuiGeometry != null) {
                    modifier.onPlaced {
                        if (it.isAttached) {
                            miuiMotion.updateGrid(miuiGeometry, motionRowOffset, it.positionInRoot())
                        }
                    }
                } else modifier,
        ) { measurables, constraints ->
            val width = constraints.maxWidth
            val horizontalSpacingPx = spacing.roundToPx()
            val verticalSpacingPx = horizontalSpacingPx
            val availableWidth = (width - horizontalSpacingPx * (columns - 1)).coerceAtLeast(0)
            val rowHeightPx = if (squareCells) availableWidth / columns else rowHeight.roundToPx()

            fun columnStart(column: Int): Int {
                return availableWidth * column / columns + horizontalSpacingPx * column
            }

            val miuiItemBounds = if (miuiGeometry != null) mutableMapOf<String, Rect>() else null
            val placeables =
                measurables.mapIndexed { index, measurable ->
                    val placement = placements[index]
                    val start = columnStart(placement.column)
                    val end =
                        columnStart(placement.column + placement.item.span.columns) -
                            horizontalSpacingPx
                    val itemWidth = (end - start).coerceAtLeast(0)
                    val itemHeight =
                        rowHeightPx * placement.item.span.rows +
                            verticalSpacingPx * (placement.item.span.rows - 1)
                    val top = placement.row * (rowHeightPx + verticalSpacingPx)
                    if (miuiItemBounds != null) {
                        val physicalLeft =
                            if (layoutDirection == LayoutDirection.Rtl) width - end else start
                        miuiItemBounds[placement.item.id] =
                            Rect(
                                physicalLeft.toFloat(), top.toFloat(),
                                (physicalLeft + itemWidth).toFloat(), (top + itemHeight).toFloat(),
                            )
                    }
                    if (onItemBounds != null) {
                        onItemBounds(
                            placement.item.id,
                            Rect(
                                left = start.toFloat(),
                                top = top.toFloat(),
                                right = (start + itemWidth).toFloat(),
                                bottom = (top + itemHeight).toFloat(),
                            ),
                        )
                    }
                    measurable.measure(Constraints.fixed(itemWidth, itemHeight))
                }
            if (miuiGeometry != null && miuiItemBounds != null) {
                miuiGeometry.itemBounds = miuiItemBounds
            }
            val rows =
                maxOf(placements.maxOfOrNull { it.row + it.item.span.rows } ?: 0, minimumRows)
            onCells?.invoke(
                buildList {
                    repeat(rows) { row ->
                        repeat(columns) { column ->
                            val left = columnStart(column)
                            val top = row * (rowHeightPx + verticalSpacingPx)
                            add(
                                AxQsGridCell(
                                    position = AxQsGridPosition(column, row),
                                    bounds =
                                        Rect(
                                            left = left.toFloat(),
                                            top = top.toFloat(),
                                            right =
                                                (columnStart(column + 1) - horizontalSpacingPx)
                                                    .toFloat(),
                                            bottom = (top + rowHeightPx).toFloat(),
                                        ),
                                )
                            )
                        }
                    }
                }
            )
            val height =
                (rowHeightPx * rows + verticalSpacingPx * (rows - 1).coerceAtLeast(0)).coerceIn(
                    constraints.minHeight,
                    constraints.maxHeight,
                )

            layout(width, height) {
                placeables.forEachIndexed { index, placeable ->
                    val placement = placements[index]
                    placeable.placeRelative(
                        x = columnStart(placement.column),
                        y = placement.row * (rowHeightPx + verticalSpacingPx),
                        zIndex = if (placement.item.id == anchoredItemId) 1f else 0f,
                    )
                }
            }
        }
    }
    if (useLookaheadScope || animateItemBounds) {
        LookaheadScope { gridLayout(this) }
    } else {
        gridLayout(null)
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
private val ResizeBoundsTransform = BoundsTransform { _, _ -> AxQsResizeSpring }

data class AxQsGridCell(val position: AxQsGridPosition, val bounds: Rect)

fun axQsGridCellWidth(gridWidth: Dp, columns: Int, spacing: Dp): Dp =
    (gridWidth - spacing * (columns - 1)) / columns

private data class AxQsPlacement<T>(val item: AxQsGridItem<T>, val column: Int, val row: Int)

private fun <T> packItems(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    maxRows: Int?,
    anchoredItemId: String? = null,
): List<AxQsPlacement<T>> {
    val placements = placeItems(items, columns, maxRows, anchoredItemId)
    if (placements.size == items.size || anchoredItemId == null) return placements
    if (items.none { it.id == anchoredItemId && it.position != null }) return placements
    val repacked =
        placeItems(
            items.map { if (it.id == anchoredItemId) it else it.copy(position = null) },
            columns,
            maxRows,
            anchoredItemId,
        )
    return if (repacked.size == items.size) repacked else placements
}

private fun <T> placeItems(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    maxRows: Int?,
    anchoredItemId: String?,
): List<AxQsPlacement<T>> {
    val occupied = mutableListOf<BooleanArray>()
    val placements = mutableMapOf<String, AxQsPlacement<T>>()

    fun place(item: AxQsGridItem<T>, column: Int, row: Int): AxQsPlacement<T>? {
        val width = item.span.columns.coerceAtMost(columns)
        val height = item.span.rows
        if (column < 0 || column + width > columns || row < 0) return null
        if (maxRows != null && row + height > maxRows) return null
        val fits =
            (row until row + height).all { candidateRow ->
                (column until column + width).all { candidateColumn ->
                    occupied.getOrNull(candidateRow)?.get(candidateColumn) != true
                }
            }
        if (!fits) return null
        while (occupied.size < row + height) {
            occupied.add(BooleanArray(columns))
        }
        for (occupiedRow in row until row + height) {
            for (occupiedColumn in column until column + width) {
                occupied[occupiedRow][occupiedColumn] = true
            }
        }
        return AxQsPlacement(
            item = item.copy(span = AxQsSpan(width, height)),
            column = column,
            row = row,
        )
    }

    if (anchoredItemId != null) {
        items
            .firstOrNull { it.id == anchoredItemId }
            ?.let { item ->
                item.position?.anchoredFor(item.span, columns, maxRows)?.let { position ->
                    place(item, position.column, position.row)?.let { placements[item.id] = it }
                }
            }
    }
    items.forEach { item ->
        if (item.id in placements) return@forEach
        item.position?.let { position ->
            place(item, position.column, position.row)?.let { placements[item.id] = it }
        }
    }
    items.forEach { item ->
        if (item.id in placements) return@forEach
        val width = item.span.columns.coerceAtMost(columns)
        var row = 0
        while (maxRows == null || row + item.span.rows <= maxRows) {
            val placement =
                (0..columns - width).firstNotNullOfOrNull { column -> place(item, column, row) }
            if (placement != null) {
                placements[item.id] = placement
                break
            }
            row++
        }
    }
    return items.mapNotNull { placements[it.id] }
}

fun <T> fitAxQsGridItems(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    maxRows: Int?,
): List<AxQsGridItem<T>> = packItems(items, columns, maxRows).map { it.item }

internal fun <T> positionAxQsGridItems(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    maxRows: Int?,
    anchoredItemId: String? = null,
): List<AxQsGridItem<T>> =
    packItems(items, columns, maxRows, anchoredItemId).map {
        it.item.copy(position = AxQsGridPosition(it.column, it.row))
    }

internal fun <T> axQsCollapsedControlRows(
    positionedItems: List<AxQsGridItem<T>>,
    requestedRows: Int,
): Int {
    val totalRows = positionedItems.maxOfOrNull { (it.position?.row ?: 0) + it.span.rows } ?: 0
    var rows = requestedRows.coerceIn(0, totalRows)
    do {
        val previousRows = rows
        positionedItems.forEach { item ->
            val start = item.position?.row ?: 0
            if (start < rows) rows = maxOf(rows, start + item.span.rows)
        }
    } while (rows != previousRows)
    return rows
}

fun <T> canFitAxQsGridItems(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    maxRows: Int?,
    anchoredItemId: String? = null,
): Boolean = packItems(items, columns, maxRows, anchoredItemId).size == items.size

fun <T> axQsGridRowCount(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    maxRows: Int?,
    anchoredItemId: String? = null,
): Int =
    packItems(items, columns, maxRows, anchoredItemId).maxOfOrNull { it.row + it.item.span.rows }
        ?: 0

internal fun AxQsGridPosition.anchoredFor(
    span: AxQsSpan,
    columns: Int,
    maxRows: Int?,
): AxQsGridPosition =
    AxQsGridPosition(
        column = column.coerceAtMost(columns - span.columns).coerceAtLeast(0),
        row = (if (maxRows != null) row.coerceAtMost(maxRows - span.rows) else row).coerceAtLeast(0),
    )

data class AxQsGridRows(val controls: Int?, val tiles: Int)

fun <T> axQsSharedGridRows(
    controlItems: List<AxQsGridItem<T>>,
    controlColumns: Int,
    tileItemCount: Int,
    tileColumns: Int,
    maxTileRows: Int = AX_QS_TILE_MAX_ROWS,
): AxQsGridRows {
    val controlLimit =
        if (tileItemCount == 0) AX_QS_SHARED_MAX_ROWS else AX_QS_SHARED_MAX_ROWS - 1
    val controlRows =
        axQsGridRowCount(controlItems, controlColumns, null).coerceAtMost(controlLimit)
    val tileRows =
        if (tileItemCount == 0) {
            0
        } else {
            axQsVisibleTileRows(tileItemCount, tileColumns, maxTileRows)
                .coerceAtMost(AX_QS_SHARED_MAX_ROWS - controlRows)
        }
    return AxQsGridRows(controls = controlRows, tiles = tileRows)
}

fun <T> canFitAxQsSharedGrid(
    controlItems: List<AxQsGridItem<T>>,
    controlColumns: Int,
    tileItemCount: Int,
    tileColumns: Int,
): Boolean {
    val rows = axQsSharedGridRows(controlItems, controlColumns, tileItemCount, tileColumns)
    return canFitAxQsGridItems(controlItems, controlColumns, rows.controls) &&
        (tileItemCount == 0 || rows.tiles > 0)
}

fun axQsVisibleTileRows(
    itemCount: Int,
    columns: Int,
    maxRows: Int = AX_QS_TILE_MAX_ROWS,
): Int {
    if (itemCount == 0) return 0
    return ((itemCount + columns - 1) / columns).coerceAtMost(maxRows.coerceAtLeast(1))
}

internal val LocalQsTilePagerGestureStart =
    staticCompositionLocalOf<((Boolean, Boolean) -> Unit)?> { null }
internal val LocalQsTilePagerSideSwipe = staticCompositionLocalOf<(() -> Unit)?> { null }

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun <T> AxQsTileGrid(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    rows: Int,
    spacing: Dp,
    showLabels: Boolean,
    circleCells: Boolean,
    pagerState: PagerState,
    modifier: Modifier = Modifier,
    userScrollEnabled: Boolean = true,
    motionRowOffset: Int? = null,
    itemWrapper: @Composable (Int, Int, @Composable () -> Unit) -> Unit =
        { _, _, content -> content() },
    content: @Composable (AxQsGridItem<T>) -> Unit,
    label: @Composable (AxQsGridItem<T>) -> Unit = {},
) {
    val onTilePagerGestureStart = LocalQsTilePagerGestureStart.current
    val elementMotion = LocalLunarisQsElementMotion.current
    val layoutDirection = LocalLayoutDirection.current
    val pages = remember(items, columns, rows) { items.chunked(columns * rows) }
    val pageCount = pages.size.coerceAtLeast(1)
    LaunchedEffect(pageCount) {
        if (pagerState.currentPage >= pageCount) {
            pagerState.scrollToPage(pageCount - 1)
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cellWidth = axQsGridCellWidth(maxWidth, columns, spacing)
        val aospTileHeight = AxTileDefaults.TileHeight * LocalTileScale.current
        val tileHeight = if (circleCells) cellWidth else aospTileHeight
        val itemHeight = tileHeight + if (showLabels) AX_TILE_LABEL_HEIGHT else 0.dp
        val pageHeight =
            if (items.isEmpty() || rows <= 0) {
                0.dp
            } else {
                itemHeight * rows + spacing * (rows - 1)
            }
        if (pageCount == 1) {
            val pageItems = pages.firstOrNull().orEmpty()
            val itemIndices =
                remember(pageItems) {
                    pageItems.mapIndexed { index, item -> item.id to index }.toMap()
                }
            AxQsGrid(
                items = pageItems,
                columns = columns,
                rowHeight = itemHeight,
                spacing = spacing,
                modifier =
                    Modifier.fillMaxWidth()
                        .height(pageHeight)
                        .motionEventSpy { event ->
                            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                                onTilePagerGestureStart?.invoke(true, false)
                            }
                        },
                motionRowOffset = motionRowOffset ?: elementMotion?.controlRows ?: 0,
                miuiEntranceVisible = { true },
            ) { item ->
                itemWrapper(0, itemIndices.getValue(item.id)) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.fillMaxWidth().height(tileHeight),
                            contentAlignment = Alignment.Center,
                        ) {
                            content(item)
                        }
                        if (showLabels) {
                            Box(
                                modifier = Modifier.fillMaxWidth().height(AX_TILE_LABEL_HEIGHT),
                                contentAlignment = Alignment.Center,
                            ) {
                                label(item)
                            }
                        }
                    }
                }
            }
        } else {
            val swipeOverflow = qsPanelSwipeOverflow()
            val entranceOverflow = qsMiuiEntranceOverflow()
            val miuiMotion = elementMotion?.miuiAnimation
            val panelSwiping = swipeOverflow > 0.dp
            var pagerInterruptedByPanelSwipe by remember(pagerState) { mutableStateOf(false) }
            LaunchedEffect(pagerState, panelSwiping) {
                if (panelSwiping) {
                    pagerInterruptedByPanelSwipe = true
                    pagerState.stopScroll()
                } else if (pagerInterruptedByPanelSwipe) {
                    pagerInterruptedByPanelSwipe = false
                    if (!pagerState.isScrollInProgress && pagerState.currentPageOffsetFraction != 0f) {
                        pagerState.animateScrollToPage(pagerState.currentPage)
                    }
                }
            }
            val overScrollOverflow = qsOverScrollOverflow()
            val verticalTopOverflow = maxOf(entranceOverflow, overScrollOverflow)
            val pagerPadding = spacing + maxOf(swipeOverflow, entranceOverflow)
            val pagerScrollEnabled = userScrollEnabled && !panelSwiping
            val currentOnTilePagerSideSwipe by rememberUpdatedState(LocalQsTilePagerSideSwipe.current)
            val falsingNestedScroll =
                remember {
                    object : NestedScrollConnection {
                        override suspend fun onPreFling(available: Velocity): Velocity {
                            currentOnTilePagerSideSwipe?.invoke()
                            return Velocity.Zero
                        }
                    }
                }
            HorizontalPager(
                state = pagerState,
                modifier =
                    Modifier.fillMaxWidth()
                        .height(pageHeight)
                        .qsTouchBounds()
                        .padding(
                            start = { -pagerPadding.roundToPx() },
                            end = { -pagerPadding.roundToPx() },
                            top = { -verticalTopOverflow.roundToPx() },
                            bottom = { -overScrollOverflow.roundToPx() },
                        )
                        .nestedScroll(falsingNestedScroll)
                        .motionEventSpy { event ->
                            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                                onTilePagerGestureStart?.invoke(
                                    pagerState.currentPage == 0 &&
                                        !pagerState.canScrollBackward &&
                                        !pagerState.isScrollInProgress &&
                                        (layoutDirection == LayoutDirection.Ltr ||
                                            !pagerState.canScrollForward),
                                    pagerScrollEnabled,
                                )
                            }
                        },
                contentPadding =
                    PaddingValues(
                        start = pagerPadding,
                        end = pagerPadding,
                        top = verticalTopOverflow,
                        bottom = overScrollOverflow,
                    ),
                beyondViewportPageCount = 1,
                pageSpacing = spacing,
                verticalAlignment = Alignment.Top,
                userScrollEnabled = pagerScrollEnabled,
                overscrollEffect = null,
            ) { page ->
                val pageItems = pages.getOrNull(page).orEmpty()
                val itemIndices =
                    remember(pageItems) { pageItems.mapIndexed { index, item -> item.id to index }.toMap() }
                AxQsGrid(
                    items = pageItems,
                    columns = columns,
                    rowHeight = itemHeight,
                    spacing = spacing,
                    modifier = Modifier.fillMaxSize().drawWithContent {
                        if (
                            (!panelSwiping && miuiMotion?.animationsRunning != true) ||
                                page == pagerState.currentPage
                        ) {
                            drawContent()
                        }
                    },
                    motionRowOffset = motionRowOffset ?: elementMotion?.controlRows ?: 0,
                    miuiEntranceVisible = { page == pagerState.currentPage },
                ) { item ->
                    itemWrapper(page, itemIndices.getValue(item.id)) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier.fillMaxWidth().height(tileHeight),
                                contentAlignment = Alignment.Center,
                            ) {
                                content(item)
                            }
                            if (showLabels) {
                                Box(
                                    modifier = Modifier.fillMaxWidth().height(AX_TILE_LABEL_HEIGHT),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    label(item)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

fun axQsTileGridPageCount(itemCount: Int, columns: Int, rows: Int): Int {
    if (itemCount == 0 || rows == 0) return 1
    return ((itemCount + columns * rows - 1) / (columns * rows)).coerceAtLeast(1)
}

val AX_TILE_LABEL_HEIGHT = 24.dp

fun useAxQsCircleCells(
    gridWidth: Dp,
    tileColumns: Int,
    spacing: Dp,
    allowCircles: Boolean,
): Boolean =
    allowCircles &&
        axQsGridCellWidth(gridWidth, tileColumns, spacing) <= AX_TILE_MAX_SIZE

fun axQsTileIconSize(tileSize: Dp): Dp =
    AxTileDefaults.IconSize * (tileSize / AxTileDefaults.TileHeight).coerceAtLeast(1f)

const val AX_QS_CONTROL_MAX_ROWS = 6
const val AX_QS_TILE_MAX_ROWS = 3
const val AX_QS_SHARED_MAX_ROWS = 6

val AX_TILE_MAX_SIZE = 85.dp
