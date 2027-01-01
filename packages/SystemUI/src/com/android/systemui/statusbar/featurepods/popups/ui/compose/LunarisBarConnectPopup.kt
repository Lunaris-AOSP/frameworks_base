/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.systemui.statusbar.featurepods.popups.ui.compose

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupContentModel
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val ExpandedWidth = 252.dp
private val ExpandedHeight = 182.dp
private val ExpandedRadius = 86.dp
private val ArtworkSize = 96.dp
private val CompactArtworkSize = 24.dp
private val CompactSlotWidth = 36.dp
private val TickSize = 22.dp
private val CompactTickSize = 16.dp

private const val ARTWORK_CENTER = 0.48f
private const val TICK_CENTER = 0.86f

private const val COMPACT_HOLD_MILLIS = 1_400

private val ArtworkEnterEasing = CubicBezierEasing(0.12f, 0.75f, 0.25f, 1f)
private val ArtworkSpinEasing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

private data class ConnectGeometry(
    val compact: Rect,
    val expanded: Rect,
    val leadingX: Float,
    val trailingX: Float,
)

private class ConnectMotion {
    var geometry by mutableStateOf<ConnectGeometry?>(null)
    var interrupted = false
    val width = Animatable(0f)
    val height = Animatable(0f)
    val surfaceAlpha = Animatable(1f)
    val artworkAlpha = Animatable(0f)
    val artworkRotation = Animatable(ARTWORK_START_ROTATION)
    val travel = Animatable(0f)
    val tickProgress = Animatable(0f)
    val tickAlpha = Animatable(1f)
    val compactTick = Animatable(0f)

    fun frame(geometry: ConnectGeometry): Rect {
        val (compact, expanded) = geometry
        val currentWidth = lerp(compact.width, expanded.width, width.value).coerceAtLeast(1f)
        val currentHeight = lerp(compact.height, expanded.height, height.value).coerceAtLeast(1f)
        val centerX = lerp(compact.center.x, expanded.center.x, width.value.coerceIn(0f, 1f))
        val top = lerp(compact.top, expanded.top, height.value.coerceIn(0f, 1f))
        return Rect(Offset(centerX - currentWidth / 2f, top), Size(currentWidth, currentHeight))
    }

    companion object {
        const val ARTWORK_START_ROTATION = 72f
        const val ARTWORK_REST_ROTATION = -6f
        const val ARTWORK_END_ROTATION = -360f
    }
}

private data class ConnectSurfaceShape(val frame: Rect, val radius: Float) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline =
        Outline.Rounded(RoundRect(frame, CornerRadius(min(radius, frame.minDimension / 2f))))
}

private fun Density.connectGeometry(
    chip: Rect?,
    camera: Rect?,
    rootSize: IntSize,
    topInsetPx: Int,
): ConnectGeometry {
    val rootWidth = rootSize.width.toFloat()
    val fallbackHeight = 32.dp.toPx()
    val origin =
        chip?.takeUnless { it.isEmpty }
            ?: run {
                val top = (topInsetPx - 8.dp.toPx() - fallbackHeight).coerceAtLeast(0f)
                Rect(
                    rootWidth / 2f - fallbackHeight,
                    top,
                    rootWidth / 2f + fallbackHeight,
                    top + fallbackHeight,
                )
            }
    val slot = CompactSlotWidth.toPx()
    val hole = camera?.takeIf { it.overlaps(origin) }
    val compactWidth = maxOf(origin.width, (hole?.width ?: 0f) + slot * 2f)
    val compactLeft = lunarisBarPopupLeft(origin.center.x, compactWidth, rootWidth, 0f)
    val compact =
        Rect(Offset(compactLeft, origin.top), Size(compactWidth, origin.height))
    val leadingEdge =
        hole?.takeIf { it.left < compact.left + slot }?.right ?: compact.left
    val trailingEdge =
        hole?.takeIf { it.right > compact.right - slot }?.left ?: compact.right

    val margin = 12.dp.toPx()
    val expandedWidth = min(ExpandedWidth.toPx(), (rootWidth - margin * 2f).coerceAtLeast(1f))
    val expandedLeft = lunarisBarPopupLeft(origin.center.x, expandedWidth, rootWidth, margin)
    return ConnectGeometry(
        compact = compact,
        expanded =
            Rect(Offset(expandedLeft, origin.top), Size(expandedWidth, ExpandedHeight.toPx())),
        leadingX = leadingEdge + slot / 2f,
        trailingX = trailingEdge - slot / 2f,
    )
}

