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

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal fun Modifier.lunarisTilePressAnimation(
    interactionSource: InteractionSource,
    enabled: Boolean,
    secondaryInteractionSource: InteractionSource? = null,
): Modifier {
    if (!enabled) return this
    return this.then(
        LunarisTilePressAnimationElement(
            interactionSource = interactionSource,
            secondaryInteractionSource = secondaryInteractionSource,
        )
    )
}

private data class LunarisTilePressAnimationElement(
    val interactionSource: InteractionSource,
    val secondaryInteractionSource: InteractionSource?,
) : ModifierNodeElement<LunarisTilePressAnimationNode>() {
    override fun create(): LunarisTilePressAnimationNode =
        LunarisTilePressAnimationNode(interactionSource, secondaryInteractionSource)

    override fun update(node: LunarisTilePressAnimationNode) {
        node.update(interactionSource, secondaryInteractionSource)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "lunarisTilePressAnimation"
    }
}

private class LunarisTilePressAnimationNode(
    private var interactionSource: InteractionSource,
    private var secondaryInteractionSource: InteractionSource?,
) : Modifier.Node(), LayoutModifierNode {
    override val shouldAutoInvalidate: Boolean = false

    private val squish = Animatable(Offset.Zero, Offset.VectorConverter)
    private var collectorJob: Job? = null

    override fun onAttach() {
        startCollecting()
    }

    override fun onDetach() {
        collectorJob?.cancel()
        collectorJob = null
    }

    fun update(
        interactionSource: InteractionSource,
        secondaryInteractionSource: InteractionSource?,
    ) {
        if (
            this.interactionSource === interactionSource &&
                this.secondaryInteractionSource === secondaryInteractionSource
        ) {
            return
        }
        this.interactionSource = interactionSource
        this.secondaryInteractionSource = secondaryInteractionSource
        if (isAttached) {
            startCollecting()
        }
    }

    private fun startCollecting() {
        collectorJob?.cancel()
        val primary = interactionSource
        val secondary = secondaryInteractionSource
        collectorJob =
            coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                squish.snapTo(Offset.Zero)
                val presses = mutableSetOf<PressInteraction.Press>()
                var animation: Job? = null
                var release: CompletableDeferred<Unit>? = null

                fun handleInteraction(interaction: Interaction) {
                    when (interaction) {
                        is PressInteraction.Press -> {
                            if (presses.add(interaction) && presses.size == 1) {
                                animation?.cancel()
                                val released = CompletableDeferred<Unit>()
                                release = released
                                animation = launch {
                                    squish.animateTo(
                                        PressedSquish,
                                        tween(150, easing = FastOutSlowInEasing),
                                    )
                                    released.await()
                                    squish.animateTo(
                                        Offset.Zero,
                                        keyframes {
                                            durationMillis = 350
                                            squish.value at 0 using FastOutSlowInEasing
                                            ReboundSquish at 150
                                            Offset.Zero at 350
                                        },
                                    )
                                }
                            }
                        }
                        is PressInteraction.Release -> {
                            if (presses.remove(interaction.press) && presses.isEmpty()) {
                                release?.complete(Unit)
                            }
                        }
                        is PressInteraction.Cancel -> {
                            if (presses.remove(interaction.press) && presses.isEmpty()) {
                                animation?.cancel()
                                release = null
                                animation = launch {
                                    squish.animateTo(
                                        Offset.Zero,
                                        tween(100, easing = FastOutSlowInEasing),
                                    )
                                }
                            }
                        }
                        else -> Unit
                    }
                }

                if (secondary != null) {
                    launch { secondary.interactions.collect(::handleInteraction) }
                }
                primary.interactions.collect(::handleInteraction)
            }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val displacement = squish.value
                if (displacement != Offset.Zero) {
                    val maxEdgeMovement = 2.5.dp.toPx()
                    val strengthX =
                        (2f * maxEdgeMovement / (size.width.coerceAtLeast(1f) * PressedSquish.x))
                            .coerceAtMost(1f)
                    val strengthY =
                        (2f * maxEdgeMovement / (size.height.coerceAtLeast(1f) * -PressedSquish.y))
                            .coerceAtMost(1f)
                    scaleX = 1f + displacement.x * strengthX
                    scaleY = 1f + displacement.y * strengthY
                }
            }
        }
    }
}

private val PressedSquish = Offset(0.07f, -0.06f)
private val ReboundSquish = Offset(-0.03f, 0.04f)
