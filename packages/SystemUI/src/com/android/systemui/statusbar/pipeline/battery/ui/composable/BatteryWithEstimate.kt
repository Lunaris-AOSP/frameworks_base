/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.pipeline.battery.ui.composable

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.pipeline.battery.ui.viewmodel.BatteryViewModel
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoStatusModel
import com.android.systemui.statusbar.pipeline.duo.ui.composable.DuoStatusIcon
import com.android.systemui.statusbar.pipeline.duo.ui.composable.DuoStatusTransition

@Composable
fun BatteryWithEstimate(
    viewModelFactory: BatteryViewModel.Factory,
    isDarkProvider: () -> IsAreaDark,
    textColor: Color,
    showEstimate: Boolean,
    modifier: Modifier = Modifier,
    showIcon: Boolean = true,
    pinnedDuo: DuoStatusModel? = null,
) {
    val viewModel =
        rememberViewModel(traceName = "BatteryWithEstimate") { viewModelFactory.create() }

    val batteryHeight =
        with(LocalDensity.current) {
            BatteryViewModel.getStatusBarBatteryHeight(LocalContext.current).toDp()
        }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showIcon) {
            DuoStatusTransition(duo = pinnedDuo ?: viewModel.duoStatus) { duo ->
                if (duo != null) {
                    DuoStatusIcon(viewModel = viewModel, duo = duo, isDarkProvider = isDarkProvider)
                } else {
                    UnifiedBattery(
                        viewModel = viewModel,
                        isDarkProvider = isDarkProvider,
                        modifier = Modifier.height(batteryHeight),
                    )
                }
            }
        }
        if (showEstimate) {
            viewModel.batteryTimeRemainingEstimate?.let {
                Text(
                    text = it,
                    color = textColor,
                    style = BatteryViewModel.getStatusBarBatteryTextStyle(LocalContext.current),
                    maxLines = 1,
                    modifier = Modifier.basicMarquee(iterations = 1),
                )
            }
        }
    }
}