@Composable
internal fun LunarisBarConnectPopup(
    content: PopupContentModel.SystemEvent,
    isVisible: Boolean,
    isInterrupted: Boolean,
    mainSlotBounds: () -> Rect?,
    topInsetPx: Int,
    onDismissRequest: () -> Unit,
    onHidden: () -> Unit,
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val speed = LocalLunarisBarState.current.settings.animationSpeed
    val cameraInScreen = rememberDynamicIslandCutoutSpec().cutoutBounds
    val motion = remember { ConnectMotion() }
    val screenLocation = remember { IntArray(2) }
    var screenOffset by remember { mutableStateOf<Offset?>(null) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    val currentMainSlotBounds by rememberUpdatedState(mainSlotBounds)
    val currentCamera by rememberUpdatedState(cameraInScreen)
    val currentOnDismiss by rememberUpdatedState(onDismissRequest)
    val currentOnHidden by rememberUpdatedState(onHidden)

    val artwork = (content.image as? IconModel.Loaded)?.drawable
    LaunchedEffect(artwork) { (artwork as? BitmapDrawable)?.setMipMap(true) }

    val ready = screenOffset != null && rootSize.width > 0
    LaunchedEffect(ready, isVisible, isInterrupted) {
        if (isInterrupted) motion.interrupted = true
        if (!ready) {
            if (!isVisible) currentOnHidden()
            return@LaunchedEffect
        }
        fun millis(value: Int) = (value / speed).roundToInt()
        fun surfaceSpring(stiffness: Float, damping: Float) =
            spring(damping, stiffness * speed * speed, visibilityThreshold = 0.0005f)
        fun measureGeometry(): ConnectGeometry {
            val offset = -(screenOffset ?: Offset.Zero)
            return density.connectGeometry(
                currentMainSlotBounds()?.translate(offset),
                currentCamera?.translate(offset),
                rootSize,
                topInsetPx,
            )
        }

        if (motion.interrupted) {
            motion.surfaceAlpha.animateTo(0f, tween(millis(120), easing = LinearEasing))
            if (!isVisible) currentOnHidden()
            return@LaunchedEffect
        }
        if (isVisible) {
            if (motion.geometry == null) {
                motion.geometry = measureGeometry()
                withFrameNanos {}
                withFrameNanos {}
            }
            coroutineScope {
                launch { motion.width.animateTo(1f, surfaceSpring(230f, 0.80f)) }
                launch { motion.height.animateTo(1f, surfaceSpring(200f, 0.84f)) }
                launch { motion.artworkAlpha.animateTo(1f, tween(millis(240), millis(130))) }
                launch {
                    motion.artworkRotation.animateTo(
                        ConnectMotion.ARTWORK_REST_ROTATION,
                        tween(millis(1_100), millis(120), ArtworkEnterEasing),
                    )
                }
                launch { motion.tickProgress.animateTo(1f, tween(millis(280), millis(400))) }
            }
            return@LaunchedEffect
        }

        val opened = motion.geometry
        val measured = measureGeometry()
        motion.geometry = if (opened == null) measured else measured.copy(expanded = opened.expanded)
        coroutineScope {
            launch { motion.tickAlpha.animateTo(0f, tween(millis(150))) }
            launch { motion.artworkAlpha.animateTo(1f, tween(millis(120))) }
            launch {
                motion.artworkRotation.animateTo(
                    ConnectMotion.ARTWORK_END_ROTATION,
                    tween(millis(720), easing = ArtworkSpinEasing),
                )
            }
            launch {
                delay(millis(110).toLong())
                launch { motion.width.animateTo(0f, surfaceSpring(190f, 1f)) }
                launch { motion.height.animateTo(0f, surfaceSpring(230f, 1f)) }
                launch {
                    motion.travel.animateTo(1f, tween(millis(480), easing = ArtworkSpinEasing))
                }
            }
            launch { motion.compactTick.animateTo(1f, tween(millis(220), millis(460))) }
        }
        delay(millis(COMPACT_HOLD_MILLIS).toLong())
        motion.surfaceAlpha.animateTo(0f, tween(millis(220), easing = LinearEasing))
        currentOnHidden()
    }

    LunarisBarPopupTouchRegion(
        enabled = true,
        bounds =
            motion.geometry?.expanded?.takeIf { isVisible && !isInterrupted } ?: Rect.Zero,
        secondaryBounds = Rect.Zero,
    )

    val glass = LocalLunarisBarState.current.settings.isDepthGlass
    val description =
        listOf(content.title, content.text).filter { it.isNotBlank() }.distinct().joinToString(": ")
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned {
                view.getLocationOnScreen(screenLocation)
                screenOffset = Offset(screenLocation[0].toFloat(), screenLocation[1].toFloat())
                rootSize = it.size
            }
            .pointerInput(Unit) { detectTapGestures { currentOnDismiss() } }
            .semantics {
                contentDescription = description
                liveRegion = LiveRegionMode.Polite
            }
    ) {
        Box(
            contentAlignment = AbsoluteAlignment.TopLeft,
            modifier =
                Modifier.fillMaxSize()
                    .lunarisBarDepth(
                        radius = ExpandedRadius,
                        alpha = { motion.surfaceAlpha.value * motion.height.value },
                    ) {
                        motion.geometry?.let { motion.frame(it) } ?: Rect.Zero
                    }
                    .graphicsLayer {
                        val geometry = motion.geometry
                        if (geometry == null) {
                            alpha = 0f
                            return@graphicsLayer
                        }
                        alpha = motion.surfaceAlpha.value
                        shape = ConnectSurfaceShape(motion.frame(geometry), ExpandedRadius.toPx())
                        clip = true
                        shadowElevation =
                            if (glass) 0f
                            else 10.dp.toPx() * motion.height.value.coerceIn(0f, 1f)
                    }
                    .then(
                        if (glass)
                            Modifier.lunarisBarDepthGlass({ ExpandedRadius.toPx() }) {
                                motion.geometry?.let { motion.frame(it) } ?: Rect.Zero
                            }
                        else Modifier.background(Color.Black)
                    ),
        ) {
            if (artwork != null) {
                Image(
                    painter = rememberDrawablePainter(artwork),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier =
                        Modifier.size(ArtworkSize).graphicsLayer {
                            val geometry = motion.geometry ?: return@graphicsLayer
                            val frame = motion.frame(geometry)
                            val expansion = motion.height.value.coerceAtLeast(0f)
                            val center =
                                Offset(
                                    lerp(frame.center.x, geometry.leadingX, motion.travel.value),
                                    frame.top + frame.height * lerp(0.5f, ARTWORK_CENTER, expansion),
                                )
                            translationX = center.x - size.width / 2f
                            translationY = center.y - size.height / 2f
                            scaleX = lerp(CompactArtworkSize / ArtworkSize, 1f, expansion)
                            scaleY = scaleX
                            rotationY = motion.artworkRotation.value
                            cameraDistance = 4f
                            alpha = motion.artworkAlpha.value.coerceAtLeast(0.01f)
                        },
                )
            }
            ConnectTick(
                TickSize,
                { motion.tickProgress.value },
                Modifier.graphicsLayer {
                    val geometry = motion.geometry ?: return@graphicsLayer
                    val frame = motion.frame(geometry)
                    translationX = frame.center.x - size.width / 2f
                    translationY = frame.top + frame.height * TICK_CENTER - size.height / 2f
                    alpha = motion.tickAlpha.value
                },
            )
            ConnectTick(
                CompactTickSize,
                { 1f },
                Modifier.graphicsLayer {
                    val geometry = motion.geometry
                    val shown = motion.compactTick.value
                    if (geometry == null || shown <= 0f) {
                        alpha = 0f
                        return@graphicsLayer
                    }
                    val frame = motion.frame(geometry)
                    translationX = geometry.trailingX - size.width / 2f
                    translationY = frame.center.y - size.height / 2f
                    scaleX = lerp(0.6f, 1f, shown)
                    scaleY = scaleX
                    alpha = shown
                },
            )
        }
    }
}

@Composable
private fun ConnectTick(tickSize: Dp, progress: () -> Float, modifier: Modifier) {
    Spacer(
        modifier.size(tickSize).drawWithCache {
            val tick =
                Path().apply {
                    moveTo(size.width * 0.14f, size.height * 0.56f)
                    lineTo(size.width * 0.38f, size.height * 0.84f)
                    lineTo(size.width * 0.86f, size.height * 0.14f)
                }
            val measure = PathMeasure().apply { setPath(tick, false) }
            val drawn = Path()
            val stroke =
                Stroke(size.width * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            onDrawBehind {
                val fraction = progress().coerceIn(0f, 1f)
                if (fraction <= 0f) return@onDrawBehind
                drawn.reset()
                measure.getSegment(0f, measure.length * fraction, drawn, true)
                drawPath(drawn, Color.White, style = stroke)
            }
        }
    )
}
