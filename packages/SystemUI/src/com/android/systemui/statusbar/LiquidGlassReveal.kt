/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import com.android.systemui.keyguard.shared.model.LiquidGlassWallpaperZoom
import com.android.systemui.util.leak.RotationUtils
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import org.lunaris.clockmaker.LiquidGlassWallpaper

data class LiquidGlassReveal(
    val source: LightRevealEffect,
    val showWallpaper: Boolean = true,
) : LightRevealEffect {

    override fun setRevealAmountOnScrim(amount: Float, scrim: LightRevealScrim) {
        source.setRevealAmountOnScrim(amount, scrim)
        scrim.interpolatedRevealAmount = amount
    }

    fun origin(width: Float, height: Float, rotation: Int): PointF =
        when (source) {
            is CircleReveal -> PointF(source.centerX.toFloat(), source.centerY.toFloat())
            is PowerButtonReveal ->
                when (rotation) {
                    RotationUtils.ROTATION_NONE -> PointF(width, source.powerButtonY)
                    RotationUtils.ROTATION_LANDSCAPE -> PointF(source.powerButtonY, 0f)
                    else -> PointF(width - source.powerButtonY, height)
                }
            else -> PointF(width / 2f, height)
        }

    companion object {
        const val DURATION = 950L
        internal const val SETTLE_AMOUNT = 0.88f

        fun handoff(amount: Float): Float =
            ((amount - SETTLE_AMOUNT) / (1f - SETTLE_AMOUNT)).coerceIn(0f, 1f)
    }
}

internal class LiquidGlassRevealRenderer {

