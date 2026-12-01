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

package com.android.systemui.statusbar.notification.row

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RoundRectShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.android.internal.R
import com.android.systemui.Flags.notificationShadeBlur
import com.android.systemui.qs.panels.shared.model.LunarisQsRimSettings
import com.android.systemui.qs.panels.shared.model.LunarisQsTileBackgroundGradientSettings
import com.android.systemui.qs.panels.ui.compose.LunarisQsRimPainter
import com.android.systemui.qs.panels.ui.compose.LunarisQsTileBackgroundGradient
import com.android.systemui.qs.panels.ui.compose.resolveLunarisQsTileBackgroundGradient

internal fun resolveNotificationTileGradient(
    context: Context,
    settings: LunarisQsTileBackgroundGradientSettings,
    shadeBlurSupported: Boolean,
): LunarisQsTileBackgroundGradient {
    val forceDark = !notificationShadeBlur()
    val blur = !forceDark && shadeBlurSupported
    fun color(themed: Int, dark: Int) = Color(context.getColor(if (forceDark) dark else themed))
    return resolveLunarisQsTileBackgroundGradient(
        settings = settings,
        baseBg =
            if (blur) Color(context.getColor(R.color.surface_effect_1))
            else color(R.color.materialColorSurfaceBright, R.color.system_surface_bright_dark),
        altBg =
            if (blur) Color(context.getColor(R.color.surface_effect_2))
            else color(
                R.color.materialColorSurfaceContainerHigh,
                R.color.system_surface_container_high_dark,
            ),
        primary = color(R.color.materialColorPrimary, R.color.system_primary_dark),
        surface = color(R.color.materialColorSurface, R.color.system_surface_dark),
        onSurface = color(R.color.materialColorOnSurface, R.color.system_on_surface_dark),
    )
}

internal class NotificationTileGradientDrawable @JvmOverloads constructor(
    val gradient: LunarisQsTileBackgroundGradient,
    original: GradientDrawable?,
    fallbackColor: Int = 0,
    density: Float = 0f,
) : ShapeDrawable() {
    private val rim = gradient.rim.takeIf { density > 0f }
    private val rimPainter = rim?.let { LunarisQsRimPainter(it) }
    private val radii =
        if (rim != null && rim.cornerRadiusDp >= 0) {
            FloatArray(8) { rim.cornerRadiusDp * density }
        } else {
            original?.cornerRadii ?: FloatArray(8) { original?.cornerRadius ?: 0f }
        }
    private val rimDensity = density
    private val roundedRect = object : RoundRectShape(radii, null, null) {
        override fun onResize(width: Float, height: Float) {
            super.onResize(width, height)
            if (gradient.enabled && width > 0f && height > 0f) {
                paint.shader = gradient.brush.createShader(Size(width, height))
            }
        }

        fun updateCorners() = super.onResize(width, height)
    }

    init {
        paint.color = if (gradient.enabled) -1 else fallbackColor
        intrinsicWidth = original?.intrinsicWidth ?: -1
        intrinsicHeight = original?.intrinsicHeight ?: -1
        shape = roundedRect
        if (original != null) {
            val padding = Rect()
            if (original.getPadding(padding)) setPadding(padding)
        }
    }

    override fun draw(canvas: Canvas) {
        super.draw(canvas)
        rimPainter?.draw(
            canvas, bounds.left.toFloat(), bounds.top.toFloat(),
            bounds.width().toFloat(), bounds.height().toFloat(), radii, rimDensity, alpha / 255f,
        )
    }

    override fun getConstantState(): ConstantState? = null

    override fun mutate(): NotificationTileGradientDrawable = this

    fun setCornerRadii(corners: FloatArray) {
        if (corners.contentEquals(radii)) return
        corners.copyInto(radii)
        roundedRect.updateCorners()
        invalidateSelf()
    }
}

internal class NotificationTileRimDrawable(
    fill: Drawable,
    rim: LunarisQsRimSettings,
    private val radii: FloatArray,
    private val density: Float,
) : DrawableWrapper(fill) {
    private val painter = LunarisQsRimPainter(rim)

    override fun draw(canvas: Canvas) {
        super.draw(canvas)
        painter.draw(
            canvas, bounds.left.toFloat(), bounds.top.toFloat(),
            bounds.width().toFloat(), bounds.height().toFloat(), radii, density, 1f,
        )
    }
}
