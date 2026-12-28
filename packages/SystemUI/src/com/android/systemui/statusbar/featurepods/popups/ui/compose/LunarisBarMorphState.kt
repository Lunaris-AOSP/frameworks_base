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

package com.android.systemui.statusbar.featurepods.popups.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import com.android.internal.util.lunaris.LunarisBarSettings
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipId
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupContentModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.isConnectPopup
import com.android.systemui.statusbar.featurepods.popups.ui.model.isNotificationPopup
import com.android.systemui.statusbar.featurepods.popups.ui.model.isWeatherAlertPopup
import kotlin.math.abs

internal val LunarisBarState.useMorphMotion: Boolean
    get() =
        settings.animationStyle == LunarisBarSettings.ANIMATION_STYLE_MORPH &&
            !settings.isReducedMotion

@Composable
@ReadOnlyComposable
internal fun LunarisBarState.morphs(content: PopupContentModel?): Boolean =
    useMorphMotion &&
        !isLunarisBarStacked &&
        content?.isNotificationPopup != true &&
        content?.isWeatherAlertPopup != true &&
        content?.isConnectPopup != true

internal enum class LunarisBarMorphSlot {
    Leading,
    Trailing,
}

private data class LunarisBarMorphKey(val chipId: PopupChipId, val slot: LunarisBarMorphSlot)

@Stable
internal class LunarisBarMorphSource {
    var bounds by mutableStateOf(Rect.Zero)
    var overlay by mutableStateOf<(@Composable () -> Unit)?>(null)
    var contentScale by mutableFloatStateOf(1f)
    var rotation: () -> Float = { 0f }
}

@Stable
internal class LunarisBarMorphTarget(val layer: GraphicsLayer) {
    var bounds by mutableStateOf(Rect.Zero)
}

@Stable
internal class LunarisBarMorphState {
    private val sources = mutableStateMapOf<LunarisBarMorphKey, LunarisBarMorphSource>()
    private val solidPills = mutableStateMapOf<PopupChipId, Any>()
    var coveredChipId by mutableStateOf<PopupChipId?>(null)
    var expandedChipId by mutableStateOf<PopupChipId?>(null)
    var statusBarVisible by mutableStateOf(true)
    var cardBounds by mutableStateOf<Rect?>(null)

    fun source(chipId: PopupChipId, slot: LunarisBarMorphSlot): LunarisBarMorphSource? =
        sources[LunarisBarMorphKey(chipId, slot)]

    fun addSource(chipId: PopupChipId, slot: LunarisBarMorphSlot, source: LunarisBarMorphSource) {
        val key = LunarisBarMorphKey(chipId, slot)
        if (sources[key] !== source) sources[key] = source
    }

    fun removeSource(
        chipId: PopupChipId,
        slot: LunarisBarMorphSlot,
        source: LunarisBarMorphSource,
    ) {
        val key = LunarisBarMorphKey(chipId, slot)
        if (sources[key] === source) sources.remove(key)
    }

    fun isBesideExpanded(chipId: PopupChipId): Boolean =
        expandedChipId.let { it != null && it != chipId }

    fun hasSolidPill(chipId: PopupChipId): Boolean = chipId in solidPills

    fun addSolidPill(chipId: PopupChipId, owner: Any) {
        solidPills[chipId] = owner
    }

    fun removeSolidPill(chipId: PopupChipId, owner: Any) {
        if (solidPills[chipId] === owner) solidPills.remove(chipId)
    }
}

internal class LunarisBarMorphGeometry(origin: Rect) {
    val width = LunarisBarOriginalSpring(origin.width)
    val height = LunarisBarOriginalSpring(origin.height)
    val centerX = LunarisBarOriginalSpring(origin.center.x)
    val top = LunarisBarOriginalSpring(origin.top)
}

internal class LunarisBarMorphPlacement(
    val center: Offset,
    val size: Size,
    val pillAlpha: Float,
    val cardAlpha: Float,
    val pillRotation: Float,
    val cardRotation: Float,
)

@Stable
internal class LunarisBarMorphScene(val state: LunarisBarMorphState) {
    private val targets = mutableStateMapOf<LunarisBarMorphKey, LunarisBarMorphTarget>()
    var cardCoordinates: LayoutCoordinates? = null
    var geometry by mutableStateOf<LunarisBarMorphGeometry?>(null)
    var travelling by mutableStateOf(true)
    var origin by mutableStateOf(Rect.Zero)
    var screenOffset by mutableStateOf<Offset?>(null)
    var rootSize by mutableStateOf(IntSize.Zero)
    var cardSize by mutableStateOf(IntSize.Zero)

