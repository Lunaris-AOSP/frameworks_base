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

import android.content.Intent
import android.database.ContentObserver
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.ImageView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.clipScrollableContainer
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.android.compose.animation.Expandable
import com.android.compose.animation.rememberExpandableController
import com.android.compose.animation.scene.ContentScope
import com.android.compose.gesture.gesturesDisabled
import com.android.compose.modifiers.padding as dynamicPadding
import com.android.systemui.animation.Expandable as SystemUiExpandable
import com.android.systemui.common.ui.compose.Icon as SystemUiIcon
import com.android.systemui.common.ui.compose.PagerDots
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.development.ui.compose.QsDataUsage
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.qs.composefragment.ui.AxQsGridContent
import com.android.systemui.qs.footer.ui.viewmodel.FooterActionsButtonViewModel
import com.android.systemui.qs.panels.shared.model.AxQsGridItem
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel
import com.android.systemui.res.R
import com.android.systemui.shade.ui.composable.ShadeHeader
import com.android.systemui.shade.ui.viewmodel.ShadeHeaderViewModel
import com.android.systemui.util.icuMessageFormat
import com.android.internal.util.lunaris.OmniJawsClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

@Composable
internal fun <T> ContentScope.AxQQS(
    toolbarViewModel: ToolbarViewModel,
    shadeHeaderViewModel: ShadeHeaderViewModel,
    controlItems: List<AxQsGridItem<T>>,
    tileItems: List<AxQsGridItem<T>>,
    controlColumns: Int,
    controlRows: Int?,
    tileColumns: Int,
    tileRows: Int,
    showTileLabels: Boolean,
    rowHeight: Dp,
    spacing: Dp,
    circleCells: Boolean,
    isFullyVisible: () -> Boolean,
    editButtonProgress: () -> Float,
    separateMode: Boolean,
    showWeather: Boolean = true,
    compactStyle: Boolean = false,
    modifier: Modifier = Modifier,
    controlContent: @Composable (AxQsGridItem<T>) -> Unit,
    tileContent: @Composable (AxQsGridItem<T>) -> Unit,
) {
    val elementMotion = LocalLunarisQsElementMotion.current
    val statusBarHeight =
        ShadeHeader.Dimensions.StatusBarHeight
    Column(
        modifier = modifier.fillMaxWidth().heightIn(min = if (compactStyle) 0.dp else statusBarHeight),
    ) {
        if (!compactStyle) {
            AxQsDateHeader(
                toolbarViewModel = toolbarViewModel,
                shadeHeaderViewModel = shadeHeaderViewModel,
                showEdit = false,
                showWeather = showWeather,
                isFullyVisible = isFullyVisible,
                editButtonProgress = editButtonProgress,
                modifier = Modifier.onePlusQsHeaderOverScroll(elementMotion),
                bottomSpacing =
                    if (!separateMode && (controlItems.isNotEmpty() || tileItems.isNotEmpty())) spacing
                    else 0.dp,
            )
        }
        if (!separateMode) {
            val pagerState = rememberAxQsTilePagerState(tileItems, tileColumns, tileRows)
            Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
                if (controlItems.isNotEmpty()) {
                    AxQsGrid(
                        items = controlItems,
                        columns = controlColumns,
                        rowHeight = rowHeight,
                        spacing = spacing,
                        maxRows = controlRows,
                        squareCells = circleCells,
                        modifier = Modifier.fillMaxWidth(),
                        content = controlContent,
                    )
                }
                if (tileItems.isNotEmpty()) {
                    AxQsTileGrid(
                        items = tileItems,
                        columns = tileColumns,
                        rows = tileRows,
                        spacing = spacing,
                        showLabels = showTileLabels,
                        circleCells = circleCells,
                        pagerState = pagerState,
                        modifier = Modifier.fillMaxWidth(),
                        content = tileContent,
                    )
                }
            }
        }
    }
}

