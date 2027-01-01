/*
 * Copyright (C) 2024 The Android Open Source Project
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

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.android.systemui.qs.composefragment.mist

import android.content.Intent
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.qs.composefragment.SceneKeys

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.os.Bundle
import android.os.Trace
import android.provider.Settings
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.approachLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.util.fastRoundToInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.android.app.tracing.coroutines.launchTraced
import com.android.axion.blur.LocalAxBlurEnabled
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.MutableSceneTransitionLayoutState
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.SceneTransitionLayout
import com.android.compose.animation.scene.SceneTransitionLayoutState
import com.android.compose.animation.scene.TransitionKey
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.rememberMutableSceneTransitionLayoutState
import com.android.compose.animation.scene.transitions
import com.android.compose.modifiers.height
import com.android.compose.modifiers.padding
import com.android.compose.modifiers.thenIf
import com.android.compose.theme.PlatformTheme
import com.android.mechanics.GestureContext
import com.android.systemui.Dumpable
import com.android.systemui.Flags
import com.android.systemui.Flags.notificationShadeBlur
import com.android.systemui.animation.DialogTransitionAnimator
import com.android.systemui.brightness.ui.compose.BrightnessSliderContainer
import com.android.systemui.brightness.ui.compose.ContainerColors
import com.android.systemui.compose.modifiers.sysUiResTagContainer
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dump.DumpManager
import com.android.systemui.initOnBackPressedDispatcherOwner
import com.android.systemui.keyboard.shortcut.ui.composable.InteractionsConfig
import com.android.systemui.keyboard.shortcut.ui.composable.ProvideShortcutHelperIndication
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.lifecycle.setSnapshotBinding
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.plugins.qs.QS
import com.android.systemui.plugins.qs.QSContainerController
import com.android.systemui.qs.composefragment.SceneKeys.QuickQuickSettings
import com.android.systemui.qs.composefragment.SceneKeys.QuickSettings
import com.android.systemui.qs.composefragment.SceneKeys.debugName
import com.android.systemui.qs.composefragment.SceneKeys.toIdleSceneKey
import com.android.systemui.qs.composefragment.ui.AxQsPanelSwipeTransition
import com.android.systemui.qs.composefragment.ui.NotificationScrimClipParams
import com.android.systemui.qs.composefragment.viewmodel.QSFragmentComposeViewModel
import com.android.systemui.qs.flags.QSComposeFragment
import com.android.systemui.qs.panels.shared.model.QSFragmentComposeClippingTableLog
import com.android.systemui.qs.panels.shared.model.AxMediaSurface
import com.android.systemui.qs.panels.shared.model.AxQsLayout
import com.android.systemui.qs.panels.shared.model.AxQsPanelMode
import com.android.systemui.qs.panels.shared.model.LunarisQsAnimationStyle
import com.android.systemui.qs.panels.ui.compose.AxQuickSettingsHeader
import com.android.systemui.qs.panels.ui.compose.AxCompactHeaderDimensions
import com.android.systemui.qs.panels.ui.compose.AxCompactQuickSettingsHeader
import com.android.systemui.qs.panels.ui.compose.AxQsCompactFooter
import com.android.systemui.qs.panels.ui.compose.AxSeparatePanelHeader
import com.android.systemui.qs.panels.ui.compose.EditMode
import com.android.systemui.qs.panels.ui.compose.LocalQsTilePagerGestureStart
import com.android.systemui.qs.panels.ui.compose.LocalQsTilePagerSideSwipe
import com.android.systemui.qs.panels.ui.compose.QuickQuickSettings
import com.android.systemui.qs.shared.ui.QuickSettings.Elements
import com.android.systemui.qs.ui.composable.QuickSettingsShade
import com.android.systemui.qs.ui.composable.QuickSettingsShade.systemGestureExclusionInShade
import com.android.systemui.qs.ui.composable.QuickSettingsTheme
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.shade.ShadeHeaderController
import com.android.systemui.shade.ui.composable.WithStatusIconContext
import com.android.systemui.shade.ui.viewmodel.ShadeHeaderViewModel
import com.android.systemui.statusbar.StatusBarState
import com.android.systemui.statusbar.phone.ui.TintedIconManager
import com.android.systemui.statusbar.policy.ConfigurationController
import com.android.systemui.statusbar.policy.ConfigurationController.ConfigurationListener
import com.android.systemui.util.LifecycleFragment
import com.android.systemui.util.asIndenting
import com.android.systemui.util.kotlin.pairwise
import com.android.systemui.util.printSection
import com.android.systemui.util.println
import java.io.PrintWriter
import java.util.function.Consumer
import javax.inject.Inject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import com.android.systemui.qs.composefragment.ui.axFromQuickQuickSettingsToQuickSettings
import com.android.systemui.qs.composefragment.ui.axQsEntrance
import com.android.systemui.qs.composefragment.ui.axQsPanelSwipe
import com.android.systemui.qs.composefragment.ui.editModeTransitionProgress
import com.android.systemui.qs.composefragment.ui.shouldComposeLiveAxQs
import com.android.systemui.qs.composefragment.ui.toAxEditMode
import com.android.systemui.qs.panels.ui.compose.AxQsControlPreview
import com.android.systemui.qs.panels.ui.compose.AxQsMixedGrid
import com.android.systemui.qs.panels.ui.compose.axSharedQsEntrance
import com.android.systemui.qs.panels.ui.compose.LocalAxBrightnessSliderHaptic
import com.android.systemui.qs.panels.ui.compose.LocalAxFullColorDualTargetTiles
import com.android.systemui.qs.panels.ui.compose.LocalAxHeaderClockStyle
import com.android.systemui.qs.panels.ui.compose.LocalAxQsTileStyle
import com.android.systemui.qs.panels.ui.compose.LocalAxTileAnimationStyle
import com.android.systemui.qs.panels.ui.compose.LocalAxTileHaptic
import com.android.systemui.qs.panels.ui.compose.LocalAxVolumeSliderHaptic
import com.android.systemui.qs.panels.ui.compose.LocalLunarisQsBluetoothTileStyle
import com.android.systemui.qs.panels.ui.compose.LocalLunarisQsCosTileBackground
import com.android.systemui.qs.panels.ui.compose.LocalLunarisQsGradient
import com.android.systemui.qs.panels.ui.compose.LocalLunarisQsGradientSettings
import com.android.systemui.qs.panels.ui.compose.LocalLunarisQsIconOnlyActiveColor
import com.android.systemui.qs.panels.ui.compose.LocalLunarisQsSliderStrokeStyle
import com.android.systemui.qs.panels.ui.compose.LocalLunarisQsSliderStrokeWidth
import com.android.systemui.qs.panels.ui.compose.LocalLunarisQsRim
import com.android.systemui.qs.panels.ui.compose.LocalLunarisQsTileBackgroundGradient
import com.android.systemui.qs.panels.ui.compose.LocalLunarisQsTileBgGradientSettings
import com.android.systemui.qs.panels.ui.compose.LocalLunarisQsTileStrokeStyle
import com.android.systemui.qs.panels.ui.compose.LocalLunarisQsTileStrokeWidth
import com.android.systemui.qs.panels.ui.compose.rememberLunarisQsGradient
import com.android.systemui.qs.panels.ui.compose.rememberLunarisQsTileBackgroundGradient
import com.android.systemui.qs.panels.ui.compose.LocalQsScrollGestureStart
import com.android.systemui.qs.panels.ui.compose.LunarisSplitQsPage
import com.android.systemui.qs.panels.ui.compose.LunarisSplitQsPager
import com.android.systemui.qs.panels.ui.compose.LocalMiuiQsHeaderMotion
import com.android.systemui.qs.panels.ui.compose.LocalMiuiQsMotionController
import com.android.systemui.qs.panels.ui.compose.MiuiQsMotionController
import com.android.systemui.qs.panels.ui.compose.MiuiQsAnimationBoost
import com.android.systemui.qs.panels.ui.compose.miuiQsMotionBounds
import com.android.systemui.qs.panels.ui.compose.rememberMiuiQsPanelMotion
import com.android.systemui.qs.panels.ui.compose.LocalShowQsSliderPercentage
import com.android.systemui.qs.panels.ui.compose.AxQsSliderDrag
import com.android.systemui.qs.panels.ui.compose.LocalBrightnessDrag
import com.android.systemui.qs.panels.ui.compose.LocalFluidSliderAnimation
import com.android.systemui.qs.panels.ui.compose.LocalSmoothVolumeSlider
import com.android.systemui.qs.panels.ui.compose.LocalVolumeDrag
import com.android.systemui.qs.panels.domain.interactor.EditTilesResetInteractor
import com.android.systemui.qs.panels.ui.edit.AxQsEditUi
import com.android.systemui.qs.panels.ui.edit.LunariQsPanelSettings
import com.android.systemui.qs.panels.ui.viewmodel.AxMediaViewModel
import com.android.systemui.qs.panels.ui.viewmodel.AxQsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.LocalLunarisFlashlightSliderViewModel
import com.android.systemui.qs.panels.ui.viewmodel.LunarisFlashlightSliderViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel
import com.android.systemui.window.domain.interactor.WindowRootViewBlurInteractor
import android.media.AudioManager
import com.android.settingslib.volume.shared.model.AudioStream
import com.android.systemui.qs.tiles.ringer.LocalRingerSliderViewModel
import com.android.systemui.qs.tiles.ringer.RingerSliderViewModel
import com.android.systemui.volume.panel.component.volume.slider.ui.viewmodel.AudioStreamSliderViewModel

val LocalBlurEnabled = com.android.systemui.qs.composefragment.LocalBlurEnabled

@SuppressLint("ValidFragment")
class MistQSFragmentCompose
@Inject
constructor(
    private val qsFragmentComposeViewModelFactory: QSFragmentComposeViewModel.Factory,
    @QSFragmentComposeClippingTableLog private val qsClippingTableLogBuffer: TableLogBuffer,
    private val dumpManager: DumpManager,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @ShadeDisplayAware private val configurationController: ConfigurationController,
    private val axQsViewModel: AxQsViewModel,
    private val axMediaViewModel: AxMediaViewModel,
    private val toolbarViewModelFactory: ToolbarViewModel.Factory,
    private val windowRootViewBlurInteractor: WindowRootViewBlurInteractor,
    private val editTilesResetInteractor: EditTilesResetInteractor,
    private val ringerSliderViewModel: RingerSliderViewModel,
    private val flashlightSliderViewModel: LunarisFlashlightSliderViewModel,
    private val audioStreamSliderViewModelFactory: AudioStreamSliderViewModel.Factory,
    private val activityStarter: ActivityStarter,
    private val shadeHeaderController: ShadeHeaderController,
    private val tintedIconManagerFactory: TintedIconManager.Factory,
    private val dialogTransitionAnimator: DialogTransitionAnimator,
) : LifecycleFragment(), QS, Dumpable {

    private val toolbarViewModel: ToolbarViewModel by lazy { toolbarViewModelFactory.create() }
    private val volumeSliderViewModel: AudioStreamSliderViewModel by lazy {
        audioStreamSliderViewModelFactory.create(
            AudioStreamSliderViewModel.FactoryAudioStreamWrapper(
                AudioStream(AudioManager.STREAM_MUSIC)
            ),
            lifecycleScope,
        )
    }

    private val scrollListener = MutableStateFlow<QS.ScrollListener?>(null)
    private val collapsedMediaVisibilityChangedListener =
        MutableStateFlow<(Consumer<Boolean>)?>(null)
    private val heightListener = MutableStateFlow<QS.HeightListener?>(null)
    private val qqsHeightListener = MutableStateFlow<QS.QqsHeightListener?>(null)
    private val qsContainerController = MutableStateFlow<QSContainerController?>(null)

    private lateinit var viewModel: QSFragmentComposeViewModel

    private val qqsVisible = MutableStateFlow(false)
    private val qqsPositionOnRoot = Rect()
    private val composeViewPositionOnScreen = Rect()
    private val scrollState = ScrollState(0)
    private var activeQsScrollState: ScrollState? = null
    private var splitQsPagerState by mutableStateOf<PagerState?>(null)
    private var pendingEditLayout by mutableStateOf<AxQsLayout?>(null)
    private val locationTemp = IntArray(2)
    private var bottomBarPositionInRoot = IntRect(IntOffset(0, 0), 0)
    private var bottomContentPadding by mutableIntStateOf(0)
    private var overlayHeaderContentHeightPx by mutableIntStateOf(0)
    private var sharedLayoutActive by mutableStateOf(false)
    private var panelSwipeActive by mutableStateOf(false)
    private var currentPanelSwipeProgress by mutableFloatStateOf(-1f)
    private var currentPanelSwipeOverscroll by mutableFloatStateOf(0f)
    private var currentPanelSwipeMidLag by mutableFloatStateOf(0f)
    private var currentPanelSwipeTailLag by mutableFloatStateOf(0f)
    private var panelSwipeFromQs by mutableStateOf(false)
    private var panelSwipeSettledOnQs by mutableStateOf<Boolean?>(null)
    private var qsGestureFromLeft by mutableStateOf(false)
    private var miuiAnimationResetSequence by mutableIntStateOf(0)
    private var miuiQsSceneResetSequence by mutableIntStateOf(0)
    private val miuiQsMotionController = MiuiQsMotionController()
    private var lastMiuiPanelExpansion = 0f
    private var lastQsExpansion = 0f
    private var dialogExitCancelledForGesture = false
    private val isSeparateShade: Boolean
        get() =
            axQsViewModel.panelMode == AxQsPanelMode.SEPARATE && !viewModel.isInSplitShade &&
                viewModel.statusBarState == StatusBarState.SHADE
    private val useSplitQsPages: Boolean
        get() = isSeparateShade && axQsViewModel.splitQsPages && !axQsViewModel.useLandscapeLayout

    private val sceneExpansionState: QSFragmentComposeViewModel.QSExpansionState
        get() {
            if (panelSwipeActive) {
                return QSFragmentComposeViewModel.QSExpansionState(currentPanelSwipeProgress)
            }
            if (!isSeparateShade) {
                return viewModel.expansionState
            }
            val showQs =
                axQsViewModel.holdQsSceneDuringCollapse || axQsViewModel.isQsBypassingShade ||
                    viewModel.isQsExpanded
            return QSFragmentComposeViewModel.QSExpansionState(if (showQs) 1f else 0f)
        }

    private val containerView: FrameLayoutTouchPassthrough?
        get() = view as? FrameLayoutTouchPassthrough

    override fun onStart() {
        super.onStart()
        registerDumpable()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        viewModel = qsFragmentComposeViewModelFactory.create(lifecycleScope)

        setListenerCollections()
        lifecycleScope.launch { viewModel.activate() }
        lifecycleScope.launch { toolbarViewModel.activate() }
        lifecycleScope.launch { axQsViewModel.activate() }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val context = inflater.context
        val composeView =
            ComposeView(context).apply {
                id = R.id.quick_settings_container
                repeatWhenAttached {
                    repeatOnLifecycle(Lifecycle.State.CREATED) {
                        initOnBackPressedDispatcherOwner(this@repeatWhenAttached.lifecycle)
                        setContent {
                            CompositionLocalProvider(
                                LocalMiuiQsMotionController provides miuiQsMotionController
                            ) {
                                this@MistQSFragmentCompose.Content(Modifier.sysUiResTagContainer())
                            }
                        }
                    }
                }
            }

        val canScrollQs =
            object : CanScrollQs {
                override fun reset() {
                    if (!useSplitQsPages) {
                        activeQsScrollState = null
                    }
                }

                override fun forward(): Boolean {
                    if (isCustomizing) return true
                    if (!viewModel.isQsFullyExpanded) return false
                    val pager = splitQsPagerState
                    if (useSplitQsPages && pager != null) {
                        return pager.currentPage < pager.pageCount - 1 ||
                            (activeQsScrollState?.canScrollForward == true)
                    }
                    return (activeQsScrollState ?: scrollState).canScrollForward
                }

                override fun backward(): Boolean {
                    if (isCustomizing) return true
                    if (!viewModel.isQsFullyExpanded) return false
                    val pager = splitQsPagerState
                    if (useSplitQsPages && pager != null) {
                        return pager.currentPage > 0 ||
                            (activeQsScrollState?.canScrollBackward == true)
                    }
                    return (activeQsScrollState ?: scrollState).canScrollBackward
                }
            }

        val bottomCollapseZonePx = (56f * context.resources.displayMetrics.density).fastRoundToInt()

        val frame =
            FrameLayoutTouchPassthrough(
                context,
                // Only allow scrolling when we are fully expanded. That way, we don't intercept
                // swipes in lockscreen (when somehow QS is receiving touches).
                canScrollQs,
                viewModel::emitMotionEventForFalsingSwipeNested,
                qsClippingTableLogBuffer,
                backgroundDispatcher,
                isInBottomReservedArea = { x, y ->
                    viewModel.isEditing &&
                        bottomBarPositionInRoot.contains(IntOffset(x.toInt(), y.toInt()))
                },
                isInBottomCollapseZone = { y, viewHeight ->
                    useSplitQsPages && !viewModel.isEditing &&
                        y >= viewHeight - (bottomCollapseZonePx + bottomContentPadding)
                },
                allowPanelSwipe = {
                    axQsViewModel.panelSwipeEnabled &&
                        axQsViewModel.panelMode == AxQsPanelMode.SEPARATE &&
                        !viewModel.isInSplitShade &&
                        viewModel.statusBarState == StatusBarState.SHADE && !viewModel.isEditing
                },
                isQsFullyExpanded = { viewModel.isQsFullyExpanded },
                isBrightnessMirrorShowing = { viewModel.showingMirror },
                miuiQsMotionController = miuiQsMotionController,
            )
        frame.addView(
            composeView,
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        )
        return frame
    }

    @Composable
    private fun Content(modifier: Modifier = Modifier) {
        MiuiQsAnimationBoost(miuiQsMotionController)
        val isBlurCurrentlySupported by
            windowRootViewBlurInteractor.isShadeBlurCurrentlySupported.collectAsStateWithLifecycle()
        val blurEnabled = notificationShadeBlur() && isBlurCurrentlySupported
        PlatformTheme(isDarkTheme = if (notificationShadeBlur()) isSystemInDarkTheme() else true) {
            ProvideShortcutHelperIndication(interactionsConfig = interactionsConfig()) {
                Box(
                    modifier =
                        modifier
                            .layout { measurable, constraints ->
                                measurable.measure(constraints).run {
                                    layout(width, height) {
                                        if (viewModel.isQsVisibleAndAnyShadeExpanded) {
                                            place(0, 0)
                                        }
                                    }
                                }
                            }
                            .graphicsLayer { alpha = viewModel.viewAlpha }
                            .thenIf(!Flags.notificationShadeBlur()) {
                                Modifier.offset {
                                    IntOffset(
                                        x = 0,
                                        y =
                                            if (useQsElementAnimation() && viewModel.overScrollAmount == 0) 0
                                            else viewModel.viewTranslationY.fastRoundToInt(),
                                    )
                                }
                            }
                ) {
                    val activeGradient = rememberLunarisQsGradient(axQsViewModel.gradientSettings)
                    val tileBackgroundGradient =
                        rememberLunarisQsTileBackgroundGradient(
                            settings = axQsViewModel.tileBackgroundGradientSettings,
                            cosTileBackground = axQsViewModel.cosTileBackground,
                            blurEnabled = blurEnabled,
                        )
                    CompositionLocalProvider(
                        LocalBlurEnabled provides blurEnabled,
                        LocalAxBlurEnabled provides blurEnabled,
                        LocalAxQsTileStyle provides axQsViewModel.tileStyle,
                        LocalAxTileAnimationStyle provides axQsViewModel.tileAnimationStyle,
                        LocalAxTileHaptic provides axQsViewModel.tileHapticEnabled,
                        LocalAxBrightnessSliderHaptic provides
                            axQsViewModel.brightnessSliderHapticEnabled,
                        LocalAxVolumeSliderHaptic provides axQsViewModel.volumeSliderHapticEnabled,
                        LocalAxHeaderClockStyle provides axQsViewModel.headerClockStyle,
                        LocalAxFullColorDualTargetTiles provides
                            axQsViewModel.fullColorDualTargetTiles,
                        LocalLunarisQsBluetoothTileStyle provides axQsViewModel.bluetoothTileStyle,
                        LocalLunarisQsGradientSettings provides axQsViewModel.gradientSettings,
                        LocalLunarisQsGradient provides activeGradient,
                        LocalLunarisQsTileBgGradientSettings provides
                            axQsViewModel.tileBackgroundGradientSettings,
                        LocalLunarisQsTileBackgroundGradient provides tileBackgroundGradient,
                        LocalLunarisQsRim provides axQsViewModel.tileRimSettings,
                        LocalLunarisQsTileStrokeStyle provides axQsViewModel.tileStrokeStyle,
                        LocalLunarisQsTileStrokeWidth provides axQsViewModel.tileStrokeWidth.dp,
                        LocalLunarisQsSliderStrokeStyle provides axQsViewModel.sliderStrokeStyle,
                        LocalLunarisQsSliderStrokeWidth provides axQsViewModel.sliderStrokeWidth.dp,
                        LocalLunarisQsCosTileBackground provides axQsViewModel.cosTileBackground,
                        LocalLunarisQsIconOnlyActiveColor provides
                            axQsViewModel.iconOnlyActiveColor,
                        LocalShowQsSliderPercentage provides axQsViewModel.showSliderPercentage,
                        LocalSmoothVolumeSlider provides axQsViewModel.smoothVolumeSlider,
                        LocalFluidSliderAnimation provides axQsViewModel.fluidSliderAnimation,
                        LocalBrightnessDrag provides remember { AxQsSliderDrag<Int>() },
                        LocalVolumeDrag provides remember { AxQsSliderDrag<Float>() },
                        LocalRingerSliderViewModel provides ringerSliderViewModel,
                        LocalLunarisFlashlightSliderViewModel provides flashlightSliderViewModel,
                        LocalQsTilePagerGestureStart provides
                            remember {
                                { canSwipeToNotifications: Boolean, hasMultiplePages: Boolean ->
                                    containerView
                                        ?.tilePanelSwipeGesture
                                        ?.onTilePagerDown(
                                            canSwipeToNotifications,
                                            hasMultiplePages,
                                        )
                                    Unit
                                }
                            },
                        LocalQsTilePagerSideSwipe provides
                            remember {
                                {
                                    axQsViewModel.registerTileSideSwipe()
                                }
                            },
                        LocalQsScrollGestureStart provides
                            remember {
                                { state: ScrollState ->
                                    activeQsScrollState = state
                                    containerView?.onQsScrollGestureStart()
                                    Unit
                                }
                            },
                    ) {
                        WithStatusIconContext(tintedIconManagerFactory) {
                            CollapsableQuickSettingsSTL()
                        }
                    }
                }
            }
        }
    }

    /**
     * STL that contains both QQS (tiles) and QS (brightness, tiles, footer actions), but no Edit
     * mode. It tracks [QSFragmentComposeViewModel.expansionState] to drive the transition between
     * [SceneKeys.QuickQuickSettings] and [SceneKeys.QuickSettings].
     */
    @Composable
    private fun CollapsableQuickSettingsSTL() {
        val separateShade = isSeparateShade
        val elementAnimation = useQsElementAnimation()
        val miuiHeaderMotion =
            if (elementAnimation) {
                rememberMiuiQsPanelMotion(
                    expansion = { viewModel.panelExpansionFraction },
                    visible = { viewModel.isQsVisibleAndAnyShadeExpanded },
                    swiping = { panelSwipeActive },
                    fromLeft = { qsGestureFromLeft },
                    reveal = axQsViewModel.qsAnimationStyle == LunarisQsAnimationStyle.REVEAL,
                    resetSequence = { miuiAnimationResetSequence },
                )
            } else null
        val sharedLayout =
            axQsViewModel.useSharedQsLayout && !viewModel.isInSplitShade &&
                LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
        val currentSharedLayout by rememberUpdatedState(sharedLayout)
        val sharedQsTransitioning by remember {
            derivedStateOf { viewModel.expansionState.progress in 0.001f..0.999f }
        }
        val nextCookie = remember {
            object {
                var value = 0
            }
        }
        val transitionToCookie = remember { mutableMapOf<TransitionState.Transition, Int>() }
        val sceneState =
            rememberMutableSceneTransitionLayoutState(
                initialScene = remember {
                    if (sharedLayout) QuickSettings else sceneExpansionState.toIdleSceneKey()
                },
                transitions =
                    transitions {
                        from(QuickQuickSettings, QuickSettings) {
                            axFromQuickQuickSettingsToQuickSettings(elementAnimation)
                        }
                        from(QuickQuickSettings, QuickSettings, key = AxQsPanelSwipeTransition) {
                            axQsPanelSwipe()
                        }
                        to(SceneKeys.EditMode) {
                            spec = tween(durationMillis = EDIT_MODE_TIME_MILLIS)
                            toAxEditMode()
                        }
                    },
                onTransitionStart = { transition ->
                    val cookie = nextCookie.value++
                    transitionToCookie[transition] = cookie
                    Trace.beginAsyncSection(
                        "CollapsableQuickSettingsSTL ${transition.debugName}",
                        cookie,
                    )
                },
                onTransitionEnd = { transition ->
                    Trace.endAsyncSection(
                        "CollapsableQuickSettingsSTL ${transition.debugName}",
                        transitionToCookie.remove(transition) ?: -1,
                    )
                },
                deferTransitionProgress = true,
            )

        SideEffect {
            sharedLayoutActive = sharedLayout
            qqsVisible.value = sceneState.shouldComposeLiveAxQs()
        }
        DisposableEffect(Unit) {
            onDispose {
                sharedLayoutActive = false
                qqsVisible.value = false
            }
        }
        LaunchedEffect(sharedLayout) {
            scrollState.scrollTo(0)
        }

        LaunchedEffect(Unit) {
            snapshotFlow {
                    useOverlayShadeHeader() &&
                        viewModel.isQsVisibleAndAnyShadeExpanded &&
                        viewModel.viewAlpha > 0f
                }
                .collect { shadeHeaderController.setOverlayShadeHeaderActive(it) }
        }
        DisposableEffect(Unit) {
            onDispose { shadeHeaderController.setOverlayShadeHeaderActive(false) }
        }

        LaunchedEffect(Unit) {
            launch {
                synchronizeQsState(
                    state = sceneState,
                    editMode = viewModel.containerViewModel.editModeViewModel.isEditing,
                    expansion = snapshotFlow {
                        if (panelSwipeActive) null else sceneExpansionState.progress
                    },
                    sharedLayout = snapshotFlow { currentSharedLayout },
                    swipeProgress = {
                        if (panelSwipeActive) currentPanelSwipeProgress
                        else lastQsExpansion.coerceIn(0f, 1f)
                    },
                )
            }
            // Normally, the Edit mode will stop if the composable leaves, but if the shade
            // is closed, because we are always composed, we don't stop edit mode.
            launch {
                snapshotFlow { viewModel.isQsVisibleAndAnyShadeExpanded }
                    .collect {
                        if (!it) {
                            viewModel.containerViewModel.editModeViewModel.stopEditing()
                        }
                    }
            }
            launch {
                snapshotFlow { viewModel.isQsFullyExpanded }
                    .collect {
                        if (!it && viewModel.isEditing) {
                            viewModel.containerViewModel.editModeViewModel.stopEditing()
                        }
                    }
            }
        }

        val qqsSquishinessState =
            viewModel.quickQuickSettingsViewModel.squishinessViewModel.squishiness
                .collectAsStateWithLifecycle()

        Box(
            Modifier.fillMaxSize().miuiQsMotionBounds(miuiHeaderMotion)
                .thenIf(sceneState.shouldComposeLiveAxQs()) {
                    when {
                        elementAnimation -> Modifier
                        separateShade ->
                            Modifier.axSharedQsEntrance { viewModel.panelExpansionFraction }
                        sharedLayout -> Modifier.axSharedQsEntrance { qqsSquishinessState.value }
                        else -> Modifier.axQsEntrance { qqsSquishinessState.value }
                    }
                }
        ) {
            SceneTransitionLayout(
                state = sceneState,
                modifier = Modifier.fillMaxSize(),
            ) {
                scene(QuickSettings, alwaysCompose = true) {
                    if (sceneState.shouldComposeLiveAxQs()) {
                        LaunchedEffect(Unit) { viewModel.onQSOpen() }
                        Element(
                            QuickSettings.rootElementKey,
                            Modifier,
                        ) {
                            QuickSettingsElement(sharedLayout = sharedLayout)
                        }
                    }
                }

                scene(QuickQuickSettings, alwaysCompose = true) {
                    if (!sharedLayout && sceneState.shouldComposeLiveAxQs()) {
                        LaunchedEffect(Unit) { viewModel.onQQSOpen() }
                        // Cannot pass the element modifier in because the top element has a `testTag`
                        // and this would overwrite it.
                        Element(QuickQuickSettings.rootElementKey, Modifier) { QuickQuickSettingsElement() }
                    }
                }

                scene(SceneKeys.EditMode) {
                    Box(Modifier.fillMaxSize()) {
                        Element(SceneKeys.EditMode.rootElementKey, Modifier) { EditModeElement() }
                        /*
                         * This provides the position of the bottom nav bar wrt to the root. As it's
                         * full screen (and the container view has the same bounds) this can be used to
                         * filter out touches in this bottom bar, and allow the shade to process them
                         * if necessary.
                         */
                        Spacer(
                            Modifier
                                // default debounce 64ms (4+ frames of stability)
                                .onLayoutRectChanged { bottomBarPositionInRoot = it.boundsInRoot }
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .windowInsetsBottomHeight(WindowInsets.systemBars)
                        )
                    }
                }
            }

            if (useOverlayShadeHeader() && sceneState.shouldComposeLiveAxQs()) {
                OverlayShadeHeaderHost(
                    sceneState = sceneState,
                    miuiHeaderMotion = miuiHeaderMotion,
                    sharedLayout = sharedLayout,
                    sharedQsTransitioning = { sharedQsTransitioning },
                )
            }
        }
    }

    override fun setPanelView(notificationPanelView: QS.HeightListener?) {
        heightListener.value = notificationPanelView
    }

    override fun setQqsHeightListener(listener: QS.QqsHeightListener?) {
        qqsHeightListener.value = listener
    }

    override fun hideImmediately() {
        //        view?.animate()?.cancel()
        //        view?.y = -qsMinExpansionHeight.toFloat()
    }

    override fun getQsMinExpansionHeight(): Int {
        return if (viewModel.isInSplitShade) {
            getQsMinExpansionHeightForSplitShade()
        } else {
            viewModel.qqsHeight
        }
    }

    /**
     * Returns the min expansion height for split shade.
     *
     * On split shade, QS is always expanded and goes from the top of the screen to the bottom of
     * the QS container.
     */
    private fun getQsMinExpansionHeightForSplitShade(): Int {
        view?.getLocationOnScreen(locationTemp)
        val top = locationTemp.get(1)
        // We want to get the original top position, so we subtract any translation currently set.
        val originalTop = (top - (view?.translationY ?: 0f)).toInt()
        // On split shade the QS view doesn't start at the top of the screen, so we need to add the
        // top margin.
        return originalTop + (view?.height ?: 0)
    }

    override fun getDesiredHeight(): Int {
        /*
         * Looking at the code, it seems that
         * * If customizing, then the height is that of the view post-layout, which is set by
         *   QSContainerImpl.calculateContainerHeight, which is the height the customizer takes
         * * If not customizing, it's the measured height. So we may want to surface that.
         */
        return view?.height ?: 0
    }

    override fun setHeightOverride(desiredHeight: Int) {
        viewModel.heightOverride = desiredHeight
    }

    override fun setHeaderClickable(qsExpansionEnabled: Boolean) {
        // Empty method
    }

    override fun isCustomizing(): Boolean {
        return viewModel.isEditing
    }

    override fun closeCustomizer() {
        viewModel.containerViewModel.editModeViewModel.stopEditing()
    }

    override fun setOverscrolling(overscrolling: Boolean) {
        viewModel.isStackScrollerOverscrolling = overscrolling
    }

    override fun setPanelExpanded(panelExpanded: Boolean) {
        viewModel.isPanelExpanded = panelExpanded
        if (!panelExpanded) {
            axMediaViewModel.allowGlowOnPanelShown = true
            axQsViewModel.clearCollapseGuard()
        }
        if (!panelExpanded && !viewModel.isInSplitShade) {
            viewModel.resetCollapsedExpansionState()
        }
    }

    override fun setExpanded(qsExpanded: Boolean) {
        viewModel.isQsExpanded = qsExpanded
        if (!qsExpanded) {
            axQsViewModel.clearCollapseGuard()
            if (!viewModel.isInSplitShade && !viewModel.isPanelExpanded) {
                viewModel.resetCollapsedExpansionState()
            }
        }
    }

    override fun setForceQsEvent(forceQsEvent: Boolean) {
        axQsViewModel.setForceQsEvent(forceQsEvent)
    }

    override fun setQsExpansionFromLeft(fromLeft: Boolean) {
        qsGestureFromLeft = fromLeft
    }

    override fun setPanelSwipeProgress(progress: Float) {
        val swiping = progress >= 0f
        if (swiping != panelSwipeActive) {
            if (swiping) {
                panelSwipeFromQs = progress >= 0.5f
                cancelTileDialogExitAnimations()
                axMediaViewModel.allowGlowOnPanelShown = false
            }
            containerView?.let {
                it.panelSwipeInProgress = swiping
                it.invalidate()
            }
        }
        currentPanelSwipeProgress = progress
        if (swiping) panelSwipeSettledOnQs = progress >= 0.5f
        if (!swiping) {
            currentPanelSwipeOverscroll = 0f
            currentPanelSwipeMidLag = 0f
            currentPanelSwipeTailLag = 0f
        }
        panelSwipeActive = swiping
        viewModel.setQsExpansionValue(if (swiping) progress else lastQsExpansion)
    }

    override fun setPanelSwipeOverscroll(overscroll: Float) {
        if (currentPanelSwipeOverscroll != overscroll) {
            currentPanelSwipeOverscroll = overscroll
        }
    }

    override fun setPanelSwipeLag(midLag: Float, tailLag: Float) {
        if (currentPanelSwipeMidLag != midLag) {
            currentPanelSwipeMidLag = midLag
        }
        if (currentPanelSwipeTailLag != tailLag) {
            currentPanelSwipeTailLag = tailLag
        }
    }

    override fun setListening(listening: Boolean) {
        // Not needed, views start listening and collection when composed
    }

    override fun setQsVisible(qsVisible: Boolean) {
        if (!qsVisible) {
            cancelTileDialogExitAnimations()
        }
        containerView?.qsVisible = qsVisible
        viewModel.isQsVisible = qsVisible
    }

    override fun isShowingDetail(): Boolean {
        return isCustomizing
    }

    override fun closeDetail() {
        closeCustomizer()
    }

    override fun animateHeaderSlidingOut() {
        // TODO(b/353254353)
    }

    override fun setQsExpansion(
        qsExpansionFraction: Float,
        panelExpansionFraction: Float,
        headerTranslation: Float,
        squishinessFraction: Float,
    ) {
        if (panelExpansionFraction <= 0f && lastMiuiPanelExpansion > 0f) {
            miuiAnimationResetSequence++
        }
        if (qsExpansionFraction <= 0f && lastQsExpansion > 0f) {
            miuiQsSceneResetSequence++
        }
        lastMiuiPanelExpansion = panelExpansionFraction
        val settledPageStale =
            !panelSwipeActive && panelSwipeSettledOnQs != (qsExpansionFraction > 0f)
        if (panelExpansionFraction <= 0f || settledPageStale) panelSwipeSettledOnQs = null
        val collapsing =
            qsExpansionFraction < lastQsExpansion ||
                panelExpansionFraction < viewModel.panelExpansionFraction
        if (collapsing) {
            if (!dialogExitCancelledForGesture) {
                dialogExitCancelledForGesture = true
                cancelTileDialogExitAnimations()
            }
        } else {
            dialogExitCancelledForGesture = false
        }
        lastQsExpansion = qsExpansionFraction
        viewModel.setQsExpansionValue(
            if (panelSwipeActive) currentPanelSwipeProgress else qsExpansionFraction
        )
        viewModel.panelExpansionFraction = panelExpansionFraction
        viewModel.squishinessFraction = squishinessFraction
        viewModel.proposedTranslation = headerTranslation
    }

    private fun cancelTileDialogExitAnimations() {
        view?.viewRootImpl?.let(dialogTransitionAnimator::cancelExitAnimations)
    }

    override fun setHeaderListening(listening: Boolean) {
        // Not needed, header will start listening as soon as it's composed.
    }

    override fun notifyCustomizeChanged() {
        // Not needed, the Compose editor state is observed directly.
    }

    override fun setContainerController(controller: QSContainerController?) {
        qsContainerController.value = controller
    }

    override fun setCollapseExpandAction(action: Runnable?) {
        viewModel.collapseExpandAccessibilityAction = action
    }

    override fun getHeightDiff(): Int {
        return viewModel.heightDiff
    }

    override fun getHeader(): View? {
        QSComposeFragment.isUnexpectedlyInLegacyMode()
        return null
    }

    override fun setShouldUpdateSquishinessOnMedia(shouldUpdate: Boolean) {
        viewModel.shouldUpdateSquishinessOnMedia = shouldUpdate
    }

    override fun setInSplitShade(isInSplitShade: Boolean) {
        viewModel.isInSplitShade = isInSplitShade
    }

    override fun setTransitionToFullShadeProgress(
        isTransitioningToFullShade: Boolean,
        qsTransitionFraction: Float,
        qsSquishinessFraction: Float,
    ) {
        viewModel.isTransitioningToFullShade = isTransitioningToFullShade
        viewModel.lockscreenToShadeProgress = qsTransitionFraction
        if (isTransitioningToFullShade) {
            viewModel.squishinessFraction = qsSquishinessFraction
        }
    }

    override fun setFancyClipping(
        leftInset: Int,
        top: Int,
        rightInset: Int,
        bottom: Int,
        cornerRadius: Int,
        visible: Boolean,
        fullWidth: Boolean,
    ) {
        containerView?.updateClipData(
            visible = visible,
            top = top,
            bottom = bottom,
            leftInset = if (fullWidth) 0 else leftInset,
            rightInset = if (fullWidth) 0 else rightInset,
            cornerRadius = cornerRadius,
        )
    }

    override fun isFullyCollapsed(): Boolean {
        return viewModel.isQsFullyCollapsed
    }

    override fun setCollapsedMediaVisibilityChangedListener(listener: Consumer<Boolean>?) {
        collapsedMediaVisibilityChangedListener.value = listener
    }

    override fun setScrollListener(scrollListener: QS.ScrollListener?) {
        this.scrollListener.value = scrollListener
    }

    override fun setOverScrollAmount(overScrollAmount: Int) {
        viewModel.overScrollAmount = overScrollAmount
    }

    override fun setIsNotificationPanelFullWidth(isFullWidth: Boolean) {
        viewModel.isSmallScreen = isFullWidth
    }

    override fun getHeaderTop(): Int {
        return qqsPositionOnRoot.top
    }

    override fun getHeaderBottom(): Int {
        return qqsPositionOnRoot.bottom
    }

    override fun getHeaderLeft(): Int {
        return qqsPositionOnRoot.left
    }

    override fun getHeaderBoundsOnScreen(outBounds: Rect) {
        outBounds.set(qqsPositionOnRoot)
        view?.getBoundsOnScreen(composeViewPositionOnScreen)
            ?: run { composeViewPositionOnScreen.setEmpty() }
        outBounds.offset(composeViewPositionOnScreen.left, composeViewPositionOnScreen.top)
    }

    override fun isHeaderShown(): Boolean {
        return qqsVisible.value
    }

    override fun setQSContentPaddingBottom(padding: Int) {
        bottomContentPadding = padding
    }

    private val configurationListener =
        object : ConfigurationListener {
            override fun onConfigChanged(newConfig: Configuration) {
                view?.dispatchConfigurationChanged(newConfig)
            }
        }

    private fun setListenerCollections() {
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                var lastQqsHeight = -1
                var lastQqsMediaVisible: Boolean? = null
                this@MistQSFragmentCompose.view?.setSnapshotBinding {
                    scrollListener.value?.onQsPanelScrollChanged(scrollState.value)
                    if (lastQqsMediaVisible != viewModel.qqsMediaVisible) {
                        lastQqsMediaVisible = viewModel.qqsMediaVisible
                        collapsedMediaVisibilityChangedListener.value?.accept(
                            viewModel.qqsMediaVisible
                        )
                    }
                    if (lastQqsHeight != viewModel.qqsHeight) {
                        lastQqsHeight = viewModel.qqsHeight
                        if (sharedLayoutActive) {
                            qqsPositionOnRoot.bottom = qqsPositionOnRoot.top + viewModel.qqsHeight
                        }
                        qqsHeightListener.value?.onQqsHeightChanged()
                    }
                }
                launch {
                    setListenerJob(
                        heightListener,
                        viewModel.containerViewModel.editModeViewModel.isEditing,
                    ) {
                        onQsHeightChanged()
                    }
                }
                launch {
                    setListenerJob(
                        qsContainerController,
                        viewModel.containerViewModel.editModeViewModel.isEditing,
                    ) {
                        setCustomizerShowing(it, EDIT_MODE_TIME_MILLIS.toLong())
                    }
                }
                launch {
                    try {
                        configurationController.addCallback(configurationListener)
                        awaitCancellation()
                    } finally {
                        configurationController.removeCallback(configurationListener)
                    }
                }
            }
        }
    }

    @Composable
    private fun ContentScope.QuickQuickSettingsElement(modifier: Modifier = Modifier) {
        val qqsPadding = viewModel.qqsHeaderHeight
        val separateMediaVisible =
            isSeparateShade &&
                axQsViewModel.showNotificationMedia &&
                axMediaViewModel.hasVisibleSessions(AxMediaSurface.SEPARATE_QQS)
        val bottomPadding =
            when {
                !isSeparateShade -> viewModel.qqsBottomPadding
                separateMediaVisible ->
                    with(LocalDensity.current) { axQsViewModel.spacing.tileGap.dp.roundToPx() }
                else -> 0
            }
        val compactStyle = useCompactQsStyle()
        val density = LocalDensity.current
        val compactHeightDeltaPx =
            if (compactStyle) {
                val expandedHeight = AxCompactHeaderDimensions.height(1f)
                val collapsedHeight = AxCompactHeaderDimensions.height(0f)
                with(density) { (expandedHeight - collapsedHeight).roundToPx() }
            } else 0
        val squishinessState =
            viewModel.quickQuickSettingsViewModel.squishinessViewModel.squishiness
                .collectAsStateWithLifecycle()
        val panelSwipeProgressProvider = remember { { currentPanelSwipeProgress } }
        val panelSwipeOverscrollProvider = remember { { currentPanelSwipeOverscroll } }
        val panelSwipeMidLagProvider = remember { { currentPanelSwipeMidLag } }
        val panelSwipeTailLagProvider = remember { { currentPanelSwipeTailLag } }
        val panelSwipeFromQsProvider = remember { { panelSwipeFromQs } }

        Column(modifier = modifier.sysuiResTag(ResIdTags.quickQsPanel)) {
            Box(
                modifier =
                    Modifier.fillMaxWidth()
                        .onPlaced { coordinates ->
                            val (leftFromRoot, topFromRoot) = coordinates.positionInRoot().round()
                            qqsPositionOnRoot.set(
                                leftFromRoot,
                                topFromRoot,
                                leftFromRoot + coordinates.size.width,
                                topFromRoot + coordinates.size.height,
                            )
                            if (squishinessState.value == 1f) {
                                viewModel.qqsHeight = coordinates.size.height
                            }
                        }
                        // Use an approach layout to determien the height without squishiness, as
                        // that's the value that NPVC and QuickSettingsController care about
                        // (measured height).
                        .approachLayout(
                            isMeasurementApproachInProgress = { squishinessState.value < 1f }
                        ) {
                            measurable,
                            constraints ->
                            viewModel.qqsHeight = lookaheadSize.height
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        }
                        .padding(
                            top = { if (useOverlayShadeHeader()) 0 else qqsPadding },
                            bottom = { bottomPadding },
                        )
            ) {
                Column {
                    if (useOverlayShadeHeader()) {
                        Spacer(
                            modifier =
                                Modifier.requiredHeight(
                                    quickSettingsContentTopPadding()
                                )
                        )
                    }
                    // When always compose is false, this will always be true, and we'll be
                    // listening whenever this is composed. When always compose is true, we
                    // listen if we are visible and not fully expanded
                    val isListening: () -> Boolean =
                        remember(viewModel) {
                                derivedStateOf {
                                    viewModel.isQsVisibleAndAnyShadeExpanded &&
                                        viewModel.expansionState.progress < 1f &&
                                        !viewModel.isEditing
                                }
                            }
                            .let { state -> { state.value } }

                    if (viewModel.isQsEnabled) {
                        Box(
                            modifier =
                                Modifier.collapseExpandSemanticAction(
                                    stringResource(
                                        id = R.string.accessibility_quick_settings_expand
                                    )
                                )
                        ) {
                            Element(Elements.QuickQuickSettingsAndMedia, Modifier.fillMaxWidth()) {
                                AxQsMixedGrid(
                                    headerInOverlay = useTwoRowHeader,
                                    viewModel = viewModel,
                                    toolbarViewModel = toolbarViewModel,
                                    axQsViewModel = axQsViewModel,
                                    mediaViewModel = axMediaViewModel,
                                    qqs = true,
                                    listening = isListening,
                                    brightnessSliderViewModel =
                                        viewModel.containerViewModel.brightnessSliderViewModel,
                                    volumeSliderViewModel = volumeSliderViewModel,
                                    scrollState = scrollState,
                                    panelSwipeProgress = panelSwipeProgressProvider,
                                    panelSwipeOverscroll = panelSwipeOverscrollProvider,
                                    panelSwipeMidLag = panelSwipeMidLagProvider,
                                    panelSwipeTailLag = panelSwipeTailLagProvider,
                                    panelSwipeFromQs = panelSwipeFromQsProvider,
                                    expansionFromLeft = { qsGestureFromLeft },
                                    animationResetSequence = { miuiAnimationResetSequence },
                                    modifier =
                                        Modifier.fillMaxWidth()
                                            .offset {
                                                val y =
                                                    if (compactHeightDeltaPx != 0) {
                                                        (compactHeightDeltaPx *
                                                                viewModel.expansionState.progress
                                                                    .coerceIn(0f, 1f))
                                                            .fastRoundToInt()
                                                    } else 0
                                                IntOffset(0, y)
                                            },
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.weight(1f))
        }
    }

    @Composable
    private fun ContentScope.QuickSettingsElement(
        modifier: Modifier = Modifier,
        sharedLayout: Boolean = false,
    ) {
        val qsExtraPadding = dimensionResource(R.dimen.qs_panel_padding_top)
        val overlayShadeHeader = useOverlayShadeHeader()
        val compactStyle = useCompactQsStyle()
        val expandedTopPadding =
            if (overlayShadeHeader) quickSettingsContentTopPadding(expansionProgress = 1f)
            else qsExtraPadding
        val collapsedTopPadding =
            if (overlayShadeHeader && compactStyle) quickSettingsContentTopPadding(0f)
            else expandedTopPadding
        val density = LocalDensity.current
        val topPaddingPx = with(density) { collapsedTopPadding.roundToPx() }
        val expandedTopPaddingPx = with(density) { expandedTopPadding.roundToPx() }
        val collapsedHeaderOffset =
            if (sharedLayout && compactStyle) (expandedTopPaddingPx - topPaddingPx).coerceAtLeast(0)
            else 0
        val dynamicCompactTopPadding = overlayShadeHeader && sharedLayout && compactStyle
        val bottomPadding = viewModel.qqsBottomPadding
        val navigationBarPadding = WindowInsets.navigationBars.getBottom(density)
        val panelSwipeProgressProvider = remember { { currentPanelSwipeProgress } }
        val panelSwipeOverscrollProvider = remember { { currentPanelSwipeOverscroll } }
        val panelSwipeMidLagProvider = remember { { currentPanelSwipeMidLag } }
        val panelSwipeTailLagProvider = remember { { currentPanelSwipeTailLag } }
        val panelSwipeFromQsProvider = remember { { panelSwipeFromQs } }
        val expansionFromLeftProvider = remember { { qsGestureFromLeft } }
        val holdExpandedContentProvider =
            remember {
                {
                    isSeparateShade && !panelSwipeActive &&
                        sceneExpansionState.progress == 1f
                }
            }
        val animationResetSequenceProvider =
            remember(sharedLayout) {
                {
                    miuiAnimationResetSequence +
                        if (sharedLayout || viewModel.isInSplitShade || isSeparateShade) 0
                        else miuiQsSceneResetSequence
                }
            }
        val onCollapsedHeightChanged: (Int) -> Unit = remember(topPaddingPx, bottomPadding) {
            { height -> viewModel.qqsHeight = topPaddingPx + height + bottomPadding }
        }
        if (sharedLayout && !viewModel.isQsEnabled) {
            SideEffect { onCollapsedHeightChanged(0) }
        }
        Column(
            modifier =
                modifier
                    .thenIf(sharedLayout) {
                        Modifier.onPlaced { coordinates ->
                            val (left, top) = coordinates.positionInRoot().round()
                            qqsPositionOnRoot.set(
                                left, top, left + coordinates.size.width, top + viewModel.qqsHeight,
                            )
                        }
                    }
                    .collapseExpandSemanticAction(
                        stringResource(
                            id =
                                if (sharedLayout && viewModel.isQsFullyCollapsed)
                                    R.string.accessibility_quick_settings_expand
                                else R.string.accessibility_quick_settings_collapse
                        )
                    )
        ) {
            if (viewModel.isQsEnabled) {
                val splitPagesActive = useSplitQsPages && !sharedLayout
                if (!splitPagesActive) {
                    if (dynamicCompactTopPadding) {
                        Spacer(
                            modifier =
                                Modifier.height {
                                    val progress = viewModel.expansionState.progress.coerceIn(0f, 1f)
                                    topPaddingPx + ((expandedTopPaddingPx - topPaddingPx) * progress).fastRoundToInt()
                                }
                        )
                    } else if (overlayShadeHeader) {
                        Spacer(
                            modifier =
                                Modifier.requiredHeight(
                                    expandedTopPadding
                                )
                        )
                    } else {
                        Spacer(
                            modifier =
                                Modifier.height {
                                    qsExtraPadding.roundToPx()
                                }
                        )
                    }
                }
                Element(
                    Elements.QuickSettingsContent,
                    modifier = Modifier.weight(1f),
                ) {
                    // scrollState never changes
                    LaunchedEffect(Unit) {
                        snapshotFlow {
                                viewModel.isQsFullyCollapsed && !panelSwipeActive &&
                                    (!isSeparateShade || !viewModel.isPanelExpanded)
                            }
                            .collect { collapsed ->
                                if (collapsed) {
                                    scrollState.scrollTo(0)
                                }
                            }
                    }

                    val isListening: () -> Boolean =
                        remember(viewModel, sharedLayout) {
                                derivedStateOf {
                                    viewModel.isQsVisibleAndAnyShadeExpanded &&
                                        (sharedLayout || sceneExpansionState.progress >
                                            QSFragmentComposeViewModel.QS_LISTENING_THRESHOLD) &&
                                        !viewModel.isEditing &&
                                        !viewModel.isStackScrollerOverscrolling
                                }
                            }
                            .let { state -> { state.value } }

                    Box(
                        modifier =
                            Modifier.fillMaxSize()
                                .offset {
                                    IntOffset(
                                        x = 0,
                                        y = viewModel.qsScrollTranslationY.fastRoundToInt(),
                                    )
                                }
                                .onSizeChanged { viewModel.qsScrollHeight = it.height }
                                .padding(bottom = 8.dp)
                                .sysuiResTag(ResIdTags.qsScroll)
                    ) {
                        if (splitPagesActive) {
                            val pagerState =
                                rememberPagerState(
                                    initialPage = 0,
                                    pageCount = { LunarisSplitQsPage.entries.size },
                                )
                            SideEffect { splitQsPagerState = pagerState }
                            DisposableEffect(Unit) {
                                onDispose {
                                    if (splitQsPagerState === pagerState) {
                                        splitQsPagerState = null
                                    }
                                    activeQsScrollState = null
                                }
                            }
                            LunarisSplitQsPager(
                                pagerState = pagerState,
                                viewModel = viewModel,
                                toolbarViewModel = toolbarViewModel,
                                axQsViewModel = axQsViewModel,
                                mediaViewModel = axMediaViewModel,
                                brightnessSliderViewModel =
                                    viewModel.containerViewModel.brightnessSliderViewModel,
                                volumeSliderViewModel = volumeSliderViewModel,
                                mainScrollState = scrollState,
                                headerInOverlay = useTwoRowHeader,
                                topPadding = if (overlayShadeHeader) expandedTopPadding else qsExtraPadding,
                                listening = isListening,
                                holdExpandedContent = holdExpandedContentProvider,
                                panelSwipeProgress = panelSwipeProgressProvider,
                                panelSwipeOverscroll = panelSwipeOverscrollProvider,
                                panelSwipeMidLag = panelSwipeMidLagProvider,
                                panelSwipeTailLag = panelSwipeTailLagProvider,
                                panelSwipeFromQs = panelSwipeFromQsProvider,
                                expansionFromLeft = expansionFromLeftProvider,
                                animationResetSequence = remember { { miuiAnimationResetSequence } },
                                onEditPage = { layout ->
                                    pendingEditLayout = layout
                                    viewModel.containerViewModel.editModeViewModel.startEditing()
                                },
                                onActiveScrollStateChanged = { state ->
                                    activeQsScrollState = state
                                },
                                modifier =
                                    Modifier.fillMaxSize()
                                        .sysuiResTag(ResIdTags.quickSettingsPanel),
                            )
                        } else {
                            AxQsMixedGrid(
                                headerInOverlay = useTwoRowHeader,
                                viewModel = viewModel,
                                toolbarViewModel = toolbarViewModel,
                                axQsViewModel = axQsViewModel,
                                mediaViewModel = axMediaViewModel,
                                qqs = false,
                                listening = isListening,
                                brightnessSliderViewModel =
                                    viewModel.containerViewModel.brightnessSliderViewModel,
                                volumeSliderViewModel = volumeSliderViewModel,
                                scrollState = scrollState,
                                sharedLayout = sharedLayout,
                                holdExpandedContent = holdExpandedContentProvider,
                                onCollapsedHeightChanged = onCollapsedHeightChanged,
                                collapsedHeaderOffset = collapsedHeaderOffset,
                                panelSwipeProgress = panelSwipeProgressProvider,
                                panelSwipeOverscroll = panelSwipeOverscrollProvider,
                                panelSwipeMidLag = panelSwipeMidLagProvider,
                                panelSwipeTailLag = panelSwipeTailLagProvider,
                                panelSwipeFromQs = panelSwipeFromQsProvider,
                                expansionFromLeft = expansionFromLeftProvider,
                                animationResetSequence = animationResetSequenceProvider,
                                modifier =
                                    Modifier.fillMaxSize()
                                        .sysuiResTag(ResIdTags.quickSettingsPanel),
                            )
                        }
                    }
                }
                if (compactStyle) {
                    Element(Elements.FooterActions, Modifier.sysuiResTag(ResIdTags.qsFooterActions)) {
                        QuickSettingsTheme {
                            AxQsCompactFooter(
                                viewModel = toolbarViewModel,
                                sidePadding = axQsViewModel.spacing.sidePadding.dp,
                                expansionProgress = {
                                    if (isSeparateShade) 1f else viewModel.expansionState.progress
                                },
                                isFullyVisible = {
                                    viewModel.isQsFullyExpanded && !viewModel.isEditing &&
                                        viewModel.isQsVisibleAndAnyShadeExpanded
                                },
                            )
                        }
                    }
                }
            }
            Spacer(
                Modifier.height {
                    if (compactStyle) maxOf(bottomContentPadding, navigationBarPadding)
                    else bottomContentPadding
                }.fillMaxWidth()
            )
        }
    }

    @Composable
    private fun EditModeElement(modifier: Modifier = Modifier) {
        val editModeViewModel = viewModel.containerViewModel.editModeViewModel
        val allTiles by editModeViewModel.tiles.collectAsStateWithLifecycle(initialValue = null)
        val showPanelSettings by editModeViewModel.isPanelSettingsOpen.collectAsStateWithLifecycle()
        var panelSettingsLayout by rememberSaveable {
            mutableStateOf(
                if (viewModel.isInSplitShade || axQsViewModel.useLandscapeLayout) {
                    axQsViewModel.landscapeQsLayout
                } else {
                    AxQsLayout.QS
                }
            )
        }
        val pageState = rememberSaveableStateHolder()
        val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
        val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1

        BackHandler(enabled = viewModel.isEditing) {
            if (showPanelSettings) editModeViewModel.setPanelSettingsOpen(false)
            else editModeViewModel.stopEditing()
        }

        DisposableEffect(Unit) {
            onDispose { pendingEditLayout = null }
        }
        val initialEditLayout =
            pendingEditLayout
                ?: if (useSplitQsPages) {
                    splitQsPagerState?.let {
                        LunarisSplitQsPage.fromIndex(it.currentPage).editLayout
                    }
                } else null

        AnimatedContent(
            targetState = showPanelSettings,
            modifier = modifier.fillMaxSize().padding(top = { viewModel.qqsHeaderHeight }),
            transitionSpec = {
                (fadeIn(effectsSpec) + slideInHorizontally(spatialSpec) {
                    (if (targetState) it / 6 else -it / 6) * direction
                }) togetherWith (fadeOut(effectsSpec) + slideOutHorizontally(spatialSpec) {
                    (if (targetState) -it / 6 else it / 6) * direction
                })
            },
            label = "QsEditorPage",
        ) { settings ->
            pageState.SaveableStateProvider(settings) {
                if (settings) {
                    LunariQsPanelSettings(
                        viewModel = axQsViewModel,
                        initialLayout = panelSettingsLayout,
                        onBack = { editModeViewModel.setPanelSettingsOpen(false) },
                        onDone = editModeViewModel::stopEditing,
                        isSplitShade = viewModel.isInSplitShade,
                    )
                } else {
                    AxQsEditUi(
                        editModeViewModel = editModeViewModel,
                        axQsViewModel = axQsViewModel,
                        allTiles = allTiles,
                        controlPreview = { control, span, columns, style ->
                            AxQsControlPreview(
                                control = control,
                                span = span,
                                maxColumns = columns,
                                sliderStyle = style,
                                brightnessViewModel = viewModel.containerViewModel.brightnessSliderViewModel,
                                volumeViewModel = volumeSliderViewModel,
                                mediaViewModel = axMediaViewModel,
                                axQsViewModel = axQsViewModel,
                                modifier = Modifier.fillMaxSize(),
                            )
                        },
                        onOpenPanelSettings = {
                            panelSettingsLayout = it
                            editModeViewModel.setPanelSettingsOpen(true)
                        },
                        animateItemBounds = true,
                        splitShade = viewModel.isInSplitShade,
                        initialLayout = initialEditLayout,
                        onResetTiles = { editTilesResetInteractor.reset() },
                    )
                }
            }
        }
    }

    private fun Modifier.collapseExpandSemanticAction(label: String): Modifier {
        return viewModel.collapseExpandAccessibilityAction?.let {
            semantics {
                customActions =
                    listOf(
                        CustomAccessibilityAction(label) {
                            it.run()
                            true
                        }
                    )
            }
        } ?: this
    }

    @Composable
    private fun OverlayShadeHeaderHost(
        sceneState: SceneTransitionLayoutState,
        miuiHeaderMotion: com.android.systemui.qs.panels.ui.compose.MiuiQsPanelMotion?,
        sharedLayout: Boolean,
        sharedQsTransitioning: () -> Boolean,
    ) {
        val headerVisible by remember(sceneState) {
            derivedStateOf {
                val editProgress = sceneState.editModeTransitionProgress()
                val splitPageProgress =
                    if (useSplitQsPages) {
                        splitQsPagerState?.let {
                            (it.currentPage + it.currentPageOffsetFraction).coerceIn(0f, 1f)
                        } ?: 0f
                    } else 0f
                val pageHeaderAlpha = (1f - splitPageProgress * 1.45f).coerceIn(0f, 1f)
                (1f - editProgress).coerceIn(0f, 1f) * pageHeaderAlpha > 0f
            }
        }
        if (!headerVisible) return
        val isTransitioning by remember(sceneState, sharedLayout) {
            derivedStateOf {
                if (sharedLayout) sharedQsTransitioning()
                else sceneState.isTransitioningBetween(QuickQuickSettings, QuickSettings)
            }
        }
        CompositionLocalProvider(LocalMiuiQsHeaderMotion provides miuiHeaderMotion) {
            QuickSettingsStatusOverlayHeader(
                headerViewModel = viewModel.containerViewModel.shadeHeaderViewModel,
                isTransitioning = isTransitioning,
                modifier =
                    Modifier.graphicsLayer {
                        val editProgress = sceneState.editModeTransitionProgress()
                        val splitPageProgress =
                            if (useSplitQsPages) {
                                splitQsPagerState?.let {
                                    (it.currentPage + it.currentPageOffsetFraction).coerceIn(0f, 1f)
                                } ?: 0f
                            } else 0f
                        val pageHeaderAlpha = (1f - splitPageProgress * 1.45f).coerceIn(0f, 1f)
                        alpha = (1f - editProgress).coerceIn(0f, 1f) * pageHeaderAlpha
                        scaleX = 1f - (editProgress * 0.08f) - (splitPageProgress * 0.04f)
                        scaleY = 1f - (editProgress * 0.08f) - (splitPageProgress * 0.04f)
                        translationY = -editProgress * 40f - splitPageProgress * 28f
                    },
            )
        }
    }

    @Composable
    private fun QuickSettingsStatusOverlayHeader(
        headerViewModel: ShadeHeaderViewModel,
        isTransitioning: Boolean,
        modifier: Modifier = Modifier,
    ) {
        if (useCompactQsStyle()) {
            AxCompactQuickSettingsHeader(
                viewModel = headerViewModel,
                isTransitioning = isTransitioning,
                expansionProgress = {
                    if (panelSwipeActive) currentPanelSwipeProgress
                    else viewModel.expansionState.progress
                },
                carrierText = axQsViewModel.carrierText,
                sidePadding = axQsViewModel.spacing.sidePadding.dp,
                modifier = modifier.padding(top = quickSettingsHeaderTopPadding()),
            )
            return
        }
        val measuredModifier = modifier.fillMaxWidth()
            .padding(top = quickSettingsHeaderTopPadding())
            .onSizeChanged { if (it.height > 0) overlayHeaderContentHeightPx = it.height }
        if (useTwoRowHeader) {
            val isQuickSettings by remember {
                derivedStateOf { sceneExpansionState.progress >= 0.5f }
            }
            AxSeparatePanelHeader(
                viewModel = headerViewModel,
                showQuickSettings = { panelSwipeSettledOnQs ?: isQuickSettings },
                isTransitioning = isTransitioning,
                carrierText = axQsViewModel.carrierText,
                sidePadding = axQsViewModel.spacing.sidePadding.dp,
                toolbarViewModel = toolbarViewModel,
                swipeProgress = { currentPanelSwipeProgress },
                swipeOverscroll = { currentPanelSwipeOverscroll },
                swipeMidLag = { currentPanelSwipeMidLag },
                openSettings = { action ->
                    activityStarter.postStartActivityDismissingKeyguard(Intent(action), 0)
                },
                modifier = measuredModifier,
            )
            return
        }
        AxQuickSettingsHeader(
            viewModel = headerViewModel,
            carrierText = axQsViewModel.carrierText,
            sidePadding = axQsViewModel.spacing.sidePadding.dp,
            isTransitioning = isTransitioning,
            modifier = measuredModifier,
        )
    }

    @Composable
    private fun quickSettingsHeaderTopPadding(): Dp {
        val isLandscape =
            LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        val defaultPadding =
            if (isLandscape) 4.dp
            else WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
        return (defaultPadding + axQsViewModel.spacing.headerTopOffset.dp).coerceAtLeast(0.dp)
    }

    @Composable
    private fun quickSettingsContentTopPadding(expansionProgress: Float = 0f): Dp {
        if (useCompactQsStyle()) {
            return quickSettingsHeaderTopPadding() +
                AxCompactHeaderDimensions.height(expansionProgress) +
                axQsViewModel.spacing.topPadding.dp
        }
        val statusBarHeight =
            WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val density = LocalDensity.current
        val headerHeight =
            if (overlayHeaderContentHeightPx > 0) {
                with(density) { overlayHeaderContentHeightPx.toDp() }
            } else {
                statusBarHeight + 24.dp
            }
        return quickSettingsHeaderTopPadding() + headerHeight + axQsViewModel.spacing.topPadding.dp
    }

    private fun useOverlayShadeHeader() = true

    private val useTwoRowHeader: Boolean
        get() = isSeparateShade && axQsViewModel.twoRowHeader && !useCompactQsStyle()

    private fun useCompactQsStyle() = axQsViewModel.useCompactStyle && !viewModel.isInSplitShade

    private fun useQsElementAnimation() =
        viewModel.statusBarState == StatusBarState.SHADE && !viewModel.isEditing &&
            !viewModel.isTransitioningToFullShade &&
            axQsViewModel.qsAnimationStyle.animatesElements

    private fun registerDumpable() {
        val instanceId = instanceProvider.getNextId()
        // Add an instanceId because the system may have more than 1 of these when re-inflating and
        // DumpManager doesn't like repeated identifiers. Also, put it first because DumpHandler
        // matches by end.
        val stringId = "$instanceId-MistQSFragmentCompose"
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.CREATED) {
                try {
                    dumpManager.registerNormalDumpable(stringId, this@MistQSFragmentCompose)
                    awaitCancellation()
                } finally {
                    dumpManager.unregisterDumpable(stringId)
                }
            }
        }
    }

    private val clipData
        get() = containerView?.clipData

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.asIndenting().run {
            printSection("NotificationScrimClippingParams") {
                println("isEnabled", clipData?.first)
                println("params", clipData?.second)
            }
            printSection("QQS positioning") {
                println("qqsHeight", "${headerHeight}px")
                println("qqsTop", "${headerTop}px")
                println("qqsBottom", "${headerBottom}px")
                println("qqsLeft", "${headerLeft}px")
                println("qqsPositionOnRoot", qqsPositionOnRoot)
                val rect = Rect()
                getHeaderBoundsOnScreen(rect)
                println("qqsPositionOnScreen", rect)
            }
            println("QQS visible", qqsVisible.value)
            println("bottom QS padding", bottomContentPadding)
            if (::viewModel.isInitialized) {
                printSection("View Model") { viewModel.dump(this@run, args) }
            }
        }
    }
}

private suspend inline fun <Listener : Any, Data> setListenerJob(
    listenerFlow: MutableStateFlow<Listener?>,
    dataFlow: Flow<Data>,
    crossinline onCollect: suspend Listener.(Data) -> Unit,
) {
    coroutineScope {
        try {
            listenerFlow.collectLatest { listenerOrNull ->
                listenerOrNull?.let { currentListener ->
                    launch {
                        // Called when editing mode changes
                        dataFlow.collect { currentListener.onCollect(it) }
                    }
                }
            }
            awaitCancellation()
        } finally {
            listenerFlow.value = null
        }
    }
}

private val instanceProvider =
    object {
        private var currentId = 0

        fun getNextId(): Int {
            return currentId++
        }
    }

private suspend fun synchronizeQsState(
    state: MutableSceneTransitionLayoutState,
    editMode: Flow<Boolean>,
    expansion: Flow<Float?>,
    sharedLayout: Flow<Boolean>,
    swipeProgress: () -> Float,
) {
    coroutineScope {
        val animationScope = this

        var currentTransition: ExpansionTransition? = null

        fun snapTo(scene: SceneKey) {
            state.snapTo(scene)
            currentTransition = null
        }

        combine(editMode, expansion, sharedLayout, ::Triple).collectLatest {
            (editMode, progress, shared) ->
            if (editMode && state.currentScene != SceneKeys.EditMode) {
                state.setTargetScene(SceneKeys.EditMode, animationScope)?.second?.join()
            } else if (!editMode && state.currentScene == SceneKeys.EditMode) {
                state.setTargetScene(SceneKeys.QuickSettings, animationScope)?.second?.join()
            }
            if (!editMode) {
                if (shared) {
                    if (state.currentScene != QuickSettings || currentTransition != null) {
                        snapTo(QuickSettings)
                    }
                    return@collectLatest
                }
                when (progress) {
                    0f -> snapTo(QuickQuickSettings)
                    1f -> snapTo(QuickSettings)
                    else -> {
                        val horizontal = progress == null
                        val transitionKey = if (horizontal) AxQsPanelSwipeTransition else null
                        val transition = currentTransition
                        if (transition != null && transition.key == transitionKey) {
                            if (progress != null) transition.expansionProgress = progress
                            return@collectLatest
                        }

                        val newTransition =
                            ExpansionTransition(
                                initialProgress = progress ?: swipeProgress(),
                                key = transitionKey,
                                swipeProgress = if (horizontal) swipeProgress else null,
                            ).also { currentTransition = it }
                        state.startTransitionImmediately(
                            animationScope = animationScope,
                            transition = newTransition,
                            chain = !horizontal,
                        )
                    }
                }
            }
        }
    }
}

private class ExpansionTransition(
    initialProgress: Float,
    override val key: TransitionKey? = null,
    private val swipeProgress: (() -> Float)? = null,
) :
    TransitionState.Transition.ChangeScene(
        fromScene = QuickQuickSettings,
        toScene = QuickSettings,
    ) {
    override val currentScene: SceneKey
        get() {
            // This should return the logical scene. If the QS STLState is only driven by
            // synchronizeQSState() then it probably does not matter which one we return, this is
            // only used to compute the current user actions of a STL.
            return QuickQuickSettings
        }

    var expansionProgress by mutableFloatStateOf(initialProgress)

    override val progress: Float
        get() = swipeProgress?.invoke() ?: expansionProgress

    override val progressVelocity: Float
        get() = 0f

    override val isInitiatedByUserInput: Boolean
        get() = true

    override val isUserInputOngoing: Boolean
        get() = true

    override val gestureContext: GestureContext? = null

    private val finishCompletable = CompletableDeferred<Unit>()

    override suspend fun run() {
        // This transition runs until it is interrupted by another one.
        finishCompletable.await()
    }

    override fun freezeAndAnimateToCurrentState() {
        finishCompletable.complete(Unit)
    }
}

private const val EDIT_MODE_TIME_MILLIS = 500

/**
 * Performs different touch handling based on the state of the ComposeView:
 * * Ignore touches below the value returned by [clipData.second.top], when clipping is enabled, as
 *   per [clipData.first].
 * * Intercept touches that would overscroll QS forward and instead allow them to be used to close
 *   the shade.
 * * Ignore touches in [isInBottomReservedArea] (bottom area when editing). This allows the shade to
 *   close on bottom swipes when editing when using gesture nav.
 */
private class FrameLayoutTouchPassthrough(
    context: Context,
    private val canScrollQs: CanScrollQs,
    private val emitMotionEventForFalsing: () -> Unit,
    private val logBuffer: TableLogBuffer,
    private val backgroundDispatcher: CoroutineDispatcher,
    private val isInBottomReservedArea: (Float, Float) -> Boolean,
    private val isInBottomCollapseZone: (Float, Int) -> Boolean,
    private val allowPanelSwipe: () -> Boolean,
    private val isQsFullyExpanded: () -> Boolean,
    private val isBrightnessMirrorShowing: () -> Boolean,
    private val miuiQsMotionController: MiuiQsMotionController,
) : FrameLayout(context) {

    private val lastConfig = Configuration(context.resources.configuration)
    var panelSwipeInProgress = false
    private var blockTouchForMirror = false

    init {
        repeatWhenAttached {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launchTraced("FrameLayoutTouchPassthrough.logs", backgroundDispatcher) {
                    _clipData
                        .pairwise(initialValue = false to NotificationScrimClipParams())
                        .collect { (prev, new) ->
                            logBuffer.logDiffs(
                                columnPrefix = PREFIX_PARAMS,
                                prevVal = prev.second,
                                newVal = new.second,
                            )
                            if (prev.first != new.first) {
                                logBuffer.logChange(
                                    columnName = COL_CLIP_ENABLED,
                                    value = new.first,
                                    isInitial = false,
                                )
                            }
                        }
                }
            }
        }
    }

    private val currentClippingPath = Path()

    private val _clipData = MutableStateFlow(false to NotificationScrimClipParams())

    // [first] is enabled and [second] is the clipping params
    var clipData
        get() = _clipData.value
        set(value) {
            if (_clipData.value != value) {
                _clipData.value = value
                dirtyClipData = true
                invalidate()
            }
        }

    fun updateClipData(
        visible: Boolean,
        top: Int,
        bottom: Int,
        leftInset: Int,
        rightInset: Int,
        cornerRadius: Int,
    ) {
        val current = _clipData.value
        val params = current.second
        if (
            current.first == visible &&
                params.top == top &&
                params.bottom == bottom &&
                params.leftInset == leftInset &&
                params.rightInset == rightInset &&
                params.radius == cornerRadius
        ) {
            return
        }
        _clipData.value =
            visible to NotificationScrimClipParams(top, bottom, leftInset, rightInset, cornerRadius)
        dirtyClipData = true
        invalidate()
    }

    var qsVisible: Boolean = false
        set(value) {
            if (value != field) {
                field = value
                invalidate()
            }
        }

    private var dirtyClipData = false

    private val clipEnabled
        get() = clipData.first

    private val clipParams
        get() = clipData.second

    private fun updateClippingPath() {
        currentClippingPath.rewind()
        val (clipEnabled, clipParams) = clipData
        if (clipEnabled) {
            val right = width + clipParams.rightInset
            val left = -clipParams.leftInset
            val top = clipParams.top
            val bottom = clipParams.bottom
            currentClippingPath.addRoundRect(
                left.toFloat(),
                top.toFloat(),
                right.toFloat(),
                bottom.toFloat(),
                clipParams.radius.toFloat(),
                clipParams.radius.toFloat(),
                Path.Direction.CW,
            )
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (dirtyClipData) {
            dirtyClipData = false
            updateClippingPath()
        }

        if (!panelSwipeInProgress && !currentClippingPath.isEmpty) {
            canvas.translate(0f, -translationY)
            canvas.clipOutPath(currentClippingPath)
            canvas.translate(0f, translationY)
        }

        if (qsVisible) {
            // If QS should not be visible, there's no need to draw this tree at all. We do this
            // in the view (instead of in compose) so it's completely synchronized with the clip.
            // As this FrameLayout doesn't have any content, and the ComposeView is the only child,
            // this is equivalent to blocking the draw in `drawChild`.
            super.dispatchDraw(canvas)
        }
    }

    override fun isTransformedTouchPointInView(
        x: Float,
        y: Float,
        child: View?,
        outLocalPoint: PointF?,
    ): Boolean {
        return if (!panelSwipeInProgress && clipEnabled && y + translationY > clipParams.top) {
            false
        } else if (isInBottomReservedArea(x, y)) { // no translation as it's relative to root
            false
        } else {
            super.isTransformedTouchPointInView(x, y, child, outLocalPoint)
        }
    }

    val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    var downY = 0f
    var downX = 0f
    var preventingIntercept = false
    private var startedInBottomCollapseZone = false

    val tilePanelSwipeGesture = QsTilePanelSwipeGesture(touchSlop.toFloat())

    fun onQsScrollGestureStart() {
        preventingIntercept =
            !startedInBottomCollapseZone &&
                !allowPanelSwipe() &&
                (canScrollQs.forward() || canScrollQs.backward())
        parent?.requestDisallowInterceptTouchEvent(preventingIntercept)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            blockTouchForMirror = isBrightnessMirrorShowing()
            if (blockTouchForMirror) {
                canScrollQs.reset()
                tilePanelSwipeGesture.reset()
                miuiQsMotionController.endInteraction()
                parent?.requestDisallowInterceptTouchEvent(true)
            }
        }
        if (blockTouchForMirror) {
            val handled = super.dispatchTouchEvent(event)
            if (
                event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL
            ) {
                blockTouchForMirror = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            return handled
        }
        val action = event.actionMasked
        val allowSwipe =
            (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) &&
                allowPanelSwipe()
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                miuiQsMotionController.beginInteraction()
                canScrollQs.reset()
                startedInBottomCollapseZone = isInBottomCollapseZone(event.y, height)
                tilePanelSwipeGesture.onDown(event.x, event.y)
            }
            MotionEvent.ACTION_MOVE -> tilePanelSwipeGesture.onMove(event.x, event.y, allowSwipe)
            MotionEvent.ACTION_POINTER_DOWN -> tilePanelSwipeGesture.reset()
        }
        val handled = super.dispatchTouchEvent(event)
        if (action == MotionEvent.ACTION_DOWN && handled) {
            if (
                !startedInBottomCollapseZone &&
                    tilePanelSwipeGesture.shouldDisallowInterceptOnDown(allowSwipe)
            ) {
                preventingIntercept = true
                parent?.requestDisallowInterceptTouchEvent(true)
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            tilePanelSwipeGesture.disallowParentIntercept?.let { disallowIntercept ->
                if (disallowIntercept) {
                    if (!preventingIntercept) {
                        preventingIntercept = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                } else if (allowSwipe) {
                    preventingIntercept = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
        }
        if (
            event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
        ) {
            canScrollQs.reset()
            startedInBottomCollapseZone = false
            tilePanelSwipeGesture.reset()
            miuiQsMotionController.endInteraction()
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN && !handled) {
            miuiQsMotionController.endInteraction()
        }
        return handled
    }

    override fun onDetachedFromWindow() {
        if (blockTouchForMirror) {
            blockTouchForMirror = false
            parent?.requestDisallowInterceptTouchEvent(false)
        }
        miuiQsMotionController.endInteraction()
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (blockTouchForMirror) return true
        val action = event.actionMasked
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                preventingIntercept = false
                if (
                    !startedInBottomCollapseZone &&
                        (canScrollQs.forward() || canScrollQs.backward()) &&
                        !allowPanelSwipe()
                ) {
                    preventingIntercept = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                } else if (!canScrollQs.backward()) {
                    return false
                }
            }
            MotionEvent.ACTION_UP -> {
                if (preventingIntercept) {
                    emitMotionEventForFalsing()
                }
            }
        }
        return super.onTouchEvent(event)
    }

    override fun dispatchConfigurationChanged(newConfig: Configuration) {
        if (lastConfig.updateFrom(newConfig) != 0) {
            super.dispatchConfigurationChanged(newConfig)
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (blockTouchForMirror) return true
        // If there's a touch on this view and we can scroll down, we don't want to be intercepted
        val action = ev.actionMasked

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                preventingIntercept = false
                if (
                    !startedInBottomCollapseZone &&
                        (canScrollQs.forward() || canScrollQs.backward()) &&
                        !allowPanelSwipe()
                ) {
                    preventingIntercept = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                downY = ev.y
                downX = ev.x
            }

            MotionEvent.ACTION_MOVE -> {
                val y = ev.y
                val x = ev.x
                val yDiff = y - downY
                val xDiff = x - downX
                val canPageUp = !startedInBottomCollapseZone && canScrollQs.forward()
                val canPageDown = canScrollQs.backward()
                val collapsing = yDiff < -touchSlop && !canPageUp
                val expandingFromCollapsed =
                    yDiff > touchSlop && !canPageDown && tilePanelSwipeGesture.disallowedOnDown &&
                        !isQsFullyExpanded()
                val vertical = Math.abs(xDiff) < Math.abs(yDiff)
                if (
                    vertical && Math.abs(yDiff) > touchSlop &&
                        ((yDiff < 0 && canPageUp) || (yDiff > 0 && canPageDown))
                ) {
                    preventingIntercept = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                } else if (
                    tilePanelSwipeGesture.disallowParentIntercept != true &&
                        Math.abs(xDiff) > touchSlop &&
                        Math.abs(xDiff) > Math.abs(yDiff) * 1.5f &&
                        allowPanelSwipe()
                ) {
                    preventingIntercept = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
                if (
                    (collapsing || expandingFromCollapsed) &&
                        vertical && !tilePanelSwipeGesture.isHorizontal
                ) {
                    preventingIntercept = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
            }
        }
        return super.onInterceptTouchEvent(ev)
    }

    private companion object {
        const val COL_CLIP_ENABLED = "enabled"
        const val PREFIX_PARAMS = "params"
    }
}

private interface CanScrollQs {
    fun reset()

    fun forward(): Boolean

    fun backward(): Boolean
}

private object ResIdTags {
    const val quickSettingsPanel = "quick_settings_panel"
    const val quickQsPanel = "quick_qs_panel"
    const val qsScroll = "expanded_qs_scroll_view"
    const val qsFooterActions = "qs_footer_actions"
}

@Composable private fun qsHorizontalMargin() = dimensionResource(id = R.dimen.qs_horizontal_margin)

@Composable
private fun interactionsConfig() =
    InteractionsConfig(
        hoverOverlayColor = MaterialTheme.colorScheme.onSurface,
        hoverOverlayAlpha = 0.11f,
        pressedOverlayColor = MaterialTheme.colorScheme.onSurface,
        pressedOverlayAlpha = 0.15f,
        // we are OK using this as our content is clipped and all corner radius are larger than this
        surfaceCornerRadius = 16.dp,
    )