    val frame: Rect
        get() {
            val current = geometry ?: return origin
            val width = current.width.value.coerceIn(1f, rootSize.width.coerceAtLeast(1).toFloat())
            val top = current.top.value.coerceAtLeast(0f)
            val height =
                current.height.value.coerceIn(1f, (rootSize.height - top).coerceAtLeast(1f))
            val left =
                lunarisBarPopupLeft(current.centerX.value, width, rootSize.width.toFloat(), 0f)
            return Rect(left, top, left + width, top + height)
        }

    val widthFraction: Float
        get() = fraction(frame.width, origin.width, cardSize.width.toFloat())

    val heightFraction: Float
        get() = fraction(frame.height, origin.height, cardSize.height.toFloat())

    val contentScale: Float
        get() = if (cardSize.width > 0) frame.width / cardSize.width else 1f

    fun target(chipId: PopupChipId, slot: LunarisBarMorphSlot): LunarisBarMorphTarget? =
        targets[LunarisBarMorphKey(chipId, slot)]

    fun addTarget(chipId: PopupChipId, slot: LunarisBarMorphSlot, target: LunarisBarMorphTarget) {
        targets[LunarisBarMorphKey(chipId, slot)] = target
    }

    fun removeTarget(
        chipId: PopupChipId,
        slot: LunarisBarMorphSlot,
        target: LunarisBarMorphTarget,
    ) {
        val key = LunarisBarMorphKey(chipId, slot)
        if (targets[key] === target) targets.remove(key)
    }

    fun isTravelling(chipId: PopupChipId, slot: LunarisBarMorphSlot): Boolean =
        travelling && state.source(chipId, slot)?.bounds?.isEmpty == false

    fun placement(chipId: PopupChipId, slot: LunarisBarMorphSlot): LunarisBarMorphPlacement? {
        val source = state.source(chipId, slot) ?: return null
        val offset = screenOffset ?: return null
        if (source.bounds.isEmpty) return null
        val from = source.bounds.translate(-offset)
        val current = frame
        val pillX =
            if (from.center.x > origin.center.x) current.right - (origin.right - from.center.x)
            else current.left + (from.center.x - origin.left)
        val pillY = current.top + (from.center.y - origin.top)
        val pillSize = from.size * source.contentScale
        val progress = widthFraction.coerceIn(0f, 1f)
        val target = target(chipId, slot)?.bounds?.takeUnless { it.isEmpty }
        if (target == null) {
            return LunarisBarMorphPlacement(
                center = Offset(pillX, pillY),
                size = pillSize,
                pillAlpha = 1f - lunarisBarMorphEase(progress / 0.35f),
                cardAlpha = 0f,
                pillRotation = 0f,
                cardRotation = 0f,
            )
        }
        val scale = contentScale
        val cardX = current.left + target.center.x * scale
        val cardY = current.top + target.center.y * scale
        val height = mix(pillSize.height, target.height * scale, progress)
        val pillAspect = pillSize.width / pillSize.height
        val cardAspect = target.width / target.height
        val width =
            if (pillAspect / cardAspect in 0.75f..1.34f)
                mix(pillSize.width, target.width * scale, progress)
            else height * cardAspect
        val turn = source.rotation() % 360f
        val rotation = if (turn > 180f) turn - 360f else if (turn < -180f) turn + 360f else turn
        val shared = source.overlay == null
        return LunarisBarMorphPlacement(
            center =
                Offset(
                    mix(pillX, cardX, progress),
                    mix(pillY, cardY, heightFraction.coerceIn(0f, 1f)),
                ),
            size = Size(width, height),
            pillAlpha = 1f - lunarisBarMorphEase((progress - 0.15f) / 0.45f),
            cardAlpha = if (shared) 1f else lunarisBarMorphEase(progress / 0.45f),
            pillRotation = -rotation * progress,
            cardRotation = rotation * (1f - progress),
        )
    }

    private fun fraction(value: Float, start: Float, end: Float): Float {
        val distance = end - start
        return if (abs(distance) < 1f) 1f else (value - start) / distance
    }

