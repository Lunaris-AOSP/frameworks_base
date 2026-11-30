/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.UserHandle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager.LayoutParams.PRIVATE_FLAG_NO_MOVE_ANIMATION
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

internal fun Context.readVolumePanelVerticalBias(): Float =
    Settings.Secure.getIntForUser(
        contentResolver, Settings.Secure.VOLUME_PANEL_VERTICAL_POSITION, 50, UserHandle.USER_CURRENT
    ).coerceIn(0, 100) / 100f

internal fun Context.volumePanelVerticalBias(): Flow<Float> =
    conflatedCallbackFlow<Unit> {
            val observer =
                object : ContentObserver(null) {
                    override fun onChange(selfChange: Boolean) {
                        trySend(Unit)
                    }
                }
            val userSwitch =
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        trySend(Unit)
                    }
                }
            contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.VOLUME_PANEL_VERTICAL_POSITION),
                false, observer, UserHandle.USER_ALL,
            )
            try {
                registerReceiverAsUser(
                    userSwitch, UserHandle.ALL, IntentFilter(Intent.ACTION_USER_SWITCHED), null, null
                )
                trySend(Unit)
                awaitClose { unregisterReceiver(userSwitch) }
            } finally {
                contentResolver.unregisterContentObserver(observer)
            }
        }
        .map { readVolumePanelVerticalBias() }
        .flowOn(Dispatchers.IO)
        .distinctUntilChanged()

internal suspend fun View.followVolumePanelPosition(
    initialPosition: Float,
    targets: Flow<Float>,
    applyPosition: (Float) -> Unit,
) {
    val position = FloatValueHolder(initialPosition)
    val motion = SpringAnimation(position).apply {
        spring = SpringForce().apply {
            dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCY
            stiffness = SpringForce.STIFFNESS_MEDIUM
        }
        setMinValue(0f)
        setMaxValue(1f)
        setMinimumVisibleChange(0.0005f)
        addUpdateListener { _, value, _ -> applyPosition(value) }
    }
    var lastTarget = initialPosition
    applyPosition(initialPosition)
    try {
        targets.collect { target ->
            if (target == lastTarget) return@collect
            lastTarget = target
            if (!isLaidOut || !ValueAnimator.areAnimatorsEnabled()) {
                motion.cancel()
                motion.setStartVelocity(0f)
                position.value = target
                applyPosition(target)
            } else {
                motion.animateToFinalPosition(target)
            }
        }
    } finally {
        motion.cancel()
    }
}

class VolumePanelWindowPosition(private val window: Window) {
    private val decor = window.decorView
    private val defaultInsetTypes = window.attributes.fitInsetsTypes
    private val defaultInsetSides = window.attributes.fitInsetsSides
    private var defaultGravity = window.attributes.gravity
    private var adjustable = false
    private var verticalBias = 0.5f
    private var panelHeight = 0

    init {
        window.addPrivateFlags(PRIVATE_FLAG_NO_MOVE_ANIMATION)
        decor.repeatWhenAttached(Dispatchers.Main.immediate) {
            var firstDraw = true
            val beforeDraw = ViewTreeObserver.OnPreDrawListener {
                val heightChanged = panelHeight != decor.height
                panelHeight = decor.height
                val moved = heightChanged && updatePosition()
                val deferDraw = firstDraw && moved
                firstDraw = false
                !deferDraw
            }
            val observer = decor.viewTreeObserver
            observer.addOnPreDrawListener(beforeDraw)
            try {
                decor.followVolumePanelPosition(
                    window.context.readVolumePanelVerticalBias(),
                    window.context.volumePanelVerticalBias(),
                ) {
                    verticalBias = it
                    updatePosition()
                }
            } finally {
                if (observer.isAlive) observer.removeOnPreDrawListener(beforeDraw)
            }
        }
    }

    fun setGravity(gravity: Int, adjustable: Boolean) {
        defaultGravity = gravity
        this.adjustable = adjustable
        updatePosition()
    }

    private fun updatePosition(): Boolean {
        val offset = if (adjustable) verticalBias - 0.5f else 0f
        var gravity = defaultGravity
        var insetTypes = defaultInsetTypes
        var insetSides = defaultInsetSides
        if (adjustable) {
            gravity = (gravity and Gravity.VERTICAL_GRAVITY_MASK.inv()) or Gravity.CENTER_VERTICAL
            insetTypes =
                insetTypes or WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            insetSides = insetSides or WindowInsets.Side.TOP or WindowInsets.Side.BOTTOM
        }
        val y = (-offset * panelHeight).roundToInt()
        val attrs = window.attributes
        if (
            attrs.gravity != gravity || attrs.verticalMargin != offset || attrs.y != y ||
                attrs.fitInsetsTypes != insetTypes || attrs.fitInsetsSides != insetSides
        ) {
            attrs.gravity = gravity
            attrs.verticalMargin = offset
            attrs.y = y
            if (attrs.fitInsetsTypes != insetTypes) attrs.fitInsetsTypes = insetTypes
            if (attrs.fitInsetsSides != insetSides) attrs.fitInsetsSides = insetSides
            window.attributes = attrs
            return true
        }
        return false
    }
}
