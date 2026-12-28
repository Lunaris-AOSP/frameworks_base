/*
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

package com.android.systemui.axion.volume.ui.composable

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.android.systemui.axion.volume.ui.composable.lunaris.LunarisVolumeDialogContent
import com.android.systemui.axion.volume.ui.composable.moto.MotoVolumeDialogContent
import com.android.systemui.axion.volume.ui.viewmodel.AxionVolumeDialogViewModel
import com.android.systemui.volume.LocalVolumeBlurEnabled
import com.android.systemui.volume.rememberVolumeBlurEnabled

enum class VolumeStyle(val value: Int) {
    AXION(0),
    LUNARIS(1),
    MOTO(2);

    companion object {
        const val SETTINGS_KEY = "compose_volume_style"

        fun from(value: Int): VolumeStyle =
            entries.firstOrNull { it.value == value } ?: MOTO
    }
}

@Composable
fun rememberVolumeStyle(): State<VolumeStyle> {
    val context = LocalContext.current
    val state = remember { mutableStateOf(readStyle(context)) }

    DisposableEffect(Unit) {
        val handler = Handler(Looper.getMainLooper())
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                state.value = readStyle(context)
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.System.getUriFor(VolumeStyle.SETTINGS_KEY),
            /* notifyForDescendants = */ false,
            observer,
            UserHandle.USER_CURRENT,
        )
        onDispose {
            context.contentResolver.unregisterContentObserver(observer)
        }
    }

    return state
}

private fun readStyle(context: Context): VolumeStyle =
    VolumeStyle.from(
        Settings.System.getIntForUser(
            context.contentResolver,
            VolumeStyle.SETTINGS_KEY,
            VolumeStyle.MOTO.value,
            UserHandle.USER_CURRENT,
        )
    )

@Composable
fun VolumeStyleDispatcher(
    viewModel: AxionVolumeDialogViewModel,
    style: VolumeStyle = rememberVolumeStyle().value,
    onMotoExpandedLayoutChanged: (Boolean) -> Unit = {},
) {
    when (style) {
        VolumeStyle.AXION  -> AxionVolumeDialogContent(viewModel)
        VolumeStyle.LUNARIS ->
            CompositionLocalProvider(LocalVolumeBlurEnabled provides rememberVolumeBlurEnabled()) {
                LunarisVolumeDialogContent(viewModel)
            }
        VolumeStyle.MOTO -> MotoVolumeDialogContent(viewModel, onMotoExpandedLayoutChanged)
    }
}
