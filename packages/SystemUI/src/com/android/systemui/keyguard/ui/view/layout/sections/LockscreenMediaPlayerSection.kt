/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.keyguard.ui.view.layout.sections

import android.animation.ValueAnimator
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.constraintlayout.widget.Barrier
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.animation.doOnEnd
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.android.axion.compose.host.AxComposeView
import com.android.compose.theme.PlatformTheme
import com.android.keyguard.KeyguardUpdateMonitor
import com.android.systemui.axdynamicbar.ui.AxDynamicBarColorOsController
import com.android.systemui.axdynamicbar.ui.AxDynamicBarKeyguardExpansion
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.keyguard.shared.model.KeyguardSection
import com.android.systemui.keyguard.ui.view.KeyguardRootView
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.media.MediaViewController
import com.android.systemui.media.MediaViewController.FullscreenPlayerTransition
import com.android.systemui.media.controls.ui.controller.KeyguardMediaController
import com.android.systemui.qs.panels.shared.model.AxMediaSurface
import com.android.systemui.qs.panels.ui.media.LockscreenMediaPlayer
import com.android.systemui.qs.panels.ui.viewmodel.AxMediaViewModel
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.DozeParameters
import com.android.systemui.util.ScrimUtils
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@SysUISingleton
class LockscreenMediaPlayerSection
@Inject
constructor(
    private val media: MediaViewController,
    private val mediaViewModel: AxMediaViewModel,
    private val keyguardMediaController: KeyguardMediaController,
    private val dynamicBarExpansion: AxDynamicBarKeyguardExpansion,
    private val dynamicBarReveal: AxDynamicBarColorOsController,
    private val keyguardUpdateMonitor: KeyguardUpdateMonitor,
    private val dozeParameters: DozeParameters,
) : KeyguardSection(), ScrimUtils.ScrimEventListener {

    private val progress = mutableFloatStateOf(0f)
    private var fade = 1f
    private var fadeAnimator: ValueAnimator? = null
    private val progressHolder = FloatValueHolder(0f)
    private val spring =
        SpringAnimation(progressHolder).apply {
            spring = SpringForce(0f).setStiffness(MORPH_STIFFNESS)
            minimumVisibleChange = 0.002f
            addUpdateListener { _, value, _ ->
                if (value < SETTLED_PROGRESS && !media.fullscreenPlayer.value) {
                    snapTo(0f)
                } else {
                    progress.floatValue = value
                    applyTransition()
                }
            }
        }
    private val pillAnchor = RectF()
    private val pillBounds = Rect()

    private var root: KeyguardRootView? = null
    private var host: AxComposeView? = null
    private var notifications: View? = null
    private var notificationsHidden = false
    private var holdNotificationsHidden = false
    private var holdLockscreenHidden = false
    private val releaseHolds = Runnable {
        clearHolds()
        applyTransition()
    }
    private var binding: DisposableHandle? = null
    private val keepNotificationsHidden = Runnable { updateNotifications() }

    override fun addViews(constraintLayout: ConstraintLayout) {
        host =
            AxComposeView(constraintLayout.context).apply {
                id = R.id.lockscreen_media_player
                visibility = View.GONE
                clipChildren = false
                constraintLayout.addView(this)
            }
    }

    override fun bindData(constraintLayout: ConstraintLayout) {
        binding?.dispose()
        val host = host ?: return
        root = constraintLayout as? KeyguardRootView ?: return
        host.setContent {
            PlatformTheme {
                LockscreenMediaPlayer(
                    open = media.fullscreenPlayer,
                    progress = { progress.floatValue },
                    sourceBounds = ::sourceBounds,
                    viewModel = mediaViewModel,
                    onCardTopChanged = media::setFullscreenPlayerCardTop,
                    onCollapse = media::collapseFullscreenPlayer,
                )
            }
        }
        ScrimUtils.get().addListener(this)
        binding =
            host.repeatWhenAttached {
                repeatOnLifecycle(Lifecycle.State.CREATED) {
                    notifications =
                        host.rootView.findViewById(R.id.shared_notification_container)
                    launch {
                        combine(
                                dynamicBarExpansion.isExpanded,
                                snapshotFlow {
                                    mediaViewModel.hasVisibleSessions(AxMediaSurface.LOCKSCREEN)
                                },
                            ) { dynamicBarExpanded, hasSession ->
                                hasSession && !dynamicBarExpanded
                            }
                            .distinctUntilChanged()
                            .collect { media.setFullscreenPlayerAvailable(it) }
                    }
                    try {
                        media.fullscreenPlayer.collect { open ->
                            keyguardUpdateMonitor.setLockscreenMediaPlayerOpen(open)
                            setOpen(open)
                        }
                    } finally {
                        keyguardUpdateMonitor.setLockscreenMediaPlayerOpen(false)
                        media.setFullscreenPlayerAvailable(false)
                        snapTo(0f)
                    }
                }
            }
    }

    private fun sourceBounds(): Rect? {
        if (!dynamicBarReveal.isHidingClockMedia.value) return keyguardMediaController.mediaBounds()
        if (!dynamicBarReveal.getPillAnchorRect(pillAnchor)) return null
        pillAnchor.round(pillBounds)
        return pillBounds
    }

    private fun setOpen(open: Boolean) {
        val target = if (open) 1f else 0f
        if (!open && progress.floatValue <= 0f && !spring.isRunning) {
            if (!isIdle()) snapTo(0f)
            return
        }
        val transition = media.fullscreenPlayerTransition()
        if (transition == FullscreenPlayerTransition.NONE) {
            snapTo(target)
            return
        }
        clearHolds()
        if (open) {
            host?.visibility = View.VISIBLE
            ScrimUtils.get().addKeyguardPreDrawAction(keepNotificationsHidden)
        }
        if (!open && transition == FullscreenPlayerTransition.SLEEP) {
            fadeOutForSleep()
        } else if (transition != FullscreenPlayerTransition.MORPH || fadeAnimator != null) {
            fadeTo(target)
        } else {
            spring.spring.dampingRatio =
                if (open) OPEN_DAMPING_RATIO else SpringForce.DAMPING_RATIO_NO_BOUNCY
            if (!spring.isRunning) spring.setStartVelocity(0f)
            spring.animateToFinalPosition(target)
        }
    }

    private fun fadeOutForSleep() {
        if (hiddenFraction() >= 1f) {
            holdNotificationsHidden = true
            holdLockscreenHidden = !dozeParameters.alwaysOn
        }
        fadeTo(0f)
    }

    private fun clearHolds() {
        host?.removeCallbacks(releaseHolds)
        holdNotificationsHidden = false
        holdLockscreenHidden = false
    }

    private fun fadeTo(target: Float) {
        spring.cancel()
        cancelFade()
        if (target == 1f) {
            if (progress.floatValue <= 0f) fade = 0f
            progress.floatValue = 1f
            progressHolder.value = 1f
        }
        applyTransition()
        fadeAnimator =
            ValueAnimator.ofFloat(fade, target).apply {
                duration = FADE_DURATION_MS
                addUpdateListener {
                    fade = it.animatedValue as Float
                    applyTransition()
                }
                doOnEnd {
                    fadeAnimator = null
                    if (target == 0f) {
                        if (holdNotificationsHidden) {
                            host?.postDelayed(
                                releaseHolds,
                                if (holdLockscreenHidden) SCREEN_OFF_TIMEOUT_MS else SLEEP_SETTLE_MS,
                            )
                        }
                        finishAt(0f)
                    }
                }
                start()
            }
    }

    private fun cancelFade() {
        fadeAnimator?.removeAllListeners()
        fadeAnimator?.cancel()
        fadeAnimator = null
    }

    private fun snapTo(target: Float) {
        spring.cancel()
        cancelFade()
        clearHolds()
        finishAt(target)
    }

    private fun finishAt(target: Float) {
        fade = 1f
        progress.floatValue = target
        progressHolder.value = target
        applyTransition()
    }

    private fun isIdle() =
        host?.visibility != View.VISIBLE && !holdNotificationsHidden && !notificationsHidden

    override fun onDozingChanged(dozing: Boolean) {
        if (!dozing) {
            releaseHoldsNow()
        } else if (spring.isRunning && !media.fullscreenPlayer.value) {
            fadeOutForSleep()
        }
    }

    override fun setPulsing(pulsing: Boolean) {
        if (pulsing) releaseHoldsNow()
    }

    override fun onStartedWakingUp() = releaseHoldsNow()

    private fun releaseHoldsNow() {
        if (holdNotificationsHidden) releaseHolds.run()
    }

    override fun onScreenTurnedOff() {
        if (isIdle()) return
        snapTo(0f)
        root?.finishMusicClockAnimation()
    }

    private fun applyTransition() {
        val value = progress.floatValue
        val drawn = value > 0f
        host?.alpha = fade
        root?.mediaPlayerHidesUnlockIcon = keyguardUpdateMonitor.isUdfpsSupported
        root?.mediaPlayerFraction = hiddenFraction()
        root?.setMediaPlayerClock(
            faceMorph =
                when {
                    value < 1f -> value.coerceAtLeast(0f) * fade
                    fade < 1f -> 0f
                    else -> 1f
                },
            faceHidden =
                if (holdLockscreenHidden) 1f else smoothStep(0f, FACE_HIDE_END, value) * fade,
            clockMorph = value.coerceIn(0f, 1f),
            clockAlpha = smoothStep(CLOCK_SHOW_START, CLOCK_SHOW_END, value) * fade,
        )
        updateNotifications()
        media.setFullscreenPlayerMorph(
            value,
            fade,
            if (drawn && value != 1f) sourceBounds() else null,
        )
        media.setFullscreenPlayerDrawn(drawn)
        if (!drawn && !media.fullscreenPlayer.value) {
            host?.visibility = View.GONE
            if (!holdNotificationsHidden) {
                ScrimUtils.get().removeKeyguardPreDrawAction(keepNotificationsHidden)
            }
        }
    }

    private fun smoothStep(start: Float, end: Float, value: Float): Float {
        val fraction = ((value - start) / (end - start)).coerceIn(0f, 1f)
        return fraction * fraction * (3f - 2f * fraction)
    }

    private fun hiddenFraction() =
        if (holdLockscreenHidden) 1f
        else (progress.floatValue / HIDE_END).coerceIn(0f, 1f) * fade

    private fun updateNotifications() {
        val view = notifications ?: return
        val hidden = if (holdNotificationsHidden) 1f else hiddenFraction()
        view.transitionAlpha = 1f - hidden
        if (hidden >= 1f) {
            if (view.visibility == View.VISIBLE) {
                notificationsHidden = true
                view.visibility = View.INVISIBLE
            }
        } else if (notificationsHidden) {
            notificationsHidden = false
            if (view.visibility == View.INVISIBLE) view.visibility = View.VISIBLE
        }
    }

    override fun applyConstraints(constraintSet: ConstraintSet) {
        val host = host ?: return
        val spacing = (SHORTCUT_SPACING_DP * host.resources.displayMetrics.density).roundToInt()
        val id = R.id.lockscreen_media_player
        val bottom = R.id.lockscreen_media_player_bottom
        constraintSet.apply {
            if (keyguardUpdateMonitor.isUdfpsSupported) {
                createBarrier(bottom, Barrier.TOP, 0, R.id.start_button, R.id.end_button)
            } else {
                createBarrier(
                    bottom,
                    Barrier.TOP,
                    0,
                    R.id.start_button,
                    R.id.end_button,
                    R.id.device_entry_icon_view,
                )
            }
            constrainWidth(id, ConstraintSet.MATCH_CONSTRAINT)
            constrainHeight(id, ConstraintSet.MATCH_CONSTRAINT)
            connect(id, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
            connect(id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
            connect(id, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP)
            connect(id, ConstraintSet.BOTTOM, bottom, ConstraintSet.TOP, spacing)
            setVisibilityMode(id, ConstraintSet.VISIBILITY_MODE_IGNORE)
        }
    }

    override fun removeViews(constraintLayout: ConstraintLayout) {
        ScrimUtils.get().removeListener(this)
        binding?.dispose()
        binding = null
        media.setFullscreenPlayerAvailable(false)
        snapTo(0f)
        constraintLayout
            .findViewById<View>(R.id.lockscreen_media_player_bottom)
            ?.let(constraintLayout::removeView)
        host?.let(constraintLayout::removeView)
        host = null
        root = null
        notifications = null
    }

    private companion object {
        const val MORPH_STIFFNESS = 240f
        const val OPEN_DAMPING_RATIO = 0.86f
        const val SETTLED_PROGRESS = 0.015f
        const val HIDE_END = 0.5f
        const val FACE_HIDE_END = 0.65f
        const val CLOCK_SHOW_START = 0.35f
        const val CLOCK_SHOW_END = 0.85f
        const val SHORTCUT_SPACING_DP = 16f
        const val FADE_DURATION_MS = 240L
        const val SLEEP_SETTLE_MS = 400L
        const val SCREEN_OFF_TIMEOUT_MS = 2000L
    }
}
