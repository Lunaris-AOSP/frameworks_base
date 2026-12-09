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

package com.android.systemui.qs.panels.ui.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.android.systemui.media.remedia.motionart.LunarisMotionArt
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberLunarisMotionArtFile(
    artist: String?,
    title: String?,
    enabled: Boolean,
): File? {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var file by remember(context, artist, title) { mutableStateOf<File?>(null) }
    var resolved by remember(context, artist, title) { mutableStateOf(false) }
    LaunchedEffect(context, lifecycleOwner, artist, title, enabled) {
        if (!enabled || artist.isNullOrBlank() || title.isNullOrBlank()) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val cached = file
            val stillExists =
                if (resolved && cached != null) {
                    withContext(Dispatchers.IO) { cached.exists() }
                } else {
                    false
                }
            if (stillExists) return@repeatOnLifecycle
            if (cached != null) {
                file = null
            }
            file = LunarisMotionArt.find(context, artist, title)
            resolved = true
        }
    }
    return if (enabled) file else null
}
