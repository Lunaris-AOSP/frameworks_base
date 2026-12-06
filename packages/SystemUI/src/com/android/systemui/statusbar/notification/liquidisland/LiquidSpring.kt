/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.liquidisland

import android.animation.ValueAnimator
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce

internal class LiquidSpring(
    initial: Float,
    stiffness: Float,
    dampingRatio: Float,
    minimumVisibleChange: Float = 0.001f,
    private val onUpdate: () -> Unit,
    private val onEnd: (() -> Unit)? = null,
) {
    private val holder = FloatValueHolder(initial)
    private val force = SpringForce(initial).setStiffness(stiffness).setDampingRatio(dampingRatio)
    private val animation =
        SpringAnimation(holder).apply {
            setSpring(force)
            setMinimumVisibleChange(minimumVisibleChange)
            addUpdateListener { _, value, _ ->
                this@LiquidSpring.value = value
                onUpdate()
            }
            addEndListener { _, canceled, _, _ ->
                if (!canceled) onEnd?.invoke()
            }
        }

    var value = initial
        private set

    var target = initial
        private set

    val isRunning: Boolean
        get() = animation.isRunning

    fun setSpring(stiffness: Float, dampingRatio: Float) {
        force.setStiffness(stiffness).setDampingRatio(dampingRatio)
    }

    fun animateTo(target: Float, startVelocity: Float? = null) {
        this.target = target
        if (!ValueAnimator.areAnimatorsEnabled()) {
            snapTo(target)
            onEnd?.invoke()
            return
        }
        if (startVelocity != null) animation.setStartVelocity(startVelocity)
        animation.animateToFinalPosition(target)
    }

    fun snapTo(target: Float) {
        animation.cancel()
        holder.value = target
        force.setFinalPosition(target)
        this.target = target
        value = target
        onUpdate()
    }

    fun cancel() {
        animation.cancel()
    }
}
