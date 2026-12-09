/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject

@SysUISingleton
class LockscreenClockSizeTracker @Inject constructor() {
    var customClockFraction: Float? = null
        private set
    private val listeners = linkedSetOf<(Float?) -> Unit>()

    fun setCustomClockFraction(value: Float?) {
        val fraction = value?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
        if (customClockFraction == fraction) return
        customClockFraction = fraction
        listeners.toList().forEach { it(fraction) }
    }

    fun addListener(listener: (Float?) -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: (Float?) -> Unit) {
        listeners -= listener
    }
}
