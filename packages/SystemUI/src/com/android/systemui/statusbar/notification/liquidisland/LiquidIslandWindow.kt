/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.liquidisland

import android.graphics.PixelFormat
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager

internal class LiquidIslandWindow(private val windowManager: WindowManager) {

    enum class Focus {
        NONE,

        BACK,

        INPUT,
    }

    private var view: View? = null
    private var params: WindowManager.LayoutParams? = null

    val isAttached: Boolean
        get() = view != null

    fun attach(view: View, height: Int): Boolean {
        if (this.view === view) return true
        detach()
        val params =
            WindowManager.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    height,
                    WindowManager.LayoutParams.TYPE_STATUS_BAR_SUB_PANEL,
                    flagsFor(Focus.NONE),
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    title = TITLE
                    gravity = Gravity.TOP or Gravity.LEFT
                    fitInsetsTypes = 0
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    softInputMode =
                        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                            WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
                    privateFlags =
                        privateFlags or WindowManager.LayoutParams.PRIVATE_FLAG_NO_MOVE_ANIMATION
                    windowAnimations = 0
                    setTrustedOverlay()
                }
        return try {
            windowManager.addView(view, params)
            this.view = view
            this.params = params
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to attach liquid island window", e)
            false
        }
    }

    fun setHeight(height: Int) {
        val params = params ?: return
        if (params.height == height) return
        params.height = height
        update()
    }

    fun setFocus(focus: Focus) {
        val params = params ?: return
        val flags = flagsFor(focus)
        if (params.flags == flags) return
        params.flags = flags
        update()
    }

    fun detach() {
        val view = view ?: return
        this.view = null
        params = null
        try {
            windowManager.removeViewImmediate(view)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Liquid island window already removed", e)
        }
    }

    private fun update() {
        val view = view ?: return
        try {
            windowManager.updateViewLayout(view, params)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Unable to update liquid island window", e)
        }
    }

    private fun flagsFor(focus: Focus): Int {
        val base =
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        return base or
            when (focus) {
                Focus.NONE -> WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                Focus.BACK -> WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                Focus.INPUT -> 0
            }
    }

    private companion object {
        const val TAG = "LiquidIslandWindow"
        const val TITLE = "LiquidIsland"
    }
}