    private val shader = RuntimeShader(SHADER)
    private val paint = Paint().apply { shader = this@LiquidGlassRevealRenderer.shader }
    private val blank = bitmapShader(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
    private val clearMatrix = Matrix()
    private val frostedMatrix = Matrix()
    private var wallpaper: LiquidGlassWallpaper? = null
    private var clear = blank
    private var frosted = blank
    private var placedWidth = 0f
    private var placedHeight = 0f
    private var placedZoom: LiquidGlassWallpaperZoom? = null
    private var placedScale = 1f

    init {
        shader.setInputShader("subject", blank)
        setWallpaper(null)
    }

    fun setWallpaper(value: LiquidGlassWallpaper?) {
        wallpaper = value
        clear = value?.let { bitmapShader(it.clear) } ?: blank
        frosted = value?.let { bitmapShader(it.frosted) } ?: blank
        placedZoom = null
        shader.setInputShader("wallpaper", clear)
        shader.setInputShader("frosted", frosted)
    }

    fun draw(canvas: Canvas, width: Float, height: Float) {
        shader.setFloatUniform("hasSubject", 0f)
        canvas.drawRect(0f, 0f, width, height, paint)
    }

    fun createSubjectEffect(): RenderEffect {
        shader.setFloatUniform("hasSubject", 1f)
        return RenderEffect.createRuntimeShaderEffect(shader, "subject")
    }

    fun update(
        amount: Float,
        width: Float,
        height: Float,
        density: Float,
        origin: PointF,
        showWallpaper: Boolean,
        zoom: LiquidGlassWallpaperZoom,
        scale: Float,
        dimColor: Int,
        dimAlpha: Float,
    ) {
        val material = wallpaper?.takeIf { showWallpaper }
        if (material != null) placeWallpaper(material, width, height, zoom, scale)

        val far =
            hypot(max(origin.x, width - origin.x), max(origin.y, height - origin.y))
        val time = acos(1f - 2f * amount.coerceIn(0f, 1f)) / PI.toFloat()
        val radius = far * (0.1f + 3.2f * time.pow(1.2f))
        val spread = (radius / far).coerceIn(0f, 1f)
        val settle = (1f - time / SETTLE_TIME).coerceAtLeast(0f).pow(2f)
        val relax = 1f - smoothstep(0.45f, SETTLE_TIME, time)
        val jelly = 0.12f + 0.88f * (1f - spread).pow(0.9f)
        val bevel = min(radius * 0.2f, 30f * density)
        val phase = spread * 6.2f

        with(shader) {
            setFloatUniform("origin", origin.x, origin.y)
            setFloatUniform("radius", radius)
            setFloatUniform("bevel", max(bevel, 1f))
            setFloatUniform(
                "lobes",
                0.085f * jelly * cos(0.7f + phase * 0.45f),
                0.085f * jelly * sin(0.7f + phase * 0.45f),
                0.05f * jelly * cos(2.1f - phase * 0.8f),
                0.05f * jelly * sin(2.1f - phase * 0.8f),
            )
            setFloatUniform(
                "ridges",
                0.017f * jelly * cos(phase * 1.3f),
                0.017f * jelly * sin(phase * 1.3f),
            )
            setFloatUniform("zoom", 1f / (1f + 0.9f * settle.pow(1.5f)))
            setFloatUniform("stretch", 0.95f * relax)
            setFloatUniform("stretchBand", 0.5f + 0.3f * (1f - spread))
            setFloatUniform("refraction", bevel * 0.22f)
            setFloatUniform("ripple", bevel * 0.05f * settle)
            setFloatUniform("phase", phase * 1.6f)
            setFloatUniform("dispersion", 0.005f * relax.pow(0.6f))
            setFloatUniform("frost", (1f - time / FROST_TIME).coerceAtLeast(0f) * 0.7f)
            setFloatUniform("glow", 26f * density)
            setFloatUniform("rim", 1.6f * density)
            setFloatUniform("appear", (amount / 0.012f).coerceIn(0f, 1f))
            setFloatUniform("hasWallpaper", if (material != null) 1f else 0f)
            setFloatUniform(
                "fade",
                1f - LiquidGlassReveal.handoff(amount),
            )
            setFloatUniform(
                "dim",
                Color.red(dimColor) / 255f,
                Color.green(dimColor) / 255f,
                Color.blue(dimColor) / 255f,
                dimAlpha.coerceIn(0f, 1f),
            )
        }
    }

    private fun placeWallpaper(
        material: LiquidGlassWallpaper,
        width: Float,
        height: Float,
        zoom: LiquidGlassWallpaperZoom,
        scale: Float,
    ) {
        if (
            placedWidth == width &&
                placedHeight == height &&
                placedZoom == zoom &&
                placedScale == scale
        ) {
            return
        }
        placedWidth = width
        placedHeight = height
        placedZoom = zoom
        placedScale = scale
        clear.place(clearMatrix, material.clear, width, height, zoom, scale)
        frosted.place(frostedMatrix, material.frosted, width, height, zoom, scale)
        shader.setInputShader("wallpaper", clear)
        shader.setInputShader("frosted", frosted)
    }

    private fun smoothstep(start: Float, end: Float, value: Float): Float {
        val x = ((value - start) / (end - start)).coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    private fun BitmapShader.place(
        matrix: Matrix,
        bitmap: Bitmap,
        width: Float,
        height: Float,
        zoom: LiquidGlassWallpaperZoom,
        scale: Float,
    ) {
        matrix.setScale(width / bitmap.width, height / bitmap.height)
        matrix.postScale(scale, scale, width / 2f, height / 2f)
        matrix.postScale(zoom.scale, zoom.scale, zoom.pivotX, zoom.pivotY)
        setLocalMatrix(matrix)
    }

    private fun bitmapShader(bitmap: Bitmap) =
        BitmapShader(bitmap, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply {
            setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        }

    private companion object {
        const val SETTLE_TIME = 0.7f
        const val FROST_TIME = 0.22f

        const val SHADER =
            """
            uniform shader wallpaper;
            uniform shader frosted;
            uniform shader subject;
            uniform float2 origin;
            uniform float radius;
            uniform float bevel;
            uniform float4 lobes;
            uniform float2 ridges;
            uniform float zoom;
            uniform float stretch;
            uniform float stretchBand;
            uniform float refraction;
            uniform float ripple;
            uniform float phase;
            uniform float dispersion;
            uniform float frost;
            uniform float glow;
            uniform float rim;
            uniform float appear;
            uniform float hasWallpaper;
            uniform float hasSubject;
            uniform float fade;
            uniform float4 dim;

            float2 turn(float2 a, float2 b) {
                return float2(a.x * b.x - a.y * b.y, a.x * b.y + a.y * b.x);
            }

            float3 highlight(float3 gap, float facing) {
                float3 line = smoothstep(float3(-2.4 * rim), float3(-0.6 * rim), gap)
                    * (1.0 - smoothstep(float3(-0.6 * rim), float3(0.4 * rim), gap));
                float sheen = 0.04 + 0.5 * pow(abs(facing), 3.0);
                return line * sheen;
            }

            half4 main(float2 position) {
                float2 offset = position - origin;
                float reach = max(length(offset), 0.001);
                float2 ray = offset / reach;
                float2 ray2 = turn(ray, ray);
                float2 ray3 = turn(ray2, ray);
                float2 ray5 = turn(ray3, ray2);
                float swell = dot(ray2, lobes.xy) + dot(ray3, lobes.zw) + dot(ray5, ridges);
                float slope = 2.0 * dot(float2(-ray2.y, ray2.x), lobes.xy)
                    + 3.0 * dot(float2(-ray3.y, ray3.x), lobes.zw)
                    + 5.0 * dot(float2(-ray5.y, ray5.x), ridges);
                float edge = radius * (1.0 + swell);
                float2 normal = normalize(ray
                    - float2(-ray.y, ray.x) * slope * radius / max(reach, edge * 0.5));
                float gap = (reach - edge) * dot(normal, ray);
                half4 settled = half4(0.0);
                if (hasSubject > 0.5) {
                    settled = subject.eval(position) * half(1.0 - fade);
                    if (gap >= 0.8) return settled;
                }
                if (gap > glow * 5.0) {
                    return half4(0.0, 0.0, 0.0, 1.0) * half(fade);
                }
                float inside = 1.0 - smoothstep(-0.8, 0.8, gap);

                float depth = max(-gap, 0.0) / bevel;
                float lens = 1.0 - min(depth, 1.0);
                float dome = 1.0 - sqrt(max(1.0 - lens * lens, 0.0));
                float wave = sin(depth * 4.4 - phase) * exp(-depth * 0.85) * (1.0 - dome);
                float2 bend = normal * (refraction * dome + ripple * wave);
                float facing = dot(normal, float2(-0.55, -0.835));
                float3 shine = highlight(gap + rim * float3(0.9, 0.0, -0.9), facing) * appear;

                if (hasWallpaper < 0.5) {
                    float shade = max(1.0 - inside, inside * dome * 0.55);
                    float3 color = shine * inside;
                    float alpha = max(shade, max(color.r, max(color.g, color.b)));
                    return half4(half3(color), half(alpha)) * half(fade);
                }

                float spot = reach / max(edge, 0.001);
                float streak = clamp((spot - 1.0 + stretchBand) / stretchBand, 0.0, 1.0);
                float smear = (1.0 - pow(1.0 - streak, 5.0)) * 0.2;
                float pull = (1.0 - stretchBand)
                    + stretchBand * mix(streak, smear, stretch);
                float sampled = (spot < 1.0 - stretchBand ? spot : pull) * edge * zoom;
                float2 base = origin + ray * sampled;
                float cover = 0.0;
                if (hasSubject > 0.5) {
                    cover = float(subject.eval(base - bend).a) * inside * appear;
                    if (cover <= 0.0) return settled;
                }
                float3 halo = float3(0.0);
                if (inside < 1.0) {
                    float spill = exp(-max(gap, 0.0) / glow) * 0.05 * appear;
                    halo = float3(frosted.eval(base - normal * refraction).rgb)
                        * spill * (1.0 - dim.a);
                    if (inside <= 0.0) {
                        return half4(half3(halo), 1.0) * half(fade);
                    }
                }

                float2 split = ray * sampled * dispersion * (0.15 + streak * streak * stretch * 1.6)
                    + bend * 0.14;
                float3 sharp = float3(
                    wallpaper.eval(base - bend - split).r,
                    wallpaper.eval(base - bend).g,
                    wallpaper.eval(base - bend + split).b);
                float3 color = sharp;
                if (frost + dome > 0.004) {
                    float3 soft = float3(
                        frosted.eval(base - bend - split).r,
                        frosted.eval(base - bend).g,
                        frosted.eval(base - bend + split).b);
                    float haze = clamp(frost + 0.5 * dome * dome, 0.0, 1.0);
                    color = mix(sharp, soft, haze);
                    color *= 1.0 - 0.12 * smoothstep(0.15, 0.75, dome) * (1.0 - abs(facing));
                    color += soft * dome * 0.3 * max(facing, 0.0);
                }
                color = mix(color, dim.rgb, dim.a);
                color += shine * 0.2;
                if (hasSubject > 0.5) {
                    float3 cut = clamp(color, 0.0, 1.0) * appear * cover;
                    return settled + half4(half3(cut), half(cover)) * half(fade);
                }
                color = mix(halo, clamp(color, 0.0, 1.0) * appear, inside);
                return half4(half3(color), 1.0) * half(fade);
            }
            """
    }
}
