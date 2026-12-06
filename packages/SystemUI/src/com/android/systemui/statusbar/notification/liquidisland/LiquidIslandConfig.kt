/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.liquidisland

import android.content.ContentResolver
import android.content.res.Resources
import android.provider.Settings
import com.android.systemui.res.R

enum class LiquidIslandStyle {
    AX_BLUR,

    SURFACE_DARK,

    APP_ICON;

    companion object {
        fun fromSetting(value: Int): LiquidIslandStyle =
            when (value) {
                1 -> SURFACE_DARK
                2 -> APP_ICON
                else -> AX_BLUR
            }
    }
}

data class LiquidIslandConfig(
    val enabled: Boolean,
    val style: LiquidIslandStyle,
    val timeoutMs: Long,
    val hideWhileGaming: Boolean,
) {
    companion object {
        const val NEVER = -1L
        private const val TIMEOUT_FOLLOW_HEADS_UP = 0
        private const val TIMEOUT_NEVER = -1

        fun read(resolver: ContentResolver, resources: Resources, userId: Int): LiquidIslandConfig {
            val enabled =
                Settings.System.getIntForUser(
                    resolver,
                    Settings.System.HEADS_UP_LIQUID_ISLAND,
                    0,
                    userId,
                ) != 0
            val style =
                LiquidIslandStyle.fromSetting(
                    Settings.System.getIntForUser(
                        resolver,
                        Settings.System.HEADS_UP_LIQUID_ISLAND_STYLE,
                        0,
                        userId,
                    )
                )
            val seconds =
                Settings.System.getIntForUser(
                    resolver,
                    Settings.System.HEADS_UP_LIQUID_ISLAND_TIMEOUT,
                    TIMEOUT_FOLLOW_HEADS_UP,
                    userId,
                )
            val timeoutMs =
                when {
                    seconds == TIMEOUT_NEVER -> NEVER
                    seconds > 0 -> seconds * 1000L
                    else -> headsUpTimeoutMs(resolver, resources, userId)
                }
            val hideWhileGaming =
                Settings.System.getIntForUser(
                    resolver,
                    Settings.System.HEADS_UP_LIQUID_ISLAND_HIDE_GAMING,
                    1,
                    userId,
                ) != 0
            return LiquidIslandConfig(enabled, style, timeoutMs, hideWhileGaming)
        }

        private fun headsUpTimeoutMs(
            resolver: ContentResolver,
            resources: Resources,
            userId: Int,
        ): Long {
            val defaultSeconds = resources.getInteger(R.integer.heads_up_notification_decay) / 1000
            val seconds =
                Settings.System.getIntForUser(
                    resolver,
                    Settings.System.HEADS_UP_TIMEOUT,
                    defaultSeconds,
                    userId,
                )
            return seconds.coerceAtLeast(1) * 1000L
        }
    }
}
