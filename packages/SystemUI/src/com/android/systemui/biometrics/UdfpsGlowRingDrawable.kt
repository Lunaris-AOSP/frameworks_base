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
package com.android.systemui.biometrics

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.view.animation.PathInterpolator
import com.android.systemui.res.R
import kotlin.math.roundToInt

class UdfpsGlowRingDrawable(context: Context) : Drawable() {

    private val ring: Drawable = context.getDrawable(R.drawable.udfps_glow_ring)!!.mutate()

    var onShownChanged: ((Boolean) -> Unit)? = null

    private var baseAlpha = 255
    private var intro = 1f
    private val introAnimator =
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = INTRO_DURATION
            interpolator = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
            addUpdateListener {
                intro = it.animatedValue as Float
                invalidateSelf()
            }
        }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty || intro <= 0f) return
        val scale = SCALE * (INTRO_SCALE + (1f - INTRO_SCALE) * intro)
        val save = canvas.save()
        canvas.scale(scale, scale, b.exactCenterX(), b.exactCenterY())
        ring.alpha = (baseAlpha * intro).roundToInt()
        ring.draw(canvas)
        canvas.restoreToCount(save)
    }

    override fun onBoundsChange(bounds: Rect) {
        ring.bounds = bounds
    }

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        val changed = super.setVisible(visible, restart)
        if (changed) {
            if (visible) startIntro() else introAnimator.cancel()
            onShownChanged?.invoke(visible)
        }
        return changed
    }

    override fun jumpToCurrentState() {
        introAnimator.cancel()
        if (intro != 1f) {
            intro = 1f
            invalidateSelf()
        }
    }

    private fun startIntro() {
        introAnimator.cancel()
        if (Looper.myLooper() == null || !ValueAnimator.areAnimatorsEnabled()) {
            intro = 1f
            return
        }
        intro = 0f
        introAnimator.start()
    }

    override fun setAlpha(alpha: Int) {
        baseAlpha = alpha
        invalidateSelf()
    }

    override fun getAlpha(): Int = baseAlpha

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        const val SCALE = 1.5f
        private const val INTRO_SCALE = 0.88f
        private const val INTRO_DURATION = 450L

        fun isDefaultIcon(context: Context, iconsInstalled: Boolean): Boolean =
            !iconsInstalled ||
                Settings.System.getIntForUser(
                    context.contentResolver,
                    Settings.System.UDFPS_ICON,
                    0,
                    UserHandle.USER_CURRENT,
                ) == 0
    }
}
