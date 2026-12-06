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

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import com.android.systemui.res.R

class UdfpsGlowRingDrawable(context: Context) : Drawable() {

    private val ring: Drawable = context.getDrawable(R.drawable.udfps_glow_ring)!!.mutate()

    var onShownChanged: ((Boolean) -> Unit)? = null

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val save = canvas.save()
        canvas.scale(SCALE, SCALE, b.exactCenterX(), b.exactCenterY())
        ring.draw(canvas)
        canvas.restoreToCount(save)
    }

    override fun onBoundsChange(bounds: Rect) {
        ring.bounds = bounds
    }

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        val changed = super.setVisible(visible, restart)
        if (changed) onShownChanged?.invoke(visible)
        return changed
    }

    override fun setAlpha(alpha: Int) {
        ring.alpha = alpha
        invalidateSelf()
    }

    override fun getAlpha(): Int = ring.alpha

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        const val SCALE = 1.5f
    }
}
