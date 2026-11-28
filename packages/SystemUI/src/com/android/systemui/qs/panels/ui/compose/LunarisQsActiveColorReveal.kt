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

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.hypot

private const val ACTIVE_REVEAL_STIFFNESS = 320f
private const val ACTIVE_REVEAL_VISIBILITY_THRESHOLD = 0.001f
private const val ACTIVE_REVEAL_MIN_VISIBLE = 0.001f
internal const val ACTIVE_REVEAL_FULL_THRESHOLD = 0.999f

@Composable
internal fun animateLunarisQsActiveReveal(
    active: Boolean,
    label: String = "LunarisQsActiveReveal",
): State<Float> =
    animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec =
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = ACTIVE_REVEAL_STIFFNESS,
            ),
        visibilityThreshold = ACTIVE_REVEAL_VISIBILITY_THRESHOLD,
        label = label,
    )

internal fun Modifier.lunarisQsActiveColorReveal(
    brush: Brush,
    shape: Shape,
    progress: () -> Float,
    insetWidth: Dp = 0.dp,
    skipWhenFull: Boolean = false,
): Modifier = drawWithCache {
    val insetPx = insetWidth.toPx().coerceIn(0f, size.minDimension / 2f)
    val contentWidth = size.width - insetPx * 2f
    val contentHeight = size.height - insetPx * 2f
    if (contentWidth <= 0f || contentHeight <= 0f) {
        return@drawWithCache onDrawBehind {}
    }

    val outline = shape.createOutline(size, layoutDirection, this)
    var cachedClipPath: Path? = null
    val roundRect: RoundRect?
    val maxRadius: Float

    if (insetPx > 0f) {
        val outer =
            (outline as? Outline.Rounded)?.roundRect
                ?: RoundRect(0f, 0f, size.width, size.height)
        fun CornerRadius.insetRadius() =
            CornerRadius((x - insetPx).coerceAtLeast(0f), (y - insetPx).coerceAtLeast(0f))
        val insetRect =
            RoundRect(
                left = insetPx,
                top = insetPx,
                right = size.width - insetPx,
                bottom = size.height - insetPx,
                topLeftCornerRadius = outer.topLeftCornerRadius.insetRadius(),
                topRightCornerRadius = outer.topRightCornerRadius.insetRadius(),
                bottomRightCornerRadius = outer.bottomRightCornerRadius.insetRadius(),
                bottomLeftCornerRadius = outer.bottomLeftCornerRadius.insetRadius(),
            )
        roundRect = insetRect
        maxRadius = roundRectCircumradius(insetRect)
    } else {
        when (outline) {
            is Outline.Rounded -> {
                roundRect = outline.roundRect
                maxRadius = roundRectCircumradius(outline.roundRect)
            }
            is Outline.Rectangle -> {
                roundRect = RoundRect(outline.rect, CornerRadius.Zero)
                maxRadius = hypot(size.width / 2f, size.height / 2f) + 1f
            }
            is Outline.Generic -> {
                roundRect = null
                maxRadius = hypot(size.width / 2f, size.height / 2f) + 1f
            }
        }
    }

    val uniformCorner =
        roundRect?.let { r ->
            if (
                r.topLeftCornerRadius == r.topRightCornerRadius &&
                    r.topRightCornerRadius == r.bottomRightCornerRadius &&
                    r.bottomRightCornerRadius == r.bottomLeftCornerRadius
            ) {
                r.topLeftCornerRadius
            } else {
                null
            }
        }
    val rectTopLeft = roundRect?.let { Offset(it.left, it.top) }
    val rectSize = roundRect?.let { androidx.compose.ui.geometry.Size(it.width, it.height) }

    fun getClipPath(): Path {
        cachedClipPath?.let { return it }
        val built = Path().apply {
            if (roundRect != null) {
                addRoundRect(roundRect)
            } else if (outline is Outline.Generic) {
                addPath(outline.path)
            }
        }
        cachedClipPath = built
        return built
    }

    val center = Offset(size.width / 2f, size.height / 2f)
    onDrawBehind {
        val p = progress().coerceIn(0f, 1f)
        if (p <= ACTIVE_REVEAL_MIN_VISIBLE) return@onDrawBehind
        if (p >= ACTIVE_REVEAL_FULL_THRESHOLD) {
            if (skipWhenFull) return@onDrawBehind
            if (uniformCorner != null && rectTopLeft != null && rectSize != null) {
                drawRoundRect(
                    brush = brush,
                    topLeft = rectTopLeft,
                    size = rectSize,
                    cornerRadius = uniformCorner,
                )
            } else {
                drawPath(path = getClipPath(), brush = brush)
            }
        } else {
            clipPath(getClipPath()) {
                drawCircle(
                    brush = brush,
                    radius = maxRadius * p,
                    center = center,
                )
            }
        }
    }
}

private fun roundRectCircumradius(roundRect: RoundRect): Float {
    val hx = roundRect.width / 2f
    val hy = roundRect.height / 2f
    fun cornerReach(corner: CornerRadius): Float {
        val cx = corner.x.coerceIn(0f, hx)
        val cy = corner.y.coerceIn(0f, hy)
        return hypot((hx - cx).coerceAtLeast(0f), (hy - cy).coerceAtLeast(0f)) + maxOf(cx, cy)
    }
    return maxOf(
        cornerReach(roundRect.topLeftCornerRadius),
        cornerReach(roundRect.topRightCornerRadius),
        cornerReach(roundRect.bottomRightCornerRadius),
        cornerReach(roundRect.bottomLeftCornerRadius),
    ) + 1f
}
