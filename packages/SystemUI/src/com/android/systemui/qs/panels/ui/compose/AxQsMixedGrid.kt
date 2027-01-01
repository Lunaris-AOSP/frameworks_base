/*
 * Copyright (C) 2025-2026 AxionOS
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

package com.android.systemui.qs.panels.ui.compose

import android.service.quicksettings.Tile.STATE_UNAVAILABLE
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height as layoutHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.scene.ContentScope
import com.android.settingslib.notification.modes.ZenMode
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.media.controls.shared.MediaSeekBarStyle
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.qs.composefragment.viewmodel.QSFragmentComposeViewModel
import com.android.systemui.qs.panels.shared.model.AxMediaSurface
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridItem
import com.android.systemui.qs.panels.shared.model.AxQsGridLayout
import com.android.systemui.qs.panels.shared.model.AxQsGridSection
import com.android.systemui.qs.panels.shared.model.AxQsGridValue
import com.android.systemui.qs.panels.shared.model.AxQsLayout
import com.android.systemui.qs.panels.shared.model.AxQsPanelMode
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsTileStacks
import com.android.systemui.qs.panels.shared.model.LunarisQsAnimationStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsBluetoothTileStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsNotificationMediaStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsSliderStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsTileFolderController
import com.android.systemui.qs.panels.shared.model.shouldPlayQsContent
import com.android.systemui.qs.panels.ui.media.AxMediaPanel
import com.android.systemui.qs.panels.ui.media.notificationMediaHeight
import com.android.systemui.qs.panels.ui.viewmodel.AxMediaViewModel
import com.android.systemui.qs.panels.ui.viewmodel.AxQsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.DetailsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toUiState
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel
import com.android.systemui.qs.tiles.ringer.RingerSliderTileContent
import com.android.systemui.qs.ui.composable.QuickSettingsTheme
import com.android.systemui.res.R
import com.android.systemui.statusbar.StatusBarState
import com.android.systemui.volume.panel.component.volume.slider.ui.viewmodel.AudioStreamSliderViewModel

@Composable
internal fun ContentScope.AxQsMixedGrid(
    viewModel: QSFragmentComposeViewModel,
    toolbarViewModel: ToolbarViewModel,
    axQsViewModel: AxQsViewModel,
    mediaViewModel: AxMediaViewModel,
    detailsViewModel: DetailsViewModel? = null,
    qqs: Boolean,
    listening: () -> Boolean,
    brightnessSliderViewModel: BrightnessSliderViewModel,
    volumeSliderViewModel: AudioStreamSliderViewModel? = null,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    headerInOverlay: Boolean = false,
    sharedLayout: Boolean = false,
    holdExpandedContent: () -> Boolean = { false },
    onCollapsedHeightChanged: (Int) -> Unit = {},
    collapsedHeaderOffset: Int = 0,
    panelSwipeProgress: () -> Float = { -1f },
    panelSwipeOverscroll: () -> Float = { 0f },
    panelSwipeMidLag: () -> Float = { 0f },
    panelSwipeTailLag: () -> Float = { 0f },
    panelSwipeFromQs: () -> Boolean = { false },
    expansionFromLeft: () -> Boolean = { false },
    animationResetSequence: () -> Int = { 0 },
    layoutOverride: AxQsLayout? = null,
    centerVertically: Boolean = false,
    endPaddingOverride: Dp? = null,
) {
    val splitShade = viewModel.isInSplitShade && layoutOverride == null
    val landscapeLayout = !qqs && !splitShade && layoutOverride == null && axQsViewModel.useLandscapeLayout
    val compactStyle = axQsViewModel.useCompactStyle && !splitShade && layoutOverride == null
    LaunchedEffect(splitShade, landscapeLayout) {
        if (splitShade || landscapeLayout) {
            scrollState.scrollTo(0)
        }
    }
    val layout =
        layoutOverride
            ?: when {
                splitShade || landscapeLayout -> axQsViewModel.landscapeQsLayout
                qqs -> AxQsLayout.QQS
                else -> AxQsLayout.QS
            }
    val controlGridLayout = AxQsGridLayout.from(layout, AxQsGridSection.CONTROLS)
    val tileGridLayout = AxQsGridLayout.from(layout, AxQsGridSection.TILES)
    val controlColumns = axQsViewModel.columns(controlGridLayout)
    val tileColumns = axQsViewModel.columns(tileGridLayout)
    val tileRowLimit = axQsViewModel.rows(tileGridLayout)
    val showTileLabels = axQsViewModel.showTileLabels(tileGridLayout)
    val showWeather = axQsViewModel.showWeather
    val allowCircleCells =
        controlColumns >= axQsViewModel.defaultColumns(controlGridLayout) &&
            (splitShade || tileColumns >= axQsViewModel.defaultColumns(tileGridLayout))
    val grid by remember(
        viewModel, axQsViewModel, layout, sharedLayout, controlColumns, tileColumns, tileRowLimit,
    ) {
        derivedStateOf {
            val tiles = viewModel.containerViewModel.tileGridViewModel.tileViewModels
            val values = LinkedHashMap<String, AxQsGridValue>()
            tiles.forEach { tile -> values[tile.spec.spec] = AxQsGridValue.Tile(tile) }
            AxQsControl.entries.forEach { control -> values[control.id] = AxQsGridValue.Control(control) }

            val controlPositions = axQsViewModel.controlPositions(layout)
            val stacks = axQsViewModel.stacks(layout)
            val folders = axQsViewModel.folders(layout, stacks)
            val stackedSpecs = stacks.values.flatten().toSet() + folders.values.flatMap { it.tileSpecs }
            val tilesBySpec = tiles.associateBy { it.spec.spec }
            stacks.forEach { (id, specs) ->
                values[id] = AxQsGridValue.Stack(specs.mapNotNull(tilesBySpec::get))
            }
            folders.forEach { (id, folder) ->
                values[id] = AxQsGridValue.Folder(folder, folder.tileSpecs.mapNotNull(tilesBySpec::get))
            }
            stackedSpecs.forEach(values::remove)
            val controlIds =
                axQsViewModel.orderedIds(
                    layout = layout,
                    section = AxQsGridSection.CONTROLS,
                    availableIds = values.keys.toList(),
                    defaultIds = tiles.map { it.spec.spec },
                )
            val tileIds =
                axQsViewModel.orderedIds(
                    layout = layout,
                    section = AxQsGridSection.TILES,
                    availableIds =
                        tiles.map { it.spec.spec }.filterNot(stackedSpecs::contains) +
                            AxQsControl.entries.filter { it.canUseTileGrid }.map(AxQsControl::id),
                    defaultIds = tiles.map { it.spec.spec },
                )
            val controlItems: List<AxQsGridItem<AxQsGridValue>> =
                controlIds.map { id ->
                    when (val value = values.getValue(id)) {
                        is AxQsGridValue.Folder ->
                            AxQsGridItem<AxQsGridValue>(
                                id = id,
                                span =
                                    LunarisQsTileFolderController.coerceSpan(
                                        axQsViewModel.span(id, layout, LunarisQsTileFolderController.Span),
                                        controlColumns,
                                    ),
                                minSpan = LunarisQsTileFolderController.MinSpan,
                                maxSpan = LunarisQsTileFolderController.maxSpan(controlColumns),
                                value = value,
                                position = controlPositions[id],
                            )
                        is AxQsGridValue.Stack ->
                            AxQsGridItem<AxQsGridValue>(
                                id = id,
                                span = AxQsTileStacks.Span,
                                minSpan = AxQsTileStacks.Span,
                                maxSpan = AxQsTileStacks.Span,
                                value = value,
                                position = controlPositions[id],
                            )
                        is AxQsGridValue.Tile ->
                            AxQsGridItem<AxQsGridValue>(
                                id = id,
                                span =
                                    axQsViewModel
                                        .span(id, layout, AxQsSpan.TileDefault)
                                        .coerceForControlTile(controlColumns),
                                minSpan = AxQsSpan.ControlTileMin,
                                maxSpan = AxQsSpan.controlTileMax(controlColumns),
                                value = value,
                                position = controlPositions[id],
                            )
                        is AxQsGridValue.Control -> {
                            val spans = value.control.spans(controlColumns)
                            AxQsGridItem<AxQsGridValue>(
                                id = id,
                                span =
                                    axQsViewModel.span(id, layout, spans.default).let {
                                        value.control.coerceSpan(it, controlColumns)
                                    },
                                minSpan = spans.min,
                                maxSpan = spans.max,
                                value = value,
                                position = controlPositions[id],
                            )
                        }
                    }
                }
            val tileItems: List<AxQsGridItem<AxQsGridValue>> =
                tileIds.map { id ->
                    AxQsGridItem<AxQsGridValue>(
                        id = id,
                        span = AxQsSpan.TileDefault,
                        minSpan = AxQsSpan.TileDefault,
                        maxSpan = AxQsSpan.TileDefault,
                        value = values.getValue(id),
                    )
                }
            val rows =
                if (layout == AxQsLayout.QS || layout.isSplitQsExtraPage) {
                    AxQsGridRows(
                        controls = null,
                        tiles = axQsVisibleTileRows(tileItems.size, tileColumns, tileRowLimit),
                    )
                } else {
                    axQsSharedGridRows(
                        controlItems,
                        controlColumns,
                        tileItems.size,
                        tileColumns,
                        maxTileRows = tileRowLimit,
                    )
                }
            val fittedControlItems: List<AxQsGridItem<AxQsGridValue>> =
                if (sharedLayout) {
                    positionAxQsGridItems(controlItems, controlColumns, rows.controls)
                } else {
                    fitAxQsGridItems<AxQsGridValue>(controlItems, controlColumns, rows.controls)
                }
            val collapsedControlRows =
                if (sharedLayout) axQsCollapsedControlRows(fittedControlItems, axQsViewModel.sharedQqsRows)
                else 0
            val controlRowCount = axQsGridRowCount(fittedControlItems, controlColumns, rows.controls)
            val collapsedTileRows =
                if (sharedLayout) (axQsViewModel.sharedQqsRows - controlRowCount).coerceIn(0, rows.tiles)
                else 0
            AxQsMixedGridContent(
                fittedControlItems = fittedControlItems,
                tileItems = tileItems,
                rows = rows,
                collapsedControlRows = collapsedControlRows,
                controlRowCount = controlRowCount,
                collapsedTileRows = collapsedTileRows,
            )
        }
    }
    val fittedControlItems = grid.fittedControlItems
    val tileItems = grid.tileItems
    val rows = grid.rows
    val collapsedControlRows = grid.collapsedControlRows
    val controlRowCount = grid.controlRowCount
    val collapsedTileRows = grid.collapsedTileRows
    val expandedItemsVisible by remember(viewModel, sharedLayout) {
        derivedStateOf {
            !sharedLayout || sharedQsRevealAlpha(viewModel.expansionState.progress) > 0f
        }
    }
    val listeningItems = remember(grid, expandedItemsVisible, tileColumns) {
        if (expandedItemsVisible) fittedControlItems + tileItems
        else {
            fittedControlItems.filter {
                (it.position?.row ?: 0) + it.span.rows <= collapsedControlRows
            } + tileItems.take(collapsedTileRows * tileColumns)
        }
    }
    val collapsedTileIds = remember(grid, tileColumns) {
        tileItems.take(collapsedTileRows * tileColumns).map { it.id }.toSet()
    }
    val visibleTiles = remember(listeningItems) {
        listeningItems
            .flatMap {
                when (val value = it.value) {
                    is AxQsGridValue.Tile -> listOf(value.viewModel)
                    is AxQsGridValue.Stack -> value.tiles
                    is AxQsGridValue.Folder -> value.tiles
                    is AxQsGridValue.Control -> emptyList()
                }
            }
            .distinctBy { it.spec.spec }
    }
    val rowHeight = AxTileDefaults.TileHeight * LocalTileScale.current
    val spacing = axQsViewModel.spacing.tileGap.dp * LocalTileScale.current
    val qsEntranceProgress =
        remember(viewModel, holdExpandedContent, panelSwipeProgress) {
            {
                if (holdExpandedContent() || panelSwipeProgress() >= 0f) 1f
                else
                    ((viewModel.expansionState.progress - QS_ENTRANCE_START) /
                            (1f - QS_ENTRANCE_START))
                        .coerceIn(0f, 1f)
            }
        }
    val separateQqs =
        qqs && !splitShade && axQsViewModel.panelMode == AxQsPanelMode.SEPARATE
    val qqsHideBypass = separateQqs && axQsViewModel.isQsBypassingShade
    val contentVisible by
        remember(
            viewModel,
            qqs,
            splitShade,
            qqsHideBypass,
            sharedLayout,
            holdExpandedContent,
            panelSwipeProgress,
        ) {
            derivedStateOf {
                val swiping = panelSwipeProgress() >= 0f
                viewModel.isQsVisibleAndAnyShadeExpanded && !viewModel.isEditing &&
                    if (qqs) swiping || (!qqsHideBypass && !viewModel.isQsFullyExpanded)
                    else sharedLayout || splitShade || holdExpandedContent() ||
                        swiping || !viewModel.isQsFullyCollapsed
            }
        }
    val contentPlaying by remember(viewModel, axQsViewModel, scrollState, layout, contentVisible, sharedLayout) {
        derivedStateOf {
            shouldPlayQsContent(
                layout =
                    if (sharedLayout && viewModel.isQsFullyCollapsed) AxQsLayout.QQS else layout,
                panelExpansion = viewModel.panelExpansionFraction,
                qsExpansion = viewModel.expansionState.progress,
                qsExpanded = viewModel.isQsExpanded,
                visible = contentVisible,
                transitioning = axQsViewModel.isShadeBeingDragged ||
                    viewModel.isTransitioningToFullShade ||
                    viewModel.isStackScrollerOverscrolling || scrollState.isScrollInProgress,
            )
        }
    }
    val buildControlContent: (Dp?, Dp?) -> (@Composable (AxQsGridItem<AxQsGridValue>) -> Unit) =
        { cellW, cellH ->
            { item ->
                val itemVisible =
                    contentVisible &&
                        (expandedItemsVisible ||
                            (item.position?.row ?: 0) + item.span.rows <= collapsedControlRows)
                val itemListening = { listening() && (!sharedLayout || itemVisible) }
                val itemIconSize =
                    if (cellW != null && cellH != null) {
                        val w = cellW * item.span.columns + spacing * (item.span.columns - 1)
                        val h = cellH * item.span.rows + spacing * (item.span.rows - 1)
                        axQsTileIconSize(minOf(w, h))
                    } else null
            when (val value = item.value) {
                is AxQsGridValue.Folder ->
                    this@AxQsMixedGrid.LunarisQsTileFolder(
                        id = item.id,
                        folder = value.folder,
                        span = item.span,
                        tiles = value.tiles,
                        layout = layout,
                        viewModel = axQsViewModel,
                        listening = itemListening,
                    )
                is AxQsGridValue.Stack ->
                    AxTileStack(
                        pageKeys = value.tiles.map { it.spec.spec },
                        indicatorColor = { page ->
                            val tile = value.tiles[page]
                            val state by tile.state.collectAsStateWithLifecycle(tile.currentState)
                            AxTileColorsDefaults.getColorForState(
                                    uiState = state.toUiState(LocalResources.current),
                                    iconOnly = false,
                                    iconOnlyActiveColor =
                                        LocalLunarisQsIconOnlyActiveColor.current,
                                )
                                .label
                        },
                    ) { page ->
                        this@AxQsMixedGrid.AxLiveTile(
                            tile = value.tiles[page],
                            item = item,
                            iconOnly = false,
                            qqs = qqs,
                            separateQqs = separateQqs,
                            listening = itemListening,
                            detailsViewModel = detailsViewModel,
                            axQsViewModel = axQsViewModel,
                            compactIconSizeOverride = itemIconSize,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                is AxQsGridValue.Tile ->
                    this@AxQsMixedGrid.AxLiveTile(
                        tile = value.viewModel,
                        item = item,
                        iconOnly = false,
                        qqs = qqs,
                        separateQqs = separateQqs,
                        listening = itemListening,
                        detailsViewModel = detailsViewModel,
                        axQsViewModel = axQsViewModel,
                        compactIconSizeOverride = itemIconSize,
                        modifier = Modifier.fillMaxSize(),
                    )
                is AxQsGridValue.Control ->
                    AxLiveControl(
                        control = value.control,
                        span = item.span,
                        axQsViewModel = axQsViewModel,
                        layout = layout,
                        contentVisible = if (sharedLayout) itemVisible else contentVisible,
                        contentPlaying = contentPlaying && (!sharedLayout || itemVisible),
                        mediaViewModel = mediaViewModel,
                        mediaViewModelFactory = viewModel.mediaViewModelFactory,
                        brightnessSliderViewModel = brightnessSliderViewModel,
                        volumeSliderViewModel = volumeSliderViewModel,
                        sliderStyle =
                            axQsViewModel.sliderStyle(layout, value.control),
                        entranceProgress = {
                            viewModel.quickQuickSettingsViewModel.squishinessViewModel.squishiness.value
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
            }
        }
    }
    val buildTileContent: (Dp?) -> (@Composable (AxQsGridItem<AxQsGridValue>) -> Unit) = { iconSize ->
        { item ->
            val itemVisible =
                contentVisible && (expandedItemsVisible || item.id in collapsedTileIds)
            when (val value = item.value) {
                is AxQsGridValue.Stack,
                is AxQsGridValue.Folder -> Unit
                is AxQsGridValue.Tile ->
                    this@AxQsMixedGrid.AxLiveTile(
                        tile = value.viewModel,
                        item = item,
                        iconOnly = true,
                        qqs = qqs,
                        separateQqs = separateQqs,
                        listening = { listening() && (!sharedLayout || itemVisible) },
                        detailsViewModel = detailsViewModel,
                        axQsViewModel = axQsViewModel,
                        compactIconSizeOverride = iconSize,
                        modifier = Modifier.fillMaxSize(),
                    )
                is AxQsGridValue.Control ->
                    AxLiveControl(
                        control = value.control,
                        span = item.span,
                        axQsViewModel = axQsViewModel,
                        layout = layout,
                        contentVisible = if (sharedLayout) itemVisible else contentVisible,
                        contentPlaying = contentPlaying && (!sharedLayout || itemVisible),
                        mediaViewModel = mediaViewModel,
                        mediaViewModelFactory = viewModel.mediaViewModelFactory,
                        brightnessSliderViewModel = brightnessSliderViewModel,
                        volumeSliderViewModel = volumeSliderViewModel,
                        sliderStyle =
                            axQsViewModel.sliderStyle(layout, value.control),
                        entranceProgress = {
                            viewModel.quickQuickSettingsViewModel.squishinessViewModel.squishiness.value
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
            }
        }
    }
    val tileLabel: @Composable (AxQsGridItem<AxQsGridValue>) -> Unit = { item ->
        (item.value as? AxQsGridValue.Tile)?.let { AxTileGridLabel(it.viewModel) }
    }

    val panelView = LocalView.current
    val miuiMotion =
        if (layoutOverride == null &&
            axQsViewModel.qsAnimationStyle.animatesElements &&
            viewModel.statusBarState == StatusBarState.SHADE && !viewModel.isEditing &&
            !viewModel.isTransitioningToFullShade
        ) {
            rememberMiuiQsPanelMotion(
                expansion = {
                    if (qqs || sharedLayout || splitShade ||
                        axQsViewModel.panelMode == AxQsPanelMode.SEPARATE
                    ) viewModel.panelExpansionFraction
                    else minOf(viewModel.panelExpansionFraction, viewModel.expansionState.progress)
                },
                visible = { contentVisible },
                swiping = { panelSwipeProgress() >= 0f },
                fromLeft = expansionFromLeft,
                reveal = axQsViewModel.qsAnimationStyle == LunarisQsAnimationStyle.REVEAL,
                resetSequence = animationResetSequence,
            )
        } else null
    val onePlusMotion =
        if (
            miuiMotion == null &&
                layoutOverride == null &&
                viewModel.statusBarState == StatusBarState.SHADE &&
                !viewModel.isEditing &&
                !viewModel.isTransitioningToFullShade
        ) {
            rememberOnePlusQsPanelMotion(
                expansion = {
                    when {
                        axQsViewModel.panelMode == AxQsPanelMode.SEPARATE &&
                            !viewModel.isInSplitShade -> viewModel.panelExpansionFraction
                        qqs || sharedLayout || splitShade ->
                            viewModel.quickQuickSettingsViewModel.squishinessViewModel.squishiness.value
                        else ->
                            minOf(viewModel.panelExpansionFraction, viewModel.expansionState.progress)
                    }
                },
                isTracking = { axQsViewModel.isShadeTracking },
                visible = { contentVisible },
            )
        } else null
    val onePlusOverScroll =
        rememberOnePlusQsOverScrollState(
            shadeOverScrollPx = {
                if (!viewModel.isEditing) {
                    viewModel.overScrollAmount.toFloat()
                } else 0f
            },
            isShadeActive = {
                contentVisible &&
                    !viewModel.isEditing &&
                    panelSwipeProgress() < 0f
            },
            isScrollActive = {
                contentVisible &&
                    viewModel.isQsFullyExpanded &&
                    !viewModel.isEditing &&
                    panelSwipeProgress() < 0f
            },
        )
    val elementMotion = remember(
        viewModel, axQsViewModel, panelView, controlRowCount, rows.tiles,
        panelSwipeProgress, panelSwipeOverscroll, panelSwipeMidLag, panelSwipeTailLag, panelSwipeFromQs, miuiMotion, onePlusMotion, onePlusOverScroll,
    ) {
        LunarisQsElementMotion(
            expansion = {
                if (axQsViewModel.panelMode == AxQsPanelMode.SEPARATE &&
                    !viewModel.isInSplitShade &&
                    viewModel.statusBarState == StatusBarState.SHADE
                ) viewModel.panelExpansionFraction
                else viewModel.quickQuickSettingsViewModel.squishinessViewModel.squishiness.value
            },
            swipeProgress = panelSwipeProgress,
            swipeFromQs = panelSwipeFromQs,
            swipeOverscroll = panelSwipeOverscroll,
            swipeMidLag = panelSwipeMidLag,
            swipeTailLag = panelSwipeTailLag,
            panelWidth = { panelView.width.toFloat() },
            controlRows = controlRowCount,
            tileRows = rows.tiles,
            miuiAnimation = miuiMotion,
            onePlusAnimation = onePlusMotion,
            onePlusOverScroll = onePlusOverScroll,
        )
    }
    CompositionLocalProvider(LocalLunarisQsElementMotion provides elementMotion) {
        QuickSettingsTheme {
            val panelModifier =
                if (compactStyle || landscapeLayout) {
                    modifier.windowInsetsPadding(axCompactQsHorizontalInsets())
                } else modifier
            BoxWithConstraints(
                modifier = panelModifier.miuiQsMotionBounds(miuiMotion)
            ) {
                val contentPadding = axQsViewModel.spacing.sidePadding.dp
                val endPadding = endPaddingOverride ?: contentPadding
                val gridWidth = (maxWidth - contentPadding - endPadding).coerceAtLeast(0.dp)
                val circleCells =
                    useAxQsCircleCells(
                        gridWidth = gridWidth,
                        tileColumns = tileColumns,
                        spacing = spacing,
                        allowCircles = allowCircleCells,
                    )
                val controlCellWidth =
                    if (!landscapeLayout && gridWidth > 0.dp) {
                        axQsGridCellWidth(gridWidth, controlColumns, spacing).coerceAtLeast(0.dp)
                    } else null
                val controlRowHeight =
                    controlCellWidth?.let { w -> if (circleCells) w else rowHeight }
                val tileIconSize =
                    if (!landscapeLayout && gridWidth > 0.dp) {
                        val cellW =
                            axQsGridCellWidth(gridWidth, tileColumns, spacing).coerceAtLeast(0.dp)
                        val cellH = if (circleCells) cellW else rowHeight
                        axQsTileIconSize(minOf(cellW, cellH))
                    } else null
                val controlContent = buildControlContent(controlCellWidth, controlRowHeight)
                val tileContent = buildTileContent(tileIconSize)
                val isFullyVisible =
                    remember(viewModel, contentVisible) {
                        { contentVisible && viewModel.isQsFullyExpanded }
                    }
                val qqsFullyVisible =
                    remember(viewModel) {
                        { viewModel.isQsVisibleAndAnyShadeExpanded && !viewModel.isEditing }
                    }
                val expansionProgress = remember(viewModel) { { viewModel.expansionState.progress } }
                val keepItemComposed =
                    remember {
                        { item: AxQsGridItem<AxQsGridValue> -> item.value !is AxQsGridValue.Control }
                    }
                when {
                    landscapeLayout ->
                        AxQsLandscapePanel(
                            controlItems = fittedControlItems,
                            tileItems = tileItems,
                            controlColumns = controlColumns,
                            controlRows = rows.controls,
                            tileColumns = tileColumns,
                            maxTileRows = tileRowLimit,
                            showTileLabels = showTileLabels,
                            spacing = spacing,
                            scrollState = scrollState,
                            autoHideTilePageIndicator = axQsViewModel.autoHideTilePageIndicator,
                            isFullyVisible = isFullyVisible,
                            modifier = Modifier.fillMaxSize().padding(horizontal = contentPadding),
                            controlContent = { item, cellSize ->
                                buildControlContent(cellSize, cellSize)(item)
                            },
                            tileContent = { item, iconSize ->
                                buildTileContent(iconSize)(item)
                            },
                            tileLabel = tileLabel,
                        )
                    sharedLayout ->
                        AxQsSharedPanel(
                            toolbarViewModel = toolbarViewModel,
                            shadeHeaderViewModel = viewModel.containerViewModel.shadeHeaderViewModel,
                            controlItems = fittedControlItems,
                            tileItems = tileItems,
                            controlColumns = controlColumns,
                            controlRows = controlRowCount,
                            tileColumns = tileColumns,
                            tileRows = rows.tiles,
                            collapsedControlRows = collapsedControlRows,
                            collapsedTileRows = collapsedTileRows,
                            rowHeight = rowHeight,
                            spacing = spacing,
                            circleCells = circleCells,
                            showTileLabels = showTileLabels,
                            showWeather = showWeather,
                            compactStyle = compactStyle,
                            autoHideTilePageIndicator = axQsViewModel.autoHideTilePageIndicator,
                            collapsedHeaderOffset = collapsedHeaderOffset,
                            keepItemComposed = keepItemComposed,
                            scrollState = scrollState,
                            expansionProgress = expansionProgress,
                            isFullyVisible = isFullyVisible,
                            onCollapsedHeightChanged = onCollapsedHeightChanged,
                            modifier = Modifier.fillMaxSize().padding(horizontal = contentPadding),
                            controlContent = controlContent,
                            tileContent = tileContent,
                            tileLabel = tileLabel,
                        )
                    qqs && splitShade -> Unit
                    qqs ->
                        Column(
                            Modifier.fillMaxWidth().graphicsLayer {
                                alpha = if (qqsHideBypass && panelSwipeProgress() < 0f) 0f else 1f
                            }
                        ) {
                            AxQQS(
                                toolbarViewModel = toolbarViewModel,
                                shadeHeaderViewModel =
                                    viewModel.containerViewModel.shadeHeaderViewModel,
                                controlItems = fittedControlItems,
                                tileItems = tileItems,
                                controlColumns = controlColumns,
                                controlRows = rows.controls,
                                tileColumns = tileColumns,
                                tileRows = rows.tiles,
                                showTileLabels = showTileLabels,
                                showWeather = showWeather,
                                compactStyle = compactStyle || headerInOverlay,
                                rowHeight = rowHeight,
                                spacing = spacing,
                                circleCells = circleCells,
                                isFullyVisible = qqsFullyVisible,
                                editButtonProgress = qsEntranceProgress,
                                separateMode = separateQqs,
                                modifier =
                                    Modifier.fillMaxWidth()
                                        .padding(horizontal = contentPadding),
                                controlContent = controlContent,
                                tileContent = tileContent,
                            )
                            if (
                                separateQqs &&
                                    axQsViewModel.showNotificationMedia &&
                                    mediaViewModel.hasVisibleSessions(AxMediaSurface.SEPARATE_QQS)
                            ) {
                                val notificationMediaStyle = axQsViewModel.notificationMediaStyle
                                val seekBarStyle =
                                    if (
                                        notificationMediaStyle ==
                                            LunarisQsNotificationMediaStyle.COS
                                    ) {
                                        mediaViewModel.seekBarStyle
                                            .collectAsStateWithLifecycle()
                                            .value
                                    } else {
                                        MediaSeekBarStyle.DEFAULT
                                    }
                                if (!headerInOverlay) {
                                    Spacer(Modifier.layoutHeight(spacing))
                                }
                                val mediaTopInRoot = remember { FloatArray(1) }
                                Box(
                                    Modifier.fillMaxWidth()
                                        .padding(
                                            horizontal = dimensionResource(R.dimen.qs_horizontal_margin)
                                        )
                                        .layoutHeight(
                                            notificationMediaHeight(
                                                notificationMediaStyle,
                                                seekBarStyle,
                                            )
                                        )
                                        .onPlaced { coordinates ->
                                            if (coordinates.isAttached) {
                                                mediaTopInRoot[0] = coordinates.positionInRoot().y
                                            }
                                        }
                                        .lunarisQsPanelSwipeMotion(elementMotion) {
                                            mediaTopInRoot[0] /
                                                panelView.rootView.height.coerceAtLeast(1).toFloat()
                                        }
                                        .onePlusQsRowOverScroll(elementMotion, 0)
                                        .miuiQsHeaderMotion(motion = miuiMotion, fadeOnly = false),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AxMediaPanel(
                                        viewModel = mediaViewModel,
                                        span = AxQsSpan.MediaWide,
                                        mediaViewModelFactory = viewModel.mediaViewModelFactory,
                                        modifier = Modifier.fillMaxSize(),
                                        surface = AxMediaSurface.SEPARATE_QQS,
                                        motionArtVisible = contentVisible,
                                        motionArtPlaying = contentPlaying,
                                    )
                                }
                            }
                        }
                    splitShade ->
                        AxQS(
                            toolbarViewModel = toolbarViewModel,
                            shadeHeaderViewModel = viewModel.containerViewModel.shadeHeaderViewModel,
                            isFullyVisible = isFullyVisible,
                            controlItems = fittedControlItems,
                            tileItems = tileItems,
                            controlColumns = controlColumns,
                            controlRows = rows.controls,
                            tileColumns = tileColumns,
                            tileRows = rows.tiles,
                            showTileLabels = showTileLabels,
                            showWeather = showWeather,
                            compactStyle = compactStyle,
                            autoHideTilePageIndicator = axQsViewModel.autoHideTilePageIndicator,
                            rowHeight = rowHeight,
                            spacing = spacing,
                            editButtonProgress = qsEntranceProgress,
                            scrollState = scrollState,
                            circleCells = circleCells,
                            modifier =
                                Modifier.fillMaxSize()
                                    .padding(horizontal = contentPadding),
                            controlContent = controlContent,
                            tileContent = tileContent,
                            tileLabel = tileLabel,
                        )
                    else ->
                        AxQS(
                            toolbarViewModel = toolbarViewModel,
                            shadeHeaderViewModel = viewModel.containerViewModel.shadeHeaderViewModel,
                            isFullyVisible = isFullyVisible,
                            controlItems = fittedControlItems,
                            tileItems = tileItems,
                            controlColumns = controlColumns,
                            controlRows = rows.controls,
                            tileColumns = tileColumns,
                            tileRows = rows.tiles,
                            showTileLabels = showTileLabels,
                            showWeather = showWeather,
                            compactStyle = compactStyle || headerInOverlay,
                            autoHideTilePageIndicator = axQsViewModel.autoHideTilePageIndicator,
                            centerVertically = centerVertically,
                            attachSceneElement = layoutOverride == null,
                            rowHeight = rowHeight,
                            spacing = spacing,
                            editButtonProgress = qsEntranceProgress,
                            scrollState = scrollState,
                            circleCells = circleCells,
                            modifier =
                                Modifier.fillMaxSize()
                                    .padding(start = contentPadding, end = endPadding),
                            controlContent = controlContent,
                            tileContent = tileContent,
                            tileLabel = tileLabel,
                        )
                }
            }
        }
    }
    AxTileListeningEffects(
        visibleTiles = visibleTiles,
        enabled = !separateQqs && !(qqs && splitShade),
        listening = listening,
    )
}

@Composable
private fun AxTileListeningEffects(
    visibleTiles: List<TileViewModel>,
    enabled: Boolean,
    listening: () -> Boolean,
) {
    val tilesListening = enabled && listening()
    visibleTiles.forEach { tile ->
        key(tile) {
            DisposableEffect(tilesListening) {
                val token = Any()
                if (tilesListening) tile.startListening(token)
                onDispose {
                    if (tilesListening) tile.stopListening(token)
                }
            }
        }
    }
}

private data class AxQsMixedGridContent(
    val fittedControlItems: List<AxQsGridItem<AxQsGridValue>>,
    val tileItems: List<AxQsGridItem<AxQsGridValue>>,
    val rows: AxQsGridRows,
    val collapsedControlRows: Int,
    val controlRowCount: Int,
    val collapsedTileRows: Int,
)

@Composable
private fun ContentScope.AxLiveTile(
    tile: TileViewModel,
    item: AxQsGridItem<AxQsGridValue>,
    iconOnly: Boolean,
    qqs: Boolean,
    separateQqs: Boolean,
    listening: () -> Boolean,
    detailsViewModel: DetailsViewModel?,
    axQsViewModel: AxQsViewModel,
    compactIconSizeOverride: Dp? = null,
    modifier: Modifier = Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    val large = item.span.columns > 1 && item.span.rows > 1
    val networkLabels = supportsNetworkDataUsage(tile.spec.spec, item.span)
    if (large && tile.spec.spec == "dnd") {
        val modes by axQsViewModel.modes.collectAsStateWithLifecycle(emptyList())
        val state by tile.state.collectAsStateWithLifecycle(tile.currentState)
        if (modes.any { it.id == ZenMode.MANUAL_DND_MODE_ID }) {
            LunarisModesTile(
                modes = modes,
                span = item.span,
                enabled = state.state != STATE_UNAVAILABLE && !state.disabledByPolicy,
                onModeClick = axQsViewModel::onModeClick,
                onModeLongClick = axQsViewModel::onModeLongClick,
                onClick = { tile.mainClick(null) },
                onLongClick = { tile.settingsClick(null) },
                modifier = modifier,
            )
            return
        }
    }
    val isCenteredBluetoothCard =
        tile.spec.spec == "bt" &&
            item.span.columns == 2 &&
            item.span.rows == 2 &&
            LocalLunarisQsBluetoothTileStyle.current ==
                LunarisQsBluetoothTileStyle.CENTERED_ARTWORK
    val bluetoothDetails =
        if (isCenteredBluetoothCard && listening()) {
            val details by axQsViewModel.bluetoothDeviceDetails.collectAsStateWithLifecycle()
            details
        } else {
            null
        }
    val deviceArtwork =
        if (bluetoothDetails != null) {
            bluetoothDetails.mainArtwork
        } else if (
            tile.spec.spec == "bt" &&
                (large || item.span == AxQsSpan.TileWideDefault) &&
                listening()
        ) {
            val artwork by axQsViewModel.bluetoothArtwork.collectAsStateWithLifecycle()
            artwork
        } else {
            null
        }
    val dataUsageFlow = if (networkLabels && listening()) axQsViewModel.dataUsage else null
    if (compactIconSizeOverride != null) {
        this@AxLiveTile.AxTile(
            tile = tile,
            iconOnly = iconOnly,
            span = item.span,
            fillHeight = true,
            compactIconSize = compactIconSizeOverride,
            deviceArtwork = deviceArtwork,
            bluetoothDeviceDetails = bluetoothDetails,
            networkDataUsage = dataUsageFlow,
            squishiness = { 1f },
            coroutineScope = coroutineScope,
            bounceableInfo = null,
            interactionSource = null,
            modifier = modifier,
            isVisible = if (separateQqs && !networkLabels) ({ false }) else listening,
            detailsViewModel = if (qqs) null else detailsViewModel,
        )
    } else {
        BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
            this@AxLiveTile.AxTile(
                tile = tile,
                iconOnly = iconOnly,
                span = item.span,
                fillHeight = true,
                compactIconSize = axQsTileIconSize(minOf(maxWidth, maxHeight)),
                deviceArtwork = deviceArtwork,
                bluetoothDeviceDetails = bluetoothDetails,
                networkDataUsage = dataUsageFlow,
                squishiness = { 1f },
                coroutineScope = coroutineScope,
                bounceableInfo = null,
                interactionSource = null,
                modifier = Modifier.fillMaxSize(),
                isVisible = if (separateQqs && !networkLabels) ({ false }) else listening,
                detailsViewModel = if (qqs) null else detailsViewModel,
            )
        }
    }
}

@Composable
private fun AxLiveControl(
    control: AxQsControl,
    span: AxQsSpan,
    axQsViewModel: AxQsViewModel,
    layout: AxQsLayout,
    contentVisible: Boolean,
    contentPlaying: Boolean,
    mediaViewModel: AxMediaViewModel,
    mediaViewModelFactory: MediaViewModel.Factory,
    brightnessSliderViewModel: BrightnessSliderViewModel,
    volumeSliderViewModel: AudioStreamSliderViewModel?,
    sliderStyle: LunarisQsSliderStyle,
    entranceProgress: () -> Float,
    modifier: Modifier = Modifier,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        when (control) {
            AxQsControl.APP_WIDGET,
            AxQsControl.APP_WIDGET_2,
            AxQsControl.APP_WIDGET_3 ->
                LunarisQsWidgetCard(
                    widget = axQsViewModel.appWidget(layout, control),
                    layout = layout,
                    control = control,
                    playing = contentPlaying,
                    visible = contentVisible,
                    interactionHandler = axQsViewModel.widgetInteractionHandler,
                    onChoose = { width, height ->
                        axQsViewModel.editAppWidget(layout, control, width, height)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.PHOTO ->
                LunarisQsPhotoCard(
                    photo = axQsViewModel.photoFrame(layout),
                    playing = contentPlaying,
                    visible = contentVisible,
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.FLASHLIGHT ->
                LunarisFlashlightSlider(
                    vertical = span.columns == 1,
                    sliderStyle = sliderStyle,
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.BRIGHTNESS ->
                AxQsBrightnessControl(
                    vertical = span.columns == 1,
                    sliderStyle = sliderStyle,
                    viewModel = brightnessSliderViewModel,
                    entranceProgress = entranceProgress,
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.BRIGHTNESS_TILE ->
                LunarisBrightnessTile(
                    brightnessViewModel = brightnessSliderViewModel,
                    axQsViewModel = axQsViewModel,
                    sliderStyle = sliderStyle,
                    entranceProgress = entranceProgress,
                )
            AxQsControl.VOLUME_TILE -> LunarisVolumeTile(volumeSliderViewModel, sliderStyle)
            AxQsControl.VOLUME ->
                if (volumeSliderViewModel != null) {
                    AxQsVolumeControl(
                        vertical = span.columns == 1,
                        sliderStyle = sliderStyle,
                        viewModel = volumeSliderViewModel,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            AxQsControl.AUTO_BRIGHTNESS ->
                AxQsBrightnessButton(
                    viewModel = brightnessSliderViewModel,
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.VOLUME_MUTE ->
                if (volumeSliderViewModel != null) {
                    AxQsVolumeMuteButton(
                        viewModel = volumeSliderViewModel,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            AxQsControl.RINGER ->
                RingerSliderTileContent(
                    compact = span == AxQsSpan.TileDefault,
                    vertical = span.columns == 1,
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.MEDIA ->
                AxMediaPanel(
                    viewModel = mediaViewModel,
                    span = span,
                    mediaViewModelFactory = mediaViewModelFactory,
                    modifier = Modifier.fillMaxSize(),
                    showPlaceholder = true,
                    motionArtVisible = contentVisible,
                    motionArtPlaying = contentPlaying,
                )
        }
    }
}

@Composable
private fun AxTileGridLabel(tile: TileViewModel) {
    val state by tile.state.collectAsStateWithLifecycle(initialValue = tile.currentState)
    Text(
        text = state.label?.toString().orEmpty(),
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

private const val QS_ENTRANCE_START = 0.5f
