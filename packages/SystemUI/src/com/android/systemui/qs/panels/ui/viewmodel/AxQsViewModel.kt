/*
 * Copyright 2025-2026 AxionOS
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

package com.android.systemui.qs.panels.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.UserHandle
import android.util.Log
import android.widget.RemoteViews
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.internal.jank.InteractionJankMonitor
import com.android.keyguard.CarrierTextManager
import com.android.systemui.animation.DialogCuj
import com.android.systemui.animation.DialogTransitionAnimator
import com.android.systemui.animation.Expandable
import com.android.systemui.classifier.Classifier
import com.android.systemui.classifier.domain.interactor.FalsingInteractor
import com.android.systemui.classifier.domain.interactor.runIfNotFalseTap
import com.android.systemui.common.ui.domain.interactor.ConfigurationInteractor
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.lifecycle.Hydrator
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.qs.QSHost
import com.android.systemui.qs.panels.data.repository.AxQsSettingsRepository
import com.android.systemui.qs.panels.data.repository.LunarisBluetoothArtworkRepository
import com.android.systemui.qs.panels.data.repository.QSColumnsRepository
import com.android.systemui.qs.panels.domain.interactor.LunarisQsDataUsageInteractor
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridLayout
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.android.systemui.qs.panels.shared.model.AxQsGridSection
import com.android.systemui.qs.panels.shared.model.AxQsLayout
import com.android.systemui.qs.panels.shared.model.AxQsLayoutPadding
import com.android.systemui.qs.panels.shared.model.AxQsPanelMode
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsTileStacks
import com.android.systemui.qs.panels.shared.model.AxQsTileStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsRimOption
import com.android.systemui.qs.panels.shared.model.LunarisQsBluetoothTileStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsPhotoFrame
import com.android.systemui.qs.panels.shared.model.LunarisQsWidget
import com.android.systemui.qs.panels.shared.model.LunarisQsWidgetKey
import com.android.systemui.qs.panels.shared.model.LunarisQsSliderKey
import com.android.systemui.qs.panels.shared.model.LunarisQsSliderStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsSpacing
import com.android.systemui.qs.panels.shared.model.LunarisQsMediaStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsMediaWideStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsNotificationMediaStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsTileFolder
import com.android.systemui.qs.panels.shared.model.LunarisQsTileFolderController
import com.android.systemui.qs.panels.ui.edit.LunarisQsPhotoActivity
import com.android.systemui.qs.panels.ui.edit.LunarisQsWidgetActivity
import com.android.systemui.qs.panels.widgets.LunarisQsWidgetService
import com.android.systemui.qs.tiles.base.domain.model.QSTileInput
import com.android.systemui.qs.tiles.base.shared.model.QSTileUserAction
import com.android.systemui.qs.tiles.impl.uimodenight.domain.interactor.UiModeNightTileDataInteractor
import com.android.systemui.qs.tiles.impl.uimodenight.domain.interactor.UiModeNightTileUserActionInteractor
import com.android.systemui.qs.tiles.impl.uimodenight.domain.interactor.model.UiModeNightTileModel
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.shade.data.repository.ShadeRepository
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.android.systemui.statusbar.policy.ui.dialog.viewmodel.ModeTileViewModel
import com.android.systemui.statusbar.policy.ui.dialog.viewmodel.ModesDialogViewModel
import com.android.systemui.user.data.repository.UserRepository
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import javax.inject.Inject
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

class AxQsViewModel
@Inject
constructor(
    private val repository: AxQsSettingsRepository,
    private val activityStarter: ActivityStarter,
    private val userRepository: UserRepository,
    val folderDialogFactory: SystemUIDialogFactory,
    private val dialogTransitionAnimator: DialogTransitionAnimator,
    configurationInteractor: ConfigurationInteractor,
    shadeInteractor: ShadeInteractor,
    shadeRepository: ShadeRepository,
    columnsRepository: QSColumnsRepository,
    carrierTextManagerBuilder: CarrierTextManager.Builder,
    bluetoothArtworkRepository: LunarisBluetoothArtworkRepository,
    dataUsageInteractor: LunarisQsDataUsageInteractor,
    modesDialogViewModel: ModesDialogViewModel,
    darkThemeData: UiModeNightTileDataInteractor,
    private val darkThemeActions: UiModeNightTileUserActionInteractor,
    private val falsingInteractor: FalsingInteractor,
    @ShadeDisplayAware private val context: Context,
) : ExclusiveActivatable() {
    val bluetoothArtwork = bluetoothArtworkRepository.artwork
    val dataUsage = dataUsageInteractor.dataUsage
    val modes = modesDialogViewModel.tiles
    val darkTheme = userRepository.selectedUserInfo.flatMapLatest { user ->
        darkThemeData.tileData(user.userHandle, emptyFlow())
    }

    suspend fun toggleDarkTheme(state: UiModeNightTileModel) {
        darkThemeActions.handleInput(
            QSTileInput(
                userRepository.getSelectedUserInfo().userHandle,
                QSTileUserAction.Click(null),
                state,
            )
        )
    }

    fun onModeClick(mode: ModeTileViewModel) {
        falsingInteractor.runIfNotFalseTap { mode.onClick() }
    }

    fun onModeLongClick(mode: ModeTileViewModel) {
        falsingInteractor.runIfNotFalseTap { mode.onLongClick() }
    }

    fun registerTileSideSwipe() {
        falsingInteractor.isFalseTouch(Classifier.QS_SWIPE_SIDE)
    }

    private val hydrator = Hydrator("AxQsViewModel")
    val sharedQsLayout by
        hydrator.hydratedStateOf(
            traceName = "sharedQsLayout",
            initialValue = repository.sharedQsLayout.value,
            source = repository.sharedQsLayout,
        )
    val sharedQqsRows by
        hydrator.hydratedStateOf(
            traceName = "sharedQqsRows",
            initialValue = repository.sharedQqsRows.value,
            source = repository.sharedQqsRows,
        )
    val useSharedQsLayout: Boolean
        get() = sharedQsLayout && panelMode == AxQsPanelMode.TOGETHER

    private val compactStyle by
        hydrator.hydratedStateOf(
            traceName = "compactStyle",
            initialValue = repository.compactStyle.value,
            source = repository.compactStyle,
        )
    val useCompactStyle: Boolean
        get() = useLandscapeLayout || (compactStyle && panelMode == AxQsPanelMode.TOGETHER)

    fun setCompactStyle(enabled: Boolean) = repository.setCompactStyle(enabled)

    fun setSharedQsLayout(enabled: Boolean) = repository.setSharedQsLayout(enabled)

    fun setSharedQqsRows(rows: Int) = repository.setSharedQqsRows(rows)

    val independentLandscapeLayout by
        hydrator.hydratedStateOf(
            traceName = "independentLandscapeLayout",
            initialValue = repository.independentLandscapeLayout.value,
            source = repository.independentLandscapeLayout,
        )
    val landscapeQsLayout: AxQsLayout
        get() = if (independentLandscapeLayout) AxQsLayout.SPLIT_SHADE else AxQsLayout.QS

    fun setIndependentLandscapeLayout(enabled: Boolean) =
        repository.setIndependentLandscapeLayout(enabled)

    val isShadeBeingDragged by
        hydrator.hydratedStateOf(
            traceName = "isShadeBeingDragged",
            initialValue = false,
            source = shadeInteractor.isUserInteracting,
        )
    val tileAnimationStyle by
        hydrator.hydratedStateOf(
            traceName = "tileAnimationStyle",
            initialValue = repository.tileAnimationStyle.value,
            source = repository.tileAnimationStyle,
        )
    val tileHapticEnabled by
        hydrator.hydratedStateOf(
            traceName = "tileHapticEnabled",
            initialValue = repository.tileHapticEnabled.value,
            source = repository.tileHapticEnabled,
        )
    val brightnessSliderHapticEnabled by
        hydrator.hydratedStateOf(
            traceName = "brightnessSliderHapticEnabled",
            initialValue = repository.brightnessSliderHapticEnabled.value,
            source = repository.brightnessSliderHapticEnabled,
        )
    val volumeSliderHapticEnabled by
        hydrator.hydratedStateOf(
            traceName = "volumeSliderHapticEnabled",
            initialValue = repository.volumeSliderHapticEnabled.value,
            source = repository.volumeSliderHapticEnabled,
        )
    val headerClockStyle by
        hydrator.hydratedStateOf(
            traceName = "headerClockStyle",
            initialValue = repository.headerClockStyle.value,
            source = repository.headerClockStyle,
        )
    @Suppress("DEPRECATION")
    val isShadeTracking by
        hydrator.hydratedStateOf(
            traceName = "isShadeTracking",
            initialValue = false,
            source =
                combine(shadeRepository.legacyShadeTracking, shadeRepository.legacyQsTracking) {
                    shadeTracking, qsTracking -> shadeTracking || qsTracking
                }.distinctUntilChanged(),
        )
    private val photoUserId by
        hydrator.hydratedStateOf(
            traceName = "photoUserId",
            initialValue = userRepository.getSelectedUserInfo().id,
            source = userRepository.selectedUserInfo.map { it.id }.distinctUntilChanged(),
        )
    private val photoFrames by
        hydrator.hydratedStateOf(
            traceName = "photoFrames",
            initialValue = emptyMap<AxQsLayout, LunarisQsPhotoFrame>(),
            source = repository.photoFrames,
        )

    fun photoFrame(layout: AxQsLayout): LunarisQsPhotoFrame =
        photoFrames[layout]?.takeIf { it.userId == photoUserId }
            ?: LunarisQsPhotoFrame()

    private val appWidgets by
        hydrator.hydratedStateOf(
            traceName = "appWidgets",
            initialValue = emptyMap<LunarisQsWidgetKey, LunarisQsWidget>(),
            source = repository.appWidgets,
        )

    fun appWidget(layout: AxQsLayout, control: AxQsControl): LunarisQsWidget =
        appWidgets[LunarisQsWidgetKey(layout, control)]?.takeIf { it.userId == photoUserId }
            ?: LunarisQsWidget()

    fun editAppWidget(layout: AxQsLayout, control: AxQsControl, widthDp: Float, heightDp: Float) {
        activityStarter.startActivity(
            Intent(context, LunarisQsWidgetActivity::class.java)
                .putExtra(LunarisQsWidgetActivity.EXTRA_LAYOUT, layout.name)
                .putExtra(LunarisQsWidgetActivity.EXTRA_CONTROL, control.id)
                .putExtra(LunarisQsWidgetActivity.EXTRA_WIDTH, widthDp)
                .putExtra(LunarisQsWidgetActivity.EXTRA_HEIGHT, heightDp),
            true, null, false, UserHandle.of(userRepository.getSelectedUserInfo().id),
        )
    }

    fun removeAppWidget(layout: AxQsLayout, control: AxQsControl) {
        try {
            context.startServiceAsUser(
                Intent(context, LunarisQsWidgetService::class.java)
                    .setAction(LunarisQsWidgetService.ACTION_CLEAR)
                    .putExtra(LunarisQsWidgetService.EXTRA_LAYOUT, layout.name)
                    .putExtra(LunarisQsWidgetService.EXTRA_CONTROL, control.id),
                UserHandle.of(userRepository.getSelectedUserInfo().id),
            )
        } catch (e: RuntimeException) {
            Log.w("AxQsViewModel", "Cannot remove app widget", e)
        }
    }

    val widgetInteractionHandler = RemoteViews.InteractionHandler { view, intent, response ->
        falsingInteractor.runIfNotFalseTap {
            val options = response.getLaunchOptions(view)
            if (intent.isActivity) {
                activityStarter.startPendingIntentMaybeDismissingKeyguard(
                    intent, true, null, null, options.first, options.second.toBundle(), null,
                )
            } else {
                activityStarter.dismissKeyguardThenExecute(
                    {
                        RemoteViews.startPendingIntent(view, intent, options)
                        false
                    },
                    null,
                    true,
                )
            }
        }
        true
    }

    fun editPhoto(layout: AxQsLayout, widthDp: Float, heightDp: Float) {
        val intent =
            Intent(context, LunarisQsPhotoActivity::class.java)
                .putExtra(LunarisQsPhotoActivity.EXTRA_LAYOUT, layout.name)
                .putExtra(LunarisQsPhotoActivity.EXTRA_WIDTH, widthDp)
                .putExtra(LunarisQsPhotoActivity.EXTRA_HEIGHT, heightDp)
        activityStarter.startActivity(
            intent,
            true,
            null,
            false,
            UserHandle.of(userRepository.getSelectedUserInfo().id),
        )
    }

    private val carrierTextManager by lazy {
        carrierTextManagerBuilder
            .setShowAirplaneMode(true)
            .setShowMissingSim(true)
            .setDebugLocationString("MistQS")
            .build()
    }

    private val networkCarrierText =
        conflatedCallbackFlow<String> {
            val manager = carrierTextManager
            manager.setListening(object : CarrierTextManager.CarrierTextCallback {
                override fun updateCarrierInfo(info: CarrierTextManager.CarrierTextCallbackInfo) {
                    trySend(info.carrierText?.toString()?.trim().orEmpty())
                }
            })
            awaitClose { manager.setListening(null) }
        }.onStart { emit("") }

    val carrierText: String by
        hydrator.hydratedStateOf(
            traceName = "carrierText",
            initialValue = "",
            source = repository.carrierLabelSettings.flatMapLatest { settings ->
                when {
                    settings == null || !settings.showLabel -> flowOf("")
                    settings.customLabel.isNotEmpty() -> flowOf(settings.customLabel)
                    else -> networkCarrierText
                }
            }.distinctUntilChanged(),
        )

    val carrierLabelSettings by
        hydrator.hydratedStateOf("carrierLabelSettings", repository.carrierLabelSettings)

    fun setShowCarrierLabel(userId: Int, show: Boolean) =
        repository.setShowCarrierLabel(userId, show)

    fun setCustomCarrierLabel(userId: Int, label: String) =
        repository.setCustomCarrierLabel(userId, label)

    private val defaultTileIds = QSHost.getDefaultSpecs(context.resources)
    private val normalDefaultColumns by
        hydrator.hydratedStateOf(
            traceName = "normalDefaultColumns",
            initialValue = columnsRepository.defaultColumns,
            source = columnsRepository.columns,
        )
    private val splitShadeDefaultColumns by
        hydrator.hydratedStateOf(
            traceName = "splitShadeDefaultColumns",
            initialValue =
                context.resources.getInteger(R.integer.quick_settings_split_shade_num_columns),
            source = columnsRepository.splitShadeColumns,
        )
    private val screenWidthDp by
        hydrator.hydratedStateOf(
            traceName = "screenWidthDp",
            initialValue = context.resources.configuration.screenWidthDp,
            source =
                configurationInteractor.configurationValues
                    .map { configuration -> configuration.screenWidthDp }
                    .distinctUntilChanged(),
        )
    val isLandscape by
        hydrator.hydratedStateOf(
            traceName = "isLandscape",
            initialValue =
                context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
            source =
                configurationInteractor.configurationValues
                    .map { configuration ->
                        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                    }
                    .distinctUntilChanged(),
        )
    val defaultTileSpecs: List<String>
        get() = defaultTileIds

    private val qsOrder by
        hydrator.hydratedStateOf(
            traceName = "qsOrder",
            initialValue = repository.qsOrder.value ?: (repository.defaultControls + defaultTileIds),
            source = repository.qsOrder,
        )
    private val qqsOrder by
        hydrator.hydratedStateOf(
            traceName = "qqsOrder",
            initialValue = repository.qqsOrder.value ?: (repository.defaultControls + defaultTileIds),
            source = repository.qqsOrder,
        )
    private val qsSpans by
        hydrator.hydratedStateOf(
            traceName = "qsSpans",
            initialValue = repository.qsSpans.value,
            source = repository.qsSpans,
        )
    private val qsNetworkSpans by
        hydrator.hydratedStateOf(
            traceName = "qsNetworkSpans",
            initialValue = repository.qsNetworkSpans.value,
            source = repository.qsNetworkSpans,
        )
    private val qsCustomSpans by
        hydrator.hydratedStateOf(
            traceName = "qsCustomSpans",
            initialValue = repository.qsCustomSpans.value,
            source = repository.qsCustomSpans,
        )
    private val tileFolders by
        hydrator.hydratedStateOf(
            traceName = "tileFolders",
            initialValue = repository.tileFolders.value,
            source = repository.tileFolders,
        )
    private val tileStacks by
        hydrator.hydratedStateOf(
            traceName = "tileStacks",
            initialValue = repository.tileStacks.value,
            source = repository.tileStacks,
        )
    private val qqsSpans by
        hydrator.hydratedStateOf(
            traceName = "qqsSpans",
            initialValue = repository.qqsSpans.value,
            source = repository.qqsSpans,
        )
    private val landscapeOrder by
        hydrator.hydratedStateOf(
            traceName = "landscapeOrder",
            initialValue = repository.landscapeOrder.value ?: (repository.defaultControls + defaultTileIds),
            source = repository.landscapeOrder,
        )
    private val qqsControlOrder by
        hydrator.hydratedStateOf(
            traceName = "qqsControlOrder",
            initialValue = repository.qqsControlOrder.value ?: repository.defaultControls,
            source = repository.qqsControlOrder,
        )
    private val qqsTileOrder by
        hydrator.hydratedStateOf(
            traceName = "qqsTileOrder",
            initialValue = repository.qqsTileOrder.value ?: defaultTileIds,
            source = repository.qqsTileOrder,
        )
    private val qsControlOrder by
        hydrator.hydratedStateOf(
            traceName = "qsControlOrder",
            initialValue = repository.qsControlOrder.value ?: repository.defaultControls,
            source = repository.qsControlOrder,
        )
    private val qsTileOrder by
        hydrator.hydratedStateOf(
            traceName = "qsTileOrder",
            initialValue = repository.qsTileOrder.value ?: defaultTileIds,
            source = repository.qsTileOrder,
        )
    private val qsNetworkControlOrder by
        hydrator.hydratedStateOf(
            traceName = "qsNetworkControlOrder",
            initialValue = repository.qsNetworkControlOrder.value,
            source = repository.qsNetworkControlOrder,
        )
    private val qsNetworkTileOrder by
        hydrator.hydratedStateOf(
            traceName = "qsNetworkTileOrder",
            initialValue = repository.qsNetworkTileOrder.value,
            source = repository.qsNetworkTileOrder,
        )
    private val qsCustomControlOrder by
        hydrator.hydratedStateOf(
            traceName = "qsCustomControlOrder",
            initialValue = repository.qsCustomControlOrder.value,
            source = repository.qsCustomControlOrder,
        )
    private val qsCustomTileOrder by
        hydrator.hydratedStateOf(
            traceName = "qsCustomTileOrder",
            initialValue = repository.qsCustomTileOrder.value,
            source = repository.qsCustomTileOrder,
        )
    private val landscapeControlOrder by
        hydrator.hydratedStateOf(
            traceName = "landscapeControlOrder",
            initialValue = repository.landscapeControlOrder.value ?: repository.defaultControls,
            source = repository.landscapeControlOrder,
        )
    private val landscapeTileOrder by
        hydrator.hydratedStateOf(
            traceName = "landscapeTileOrder",
            initialValue = repository.landscapeTileOrder.value ?: defaultTileIds,
            source = repository.landscapeTileOrder,
        )
    private val splitShadeControlOrder by
        hydrator.hydratedStateOf(
            traceName = "splitShadeControlOrder",
            initialValue = repository.splitShadeControlOrder.value ?: repository.defaultControls,
            source = repository.splitShadeControlOrder,
        )
    private val splitShadeTileOrder by
        hydrator.hydratedStateOf(
            traceName = "splitShadeTileOrder",
            initialValue = repository.splitShadeTileOrder.value ?: defaultTileIds,
            source = repository.splitShadeTileOrder,
        )
    private val qqsControlPositions by
        hydrator.hydratedStateOf(
            traceName = "qqsControlPositions",
            initialValue = emptyMap(),
            source = repository.qqsControlPositions,
        )
    private val qsControlPositions by
        hydrator.hydratedStateOf(
            traceName = "qsControlPositions",
            initialValue = emptyMap(),
            source = repository.qsControlPositions,
        )
    private val qsNetworkControlPositions by
        hydrator.hydratedStateOf(
            traceName = "qsNetworkControlPositions",
            initialValue = emptyMap(),
            source = repository.qsNetworkControlPositions,
        )
    private val qsCustomControlPositions by
        hydrator.hydratedStateOf(
            traceName = "qsCustomControlPositions",
            initialValue = emptyMap(),
            source = repository.qsCustomControlPositions,
        )
    private val landscapeControlPositions by
        hydrator.hydratedStateOf(
            traceName = "landscapeControlPositions",
            initialValue = emptyMap(),
            source = repository.landscapeControlPositions,
        )
    private val landscapeSpans by
        hydrator.hydratedStateOf(
            traceName = "landscapeSpans",
            initialValue = emptyMap(),
            source = repository.landscapeSpans,
        )
    private val splitShadeControlPositions by
        hydrator.hydratedStateOf(
            traceName = "splitShadeControlPositions",
            initialValue = emptyMap(),
            source = repository.splitShadeControlPositions,
        )
    private val splitShadeSpans by
        hydrator.hydratedStateOf(
            traceName = "splitShadeSpans",
            initialValue = emptyMap(),
            source = repository.splitShadeSpans,
        )
    val panelMode by
        hydrator.hydratedStateOf(
            traceName = "panelMode",
            initialValue = repository.panelMode.value,
            source = repository.panelMode,
        )
    val splitNotificationEnabled by
        hydrator.hydratedStateOf(
            traceName = "splitNotificationEnabled",
            initialValue = repository.splitNotificationEnabled.value,
            source = repository.splitNotificationEnabled,
        )
    val useLandscapeLayout: Boolean
        get() = isLandscape && panelMode == AxQsPanelMode.SEPARATE && !splitNotificationEnabled

    private val landscapeUsesPortraitLayout: Boolean
        get() = useLandscapeLayout && !independentLandscapeLayout

    val isQsBypassingShade by
        hydrator.hydratedStateOf(
            traceName = "isQsBypassingShade",
            initialValue = false,
            source = shadeInteractor.isQsBypassingShade,
        )
    var holdQsSceneDuringCollapse by mutableStateOf(false)
        private set

    val quickPanelOnLeft by
        hydrator.hydratedStateOf(
            traceName = "quickPanelOnLeft",
            initialValue = false,
            source = repository.quickPanelOnLeft,
        )
    val panelSwipeEnabled by
        hydrator.hydratedStateOf(
            traceName = "panelSwipeEnabled",
            initialValue = false,
            source = repository.panelSwipeEnabled,
        )
    val miuiQsAnimation by
        hydrator.hydratedStateOf(
            traceName = "miuiQsAnimation",
            initialValue = repository.miuiQsAnimation.value,
            source = repository.miuiQsAnimation,
        )
    val twoRowHeader by
        hydrator.hydratedStateOf(
            traceName = "twoRowHeader",
            initialValue = repository.twoRowHeader.value,
            source = repository.twoRowHeader,
        )

    fun setTwoRowHeader(enabled: Boolean) = repository.setTwoRowHeader(enabled)

    val splitQsPages by
        hydrator.hydratedStateOf(
            traceName = "splitQsPages",
            initialValue = repository.splitQsPages.value,
            source = repository.splitQsPages,
        )

    fun setSplitQsPages(enabled: Boolean) = repository.setSplitQsPages(enabled)

    val splitQsPageIndicatorOnLeft by
        hydrator.hydratedStateOf(
            traceName = "splitQsPageIndicatorOnLeft",
            initialValue = repository.splitQsPageIndicatorOnLeft.value,
            source = repository.splitQsPageIndicatorOnLeft,
        )

    fun setSplitQsPageIndicatorOnLeft(onLeft: Boolean) =
        repository.setSplitQsPageIndicatorOnLeft(onLeft)

    val miuiSplitQsAnimation by
        hydrator.hydratedStateOf(
            traceName = "miuiSplitQsAnimation",
            initialValue = repository.miuiSplitQsAnimation.value,
            source = repository.miuiSplitQsAnimation,
        )

    fun useMiuiQsAnimation(splitShade: Boolean): Boolean =
        if (splitShade || panelMode == AxQsPanelMode.SEPARATE) miuiSplitQsAnimation
        else miuiQsAnimation

    val showWeather by
        hydrator.hydratedStateOf(
            traceName = "showWeather",
            initialValue = true,
            source = repository.showWeather,
        )
    val showSliderPercentage by
        hydrator.hydratedStateOf(
            traceName = "showSliderPercentage",
            initialValue = repository.showSliderPercentage.value,
            source = repository.showSliderPercentage,
        )
    val smoothVolumeSlider by
        hydrator.hydratedStateOf(
            traceName = "smoothVolumeSlider",
            initialValue = repository.smoothVolumeSlider.value,
            source = repository.smoothVolumeSlider,
        )
    val fluidSliderAnimation by
        hydrator.hydratedStateOf(
            traceName = "fluidSliderAnimation",
            initialValue = repository.fluidSliderAnimation.value,
            source = repository.fluidSliderAnimation,
        )
    val arcFlashlight by
        hydrator.hydratedStateOf(
            traceName = "arcFlashlight",
            initialValue = repository.arcFlashlight.value,
            source = repository.arcFlashlight,
        )
    val showDataUsage by
        hydrator.hydratedStateOf(
            traceName = "showDataUsage",
            initialValue = repository.showDataUsage.value,
            source = repository.showDataUsage,
        )
    val autoHideTilePageIndicator by
        hydrator.hydratedStateOf(
            traceName = "autoHideTilePageIndicator",
            initialValue = repository.autoHideTilePageIndicator.value,
            source = repository.autoHideTilePageIndicator,
        )
    val notificationMediaStyle by
        hydrator.hydratedStateOf(
            traceName = "notificationMediaStyle",
            initialValue = repository.notificationMediaStyle.value,
            source = repository.notificationMediaStyle,
        )
    val showNotificationMedia: Boolean
        get() = notificationMediaStyle.isEnabled
    val notificationMediaStatusGlow by
        hydrator.hydratedStateOf(
            traceName = "notificationMediaStatusGlow",
            initialValue = repository.notificationMediaStatusGlow.value,
            source = repository.notificationMediaStatusGlow,
        )
    val mediaTileStatusGlow by
        hydrator.hydratedStateOf(
            traceName = "mediaTileStatusGlow",
            initialValue = repository.mediaTileStatusGlow.value,
            source = repository.mediaTileStatusGlow,
        )
    val fullColorDualTargetTiles by
        hydrator.hydratedStateOf(
            traceName = "fullColorDualTargetTiles",
            initialValue = repository.fullColorDualTargetTiles.value,
            source = repository.fullColorDualTargetTiles,
        )
    val tileStrokeStyle by
        hydrator.hydratedStateOf(
            traceName = "tileStrokeStyle",
            initialValue = repository.tileStrokeStyle.value,
            source = repository.tileStrokeStyle,
        )
    val tileStrokeWidth by
        hydrator.hydratedStateOf(
            traceName = "tileStrokeWidth",
            initialValue = repository.tileStrokeWidth.value,
            source = repository.tileStrokeWidth,
        )
    val sliderStrokeStyle by
        hydrator.hydratedStateOf(
            traceName = "sliderStrokeStyle",
            initialValue = repository.sliderStrokeStyle.value,
            source = repository.sliderStrokeStyle,
        )
    val sliderStrokeWidth by
        hydrator.hydratedStateOf(
            traceName = "sliderStrokeWidth",
            initialValue = repository.sliderStrokeWidth.value,
            source = repository.sliderStrokeWidth,
        )
    val cosTileBackground by
        hydrator.hydratedStateOf(
            traceName = "cosTileBackground",
            initialValue = repository.cosTileBackground.value,
            source = repository.cosTileBackground,
        )
    val iconOnlyActiveColor by
        hydrator.hydratedStateOf(
            traceName = "iconOnlyActiveColor",
            initialValue = repository.iconOnlyActiveColor.value,
            source = repository.iconOnlyActiveColor,
        )
    private val portraitSpacing by
        hydrator.hydratedStateOf(
            traceName = "portraitSpacing",
            initialValue = repository.spacing.value,
            source = repository.spacing,
        )
    private val landscapeSpacing by
        hydrator.hydratedStateOf(
            traceName = "landscapeSpacing",
            initialValue = repository.landscapeSpacing.value,
            source = repository.landscapeSpacing,
        )

    val spacing: LunarisQsSpacing
        get() = spacing(landscape = isLandscape && independentLandscapeLayout)

    fun spacing(landscape: Boolean): LunarisQsSpacing =
        if (landscape) landscapeSpacing else portraitSpacing

    val gradientSettings by
        hydrator.hydratedStateOf(
            traceName = "gradientSettings",
            initialValue = repository.gradientSettings.value,
            source = repository.gradientSettings,
        )
    val tileRimSettings by
        hydrator.hydratedStateOf(
            traceName = "tileRimSettings",
            initialValue = repository.tileRimSettings.value,
            source = repository.tileRimSettings,
        )

    val tileBackgroundGradientSettings by
        hydrator.hydratedStateOf(
            traceName = "tileBackgroundGradientSettings",
            initialValue = repository.tileBackgroundGradientSettings.value,
            source = repository.tileBackgroundGradientSettings,
        )
    val tileStyle by
        hydrator.hydratedStateOf(
            traceName = "tileStyle",
            initialValue = repository.tileStyle.value,
            source = repository.tileStyle,
        )
    val bluetoothTileStyle by
        hydrator.hydratedStateOf(
            traceName = "bluetoothTileStyle",
            initialValue = repository.bluetoothTileStyle.value,
            source = repository.bluetoothTileStyle,
        )
    val mediaStyle by
        hydrator.hydratedStateOf(
            traceName = "mediaStyle",
            initialValue = repository.mediaStyle.value,
            source = repository.mediaStyle,
        )
    val mediaWideStyle by
        hydrator.hydratedStateOf(
            traceName = "mediaWideStyle",
            initialValue = repository.mediaWideStyle.value,
            source = repository.mediaWideStyle,
        )
    val mediaMotionArt by
        hydrator.hydratedStateOf(
            traceName = "mediaMotionArt",
            initialValue = repository.mediaMotionArt.value,
            source = repository.mediaMotionArt,
        )
    private val sliderStyles by
        hydrator.hydratedStateOf(
            traceName = "sliderStyles",
            initialValue = emptyMap(),
            source = repository.sliderStyles,
        )
    private val gridColumns by
        hydrator.hydratedStateOf(
            traceName = "gridColumns",
            initialValue = emptyMap(),
            source = repository.gridColumns,
        )
    private val gridRows by
        hydrator.hydratedStateOf(
            traceName = "gridRows",
            initialValue = emptyMap(),
            source = repository.gridRows,
        )
    private val tileLabels by
        hydrator.hydratedStateOf(
            traceName = "tileLabels",
            initialValue = emptyMap(),
            source = repository.tileLabels,
        )

    fun columns(layout: AxQsGridLayout): Int {
        val default = defaultColumns(layout)
        return (gridColumns[layout] ?: default).coerceIn(columnRange(layout))
    }

    fun columnRange(layout: AxQsGridLayout): IntRange {
        if (layout.section == AxQsGridSection.CONTROLS) {
            return 2..4
        }
        val configuredRange = layout.columnRange(defaultColumns(layout))
        val safeMax = maxColumnsForWidth(layout)
        val last = minOf(configuredRange.last, safeMax).coerceAtLeast(configuredRange.first)
        return configuredRange.first..last
    }

    fun rows(layout: AxQsGridLayout): Int {
        val range = rowRange(layout) ?: return 0
        return (gridRows[layout] ?: defaultRows(layout)).coerceIn(range)
    }

    fun rowRange(layout: AxQsGridLayout): IntRange? {
        if (layout.section != AxQsGridSection.TILES) return null
        return MIN_TILE_GRID_ROWS..MAX_TILE_GRID_ROWS
    }

    fun showTileLabels(layout: AxQsGridLayout): Boolean {
        return tileLabels[layout] ?: layout.showTileLabelsByDefault
    }

    fun orderedIds(
        layout: AxQsLayout,
        section: AxQsGridSection,
        availableIds: List<String>,
        defaultIds: List<String>,
    ): List<String> {
        val available = availableIds.toSet()
        val saved = configuredSectionOrder(layout, section)?.filter(available::contains)
        if (saved != null) return saved
        if (layout == AxQsLayout.QS_NETWORK) {
            return if (section == AxQsGridSection.CONTROLS) {
                defaultNetworkPageIds(available)
            } else {
                emptyList()
            }
        }
        if (layout == AxQsLayout.QS_CUSTOM) {
            val customControls = defaultCustomPageControlIds(available)
            return if (section == AxQsGridSection.CONTROLS) {
                customControls
            } else {
                defaultCustomPageTileIds(available, customControls)
            }
        }
        val legacy = configuredOrder(layout)?.filter { id ->
            id in available && sectionForLegacyId(id, layout) == section
        }
        if (legacy != null) return legacy
        val controlDefaults = defaultControlIds(available)
        return if (section == AxQsGridSection.CONTROLS) {
            controlDefaults
        } else {
            (defaultIds + defaultTileIds).distinct().filter {
                it in available && it !in controlDefaults
            }
        }
    }

    fun order(layout: AxQsLayout, section: AxQsGridSection): List<String>? {
        return configuredSectionOrder(layout, section)
            ?: configuredOrder(layout)
                ?.filter { sectionForLegacyId(it, layout) == section }
    }

    fun isInGrid(id: String, layout: AxQsLayout, section: AxQsGridSection): Boolean {
        val order = order(layout, section)
        if (order != null) return id in order
        return section == AxQsGridSection.CONTROLS && id in DEFAULT_CONTROL_IDS
    }

    private fun configuredOrder(layout: AxQsLayout): List<String>? {
        return when (layout) {
            AxQsLayout.QQS -> qqsOrder
            AxQsLayout.QS -> qsOrder
            AxQsLayout.QS_NETWORK,
            AxQsLayout.QS_CUSTOM -> null
            AxQsLayout.SPLIT_SHADE -> landscapeOrder
        }?.takeIf { it.isNotEmpty() }
    }

    private fun configuredSectionOrder(
        layout: AxQsLayout,
        section: AxQsGridSection,
    ): List<String>? {
        return when (layout) {
            AxQsLayout.QQS ->
                if (section == AxQsGridSection.CONTROLS) qqsControlOrder else qqsTileOrder
            AxQsLayout.QS ->
                if (section == AxQsGridSection.CONTROLS) qsControlOrder else qsTileOrder
            AxQsLayout.QS_NETWORK ->
                if (section == AxQsGridSection.CONTROLS) qsNetworkControlOrder else qsNetworkTileOrder
            AxQsLayout.QS_CUSTOM ->
                if (section == AxQsGridSection.CONTROLS) qsCustomControlOrder else qsCustomTileOrder
            AxQsLayout.SPLIT_SHADE ->
                if (section == AxQsGridSection.CONTROLS) {
                    splitShadeControlOrder ?: landscapeControlOrder
                } else {
                    splitShadeTileOrder ?: landscapeTileOrder
                }
        }
    }

    fun spans(layout: AxQsLayout): Map<String, AxQsSpan> {
        return when (layout) {
            AxQsLayout.QQS -> qqsSpans
            AxQsLayout.QS -> qsSpans
            AxQsLayout.QS_NETWORK -> qsNetworkSpans
            AxQsLayout.QS_CUSTOM -> qsCustomSpans
            AxQsLayout.SPLIT_SHADE -> splitShadeSpans
        }
    }

    fun span(id: String, layout: AxQsLayout, default: AxQsSpan): AxQsSpan {
        val pageDefault =
            when (layout) {
                AxQsLayout.QS_NETWORK -> DEFAULT_NETWORK_PAGE_SPANS[id]
                AxQsLayout.QS_CUSTOM -> DEFAULT_CUSTOM_PAGE_SPANS[id]
                else -> null
            }
        val resolvedDefault =
            pageDefault
                ?: if (
                    default == AxQsSpan.TileDefault &&
                        (id in DEFAULT_NETWORK_IDS || id == BLUETOOTH_TILE_ID)
                ) {
                    AxQsSpan.TileWideDefault
                } else {
                    default
                }
        return if (
            configuredSectionOrder(layout, AxQsGridSection.CONTROLS) == null &&
                configuredOrder(layout) == null
        ) {
            resolvedDefault
        } else {
            spans(layout)[id] ?: resolvedDefault
        }
    }

    fun setOrder(order: List<String>, layout: AxQsLayout, section: AxQsGridSection) {
        repository.setOrder(order, layout, section)
    }

    fun saveLayout(
        layout: AxQsLayout,
        controls: List<String>,
        tiles: List<String>,
        controlSpans: Map<String, AxQsSpan>,
        positions: Map<String, AxQsGridPosition>,
        stacks: Map<String, List<String>>,
        folders: Map<String, LunarisQsTileFolder>,
    ) = repository.saveLayout(layout, controls, tiles, controlSpans, positions, stacks, folders)

    fun folders(
        layout: AxQsLayout,
        activeStacks: Map<String, List<String>> = stacks(layout),
    ): Map<String, LunarisQsTileFolder> {
        return LunarisQsTileFolderController.active(
            tileFolders[layout].orEmpty(),
            order(layout, AxQsGridSection.CONTROLS).orEmpty(),
            activeStacks.values.flatten().toSet(),
        )
    }

    fun setFolderTileStyle(id: String, layout: AxQsLayout, style: AxQsTileStyle?) =
        repository.setFolderTileStyle(id, layout, style)

    fun setFolderTileSpan(id: String, layout: AxQsLayout, spec: String, span: AxQsSpan) =
        repository.setFolderTileSpan(id, layout, spec, span)

    fun onFolderClick(open: () -> Unit) {
        falsingInteractor.runIfNotFalseTap { open() }
    }

    fun showFolderDialog(dialog: SystemUIDialog, expandable: Expandable) {
        val controller =
            expandable.dialogTransitionController(
                DialogCuj(
                    InteractionJankMonitor.CUJ_SHADE_DIALOG_OPEN,
                    FOLDER_DIALOG_INTERACTION_JANK_TAG,
                )
            )
        controller?.let {
            dialogTransitionAnimator.show(
                dialog,
                it,
                animateBackgroundBoundsChange = true,
            )
        } ?: dialog.show()
    }

    fun stacks(layout: AxQsLayout): Map<String, List<String>> =
        AxQsTileStacks.active(
            tileStacks[layout].orEmpty(),
            order(layout, AxQsGridSection.CONTROLS).orEmpty(),
        )

    fun controlPositions(layout: AxQsLayout): Map<String, AxQsGridPosition> {
        return when (layout) {
            AxQsLayout.QQS -> qqsControlPositions
            AxQsLayout.QS -> qsControlPositions
            AxQsLayout.QS_NETWORK -> qsNetworkControlPositions
            AxQsLayout.QS_CUSTOM -> qsCustomControlPositions
            AxQsLayout.SPLIT_SHADE ->
                if (hasSplitShadeOrder()) {
                    splitShadeControlPositions
                } else {
                    landscapeControlPositions
                }
        }
    }

    fun setControlPositions(positions: Map<String, AxQsGridPosition>, layout: AxQsLayout) {
        repository.setControlPositions(positions, layout)
    }

    fun setSpan(id: String, span: AxQsSpan, layout: AxQsLayout, columns: Int) {
        val control = AxQsControl.fromId(id)
        repository.setSpan(
            id,
            if (LunarisQsTileFolderController.isFolderId(id)) {
                LunarisQsTileFolderController.coerceSpan(span, columns)
            } else {
                control?.coerceSpan(span, columns) ?: span.coerceForControlTile(columns)
            },
            layout,
        )
    }

    fun setPanelMode(mode: AxQsPanelMode) = repository.setPanelMode(mode)

    fun setForceQsEvent(forceQsEvent: Boolean) {
        holdQsSceneDuringCollapse = forceQsEvent
    }

    fun clearCollapseGuard() {
        holdQsSceneDuringCollapse = false
    }

    fun setQuickPanelOnLeft(onLeft: Boolean) = repository.setQuickPanelOnLeft(onLeft)

    fun setPanelSwipeEnabled(enabled: Boolean) = repository.setPanelSwipeEnabled(enabled)

    fun setMiuiQsAnimation(enabled: Boolean) = repository.setMiuiQsAnimation(enabled)

    fun setMiuiSplitQsAnimation(enabled: Boolean) = repository.setMiuiSplitQsAnimation(enabled)

    fun setShowWeather(show: Boolean) = repository.setShowWeather(show)

    fun setShowDataUsage(show: Boolean) = repository.setShowDataUsage(show)

    fun setAutoHideTilePageIndicator(enabled: Boolean) =
        repository.setAutoHideTilePageIndicator(enabled)

    fun setNotificationMediaStyle(style: LunarisQsNotificationMediaStyle) =
        repository.setNotificationMediaStyle(style)

    fun setNotificationMediaStatusGlow(enabled: Boolean) =
        repository.setNotificationMediaStatusGlow(enabled)

    fun setMediaTileStatusGlow(enabled: Boolean) = repository.setMediaTileStatusGlow(enabled)

    fun setShowSliderPercentage(show: Boolean) = repository.setShowSliderPercentage(show)
    fun setSmoothVolumeSlider(show: Boolean) = repository.setSmoothVolumeSlider(show)
    fun setFluidSliderAnimation(enabled: Boolean) = repository.setFluidSliderAnimation(enabled)

    fun setArcFlashlight(enabled: Boolean) = repository.setArcFlashlight(enabled)

    fun setTileStrokeStyle(enabled: Boolean) = repository.setTileStrokeStyle(enabled)

    fun setTileStrokeWidth(width: Int) = repository.setTileStrokeWidth(width)

    fun setSliderStrokeStyle(enabled: Boolean) = repository.setSliderStrokeStyle(enabled)

    fun setSliderStrokeWidth(width: Int) = repository.setSliderStrokeWidth(width)

    fun setCosTileBackground(enabled: Boolean) = repository.setCosTileBackground(enabled)

    fun setIconOnlyActiveColor(enabled: Boolean) =
        repository.setIconOnlyActiveColor(enabled)

    fun setFullColorDualTargetTiles(enabled: Boolean) =
        repository.setFullColorDualTargetTiles(enabled)

    fun setGradientEnabled(enabled: Boolean) = repository.setGradientEnabled(enabled)

    fun setGradientSliderOnly(sliderOnly: Boolean) = repository.setGradientSliderOnly(sliderOnly)

    fun setGradientColorMode(mode: Int) = repository.setGradientColorMode(mode)

    fun setGradientAutoStyle(style: Int) = repository.setGradientAutoStyle(style)

    fun setGradientRotation(rotation: Int) = repository.setGradientRotation(rotation)

    fun setGradientStartColor(color: Int) = repository.setGradientStartColor(color)

    fun setGradientEndColor(color: Int) = repository.setGradientEndColor(color)

    fun setTileRimOption(option: LunarisQsRimOption, value: Int) =
        repository.setTileRimOption(option, value)

    fun setTileBackgroundGradientEnabled(enabled: Boolean) =
        repository.setTileBackgroundGradientEnabled(enabled)

    fun setTileBackgroundGradientNotifications(enabled: Boolean) =
        repository.setTileBackgroundGradientNotifications(enabled)

    fun setTileBackgroundGradientColorMode(mode: Int) =
        repository.setTileBackgroundGradientColorMode(mode)

    fun setTileBackgroundGradientAutoStyle(style: Int) =
        repository.setTileBackgroundGradientAutoStyle(style)

    fun setTileBackgroundGradientRotation(rotation: Int) =
        repository.setTileBackgroundGradientRotation(rotation)

    fun setTileBackgroundGradientStartColor(color: Int) =
        repository.setTileBackgroundGradientStartColor(color)

    fun setTileBackgroundGradientEndColor(color: Int) =
        repository.setTileBackgroundGradientEndColor(color)

    fun setTileStyle(style: AxQsTileStyle) = repository.setTileStyle(style)

    fun setTileGap(gap: Int, landscape: Boolean) = repository.setTileGap(gap, landscape)

    fun setSidePadding(padding: Int, landscape: Boolean) =
        repository.setSidePadding(padding, landscape)

    fun setTopPadding(padding: Int, landscape: Boolean) =
        repository.setTopPadding(padding, landscape)

    fun setHeaderTopOffset(offset: Int, landscape: Boolean) =
        repository.setHeaderTopOffset(offset, landscape)

    fun configuredColumns(layout: AxQsGridLayout): Int? =
        gridColumns[layout]?.coerceIn(columnRange(layout))

    fun configuredRows(layout: AxQsGridLayout): Int? =
        rowRange(layout)?.let { gridRows[layout]?.coerceIn(it) }

    fun resetColumns(layout: AxQsGridLayout) = repository.setColumns(layout, 0)

    fun resetRows(layout: AxQsGridLayout) = repository.setRows(layout, 0)

    fun setBluetoothTileStyle(style: LunarisQsBluetoothTileStyle) =
        repository.setBluetoothTileStyle(style)

    fun setMediaStyle(style: LunarisQsMediaStyle) = repository.setMediaStyle(style)

    fun setMediaWideStyle(style: LunarisQsMediaWideStyle) = repository.setMediaWideStyle(style)

    fun setMediaMotionArt(enabled: Boolean) = repository.setMediaMotionArt(enabled)

    fun sliderStyle(
        layout: AxQsLayout,
        control: AxQsControl,
    ): LunarisQsSliderStyle =
        sliderStyles[LunarisQsSliderKey(layout, control.sliderStyleControl)]
            ?: LunarisQsSliderStyle.M3_EXPRESSIVE

    fun setSliderStyle(
        layout: AxQsLayout,
        control: AxQsControl,
        style: LunarisQsSliderStyle,
    ) = repository.setSliderStyle(layout, control.sliderStyleControl, style)

    fun setColumns(layout: AxQsGridLayout, columns: Int) {
        repository.setColumns(layout, columns.coerceIn(columnRange(layout)))
    }

    fun setRows(layout: AxQsGridLayout, rows: Int) {
        rowRange(layout)?.let { repository.setRows(layout, rows.coerceIn(it)) }
    }

    fun setTileLabels(layout: AxQsGridLayout, showLabels: Boolean) {
        if (layout.supportsTileLabels) {
            repository.setTileLabels(layout, showLabels)
        }
    }

    fun resetLayout() {
        val defaultControls =
            listOf("internet", "bt", AxQsControl.MEDIA.id, AxQsControl.BRIGHTNESS.id, AxQsControl.VOLUME.id)
        val defaultTiles = defaultTileIds.filterNot(defaultControls::contains)
        repository.resetLayout(
            defaultControls = defaultControls,
            defaultTiles = defaultTiles,
        )
        val currentUserId = userRepository.getSelectedUserInfo().id
        val widgets = repository.appWidgets.value
        LunarisQsWidgetKey.entries.forEach { key ->
            val widget = widgets[key]
            if (
                widget == null ||
                    widget.userId != currentUserId ||
                    widget.isConfigured ||
                    !widget.showBackground
            ) {
                removeAppWidget(key.layout, key.control)
            }
        }
    }

    override suspend fun onActivated(): Nothing = hydrator.activate()

    fun defaultColumns(layout: AxQsGridLayout): Int =
        if (layout.section == AxQsGridSection.CONTROLS) {
            DEFAULT_CONTROL_COLUMNS
        } else if (layout.isSplitShade) {
            splitShadeDefaultColumns
        } else if (layout.layout == AxQsLayout.QS && landscapeUsesPortraitLayout) {
            (normalDefaultColumns / 2).coerceAtLeast(2)
        } else {
            normalDefaultColumns
        }

    fun defaultRows(layout: AxQsGridLayout): Int =
        if (layout.layout == AxQsLayout.QQS) DEFAULT_QQS_TILE_ROWS else DEFAULT_TILE_GRID_ROWS

    private fun defaultControlIds(available: Set<String>): List<String> {
        val network = DEFAULT_NETWORK_IDS.firstOrNull(available::contains)
        return listOfNotNull(
                network,
                BLUETOOTH_TILE_ID,
                AxQsControl.MEDIA.id,
                AxQsControl.BRIGHTNESS.id,
                AxQsControl.VOLUME.id,
            )
            .filter(available::contains)
            .distinct()
    }

    private fun defaultNetworkPageIds(available: Set<String>): List<String> {
        val hasSplitInternet = "wifi" in available && "cell" in available
        return buildList {
            if ("airplane" in available) add("airplane")
            if (hasSplitInternet) {
                add("wifi")
                add("cell")
            } else {
                DEFAULT_NETWORK_IDS.firstOrNull(available::contains)?.let(::add)
                if ("cell" in available) add("cell")
            }
            NETWORK_PAGE_EXTRA_IDS.forEach { id ->
                if (id in available && id !in this) add(id)
            }
        }
    }

    private fun defaultCustomPageControlIds(available: Set<String>): List<String> {
        val network = DEFAULT_NETWORK_IDS.firstOrNull(available::contains)
        return listOfNotNull(
                AxQsControl.RINGER.id,
                BLUETOOTH_TILE_ID,
                network,
                "airplane",
                "flashlight",
                AxQsControl.MEDIA.id,
            )
            .filter(available::contains)
            .distinct()
    }

    private fun defaultCustomPageTileIds(
        available: Set<String>,
        controls: List<String>,
    ): List<String> {
        val controlSet = controls.toSet()
        return CUSTOM_PAGE_DEFAULT_TILE_IDS.filter { it in available && it !in controlSet }.take(4)
    }

    private fun sectionForLegacyId(id: String, layout: AxQsLayout): AxQsGridSection {
        AxQsControl.fromId(id)?.let { control ->
            return if (control.canUseTileGrid) {
                AxQsGridSection.TILES
            } else {
                AxQsGridSection.CONTROLS
            }
        }
        return if ((spans(layout)[id] ?: AxQsSpan.TileDefault) == AxQsSpan.TileDefault) {
            AxQsGridSection.TILES
        } else {
            AxQsGridSection.CONTROLS
        }
    }

    private fun hasSplitShadeOrder(): Boolean =
        splitShadeControlOrder != null || splitShadeTileOrder != null

    private fun maxColumnsForWidth(layout: AxQsGridLayout): Int {
        val contentWidth = (screenWidthDp - spacing.sidePadding * 2).toFloat()
        val gridWidth =
            if (
                layout.isSplitShade ||
                    (layout.layout == AxQsLayout.QS && landscapeUsesPortraitLayout)
            ) {
                (contentWidth - AxQsLayoutPadding.LANDSCAPE_SPLIT_GRID_SPACING_DP) / 2f
            } else {
                contentWidth
            }
        return ((gridWidth + spacing.tileGap) / (MIN_TILE_WIDTH_DP + spacing.tileGap))
            .toInt()
            .coerceAtLeast(1)
    }

    private companion object {
        const val FOLDER_DIALOG_INTERACTION_JANK_TAG = "lunaris_qs_folder"
        const val MIN_TILE_WIDTH_DP = 56f
        const val MIN_TILE_GRID_ROWS = 1
        const val MAX_TILE_GRID_ROWS = 3
        const val DEFAULT_CONTROL_COLUMNS = 4
        const val DEFAULT_QQS_TILE_ROWS = 2
        const val DEFAULT_TILE_GRID_ROWS = 3
        val DEFAULT_NETWORK_IDS = listOf("wifi", "internet")
        val NETWORK_PAGE_EXTRA_IDS =
            listOf(
                BLUETOOTH_TILE_ID,
                "hotspot",
                "nfc",
                "vpn",
                "dataswitch",
                "usb_tether",
                "vpn_tethering",
                "dns",
                "preferred_network",
                "cast",
            )
        val DEFAULT_NETWORK_PAGE_SPANS =
            mapOf(
                "airplane" to AxQsSpan(4, 1),
                "wifi" to AxQsSpan(2, 2),
                "cell" to AxQsSpan(2, 2),
                "internet" to AxQsSpan(2, 2),
                BLUETOOTH_TILE_ID to AxQsSpan(2, 2),
                "hotspot" to AxQsSpan(2, 2),
                "nfc" to AxQsSpan(4, 1),
                "vpn" to AxQsSpan(4, 1),
                "cast" to AxQsSpan(4, 1),
                "dataswitch" to AxQsSpan(2, 1),
                "usb_tether" to AxQsSpan(2, 1),
                "vpn_tethering" to AxQsSpan(2, 1),
                "dns" to AxQsSpan(2, 1),
                "preferred_network" to AxQsSpan(2, 1),
            )
        val DEFAULT_CUSTOM_PAGE_SPANS =
            mapOf(
                AxQsControl.RINGER.id to AxQsSpan(2, 1),
                BLUETOOTH_TILE_ID to AxQsSpan(2, 1),
                "wifi" to AxQsSpan(2, 1),
                "cell" to AxQsSpan(2, 1),
                "internet" to AxQsSpan(2, 1),
                "airplane" to AxQsSpan(2, 1),
                "flashlight" to AxQsSpan(2, 1),
                AxQsControl.MEDIA.id to AxQsSpan(2, 2),
            )
        val CUSTOM_PAGE_DEFAULT_TILE_IDS =
            listOf("hotspot", "dark", "rotation", "dnd", "battery", "location", "alarm")
        val DEFAULT_CONTROL_IDS =
            setOf(
                BLUETOOTH_TILE_ID,
                AxQsControl.MEDIA.id,
                AxQsControl.BRIGHTNESS.id,
                AxQsControl.VOLUME.id,
            )
        const val BLUETOOTH_TILE_ID = "bt"
    }
}
