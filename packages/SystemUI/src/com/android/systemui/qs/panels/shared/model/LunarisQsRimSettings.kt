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

package com.android.systemui.qs.panels.shared.model

import androidx.compose.runtime.Immutable

enum class LunarisQsRimOption(
    suffix: String,
    val default: Int,
    val range: IntRange = Int.MIN_VALUE..Int.MAX_VALUE,
) {
    ENABLED("enabled", 0, 0..1),
    NOTIFICATIONS("notifications", 0, 0..1),
    THICKNESS("thickness_tenths", 8, 0..240),
    GLOW_DEPTH("glow_depth_tenths", 125, 0..320),
    GLOW_OPACITY("glow_opacity", 30, 0..100),
    TOP_OPACITY("top_opacity", 14, 0..100),
    BOTTOM_OPACITY("bottom_opacity", 50, 0..100),
    SIDE_OPACITY("side_opacity", 0, 0..100),
    CORNER_WIDTH("corner_width", 100, 0..100),
    CORNER_OPACITY("corner_opacity", 80, 0..100),
    CORNER_TAPER("corner_taper_tenths", 68, 1..100),
    INSET("inset_tenths", 0, 0..240),
    RADIUS("radius", -1, -1..64),
    INTENSITY("intensity", 75, 0..100),
    DIRECTION("direction", 0, 0..360),
    SPREAD("spread", 360, 1..360),
    COLOR_MODE("color_mode", 0, 0..2),
    START_COLOR("start_color", 0xFFFFFFFF.toInt()),
    END_COLOR("end_color", 0xFF80BFFF.toInt()),
    GRADIENT_DIRECTION("gradient_direction", 0, 0..360),
    GRADIENT_MIDPOINT("gradient_midpoint", 50, 1..99);

    val key = "ax_qs_tile_rim_$suffix"

    companion object {
        const val SOLID = 0
        const val LINEAR = 1
        const val SWEEP = 2
    }
}

@Immutable
data class LunarisQsRimSettings(
    private val values: Map<LunarisQsRimOption, Int> = emptyMap(),
) {
    operator fun get(option: LunarisQsRimOption): Int =
        (values[option] ?: option.default).coerceIn(option.range)

    val enabled: Boolean
        get() = this[LunarisQsRimOption.ENABLED] != 0

    val cornerRadiusDp: Int
        get() = this[LunarisQsRimOption.RADIUS]
}
