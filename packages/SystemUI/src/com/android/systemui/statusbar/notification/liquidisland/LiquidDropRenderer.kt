/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.liquidisland

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.util.Log
import kotlin.math.max
import kotlin.math.min

class LiquidShape {
    var bodyCenterX = 0f
    var bodyCenterY = 0f
    var bodyHalfWidth = 0f
    var bodyHalfHeight = 0f
    var bodyRadius = 0f
    var sourceX = 0f
    var sourceY = 0f
    var sourceRadius = 0f
    var smoothing = 0f

    val bodyLeft: Float
        get() = bodyCenterX - bodyHalfWidth

    val bodyTop: Float
        get() = bodyCenterY - bodyHalfHeight

    val bodyRight: Float
        get() = bodyCenterX + bodyHalfWidth

    val bodyBottom: Float
        get() = bodyCenterY + bodyHalfHeight

    val hasBody: Boolean
        get() = bodyHalfWidth >= 0.5f && bodyHalfHeight >= 0.5f

    val isEmpty: Boolean
        get() = !hasBody && sourceRadius < 0.5f

    fun bounds(out: RectF) {
        out.setEmpty()
        if (hasBody) out.set(bodyLeft, bodyTop, bodyRight, bodyBottom)
        if (sourceRadius >= 0.5f) {
            out.union(
                sourceX - sourceRadius,
                sourceY - sourceRadius,
                sourceX + sourceRadius,
                sourceY + sourceRadius,
            )
        }
        out.inset(-(smoothing * 0.25f + 2f), -(smoothing * 0.25f + 2f))
    }
}

class LiquidDropRenderer(private val highlightBand: Float) {
    private val shader: RuntimeShader? =
        try {
            RuntimeShader(SOURCE)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Liquid shader unavailable, using path fallback", e)
            null
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = highlightBand / 2f
        }
    private val bounds = RectF()
    private val body = RectF()
    private val neck = Path()

    fun draw(canvas: Canvas, shape: LiquidShape, fillColor: Int, rim: Float, gloss: Float) {
        if (shape.isEmpty) return
        val shader = shader
        if (shader == null) {
            drawFallback(canvas, shape, fillColor, rim)
            return
        }
        shape.bounds(bounds)
        shader.setFloatUniform(
            "uBody",
            shape.bodyCenterX,
            shape.bodyCenterY,
            max(shape.bodyHalfWidth, 0f),
            max(shape.bodyHalfHeight, 0f),
        )
        shader.setFloatUniform(
            "uRadius",
            min(shape.bodyRadius, min(shape.bodyHalfWidth, shape.bodyHalfHeight)).coerceAtLeast(0f),
        )
        shader.setFloatUniform("uSource", shape.sourceX, shape.sourceY, shape.sourceRadius)
        shader.setFloatUniform("uSmooth", shape.smoothing)
        shader.setFloatUniform(
            "uFill",
            Color.red(fillColor) / 255f,
            Color.green(fillColor) / 255f,
            Color.blue(fillColor) / 255f,
            Color.alpha(fillColor) / 255f,
        )
        shader.setFloatUniform("uLight", rim, gloss)
        shader.setFloatUniform("uBand", highlightBand)
        paint.shader = shader
        canvas.drawRect(bounds, paint)
    }

    private fun drawFallback(canvas: Canvas, shape: LiquidShape, fillColor: Int, rim: Float) {
        paint.shader = null
        paint.color = fillColor
        if (shape.hasBody) {
            body.set(shape.bodyLeft, shape.bodyTop, shape.bodyRight, shape.bodyBottom)
            val radius = min(shape.bodyRadius, min(shape.bodyHalfWidth, shape.bodyHalfHeight))
            canvas.drawRoundRect(body, radius, radius, paint)
            if (rim > 0f) {
                rimPaint.color = Color.argb((rim * 255).toInt().coerceIn(0, 255), 255, 255, 255)
                canvas.drawRoundRect(body, radius, radius, rimPaint)
            }
        }
        val sourceRadius = shape.sourceRadius
        if (sourceRadius < 0.5f) return
        canvas.drawCircle(shape.sourceX, shape.sourceY, sourceRadius, paint)
        val top = shape.bodyTop
        val gap = top - shape.sourceY
        if (!shape.hasBody || shape.smoothing <= 0f || gap <= 0f) return
        val start = sourceRadius * 0.85f
        val end = min(shape.bodyHalfWidth, max(sourceRadius * 1.6f, shape.smoothing * 0.5f))
        val waist =
            min(start, end) * (shape.smoothing / (shape.smoothing + gap)).coerceIn(0.1f, 1f)
        val midX = (shape.sourceX + shape.bodyCenterX) / 2f
        val midY = (shape.sourceY + top) / 2f
        neck.rewind()
        neck.moveTo(shape.sourceX - start, shape.sourceY)
        neck.quadTo(midX - waist, midY, shape.bodyCenterX - end, top + 1f)
        neck.lineTo(shape.bodyCenterX + end, top + 1f)
        neck.quadTo(midX + waist, midY, shape.sourceX + start, shape.sourceY)
        neck.close()
        canvas.drawPath(neck, paint)
    }

    private companion object {
        const val TAG = "LiquidDropRenderer"

        const val SOURCE =
            """
            uniform float4 uBody;
            uniform float uRadius;
            uniform float3 uSource;
            uniform float uSmooth;
            uniform float4 uFill;
            uniform float2 uLight;
            uniform float uBand;

            float roundBox(float2 p, float2 b, float r) {
                float2 q = abs(p) - b + float2(r);
                return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
            }

            float liquid(float2 p) {
                float body = roundBox(p - uBody.xy, uBody.zw, uRadius);
                if (uSource.z <= 0.0) {
                    return body;
                }
                float drop = length(p - uSource.xy) - uSource.z;
                if (uSmooth <= 0.0) {
                    return min(body, drop);
                }
                float h = max(uSmooth - abs(body - drop), 0.0) / uSmooth;
                return min(body, drop) - h * h * uSmooth * 0.25;
            }

            half4 main(float2 p) {
                float d = liquid(p);
                float coverage = clamp(0.5 - d, 0.0, 1.0);
                if (coverage <= 0.0) {
                    return half4(0.0);
                }
                float4 color = float4(uFill.rgb * uFill.a, uFill.a);
                if (d > -uBand) {
                    float2 g = float2(
                        liquid(p + float2(1.0, 0.0)) - liquid(p - float2(1.0, 0.0)),
                        liquid(p + float2(0.0, 1.0)) - liquid(p - float2(0.0, 1.0)));
                    float2 n = g / max(length(g), 0.0001);
                    float band = 1.0 - smoothstep(0.0, uBand, -d);
                    float spec = pow(max(dot(n, float2(-0.28, -0.96)), 0.0), 4.0);
                    float glow = clamp(band * (uLight.x + uLight.y * spec), 0.0, 1.0);
                    color = float4(float3(glow) + color.rgb * (1.0 - glow),
                                   glow + color.a * (1.0 - glow));
                }
                return half4(color * coverage);
            }
            """
    }
}