    private fun mix(start: Float, end: Float, fraction: Float): Float =
        start + (end - start) * fraction
}

internal fun lunarisBarMorphEase(value: Float): Float {
    val fraction = value.coerceIn(0f, 1f)
    return fraction * fraction * (3f - 2f * fraction)
}

internal val LocalLunarisBarMorphState = compositionLocalOf { LunarisBarMorphState() }
internal val LocalLunarisBarMorphScene = compositionLocalOf<LunarisBarMorphScene?> { null }
internal val LocalLunarisBarMorphChipId = compositionLocalOf<PopupChipId?> { null }

@Composable
internal fun LunarisBarMorphPillEffect(chipId: PopupChipId, solid: Boolean) {
    val state = LocalLunarisBarMorphState.current
    DisposableEffect(state, chipId, solid) {
        val owner = Any()
        if (solid) state.addSolidPill(chipId, owner)
        onDispose { state.removeSolidPill(chipId, owner) }
    }
}

@Composable
internal fun rememberLunarisBarMorphSource(
    chipId: PopupChipId,
    slot: LunarisBarMorphSlot,
    enabled: Boolean,
    contentScale: Float = 1f,
    rotation: () -> Float = { 0f },
    overlay: (@Composable () -> Unit)?,
): Modifier {
    if (!enabled) return Modifier
    val state = LocalLunarisBarMorphState.current
    val source = remember(state, chipId, slot) { LunarisBarMorphSource() }
    SideEffect {
        source.overlay = overlay
        source.contentScale = contentScale
        source.rotation = rotation
    }
    return LunarisBarMorphSourceElement(state, chipId, slot, source)
}

private data class LunarisBarMorphSourceElement(
    private val state: LunarisBarMorphState,
    private val chipId: PopupChipId,
    private val slot: LunarisBarMorphSlot,
    private val source: LunarisBarMorphSource,
) : ModifierNodeElement<LunarisBarMorphSourceNode>() {
    override fun create() = LunarisBarMorphSourceNode(state, chipId, slot, source)

    override fun update(node: LunarisBarMorphSourceNode) {
        node.update(state, chipId, slot, source)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "lunarisBarMorphSource"
    }
}

private class LunarisBarMorphSourceNode(
    private var state: LunarisBarMorphState,
    private var chipId: PopupChipId,
    private var slot: LunarisBarMorphSlot,
    private var source: LunarisBarMorphSource,
) : Modifier.Node(), GlobalPositionAwareModifierNode {
    fun update(
        state: LunarisBarMorphState,
        chipId: PopupChipId,
        slot: LunarisBarMorphSlot,
        source: LunarisBarMorphSource,
    ) {
        val bounds = this.source.bounds
        this.state.removeSource(this.chipId, this.slot, this.source)
        this.state = state
        this.chipId = chipId
        this.slot = slot
        this.source = source
        if (source.bounds.isEmpty) source.bounds = bounds
        state.addSource(chipId, slot, source)
    }

    override fun onAttach() {
        state.addSource(chipId, slot, source)
    }

    override fun onDetach() {
        state.removeSource(chipId, slot, source)
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (!coordinates.isAttached) return
        source.bounds = Rect(coordinates.positionOnScreen(), coordinates.boundsInWindow().size)
    }
}

@Composable
internal fun Modifier.lunarisBarMorphTarget(slot: LunarisBarMorphSlot): Modifier {
    val scene = LocalLunarisBarMorphScene.current ?: return this
    val chipId = LocalLunarisBarMorphChipId.current ?: return this
    val layer = rememberGraphicsLayer()
    val target = remember(scene, chipId, slot, layer) { LunarisBarMorphTarget(layer) }
    DisposableEffect(scene, chipId, slot, target) {
        scene.addTarget(chipId, slot, target)
        onDispose { scene.removeTarget(chipId, slot, target) }
    }
    return onGloballyPositioned { coordinates ->
            val card = scene.cardCoordinates
            if (card != null && card.isAttached && coordinates.isAttached) {
                target.bounds = card.localBoundingBoxOf(coordinates, clipBounds = false)
            }
        }
        .drawWithContent {
            if (scene.isTravelling(chipId, slot)) {
                layer.record { this@drawWithContent.drawContent() }
            } else {
                drawContent()
            }
        }
}
