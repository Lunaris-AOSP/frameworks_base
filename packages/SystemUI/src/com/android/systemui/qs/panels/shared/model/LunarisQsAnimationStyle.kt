/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.shared.model

enum class LunarisQsAnimationStyle(val settingValue: Int) {
    DEFAULT(0),
    MIUI(1),
    REVEAL(2);

    val animatesElements: Boolean
        get() = this != DEFAULT

    companion object {
        fun fromSetting(value: Int): LunarisQsAnimationStyle =
            entries.firstOrNull { it.settingValue == value } ?: DEFAULT
    }
}
