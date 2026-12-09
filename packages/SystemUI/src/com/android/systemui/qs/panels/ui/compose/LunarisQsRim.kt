/*
 * Copyright (C) 2024-2026 Lunaris AOSP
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

package com.android.systemui.qs.panels.ui.compose

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.SweepGradient
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.android.internal.graphics.ColorUtils
import com.android.systemui.qs.panels.shared.model.LunarisQsRimOption as Option
import com.android.systemui.qs.panels.shared.model.LunarisQsRimSettings
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val NoRim = LunarisQsRimSettings()
private val CustomRimShapes = Array(65) { RoundedCornerShape(it.dp) }

internal val LocalLunarisQsRim = staticCompositionLocalOf { NoRim }

@Composable
internal fun lunarisQsRim(enabled: Boolean = true): LunarisQsRimSettings =
    if (enabled && !LocalLunarisQsCosTileBackground.current) LocalLunarisQsRim.current else NoRim

internal val LunarisQsRimSettings.hasCustomRadius: Boolean
    get() = enabled && cornerRadiusDp >= 0

internal fun LunarisQsRimSettings.surfaceShape(shape: RoundedCornerShape): RoundedCornerShape =
    if (hasCustomRadius) {
        val radius = cornerRadiusDp
        if (radius in CustomRimShapes.indices) CustomRimShapes[radius]
        else RoundedCornerShape(radius.dp)
    } else {
        shape
    }

@Composable
internal fun Modifier.lunarisQsRim(
    settings: LunarisQsRimSettings,
    shape: RoundedCornerShape,
    alpha: Float = 1f,
    rotationOffset: Int = 0,
    horizontalGap: (DrawScope.() -> ClosedFloatingPointRange<Float>)? = null,
    squishiness: (() -> Float)? = null,
    trackInsideCornerSize: Dp = 0.dp,
    fluidFillPath: ComposePath? = null,
): Modifier {
    if (!settings.enabled || settings[Option.INTENSITY] == 0) return this
    val painter = remember(settings, rotationOffset) { LunarisQsRimPainter(settings, rotationOffset) }
    val startPainter =
        remember(settings, rotationOffset) { LunarisQsRimPainter(settings, rotationOffset) }
    val endPainter =
        remember(settings, rotationOffset) { LunarisQsRimPainter(settings, rotationOffset) }
    val radii = remember { FloatArray(8) }
    val segmentRadii = remember { FloatArray(8) }
    return drawWithContent {
        drawContent()
        val height =
            squishiness?.let { (size.height * it()).roundToInt().toFloat() } ?: size.height
        val top = if (squishiness != null) ((size.height - height).toInt() / 2).toFloat() else 0f
        val outline = shape.createOutline(Size(size.width, height), layoutDirection, this)
        if (outline is Outline.Rounded) {
            with(outline.roundRect) {
                radii[0] = topLeftCornerRadius.x
                radii[1] = topLeftCornerRadius.y
                radii[2] = topRightCornerRadius.x
                radii[3] = topRightCornerRadius.y
                radii[4] = bottomRightCornerRadius.x
                radii[5] = bottomRightCornerRadius.y
                radii[6] = bottomLeftCornerRadius.x
                radii[7] = bottomLeftCornerRadius.y
            }
        } else {
            radii.fill(0f)
        }
        val gap = horizontalGap?.invoke(this)
        if (gap == null) {
            painter.drawInScope(this, top, height, radii, alpha)
        } else {
            val endRadius = radii[0]
            val insideRadius = trackInsideCornerSize.toPx()
            fun drawSegment(
                segmentPainter: LunarisQsRimPainter,
                left: Float,
                right: Float,
                outerAtLeft: Boolean,
            ) {
                val width = right - left
                if (width <= 0f) return
                val activeSide = outerAtLeft == (layoutDirection == LayoutDirection.Ltr)
                if (fluidFillPath != null && activeSide) {
                    clipRect(left = left, right = right) {
                        clipPath(fluidFillPath) { painter.drawInScope(this, top, height, radii, alpha) }
                    }
                    return
                }
                val scale = (width / (endRadius + insideRadius)).coerceAtMost(1f)
                val end = endRadius * scale
                val inside = insideRadius * scale
                val startCorner = if (outerAtLeft) end else inside
                val endCorner = if (outerAtLeft) inside else end
                segmentRadii[0] = startCorner
                segmentRadii[1] = startCorner
                segmentRadii[2] = endCorner
                segmentRadii[3] = endCorner
                segmentRadii[4] = endCorner
                segmentRadii[5] = endCorner
                segmentRadii[6] = startCorner
                segmentRadii[7] = startCorner
                drawIntoCanvas {
                    segmentPainter.draw(
                        it.nativeCanvas, left, top, width, height, segmentRadii, density, alpha,
                    )
                }
            }
            drawSegment(startPainter, 0f, gap.start.coerceIn(0f, size.width), true)
            drawSegment(endPainter, gap.endInclusive.coerceIn(0f, size.width), size.width, false)
        }
    }
}

private fun LunarisQsRimPainter.drawInScope(
    scope: DrawScope,
    top: Float,
    height: Float,
    radii: FloatArray,
    alpha: Float,
) = with(scope) {
    drawIntoCanvas {
        this@drawInScope.draw(it.nativeCanvas, 0f, top, size.width, height, radii, density, alpha)
    }
}

internal class LunarisQsRimPainter @JvmOverloads constructor(
    private val settings: LunarisQsRimSettings,
    private val rotationOffset: Int = 0,
) {
    private val intensity = settings[Option.INTENSITY] / 100f
    private val edgeWidthDp = settings[Option.THICKNESS] / 10f
    private val glowDepthDp = settings[Option.GLOW_DEPTH] / 10f
    private val glowOpacity = settings[Option.GLOW_OPACITY] / 100f
    private val insetDp = settings[Option.INSET] / 10f
    private val startColor = settings[Option.START_COLOR]
    private val colorMode = settings[Option.COLOR_MODE]
    private val spread = settings[Option.SPREAD]
    private val shaderDependsOnSize =
        colorMode == Option.LINEAR || colorMode == Option.SWEEP || spread != 360
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sweepMatrix = Matrix()
    private val cachedRadii = FloatArray(8)
    private val contourRadii = FloatArray(8)
    private var effect: RuntimeShader? = null
    private var shaderInitialized = false
    private var clipSegments: ClipSegments? = null
    private var clipActive = false
    private var cachedWidth = -1f
    private var cachedHeight = -1f
    private var cachedDensity = -1f

    @JvmOverloads
    fun draw(
        canvas: Canvas,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        radii: FloatArray,
        density: Float,
        alpha: Float,
        outlineClip: Path? = null,
    ) {
        if (!canvas.isHardwareAccelerated) return

        if (width <= 0f || height <= 0f || alpha <= 0f || intensity == 0f ||
            (edgeWidthDp == 0f && (glowDepthDp == 0f || glowOpacity == 0f))
        ) {
            return
        }

        val shader = effect ?: createEffect().also {
            effect = it
            paint.shader = it
        }
        val sizeChanged = width != cachedWidth || height != cachedHeight
        if (sizeChanged) {
            cachedWidth = width
            cachedHeight = height
            shader.setFloatUniform("tileSize", width, height)
        }
        if (!shaderInitialized || (sizeChanged && shaderDependsOnSize)) {
            shaderInitialized = true
            shader.setInputShader("rimColor", createShader(width, height))
        }
        val geometryChanged =
            sizeChanged || density != cachedDensity || !radii.contentEquals(cachedRadii)
        if (geometryChanged) {
            cachedDensity = density
            radii.copyInto(cachedRadii)
            updateGeometry(shader, width, height, density)
        }

        val drawPath = if (outlineClip == null) {
            if (clipActive) shader.setFloatUniform("clipCount", 0f)
            clipActive = false
            path
        } else {
            val segments = clipSegments ?: ClipSegments().also { clipSegments = it }
            segments.update(shader, outlineClip, left, top, width, height, force = !clipActive)
            clipActive = true
            null
        }

        paint.alpha = (255f * alpha * intensity).roundToInt().coerceIn(0, 255)
        val save = canvas.save()
        try {
            canvas.translate(left, top)
            if (drawPath != null) {
                canvas.drawPath(drawPath, paint)
            } else {
                canvas.drawRect(0f, 0f, width, height, paint)
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }

    private fun createEffect() = RuntimeShader(GLOW_SHADER).apply {
        setFloatUniform(
            "sideOpacity",
            settings[Option.TOP_OPACITY] / 100f,
            settings[Option.BOTTOM_OPACITY] / 100f,
            settings[Option.SIDE_OPACITY] / 100f,
        )
        setFloatUniform(
            "cornerTaper",
            settings[Option.CORNER_WIDTH] / 100f,
            settings[Option.CORNER_OPACITY] / 100f,
            settings[Option.CORNER_TAPER] / 10f,
        )
        val angle = Math.toRadians(rotationOffset.toDouble())
        setFloatUniform("opacityYAxis", -sin(angle).toFloat(), cos(angle).toFloat())
        setFloatUniform("clipCount", 0f)
        setFloatUniform("clipEdges", EmptyClipEdges)
    }

    private fun updateGeometry(shader: RuntimeShader, width: Float, height: Float, density: Float) {
        val half = minOf(width, height) / 2f
        val inset = (insetDp * density).coerceAtMost((half - 0.5f).coerceAtLeast(0f))
        val edgeWidth = (edgeWidthDp * density).coerceAtMost(half - inset)
        val glowDepth = if (glowOpacity > 0f) {
            (glowDepthDp * density).coerceAtMost(half - inset)
        } else {
            0f
        }
        val profileDepth = maxOf(edgeWidth, glowDepth)
        val radiusScale = minOf(
            1f,
            width / (cachedRadii[0] + cachedRadii[2]),
            width / (cachedRadii[4] + cachedRadii[6]),
            height / (cachedRadii[1] + cachedRadii[7]),
            height / (cachedRadii[3] + cachedRadii[5]),
        )
        shader.setFloatUniform(
            "cornerRadii",
            cachedRadii[0] * radiusScale,
            cachedRadii[2] * radiusScale,
            cachedRadii[4] * radiusScale,
            cachedRadii[6] * radiusScale,
        )
        shader.setFloatUniform("profile", inset, edgeWidth, glowDepth, glowOpacity)

        path.rewind()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRect(0f, 0f, width, height, Path.Direction.CW)
        val transparentInset = inset + profileDepth + 1f
        if (transparentInset < half) addContour(width, height, radiusScale, transparentInset)
    }

    private fun addContour(width: Float, height: Float, radiusScale: Float, inset: Float) {
        cachedRadii.forEachIndexed { index, radius ->
            contourRadii[index] = (radius * radiusScale - inset).coerceAtLeast(0f)
        }
        path.addRoundRect(
            inset, inset, width - inset, height - inset, contourRadii, Path.Direction.CW,
        )
    }

    private class ClipSegments {
        private val edges = FloatArray(MAX_CLIP_EDGES * 4)
        private var generation = -1
        private var originX = Float.NaN
        private var originY = Float.NaN
        private var cachedWidth = -1f
        private var cachedHeight = -1f

        fun update(
            shader: RuntimeShader,
            clip: Path,
            left: Float,
            top: Float,
            width: Float,
            height: Float,
            force: Boolean,
        ) {
            if (!force && clip.generationId == generation && left == originX && top == originY &&
                width == cachedWidth && height == cachedHeight
            ) {
                return
            }
            generation = clip.generationId
            originX = left
            originY = top
            cachedWidth = width
            cachedHeight = height

            var tolerance = 0.25f
            var count: Int
            do {
                count = collect(clip.approximate(tolerance), left, top, width, height)
                tolerance *= 2f
            } while (count > MAX_CLIP_EDGES && tolerance <= 8f)
            shader.setFloatUniform("clipEdges", edges)
            shader.setFloatUniform("clipCount", count.coerceAtMost(MAX_CLIP_EDGES).toFloat())
        }

        private fun collect(
            points: FloatArray,
            left: Float,
            top: Float,
            width: Float,
            height: Float,
        ): Int {
            var count = 0
            for (i in 3 until points.size step 3) {
                if (points[i - 3] == points[i]) continue

                val x0 = points[i - 2] - left
                val y0 = points[i - 1] - top
                val x1 = points[i + 1] - left
                val y1 = points[i + 2] - top
                if ((x0 == x1 && (x0 == 0f || x0 == width)) ||
                    (y0 == y1 && (y0 == 0f || y0 == height)) ||
                    (x0 == x1 && y0 == y1)
                ) {
                    continue
                }
                if (count == MAX_CLIP_EDGES) return count + 1

                val offset = count * 4
                edges[offset] = x0
                edges[offset + 1] = y0
                edges[offset + 2] = x1
                edges[offset + 3] = y1
                count++
            }
            return count
        }
    }

    private fun createShader(width: Float, height: Float): Shader {
        val end = settings[Option.END_COLOR]
        val midpoint = settings[Option.GRADIENT_MIDPOINT] / 100f
        val rotation = settings[Option.GRADIENT_DIRECTION] + rotationOffset
        val color = when (colorMode) {
            Option.LINEAR -> {
                val angle = Math.toRadians(rotation.toDouble())
                val x = cos(angle).toFloat()
                val y = sin(angle).toFloat()
                val extent = (abs(width * x) + abs(height * y)) / 2f
                val cx = width / 2f
                val cy = height / 2f
                LinearGradient(
                    cx - x * extent, cy - y * extent, cx + x * extent, cy + y * extent,
                    intArrayOf(startColor, ColorUtils.blendARGB(startColor, end, 0.5f), end),
                    floatArrayOf(0f, midpoint, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            Option.SWEEP ->
                sweep(width, height, rotation, intArrayOf(startColor, end, startColor),
                    floatArrayOf(0f, midpoint, 1f))
            else -> null
        }
        val fill =
            color ?: LinearGradient(0f, 0f, 1f, 0f, startColor, startColor, Shader.TileMode.CLAMP)
        if (spread == 360) return fill
        val halfSpread = spread / 720f
        val arcStart = 0.5f - halfSpread
        val arcEnd = 0.5f + halfSpread
        val edgeFade = minOf(halfSpread / 2f, 10f / 360f, arcStart)
        val mask =
            sweep(
                width,
                height,
                settings[Option.DIRECTION] + rotationOffset - 180,
                intArrayOf(0, 0, Color.WHITE, Color.WHITE, 0, 0),
                floatArrayOf(0f, arcStart, arcStart + edgeFade, arcEnd - edgeFade, arcEnd, 1f),
            )
        return ComposeShader(fill, mask, PorterDuff.Mode.DST_IN)
    }

    private fun sweep(
        width: Float,
        height: Float,
        rotation: Int,
        colors: IntArray,
        stops: FloatArray,
    ): SweepGradient =
        SweepGradient(0f, 0f, colors, stops).apply {
            sweepMatrix.setRotate(rotation.toFloat())
            sweepMatrix.postScale(width / 2f, height / 2f)
            sweepMatrix.postTranslate(width / 2f, height / 2f)
            setLocalMatrix(sweepMatrix)
        }

    private companion object {
        const val MAX_CLIP_EDGES = 32
        val EmptyClipEdges = FloatArray(MAX_CLIP_EDGES * 4)

        const val GLOW_SHADER = """
            uniform shader rimColor;
            uniform float2 tileSize;
            uniform float4 cornerRadii;
            uniform float4 profile;
            uniform float3 sideOpacity;
            uniform float2 opacityYAxis;
            uniform float3 cornerTaper;
            uniform float clipCount;
            uniform float4 clipEdges[$MAX_CLIP_EDGES];

            float highlight(float depth, float width, float peak, float falloff) {
                if (width <= 0.0) return 0.0;
                float t = depth / width;
                float rising = clamp(t / peak, 0.0, 1.0);
                float falling = clamp((1.0 - t) / (1.0 - peak), 0.0, 1.0);
                return rising * (2.0 - rising) * pow(falling, falloff);
            }

            half4 main(float2 point) {
                float2 centerPoint = point - tileSize * 0.5;
                float2 side = tileSize * 0.5 - abs(centerPoint);
                float depth = min(side.x, side.y);
                float faceBlend = smoothstep(-1.0, 1.0, side.x - side.y);
                float2 normal = float2(
                    sign(centerPoint.x) * (1.0 - faceBlend),
                    sign(centerPoint.y) * faceBlend
                );
                float curved = 0.0;

                for (int i = 0; i < 4; ++i) {
                    float radius = cornerRadii[i];
                    float2 outward = float2(
                        i == 0 || i == 3 ? -1.0 : 1.0,
                        i < 2 ? -1.0 : 1.0
                    );
                    float2 delta = centerPoint - outward * (tileSize * 0.5 - radius);
                    float2 quadrant = delta * outward;
                    if (radius > 0.0 && quadrant.x > 0.0 && quadrant.y > 0.0) {
                        float lengthToCenter = length(delta);
                        float arcDepth = radius - lengthToCenter;
                        if (arcDepth < depth) {
                            depth = arcDepth;
                            normal = delta / lengthToCenter;
                            curved = 1.0;
                        }
                    }
                }

                if (clipCount > 0.0) {
                    for (int i = 0; i < $MAX_CLIP_EDGES; ++i) {
                        if (float(i) < clipCount) {
                            float4 edge = clipEdges[i];
                            float2 segment = edge.zw - edge.xy;
                            float2 fromEdge = point - edge.xy;
                            float t = clamp(dot(fromEdge, segment) / dot(segment, segment), 0.0, 1.0);
                            float2 toEdge = segment * t - fromEdge;
                            float distance = length(toEdge);
                            if (distance < depth) {
                                depth = distance;
                                normal = toEdge / max(distance, 0.001);
                                curved = 1.0;
                            }
                        }
                    }
                }

                depth -= profile.x;
                float limit = max(profile.y, profile.z);
                if (depth <= 0.0 || depth >= limit) return half4(0.0);

                float corner = curved * pow(clamp(2.0 * abs(normal.x * normal.y), 0.0, 1.0), cornerTaper.z);
                float widthScale = mix(1.0, cornerTaper.x, corner);
                float edge = highlight(depth, profile.y * widthScale, 0.5, 0.8);
                float glow = highlight(depth, profile.z * widthScale, 0.08, 2.2) * profile.w;
                float luminance = 1.0 - (1.0 - edge) * (1.0 - glow);
                float vertical = dot(normal, opacityYAxis);
                float faceOpacity = vertical < 0.0 ? sideOpacity.x : sideOpacity.y;
                float opacity = mix(sideOpacity.z, faceOpacity, min(abs(vertical), 1.0));
                return rimColor.eval(point)
                    * half(luminance * opacity * mix(1.0, cornerTaper.y, corner));
            }
        """
    }
}
