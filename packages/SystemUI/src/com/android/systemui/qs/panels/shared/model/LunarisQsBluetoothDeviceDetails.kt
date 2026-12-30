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

package com.android.systemui.qs.panels.shared.model

import android.graphics.drawable.Drawable
import androidx.compose.runtime.Immutable

@Immutable
data class LunarisQsBluetoothPart(
    val batteryLevel: Int,
    val isCharging: Boolean = false,
    val artwork: Drawable? = null,
)

@Immutable
data class LunarisQsBluetoothDeviceDetails(
    val mainArtwork: Drawable? = null,
    val leftBud: LunarisQsBluetoothPart? = null,
    val rightBud: LunarisQsBluetoothPart? = null,
    val caseBattery: LunarisQsBluetoothPart? = null,
) {
    val hasBuds: Boolean
        get() = leftBud != null || rightBud != null

    val hasCase: Boolean
        get() = caseBattery != null
}
