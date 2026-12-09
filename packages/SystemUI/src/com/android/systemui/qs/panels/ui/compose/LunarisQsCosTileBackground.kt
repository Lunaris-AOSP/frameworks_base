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

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal val LocalLunarisQsCosTileBackground = staticCompositionLocalOf { false }

@Composable
internal fun Modifier.lunarisQsCosTileBorder(
    shape: RoundedCornerShape,
    enabled: Boolean = LocalLunarisQsCosTileBackground.current,
    verticalSlider: Boolean = false,
    trackInsideCornerSize: Dp = 0.dp,
    horizontalGap: (DrawScope.() -> ClosedFloatingPointRange<Float>)? = null,
    fluidFillPath: Path? = null,
): Modifier {
    if (!enabled) return this
    val path = remember { Path() }

    return drawWithCache {
        val strokeWidth = 0.5.dp.toPx().coerceAtMost(size.minDimension)
        val featherWidth = (strokeWidth + 1f).coerceAtMost(size.minDimension)
        val inset = featherWidth / 2f
        val brush = Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.45f),
            0.45f to Color.White.copy(alpha = 0.45f),
            1f to Color.White.copy(alpha = 0.03f),
            start = if (verticalSlider) Offset(size.width, 0f) else Offset.Zero,
            end = if (verticalSlider) Offset.Zero else Offset(0f, size.height),
        )
        val stroke = Stroke(width = strokeWidth)
        val feather = Stroke(width = featherWidth)
        var cachedOuter: RoundRect? = null
        var cachedUniform = true
        var cachedTl = CornerRadius.Zero
        fun CornerRadius.insetRadius() =
            CornerRadius((x - inset).coerceAtLeast(0f), (y - inset).coerceAtLeast(0f))
        fun DrawScope.drawBorder(outer: RoundRect) {
            if (outer.width <= inset * 2 || outer.height <= inset * 2) return
            if (outer != cachedOuter) {
                cachedOuter = outer
                val tl = outer.topLeftCornerRadius.insetRadius()
                val tr = outer.topRightCornerRadius.insetRadius()
                val br = outer.bottomRightCornerRadius.insetRadius()
                val bl = outer.bottomLeftCornerRadius.insetRadius()
                cachedTl = tl
                cachedUniform = tl == tr && tr == br && br == bl
                if (!cachedUniform) {
                    path.rewind()
                    path.addRoundRect(
                        RoundRect(
                            left = outer.left + inset,
                            top = outer.top + inset,
                            right = outer.right - inset,
                            bottom = outer.bottom - inset,
                            topLeftCornerRadius = tl,
                            topRightCornerRadius = tr,
                            bottomRightCornerRadius = br,
                            bottomLeftCornerRadius = bl,
                        )
                    )
                }
            }
            if (cachedUniform) {
                val rectTopLeft = Offset(outer.left + inset, outer.top + inset)
                val rectSize = Size(outer.width - 2 * inset, outer.height - 2 * inset)
                drawRoundRect(
                    brush = brush,
                    topLeft = rectTopLeft,
                    size = rectSize,
                    cornerRadius = cachedTl,
                    alpha = 0.18f,
                    style = feather,
                )
                drawRoundRect(
                    brush = brush,
                    topLeft = rectTopLeft,
                    size = rectSize,
                    cornerRadius = cachedTl,
                    style = stroke,
                )
            } else {
                drawPath(path, brush, alpha = 0.18f, style = feather)
                drawPath(path, brush, style = stroke)
            }
        }
        onDrawWithContent {
            drawContent()
            if (strokeWidth > 0f) {
                val gap = horizontalGap?.invoke(this)
                val outline = shape.createOutline(size, layoutDirection, this)
                val outer = (outline as? Outline.Rounded)?.roundRect
                    ?: RoundRect(0f, 0f, size.width, size.height)
                if (gap == null) {
                    drawBorder(outer)
                } else {
                    val endRadius = outer.topLeftCornerRadius.x
                    val insideRadius = trackInsideCornerSize.toPx()
                    fun drawSegment(left: Float, right: Float, outerAtLeft: Boolean) {
                        val width = right - left
                        if (width <= 0f) return
                        val activeSide = outerAtLeft == (layoutDirection == LayoutDirection.Ltr)
                        if (fluidFillPath != null && activeSide) {
                            clipRect(left = left, right = right) {
                                clipPath(fluidFillPath) { drawBorder(outer) }
                            }
                            return
                        }
                        val scale = (width / (endRadius + insideRadius)).coerceAtMost(1f)
                        val end = CornerRadius(endRadius * scale)
                        val inside = CornerRadius(insideRadius * scale)
                        val startCorner = if (outerAtLeft) end else inside
                        val endCorner = if (outerAtLeft) inside else end
                        drawBorder(
                            RoundRect(
                                left = left,
                                top = 0f,
                                right = right,
                                bottom = size.height,
                                topLeftCornerRadius = startCorner,
                                topRightCornerRadius = endCorner,
                                bottomRightCornerRadius = endCorner,
                                bottomLeftCornerRadius = startCorner,
                            )
                        )
                    }
                    drawSegment(0f, gap.start.coerceIn(0f, size.width), true)
                    drawSegment(gap.endInclusive.coerceIn(0f, size.width), size.width, false)
                }
            }
        }
    }
}
