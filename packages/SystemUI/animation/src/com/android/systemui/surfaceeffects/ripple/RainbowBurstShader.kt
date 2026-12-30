/*
 * Copyright (C) 2024-2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.surfaceeffects.ripple

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader

class RainbowBurstShader : RuntimeShader(SOURCE) {

    init {
        setInputShader("content", EMPTY_SHADER)
        setFloatUniform("size", 1f, 1f)
        setFloatUniform("origin", 0.5f, 0.5f)
        setFloatUniform("sensorRadius", 48f)
        setFloatUniform("corner", 64f)
        setFloatUniform("cell", 10f)
        setFloatUniform("progress", 0f)
        setFloatUniform("hasContent", 0f)
    }

    fun setGeometry(
        width: Float,
        height: Float,
        originX: Float,
        originY: Float,
        sensorRadius: Float,
        cornerRadius: Float,
    ) {
        val safeW = width.coerceAtLeast(1f)
        val safeH = height.coerceAtLeast(1f)
        val resolvedSensor = if (sensorRadius > 0f) sensorRadius else safeW * DEFAULT_SENSOR_RATIO
        val resolvedCorner = if (cornerRadius > 0f) cornerRadius else safeW * DEFAULT_CORNER_RATIO
        setFloatUniform("size", safeW, safeH)
        setFloatUniform("origin", originX, originY)
        setFloatUniform("sensorRadius", resolvedSensor)
        setFloatUniform("corner", resolvedCorner)
        setFloatUniform("cell", safeW / CELLS_ACROSS)
    }

    fun setContentShader(shader: Shader?) {
        setInputShader("content", shader ?: EMPTY_SHADER)
        setFloatUniform("hasContent", if (shader != null) 1f else 0f)
    }

    fun setProgress(progress: Float) {
        setFloatUniform("progress", progress.coerceIn(0f, 1f))
    }

    companion object {
        const val DURATION_MS = 1350L
        const val CELLS_ACROSS = 100f
        const val DEFAULT_SENSOR_RATIO = 0.048f
        const val DEFAULT_CORNER_RATIO = 0.095f

        private val EMPTY_SHADER =
            BitmapShader(
                Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888),
                Shader.TileMode.CLAMP,
                Shader.TileMode.CLAMP,
            )

        private const val SOURCE =
            """
            uniform shader content;
            uniform float2 size;
            uniform float2 origin;
            uniform float sensorRadius;
            uniform float corner;
            uniform float cell;
            uniform float progress;
            uniform float hasContent;

            float bayer2(float2 p) {
                p = mod(p, 2.0);
                return mod(2.0 * p.x + 3.0 * p.y, 4.0);
            }

            float threshold(float2 p) {
                return (4.0 * bayer2(p) + bayer2(floor(p * 0.5)) + 0.5) / 16.0;
            }

            float3 prismRamp(float x) {
                float3 color = mix(float3(1.00, 0.80, 0.22), float3(1.00, 0.28, 0.26), smoothstep(0.00, 0.18, x));
                color = mix(color, float3(0.98, 0.18, 0.72), smoothstep(0.18, 0.38, x));
                color = mix(color, float3(0.56, 0.24, 1.00), smoothstep(0.38, 0.58, x));
                color = mix(color, float3(0.14, 0.56, 1.00), smoothstep(0.58, 0.78, x));
                return mix(color, float3(0.10, 0.96, 0.90), smoothstep(0.78, 1.00, x));
            }

            float3 prismSpectrum(float x) {
                float f = fract(x);
                float3 c0 = float3(0.10, 0.96, 0.90);
                float3 color = mix(c0, float3(0.16, 0.54, 1.00), smoothstep(0.00, 0.15, f));
                color = mix(color, float3(0.58, 0.24, 1.00), smoothstep(0.15, 0.30, f));
                color = mix(color, float3(0.98, 0.18, 0.72), smoothstep(0.30, 0.46, f));
                color = mix(color, float3(1.00, 0.30, 0.26), smoothstep(0.46, 0.62, f));
                color = mix(color, float3(1.00, 0.80, 0.22), smoothstep(0.62, 0.77, f));
                color = mix(color, float3(0.28, 0.98, 0.62), smoothstep(0.77, 0.90, f));
                return mix(color, c0, smoothstep(0.90, 1.00, f));
            }

            float dotMask(float2 offset, float radius) {
                return radius <= 0.0 ? 0.0 : 1.0 - smoothstep(radius - 0.75, radius + 0.75, length(offset));
            }

            half4 main(float2 position) {
                float reach = length(max(origin, size - origin));
                float width = reach * 0.34;
                float sweep = clamp((progress - 0.03) / 0.51, 0.0, 1.0);
                float front = (reach + 2.0 * width) * sweep * (1.62 - 0.62 * sweep) - width * 0.22;
                float charge = smoothstep(0.0, 0.08, progress);
                float settle = 1.0 - smoothstep(0.46, 0.80, progress);
                float launch = smoothstep(0.03, 0.15, progress);
                float sweepOn = step(0.0001, sweep);

                float2 away = position - origin;
                float d = length(away);
                float2 direction = away / max(d, 1.0);
                float innerGuard = smoothstep(0.0, max(sensorRadius * 1.8, size.x * 0.075), d);

                float ahead = smoothstep(-0.10 * width, 0.25 * width, d - front);
                float wake = (1.0 - ahead) * exp(-max(front - d, 0.0) / (1.25 * width)) * sweepOn;

                float pull = (charge * (1.0 - smoothstep(0.03, 0.24, progress)) * ahead *
                    exp(-d / (0.52 * reach)) + 0.88 * wake * settle) * innerGuard;
                float crest = ((front - d) / width - 0.28) / 0.40;
                float push = exp(-crest * crest) * settle * launch * sweepOn * innerGuard;

                float3 base = float3(0.0);
                if (hasContent > 0.5) {
                    if (pull + push > 0.0005) {
                        float2 shift = direction * (pull * 0.045 + push * 0.165) * size.x;
                        float2 split = direction * (pull * 0.015 + push * 0.021) * size.x;
                        base = float3(
                            content.eval(clamp(position - shift - split, float2(0.5), size - 0.5)).r,
                            content.eval(clamp(position - shift, float2(0.5), size - 0.5)).g,
                            content.eval(clamp(position - shift + split, float2(0.5), size - 0.5)).b);

                        base *= 1.0 - 0.48 * push * crest;
                        base += 0.14 * push * (1.0 - smoothstep(-0.85, 0.22, crest));
                    } else {
                        base = float3(content.eval(position).rgb);
                    }
                }

                float2 grid = floor(position / cell);
                float2 middle = (grid + 0.5) * cell;
                float2 cellAway = middle - origin;
                float cellDistance = length(cellAway);

                float behind = front - cellDistance;
                float ring = smoothstep(-0.28 * width, 0.05 * width, behind) *
                    (1.0 - smoothstep(0.18 * width, 1.55 * width, behind)) * sweepOn;
                float ignition = charge * (1.0 - smoothstep(0.06, 0.34, progress));
                float spark = ignition > 0.001
                    ? ignition * exp(-max(cellDistance - sensorRadius * 0.6, 0.0) / (0.15 * reach)) * 0.85
                    : 0.0;

                float arrived = smoothstep(0.0, 0.40 * width, behind);
                float fade = 1.0 - smoothstep(0.64, 1.0, progress);
                float rim = 0.0;
                float angle = 0.0;
                bool hasAngle = false;

                if (arrived * fade > 0.001) {
                    float2 halfSize = size * 0.5;
                    float2 q = abs(middle - halfSize) - halfSize + corner;
                    float edge = corner - length(max(q, 0.0)) - min(max(q.x, q.y), 0.0);
                    if (edge < 0.55 * size.x) {
                        angle = atan(cellAway.y, cellAway.x) / 6.2831853;
                        hasAngle = true;
                        float patches = 0.5
                            + 0.34 * sin(angle * 37.69911 + progress * 6.0)
                            + 0.16 * sin(angle * 62.83185 - progress * 4.2);
                        rim = arrived * fade * max(
                            1.0 - smoothstep(0.95 * cell, 1.90 * cell, edge),
                            0.92 * fade * patches * exp(-max(edge, 0.0) / (0.105 * size.x)));
                    }
                }

                float light = max(max(ring, spark), rim);
                if (light <= 0.001) {
                    return hasContent > 0.5
                        ? half4(half3(clamp(base, 0.0, 1.0)), 1.0)
                        : half4(0.0);
                }

                if (!hasAngle) {
                    angle = atan(cellAway.y, cellAway.x) / 6.2831853;
                }

                float3 ringColor = float3(0.0);
                if (ring + spark > 0.001) {
                    float angShimmer = 0.16 * sin(angle * 12.56637 - progress * 4.8)
                        + 0.12 * cellAway.x / size.x;
                    ringColor = prismRamp(clamp(behind / (1.20 * width) + angShimmer + 0.08, 0.0, 1.0));
                }
                float3 rimColor = rim > 0.001
                    ? prismSpectrum(angle * 2.6 + progress * 0.65 + 0.18)
                    : ringColor;

                float ringWeight = clamp((ring + spark) / max(light, 0.001), 0.0, 1.0);
                float3 color = mix(rimColor, ringColor, ringWeight);

                float limit = threshold(grid);
                float radius = cell * 0.65 * clamp(light * 1.58 - limit * 0.88, 0.0, 0.88);
                float dm = dotMask(position - middle, radius);

                if (hasContent > 0.5) {
                    float bgLuma = dot(base, float3(0.299, 0.587, 0.114));
                    float darkBoost = 1.0 - 0.60 * bgLuma;
                    float crestLift = (0.12 + 0.16 * clamp(push, 0.0, 1.0)) * darkBoost;
                    color = mix(color, float3(1.0), crestLift);

                    base *= 1.0 - (0.18 + 0.20 * bgLuma) * ring;
                    base *= 1.0 - 0.14 * bgLuma * rim;
                    base += ringColor * (ring * 0.22 + spark * 0.26) * darkBoost;
                    base += rimColor * rim * 0.24 * darkBoost;

                    float opacity = mix(0.94, 0.70 + 0.14 * bgLuma,
                        clamp(ring / max(light, 0.001), 0.0, 1.0));
                    float3 dotColor = clamp(color + base * color * (0.28 * darkBoost), 0.0, 1.0);
                    base = mix(base, dotColor, dm * opacity);
                    return half4(half3(clamp(base, 0.0, 1.0)), 1.0);
                } else {
                    color = mix(color, float3(1.0), 0.14 + 0.16 * clamp(push, 0.0, 1.0));
                    float aura = clamp(ring * 0.26 + spark * 0.34 + rim * 0.28, 0.0, 0.75);
                    float dotAlpha = dm * mix(0.92, 0.74, clamp(ring / max(light, 0.001), 0.0, 1.0));
                    float alpha = clamp(max(aura, dotAlpha), 0.0, 1.0);
                    if (alpha <= 0.001) return half4(0.0);
                    return half4(half3(clamp(color, 0.0, 1.0) * alpha), half(alpha));
                }
            }
            """
    }
}
