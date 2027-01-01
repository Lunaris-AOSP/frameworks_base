/*
 * Copyright (C) 2027 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.featurepods.popups.ui.compose

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.util.Log
import android.view.CrossWindowBlurListeners
import android.view.View
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.android.axion.blur.LocalAxBlurEnabled
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.qs.composefragment.LightShaders
import kotlin.math.roundToInt

private val GlassBlur = 1.dp
private val GlassBevel = 24.dp
private val GlassRefraction = 48.dp
private const val GLASS_CHROMA = 0.35f
private const val GLASS_EDGE_POWER = 2f

private val GlassRevealStart = 36.dp
private val GlassRevealEnd = 72.dp
private const val SQUIRCLE_RADIUS_SCALE = 1.074f

internal interface LunarisBarGlassShape : Shape {
    fun glassRadius(size: Size, density: Density): Float
}

internal fun lunarisBarGlassRadius(radius: Float, roundness: Float): Float =
    radius * (1f + (SQUIRCLE_RADIUS_SCALE - 1f) * (1f - roundness.coerceIn(0f, 1f)))

@Composable
internal fun Modifier.lunarisBarDepthGlass(
    cornerRadius: DrawScope.() -> Float,
    frame: DrawScope.() -> Rect = { Rect(Offset.Zero, size) },
): Modifier {
    val view = LocalView.current
    val refract = LocalAxBlurEnabled.current
    val lens = remember(view) { LunarisBarGlassLens(view) }
    val tint =
        remember {
            runCatching { LunarisBarGlassTint() }
                .onFailure { Log.w("LunarisBarDepthGlass", "Could not create the glass tint", it) }
                .getOrNull()
        }
    return drawBehind {
        val bounds = frame()
        if (bounds.isEmpty) return@drawBehind
        val radius = cornerRadius().coerceIn(0f, bounds.minDimension / 2f)
        val start = GlassRevealStart.toPx()
        val reveal =
            ((bounds.height - start) / (GlassRevealEnd.toPx() - start)).coerceIn(0f, 1f)
        drawIntoCanvas {
            val canvas = it.nativeCanvas
            if (tint == null || reveal <= 0f || !canvas.isHardwareAccelerated) {
                drawRect(Color.Black, bounds.topLeft, bounds.size)
                return@drawIntoCanvas
            }
            if (refract) with(lens) { drawLens(canvas, bounds, radius) }
            translate(bounds.left, bounds.top) {
                tint.draw(canvas, bounds, radius, density, reveal)
            }
        }
    }
}

internal fun DrawScope.lunarisBarGlassRadius(shape: Shape): Float =
    when (shape) {
        is LunarisBarGlassShape -> shape.glassRadius(size, this)
        is CornerBasedShape -> shape.topStart.toPx(size, this)
        else -> 0f
    }

private class LunarisBarGlassLens(private val view: View) : RememberObserver {
    private var drawable: BackgroundBlurDrawable? = null

    fun DrawScope.drawLens(canvas: Canvas, bounds: Rect, radius: Float) {
        if (!CrossWindowBlurListeners.getInstance().isCrossWindowBlurEnabled) return
        val lens =
            drawable
                ?: view.viewRootImpl?.createBackgroundBlurDrawable()?.also {
                    it.setColor(android.graphics.Color.TRANSPARENT)
                    it.setApplyRenderNodeAlpha(true)
                    drawable = it
                }
                ?: return
        lens.setBlurRadius(GlassBlur.toPx().roundToInt())
        lens.setLiquidGlass(
            GlassRefraction.toPx(),
            GlassBevel.toPx(),
            GLASS_CHROMA,
            GLASS_EDGE_POWER,
        )
        lens.setCornerRadius(radius)
        lens.setBounds(
            bounds.left.roundToInt(),
            bounds.top.roundToInt(),
            bounds.right.roundToInt(),
            bounds.bottom.roundToInt(),
        )
        lens.draw(canvas)
    }

    override fun onRemembered() {}

    override fun onForgotten() {
        drawable?.setVisible(false, false)
        drawable = null
    }

    override fun onAbandoned() {}
}

private class LunarisBarGlassTint {
    private val shader = RuntimeShader(GLASS_TINT_SHADER)
    private val paint =
        Paint().apply {
            isDither = true
            shader = this@LunarisBarGlassTint.shader
        }

    fun draw(canvas: Canvas, bounds: Rect, radius: Float, density: Float, reveal: Float) {
        shader.setFloatUniform("uSize", bounds.width, bounds.height)
        shader.setFloatUniform("uRadius", radius)
        shader.setFloatUniform("uDensity", density)
        shader.setFloatUniform("uReveal", reveal)
        canvas.drawRect(0f, 0f, bounds.width, bounds.height, paint)
    }
}

private const val GLASS_TINT_SHADER =
    """
    uniform float2 uSize;
    uniform float uRadius;
    uniform float uDensity;
    uniform float uReveal;

    ${LightShaders.ROUNDED_BOX}

    half4 main(float2 xy) {
        float2 extent = uSize * 0.5;
        float2 pos = xy - extent;
        float depth = max(-roundedBox(pos, extent, uRadius), 0.0) / uDensity;
        float clear = smoothstep(0.57, 1.1, xy.y / uSize.y) * uReveal;
        float tint = mix(1.0, 0.3, clear);

        float2 corner = max(abs(pos) - extent + uRadius, 0.0001);
        float facing = pos.y > 0.0 ? normalize(corner).y : 0.0;
        float rim = 1.0 - smoothstep(0.7, 1.5, depth);
        float glow = exp(-depth / 5.0);
        float light = clear * (rim * mix(0.176, 0.496, facing) + glow * 0.16 * facing);

        return half4(half3(half(light)), half(light + tint * (1.0 - light)));
    }
    """
