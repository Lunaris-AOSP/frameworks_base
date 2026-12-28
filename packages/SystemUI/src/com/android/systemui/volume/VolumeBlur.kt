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

package com.android.systemui.volume

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.TransitionDrawable
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import com.android.axion.blur.AxBlurSettings
import com.android.axion.blur.rememberAxBlurEnabled
import com.android.internal.R as internalR
import java.util.function.Consumer
import kotlin.math.roundToInt

private const val BLURRED_CONTROL_ALPHA = 0.65f

internal val LocalVolumeBlurEnabled = staticCompositionLocalOf { false }

@Composable
internal fun rememberVolumeBlurEnabled(): Boolean {
    val context = LocalContext.current
    val windowManager = remember(context) { context.getSystemService(WindowManager::class.java)!! }
    var crossWindowBlurEnabled by
        remember(windowManager) { mutableStateOf(windowManager.isCrossWindowBlurEnabled) }
    DisposableEffect(windowManager) {
        val listener = Consumer<Boolean> { crossWindowBlurEnabled = it }
        windowManager.addCrossWindowBlurEnabledListener(listener)
        onDispose { windowManager.removeCrossWindowBlurEnabledListener(listener) }
    }
    return rememberAxBlurEnabled() && crossWindowBlurEnabled
}

internal fun Color.forVolumeBlur(blurEnabled: Boolean): Color =
    if (blurEnabled) copy(alpha = BLURRED_CONTROL_ALPHA) else this

internal fun Context.volumeUnselectedButtonColor(): Int {
    val color = getColor(internalR.color.materialColorSurfaceContainerHighest)
    val blurEnabled =
        AxBlurSettings(this).enabled &&
            getSystemService(WindowManager::class.java)!!.isCrossWindowBlurEnabled
    return if (blurEnabled) {
        ColorUtils.setAlphaComponent(color, (BLURRED_CONTROL_ALPHA * 255).roundToInt())
    } else {
        color
    }
}

internal fun View.updateVolumeButtonBackgroundForBlur() {
    val transition = background.mutate() as TransitionDrawable
    val unselectedShape = (transition.getDrawable(0) as InsetDrawable).drawable as GradientDrawable
    unselectedShape.setColor(context.volumeUnselectedButtonColor())
}
