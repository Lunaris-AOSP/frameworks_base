/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.duo.ui.viewmodel

import android.content.Context
import android.text.Html
import android.view.Display
import com.android.settingslib.AccessibilityContentDescriptions
import com.android.systemui.common.shared.model.ContentDescription.Companion.loadContentDescription
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.res.R
import com.android.systemui.shared.settings.data.repository.SystemSettingsRepository
import com.android.systemui.statusbar.featurepods.popups.data.repository.DynamicIslandStateRepository
import com.android.systemui.statusbar.pipeline.airplane.domain.interactor.AirplaneModeInteractor
import com.android.systemui.statusbar.pipeline.battery.domain.interactor.BatteryInteractor
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoBatteryState
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoConnection
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoStatusModel
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoStyle
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoTransition
import com.android.systemui.statusbar.pipeline.ethernet.domain.EthernetInteractor
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.MobileIconsInteractor
import com.android.systemui.statusbar.pipeline.mobile.domain.model.SignalIconModel
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.MobileIconViewModelCommon
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.MobileIconsViewModel
import com.android.systemui.statusbar.pipeline.wifi.domain.interactor.WifiInteractor
import com.android.systemui.statusbar.pipeline.wifi.shared.model.WifiNetworkModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

@OptIn(ExperimentalCoroutinesApi::class)
@SysUISingleton
class DuoStatusViewModel
@Inject
constructor(
    @Application private val context: Context,
    @Background scope: CoroutineScope,
    settingsRepository: SystemSettingsRepository,
    private val batteryInteractor: BatteryInteractor,
    airplaneModeInteractor: AirplaneModeInteractor,
    ethernetInteractor: EthernetInteractor,
    wifiInteractor: WifiInteractor,
    private val mobileIconsInteractor: MobileIconsInteractor,
    mobileIconsViewModel: MobileIconsViewModel,
    dynamicIslandStateRepository: DynamicIslandStateRepository,
) {
    private val alwaysReplacedSlots: Set<String> =
        setOf(
            context.getString(com.android.internal.R.string.status_bar_mobile),
            context.getString(com.android.internal.R.string.status_bar_stacked_mobile),
            context.getString(com.android.internal.R.string.status_bar_wifi),
            context.getString(com.android.internal.R.string.status_bar_vowifi),
            context.getString(com.android.internal.R.string.status_bar_volte),
            context.getString(com.android.internal.R.string.status_bar_vonr),
        )
    private val airplaneSlot = context.getString(com.android.internal.R.string.status_bar_airplane)
    private val ethernetSlot = context.getString(com.android.internal.R.string.status_bar_ethernet)

    private val isAllowedByLunarisBar: Flow<Boolean> =
        settingsRepository.boolSetting(DuoStyle.SETTING_LUNARIS_BAR_ONLY, false).flatMapLatest {
            isLunarisBarOnly ->
            if (isLunarisBarOnly) {
                dynamicIslandStateRepository.states
                    .map { it[Display.DEFAULT_DISPLAY]?.isShown == true }
                    .distinctUntilChanged()
                    .mapLatest { isShown ->
                        if (!isShown) delay(DuoTransition.HIDE_DELAY_MS)
                        isShown
                    }
            } else {
                flowOf(true)
            }
        }

    private val style: Flow<DuoStyle?> =
        combine(
                settingsRepository.boolSetting(DuoStyle.SETTING_ENABLED, false),
                settingsRepository.intSetting(
                    DuoStyle.SETTING_STYLE,
                    DuoStyle.Ring.settingValue,
                ),
                isAllowedByLunarisBar,
            ) { isEnabled, style, isAllowed ->
                if (isEnabled && isAllowed) DuoStyle.fromSetting(style) else null
            }
            .distinctUntilChanged()

    private val batteryState: Flow<DuoBatteryState> =
        combine(
            batteryInteractor.isCharging,
            batteryInteractor.powerSave,
            batteryInteractor.isCritical,
            DuoBatteryState::from,
        )

    private val dataSim: Flow<MobileIconViewModelCommon?> =
        combine(
                mobileIconsViewModel.mobileSubViewModels,
                mobileIconsInteractor.activeMobileDataSubscriptionId,
                mobileIconsInteractor.defaultDataSubId,
            ) { sims, activeSubId, defaultSubId ->
                sims.firstOrNull { it.subscriptionId == activeSubId }
                    ?: sims.firstOrNull { it.subscriptionId == defaultSubId }
                    ?: sims.firstOrNull()
            }
            .distinctUntilChanged()

    private val signalDots: Flow<Int?> =
        dataSim
            .flatMapLatest { sim ->
                if (sim == null) {
                    flowOf(null)
                } else {
                    val interactor =
                        mobileIconsInteractor.getMobileConnectionInteractorForSubId(
                            sim.subscriptionId
                        )
                    combine(
                        interactor.signalLevelIcon,
                        interactor.isInService,
                        interactor.isAllowedDuringAirplaneMode,
                        airplaneModeInteractor.isAirplaneMode,
                    ) { icon, isInService, isAllowedDuringAirplaneMode, isAirplaneMode ->
                        if (isInService && (!isAirplaneMode || isAllowedDuringAirplaneMode)) {
                            icon.toSignalDots()
                        } else {
                            null
                        }
                    }
                }
            }
            .distinctUntilChanged()

    private val mobileLabel: Flow<String?> =
        combine(
                mobileIconsInteractor.mobileIsDefault,
                dataSim.flatMapLatest { it?.networkTypeIcon ?: flowOf(null) },
            ) { isDefault, icon ->
                if (isDefault) {
                    icon?.contentDescription?.loadContentDescription(context)?.toShortLabel()
                } else {
                    null
                }
            }
            .distinctUntilChanged()

    private val wifi: Flow<DuoConnection.Wifi?> =
        combine(wifiInteractor.isEnabled, wifiInteractor.isDefault, wifiInteractor.wifiNetwork) {
                isEnabled,
                isDefault,
                network ->
                if (isEnabled && isDefault) network.toDuoWifi() else null
            }
            .distinctUntilChanged()

    private val connection: Flow<DuoConnection> =
        combine(
            ethernetInteractor.icon.map { it != null },
            wifi,
            mobileLabel,
            airplaneModeInteractor.isAirplaneMode,
            combine(mobileIconsInteractor.isDeviceInEmergencyCallsOnlyMode, signalDots) {
                isEmergencyOnly,
                dots ->
                isEmergencyOnly && dots == null
            },
            DuoConnection::from,
        )

    private fun statusFor(style: DuoStyle): Flow<DuoStatusModel> =
        combine(batteryInteractor.level, batteryState, connection, signalDots) {
            level,
            batteryState,
            connection,
            dots ->
            DuoStatusModel(
                style = style,
                batteryLevel = level,
                batteryState = batteryState,
                connection = connection,
                signalDots = dots,
                networkDescription = describeNetwork(connection, dots),
            )
        }

    val liveRingStatus: Flow<DuoStatusModel> = statusFor(DuoStyle.Ring).distinctUntilChanged()

    val status: StateFlow<DuoStatusModel?> =
        style
            .flatMapLatest { style ->
                if (style == null) {
                    flowOf(null)
                } else {
                    statusFor(style)
                }
            }
            .stateIn(scope, SharingStarted.WhileSubscribed(), null)

    val isEnabled: Flow<Boolean> = status.map { it != null }.distinctUntilChanged()

    val replacedSlots: StateFlow<Set<String>> =
        status
            .map { model ->
                when {
                    model == null -> emptySet()
                    !model.isConnectionVisible -> alwaysReplacedSlots
                    model.connection == DuoConnection.Airplane -> alwaysReplacedSlots + airplaneSlot
                    model.connection == DuoConnection.Ethernet -> alwaysReplacedSlots + ethernetSlot
                    else -> alwaysReplacedSlots
                }
            }
            .stateIn(scope, SharingStarted.WhileSubscribed(), emptySet())

    private fun describeNetwork(connection: DuoConnection, signalDots: Int?): String {
        val connectionDescription =
            when (connection) {
                is DuoConnection.Wifi -> {
                    val strength =
                        context.getString(
                            AccessibilityContentDescriptions.WIFI_CONNECTION_STRENGTH[
                                    connection.level]
                        )
                    if (connection.isValidated) {
                        strength
                    } else {
                        "$strength, ${context.getString(R.string.data_connection_no_internet)}"
                    }
                }
                is DuoConnection.Mobile -> connection.label
                DuoConnection.Ethernet ->
                    context.getString(
                        AccessibilityContentDescriptions.ETHERNET_CONNECTION_VALUES[1]
                    )
                DuoConnection.Airplane -> context.getString(R.string.accessibility_airplane_mode)
                DuoConnection.Sos -> SOS_LABEL
                DuoConnection.Disconnected ->
                    context.getString(R.string.data_connection_no_internet)
            }
        val signalDescription =
            context.getString(
                AccessibilityContentDescriptions.PHONE_SIGNAL_STRENGTH[signalDots ?: 0]
            )
        return "$connectionDescription, $signalDescription"
    }

    private fun SignalIconModel.toSignalDots(): Int =
        when (this) {
            is SignalIconModel.Cellular -> DuoStatusModel.signalDots(level, numberOfLevels - 1)
            is SignalIconModel.Satellite ->
                DuoStatusModel.signalDots(level, DuoStatusModel.MAX_SIGNAL_DOTS)
        }

    private fun WifiNetworkModel.toDuoWifi(): DuoConnection.Wifi? =
        when (this) {
            is WifiNetworkModel.Active -> DuoConnection.Wifi(level, isValidated)
            is WifiNetworkModel.Inactive -> DuoConnection.Wifi(level = 0, isValidated = false)
            is WifiNetworkModel.CarrierMerged,
            is WifiNetworkModel.Invalid,
            WifiNetworkModel.Unavailable -> null
        }

    private fun String.toShortLabel(): String? =
        Html.fromHtml(this, Html.FROM_HTML_MODE_LEGACY)
            .toString()
            .trim()
            .substringBefore(' ')
            .ifEmpty { null }

    companion object {
        const val SOS_LABEL = "SOS"
    }
}
