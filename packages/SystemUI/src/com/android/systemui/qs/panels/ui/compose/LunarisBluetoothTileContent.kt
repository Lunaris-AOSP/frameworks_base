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

import android.content.Context
import android.graphics.drawable.Drawable
import android.service.quicksettings.Tile.STATE_ACTIVE
import android.view.MotionEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.android.compose.modifiers.thenIf
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.qs.panels.shared.model.LunarisQsBluetoothDeviceDetails
import com.android.systemui.qs.panels.shared.model.LunarisQsBluetoothPart
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults.longPressLabelSettings
import com.android.systemui.qs.panels.ui.compose.infinitegrid.SmallTileContent
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TileColors
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TileLabel
import com.android.systemui.qs.panels.ui.compose.infinitegrid.bounceScale
import com.android.systemui.qs.panels.ui.viewmodel.AccessibilityUiState
import com.android.systemui.qs.ui.compose.borderOnFocus
import com.android.systemui.res.R
import kotlin.math.abs
import kotlinx.coroutines.launch

private enum class LunarisBluetoothTilePage {
    MAIN,
    BUDS,
    CASE,
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalComposeUiApi::class)
internal fun LunarisBluetoothCenteredTileContent(
    label: String,
    secondaryLabel: String?,
    iconProvider: Context.() -> Icon,
    deviceArtwork: Drawable?,
    bluetoothDeviceDetails: LunarisQsBluetoothDeviceDetails?,
    colors: TileColors,
    tileState: Int,
    isVisible: () -> Boolean,
    accessibilityUiState: AccessibilityUiState?,
    textScale: () -> Float,
    toggleClick: (() -> Unit)?,
    toggleInteractionSource: MutableInteractionSource?,
    onLongClick: (() -> Unit)?,
    iconOnlyActiveColor: Boolean,
    modifier: Modifier = Modifier,
) {
    val scale = LocalTileScale.current
    val inTileStack = LocalAxQsTileStack.current
    val animatedLabelColor = animateColorAsState(colors.label, label = "BluetoothTileLabelColor")
    val animatedSecondaryLabelColor =
        animateColorAsState(colors.secondaryLabel, label = "BluetoothTileSecondaryLabelColor")
    val animatedPartIconColor =
        animateColorAsState(
            if (iconOnlyActiveColor) colors.label else colors.icon,
            label = "BluetoothTilePartIconColor",
        )

    val activeDetails = bluetoothDeviceDetails.takeIf { tileState == STATE_ACTIVE }
    val resolvedMainArtwork = activeDetails?.mainArtwork ?: deviceArtwork
    val pages =
        remember(activeDetails?.hasBuds, activeDetails?.hasCase) {
            buildList {
                add(LunarisBluetoothTilePage.MAIN)
                if (activeDetails?.hasBuds == true) add(LunarisBluetoothTilePage.BUDS)
                if (activeDetails?.hasCase == true) add(LunarisBluetoothTilePage.CASE)
            }
        }

    if (pages.size <= 1) {
        LunarisBluetoothMainPage(
            label = label,
            secondaryLabel = secondaryLabel,
            iconProvider = iconProvider,
            deviceArtwork = resolvedMainArtwork,
            colors = colors,
            labelColor = { animatedLabelColor.value },
            secondaryLabelColor = { animatedSecondaryLabelColor.value },
            tileState = tileState,
            isVisible = isVisible,
            accessibilityUiState = accessibilityUiState,
            textScale = textScale,
            toggleClick = toggleClick,
            toggleInteractionSource = toggleInteractionSource,
            onLongClick = onLongClick,
            iconOnlyActiveColor = iconOnlyActiveColor,
            scale = scale,
            bottomPadding = 12.dp * scale,
            endPadding = 16.dp * scale,
            modifier = modifier,
        )
        return
    }

    val pagerState = rememberPagerState(pageCount = { pages.size })
    LaunchedEffect(pages.size) {
        if (pagerState.currentPage >= pages.size) {
            pagerState.scrollToPage((pages.size - 1).coerceAtLeast(0))
        }
    }

    val view = LocalView.current
    val layoutDirection = LocalLayoutDirection.current
    val scope = rememberCoroutineScope()
    val onTilePagerGestureStart = LocalQsTilePagerGestureStart.current
    val currentOnTilePagerSideSwipe by rememberUpdatedState(LocalQsTilePagerSideSwipe.current)
    val scrollBoundary =
        remember {
            LunarisBluetoothPagerScrollBoundary { currentOnTilePagerSideSwipe?.invoke() }
        }
    val previousLabel = stringResource(R.string.lunaris_qs_stack_previous)
    val nextLabel = stringResource(R.string.lunaris_qs_stack_next)
    val pageBottomPadding = 18.dp * scale
    val pageEndPadding = if (inTileStack) 18.dp * scale else 16.dp * scale

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .nestedScroll(scrollBoundary.connection)
                .motionEventSpy { event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        onTilePagerGestureStart?.invoke(
                            pagerState.currentPage == 0 &&
                                !pagerState.canScrollBackward &&
                                !pagerState.isScrollInProgress &&
                                (layoutDirection == LayoutDirection.Ltr ||
                                    !pagerState.canScrollForward),
                            true,
                        )
                    }
                }
                .pointerInput(view, pagerState, inTileStack, layoutDirection) {
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down =
                            awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Main,
                            )
                        scrollBoundary.scrolledThisGesture = false
                        val downPos = down.position
                        val wasScrollingAtDown = pagerState.isScrollInProgress
                        val canForwardAtDown = pagerState.canScrollForward
                        val canBackwardAtDown = pagerState.canScrollBackward
                        val isLtr = layoutDirection == LayoutDirection.Ltr
                        var decided = false
                        var disallow = true
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                        try {
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Final)
                                if (!decided) {
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                    if (change != null) {
                                        val dx = change.position.x - downPos.x
                                        val dy = change.position.y - downPos.y
                                        if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                                            decided = true
                                            val draggingForward = if (isLtr) dx < 0f else dx > 0f
                                            val isHorizontal = abs(dx) > abs(dy)
                                            val canPagerHandle =
                                                wasScrollingAtDown ||
                                                    (isHorizontal &&
                                                        ((draggingForward && canForwardAtDown) ||
                                                            (!draggingForward &&
                                                                canBackwardAtDown)))
                                            if (canPagerHandle) {
                                                view.parent?.requestDisallowInterceptTouchEvent(
                                                    true
                                                )
                                            } else {
                                                disallow = false
                                                if (
                                                    !change.isConsumed &&
                                                        !(inTileStack && !isHorizontal)
                                                ) {
                                                    view.parent?.requestDisallowInterceptTouchEvent(
                                                        false
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        } finally {
                            if (disallow) {
                                view.parent?.requestDisallowInterceptTouchEvent(false)
                            }
                        }
                    }
                }
                .semantics {
                    customActions = buildList {
                        if (pagerState.currentPage > 0) {
                            add(
                                CustomAccessibilityAction(previousLabel) {
                                    scope.launch {
                                        pagerState.animateScrollToPage(
                                            (pagerState.currentPage - 1).coerceAtLeast(0)
                                        )
                                    }
                                    true
                                }
                            )
                        }
                        if (pagerState.currentPage < pages.lastIndex) {
                            add(
                                CustomAccessibilityAction(nextLabel) {
                                    scope.launch {
                                        pagerState.animateScrollToPage(
                                            (pagerState.currentPage + 1).coerceAtMost(
                                                pages.lastIndex
                                            )
                                        )
                                    }
                                    true
                                }
                            )
                        }
                    }
                }
    ) {
        HorizontalPager(
            state = pagerState,
            key = { index -> pages.getOrElse(index) { LunarisBluetoothTilePage.MAIN } },
            overscrollEffect = null,
            modifier = Modifier.fillMaxSize(),
        ) { pageIndex ->
            when (pages.getOrElse(pageIndex) { LunarisBluetoothTilePage.MAIN }) {
                LunarisBluetoothTilePage.MAIN ->
                    LunarisBluetoothMainPage(
                        label = label,
                        secondaryLabel = secondaryLabel,
                        iconProvider = iconProvider,
                        deviceArtwork = resolvedMainArtwork,
                        colors = colors,
                        labelColor = { animatedLabelColor.value },
                        secondaryLabelColor = { animatedSecondaryLabelColor.value },
                        tileState = tileState,
                        isVisible = isVisible,
                        accessibilityUiState = accessibilityUiState,
                        textScale = textScale,
                        toggleClick = toggleClick,
                        toggleInteractionSource = toggleInteractionSource,
                        onLongClick = onLongClick,
                        iconOnlyActiveColor = iconOnlyActiveColor,
                        scale = scale,
                        bottomPadding = pageBottomPadding,
                        endPadding = pageEndPadding,
                        modifier = Modifier.fillMaxSize(),
                    )
                LunarisBluetoothTilePage.BUDS ->
                    LunarisBluetoothBudsPage(
                        leftBud = activeDetails?.leftBud,
                        rightBud = activeDetails?.rightBud,
                        labelColor = { animatedLabelColor.value },
                        secondaryLabelColor = { animatedSecondaryLabelColor.value },
                        partIconColor = { animatedPartIconColor.value },
                        isVisible = isVisible,
                        textScale = textScale,
                        scale = scale,
                        bottomPadding = pageBottomPadding,
                        dualEndPadding = if (inTileStack) 18.dp * scale else 12.dp * scale,
                        singleEndPadding = pageEndPadding,
                        modifier = Modifier.fillMaxSize(),
                    )
                LunarisBluetoothTilePage.CASE ->
                    activeDetails?.caseBattery?.let { casePart ->
                        LunarisBluetoothSinglePartPage(
                            title = stringResource(R.string.ax_dynamic_bar_earbuds_case),
                            part = casePart,
                            fallbackIconRes = R.drawable.dynamic_island_earbuds_case,
                            mirrorFallback = false,
                            labelColor = { animatedLabelColor.value },
                            secondaryLabelColor = { animatedSecondaryLabelColor.value },
                            partIconColor = { animatedPartIconColor.value },
                            isVisible = isVisible,
                            textScale = textScale,
                            scale = scale,
                            bottomPadding = pageBottomPadding,
                            endPadding = pageEndPadding,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
            }
        }

        Row(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp * scale),
            horizontalArrangement = Arrangement.spacedBy(4.dp * scale),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(pages.size) { index ->
                val selected = index == pagerState.currentPage
                Box(
                    Modifier.size(if (selected) 5.dp * scale else 4.dp * scale).drawBehind {
                        drawCircle(
                            animatedLabelColor.value.copy(alpha = if (selected) 1f else 0.38f)
                        )
                    }
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun LunarisBluetoothMainPage(
    label: String,
    secondaryLabel: String?,
    iconProvider: Context.() -> Icon,
    deviceArtwork: Drawable?,
    colors: TileColors,
    labelColor: () -> Color,
    secondaryLabelColor: () -> Color,
    tileState: Int,
    isVisible: () -> Boolean,
    accessibilityUiState: AccessibilityUiState?,
    textScale: () -> Float,
    toggleClick: (() -> Unit)?,
    toggleInteractionSource: MutableInteractionSource?,
    onLongClick: (() -> Unit)?,
    iconOnlyActiveColor: Boolean,
    scale: Float,
    bottomPadding: Dp,
    endPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val longPressLabel = if (onLongClick != null) longPressLabelSettings() else null
    val focusBorderColor = MaterialTheme.colorScheme.secondary
    val iconShape = RoundedCornerShape(12.dp)

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(
                    start = 16.dp * scale,
                    top = 12.dp * scale,
                    end = endPadding,
                    bottom = bottomPadding,
                ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier.fillMaxWidth().weight(1f).thenIf(toggleClick != null) {
                    Modifier.borderOnFocus(color = focusBorderColor, iconShape.topEnd)
                        .combinedClickable(
                            interactionSource = toggleInteractionSource,
                            onClick = toggleClick!!,
                            onLongClick = onLongClick,
                            onLongClickLabel = longPressLabel,
                            hapticFeedbackEnabled = false,
                        )
                },
            contentAlignment = Alignment.Center,
        ) {
            if (deviceArtwork != null) {
                Image(
                    painter = rememberDrawablePainter(deviceArtwork),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(8.dp * scale),
                )
            } else {
                SmallTileContent(
                    iconProvider = iconProvider,
                    color =
                        if (iconOnlyActiveColor && tileState == STATE_ACTIVE) {
                            colors.outline
                        } else {
                            colors.icon
                        },
                    size = { 36.dp * scale },
                )
            }
        }
        Spacer(Modifier.height(8.dp * scale))
        Column(
            modifier = Modifier.fillMaxWidth().bounceScale(TransformOrigin(.5f, 1f), textScale),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp * scale),
        ) {
            TileLabel(
                text = label,
                style =
                    MaterialTheme.typography.titleSmallEmphasized.copy(
                        textAlign = TextAlign.Center
                    ),
                color = labelColor,
                isVisible = isVisible,
            )
            if (!secondaryLabel.isNullOrEmpty()) {
                TileLabel(
                    text = secondaryLabel,
                    style = MaterialTheme.typography.labelMedium.copy(textAlign = TextAlign.Center),
                    color = secondaryLabelColor,
                    isVisible = isVisible,
                    modifier =
                        Modifier.thenIf(
                            accessibilityUiState?.stateDescription?.contains(secondaryLabel) == true
                        ) {
                            Modifier.clearAndSetSemantics {}
                        },
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun LunarisBluetoothBudsPage(
    leftBud: LunarisQsBluetoothPart?,
    rightBud: LunarisQsBluetoothPart?,
    labelColor: () -> Color,
    secondaryLabelColor: () -> Color,
    partIconColor: () -> Color,
    isVisible: () -> Boolean,
    textScale: () -> Float,
    scale: Float,
    bottomPadding: Dp,
    dualEndPadding: Dp,
    singleEndPadding: Dp,
    modifier: Modifier = Modifier,
) {
    if (leftBud != null && rightBud != null) {
        Row(
            modifier =
                modifier
                    .fillMaxSize()
                    .padding(
                        start = 12.dp * scale,
                        top = 12.dp * scale,
                        end = dualEndPadding,
                        bottom = bottomPadding,
                    ),
            horizontalArrangement = Arrangement.spacedBy(8.dp * scale),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LunarisBluetoothBudColumn(
                shortLabel = "L",
                spokenLabel = stringResource(R.string.ax_dynamic_bar_left_earbud),
                part = leftBud,
                mirrorFallback = false,
                labelColor = labelColor,
                secondaryLabelColor = secondaryLabelColor,
                partIconColor = partIconColor,
                textScale = textScale,
                scale = scale,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            LunarisBluetoothBudColumn(
                shortLabel = "R",
                spokenLabel = stringResource(R.string.ax_dynamic_bar_right_earbud),
                part = rightBud,
                mirrorFallback = true,
                labelColor = labelColor,
                secondaryLabelColor = secondaryLabelColor,
                partIconColor = partIconColor,
                textScale = textScale,
                scale = scale,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    } else {
        val singleBud = leftBud ?: rightBud ?: return
        val isRight = leftBud == null
        LunarisBluetoothSinglePartPage(
            title =
                stringResource(
                    if (isRight) R.string.ax_dynamic_bar_right_earbud
                    else R.string.ax_dynamic_bar_left_earbud
                ),
            part = singleBud,
            fallbackIconRes = R.drawable.dynamic_island_earbud,
            mirrorFallback = isRight,
            labelColor = labelColor,
            secondaryLabelColor = secondaryLabelColor,
            partIconColor = partIconColor,
            isVisible = isVisible,
            textScale = textScale,
            scale = scale,
            bottomPadding = bottomPadding,
            endPadding = singleEndPadding,
            modifier = modifier,
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun LunarisBluetoothBudColumn(
    shortLabel: String,
    spokenLabel: String,
    part: LunarisQsBluetoothPart,
    mirrorFallback: Boolean,
    labelColor: () -> Color,
    secondaryLabelColor: () -> Color,
    partIconColor: () -> Color,
    textScale: () -> Float,
    scale: Float,
    modifier: Modifier = Modifier,
) {
    val chargingLabel = stringResource(R.string.lunaris_bar_charging)
    val accessibilityText =
        if (part.isCharging) "$spokenLabel, ${part.batteryLevel}%, $chargingLabel"
        else "$spokenLabel, ${part.batteryLevel}%"

    Column(
        modifier =
            modifier.semantics(mergeDescendants = true) { contentDescription = accessibilityText },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LunarisBluetoothPartIcon(
            artwork = part.artwork,
            fallbackIconRes = R.drawable.dynamic_island_earbud,
            mirrorFallback = mirrorFallback,
            tint = partIconColor(),
            fallbackSize = 32.dp * scale,
            artworkPadding = 4.dp * scale,
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        Spacer(Modifier.height(6.dp * scale))
        Column(
            modifier = Modifier.fillMaxWidth().bounceScale(TransformOrigin(.5f, 1f), textScale),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp * scale),
        ) {
            Text(
                text = shortLabel,
                style =
                    MaterialTheme.typography.titleSmallEmphasized.copy(
                        textAlign = TextAlign.Center
                    ),
                color = labelColor(),
                maxLines = 1,
                softWrap = false,
            )
            LunarisBluetoothBatteryRow(
                level = part.batteryLevel,
                isCharging = part.isCharging,
                color = secondaryLabelColor(),
                style = MaterialTheme.typography.labelMedium,
                iconSize = 12.dp * scale,
                scale = scale,
            )
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun LunarisBluetoothSinglePartPage(
    title: String,
    part: LunarisQsBluetoothPart,
    fallbackIconRes: Int,
    mirrorFallback: Boolean,
    labelColor: () -> Color,
    secondaryLabelColor: () -> Color,
    partIconColor: () -> Color,
    isVisible: () -> Boolean,
    textScale: () -> Float,
    scale: Float,
    bottomPadding: Dp,
    endPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val chargingLabel = stringResource(R.string.lunaris_bar_charging)
    val accessibilityText =
        if (part.isCharging) "$title, ${part.batteryLevel}%, $chargingLabel"
        else "$title, ${part.batteryLevel}%"

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .semantics(mergeDescendants = true) { contentDescription = accessibilityText }
                .padding(
                    start = 16.dp * scale,
                    top = 12.dp * scale,
                    end = endPadding,
                    bottom = bottomPadding,
                ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LunarisBluetoothPartIcon(
            artwork = part.artwork,
            fallbackIconRes = fallbackIconRes,
            mirrorFallback = mirrorFallback,
            tint = partIconColor(),
            fallbackSize = 36.dp * scale,
            artworkPadding = 8.dp * scale,
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        Spacer(Modifier.height(8.dp * scale))
        Column(
            modifier = Modifier.fillMaxWidth().bounceScale(TransformOrigin(.5f, 1f), textScale),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp * scale),
        ) {
            TileLabel(
                text = title,
                style =
                    MaterialTheme.typography.titleSmallEmphasized.copy(
                        textAlign = TextAlign.Center
                    ),
                color = labelColor,
                isVisible = isVisible,
            )
            LunarisBluetoothBatteryRow(
                level = part.batteryLevel,
                isCharging = part.isCharging,
                color = secondaryLabelColor(),
                style = MaterialTheme.typography.labelMedium,
                iconSize = 13.dp * scale,
                scale = scale,
            )
        }
    }
}

@Composable
private fun LunarisBluetoothPartIcon(
    artwork: Drawable?,
    fallbackIconRes: Int,
    mirrorFallback: Boolean,
    tint: Color,
    fallbackSize: Dp,
    artworkPadding: Dp,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (artwork != null) {
            Image(
                painter = rememberDrawablePainter(artwork),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(artworkPadding),
            )
        } else {
            MaterialIcon(
                painter = painterResource(fallbackIconRes),
                contentDescription = null,
                tint = tint,
                modifier =
                    Modifier.size(fallbackSize).graphicsLayer {
                        if (mirrorFallback) scaleX = -1f
                    },
            )
        }
    }
}

@Composable
private fun LunarisBluetoothBatteryRow(
    level: Int,
    isCharging: Boolean,
    color: Color,
    style: TextStyle,
    iconSize: Dp,
    scale: Float,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp * scale, Alignment.CenterHorizontally),
    ) {
        if (isCharging) {
            MaterialIcon(
                imageVector = Icons.Filled.Bolt,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(iconSize),
            )
        }
        Text(
            text = "$level%",
            style = style.copy(fontFeatureSettings = "tnum", textAlign = TextAlign.Center),
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private class LunarisBluetoothPagerScrollBoundary(
    private val onSideSwipe: () -> Unit,
) {
    var scrolledThisGesture = false
    val connection =
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (consumed.x != 0f) {
                    scrolledThisGesture = true
                }
                return if (scrolledThisGesture && available.x != 0f) {
                    Offset(available.x, 0f)
                } else {
                    Offset.Zero
                }
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (scrolledThisGesture || abs(available.x) > abs(available.y)) {
                    onSideSwipe()
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(
                consumed: Velocity,
                available: Velocity,
            ): Velocity {
                if (consumed.x != 0f) {
                    scrolledThisGesture = true
                }
                val absorb = scrolledThisGesture && available.x != 0f
                scrolledThisGesture = false
                return if (absorb) Velocity(available.x, 0f) else Velocity.Zero
            }
        }
}
