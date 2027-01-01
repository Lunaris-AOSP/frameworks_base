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

package com.android.systemui.statusbar.featurepods.popups.ui.compose

import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

@Composable
internal fun rememberLunarisBarPopupDetached(
    detachOnOpen: Boolean,
    isMediaShown: Boolean,
): Boolean {
    val view = LocalView.current
    val isStatusBarHost =
        remember(view) {
            (view.rootView.layoutParams as? WindowManager.LayoutParams)?.type ==
                WindowManager.LayoutParams.TYPE_STATUS_BAR
        }
    val detached = remember(view) { booleanArrayOf(detachOnOpen) }
    if (isMediaShown) detached[0] = true
    return isStatusBarHost && detached[0]
}

@Composable
internal fun LunarisBarPopupHost(
    detached: Boolean,
    popupPositionProvider: PopupPositionProvider,
    windowFlags: Int,
    dismissible: Boolean,
    dismissOnOutsideTouch: Boolean = dismissible,
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (detached) {
        LunarisBarDetachedPopup(
            windowFlags = windowFlags,
            dismissible = dismissible,
            dismissOnOutsideTouch = dismissOnOutsideTouch,
            onDismissRequest = onDismissRequest,
            content = content,
        )
    } else {
        Popup(
            popupPositionProvider = popupPositionProvider,
            properties =
                PopupProperties(
                    flags = windowFlags,
                    dismissOnBackPress = dismissible,
                    dismissOnClickOutside = dismissOnOutsideTouch,
                ),
            onDismissRequest = onDismissRequest,
            content = content,
        )
    }
}

@Composable
private fun LunarisBarDetachedPopup(
    windowFlags: Int,
    dismissible: Boolean,
    dismissOnOutsideTouch: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit,
) {
    val hostView = LocalView.current
    val compositionContext = rememberCompositionContext()
    val currentContent by rememberUpdatedState(content)
    val currentDismissible by rememberUpdatedState(dismissible)
    val currentDismissOnOutsideTouch by rememberUpdatedState(dismissOnOutsideTouch)
    val currentDismiss by rememberUpdatedState(onDismissRequest)
    val flags = windowFlags or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
    val windowManager =
        remember(hostView) {
            hostView.context.applicationContext
                .createDisplayContext(hostView.display)
                .getSystemService(WindowManager::class.java)!!
        }
    val params = remember(hostView) { detachedPopupParams(flags) }
    val popupView =
        remember(hostView) {
            ComposeView(hostView.context).apply {
                setViewTreeLifecycleOwner(hostView.findViewTreeLifecycleOwner())
                setViewTreeSavedStateRegistryOwner(hostView.findViewTreeSavedStateRegistryOwner())
                setParentCompositionContext(compositionContext)
                setOnTouchListener { _, event ->
                    val outside = event.actionMasked == MotionEvent.ACTION_OUTSIDE
                    if (outside && currentDismissOnOutsideTouch) currentDismiss()
                    outside
                }
                setContent {
                    LunarisBarPopupBackHandler(currentDismissible) { currentDismiss() }
                    currentContent()
                }
            }
        }
    DisposableEffect(popupView) {
        windowManager.addView(popupView, params)
        onDispose {
            popupView.disposeComposition()
            windowManager.removeViewImmediate(popupView)
        }
    }
    SideEffect {
        if (params.flags != flags) {
            params.flags = flags
            windowManager.updateViewLayout(popupView, params)
        }
    }
}

@Composable
private fun LunarisBarPopupBackHandler(enabled: Boolean, onBack: () -> Unit) {
    val view = LocalView.current
    val currentOnBack by rememberUpdatedState(onBack)
    DisposableEffect(view, enabled) {
        val dispatcher = if (enabled) view.findOnBackInvokedDispatcher() else null
        val callback = OnBackInvokedCallback { currentOnBack() }
        dispatcher?.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_DEFAULT,
            callback,
        )
        onDispose { dispatcher?.unregisterOnBackInvokedCallback(callback) }
    }
}

private fun detachedPopupParams(flags: Int) =
    WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_STATUS_BAR_ADDITIONAL,
            flags,
            PixelFormat.TRANSLUCENT,
        )
        .apply {
            gravity = Gravity.TOP or Gravity.START
            title = "LunarisBarPopup"
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
            windowAnimations = 0
        }
