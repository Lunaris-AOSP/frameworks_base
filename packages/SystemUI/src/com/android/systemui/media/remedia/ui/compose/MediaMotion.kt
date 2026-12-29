/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.media.remedia.ui.compose

import androidx.compose.runtime.staticCompositionLocalOf

internal val LocalMediaAnimationsEnabled = staticCompositionLocalOf { true }

internal val LocalMediaCardExpand = staticCompositionLocalOf<() -> Boolean> { { false } }