@Composable
internal fun <T> ContentScope.AxQS(
    toolbarViewModel: ToolbarViewModel,
    shadeHeaderViewModel: ShadeHeaderViewModel,
    isFullyVisible: () -> Boolean,
    controlItems: List<AxQsGridItem<T>>,
    tileItems: List<AxQsGridItem<T>>,
    controlColumns: Int,
    controlRows: Int?,
    tileColumns: Int,
    tileRows: Int,
    showTileLabels: Boolean,
    rowHeight: Dp,
    spacing: Dp,
    editButtonProgress: () -> Float,
    scrollState: ScrollState,
    circleCells: Boolean,
    showDate: Boolean = false,
    showWeather: Boolean = true,
    compactStyle: Boolean = false,
    autoHideTilePageIndicator: Boolean = false,
    centerVertically: Boolean = false,
    attachSceneElement: Boolean = true,
    modifier: Modifier = Modifier,
    controlContent: @Composable (AxQsGridItem<T>) -> Unit,
    tileContent: @Composable (AxQsGridItem<T>) -> Unit,
    tileLabel: @Composable (AxQsGridItem<T>) -> Unit,
) {
    val pagerState = rememberAxQsTilePagerState(tileItems, tileColumns, tileRows)
    val elementMotion = LocalLunarisQsElementMotion.current
    val swipeOverflowState = rememberQsPanelSwipeOverflowState()
    val entranceOverflowState = rememberQsMiuiEntranceOverflowState()
    val overScrollOverflowState = rememberQsOverScrollOverflowState()
    val edgeOverflow =
        rememberQsScrollEdgeOverflow(
            scrollState,
            top = { maxOf(entranceOverflowState.value, overScrollOverflowState.value) },
            bottom = { overScrollOverflowState.value },
        )
    Column(
        modifier = modifier.fillMaxSize(),
    ) {
        if (!compactStyle) {
            AxQsDateHeader(
                toolbarViewModel = toolbarViewModel,
                shadeHeaderViewModel = shadeHeaderViewModel,
                showEdit = true,
                showDate = showDate,
                showWeather = showWeather,
                isFullyVisible = isFullyVisible,
                editButtonProgress = editButtonProgress,
                modifier = Modifier.onePlusQsHeaderOverScroll(elementMotion),
                bottomSpacing = spacing,
            )
        }
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val minContentHeight =
                if (centerVertically && constraints.hasBoundedHeight) maxHeight else 0.dp
            Column(
                modifier =
                    Modifier.fillMaxSize()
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
                            top = { -edgeOverflow.top.value.roundToPx() },
                            bottom = { -edgeOverflow.bottom.value.roundToPx() },
                        )
                        .clipScrollableContainer(Orientation.Vertical)
                        .onePlusQsScrollOverscroll(elementMotion?.onePlusOverScroll, scrollState)
                        .verticalScroll(scrollState, overscrollEffect = null),
            ) {
                Column(
                    modifier =
                        Modifier.fillMaxWidth()
                            .heightIn(min = minContentHeight)
                            .dynamicPadding(
                                start = {
                                    maxOf(swipeOverflowState.value, entranceOverflowState.value)
                                        .roundToPx()
                                },
                                end = {
                                    maxOf(swipeOverflowState.value, entranceOverflowState.value)
                                        .roundToPx()
                                },
                                top = { edgeOverflow.top.value.roundToPx() },
                                bottom = { edgeOverflow.bottom.value.roundToPx() },
                            )
                            .then(if (attachSceneElement) Modifier.element(AxQsGridContent) else Modifier),
                    verticalArrangement =
                        if (centerVertically) {
                            Arrangement.spacedBy(spacing, Alignment.CenterVertically)
                        } else {
                            Arrangement.spacedBy(spacing)
                        },
                ) {
                    if (controlItems.isNotEmpty()) {
                        AxQsGrid(
                            items = controlItems,
                            columns = controlColumns,
                            rowHeight = rowHeight,
                            spacing = spacing,
                            maxRows = controlRows,
                            squareCells = circleCells,
                            modifier = Modifier.fillMaxWidth(),
                            content = controlContent,
                        )
                    }
                    if (tileItems.isNotEmpty()) {
                        Column {
                            AxQsTileGrid(
                                items = tileItems,
                                columns = tileColumns,
                                rows = tileRows,
                                spacing = spacing,
                                showLabels = showTileLabels,
                                circleCells = circleCells,
                                pagerState = pagerState,
                                modifier = Modifier.fillMaxWidth(),
                                content = tileContent,
                                label = tileLabel,
                            )
                            AxQsPagerIndicator(
                                pagerState = pagerState,
                                autoHide = autoHideTilePageIndicator,
                                isVisible = isFullyVisible,
                                modifier =
                                    Modifier.fillMaxWidth()
                                        .onePlusQsRowOverScroll(
                                            elementMotion,
                                            (elementMotion?.controlRows ?: 0) + tileRows,
                                        )
                                        .padding(top = spacing),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> rememberAxQsTilePagerState(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    rows: Int,
): PagerState = rememberPagerState { axQsTileGridPageCount(items.size, columns, rows) }

@Composable
internal fun AxQsDateHeader(
    toolbarViewModel: ToolbarViewModel,
    shadeHeaderViewModel: ShadeHeaderViewModel,
    showEdit: Boolean,
    showDate: Boolean = false,
    showWeather: Boolean = true,
    isFullyVisible: () -> Boolean,
    editButtonProgress: () -> Float,
    modifier: Modifier = Modifier,
    showActions: Boolean = true,
    bottomSpacing: Dp = 0.dp,
) {
    Row(
        modifier =
            modifier.fillMaxWidth()
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val gap = if (placeable.height > 0) bottomSpacing.roundToPx() else 0
                    layout(
                        placeable.width,
                        (placeable.height + gap).coerceAtMost(constraints.maxHeight),
                    ) {
                        placeable.placeRelative(0, 0)
                    }
                },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (showDate) {
                AxQuickSettingsDate(viewModel = shadeHeaderViewModel)
            }
            QsDataUsage(
                modifier = Modifier.miuiQsHeaderMotion(),
                textColor = ShadeHeader.Colors.textColor,
                compact = true,
            )
            if (showWeather) {
                AxQsWeather()
            }
        }
        if (showActions) {
            AxQsHeaderActions(
                viewModel = toolbarViewModel,
                isFullyVisible = isFullyVisible,
                editButtonProgress = editButtonProgress,
                showEdit = showEdit,
                modifier = Modifier.offset(x = 2.dp),
            )
        }
    }
}

@Composable
fun AxQsWeather(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var weatherInfo by remember { mutableStateOf<OmniJawsClient.WeatherInfo?>(null) }
    var weatherIcon by remember { mutableStateOf<Drawable?>(null) }
    val refreshSignals = remember(context) { Channel<Boolean>(Channel.CONFLATED) }

    LaunchedEffect(context, refreshSignals) {
        val client = OmniJawsClient.get()
        for (shouldQuery in refreshSignals) {
            if (!shouldQuery) {
                weatherInfo = null
                weatherIcon = null
                continue
            }
            val result =
                withContext(Dispatchers.IO) {
                    try {
                        if (!client.isOmniJawsEnabled(context)) {
                            null to null
                        } else {
                            client.queryWeather(context)
                            val info = client.weatherInfo
                            val icon =
                                if (info != null) {
                                    client.getWeatherConditionImage(context, info.conditionCode)
                                } else {
                                    null
                                }
                            info to icon
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("AxQsWeather", "Failed to update OmniJaws weather", e)
                        null to null
                    }
                }
            weatherInfo = result.first
            weatherIcon = result.second
        }
    }

    DisposableEffect(context, refreshSignals) {
        val client = OmniJawsClient.get()
        val observer =
            object : OmniJawsClient.OmniJawsObserver {
                override fun weatherUpdated() {
                    refreshSignals.trySend(true)
                }

                override fun weatherError(errorReason: Int) {
                    if (errorReason == OmniJawsClient.EXTRA_ERROR_DISABLED) {
                        refreshSignals.trySend(false)
                    }
                }

                override fun updateSettings() {
                    refreshSignals.trySend(true)
                }
            }

        val contentObserver =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    refreshSignals.trySend(true)
                }
            }
        try {
            context.contentResolver.registerContentObserver(
                OmniJawsClient.WEATHER_URI,
                true,
                contentObserver,
            )
            context.contentResolver.registerContentObserver(
                OmniJawsClient.SETTINGS_URI,
                true,
                contentObserver,
            )
        } catch (e: Exception) {
            Log.e("AxQsWeather", "Failed to register ContentObserver", e)
        }

        client.addObserver(context, observer)
        refreshSignals.trySend(true)

        onDispose {
            try {
                context.contentResolver.unregisterContentObserver(contentObserver)
            } catch (_: Exception) {}
            client.removeObserver(context, observer)
        }
    }

    val info = weatherInfo ?: return
    if (info.temp.isNullOrEmpty() || info.temp == "-") {
        return
    }

    val tempUnits = info.tempUnits ?: "°C"
    val condition = info.condition?.takeIf { it.isNotEmpty() }
    val weatherText =
        if (condition != null) "${info.temp}$tempUnits · $condition" else "${info.temp}$tempUnits"

    Row(
        modifier =
            modifier
                .miuiQsHeaderMotion()
                .clip(RoundedCornerShape(12.dp))
                .clickable {
                    try {
                        val intent =
                            OmniJawsClient.get().getWeatherActivityIntent(context).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            }
                        context.startActivity(intent)
                    } catch (_: Exception) {}
                }
                .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        weatherIcon?.let { icon ->
            AndroidView(
                factory = { ctx ->
                    ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }
                },
                update = { view -> view.setImageDrawable(icon) },
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = weatherText,
            style =
                MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                ),
            color = ShadeHeader.Colors.textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun AxQsHeaderActions(
    viewModel: ToolbarViewModel,
    isFullyVisible: () -> Boolean,
    editButtonProgress: () -> Float,
    showEdit: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        if (showEdit) {
            val expandedActionsEnabled by remember(editButtonProgress, isFullyVisible) {
                derivedStateOf {
                    editButtonProgress() >= EXPANDED_ACTIONS_ENABLE_THRESHOLD && isFullyVisible()
                }
            }
            Row(
                modifier =
                    Modifier.graphicsLayer { alpha = editButtonProgress().coerceIn(0f, 1f) }
                        .then(
                            if (expandedActionsEnabled) Modifier
                            else Modifier.gesturesDisabled().clearAndSetSemantics {}
                        ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AxActiveAppsButton(viewModel)
                AxEditButton(viewModel)
            }
        }
        FooterIconButton(
            model = viewModel.userSwitcherViewModel,
            containerColor = AxTileDefaults.backgroundColor(),
            iconColor = Color.Unspecified,
            modifier = Modifier.miuiQsHeaderMotion().sysuiResTag("multi_user_switch"),
        )
        FooterIconButton(
            model = viewModel.settingsButtonViewModel,
            containerColor = AxTileDefaults.backgroundColor(),
            modifier = Modifier.miuiQsHeaderMotion().sysuiResTag("settings_button_container"),
        )
        FooterIconButton(
            model = viewModel.powerButtonViewModel,
            containerColor = AxTileDefaults.backgroundColor(),
            modifier = Modifier.miuiQsHeaderMotion().sysuiResTag("pm_lite"),
        )
    }
}

@Composable
private fun AxActiveAppsButton(viewModel: ToolbarViewModel) {
    val count = viewModel.foregroundServicesCount
    if (count <= 0) return

    val description =
        icuMessageFormat(LocalContext.current.resources, R.string.fgs_manager_footer_label, count)
    AxHeaderButton(
        onClick = viewModel::onForegroundServicesButtonClicked,
        modifier =
            Modifier.miuiQsHeaderMotion().sysuiResTag("fgs_manager_button").semantics {
                contentDescription = description
            },
    ) { contentColor ->
        Text(
            text = count.toString(),
            color = contentColor,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Composable
internal fun AxQsPagerIndicator(
    pagerState: PagerState,
    modifier: Modifier = Modifier,
    autoHide: Boolean = false,
    isVisible: () -> Boolean = { true },
) {
    if (pagerState.pageCount > 1) {
        var showIndicator by remember(autoHide, pagerState, pagerState.pageCount) {
            mutableStateOf(!autoHide)
        }
        val isDragging by pagerState.interactionSource.collectIsDraggedAsState()
        val currentIsVisible by rememberUpdatedState(isVisible)
        LaunchedEffect(autoHide, pagerState, pagerState.pageCount) {
            if (autoHide) {
                snapshotFlow {
                    Triple(
                        currentIsVisible(),
                        isDragging,
                        pagerState.isScrollInProgress,
                    )
                }
                    .collectLatest { (visible, dragging, scrolling) ->
                        when {
                            !visible -> showIndicator = false
                            dragging -> showIndicator = true
                            !scrolling && showIndicator -> {
                                delay(3000L)
                                showIndicator = false
                            }
                        }
                    }
            }
        }
        val indicatorAlpha by
            animateFloatAsState(
                targetValue = if (showIndicator) 1f else 0f,
                animationSpec = tween(durationMillis = 200),
                label = "qsPagerIndicatorAlpha",
            )
        Box(
            modifier =
                modifier
                    .graphicsLayer { alpha = indicatorAlpha }
                    .then(
                        if (showIndicator) Modifier
                        else Modifier.clearAndSetSemantics { hideFromAccessibility() }
                    ),
            contentAlignment = Alignment.Center,
        ) {
            PagerDots(
                pagerState = pagerState,
                activeColor = MaterialTheme.colorScheme.primary,
                nonActiveColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                showArrows = false,
            )
        }
    }
}

@Composable
internal fun AxEditButton(
    viewModel: ToolbarViewModel,
    containerColor: Color = AxTileDefaults.backgroundColor(),
    buttonSize: Dp = AxHeaderActionDimensions.ButtonSize,
) {
    val editModeButtonViewModel =
        rememberViewModel("AxQsActions") { viewModel.editModeButtonViewModelFactory.create() }
    if (!editModeButtonViewModel.isEditButtonVisible) return
    AxHeaderButton(
        containerColor = containerColor,
        buttonSize = buttonSize,
        onClick = { editModeButtonViewModel.onButtonClick() },
        onLongClick = { editModeButtonViewModel.onButtonLongClick() },
        modifier = Modifier.miuiQsHeaderMotion().sysuiResTag("qs_edit_mode_button"),
    ) { contentColor ->
        Icon(
            imageVector = Icons.Default.Edit,
            contentDescription = stringResource(R.string.accessibility_quick_settings_edit),
            tint = contentColor,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
internal fun FooterIconButton(
    model: FooterActionsButtonViewModel?,
    containerColor: Color,
    modifier: Modifier = Modifier,
    iconColor: Color? = null,
    iconModifier: Modifier = Modifier.size(AxHeaderActionDimensions.IconSize),
    buttonSize: Dp = AxHeaderActionDimensions.ButtonSize,
) {
    if (model == null) return
    AxHeaderButton(
        containerColor = containerColor,
        buttonSize = buttonSize,
        onClick = model.onClick,
        modifier = modifier,
    ) { contentColor ->
        SystemUiIcon(
            icon = model.icon,
            tint = iconColor ?: contentColor,
            modifier = iconModifier,
        )
    }
}

@Composable
internal fun AxHeaderButton(
    onClick: (SystemUiExpandable) -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = AxTileDefaults.backgroundColor(),
    buttonSize: Dp = AxHeaderActionDimensions.ButtonSize,
    minimumInteractiveSize: Dp = maxOf(AxHeaderActionDimensions.LayoutSize, buttonSize + 4.dp),
    onLongClick: ((SystemUiExpandable) -> Unit)? = null,
    content: @Composable (Color) -> Unit,
) {
    val gradient = rememberLunarisQsTileBackgroundGradient()
    val rim = lunarisQsRim()
    val shape = rim.surfaceShape(CircleShape)
    val contentColor = if (gradient.enabled) gradient.contentColor else ShadeHeader.Colors.textColor
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides minimumInteractiveSize) {
        Expandable(
            controller =
                rememberExpandableController(
                    color = { containerColor },
                    shape = shape,
                    contentColor = contentColor,
                    backgroundBrush = gradient.backgroundBrush(),
                ),
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = modifier.semantics { role = Role.Button },
            useModifierBasedImplementation = true,
            defaultMinSize = false,
        ) {
            Box(Modifier.size(buttonSize).lunarisQsRim(rim, shape), contentAlignment = Alignment.Center) {
                content(contentColor)
            }
        }
    }
}

private object AxHeaderActionDimensions {
    val LayoutSize = 40.dp
    val ButtonSize = 36.dp
    val IconSize = 18.dp
}

private const val EXPANDED_ACTIONS_ENABLE_THRESHOLD = 0.99f
