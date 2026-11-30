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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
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
    inactiveBrush: Brush? = null,
    inactiveColor: (() -> Color)? = null,
    activeHasAlpha: Boolean = false,
): Modifier =
    this.then(
        LunarisQsActiveColorRevealElement(
            brush = brush,
            shape = shape,
            progress = progress,
            insetWidth = insetWidth,
            skipWhenFull = skipWhenFull,
            inactiveBrush = inactiveBrush,
            inactiveColor = inactiveColor,
            activeHasAlpha = activeHasAlpha,
        )
    )

private data class LunarisQsActiveColorRevealElement(
    val brush: Brush,
    val shape: Shape,
    val progress: () -> Float,
    val insetWidth: Dp,
    val skipWhenFull: Boolean,
    val inactiveBrush: Brush?,
    val inactiveColor: (() -> Color)?,
    val activeHasAlpha: Boolean,
) : ModifierNodeElement<LunarisQsActiveColorRevealNode>() {
    override fun create(): LunarisQsActiveColorRevealNode =
        LunarisQsActiveColorRevealNode(
            brush = brush,
            shape = shape,
            progress = progress,
            insetWidth = insetWidth,
            skipWhenFull = skipWhenFull,
            inactiveBrush = inactiveBrush,
            inactiveColor = inactiveColor,
            activeHasAlpha = activeHasAlpha,
        )

    override fun update(node: LunarisQsActiveColorRevealNode) {
        val geometryChanged = node.shape != shape || node.insetWidth != insetWidth
        val drawChanged =
            geometryChanged ||
                node.brush != brush ||
                node.progress != progress ||
                node.skipWhenFull != skipWhenFull ||
                node.inactiveBrush != inactiveBrush ||
                node.inactiveColor != inactiveColor ||
                node.activeHasAlpha != activeHasAlpha
        node.brush = brush
        node.shape = shape
        node.progress = progress
        node.insetWidth = insetWidth
        node.skipWhenFull = skipWhenFull
        node.inactiveBrush = inactiveBrush
        node.inactiveColor = inactiveColor
        node.activeHasAlpha = activeHasAlpha
        if (geometryChanged) {
            node.invalidateGeometryCache()
        }
        if (drawChanged) {
            node.invalidateDraw()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "lunarisQsActiveColorReveal"
        properties["shape"] = shape
        properties["insetWidth"] = insetWidth
        properties["skipWhenFull"] = skipWhenFull
        properties["activeHasAlpha"] = activeHasAlpha
    }
}

private class LunarisQsActiveColorRevealNode(
    var brush: Brush,
    var shape: Shape,
    var progress: () -> Float,
    var insetWidth: Dp,
    var skipWhenFull: Boolean,
    var inactiveBrush: Brush?,
    var inactiveColor: (() -> Color)?,
    var activeHasAlpha: Boolean,
) : Modifier.Node(), DrawModifierNode, ObserverModifierNode {

    private var cacheValid = false
    private var lastSize = Size.Unspecified
    private var lastLayoutDirection: LayoutDirection? = null
    private var lastDensity = Float.NaN
    private var lastShape: Shape? = null
    private var lastInsetWidth = Dp.Unspecified

    private var hasValidArea = false
    private var insetPx = 0f
    private var outerRoundRect: RoundRect? = null
    private var outerUniformCorner: CornerRadius? = null
    private var outerTopLeft = Offset.Zero
    private var outerSize = Size.Zero
    private var insetRoundRect: RoundRect? = null
    private var insetUniformCorner: CornerRadius? = null
    private var insetTopLeft = Offset.Zero
    private var insetSize = Size.Zero
    private var maxRadius = 0f
    private var genericOutlinePath: Path? = null

    private var outerPath: Path? = null
    private var outerPathValid = false
    private var insetPath: Path? = null
    private var insetPathValid = false
    private var revealCirclePath: Path? = null
    private var tmpOutline: Outline? = null

    fun invalidateGeometryCache() {
        cacheValid = false
    }

    override fun onObservedReadsChanged() {
        cacheValid = false
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        ensureGeometryCache()
        if (hasValidArea) {
            drawBackgroundAndReveal()
        }
        drawContent()
    }

    private fun ContentDrawScope.ensureGeometryCache() {
        if (
            cacheValid &&
                size == lastSize &&
                layoutDirection == lastLayoutDirection &&
                density == lastDensity &&
                shape == lastShape &&
                insetWidth == lastInsetWidth
        ) {
            return
        }
        lastSize = size
        lastLayoutDirection = layoutDirection
        lastDensity = density
        lastShape = shape
        lastInsetWidth = insetWidth
        outerPathValid = false
        insetPathValid = false
        cacheValid = true

        insetPx = insetWidth.toPx().coerceIn(0f, size.minDimension / 2f)
        val contentWidth = size.width - insetPx * 2f
        val contentHeight = size.height - insetPx * 2f
        if (contentWidth <= 0f || contentHeight <= 0f) {
            hasValidArea = false
            return
        }
        hasValidArea = true

        observeReads { tmpOutline = shape.createOutline(size, layoutDirection, this) }
        val outline = tmpOutline!!
        tmpOutline = null

        genericOutlinePath = (outline as? Outline.Generic)?.path
        outerRoundRect =
            when (outline) {
                is Outline.Rounded -> outline.roundRect
                is Outline.Rectangle -> RoundRect(outline.rect, CornerRadius.Zero)
                is Outline.Generic -> null
            }
        outerUniformCorner = outerRoundRect?.uniformCornerRadiusOrNull()
        outerRoundRect?.let { r ->
            outerTopLeft = Offset(r.left, r.top)
            outerSize = Size(r.width, r.height)
        }

        if (insetPx > 0f) {
            val outer = outerRoundRect ?: RoundRect(0f, 0f, size.width, size.height)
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
            insetRoundRect = insetRect
            maxRadius = roundRectCircumradius(insetRect)
        } else {
            insetRoundRect = outerRoundRect
            maxRadius =
                when (outline) {
                    is Outline.Rounded -> roundRectCircumradius(outline.roundRect)
                    is Outline.Rectangle,
                    is Outline.Generic -> hypot(size.width / 2f, size.height / 2f) + 1f
                }
        }
        insetUniformCorner = insetRoundRect?.uniformCornerRadiusOrNull()
        insetRoundRect?.let { r ->
            insetTopLeft = Offset(r.left, r.top)
            insetSize = Size(r.width, r.height)
        }
    }

    private fun getOuterPath(): Path {
        val path = outerPath ?: Path().also { outerPath = it }
        if (!outerPathValid) {
            path.rewind()
            outerRoundRect?.let { path.addRoundRect(it) }
                ?: genericOutlinePath?.let { path.addPath(it) }
            outerPathValid = true
        }
        return path
    }

    private fun getClipPath(): Path {
        if (insetPx <= 0f) return getOuterPath()
        val path = insetPath ?: Path().also { insetPath = it }
        if (!insetPathValid) {
            path.rewind()
            insetRoundRect?.let { path.addRoundRect(it) }
                ?: genericOutlinePath?.let { path.addPath(it) }
            insetPathValid = true
        }
        return path
    }

    private fun DrawScope.drawBaseBackground() {
        val bgBrush = inactiveBrush
        if (bgBrush != null) {
            val corner = outerUniformCorner
            if (corner != null && outerRoundRect != null) {
                drawRoundRect(
                    brush = bgBrush,
                    topLeft = outerTopLeft,
                    size = outerSize,
                    cornerRadius = corner,
                )
            } else {
                drawPath(path = getOuterPath(), brush = bgBrush)
            }
            return
        }
        val bgColorProvider = inactiveColor ?: return
        val color = bgColorProvider()
        if (color.alpha <= 0f) return
        val corner = outerUniformCorner
        if (corner != null && outerRoundRect != null) {
            drawRoundRect(
                color = color,
                topLeft = outerTopLeft,
                size = outerSize,
                cornerRadius = corner,
            )
        } else {
            drawPath(path = getOuterPath(), color = color)
        }
    }

    private fun DrawScope.drawBackgroundAndReveal() {
        val p = progress().coerceIn(0f, 1f)
        val drawsBase = inactiveBrush != null || inactiveColor != null
        if (p <= ACTIVE_REVEAL_MIN_VISIBLE) {
            if (drawsBase) drawBaseBackground()
            return
        }
        if (p >= ACTIVE_REVEAL_FULL_THRESHOLD) {
            if (drawsBase && insetPx > 0f) {
                if (activeHasAlpha) {
                    clipPath(getClipPath(), clipOp = ClipOp.Difference) {
                        drawBaseBackground()
                    }
                } else {
                    drawBaseBackground()
                }
            }
            if (skipWhenFull) return
            val corner = insetUniformCorner
            if (corner != null && insetRoundRect != null) {
                drawRoundRect(
                    brush = brush,
                    topLeft = insetTopLeft,
                    size = insetSize,
                    cornerRadius = corner,
                )
            } else {
                drawPath(path = getClipPath(), brush = brush)
            }
            return
        }
        val radius = maxRadius * p
        if (drawsBase) {
            if (activeHasAlpha) {
                val circlePath = revealCirclePath ?: Path().also { revealCirclePath = it }
                circlePath.rewind()
                circlePath.addOval(
                    Rect(
                        left = center.x - radius,
                        top = center.y - radius,
                        right = center.x + radius,
                        bottom = center.y + radius,
                    )
                )
                if (insetPx > 0f) {
                    val insetClip = getClipPath()
                    clipPath(insetClip, clipOp = ClipOp.Difference) {
                        drawBaseBackground()
                    }
                    clipPath(insetClip) {
                        clipPath(circlePath, clipOp = ClipOp.Difference) {
                            drawBaseBackground()
                        }
                    }
                } else {
                    clipPath(circlePath, clipOp = ClipOp.Difference) {
                        drawBaseBackground()
                    }
                }
            } else {
                drawBaseBackground()
            }
        }
        clipPath(getClipPath()) {
            drawCircle(
                brush = brush,
                radius = radius,
                center = center,
            )
        }
    }
}

private fun RoundRect.uniformCornerRadiusOrNull(): CornerRadius? =
    if (
        topLeftCornerRadius == topRightCornerRadius &&
            topRightCornerRadius == bottomRightCornerRadius &&
            bottomRightCornerRadius == bottomLeftCornerRadius
    ) {
        topLeftCornerRadius
    } else {
        null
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
