/*
 * Copyright (C) 2023 The Android Open Source Project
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
 *
 */

package com.android.systemui.keyguard.ui.view

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.PointF
import android.util.AttributeSet
import android.view.View
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.animation.doOnEnd
import com.android.systemui.res.R
import com.android.systemui.shared.R as SharedR

/** Provides a container for all keyguard ui content. */
class KeyguardRootView(
    context: Context,
    attrs: AttributeSet?,
) :
    ConstraintLayout(
        context,
        attrs,
    ) {
    var aodFpOnly: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
            notifySubtreeAccessibilityStateChangedIfNeeded()
        }

    internal var musicClockReplacedFaces: Set<View> = emptySet()
        set(value) {
            field = value
            if (musicClockFraction > 0f) invalidate()
        }

    internal var mediaPlayerFraction = 0f
        set(value) {
            if (field == value) return
            val interactionChanged = (field > 0f) != (value > 0f)
            field = value
            invalidate()
            if (interactionChanged) notifySubtreeAccessibilityStateChangedIfNeeded()
        }

    internal var mediaPlayerHidesUnlockIcon = false
        set(value) {
            if (field == value) return
            field = value
            if (mediaPlayerFraction > 0f) invalidate()
        }

    private var musicClockShowing = false
    private var musicClockFraction = 0f
    private var musicClockAnimation: ValueAnimator? = null

    internal fun showMusicClock(
        show: Boolean,
        animate: Boolean,
        onVisibilityChanged: () -> Unit,
    ) {
        if (musicClockShowing == show) return
        val clock = findViewById<View>(R.id.music_clock) ?: return
        musicClockShowing = show
        musicClockAnimation?.cancel()
        if (clock.visibility != VISIBLE) {
            clock.visibility = VISIBLE
            onVisibilityChanged()
        }
        notifySubtreeAccessibilityStateChangedIfNeeded()
        musicClockAnimation = ValueAnimator.ofFloat(musicClockFraction, if (show) 1f else 0f).apply {
            duration = 240
            addUpdateListener {
                musicClockFraction = it.animatedValue as Float
                invalidate()
            }
            doOnEnd {
                if (!musicClockShowing && musicClockFraction == 0f) {
                    clock.visibility = GONE
                    onVisibilityChanged()
                }
            }
            start()
            if (!animate) end()
        }
    }

    internal fun finishMusicClockAnimation() {
        musicClockAnimation?.end()
    }

    internal fun resetMusicClock() {
        musicClockAnimation?.cancel()
        musicClockAnimation = null
        musicClockFraction = 0f
        musicClockShowing = false
        musicClockReplacedFaces = emptySet()
        invalidate()
    }

    private fun replaces(child: View) =
        child in musicClockReplacedFaces || when (child.id) {
            R.id.clock_ls, R.id.dynamic_clock_ls, R.id.lockscreen_clock_view, R.id.aod_ls,
            R.id.keyguard_slice_view, SharedR.id.bc_smartspace_view,
            SharedR.id.date_smartspace_view, SharedR.id.date_smartspace_view_large,
            SharedR.id.weather_smartspace_view, SharedR.id.weather_smartspace_view_large -> true
            else -> false
        }

    private fun replacedByMediaPlayer(child: View) =
        mediaPlayerFraction > 0f && when (child.id) {
            R.id.lockscreen_media_player, R.id.music_clock, R.id.start_button, R.id.end_button,
            R.id.accessibility_actions_view, R.id.keyguard_settings_button,
            R.id.keyguard_header -> false
            R.id.device_entry_icon_view -> mediaPlayerHidesUnlockIcon
            else -> true
        }

    private fun hiddenFromInteraction(child: View): Boolean =
        replacedByMediaPlayer(child) ||
            if (child.id == R.id.music_clock) !musicClockShowing
            else musicClockShowing && replaces(child)

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        if (aodFpOnly && child.id != R.id.device_entry_icon_view) return false
        val clockAlpha = when {
            child.id == R.id.music_clock -> musicClockFraction
            musicClockFraction > 0f && replaces(child) -> 1f - musicClockFraction
            else -> 1f
        }
        val alpha =
            if (replacedByMediaPlayer(child)) clockAlpha * (1f - mediaPlayerFraction)
            else clockAlpha
        if (alpha <= 0f) return false
        if (alpha >= 1f) return super.drawChild(canvas, child, drawingTime)
        val layer = canvas.saveLayerAlpha(null, (255 * alpha).toInt())
        val result = super.drawChild(canvas, child, drawingTime)
        canvas.restoreToCount(layer)
        return result
    }

    override fun isTransformedTouchPointInView(
        x: Float,
        y: Float,
        child: View,
        outLocalPoint: PointF?,
    ): Boolean {
        if (aodFpOnly && child.id != R.id.device_entry_icon_view) return false
        if (hiddenFromInteraction(child)) return false
        return super.isTransformedTouchPointInView(x, y, child, outLocalPoint)
    }

    override fun addChildrenForAccessibility(outChildren: ArrayList<View>) {
        if (!aodFpOnly) {
            val start = outChildren.size
            super.addChildrenForAccessibility(outChildren)
            if (musicClockShowing || musicClockFraction > 0f || mediaPlayerFraction > 0f) {
                for (i in outChildren.lastIndex downTo start) {
                    var child = outChildren[i]
                    while (child.parent is View && child.parent !== this) child = child.parent as View
                    if (hiddenFromInteraction(child)) outChildren.removeAt(i)
                }
            }
            return
        }
        if (accessibilityNodeProvider != null) return
        val icon = findViewById<View>(R.id.device_entry_icon_view) ?: return
        if (icon.visibility != VISIBLE) return
        if (icon.includeForAccessibility()) {
            outChildren.add(icon)
        } else {
            icon.addChildrenForAccessibility(outChildren)
        }
    }
}
