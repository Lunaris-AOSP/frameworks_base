/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.composefragment

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.view.animation.PathInterpolator

internal class EdgeSweep {
    private val shader = RuntimeShader(SOURCE)
    private val paint = Paint().apply { shader = this@EdgeSweep.shader }
    private var hasVisibleOutput = false

    init {
        shader.setFloatUniform("uGlowCurve", GLOW_CURVE, GLOW_CURVE_MIX)
        shader.setFloatUniform("uGlowSpread", GLOW_SPREAD)
        shader.setFloatUniform("uGlowBands", GLOW_BAND, GLOW_BAND * 2f, GLOW_BAND, GLOW_BAND * 2f)
        shader.setFloatUniform("uLineCurve", LINE_CURVE, LINE_CURVE_MIX)
        shader.setFloatUniform("uLineSpread", LINE_SPREAD)
    }

    fun setProgress(progress: Float, alpha: Float = 1f) {
        val turn =
            if (progress < TRAVEL_END) START_TURN + (1f - START_TURN) * ease(progress / TRAVEL_END)
            else 1f

        val glowLevel =
            when {
                progress < RISE_END -> ease(progress / RISE_END)
                progress < HOLD_END -> 1f
                progress < TRAVEL_END -> 1f - ease((progress - HOLD_END) / (TRAVEL_END - HOLD_END))
                else -> 0f
            } * alpha

        val lineLevel =
            when {
                progress < RISE_END -> ease(progress / RISE_END)
                progress < HOLD_END -> 1f
                else -> 1f - ease((progress - HOLD_END) / (1f - HOLD_END))
            } * alpha

        val glowNear = (GLOW_NEAR_ALPHA * glowLevel).coerceIn(0f, 1f)
        val glowFar = (GLOW_FAR_ALPHA * glowLevel).coerceIn(0f, 1f)
        val lineAlpha = lineLevel.coerceIn(0f, 1f)
        hasVisibleOutput = glowNear > 0f || glowFar > 0f || lineAlpha > 0f
        if (!hasVisibleOutput) return

        val lineWidth =
            when {
                progress < RISE_END -> LINE_THIN + ease(progress / RISE_END) * LINE_GROWTH
                progress < HOLD_END -> LINE_THIN + LINE_GROWTH
                progress < NARROW_END ->
                    LINE_THIN + LINE_GROWTH -
                        ease((progress - HOLD_END) / (NARROW_END - HOLD_END)) * LINE_GROWTH
                else -> LINE_THIN
            }
        shader.setFloatUniform("uTurn", turn)
        shader.setFloatUniform("uGlowAlpha", glowNear, glowFar)
        shader.setFloatUniform("uLineBands", LINE_INSET, LINE_INSET + lineWidth, LINE_INSET, LINE_INSET + lineWidth)
        shader.setFloatUniform("uLineAlpha", lineAlpha, lineAlpha)
    }

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        cornerRadius: Float,
    ) {
        if (!hasVisibleOutput || width <= 0 || height <= 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        shader.setFloatUniform("uSize", w, h)
        shader.setFloatUniform("uRadius", cornerRadius)
        canvas.drawRect(0f, 0f, w, h, paint)
    }

    companion object {
        const val DURATION_MS = 1200L

        private const val START_TURN = 0.25f

        private val EASE = PathInterpolator(0.33f, 0f, 0.67f, 1f)

        private fun ease(t: Float) = EASE.getInterpolation(t)

        private const val RISE_END = 0.125f
        private const val HOLD_END = 0.5f
        private const val NARROW_END = 0.683f
        private const val TRAVEL_END = 0.833f

        private const val GLOW_BAND = 60f
        private const val GLOW_NEAR_ALPHA = 0.4f
        private const val GLOW_FAR_ALPHA = 0.5f
        private val GLOW_SPREAD = floatArrayOf(0f, 0.8f, 0f, 0.6f)
        private const val GLOW_CURVE = 4.33f
        private const val GLOW_CURVE_MIX = 0.704f

        private const val LINE_INSET = 1f
        private const val LINE_THIN = 2f
        private const val LINE_GROWTH = 10f
        private val LINE_SPREAD = floatArrayOf(0f, 0.4f, 0f, 0.2f)
        private const val LINE_CURVE = 9.23f
        private const val LINE_CURVE_MIX = 0.678f

        private const val ANTI_ALIAS = 2f

        private val SOURCE =
            """
            uniform float2 uSize;
            uniform float uRadius;
            uniform float uTurn;
            uniform float4 uGlowBands;
            uniform float4 uGlowSpread;
            uniform float2 uGlowAlpha;
            uniform float2 uGlowCurve;
            uniform float4 uLineBands;
            uniform float4 uLineSpread;
            uniform float2 uLineAlpha;
            uniform float2 uLineCurve;

            ${LightShaders.ROUNDED_BOX}
            ${LightShaders.PERIMETER_LIGHT}

            half4 main(float2 xy) {
                float2 extent = uSize * 0.5;
                float2 pos = xy - extent;
                float d = roundedBox(pos, extent, clamp(uRadius, 0.0, min(extent.x, extent.y)));
                float shape = smoothstep(0.0, -$ANTI_ALIAS, d);
                float maxBand = max(
                    (uGlowAlpha.x > 0.0 || uGlowAlpha.y > 0.0) ? uGlowBands.y : 0.0,
                    (uLineAlpha.x > 0.0 || uLineAlpha.y > 0.0) ? uLineBands.y : 0.0
                );
                if (shape <= 0.001 || d < -maxBand) {
                    return half4(0.0);
                }
                float glowA = 0.0;
                if ((uGlowAlpha.x > 0.0 || uGlowAlpha.y > 0.0) && d >= -uGlowBands.y) {
                    float2 gl = perimeterLight(
                        pos, extent, d, uTurn, uGlowBands, uGlowSpread, uGlowCurve.x, uGlowCurve.y
                    );
                    glowA = clamp(uGlowAlpha.x * gl.x + uGlowAlpha.y * gl.y, 0.0, 1.0) * shape;
                }
                float lineA = 0.0;
                if ((uLineAlpha.x > 0.0 || uLineAlpha.y > 0.0) && d >= -uLineBands.y) {
                    float2 ll = perimeterLight(
                        pos, extent, d, uTurn, uLineBands, uLineSpread, uLineCurve.x, uLineCurve.y
                    );
                    lineA = clamp(uLineAlpha.x * ll.x + uLineAlpha.y * ll.y, 0.0, 1.0) * shape;
                }
                float outA = lineA + glowA * (1.0 - lineA);
                return half4(outA, outA, outA, outA);
            }
            """
                .trimIndent()
    }
}
