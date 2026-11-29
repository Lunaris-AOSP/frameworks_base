/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.statusbar.featurepods.media.shared.model

import android.os.SystemClock
import com.android.systemui.animation.ActivityTransitionAnimator
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.media.controls.shared.model.MediaAction
import com.android.systemui.media.controls.shared.model.MediaButton

/** Model used to display and control media from the status bar island. */
data class MediaControlChipModel(
    val appIcon: Icon?,
    val artworkIcon: Icon?,
    val appName: String?,
    val artistName: CharSequence?,
    val songName: CharSequence?,
    val playOrPause: MediaAction?,
    val nextAction: MediaAction?,
    val previousAction: MediaAction?,
    val openApp: (() -> Unit)?,
    val seekTo: ((Long) -> Unit)?,
    val durationMs: Long,
    val positionMs: Long,
    val canBeScrubbed: Boolean,
    val isPlaying: Boolean,
    val packageName: String? = null,
    val lyrics: String? = null,
    val syncedLyrics: String? = null,
    val customActions: List<MediaAction> = emptyList(),
    val playbackSpeed: Float = 1f,
    val transportActions: MediaButton? = null,
    val sourceUserId: Int? = null,
    val openOutput: (() -> Unit)? = null,
    val openAppFromIsland: ((ActivityTransitionAnimator.Controller?) -> Unit)? = null,
    val positionUpdateTimeMs: Long = 0L,
) {
    fun currentPositionMs(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long {
        val base = positionMs.coerceAtLeast(0L)
        val computed =
            if (isPlaying && positionUpdateTimeMs > 0L) {
                base +
                    ((nowElapsedMs - positionUpdateTimeMs).coerceAtLeast(0L) * playbackSpeed)
                        .toLong()
            } else {
                base
            }
        return if (durationMs > 0L) computed.coerceIn(0L, durationMs) else computed.coerceAtLeast(0L)
    }
}
