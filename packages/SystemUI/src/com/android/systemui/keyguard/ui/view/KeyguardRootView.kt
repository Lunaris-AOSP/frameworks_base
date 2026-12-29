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
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.animation.doOnEnd
import androidx.core.math.MathUtils.clamp
import com.android.systemui.res.R
import com.android.systemui.shared.R as SharedR
import kotlin.math.max
import kotlin.math.min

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

    private var musicClockFollowsPlayer = false
    private var playerClock: View? = null
    private var onPlayerClockHidden: (() -> Unit)? = null
    private var playerFaceMorph = 0f
    private var playerFaceHidden = 0f
    private var playerClockMorph = 0f
    private var playerClockAlpha = 0f
    private val faceBounds = RectF()

    internal fun setMediaPlayerClock(
        faceMorph: Float,
        faceHidden: Float,
        clockMorph: Float,
        clockAlpha: Float,
    ) {
        if (faceMorph > 0f || clockMorph > 0f) updateFaceBounds()
        if (
            playerFaceMorph != faceMorph || playerFaceHidden != faceHidden ||
                playerClockMorph != clockMorph || playerClockAlpha != clockAlpha
        ) {
            playerFaceMorph = faceMorph
            playerFaceHidden = faceHidden
            playerClockMorph = clockMorph
            playerClockAlpha = clockAlpha
            invalidate()
        }
        if (clockMorph <= 0f) finishPlayerClock()
    }

    private fun updateFaceBounds() {
        faceBounds.setEmpty()
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility != VISIBLE || child.alpha <= 0f || !replaces(child)) continue
            if (child.width == 0 || child.height == 0) continue
            faceBounds.union(child.x, child.y, child.x + child.width, child.y + child.height)
        }
    }

    private fun finishPlayerClock() {
        if (!musicClockFollowsPlayer || musicClockShowing) return
        musicClockFollowsPlayer = false
        playerClock?.visibility = GONE
        playerClock = null
        onPlayerClockHidden?.invoke()
        onPlayerClockHidden = null
    }

    internal fun showMusicClock(
        show: Boolean,
        animate: Boolean,
        followPlayer: Boolean,
        onVisibilityChanged: () -> Unit,
    ) {
        if (musicClockShowing == show) return
        val clock = findViewById<View>(R.id.music_clock) ?: return
        musicClockShowing = show
        musicClockAnimation?.cancel()
        if (musicClockFollowsPlayer || (show && followPlayer)) {
            musicClockFollowsPlayer = true
            if (show) {
                playerClock = clock
                onPlayerClockHidden = onVisibilityChanged
                clock.visibility = VISIBLE
                onVisibilityChanged()
            } else if (playerClockMorph <= 0f) {
                finishPlayerClock()
            }
            notifySubtreeAccessibilityStateChangedIfNeeded()
            invalidate()
            return
        }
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
        musicClockFollowsPlayer = false
        playerClock = null
        onPlayerClockHidden = null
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
        val isMusicClock = child.id == R.id.music_clock
        val isFace =
            !isMusicClock &&
                (musicClockFraction > 0f || playerFaceMorph > 0f || playerFaceHidden > 0f) &&
                replaces(child)
        val alpha = when {
            isMusicClock -> if (musicClockFollowsPlayer) playerClockAlpha else musicClockFraction
            isFace -> (1f - musicClockFraction) * (1f - playerFaceHidden)
            replacedByMediaPlayer(child) -> 1f - mediaPlayerFraction
            else -> 1f
        }
        if (alpha <= 0f) return false
        val morphs =
            (isFace && playerFaceMorph > 0f) ||
                (isMusicClock && musicClockFollowsPlayer && playerClockMorph < 1f)
        if (alpha >= 1f && !morphs) return super.drawChild(canvas, child, drawingTime)
        val save = canvas.save()
        if (morphs) applyClockMorph(canvas, isMusicClock)
        if (alpha < 1f) {
            val layerAlpha = (255 * alpha).toInt()
            if (isMusicClock || isFace) {
                canvas.saveLayerAlpha(null, layerAlpha)
            } else {
                val outset = FADE_LAYER_OUTSET_DP * resources.displayMetrics.density
                canvas.saveLayerAlpha(
                    child.x - outset,
                    child.y - outset,
                    child.x + child.width + outset,
                    child.y + child.height + outset,
                    layerAlpha,
                )
            }
        }
        val result = super.drawChild(canvas, child, drawingTime)
        canvas.restoreToCount(save)
        return result
    }

    private fun applyClockMorph(canvas: Canvas, isMusicClock: Boolean) {
        val clock = playerClock ?: return
        if (clock.height == 0 || faceBounds.isEmpty) return
        val clockX = clock.x + clock.width / 2f
        val clockY = clock.y + clock.height / 2f
        val morph = if (isMusicClock) playerClockMorph else playerFaceMorph
        val centerX = faceBounds.centerX() + (clockX - faceBounds.centerX()) * morph
        val centerY = faceBounds.centerY() + (clockY - faceBounds.centerY()) * morph
        val ratio = faceBounds.height() / clock.height
        val scale =
            if (isMusicClock) {
                val start = clamp(ratio, 1f, MUSIC_CLOCK_MAX_SCALE)
                start + (1f - start) * morph
            } else {
                val end = min(1f, max(1f / ratio, FACE_MIN_SCALE))
                1f + (end - 1f) * morph
            }
        canvas.translate(centerX, centerY)
        canvas.scale(scale, scale)
        if (isMusicClock) canvas.translate(-clockX, -clockY)
        else canvas.translate(-faceBounds.centerX(), -faceBounds.centerY())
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

    private companion object {
        const val MUSIC_CLOCK_MAX_SCALE = 2f
        const val FACE_MIN_SCALE = 0.15f
        const val FADE_LAYER_OUTSET_DP = 48f
    }
}
