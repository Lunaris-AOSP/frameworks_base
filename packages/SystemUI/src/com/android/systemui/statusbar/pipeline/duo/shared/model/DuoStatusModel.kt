/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.duo.shared.model

import kotlin.math.roundToInt

object DuoTransition {
    const val DURATION_MS = 250
    const val HIDE_DELAY_MS = 300L
}

enum class DuoStyle(val settingValue: Int) {
    Ring(0),
    Pill(1);

    companion object {
        const val SETTING_ENABLED = "status_bar_duo_icons"
        const val SETTING_STYLE = "status_bar_duo_style"
        const val SETTING_LUNARIS_BAR_ONLY = "status_bar_duo_lunaris_bar_only"

        fun fromSetting(value: Int): DuoStyle =
            entries.firstOrNull { it.settingValue == value } ?: Ring
    }
}

enum class DuoBatteryState {
    Normal,
    Low,
    PowerSave,
    Charging;

    companion object {
        fun from(isCharging: Boolean, isPowerSave: Boolean, isCritical: Boolean): DuoBatteryState =
            when {
                isCharging -> Charging
                isPowerSave -> PowerSave
                isCritical -> Low
                else -> Normal
            }
    }
}

sealed interface DuoConnection {
    data class Wifi(val level: Int, val isValidated: Boolean) : DuoConnection

    data class Mobile(val label: String) : DuoConnection

    data object Ethernet : DuoConnection

    data object Airplane : DuoConnection

    data object Sos : DuoConnection

    data object Disconnected : DuoConnection

    companion object {
        fun from(
            isEthernetDefault: Boolean,
            wifi: Wifi?,
            mobileLabel: String?,
            isAirplaneMode: Boolean,
            isEmergencyOnly: Boolean,
        ): DuoConnection =
            when {
                isEthernetDefault -> Ethernet
                wifi != null -> wifi
                mobileLabel != null -> Mobile(mobileLabel)
                isAirplaneMode -> Airplane
                isEmergencyOnly -> Sos
                else -> Disconnected
            }
    }
}

data class DuoStatusModel(
    val style: DuoStyle,
    val batteryLevel: Int?,
    val batteryState: DuoBatteryState,
    val connection: DuoConnection,
    val signalDots: Int?,
    val networkDescription: String,
) {
    val isConnectionVisible: Boolean
        get() = style == DuoStyle.Pill || batteryState != DuoBatteryState.Charging

    companion object {
        const val MAX_SIGNAL_DOTS = 4

        fun signalDots(level: Int, maxLevel: Int): Int =
            if (level <= 0 || maxLevel <= 0) {
                0
            } else {
                (level * MAX_SIGNAL_DOTS / maxLevel.toFloat())
                    .roundToInt()
                    .coerceIn(1, MAX_SIGNAL_DOTS)
            }
    }
}
