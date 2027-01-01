/*
 * Copyright (C) 2026 PenguinOS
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

package com.android.systemui.media.controls.ui.view

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

class AmbientRedraw(invalidate: () -> Unit) {
    private val redraw = Runnable { invalidate() }

    fun schedule() {
        val now = SystemClock.uptimeMillis()
        handler.removeCallbacks(redraw)
        handler.postAtTime(redraw, now + FRAME_MS - now % FRAME_MS)
    }

    private companion object {
        const val FRAME_MS = 33L
        val handler = Handler(Looper.getMainLooper())
    }
}
