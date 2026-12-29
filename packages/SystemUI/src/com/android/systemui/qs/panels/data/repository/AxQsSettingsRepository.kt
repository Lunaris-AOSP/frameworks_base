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

package com.android.systemui.qs.panels.data.repository

import android.provider.Settings
import androidx.compose.runtime.Immutable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.qs.flags.QsCosTileBackground
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridLayout
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.android.systemui.qs.panels.shared.model.AxQsGridSection
import com.android.systemui.qs.panels.shared.model.AxQsLayout
import com.android.systemui.qs.panels.shared.model.AxQsPanelMode
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsTileStacks
import com.android.systemui.qs.panels.shared.model.AxQsTileStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsAnimationStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsRimOption
import com.android.systemui.qs.panels.shared.model.LunarisQsRimSettings
import com.android.systemui.qs.panels.shared.model.LunarisQsBluetoothTileStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsGradientSettings
import com.android.systemui.qs.panels.shared.model.LunarisQsTileBackgroundGradientSettings
import com.android.systemui.qs.panels.shared.model.LunarisQsMediaStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsMediaWideStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsNotificationMediaStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsPhotoFrame
import com.android.systemui.qs.panels.shared.model.LunarisQsWidget
import com.android.systemui.qs.panels.shared.model.LunarisQsWidgetKey
import com.android.systemui.qs.panels.shared.model.LunarisQsSliderKey
import com.android.systemui.qs.panels.shared.model.LunarisQsSliderStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsSpacing
import com.android.systemui.qs.panels.shared.model.LunarisQsStrokeWidths
import com.android.systemui.qs.panels.shared.model.LunarisQsTileFolder
import com.android.systemui.qs.panels.shared.model.LunarisQsTileFolderController
import com.android.systemui.user.data.repository.UserRepository
import com.android.systemui.util.settings.SecureSettings
import com.android.systemui.util.settings.SettingsProxyExt.observerFlow
import com.android.systemui.util.settings.SystemSettings
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@SysUISingleton
class AxQsSettingsRepository
@Inject
constructor(
    private val secureSettings: SecureSettings,
    private val systemSettings: SystemSettings,
    private val userRepository: UserRepository,
    @Application private val applicationScope: CoroutineScope,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) {
    @Immutable
    data class CarrierLabelSettings(val userId: Int, val showLabel: Boolean, val customLabel: String)

    private val spansMutex = Mutex()
    private val spacingMutex = Mutex()
    private val initialUserId = userRepository.getSelectedUserInfo().id
    private val selectedUserId: Flow<Int> =
        userRepository.selectedUserInfo.map { it.id }.distinctUntilChanged()
    val defaultControlSpans: Map<String, AxQsSpan> = parseSpans(DEFAULT_SPANS_STRING)
    val defaultControls: List<String> = DEFAULT_CONTROLS_LIST

    val photoFrames: StateFlow<Map<AxQsLayout, LunarisQsPhotoFrame>> =
        selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(
                        userId,
                        *AxQsLayout.entries.map(LunarisQsPhotoFrame::settingKey).toTypedArray(),
                    )
                    .onStart { emit(Unit) }
                    .map {
                        AxQsLayout.entries.associateWith { layout ->
                            LunarisQsPhotoFrame.fromJson(
                                secureSettings.getStringForUser(
                                    LunarisQsPhotoFrame.settingKey(layout),
                                    userId,
                                ),
                                userId,
                            )
                        }
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, emptyMap())

    val appWidgets: StateFlow<Map<LunarisQsWidgetKey, LunarisQsWidget>> =
        selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(
                        userId,
                        *LunarisQsWidgetKey.entries.map { it.settingKey }.toTypedArray(),
                    )
                    .onStart { emit(Unit) }
                    .map {
                        LunarisQsWidgetKey.entries.associateWith { key ->
                            LunarisQsWidget.fromJson(
                                secureSettings.getStringForUser(key.settingKey, userId),
                                userId,
                            )
                        }
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, emptyMap())

    val qsOrder: StateFlow<List<String>?> = orderSetting(QS_ORDER)
    val qqsOrder: StateFlow<List<String>?> = orderSetting(QQS_ORDER)
    val landscapeOrder: StateFlow<List<String>?> = orderSetting(LANDSCAPE_ORDER)

    val qqsControlOrder: StateFlow<List<String>?> = orderSetting(QQS_CONTROL_ORDER, DEFAULT_CONTROLS_STRING)
    val qqsTileOrder: StateFlow<List<String>?> = orderSetting(QQS_TILE_ORDER)
    val qsControlOrder: StateFlow<List<String>?> = orderSetting(QS_CONTROL_ORDER, DEFAULT_CONTROLS_STRING)
    val qsTileOrder: StateFlow<List<String>?> = orderSetting(QS_TILE_ORDER)
    val qsNetworkControlOrder: StateFlow<List<String>?> = orderSetting(QS_NETWORK_CONTROL_ORDER)
    val qsNetworkTileOrder: StateFlow<List<String>?> = orderSetting(QS_NETWORK_TILE_ORDER)
    val qsCustomControlOrder: StateFlow<List<String>?> = orderSetting(QS_CUSTOM_CONTROL_ORDER)
    val qsCustomTileOrder: StateFlow<List<String>?> = orderSetting(QS_CUSTOM_TILE_ORDER)
    val landscapeControlOrder: StateFlow<List<String>?> = orderSetting(LANDSCAPE_CONTROL_ORDER, DEFAULT_CONTROLS_STRING)
    val landscapeTileOrder: StateFlow<List<String>?> = orderSetting(LANDSCAPE_TILE_ORDER)
    val splitShadeControlOrder: StateFlow<List<String>?> = orderSetting(SPLIT_SHADE_CONTROL_ORDER, DEFAULT_CONTROLS_STRING)
    val splitShadeTileOrder: StateFlow<List<String>?> = orderSetting(SPLIT_SHADE_TILE_ORDER)

    val qsSpans: StateFlow<Map<String, AxQsSpan>> = spansSetting(QS_SPANS)
    val qsNetworkSpans: StateFlow<Map<String, AxQsSpan>> = spansSetting(QS_NETWORK_SPANS, "")
    val qsCustomSpans: StateFlow<Map<String, AxQsSpan>> = spansSetting(QS_CUSTOM_SPANS, "")
    val qqsSpans: StateFlow<Map<String, AxQsSpan>> = spansSetting(QQS_SPANS)
    val landscapeSpans: StateFlow<Map<String, AxQsSpan>> = spansSetting(LANDSCAPE_SPANS)
    val splitShadeSpans: StateFlow<Map<String, AxQsSpan>> = spansSetting(SPLIT_SHADE_SPANS)

    val qqsControlPositions: StateFlow<Map<String, AxQsGridPosition>> = positionsSetting(QQS_CONTROL_POSITIONS)
    val qsControlPositions: StateFlow<Map<String, AxQsGridPosition>> = positionsSetting(QS_CONTROL_POSITIONS)
    val qsNetworkControlPositions: StateFlow<Map<String, AxQsGridPosition>> =
        positionsSetting(QS_NETWORK_CONTROL_POSITIONS)
    val qsCustomControlPositions: StateFlow<Map<String, AxQsGridPosition>> =
        positionsSetting(QS_CUSTOM_CONTROL_POSITIONS)
    val landscapeControlPositions: StateFlow<Map<String, AxQsGridPosition>> = positionsSetting(LANDSCAPE_CONTROL_POSITIONS)
    val splitShadeControlPositions: StateFlow<Map<String, AxQsGridPosition>> = positionsSetting(SPLIT_SHADE_CONTROL_POSITIONS)

    val panelMode: StateFlow<AxQsPanelMode> =
        selectedUserId.flatMapLatest { userId ->
            systemSettings.observerFlow(userId, Settings.System.QS_SPLIT_SHADE)
                .onStart { emit(Unit) }
                .map { systemSettings.getIntForUser(Settings.System.QS_SPLIT_SHADE, 0, userId) }
        }.flowOn(backgroundDispatcher)
            .map(AxQsPanelMode::fromSetting)
            .distinctUntilChanged()
            .stateIn(
                applicationScope,
                SharingStarted.Eagerly,
                AxQsPanelMode.fromSetting(systemSettings.getIntForUser(
                    Settings.System.QS_SPLIT_SHADE, 0, initialUserId
                )),
            )

    val splitNotificationEnabled: StateFlow<Boolean> =
        selectedUserId
            .flatMapLatest { userId ->
                systemSettings.observerFlow(userId, Settings.System.QS_SPLIT_NOTIFICATION)
                    .onStart { emit(Unit) }
                    .map {
                        systemSettings.getIntForUser(
                            Settings.System.QS_SPLIT_NOTIFICATION, 1, userId
                        ) != 0
                    }
            }
            .flowOn(backgroundDispatcher)
            .distinctUntilChanged()
            .stateIn(
                applicationScope,
                SharingStarted.Eagerly,
                systemSettings.getIntForUser(
                    Settings.System.QS_SPLIT_NOTIFICATION,
                    1,
                    initialUserId,
                ) != 0,
            )

    val twoRowHeader = boolSetting(TWO_ROW_HEADER, false)

    fun setTwoRowHeader(enabled: Boolean) = putInt(TWO_ROW_HEADER, enabled.toSetting())

    val splitQsPages: StateFlow<Boolean> = boolSetting(SPLIT_QS_PAGES, false)

    fun setSplitQsPages(enabled: Boolean) {
        putInt(SPLIT_QS_PAGES, enabled.toSetting())
        if (enabled) {
            setSidePadding(LunarisQsSpacing.SIDE_PADDING_RANGE.last, landscape = false)
        }
    }

    val splitQsPageIndicatorOnLeft: StateFlow<Boolean> =
        boolSetting(SPLIT_QS_PAGE_INDICATOR_ON_LEFT, false)

    fun setSplitQsPageIndicatorOnLeft(onLeft: Boolean) =
        putInt(SPLIT_QS_PAGE_INDICATOR_ON_LEFT, onLeft.toSetting())

    val quickPanelOnLeft: StateFlow<Boolean> = boolSetting(QUICK_PANEL_ON_LEFT, false)
    val panelSwipeEnabled: StateFlow<Boolean> = boolSetting(PANEL_SWIPE_ENABLED, false)
    val qsAnimationStyle: StateFlow<LunarisQsAnimationStyle> =
        selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(userId, QS_ANIMATION_STYLE)
                    .onStart { emit(Unit) }
                    .map { readAnimationStyle(userId) }
            }
            .flowOn(backgroundDispatcher)
            .distinctUntilChanged()
            .stateIn(
                applicationScope,
                SharingStarted.Eagerly,
                readAnimationStyle(initialUserId),
            )
    val sharedQsLayout: StateFlow<Boolean> = boolSetting(SHARED_QS_LAYOUT, false)
    val compactStyle: StateFlow<Boolean> =
        boolSetting(
            COMPACT_STYLE,
            default = false,
            initialValue = secureSettings.getIntForUser(COMPACT_STYLE, 0, initialUserId) != 0,
        )
    val independentLandscapeLayout: StateFlow<Boolean> =
        boolSetting(
            INDEPENDENT_LANDSCAPE_LAYOUT,
            default = true,
            initialValue =
                secureSettings.getIntForUser(INDEPENDENT_LANDSCAPE_LAYOUT, 1, initialUserId) != 0,
        )
    val sharedQqsRows: StateFlow<Int> =
        intSetting(SHARED_QQS_ROWS, 2)
            .map { it.coerceIn(2, 4) }
            .distinctUntilChanged()
            .stateIn(applicationScope, SharingStarted.Eagerly, 2)
    val showWeather: StateFlow<Boolean> = boolSetting(SHOW_WEATHER, true)

    val carrierLabelSettings: StateFlow<CarrierLabelSettings?> =
        selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(userId, SHOW_CARRIER_LABEL, CUSTOM_CARRIER_LABEL)
                    .onStart { emit(Unit) }
                    .map<Unit, CarrierLabelSettings?> {
                        CarrierLabelSettings(
                            userId = userId,
                            showLabel =
                                secureSettings.getIntForUser(SHOW_CARRIER_LABEL, 1, userId) != 0,
                            customLabel =
                                secureSettings.getStringForUser(CUSTOM_CARRIER_LABEL, userId)
                                    .orEmpty()
                                    .trim(),
                        )
                    }
                    .onStart { emit(null) }
            }
            .flowOn(backgroundDispatcher)
            .stateIn(
                applicationScope,
                SharingStarted.WhileSubscribed(replayExpirationMillis = 0),
                null,
            )

    val showDataUsage: StateFlow<Boolean> =
        selectedUserId
            .flatMapLatest { userId ->
                systemSettings.observerFlow(userId, Settings.System.QS_SHOW_DATA_USAGE_TILE)
                    .onStart { emit(Unit) }
                    .map {
                        systemSettings.getIntForUser(
                            Settings.System.QS_SHOW_DATA_USAGE_TILE, 1, userId
                        ) == 1
                    }
            }
            .flowOn(backgroundDispatcher)
            .distinctUntilChanged()
            .stateIn(
                applicationScope,
                SharingStarted.Eagerly,
                systemSettings.getIntForUser(
                    Settings.System.QS_SHOW_DATA_USAGE_TILE,
                    1,
                    initialUserId,
                ) == 1,
        )
    val autoHideTilePageIndicator: StateFlow<Boolean> =
        boolSetting(AUTO_HIDE_TILE_PAGE_INDICATOR, false)
    val notificationMediaStyle: StateFlow<LunarisQsNotificationMediaStyle> =
        intSetting(SHOW_NOTIFICATION_MEDIA, LunarisQsNotificationMediaStyle.ONE_UI.settingValue)
            .map(LunarisQsNotificationMediaStyle::fromSetting)
            .distinctUntilChanged()
            .stateIn(
                applicationScope,
                SharingStarted.Eagerly,
                LunarisQsNotificationMediaStyle.fromSetting(
                    secureSettings.getIntForUser(
                        SHOW_NOTIFICATION_MEDIA,
                        LunarisQsNotificationMediaStyle.ONE_UI.settingValue,
                        initialUserId,
                    )
                ),
            )
    val notificationMediaStatusGlow: StateFlow<Boolean> =
        boolSetting(
            NOTIFICATION_MEDIA_STATUS_GLOW,
            default = true,
            initialValue =
                secureSettings.getIntForUser(
                    NOTIFICATION_MEDIA_STATUS_GLOW,
                    1,
                    initialUserId,
                ) != 0,
        )
    val mediaTileStatusGlow: StateFlow<Boolean> = boolSetting(MEDIA_TILE_STATUS_GLOW, false)
    val showSliderPercentage: StateFlow<Boolean> = boolSetting(SHOW_SLIDER_PERCENTAGE, false)
    val smoothVolumeSlider: StateFlow<Boolean> = boolSetting(SMOOTH_VOLUME_SLIDER, false)
    val fluidSliderAnimation: StateFlow<Boolean> = boolSetting(FLUID_SLIDER_ANIMATION, false)
    val arcFlashlight: StateFlow<Boolean> = boolSetting(ARC_FLASHLIGHT, false)
    val tileStrokeStyle: StateFlow<Boolean> = strokeStyleSetting(TILE_STROKE_STYLE)
    val tileStrokeWidth: StateFlow<Int> =
        strokeWidthSetting(TILE_STROKE_WIDTH, LunarisQsStrokeWidths.DEFAULT_TILE)
    val sliderStrokeStyle: StateFlow<Boolean> = strokeStyleSetting(SLIDER_STROKE_STYLE)
    val sliderStrokeWidth: StateFlow<Int> =
        strokeWidthSetting(SLIDER_STROKE_WIDTH, LunarisQsStrokeWidths.DEFAULT_SLIDER)
    val cosTileBackground: StateFlow<Boolean> = boolSetting(COS_TILE_BACKGROUND, false)
    val iconOnlyActiveColor: StateFlow<Boolean> = boolSetting(ICON_ONLY_ACTIVE_COLOR, false)

    val fullColorDualTargetTiles: StateFlow<Boolean> =
        selectedUserId
            .flatMapLatest { userId ->
                systemSettings
                    .observerFlow(userId, Settings.System.DUAL_TARGET_TILE_STYLE)
                    .onStart { emit(Unit) }
                    .map {
                        systemSettings.getIntForUser(
                            Settings.System.DUAL_TARGET_TILE_STYLE,
                            0,
                            userId,
                        ) == 1
                    }
            }
            .flowOn(backgroundDispatcher)
            .distinctUntilChanged()
            .stateIn(applicationScope, SharingStarted.Eagerly, false)

    val gradientSettings: StateFlow<LunarisQsGradientSettings> =
        selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(
                        userId,
                        GRADIENT_ENABLED,
                        GRADIENT_SLIDER_ONLY,
                        GRADIENT_COLOR_MODE,
                        GRADIENT_AUTO_STYLE,
                        GRADIENT_ROTATION,
                        GRADIENT_START_COLOR,
                        GRADIENT_END_COLOR,
                    )
                    .onStart { emit(Unit) }
                    .map {
                        LunarisQsGradientSettings(
                            enabled =
                                secureSettings.getIntForUser(GRADIENT_ENABLED, 0, userId) != 0,
                            sliderOnly =
                                secureSettings.getIntForUser(GRADIENT_SLIDER_ONLY, 0, userId) != 0,
                            colorMode =
                                secureSettings
                                    .getIntForUser(GRADIENT_COLOR_MODE, 0, userId)
                                    .coerceIn(0, 1),
                            autoStyle =
                                secureSettings
                                    .getIntForUser(GRADIENT_AUTO_STYLE, 0, userId)
                                    .coerceIn(0, 1),
                            rotation =
                                secureSettings
                                    .getIntForUser(GRADIENT_ROTATION, 0, userId)
                                    .coerceIn(0, 360),
                            startColor = optionalColorSetting(GRADIENT_START_COLOR, userId),
                            endColor = optionalColorSetting(GRADIENT_END_COLOR, userId),
                        )
                    }
            }
            .flowOn(backgroundDispatcher)
            .distinctUntilChanged()
            .stateIn(applicationScope, SharingStarted.Eagerly, LunarisQsGradientSettings())

    val tileRimSettings: StateFlow<LunarisQsRimSettings> =
        selectedUserId
            .flatMapLatest { userId ->
                val options = LunarisQsRimOption.entries
                val keys = options.map { it.key }.toTypedArray()
                secureSettings.observerFlow(userId, *keys)
                    .onStart { emit(Unit) }
                    .map {
                        LunarisQsRimSettings(
                            options.associateWith {
                                secureSettings.getIntForUser(it.key, it.default, userId)
                            }
                        )
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, LunarisQsRimSettings())

    fun setTileRimOption(option: LunarisQsRimOption, value: Int) =
        putInt(option.key, value.coerceIn(option.range))

    val tileBackgroundGradientSettings: StateFlow<LunarisQsTileBackgroundGradientSettings> =
        selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(
                        userId,
                        TILE_BG_GRADIENT_ENABLED,
                        TILE_BG_GRADIENT_NOTIFICATIONS,
                        TILE_BG_GRADIENT_COLOR_MODE,
                        TILE_BG_GRADIENT_AUTO_STYLE,
                        TILE_BG_GRADIENT_ROTATION,
                        TILE_BG_GRADIENT_START_COLOR,
                        TILE_BG_GRADIENT_END_COLOR,
                    )
                    .onStart { emit(Unit) }
                    .map {
                        LunarisQsTileBackgroundGradientSettings(
                            enabled =
                                secureSettings.getIntForUser(
                                    TILE_BG_GRADIENT_ENABLED,
                                    0,
                                    userId,
                                ) != 0,
                            colorMode =
                                secureSettings
                                    .getIntForUser(TILE_BG_GRADIENT_COLOR_MODE, 0, userId)
                                    .coerceIn(0, 1),
                            autoStyle =
                                secureSettings
                                    .getIntForUser(TILE_BG_GRADIENT_AUTO_STYLE, 0, userId)
                                    .coerceIn(0, 1),
                            rotation =
                                secureSettings
                                    .getIntForUser(TILE_BG_GRADIENT_ROTATION, 0, userId)
                                    .coerceIn(0, 360),
                            startColor = optionalColorSetting(TILE_BG_GRADIENT_START_COLOR, userId),
                            endColor = optionalColorSetting(TILE_BG_GRADIENT_END_COLOR, userId),
                            applyToNotifications =
                                secureSettings.getIntForUser(
                                    TILE_BG_GRADIENT_NOTIFICATIONS,
                                    0,
                                    userId,
                                ) != 0,
                        )
                    }
            }
            .flowOn(backgroundDispatcher)
            .distinctUntilChanged()
            .stateIn(
                applicationScope,
                SharingStarted.Eagerly,
                LunarisQsTileBackgroundGradientSettings(),
            )

    val tileStyle: StateFlow<AxQsTileStyle> =
        intSetting(TILE_STYLE, AxQsTileStyle.PILL.settingValue)
            .map(AxQsTileStyle::fromSetting)
            .distinctUntilChanged()
            .stateIn(applicationScope, SharingStarted.Eagerly, AxQsTileStyle.PILL)

    val spacing: StateFlow<LunarisQsSpacing> = spacingSetting(landscape = false)
    val landscapeSpacing: StateFlow<LunarisQsSpacing> = spacingSetting(landscape = true)

    val sliderStyles: StateFlow<Map<LunarisQsSliderKey, LunarisQsSliderStyle>> =
        sliderStyleSettings()

    val bluetoothTileStyle: StateFlow<LunarisQsBluetoothTileStyle> =
        intSetting(BLUETOOTH_TILE_STYLE, LunarisQsBluetoothTileStyle.CLASSIC.settingValue)
            .map(LunarisQsBluetoothTileStyle::fromSetting)
            .distinctUntilChanged()
            .stateIn(applicationScope, SharingStarted.Eagerly, LunarisQsBluetoothTileStyle.CLASSIC)

    val mediaStyle: StateFlow<LunarisQsMediaStyle> =
        intSetting(MEDIA_STYLE, LunarisQsMediaStyle.ARTWORK.settingValue)
            .map(LunarisQsMediaStyle::fromSetting)
            .distinctUntilChanged()
            .stateIn(applicationScope, SharingStarted.Eagerly, LunarisQsMediaStyle.ARTWORK)

    val mediaWideStyle: StateFlow<LunarisQsMediaWideStyle> =
        intSetting(MEDIA_WIDE_STYLE, LunarisQsMediaWideStyle.ARTWORK.settingValue)
            .map(LunarisQsMediaWideStyle::fromSetting)
            .distinctUntilChanged()
            .stateIn(applicationScope, SharingStarted.Eagerly, LunarisQsMediaWideStyle.ARTWORK)

    val mediaMotionArt: StateFlow<Boolean> = boolSetting(MEDIA_MOTION_ART, false)

    val gridColumns: StateFlow<Map<AxQsGridLayout, Int>> =
        gridSettings(AxQsGridLayout.entries, ::gridColumnsKey)

    val gridRows: StateFlow<Map<AxQsGridLayout, Int>> =
        gridSettings(AxQsGridLayout.entries.filter { it.section == AxQsGridSection.TILES }, ::gridRowsKey)

    val tileLabels: StateFlow<Map<AxQsGridLayout, Boolean>> = tileLabelSettings()

    val tileStacks: StateFlow<Map<AxQsLayout, Map<String, List<String>>>> =
        selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(userId, *STACK_KEYS.values.toTypedArray())
                    .onStart { emit(Unit) }
                    .map {
                        STACK_KEYS.mapValues { (_, key) ->
                            AxQsTileStacks.decode(secureSettings.getStringForUser(key, userId))
                        }
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, emptyMap())

    val tileFolders: StateFlow<Map<AxQsLayout, Map<String, LunarisQsTileFolder>>> =
        selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(userId, *FOLDER_KEYS.values.toTypedArray())
                    .onStart { emit(Unit) }
                    .map {
                        FOLDER_KEYS.mapValues { (_, key) ->
                            LunarisQsTileFolderController.decode(
                                secureSettings.getStringForUser(key, userId)
                            )
                        }
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, emptyMap())

    val tileAnimationStyle: StateFlow<Int> =
        selectedUserId
            .flatMapLatest { userId ->
                systemSettings
                    .observerFlow(userId, Settings.System.QS_TILE_ANIMATION_STYLE)
                    .onStart { emit(Unit) }
                    .map {
                        systemSettings.getIntForUser(
                            Settings.System.QS_TILE_ANIMATION_STYLE, 0, userId
                        )
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, 0)

    val tileHapticEnabled: StateFlow<Boolean> =
        selectedUserId
            .flatMapLatest { userId ->
                systemSettings
                    .observerFlow(userId, Settings.System.QS_TILE_HAPTIC)
                    .onStart { emit(Unit) }
                    .map {
                        systemSettings.getIntForUser(Settings.System.QS_TILE_HAPTIC, 1, userId) == 1
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, true)

    val brightnessSliderHapticEnabled: StateFlow<Boolean> =
        selectedUserId
            .flatMapLatest { userId ->
                systemSettings
                    .observerFlow(userId, Settings.System.QS_BRIGHTNESS_SLIDER_HAPTIC)
                    .onStart { emit(Unit) }
                    .map {
                        systemSettings.getIntForUser(
                            Settings.System.QS_BRIGHTNESS_SLIDER_HAPTIC, 1, userId
                        ) == 1
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, true)

    val volumeSliderHapticEnabled: StateFlow<Boolean> =
        selectedUserId
            .flatMapLatest { userId ->
                systemSettings
                    .observerFlow(userId, Settings.System.QS_VOLUME_SLIDER_HAPTIC)
                    .onStart { emit(Unit) }
                    .map {
                        systemSettings.getIntForUser(
                            Settings.System.QS_VOLUME_SLIDER_HAPTIC, 1, userId
                        ) == 1
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, true)

    val headerClockStyle: StateFlow<Int> =
        selectedUserId
            .flatMapLatest { userId ->
                systemSettings
                    .observerFlow(userId, "qs_header_clock_style")
                    .onStart { emit(Unit) }
                    .map { systemSettings.getIntForUser("qs_header_clock_style", 0, userId) }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, 0)

    fun setOrder(order: List<String>, layout: AxQsLayout, section: AxQsGridSection) {
        putString(sectionOrderKey(layout, section), order.distinct())
    }

    fun setSpan(id: String, span: AxQsSpan, layout: AxQsLayout) {
        val userId = userRepository.getSelectedUserInfo().id
        val key = spansKey(layout)
        applicationScope.launch(backgroundDispatcher) {
            spansMutex.withLock {
                val order = controlOrderKeys(key).firstNotNullOfOrNull {
                    secureSettings.getStringForUser(it, userId)
                }
                val spans = parseSpans(secureSettings.getStringForUser(key, userId), order).toMutableMap()
                spans[id] = span
                val value = spans.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }
                secureSettings.putStringForUser(key, value, null, false, userId, true)
            }
        }
    }

    fun setControlPositions(positions: Map<String, AxQsGridPosition>, layout: AxQsLayout) {
        val value = positions.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }
        putString(controlPositionsKey(layout), value)
    }

    fun saveLayout(
        layout: AxQsLayout,
        controls: List<String>,
        tiles: List<String>,
        controlSpans: Map<String, AxQsSpan>,
        positions: Map<String, AxQsGridPosition>,
        stacks: Map<String, List<String>>,
        folders: Map<String, LunarisQsTileFolder>,
    ) {
        val userId = userRepository.getSelectedUserInfo().id
        applicationScope.launch(backgroundDispatcher) {
            spansMutex.withLock {
                val key = spansKey(layout)
                val order =
                    controlOrderKeys(key).firstNotNullOfOrNull {
                        secureSettings.getStringForUser(it, userId)
                    }
                val spans =
                    parseSpans(secureSettings.getStringForUser(key, userId), order) + controlSpans
                val activeStacks = AxQsTileStacks.active(stacks, controls)
                val activeFolders =
                    LunarisQsTileFolderController.active(
                        folders,
                        controls,
                        activeStacks.values.flatten().toSet(),
                    )
                val groupedSpecs =
                    activeStacks.values.flatten().toSet() +
                        activeFolders.values.flatMap { it.tileSpecs }
                val activeControls =
                    controls.filter {
                        it !in groupedSpecs &&
                            (!LunarisQsTileFolderController.isFolderId(it) || it in activeFolders)
                    }
                val folderValue = LunarisQsTileFolderController.encode(activeFolders)
                val values =
                    mapOf(
                        FOLDER_KEYS.getValue(layout) to folderValue,
                        STACK_KEYS.getValue(layout) to AxQsTileStacks.encode(activeStacks),
                        key to
                            spans.entries
                                .sortedBy { it.key }
                                .joinToString(",") { "${it.key}=${it.value}" },
                        controlPositionsKey(layout) to
                            positions.entries
                                .sortedBy { it.key }
                                .joinToString(",") { "${it.key}=${it.value}" },
                        sectionOrderKey(layout, AxQsGridSection.CONTROLS) to
                            activeControls.distinct().joinToString(","),
                        sectionOrderKey(layout, AxQsGridSection.TILES) to
                            tiles.distinct().filterNot(groupedSpecs::contains).joinToString(","),
                    )
                values.forEach { (setting, value) ->
                    secureSettings.putStringForUser(setting, value, null, false, userId, true)
                }
            }
        }
    }

    fun setFolderTileStyle(id: String, layout: AxQsLayout, style: AxQsTileStyle?) =
        updateFolder(id, layout) { it.copy(tileStyle = style) }

    fun setFolderTileSpan(id: String, layout: AxQsLayout, spec: String, span: AxQsSpan) =
        updateFolder(id, layout) { folder ->
            if (spec in folder.tileSpecs) {
                folder.copy(tileSpans = folder.tileSpans + (spec to span.coerceForControlTile(4)))
            } else {
                folder
            }
        }

    private fun updateFolder(
        id: String,
        layout: AxQsLayout,
        update: (LunarisQsTileFolder) -> LunarisQsTileFolder,
    ) {
        val userId = userRepository.getSelectedUserInfo().id
        applicationScope.launch(backgroundDispatcher) {
            spansMutex.withLock {
                val currentKey = FOLDER_KEYS.getValue(layout)
                val folders =
                    LunarisQsTileFolderController.decode(
                        secureSettings.getStringForUser(currentKey, userId)
                    )
                val folder = folders[id] ?: return@withLock
                val value =
                    LunarisQsTileFolderController.encode(folders + (id to update(folder)))
                secureSettings.putStringForUser(currentKey, value, null, false, userId, true)
            }
        }
    }

    fun setPanelMode(mode: AxQsPanelMode) {
        val userId = userRepository.getSelectedUserInfo().id
        applicationScope.launch(backgroundDispatcher) {
            systemSettings.putIntForUser(Settings.System.QS_SPLIT_SHADE, mode.settingValue, userId)
        }
    }

    fun setQuickPanelOnLeft(onLeft: Boolean) {
        putInt(QUICK_PANEL_ON_LEFT, onLeft.toSetting())
    }

    fun setPanelSwipeEnabled(enabled: Boolean) = putInt(PANEL_SWIPE_ENABLED, enabled.toSetting())

    fun setQsAnimationStyle(style: LunarisQsAnimationStyle) =
        putInt(QS_ANIMATION_STYLE, style.settingValue)

    fun setSharedQsLayout(enabled: Boolean) = putInt(SHARED_QS_LAYOUT, enabled.toSetting())

    fun setCompactStyle(enabled: Boolean) = putInt(COMPACT_STYLE, enabled.toSetting())

    fun setSharedQqsRows(rows: Int) = putInt(SHARED_QQS_ROWS, rows.coerceIn(2, 4))

    fun setIndependentLandscapeLayout(enabled: Boolean) =
        putInt(INDEPENDENT_LANDSCAPE_LAYOUT, enabled.toSetting())

    fun setShowWeather(show: Boolean) = putInt(SHOW_WEATHER, show.toSetting())

    fun setShowCarrierLabel(userId: Int, show: Boolean) {
        if (userId == userRepository.getSelectedUserInfo().id) {
            putInt(SHOW_CARRIER_LABEL, show.toSetting(), userId)
        }
    }

    fun setCustomCarrierLabel(userId: Int, label: String) {
        if (userId == userRepository.getSelectedUserInfo().id) {
            putString(CUSTOM_CARRIER_LABEL, label.lineSequence().joinToString(" ").trim(), userId)
        }
    }

    fun setShowDataUsage(show: Boolean) {
        val userId = userRepository.getSelectedUserInfo().id
        applicationScope.launch(backgroundDispatcher) {
            systemSettings.putIntForUser(
                Settings.System.QS_SHOW_DATA_USAGE_TILE, show.toSetting(), userId
            )
        }
    }

    fun setAutoHideTilePageIndicator(enabled: Boolean) =
        putInt(AUTO_HIDE_TILE_PAGE_INDICATOR, enabled.toSetting())

    fun setNotificationMediaStyle(style: LunarisQsNotificationMediaStyle) =
        putInt(SHOW_NOTIFICATION_MEDIA, style.settingValue)

    fun setNotificationMediaStatusGlow(enabled: Boolean) =
        putInt(NOTIFICATION_MEDIA_STATUS_GLOW, enabled.toSetting())

    fun setMediaTileStatusGlow(enabled: Boolean) = putInt(MEDIA_TILE_STATUS_GLOW, enabled.toSetting())

    fun setShowSliderPercentage(show: Boolean) = putInt(SHOW_SLIDER_PERCENTAGE, show.toSetting())
    fun setSmoothVolumeSlider(show: Boolean) = putInt(SMOOTH_VOLUME_SLIDER, show.toSetting())
    fun setFluidSliderAnimation(enabled: Boolean) =
        putInt(FLUID_SLIDER_ANIMATION, enabled.toSetting())

    fun setArcFlashlight(enabled: Boolean) =
        putInt(ARC_FLASHLIGHT, enabled.toSetting())

    fun setTileStrokeStyle(enabled: Boolean) = putInt(TILE_STROKE_STYLE, enabled.toSetting())

    fun setTileStrokeWidth(width: Int) =
        putInt(TILE_STROKE_WIDTH, width.coerceIn(LunarisQsStrokeWidths.RANGE))

    fun setSliderStrokeStyle(enabled: Boolean) = putInt(SLIDER_STROKE_STYLE, enabled.toSetting())

    fun setSliderStrokeWidth(width: Int) =
        putInt(SLIDER_STROKE_WIDTH, width.coerceIn(LunarisQsStrokeWidths.RANGE))

    fun setCosTileBackground(enabled: Boolean) = putInt(COS_TILE_BACKGROUND, enabled.toSetting())

    fun setIconOnlyActiveColor(enabled: Boolean) =
        putInt(ICON_ONLY_ACTIVE_COLOR, enabled.toSetting())

    fun setFullColorDualTargetTiles(enabled: Boolean) {
        val userId = userRepository.getSelectedUserInfo().id
        applicationScope.launch(backgroundDispatcher) {
            systemSettings.putIntForUser(
                Settings.System.DUAL_TARGET_TILE_STYLE,
                enabled.toSetting(),
                userId,
            )
        }
    }

    fun setGradientEnabled(enabled: Boolean) = putInt(GRADIENT_ENABLED, enabled.toSetting())

    fun setGradientSliderOnly(sliderOnly: Boolean) =
        putInt(GRADIENT_SLIDER_ONLY, sliderOnly.toSetting())

    fun setGradientColorMode(mode: Int) = putInt(GRADIENT_COLOR_MODE, mode.coerceIn(0, 1))

    fun setGradientAutoStyle(style: Int) = putInt(GRADIENT_AUTO_STYLE, style.coerceIn(0, 1))

    fun setGradientRotation(rotation: Int) = putInt(GRADIENT_ROTATION, rotation.coerceIn(0, 360))

    fun setGradientStartColor(color: Int) = putInt(GRADIENT_START_COLOR, color)

    fun setGradientEndColor(color: Int) = putInt(GRADIENT_END_COLOR, color)

    fun setTileBackgroundGradientEnabled(enabled: Boolean) =
        putInt(TILE_BG_GRADIENT_ENABLED, enabled.toSetting())

    fun setTileBackgroundGradientNotifications(enabled: Boolean) =
        putInt(TILE_BG_GRADIENT_NOTIFICATIONS, enabled.toSetting())

    fun setTileBackgroundGradientColorMode(mode: Int) =
        putInt(TILE_BG_GRADIENT_COLOR_MODE, mode.coerceIn(0, 1))

    fun setTileBackgroundGradientAutoStyle(style: Int) =
        putInt(TILE_BG_GRADIENT_AUTO_STYLE, style.coerceIn(0, 1))

    fun setTileBackgroundGradientRotation(rotation: Int) =
        putInt(TILE_BG_GRADIENT_ROTATION, rotation.coerceIn(0, 360))

    fun setTileBackgroundGradientStartColor(color: Int) =
        putInt(TILE_BG_GRADIENT_START_COLOR, color)

    fun setTileBackgroundGradientEndColor(color: Int) =
        putInt(TILE_BG_GRADIENT_END_COLOR, color)

    fun setTileStyle(style: AxQsTileStyle) = putInt(TILE_STYLE, style.settingValue)

    fun setBluetoothTileStyle(style: LunarisQsBluetoothTileStyle) =
        putInt(BLUETOOTH_TILE_STYLE, style.settingValue)

    fun setMediaStyle(style: LunarisQsMediaStyle) = putInt(MEDIA_STYLE, style.settingValue)

    fun setMediaWideStyle(style: LunarisQsMediaWideStyle) =
        putInt(MEDIA_WIDE_STYLE, style.settingValue)

    fun setMediaMotionArt(enabled: Boolean) = putInt(MEDIA_MOTION_ART, enabled.toSetting())

    fun setTileGap(gap: Int, landscape: Boolean) =
        setSpacing(
            TILE_GAP,
            gap.coerceIn(LunarisQsSpacing.TILE_GAP_RANGE),
            LunarisQsSpacing().tileGap,
            landscape,
        )

    fun setSidePadding(padding: Int, landscape: Boolean) =
        setSpacing(
            SIDE_PADDING,
            padding.coerceIn(LunarisQsSpacing.SIDE_PADDING_RANGE),
            LunarisQsSpacing().sidePadding,
            landscape,
        )

    fun setTopPadding(padding: Int, landscape: Boolean) =
        setSpacing(
            TOP_PADDING,
            padding.coerceIn(LunarisQsSpacing.TOP_PADDING_RANGE),
            LunarisQsSpacing().topPadding,
            landscape,
        )

    fun setHeaderTopOffset(offset: Int, landscape: Boolean) =
        setSpacing(
            HEADER_TOP_OFFSET,
            offset.coerceIn(LunarisQsSpacing.HEADER_TOP_OFFSET_RANGE),
            LunarisQsSpacing().headerTopOffset,
            landscape,
        )

    private fun setSpacing(key: String, value: Int, default: Int, landscape: Boolean) {
        val userId = userRepository.getSelectedUserInfo().id
        val independentLandscape = independentLandscapeLayout.value
        val landscapeKey = LANDSCAPE_SPACING_KEYS.getValue(key)
        applicationScope.launch(backgroundDispatcher) {
            spacingMutex.withLock {
                if (
                    !landscape &&
                        independentLandscape &&
                        secureSettings.getStringForUser(landscapeKey, userId) == null
                ) {
                    val current = secureSettings.getIntForUser(key, default, userId)
                    secureSettings.putIntForUser(landscapeKey, current, userId)
                }
                secureSettings.putIntForUser(if (landscape) landscapeKey else key, value, userId)
            }
        }
    }

    private fun spacingSetting(landscape: Boolean): StateFlow<LunarisQsSpacing> {
        val defaults = LunarisQsSpacing()
        val portraitKeys = LANDSCAPE_SPACING_KEYS.keys
        val keys = if (landscape) portraitKeys + LANDSCAPE_SPACING_KEYS.values else portraitKeys
        fun read(key: String, default: Int, range: IntRange, userId: Int): Int {
            val portrait = secureSettings.getIntForUser(key, default, userId)
            val value =
                if (landscape) {
                    secureSettings.getIntForUser(
                        LANDSCAPE_SPACING_KEYS.getValue(key),
                        portrait,
                        userId,
                    )
                } else portrait
            return value.coerceIn(range)
        }
        return selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(userId, *keys.toTypedArray())
                    .onStart { emit(Unit) }
                    .map {
                        LunarisQsSpacing(
                            tileGap =
                                read(
                                    TILE_GAP,
                                    defaults.tileGap,
                                    LunarisQsSpacing.TILE_GAP_RANGE,
                                    userId,
                                ),
                            sidePadding =
                                read(
                                    SIDE_PADDING,
                                    defaults.sidePadding,
                                    LunarisQsSpacing.SIDE_PADDING_RANGE,
                                    userId,
                                ),
                            topPadding =
                                read(
                                    TOP_PADDING,
                                    defaults.topPadding,
                                    LunarisQsSpacing.TOP_PADDING_RANGE,
                                    userId,
                                ),
                            headerTopOffset =
                                read(
                                    HEADER_TOP_OFFSET,
                                    defaults.headerTopOffset,
                                    LunarisQsSpacing.HEADER_TOP_OFFSET_RANGE,
                                    userId,
                                ),
                        )
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, defaults)
    }

    fun setSliderStyle(
        layout: AxQsLayout,
        control: AxQsControl,
        style: LunarisQsSliderStyle,
    ) {
        putInt(sliderStyleKey(LunarisQsSliderKey(layout, control)), style.settingValue)
    }

    fun setColumns(layout: AxQsGridLayout, columns: Int) {
        putInt(gridColumnsKey(layout), columns)
    }

    fun setRows(layout: AxQsGridLayout, rows: Int) {
        putInt(gridRowsKey(layout), rows)
    }

    fun setTileLabels(layout: AxQsGridLayout, showLabels: Boolean) {
        putInt(TILE_LABEL_KEYS.getValue(layout), showLabels.toSetting())
    }

    fun resetLayout(
        defaultControls: List<String> = DEFAULT_CONTROLS_LIST,
        defaultTiles: List<String> = emptyList(),
    ) {
        val userId = userRepository.getSelectedUserInfo().id
        val controlsValue = defaultControls.distinct().joinToString(",")
        val tilesValue = defaultTiles.distinct().joinToString(",")

        val valuesToSet = buildMap {
            CONTROL_ORDER_KEYS.forEach { put(it, controlsValue) }
            TILE_ORDER_KEYS.forEach { put(it, tilesValue) }
            SPANS_KEYS.forEach { (layout, key) ->
                put(key, if (layout.isSplitQsExtraPage) "" else DEFAULT_SPANS_STRING)
            }
            put(LANDSCAPE_SPANS, DEFAULT_SPANS_STRING)
            CONTROL_POSITIONS_KEYS.values.forEach { put(it, "") }
            put(LANDSCAPE_CONTROL_POSITIONS, "")
            LEGACY_ORDER_KEYS.forEach { put(it, "") }
            STACK_KEYS.values.forEach { put(it, "") }
            FOLDER_KEYS.values.forEach { put(it, "") }
        }

        applicationScope.launch(backgroundDispatcher) {
            spansMutex.withLock {
                valuesToSet.forEach { (key, value) ->
                    secureSettings.putStringForUser(key, value, null, false, userId, true)
                }
                EXTRA_PAGE_ORDER_KEYS.forEach { key ->
                    secureSettings.putStringForUser(key, null, null, false, userId, true)
                }
            }
        }
    }

    private fun orderSetting(key: String, default: String? = null): StateFlow<List<String>?> =
        selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(userId, key)
                    .onStart { emit(Unit) }
                    .map { parseOrder(secureSettings.getStringForUser(key, userId) ?: default) }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, parseOrder(default))

    private fun spansSetting(
        key: String,
        default: String = DEFAULT_SPANS_STRING,
    ): StateFlow<Map<String, AxQsSpan>> {
        val orderKeys = controlOrderKeys(key)
        val observedKeys =
            buildList {
                add(key)
                if (key == SPLIT_SHADE_SPANS) add(LANDSCAPE_SPANS)
                addAll(orderKeys)
            }.distinct().toTypedArray()
        val initial = if (default == DEFAULT_SPANS_STRING) defaultControlSpans else emptyMap()
        return selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(userId, *observedKeys)
                    .onStart { emit(Unit) }
                    .map {
                        val rawSpans =
                            if (key == SPLIT_SHADE_SPANS) {
                                val inherited =
                                    secureSettings.getStringForUser(LANDSCAPE_SPANS, userId)
                                        ?: DEFAULT_SPANS_STRING
                                val current = secureSettings.getStringForUser(key, userId)
                                listOfNotNull(inherited, current).joinToString(",")
                            } else {
                                secureSettings.getStringForUser(key, userId) ?: default
                            }
                        val order =
                            orderKeys.firstNotNullOfOrNull { orderKey ->
                                secureSettings.getStringForUser(orderKey, userId)
                            }
                        parseSpans(rawSpans, order)
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, initial)
    }

    private fun positionsSetting(key: String): StateFlow<Map<String, AxQsGridPosition>> {
        val orderKeys = controlOrderKeys(key)
        val observedKeys = (listOf(key) + orderKeys).distinct().toTypedArray()
        return selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(userId, *observedKeys)
                    .onStart { emit(Unit) }
                    .map {
                        val rawPositions = secureSettings.getStringForUser(key, userId)
                        val order =
                            orderKeys.firstNotNullOfOrNull { orderKey ->
                                secureSettings.getStringForUser(orderKey, userId)
                            }
                        parsePositions(rawPositions, order)
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, emptyMap())
    }

    private fun controlOrderKeys(key: String): List<String> =
        when (key) {
            QQS_SPANS, QQS_CONTROL_POSITIONS -> listOf(QQS_CONTROL_ORDER, QQS_ORDER)
            QS_SPANS, QS_CONTROL_POSITIONS -> listOf(QS_CONTROL_ORDER, QS_ORDER)
            QS_NETWORK_SPANS, QS_NETWORK_CONTROL_POSITIONS -> listOf(QS_NETWORK_CONTROL_ORDER)
            QS_CUSTOM_SPANS, QS_CUSTOM_CONTROL_POSITIONS -> listOf(QS_CUSTOM_CONTROL_ORDER)
            LANDSCAPE_SPANS, LANDSCAPE_CONTROL_POSITIONS ->
                listOf(LANDSCAPE_CONTROL_ORDER, LANDSCAPE_ORDER)
            SPLIT_SHADE_SPANS, SPLIT_SHADE_CONTROL_POSITIONS ->
                listOf(SPLIT_SHADE_CONTROL_ORDER, LANDSCAPE_CONTROL_ORDER, LANDSCAPE_ORDER)
            else -> error("Unknown control layout setting: $key")
        }

    private fun intSetting(key: String, default: Int): Flow<Int> {
        return selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(userId, key)
                    .onStart { emit(Unit) }
                    .map { secureSettings.getIntForUser(key, default, userId) }
            }
            .flowOn(backgroundDispatcher)
    }

    private fun readAnimationStyle(userId: Int): LunarisQsAnimationStyle {
        val style = secureSettings.getIntForUser(QS_ANIMATION_STYLE, -1, userId)
        if (style >= 0) return LunarisQsAnimationStyle.fromSetting(style)
        val legacyMiui =
            secureSettings.getIntForUser(LEGACY_MIUI_ANIMATION, 0, userId) != 0 ||
                secureSettings.getIntForUser(LEGACY_MIUI_SPLIT_ANIMATION, 0, userId) != 0
        return if (legacyMiui) LunarisQsAnimationStyle.MIUI else LunarisQsAnimationStyle.DEFAULT
    }

    private fun boolSetting(
        key: String,
        default: Boolean,
        initialValue: Boolean = default,
    ): StateFlow<Boolean> =
        intSetting(key, default.toSetting())
            .map { it != 0 }
            .distinctUntilChanged()
            .stateIn(applicationScope, SharingStarted.Eagerly, initialValue)

    private fun strokeStyleSetting(key: String): StateFlow<Boolean> =
        selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(userId, key, LEGACY_STROKE_STYLE)
                    .onStart { emit(Unit) }
                    .map { readStrokeStyle(key, userId) }
            }
            .flowOn(backgroundDispatcher)
            .distinctUntilChanged()
            .stateIn(
                applicationScope,
                SharingStarted.Eagerly,
                readStrokeStyle(key, initialUserId),
            )

    private fun strokeWidthSetting(key: String, default: Int): StateFlow<Int> =
        intSetting(key, default)
            .map { it.coerceIn(LunarisQsStrokeWidths.RANGE) }
            .distinctUntilChanged()
            .stateIn(
                applicationScope,
                SharingStarted.Eagerly,
                secureSettings
                    .getIntForUser(key, default, initialUserId)
                    .coerceIn(LunarisQsStrokeWidths.RANGE),
            )

    private fun readStrokeStyle(key: String, userId: Int): Boolean =
        secureSettings.getIntForUser(
            key,
            secureSettings.getIntForUser(LEGACY_STROKE_STYLE, 0, userId),
            userId,
        ) != 0

    private fun gridSettings(
        layouts: Iterable<AxQsGridLayout>,
        keyForLayout: (AxQsGridLayout) -> String,
    ): StateFlow<Map<AxQsGridLayout, Int>> {
        val entries = layouts.map { it to keyForLayout(it) }
        val keys = entries.map { it.second }.toTypedArray()
        return selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(userId, *keys)
                    .onStart { emit(Unit) }
                    .map {
                        buildMap {
                            entries.forEach { (layout, key) ->
                                val value = secureSettings.getIntForUser(key, 0, userId)
                                if (value > 0) put(layout, value)
                            }
                        }
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, emptyMap())
    }

    private fun tileLabelSettings(): StateFlow<Map<AxQsGridLayout, Boolean>> {
        val keys = TILE_LABEL_KEYS.values.toTypedArray()
        return selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(userId, *keys)
                    .onStart { emit(Unit) }
                    .map {
                        TILE_LABEL_KEYS.mapValues { (layout, key) ->
                            secureSettings.getIntForUser(
                                key,
                                layout.showTileLabelsByDefault.toSetting(),
                                userId,
                            ) != 0
                        }
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, emptyMap())
    }

    private fun sliderStyleSettings():
        StateFlow<Map<LunarisQsSliderKey, LunarisQsSliderStyle>> {
        val entries = SLIDER_KEYS.map { it to sliderStyleKey(it) }
        val keys = entries.map { it.second }.toTypedArray()
        return selectedUserId
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(userId, *keys)
                    .onStart { emit(Unit) }
                    .map {
                        entries.associate { (slider, key) ->
                            slider to
                                LunarisQsSliderStyle.fromSetting(
                                    secureSettings.getIntForUser(
                                        key,
                                        LunarisQsSliderStyle.M3_EXPRESSIVE.settingValue,
                                        userId,
                                    )
                                )
                        }
                    }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, emptyMap())
    }

    private fun putString(key: String, values: List<String>) {
        putString(key, values.filter(String::isNotBlank).joinToString(","))
    }

    private fun putString(
        key: String,
        value: String,
        userId: Int = userRepository.getSelectedUserInfo().id,
    ) {
        applicationScope.launch(backgroundDispatcher) {
            secureSettings.putStringForUser(key, value, null, false, userId, true)
        }
    }

    private fun putInt(key: String, value: Int, userId: Int = userRepository.getSelectedUserInfo().id) {
        applicationScope.launch(backgroundDispatcher) {
            secureSettings.putIntForUser(key, value, userId)
        }
    }

    private fun parseOrder(value: String?): List<String>? {
        if (value == null) return null
        return value
            .split(',')
            .map(String::trim)
            .filter(String::isNotEmpty)
            .map(::normalizeControlId)
            .distinct()
    }

    private fun parseSpans(value: String?, order: String? = null): Map<String, AxQsSpan> {
        val spans = parseKeyValuePairs(value.orEmpty(), AxQsSpan::parse)
        return normalizeControlValues(spans, order) { id ->
            if (id in LEGACY_HORIZONTAL_SLIDER_IDS) AxQsSpan.TileWideDefault else null
        }
    }

    private fun parsePositions(value: String?, order: String?): Map<String, AxQsGridPosition> {
        return normalizeControlValues(
            parseKeyValuePairs(value.orEmpty(), AxQsGridPosition::parse),
            order,
        )
    }

    private inline fun <V> parseKeyValuePairs(value: String, parseValue: (String) -> V?): Map<String, V> {
        return buildMap {
            value.split(',').forEach { entry ->
                val separator = entry.lastIndexOf('=')
                if (separator <= 0 || separator == entry.lastIndex) return@forEach
                val id = entry.substring(0, separator).trim()
                val parsed = parseValue(entry.substring(separator + 1).trim())
                if (id.isNotEmpty() && parsed != null) put(id, parsed)
            }
        }
    }

    private fun <V> normalizeControlValues(
        values: Map<String, V>,
        order: String?,
        defaultValue: (String) -> V? = { null },
    ): Map<String, V> {
        val result = values.mapKeys { normalizeControlId(it.key) }.toMutableMap()
        val ids = order?.split(',')?.map(String::trim) ?: values.keys.toList()
        NORMALIZED_SLIDER_CONTROLS.forEach { control ->
            val aliases = ids.filter { normalizeControlId(it) == control.id }
            val preferred =
                aliases.firstOrNull { it == control.id }
                    ?: aliases.firstOrNull { it !in LEGACY_HORIZONTAL_SLIDER_IDS }
                    ?: aliases.firstOrNull()
            if (preferred != null) {
                result.remove(control.id)
                val resolved =
                    values[preferred]
                        ?: if (preferred in LEGACY_HORIZONTAL_SLIDER_IDS) {
                            defaultValue(preferred)
                        } else {
                            values[control.id]
                        }
                resolved?.let { result[control.id] = it }
            }
        }
        return result
    }

    private fun normalizeControlId(id: String): String {
        return when (id) {
            LEGACY_BRIGHTNESS_VERTICAL_ID, LEGACY_BRIGHTNESS_HORIZONTAL_ID -> AxQsControl.BRIGHTNESS.id
            LEGACY_VOLUME_VERTICAL_ID, LEGACY_VOLUME_HORIZONTAL_ID -> AxQsControl.VOLUME.id
            LEGACY_RINGER_TILE_ID -> AxQsControl.RINGER.id
            else -> id
        }
    }

    private fun optionalColorSetting(key: String, userId: Int): Int? =
        secureSettings.getStringForUser(key, userId)?.toIntOrNull()

    private fun Boolean.toSetting(): Int = if (this) 1 else 0

    private fun spansKey(layout: AxQsLayout): String = SPANS_KEYS.getValue(layout)

    private fun controlPositionsKey(layout: AxQsLayout): String = CONTROL_POSITIONS_KEYS.getValue(layout)

    private fun sectionOrderKey(layout: AxQsLayout, section: AxQsGridSection): String =
        SECTION_ORDER_KEYS.getValue(layout to section)

    private fun gridColumnsKey(layout: AxQsGridLayout): String = GRID_COLUMNS_KEYS.getValue(layout)

    private fun gridRowsKey(layout: AxQsGridLayout): String = GRID_ROWS_KEYS.getValue(layout)

    private fun sliderStyleKey(slider: LunarisQsSliderKey): String {
        val prefix =
            when (slider.layout) {
                AxQsLayout.QQS -> "ax_qqs"
                AxQsLayout.QS -> "ax_qs"
                AxQsLayout.QS_NETWORK -> "ax_qs_network"
                AxQsLayout.QS_CUSTOM -> "ax_qs_custom"
                AxQsLayout.SPLIT_SHADE -> "ax_qs_split_shade"
            }
        return when (slider.control) {
            AxQsControl.BRIGHTNESS -> "${prefix}_brightness_vertical_slider_style"
            AxQsControl.VOLUME -> "${prefix}_volume_vertical_slider_style"
            AxQsControl.FLASHLIGHT -> "${prefix}_flashlight_slider_style"
            else -> error("Only slider controls have style settings")
        }
    }

    private companion object {
        const val QS_ORDER = "ax_qs_order"
        const val QQS_ORDER = "ax_qqs_order"
        const val QS_SPANS = "ax_qs_spans"
        const val QS_NETWORK_SPANS = "ax_qs_network_spans"
        const val QS_CUSTOM_SPANS = "ax_qs_custom_spans"
        const val QQS_SPANS = "ax_qqs_spans"
        const val LANDSCAPE_ORDER = "ax_qs_landscape_order"
        const val LANDSCAPE_SPANS = "ax_qs_landscape_spans"
        const val QQS_CONTROL_ORDER = "ax_qqs_control_order"
        const val QQS_TILE_ORDER = "ax_qqs_tile_order"
        const val QS_CONTROL_ORDER = "ax_qs_control_order"
        const val QS_TILE_ORDER = "ax_qs_tile_order"
        const val QS_NETWORK_CONTROL_ORDER = "ax_qs_network_control_order"
        const val QS_NETWORK_TILE_ORDER = "ax_qs_network_tile_order"
        const val QS_CUSTOM_CONTROL_ORDER = "ax_qs_custom_control_order"
        const val QS_CUSTOM_TILE_ORDER = "ax_qs_custom_tile_order"
        const val LANDSCAPE_CONTROL_ORDER = "ax_qs_landscape_control_order"
        const val LANDSCAPE_TILE_ORDER = "ax_qs_landscape_tile_order"
        const val SPLIT_SHADE_CONTROL_ORDER = "ax_qs_split_shade_control_order"
        const val SPLIT_SHADE_TILE_ORDER = "ax_qs_split_shade_tile_order"
        const val QQS_CONTROL_POSITIONS = "ax_qqs_control_positions"
        const val QS_CONTROL_POSITIONS = "ax_qs_control_positions"
        const val QS_NETWORK_CONTROL_POSITIONS = "ax_qs_network_control_positions"
        const val QS_CUSTOM_CONTROL_POSITIONS = "ax_qs_custom_control_positions"
        const val LANDSCAPE_CONTROL_POSITIONS = "ax_qs_landscape_control_positions"
        const val SPLIT_SHADE_CONTROL_POSITIONS = "ax_qs_split_shade_control_positions"
        const val SPLIT_SHADE_SPANS = "ax_qs_split_shade_spans"
        const val QUICK_PANEL_ON_LEFT = "ax_qs_quick_panel_on_left"
        const val PANEL_SWIPE_ENABLED = "lunaris_qs_panel_swipe_enabled"
        const val QS_ANIMATION_STYLE = "lunaris_qs_animation_style"
        const val LEGACY_MIUI_ANIMATION = "lunaris_qs_miui_animation"
        const val LEGACY_MIUI_SPLIT_ANIMATION = "lunaris_qs_miui_split_animation"
        const val TWO_ROW_HEADER = "lunaris_qs_two_row_header"
        const val SPLIT_QS_PAGES = "lunaris_qs_split_pages"
        const val SPLIT_QS_PAGE_INDICATOR_ON_LEFT = "lunaris_qs_split_page_indicator_on_left"
        const val SHARED_QS_LAYOUT = "lunaris_qs_shared_layout"
        const val COMPACT_STYLE = "ax_qs_compact_style"
        const val SHARED_QQS_ROWS = "lunaris_qs_shared_qqs_rows"
        const val INDEPENDENT_LANDSCAPE_LAYOUT = "lunaris_qs_independent_landscape_layout"
        const val PORTRAIT_QQS_CONTROL_COLUMNS = "ax_qqs_control_columns"
        const val PORTRAIT_QQS_TILE_COLUMNS = "ax_qqs_tile_columns"
        const val PORTRAIT_QS_CONTROL_COLUMNS = "ax_qs_control_columns"
        const val PORTRAIT_QS_TILE_COLUMNS = "ax_qs_tile_columns"
        const val PORTRAIT_QS_NETWORK_CONTROL_COLUMNS = "ax_qs_network_control_columns"
        const val PORTRAIT_QS_NETWORK_TILE_COLUMNS = "ax_qs_network_tile_columns"
        const val PORTRAIT_QS_CUSTOM_CONTROL_COLUMNS = "ax_qs_custom_control_columns"
        const val PORTRAIT_QS_CUSTOM_TILE_COLUMNS = "ax_qs_custom_tile_columns"
        const val SPLIT_SHADE_CONTROL_COLUMNS = "ax_qs_split_shade_control_columns"
        const val SPLIT_SHADE_TILE_COLUMNS = "ax_qs_split_shade_tile_columns"
        const val PORTRAIT_QQS_TILE_ROWS = "ax_qqs_tile_rows"
        const val PORTRAIT_QS_TILE_ROWS = "ax_qs_tile_rows"
        const val PORTRAIT_QS_NETWORK_TILE_ROWS = "ax_qs_network_tile_rows"
        const val PORTRAIT_QS_CUSTOM_TILE_ROWS = "ax_qs_custom_tile_rows"
        const val SPLIT_SHADE_TILE_ROWS = "ax_qs_split_shade_tile_rows"
        const val PORTRAIT_QS_TILE_LABELS = "ax_qs_show_tile_labels"
        const val PORTRAIT_QS_NETWORK_TILE_LABELS = "ax_qs_network_show_tile_labels"
        const val PORTRAIT_QS_CUSTOM_TILE_LABELS = "ax_qs_custom_show_tile_labels"
        const val SPLIT_SHADE_TILE_LABELS = "ax_qs_split_shade_show_tile_labels"
        const val SHOW_WEATHER = "ax_qs_show_weather"
        private const val SHOW_CARRIER_LABEL = "ax_qs_show_carrier_label"
        private const val CUSTOM_CARRIER_LABEL = "ax_qs_custom_carrier_label"
        private const val AUTO_HIDE_TILE_PAGE_INDICATOR = "ax_qs_auto_hide_tile_page_indicator"
        const val SHOW_NOTIFICATION_MEDIA = "ax_qs_show_notification_media"
        private const val NOTIFICATION_MEDIA_STATUS_GLOW = "ax_qs_notification_media_status_glow"
        private const val MEDIA_TILE_STATUS_GLOW = "ax_qs_media_tile_status_glow"
        const val SHOW_SLIDER_PERCENTAGE = "ax_qs_show_slider_percentage"
        const val SMOOTH_VOLUME_SLIDER = "ax_qs_smooth_volume_slider"
        const val FLUID_SLIDER_ANIMATION = "lunaris_qs_fluid_slider_animation"
        const val ARC_FLASHLIGHT = "lunaris_qs_arc_flashlight"
        private const val LEGACY_STROKE_STYLE = "ax_qs_stroke_style"
        private const val TILE_STROKE_STYLE = "ax_qs_tile_stroke_style"
        private const val TILE_STROKE_WIDTH = "ax_qs_tile_stroke_width"
        private const val SLIDER_STROKE_STYLE = "ax_qs_slider_stroke_style"
        private const val SLIDER_STROKE_WIDTH = "ax_qs_slider_stroke_width"
        private const val COS_TILE_BACKGROUND = QsCosTileBackground.SETTING
        private const val ICON_ONLY_ACTIVE_COLOR = "ax_qs_icon_only_active_color"
        private const val GRADIENT_ENABLED = "ax_qs_gradient_enabled"
        private const val GRADIENT_SLIDER_ONLY = "ax_qs_gradient_slider_only"
        private const val GRADIENT_COLOR_MODE = "ax_qs_gradient_color_mode"
        private const val GRADIENT_AUTO_STYLE = "ax_qs_gradient_auto_style"
        private const val GRADIENT_ROTATION = "ax_qs_gradient_rotation"
        private const val GRADIENT_START_COLOR = "ax_qs_gradient_start_color"
        private const val GRADIENT_END_COLOR = "ax_qs_gradient_end_color"
        private const val TILE_BG_GRADIENT_ENABLED = "ax_qs_tile_bg_gradient_enabled"
        private const val TILE_BG_GRADIENT_NOTIFICATIONS = "ax_qs_tile_bg_gradient_notifications"
        private const val TILE_BG_GRADIENT_COLOR_MODE = "ax_qs_tile_bg_gradient_color_mode"
        private const val TILE_BG_GRADIENT_AUTO_STYLE = "ax_qs_tile_bg_gradient_auto_style"
        private const val TILE_BG_GRADIENT_ROTATION = "ax_qs_tile_bg_gradient_rotation"
        private const val TILE_BG_GRADIENT_START_COLOR = "ax_qs_tile_bg_gradient_start_color"
        private const val TILE_BG_GRADIENT_END_COLOR = "ax_qs_tile_bg_gradient_end_color"
        const val TILE_STYLE = "ax_qs_tile_style"
        private const val BLUETOOTH_TILE_STYLE = "lunaris_qs_bluetooth_tile_style"
        private const val MEDIA_STYLE = "ax_qs_media_style"
        private const val MEDIA_WIDE_STYLE = "ax_qs_media_wide_style"
        private const val MEDIA_MOTION_ART = "ax_qs_media_motion_art"
        const val TILE_GAP = "ax_qs_tile_gap"
        const val SIDE_PADDING = "ax_qs_side_padding"
        const val TOP_PADDING = "ax_qs_top_padding"
        const val HEADER_TOP_OFFSET = "ax_qs_header_top_offset"

        val LANDSCAPE_SPACING_KEYS =
            mapOf(
                TILE_GAP to "ax_qs_landscape_tile_gap",
                SIDE_PADDING to "ax_qs_landscape_side_padding",
                TOP_PADDING to "ax_qs_landscape_top_padding",
                HEADER_TOP_OFFSET to "ax_qs_landscape_header_top_offset",
            )

        val SLIDER_KEYS =
            AxQsLayout.entries.flatMap { layout ->
                AxQsControl.entries.filter { it.isSlider }.map { control ->
                    LunarisQsSliderKey(layout, control)
                }
            }

        val TILE_LABEL_KEYS =
            mapOf(
                AxQsGridLayout.PORTRAIT_QS_TILES to PORTRAIT_QS_TILE_LABELS,
                AxQsGridLayout.PORTRAIT_QS_NETWORK_TILES to PORTRAIT_QS_NETWORK_TILE_LABELS,
                AxQsGridLayout.PORTRAIT_QS_CUSTOM_TILES to PORTRAIT_QS_CUSTOM_TILE_LABELS,
                AxQsGridLayout.SPLIT_SHADE_TILES to SPLIT_SHADE_TILE_LABELS,
            )

        val CONTROL_ORDER_KEYS = listOf(
            QQS_CONTROL_ORDER,
            QS_CONTROL_ORDER,
            LANDSCAPE_CONTROL_ORDER,
            SPLIT_SHADE_CONTROL_ORDER,
        )

        val TILE_ORDER_KEYS = listOf(
            QQS_TILE_ORDER,
            QS_TILE_ORDER,
            LANDSCAPE_TILE_ORDER,
            SPLIT_SHADE_TILE_ORDER,
        )

        val EXTRA_PAGE_ORDER_KEYS = listOf(
            QS_NETWORK_CONTROL_ORDER,
            QS_NETWORK_TILE_ORDER,
            QS_CUSTOM_CONTROL_ORDER,
            QS_CUSTOM_TILE_ORDER,
        )

        val LEGACY_ORDER_KEYS = listOf(
            QS_ORDER,
            QQS_ORDER,
            LANDSCAPE_ORDER,
        )

        val FOLDER_KEYS =
            mapOf(
                AxQsLayout.QQS to "lunaris_qqs_tile_folders",
                AxQsLayout.QS to "lunaris_qs_tile_folders",
                AxQsLayout.QS_NETWORK to "lunaris_qs_network_tile_folders",
                AxQsLayout.QS_CUSTOM to "lunaris_qs_custom_tile_folders",
                AxQsLayout.SPLIT_SHADE to "lunaris_qs_split_shade_tile_folders",
            )

        val STACK_KEYS =
            mapOf(
                AxQsLayout.QQS to "ax_qqs_tile_stacks",
                AxQsLayout.QS to "ax_qs_tile_stacks",
                AxQsLayout.QS_NETWORK to "ax_qs_network_tile_stacks",
                AxQsLayout.QS_CUSTOM to "ax_qs_custom_tile_stacks",
                AxQsLayout.SPLIT_SHADE to "ax_qs_split_shade_tile_stacks",
            )

        val SPANS_KEYS =
            mapOf(
                AxQsLayout.QQS to QQS_SPANS,
                AxQsLayout.QS to QS_SPANS,
                AxQsLayout.QS_NETWORK to QS_NETWORK_SPANS,
                AxQsLayout.QS_CUSTOM to QS_CUSTOM_SPANS,
                AxQsLayout.SPLIT_SHADE to SPLIT_SHADE_SPANS,
            )

        val CONTROL_POSITIONS_KEYS = mapOf(
            AxQsLayout.QQS to QQS_CONTROL_POSITIONS,
            AxQsLayout.QS to QS_CONTROL_POSITIONS,
            AxQsLayout.QS_NETWORK to QS_NETWORK_CONTROL_POSITIONS,
            AxQsLayout.QS_CUSTOM to QS_CUSTOM_CONTROL_POSITIONS,
            AxQsLayout.SPLIT_SHADE to SPLIT_SHADE_CONTROL_POSITIONS,
        )

        val SECTION_ORDER_KEYS = mapOf(
            (AxQsLayout.QQS to AxQsGridSection.CONTROLS) to QQS_CONTROL_ORDER,
            (AxQsLayout.QQS to AxQsGridSection.TILES) to QQS_TILE_ORDER,
            (AxQsLayout.QS to AxQsGridSection.CONTROLS) to QS_CONTROL_ORDER,
            (AxQsLayout.QS to AxQsGridSection.TILES) to QS_TILE_ORDER,
            (AxQsLayout.QS_NETWORK to AxQsGridSection.CONTROLS) to QS_NETWORK_CONTROL_ORDER,
            (AxQsLayout.QS_NETWORK to AxQsGridSection.TILES) to QS_NETWORK_TILE_ORDER,
            (AxQsLayout.QS_CUSTOM to AxQsGridSection.CONTROLS) to QS_CUSTOM_CONTROL_ORDER,
            (AxQsLayout.QS_CUSTOM to AxQsGridSection.TILES) to QS_CUSTOM_TILE_ORDER,
            (AxQsLayout.SPLIT_SHADE to AxQsGridSection.CONTROLS) to SPLIT_SHADE_CONTROL_ORDER,
            (AxQsLayout.SPLIT_SHADE to AxQsGridSection.TILES) to SPLIT_SHADE_TILE_ORDER,
        )

        val GRID_COLUMNS_KEYS = mapOf(
            AxQsGridLayout.PORTRAIT_QQS_CONTROLS to PORTRAIT_QQS_CONTROL_COLUMNS,
            AxQsGridLayout.PORTRAIT_QQS_TILES to PORTRAIT_QQS_TILE_COLUMNS,
            AxQsGridLayout.PORTRAIT_QS_CONTROLS to PORTRAIT_QS_CONTROL_COLUMNS,
            AxQsGridLayout.PORTRAIT_QS_TILES to PORTRAIT_QS_TILE_COLUMNS,
            AxQsGridLayout.PORTRAIT_QS_NETWORK_CONTROLS to PORTRAIT_QS_NETWORK_CONTROL_COLUMNS,
            AxQsGridLayout.PORTRAIT_QS_NETWORK_TILES to PORTRAIT_QS_NETWORK_TILE_COLUMNS,
            AxQsGridLayout.PORTRAIT_QS_CUSTOM_CONTROLS to PORTRAIT_QS_CUSTOM_CONTROL_COLUMNS,
            AxQsGridLayout.PORTRAIT_QS_CUSTOM_TILES to PORTRAIT_QS_CUSTOM_TILE_COLUMNS,
            AxQsGridLayout.SPLIT_SHADE_CONTROLS to SPLIT_SHADE_CONTROL_COLUMNS,
            AxQsGridLayout.SPLIT_SHADE_TILES to SPLIT_SHADE_TILE_COLUMNS,
        )

        val GRID_ROWS_KEYS = mapOf(
            AxQsGridLayout.PORTRAIT_QQS_TILES to PORTRAIT_QQS_TILE_ROWS,
            AxQsGridLayout.PORTRAIT_QS_TILES to PORTRAIT_QS_TILE_ROWS,
            AxQsGridLayout.PORTRAIT_QS_NETWORK_TILES to PORTRAIT_QS_NETWORK_TILE_ROWS,
            AxQsGridLayout.PORTRAIT_QS_CUSTOM_TILES to PORTRAIT_QS_CUSTOM_TILE_ROWS,
            AxQsGridLayout.SPLIT_SHADE_TILES to SPLIT_SHADE_TILE_ROWS,
        )

        const val LEGACY_BRIGHTNESS_VERTICAL_ID = "control:brightness_vertical"
        const val LEGACY_VOLUME_VERTICAL_ID = "control:volume_vertical"
        const val LEGACY_BRIGHTNESS_HORIZONTAL_ID = "control:brightness_horizontal"
        const val LEGACY_VOLUME_HORIZONTAL_ID = "control:volume_horizontal"
        val LEGACY_HORIZONTAL_SLIDER_IDS =
            setOf(LEGACY_BRIGHTNESS_HORIZONTAL_ID, LEGACY_VOLUME_HORIZONTAL_ID)
        val NORMALIZED_SLIDER_CONTROLS = listOf(AxQsControl.BRIGHTNESS, AxQsControl.VOLUME)
        const val LEGACY_RINGER_TILE_ID = "sound"

        const val DEFAULT_NETWORK_ID = "internet"
        val DEFAULT_CONTROLS_LIST =
            listOf(DEFAULT_NETWORK_ID, "bt", AxQsControl.MEDIA.id, AxQsControl.BRIGHTNESS.id, AxQsControl.VOLUME.id)
        val DEFAULT_CONTROLS_STRING = DEFAULT_CONTROLS_LIST.joinToString(",")
        val DEFAULT_SPANS_STRING =
            "bt=2x1,control:brightness=1x2,control:media=2x2,control:volume=1x2,$DEFAULT_NETWORK_ID=2x1"
    }
}
