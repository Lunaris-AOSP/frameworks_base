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

import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.android.compose.animation.scene.ContentScope
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.qs.LunarisQsMotion
import com.android.systemui.qs.composefragment.viewmodel.QSFragmentComposeViewModel
import com.android.systemui.qs.panels.shared.model.AxQsLayout
import com.android.systemui.qs.panels.ui.media.LunarisSplitQsMediaPage
import com.android.systemui.qs.panels.ui.viewmodel.AxMediaViewModel
import com.android.systemui.qs.panels.ui.viewmodel.AxQsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel
import com.android.systemui.res.R
import com.android.systemui.shade.ui.composable.ShadeHeader
import com.android.systemui.volume.panel.component.volume.slider.ui.viewmodel.AudioStreamSliderViewModel
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal enum class LunarisSplitQsPage(val index: Int, val editLayout: AxQsLayout?) {
    MAIN(0, AxQsLayout.QS),
    MEDIA(1, null),
    NETWORK(2, AxQsLayout.QS_NETWORK),
    CUSTOM(3, AxQsLayout.QS_CUSTOM);

    companion object {
        fun fromIndex(index: Int): LunarisSplitQsPage =
            entries.getOrElse(index.coerceIn(0, entries.lastIndex)) { MAIN }
    }
}

private val SplitPageRailWidth = 36.dp

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ContentScope.LunarisSplitQsPager(
    pagerState: PagerState,
    viewModel: QSFragmentComposeViewModel,
    toolbarViewModel: ToolbarViewModel,
    axQsViewModel: AxQsViewModel,
    mediaViewModel: AxMediaViewModel,
    brightnessSliderViewModel: BrightnessSliderViewModel,
    volumeSliderViewModel: AudioStreamSliderViewModel?,
    mainScrollState: ScrollState,
    headerInOverlay: Boolean,
    topPadding: Dp,
    listening: () -> Boolean,
    holdExpandedContent: () -> Boolean,
    panelSwipeProgress: () -> Float,
    panelSwipeOverscroll: () -> Float = { 0f },
    panelSwipeMidLag: () -> Float = { 0f },
    panelSwipeTailLag: () -> Float = { 0f },
    panelSwipeFromQs: () -> Boolean,
    expansionFromLeft: () -> Boolean,
    animationResetSequence: () -> Int,
    onEditPage: (AxQsLayout) -> Unit,
    onActiveScrollStateChanged: (ScrollState?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val networkScrollState = rememberScrollState()
    val customScrollState = rememberScrollState()
    val onScrollGestureStart = LocalQsScrollGestureStart.current
    val coroutineScope = rememberCoroutineScope()
    val view = LocalView.current
    val safeTopInset =
        maxOf(
            WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
            WindowInsets.displayCutout.asPaddingValues().calculateTopPadding(),
        )

    LaunchedEffect(pagerState, mainScrollState, networkScrollState, customScrollState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            val activeState =
                when (LunarisSplitQsPage.fromIndex(page)) {
                    LunarisSplitQsPage.MAIN -> mainScrollState
                    LunarisSplitQsPage.MEDIA -> null
                    LunarisSplitQsPage.NETWORK -> networkScrollState
                    LunarisSplitQsPage.CUSTOM -> customScrollState
                }
            onActiveScrollStateChanged(activeState)
        }
    }

    var railPressed by remember { mutableStateOf(false) }
    var railScrollJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(viewModel.isQsVisibleAndAnyShadeExpanded) {
        if (!viewModel.isQsVisibleAndAnyShadeExpanded) {
            railPressed = false
            railScrollJob?.cancel()
            railScrollJob = null
            if (pagerState.currentPage != 0 || pagerState.currentPageOffsetFraction != 0f) {
                pagerState.scrollToPage(0)
            }
            mainScrollState.scrollTo(0)
            networkScrollState.scrollTo(0)
            customScrollState.scrollTo(0)
        }
    }

    val flingBehavior =
        PagerDefaults.flingBehavior(
            state = pagerState,
            snapPositionalThreshold = 0.24f,
            snapAnimationSpec =
                spring(
                    dampingRatio = 0.86f,
                    stiffness = 420f,
                ),
        )

    val isPagerDragged by pagerState.interactionSource.collectIsDraggedAsState()
    val isTransitioningPages by remember(pagerState) {
        derivedStateOf { abs(pagerState.currentPageOffsetFraction) > 0.06f }
    }
    val zoomOutTarget = if (railPressed || isPagerDragged || isTransitioningPages) 1f else 0f
    val zoomOutProgressState =
        animateFloatAsState(
            targetValue = zoomOutTarget,
            animationSpec =
                if (zoomOutTarget > 0.5f) {
                    spring(dampingRatio = 0.86f, stiffness = 480f)
                } else {
                    spring(dampingRatio = 0.80f, stiffness = 340f)
                },
            label = "SplitQsPageZoomOut",
        )
    val railPopProgressState =
        animateFloatAsState(
            targetValue = if (railPressed) 1f else 0f,
            animationSpec =
                spring(
                    dampingRatio = if (railPressed) 0.64f else 0.82f,
                    stiffness = if (railPressed) 520f else 380f,
                ),
            label = "SplitQsRailPop",
        )

    Box(modifier = modifier.fillMaxSize()) {
        val sidePadding = axQsViewModel.spacing.sidePadding.dp
        val pageIndicatorOnLeft = axQsViewModel.splitQsPageIndicatorOnLeft
        val railInwardSign = if (pageIndicatorOnLeft) 1f else -1f
        val zoomPivotX = if (pageIndicatorOnLeft) 0.42f else 0.58f
        val verticalPagerEdges =
            remember(pagerState) {
                {
                    (pagerState.currentPage == 0 && !pagerState.canScrollBackward) to
                        (pagerState.currentPage >= pagerState.pageCount - 1 &&
                            !pagerState.canScrollForward)
                }
            }
        CompositionLocalProvider(LocalOnePlusQsVerticalPagerEdges provides verticalPagerEdges) {
            VerticalPager(
                state = pagerState,
                beyondViewportPageCount = LunarisSplitQsPage.entries.lastIndex,
                flingBehavior = flingBehavior,
                overscrollEffect = null,
                modifier = Modifier.fillMaxSize().onePlusVerticalPagerEdgeOverscroll(pagerState),
            ) { pageIndex ->
            val page = LunarisSplitQsPage.fromIndex(pageIndex)
            val iconPivotY = 0.38f + pageIndex * 0.08f
            val isPageVisible = {
                val exactPage = pagerState.currentPage + pagerState.currentPageOffsetFraction
                abs(exactPage - pageIndex) < 0.98f
            }
            val pageListening = { listening() && isPageVisible() }
            val pageModifier =
                Modifier.fillMaxSize().graphicsLayer {
                    val zoomOut = zoomOutProgressState.value
                    val pageOffset =
                        (pagerState.currentPage - pageIndex) + pagerState.currentPageOffsetFraction
                    val absOffset = abs(pageOffset).coerceIn(0f, 1f)
                    val eased = FastOutSlowInEasing.transform(absOffset)
                    val overviewScale = lerp(1f, 0.82f, zoomOut)
                    val transitionScale = lerp(1f, 0.90f, eased)
                    val scale = overviewScale * transitionScale
                    val overviewAlpha = lerp(1f, 0.82f, zoomOut)
                    val transitionAlpha = (1f - eased * 1.15f).coerceIn(0f, 1f)
                    scaleX = scale
                    scaleY = scale
                    alpha = overviewAlpha * transitionAlpha
                    translationX = railInwardSign * 10.dp.toPx() * zoomOut
                    translationY = pageOffset * size.height * 0.08f
                    transformOrigin =
                        TransformOrigin(
                            lerp(0.5f, zoomPivotX, zoomOut),
                            lerp(0.5f, iconPivotY, zoomOut),
                        )
                }

            when (page) {
                LunarisSplitQsPage.MAIN -> {
                    Box(
                        modifier =
                            pageModifier
                                .padding(top = topPadding)
                                .splitQsPageScrollBoundary(mainScrollState, onScrollGestureStart)
                    ) {
                        AxQsMixedGrid(
                            headerInOverlay = headerInOverlay,
                            viewModel = viewModel,
                            toolbarViewModel = toolbarViewModel,
                            axQsViewModel = axQsViewModel,
                            mediaViewModel = mediaViewModel,
                            qqs = false,
                            listening = pageListening,
                            brightnessSliderViewModel = brightnessSliderViewModel,
                            volumeSliderViewModel = volumeSliderViewModel,
                            scrollState = mainScrollState,
                            sharedLayout = false,
                            holdExpandedContent = holdExpandedContent,
                            panelSwipeProgress = panelSwipeProgress,
                            panelSwipeOverscroll = panelSwipeOverscroll,
                            panelSwipeMidLag = panelSwipeMidLag,
                            panelSwipeTailLag = panelSwipeTailLag,
                            panelSwipeFromQs = panelSwipeFromQs,
                            expansionFromLeft = expansionFromLeft,
                            animationResetSequence = animationResetSequence,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                LunarisSplitQsPage.MEDIA -> {
                    val currentPanelSwipeProgress by rememberUpdatedState(panelSwipeProgress)
                    val mediaVisible by remember(viewModel, pagerState) {
                        derivedStateOf {
                            viewModel.isQsVisibleAndAnyShadeExpanded &&
                                !viewModel.isEditing &&
                                abs(pagerState.currentPage - LunarisSplitQsPage.MEDIA.index) <= 1
                        }
                    }
                    val mediaSelected by remember(viewModel, pagerState) {
                        derivedStateOf {
                            mediaVisible &&
                                pagerState.currentPage == LunarisSplitQsPage.MEDIA.index
                        }
                    }
                    val mediaPlaying by remember(viewModel, pagerState, axQsViewModel) {
                        derivedStateOf {
                            mediaSelected &&
                                viewModel.panelExpansionFraction >= 1f &&
                                currentPanelSwipeProgress() < 0f &&
                                !pagerState.isScrollInProgress &&
                                !railPressed &&
                                !axQsViewModel.isShadeBeingDragged
                        }
                    }
                    Box(
                        modifier =
                            Modifier.fillMaxSize()
                                .graphicsLayer {
                                    val zoomOut = zoomOutProgressState.value
                                    val pageOffset =
                                        (pagerState.currentPage - pageIndex) +
                                            pagerState.currentPageOffsetFraction
                                    val absOffset = abs(pageOffset).coerceIn(0f, 1f)
                                    val eased = FastOutSlowInEasing.transform(absOffset)
                                    val overviewScale = lerp(1f, 0.82f, zoomOut)
                                    val transitionScale = lerp(1f, 0.90f, eased)
                                    val pageScale = overviewScale * transitionScale
                                    val overviewAlpha = lerp(1f, 0.82f, zoomOut)
                                    val pageAlpha =
                                        overviewAlpha * (1f - eased * 1.15f).coerceIn(0f, 1f)
                                    val expansion = viewModel.panelExpansionFraction.coerceIn(0f, 1f)
                                    val dismissScale = lerp(0.86f, 1f, expansion)
                                    val dismissAlpha =
                                        ((expansion - 0.2f) / 0.8f).coerceIn(0f, 1f)
                                    val swipe = panelSwipeProgress()
                                    val overscroll = panelSwipeOverscroll()
                                    val midLag = panelSwipeMidLag()
                                    val tailLag = panelSwipeTailLag()
                                    val stretch = LunarisQsMotion.panelJellyStretch(midLag, tailLag, overscroll, 0.5f)
                                    scaleX = pageScale * dismissScale *
                                        LunarisQsMotion.panelJellyScaleX(stretch)
                                    scaleY = pageScale * dismissScale *
                                        LunarisQsMotion.panelJellyScaleY(stretch)
                                    alpha = pageAlpha * dismissAlpha
                                    val swipeTranslationX =
                                        if (midLag != 0f || tailLag != 0f || overscroll != 0f) {
                                            LunarisQsMotion.panelTileLagOffset(
                                                midLag, tailLag, overscroll, 0.5f, size.width
                                            )
                                        } else 0f
                                    translationX =
                                        swipeTranslationX + railInwardSign * 10.dp.toPx() * zoomOut
                                    translationY =
                                        pageOffset * size.height * 0.08f -
                                            (1f - expansion) * 32.dp.toPx()
                                    transformOrigin =
                                        TransformOrigin(
                                            lerp(0.5f, zoomPivotX, zoomOut),
                                            lerp(0.5f, iconPivotY, zoomOut),
                                        )
                                }
                                .padding(
                                    start = sidePadding,
                                    end = sidePadding,
                                    top = safeTopInset + 16.dp,
                                    bottom = 24.dp,
                                )
                    ) {
                        LunarisSplitQsMediaPage(
                            viewModel = mediaViewModel,
                            mediaViewModelFactory = viewModel.mediaViewModelFactory,
                            volumeSliderViewModel = volumeSliderViewModel,
                            visible = mediaVisible,
                            selected = mediaSelected,
                            playing = mediaPlaying,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                LunarisSplitQsPage.NETWORK -> {
                    Box(
                        modifier =
                            pageModifier.splitQsPageScrollBoundary(
                                networkScrollState,
                                onScrollGestureStart,
                            )
                    ) {
                        AxQsMixedGrid(
                            headerInOverlay = true,
                            viewModel = viewModel,
                            toolbarViewModel = toolbarViewModel,
                            axQsViewModel = axQsViewModel,
                            mediaViewModel = mediaViewModel,
                            qqs = false,
                            listening = pageListening,
                            brightnessSliderViewModel = brightnessSliderViewModel,
                            volumeSliderViewModel = volumeSliderViewModel,
                            scrollState = networkScrollState,
                            sharedLayout = false,
                            holdExpandedContent = holdExpandedContent,
                            panelSwipeProgress = panelSwipeProgress,
                            panelSwipeOverscroll = panelSwipeOverscroll,
                            panelSwipeMidLag = panelSwipeMidLag,
                            panelSwipeTailLag = panelSwipeTailLag,
                            panelSwipeFromQs = panelSwipeFromQs,
                            expansionFromLeft = expansionFromLeft,
                            animationResetSequence = animationResetSequence,
                            layoutOverride = AxQsLayout.QS_NETWORK,
                            modifier = Modifier.fillMaxSize().padding(top = topPadding),
                        )
                        SplitPageQuickEditButton(
                            onClick = { onEditPage(AxQsLayout.QS_NETWORK) },
                            modifier =
                                Modifier.align(Alignment.TopEnd)
                                    .padding(
                                        top = safeTopInset + 8.dp,
                                        end = sidePadding,
                                    ),
                        )
                    }
                }
                LunarisSplitQsPage.CUSTOM -> {
                    Box(
                        modifier =
                            pageModifier.splitQsPageScrollBoundary(
                                customScrollState,
                                onScrollGestureStart,
                            )
                    ) {
                        AxQsMixedGrid(
                            headerInOverlay = true,
                            viewModel = viewModel,
                            toolbarViewModel = toolbarViewModel,
                            axQsViewModel = axQsViewModel,
                            mediaViewModel = mediaViewModel,
                            qqs = false,
                            listening = pageListening,
                            brightnessSliderViewModel = brightnessSliderViewModel,
                            volumeSliderViewModel = volumeSliderViewModel,
                            scrollState = customScrollState,
                            sharedLayout = false,
                            holdExpandedContent = holdExpandedContent,
                            panelSwipeProgress = panelSwipeProgress,
                            panelSwipeOverscroll = panelSwipeOverscroll,
                            panelSwipeMidLag = panelSwipeMidLag,
                            panelSwipeTailLag = panelSwipeTailLag,
                            panelSwipeFromQs = panelSwipeFromQs,
                            expansionFromLeft = expansionFromLeft,
                            animationResetSequence = animationResetSequence,
                            layoutOverride = AxQsLayout.QS_CUSTOM,
                            modifier = Modifier.fillMaxSize().padding(top = topPadding),
                        )
                        SplitPageQuickEditButton(
                            onClick = { onEditPage(AxQsLayout.QS_CUSTOM) },
                            modifier =
                                Modifier.align(Alignment.TopEnd)
                                    .padding(
                                        top = safeTopInset + 8.dp,
                                        end = sidePadding,
                                    ),
                        )
                    }
                }
            }
        }
        }

        LunarisSplitQsPageRail(
            pagerState = pagerState,
            onLeft = pageIndicatorOnLeft,
            railPopProgress = { railPopProgressState.value },
            panelExpansion = { viewModel.panelExpansionFraction },
            panelSwipeProgress = panelSwipeProgress,
            onPressedChanged = { pressed -> railPressed = pressed },
            onSelectPage = { targetIndex ->
                if (targetIndex != pagerState.targetPage) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                railScrollJob?.cancel()
                railScrollJob =
                    coroutineScope.launch {
                        pagerState.animateScrollToPage(
                            page = targetIndex,
                            animationSpec =
                                spring(
                                    dampingRatio = 0.88f,
                                    stiffness = 460f,
                                ),
                        )
                    }
            },
            modifier =
                if (pageIndicatorOnLeft) {
                    Modifier.align(AbsoluteAlignment.CenterLeft).absolutePadding(left = 2.dp)
                } else {
                    Modifier.align(AbsoluteAlignment.CenterRight).absolutePadding(right = 2.dp)
                },
        )
    }
}

private class SplitPageScrollBoundaryState(private val scrollState: ScrollState) {
    private var gestureStartScrollValue = 0
    private var innerScrolledThisGesture = false

    fun onTouchDown() {
        gestureStartScrollValue = scrollState.value
        innerScrolledThisGesture = false
    }

    val connection =
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (scrollState.value != gestureStartScrollValue) {
                    innerScrolledThisGesture = true
                }
                return if (innerScrolledThisGesture && available.y != 0f) {
                    Offset(0f, available.y)
                } else {
                    Offset.Zero
                }
            }

            override suspend fun onPostFling(
                consumed: Velocity,
                available: Velocity,
            ): Velocity {
                if (scrollState.value != gestureStartScrollValue) {
                    innerScrolledThisGesture = true
                }
                val absorb = innerScrolledThisGesture && available.y != 0f
                innerScrolledThisGesture = false
                return if (absorb) Velocity(0f, available.y) else Velocity.Zero
            }
        }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Modifier.splitQsPageScrollBoundary(
    scrollState: ScrollState,
    onGestureStart: ((ScrollState) -> Unit)?,
): Modifier {
    val currentOnGestureStart by rememberUpdatedState(onGestureStart)
    val state = remember(scrollState) { SplitPageScrollBoundaryState(scrollState) }
    return this
        .nestedScroll(state.connection)
        .motionEventSpy { event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                state.onTouchDown()
                currentOnGestureStart?.invoke(scrollState)
            }
        }
}

@Composable
private fun SplitPageQuickEditButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val editDescription = stringResource(R.string.accessibility_quick_settings_edit)
    Box(
        modifier =
            modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(AxTileDefaults.backgroundColor())
                .clickable(role = Role.Button, onClick = onClick)
                .semantics {
                    contentDescription = editDescription
                    role = Role.Button
                },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Edit,
            contentDescription = null,
            tint = ShadeHeader.Colors.textColor,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun LunarisSplitQsPageRail(
    pagerState: PagerState,
    onLeft: Boolean,
    railPopProgress: () -> Float,
    panelExpansion: () -> Float,
    panelSwipeProgress: () -> Float,
    onPressedChanged: (Boolean) -> Unit,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val currentOnPressedChanged by rememberUpdatedState(onPressedChanged)
    val currentOnSelectPage by rememberUpdatedState(onSelectPage)
    val pageLabels =
        listOf(
            stringResource(R.string.lunaris_qs_page_main),
            stringResource(R.string.lunaris_qs_page_media),
            stringResource(R.string.lunaris_qs_page_network),
            stringResource(R.string.lunaris_qs_page_custom),
        )
    var railHeightPx by remember { mutableIntStateOf(0) }

    Column(
        modifier =
            modifier
                .width(SplitPageRailWidth)
                .onSizeChanged { railHeightPx = it.height }
                .pointerInput(pagerState, view) {
                    awaitEachGesture {
                        val down =
                            awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial,
                            )
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                        currentOnPressedChanged(true)
                        try {
                            fun indexForY(y: Float): Int {
                                if (railHeightPx <= 0) return 0
                                val fraction = (y / railHeightPx.toFloat()).coerceIn(0f, 0.999f)
                                return (fraction * LunarisSplitQsPage.entries.size)
                                    .toInt()
                                    .coerceIn(0, LunarisSplitQsPage.entries.lastIndex)
                            }
                            var lastTarget = indexForY(down.position.y)
                            if (lastTarget == pagerState.targetPage) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                            currentOnSelectPage(lastTarget)
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull() ?: break
                                if (!change.pressed) {
                                    break
                                }
                                change.consume()
                                val target = indexForY(change.position.y)
                                if (target != lastTarget) {
                                    lastTarget = target
                                    currentOnSelectPage(target)
                                }
                            }
                        } finally {
                            currentOnPressedChanged(false)
                            view.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                    }
                }
                .graphicsLayer {
                    val exactPage = pagerState.currentPage + pagerState.currentPageOffsetFraction
                    val visibility = maxOf(exactPage.coerceIn(0f, 1f), railPopProgress())
                    val expansionAlpha = ((panelExpansion() - 0.15f) / 0.85f).coerceIn(0f, 1f)
                    val swipe = panelSwipeProgress()
                    val swipeAlpha =
                        if (swipe < 0f) 1f else ((swipe - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    alpha = lerp(0.42f, 1f, visibility) * expansionAlpha * swipeAlpha
                },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
    ) {
        LunarisSplitQsPage.entries.forEach { page ->
            val label = pageLabels[page.index]
            Box(
                modifier =
                    Modifier.size(28.dp)
                        .graphicsLayer {
                            val exactPage =
                                pagerState.currentPage + pagerState.currentPageOffsetFraction
                            val pop = railPopProgress()
                            val delta = page.index - exactPage
                            val distance = abs(delta).coerceIn(0f, 1f)
                            val focus = FastOutSlowInEasing.transform(1f - distance)
                            val activeScale = lerp(1.28f, 1.62f, pop)
                            val inactiveScale = lerp(0.82f, 0.86f, pop)
                            val scale = lerp(inactiveScale, activeScale, focus)
                            scaleX = scale
                            scaleY = scale
                            alpha = lerp(0.45f, 1f, focus)
                            val inwardSign = if (onLeft) 1f else -1f
                            translationX =
                                inwardSign * lerp(2.dp.toPx(), 11.dp.toPx(), pop) * focus
                            translationY =
                                sign(delta) * 4.dp.toPx() * pop * (1f - focus)
                        }
                        .semantics {
                            contentDescription = label
                            role = Role.Tab
                            selected = pagerState.currentPage == page.index
                        },
                contentAlignment = Alignment.Center,
            ) {
                when (page) {
                    LunarisSplitQsPage.MAIN ->
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    LunarisSplitQsPage.MEDIA ->
                        Icon(
                            imageVector = Icons.Filled.MusicNote,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(17.dp),
                        )
                    LunarisSplitQsPage.NETWORK ->
                        Icon(
                            imageVector = Icons.Filled.WifiTethering,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(17.dp),
                        )
                    LunarisSplitQsPage.CUSTOM ->
                        Box(
                            modifier =
                                Modifier.size(13.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                        )
                }
            }
        }
    }
}
