/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.duo.ui.binder

import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.theme.PlatformTheme
import com.android.systemui.battery.BatteryMeterView
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.statusbar.phone.StatusIconContainer
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.pipeline.battery.ui.composable.BatteryWithPercentContent
import com.android.systemui.statusbar.pipeline.battery.ui.viewmodel.BatteryViewModel
import com.android.systemui.statusbar.pipeline.duo.ui.composable.DuoStatusTransition
import com.android.systemui.statusbar.pipeline.duo.ui.viewmodel.DuoStatusViewModel
import kotlinx.coroutines.flow.Flow

object DuoStatusIconBinder {
    @JvmStatic
    fun bindIconContainer(container: StatusIconContainer, viewModel: DuoStatusViewModel) {
        container.repeatWhenAttached {
            viewModel.replacedSlots.collect { container.setReplacedSlots(it) }
        }
    }

    @JvmStatic
    fun bindClassicBattery(
        battery: BatteryMeterView,
        viewModel: DuoStatusViewModel,
        batteryViewModelFactory: BatteryViewModel.Factory,
        isAreaDark: Flow<IsAreaDark>,
    ) {
        bindClassicBattery(battery, viewModel, batteryViewModelFactory) {
            val isDark by isAreaDark.collectAsStateWithLifecycle(IsAreaDark { true })
            isDark
        }
    }

    fun bindClassicBattery(
        battery: BatteryMeterView,
        viewModel: DuoStatusViewModel,
        batteryViewModelFactory: BatteryViewModel.Factory,
        isAreaDark: @Composable () -> IsAreaDark,
    ): View {
        val duoView = ComposeView(battery.context)
        duoView.setContent {
            val status by viewModel.status.collectAsStateWithLifecycle()
            DuoStatusTransition(duo = status, isDefaultVisible = false) { duo ->
                if (duo != null) {
                    PlatformTheme {
                        val batteryViewModel =
                            rememberViewModel(traceName = "DuoStatusIcon") {
                                batteryViewModelFactory.create()
                            }
                        val isDark = isAreaDark()
                        BatteryWithPercentContent(
                            viewModel = batteryViewModel,
                            duo = duo,
                            isDarkProvider = { isDark },
                            showPercent = batteryViewModel.isBatteryPercentSettingEnabled,
                        )
                    }
                }
            }
        }
        (battery.parent as ViewGroup).apply { addView(duoView, indexOfChild(battery) + 1) }
        duoView.repeatWhenAttached {
            viewModel.isEnabled.collect { isEnabled -> battery.setReplaced(isEnabled) }
        }
        return duoView
    }
}
