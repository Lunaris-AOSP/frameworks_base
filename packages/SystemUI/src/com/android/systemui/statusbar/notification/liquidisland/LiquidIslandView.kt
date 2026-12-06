/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.liquidisland

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.android.axion.blur.AxBlurBackgroundRenderer
import com.android.axion.blur.AxBlurColors
import com.android.internal.graphics.ColorUtils
import com.android.systemui.res.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class LiquidIslandView(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {

    interface Callback {
        fun onExpandRequested()

        fun onOpenRequested()

        fun onDismissRequested()

        fun onSwipeDismissRequested()

        fun onActionClicked(action: LiquidIslandAction)

        fun onReplySent(action: LiquidIslandAction.Reply, text: CharSequence, isChoice: Boolean)

        fun onInteractionChanged(interacting: Boolean)

        fun onOutsideTouch()

        fun onBackPressed()

        fun onEnterFinished()

        fun onExitFinished()

        fun onCollapseFinished()
    }

    enum class Phase {
        HIDDEN,
        ENTERING,
        SHOWN,
        EXITING,
    }

    var callback: Callback? = null

    var phase = Phase.HIDDEN
        private set

    var isExpanded = false
        private set

    var activeReply: LiquidIslandAction.Reply? = null
        private set

    var isTouching = false
        private set

    private lateinit var compact: View
    private lateinit var compactIcon: ImageView
    private lateinit var compactTitle: TextView
    private lateinit var compactText: TextView
    private lateinit var expanded: View
    private lateinit var expandedAppIcon: ImageView
    private lateinit var expandedAppName: TextView
    private lateinit var expandedTime: TextView
    private lateinit var expandedTitle: TextView
    private lateinit var expandedText: TextView
    private lateinit var expandedLargeIcon: ImageView
    private lateinit var actionsRow: LinearLayout
    private lateinit var replyContainer: View
    private lateinit var replyChoices: LinearLayout
    private lateinit var replyRow: View
    private lateinit var replyText: EditText
    private lateinit var replySend: ImageButton

    private var geometry: LiquidIslandGeometry? = null
    private var style = LiquidIslandStyle.AX_BLUR
    private var content: LiquidIslandContent? = null

    private val density = resources.displayMetrics.density
    private val renderer =
        LiquidDropRenderer(resources.getDimension(R.dimen.liquid_island_highlight_band))
    private val shape = LiquidShape()
    private val blur = AxBlurBackgroundRenderer(this)
    private var blurActive = false
    private var blurAlpha = 0f
    private val bodyRect = RectF()
    private val clipPath = Path()
    private val targetRect = RectF()
    private val touchRect = Rect()
    private val touchSlop = resources.getDimension(R.dimen.liquid_island_touch_slop)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val surfaceColor =
        context.getColor(com.android.internal.R.color.materialColorSurfaceContainerLowest)
    private val glassColor =
        ColorUtils.setAlphaComponent(
            context.getColor(com.android.internal.R.color.materialColorSurfaceContainer),
            GLASS_FALLBACK_ALPHA,
        )
    private val blurTint =
        AxBlurColors.tint(context).let {
            ColorUtils.setAlphaComponent(it, max(Color.alpha(it), MIN_BLUR_TINT_ALPHA))
        }
    private val onSurface = context.getColor(com.android.internal.R.color.materialColorOnSurface)
    private val onSurfaceVariant =
        context.getColor(com.android.internal.R.color.materialColorOnSurfaceVariant)
    private var fillColor = surfaceColor
    private var fillAnimator: ValueAnimator? = null
    private var primaryTextColor = onSurface
    private var secondaryTextColor = onSurfaceVariant
    private var tonalButtonColor = GLASS_BUTTON_COLOR

    private val vibrator = context.getSystemService(Vibrator::class.java)
    private val softTick: VibrationEffect? =
        if (vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK) == true) {
            VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, SOFT_TICK_SCALE)
                .compose()
        } else {
            null
        }

    private var shakeAnimator: ValueAnimator? = null
    private var shakeOffset = 0f
    private var shaking = false
    private val shakeRunnable = Runnable { startShakeCycle() }

    private val touchSlopPx = ViewConfiguration.get(context).scaledTouchSlop
    private val dragDownRange = DRAG_DOWN_RANGE_DP * density
    private val pullRange = PULL_RANGE_DP * density
    private val dismissDistance = DISMISS_DISTANCE_DP * density
    private val expandDistance = EXPAND_DISTANCE_DP * density
    private var velocityTracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var dragDelta = 0f
    private var dragArmed = 0
    private var dragAxis = AXIS_NONE
    private val dragging: Boolean
        get() = dragAxis != AXIS_NONE

    private var swipeOffset = 0f
    private var swipeBase = 0f
    private var swipeVelocity = 0f
    private var swipeExiting = false
    private var swipeAnimator: ValueAnimator? = null
    private val swipeExitInterpolator = PathInterpolator(0.2f, 0.65f, 0.35f, 1f)

    private var drop = 0f
    private var dropAnimator: ValueAnimator? = null
    private var swapAnimator: ValueAnimator? = null
    private var swapAlpha = 1f
    private var landed = false
    private var showImeWhenFocused = false
    private var backRegistered = false

    private val expand =
        LiquidSpring(0f, EXPAND_STIFFNESS, EXPAND_DAMPING, onUpdate = ::updateFrame) {
            if (!isExpanded && phase == Phase.SHOWN) callback?.onCollapseFinished()
        }
    private val wobble = LiquidSpring(0f, WOBBLE_STIFFNESS, WOBBLE_DAMPING, onUpdate = ::updateFrame)
    private val press = LiquidSpring(0f, PRESS_STIFFNESS, 1f, onUpdate = ::updateFrame)
    private val drag =
        LiquidSpring(0f, DRAG_STIFFNESS, DRAG_DAMPING, PIXEL_CHANGE, onUpdate = ::updateFrame)
    private val swipe =
        LiquidSpring(0f, SWIPE_STIFFNESS, SWIPE_DAMPING, PIXEL_CHANGE, onUpdate = ::onSwipeSpring)
    private val pillWidth =
        LiquidSpring(0f, SIZE_STIFFNESS, SIZE_DAMPING, PIXEL_CHANGE, onUpdate = ::updateFrame)
    private val cardHeight =
        LiquidSpring(0f, SIZE_STIFFNESS, SIZE_DAMPING, PIXEL_CHANGE, onUpdate = ::updateFrame)

    private val enterInterpolator = PathInterpolator(0.25f, 0.1f, 0.25f, 1f)
    private val exitInterpolator = PathInterpolator(0.45f, 0f, 0.8f, 0.4f)
    private val flingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4f

    private val gestures =
        GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent) = true

                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    softHaptic()
                    if (isExpanded) {
                        callback?.onOpenRequested()
                    } else {
                        callback?.onExpandRequested()
                    }
                    return true
                }

                override fun onLongPress(e: MotionEvent) {
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    callback?.onOpenRequested()
                }
            },
        )

    private val insetsListener =
        ViewTreeObserver.OnComputeInternalInsetsListener { info ->
            info.setTouchableInsets(ViewTreeObserver.InternalInsetsInfo.TOUCHABLE_INSETS_REGION)
            info.touchableRegion.setEmpty()
            if (isInteractive) {
                targetBounds(targetRect)
                targetRect.roundOut(touchRect)
                info.touchableRegion.set(touchRect)
            }
        }

    private val backCallback = OnBackInvokedCallback { callback?.onBackPressed() }

    private val isInteractive: Boolean
        get() = phase == Phase.SHOWN || (phase == Phase.ENTERING && drop > INTERACTIVE_PROGRESS)

    override fun onFinishInflate() {
        super.onFinishInflate()
        compact = requireViewById(R.id.liquid_island_compact)
        compactIcon = requireViewById(R.id.liquid_island_compact_icon)
        compactTitle = requireViewById(R.id.liquid_island_compact_title)
        compactText = requireViewById(R.id.liquid_island_compact_text)
        expanded = requireViewById(R.id.liquid_island_expanded)
        expandedAppIcon = requireViewById(R.id.liquid_island_expanded_app_icon)
        expandedAppName = requireViewById(R.id.liquid_island_expanded_app_name)
        expandedTime = requireViewById(R.id.liquid_island_expanded_time)
        expandedTitle = requireViewById(R.id.liquid_island_expanded_title)
        expandedText = requireViewById(R.id.liquid_island_expanded_text)
        expandedLargeIcon = requireViewById(R.id.liquid_island_expanded_large_icon)
        actionsRow = requireViewById(R.id.liquid_island_expanded_actions)
        replyContainer = requireViewById(R.id.liquid_island_expanded_reply)
        replyChoices = requireViewById(R.id.liquid_island_expanded_reply_choices)
        replyRow = requireViewById(R.id.liquid_island_expanded_reply_row)
        replyText = requireViewById(R.id.liquid_island_expanded_reply_text)
        replySend = requireViewById(R.id.liquid_island_expanded_reply_send)

        setWillNotDraw(false)
        compactIcon.clipToOutline = true
        compactIcon.outlineProvider = ovalOutline
        expandedAppIcon.clipToOutline = true
        expandedAppIcon.outlineProvider = ovalOutline
        expandedLargeIcon.clipToOutline = true
        expandedLargeIcon.outlineProvider = roundedOutline(12f * density)
        replySend.imageTintList = ColorStateList.valueOf(onSurface)
        replySend.setOnClickListener { sendReply() }
        replyText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendReply()
                true
            } else {
                false
            }
        }
        compact.accessibilityDelegate = islandAccessibility(compactMode = true)
        expanded.accessibilityDelegate = islandAccessibility(compactMode = false)
        compact.visibility = INVISIBLE
        expanded.visibility = INVISIBLE
        applyStyle()
    }

    fun setGeometry(geometry: LiquidIslandGeometry) {
        this.geometry = geometry
        requestLayout()
        updateFrame()
    }

    fun setStyle(style: LiquidIslandStyle) {
        if (this.style == style) return
        this.style = style
        applyStyle()
        updateFrame()
    }

    fun bind(content: LiquidIslandContent, animate: Boolean) {
        val replaced = this.content?.key != content.key
        if (animate && phase == Phase.SHOWN && !isExpanded) {
            swapContent { applyContent(content) }
            wobble.animateTo(0f, if (replaced) SWAP_WOBBLE_VELOCITY else UPDATE_WOBBLE_VELOCITY)
        } else {
            applyContent(content)
        }
    }

    fun playEnter() {
        if (phase == Phase.SHOWN || phase == Phase.ENTERING) return
        if (swipeExiting) {
            swipeExiting = false
            resetSwipe()
            dropAnimator?.cancel()
            drop = 0f
            isExpanded = false
            expand.snapTo(0f)
        }
        phase = Phase.ENTERING
        rootView.accessibilityPaneTitle =
            content?.let { context.getString(R.string.liquid_island_pane_title, it.appName) }
        if (drag.value != 0f) drag.animateTo(0f)
        animateDrop(1f, ENTER_DURATION, enterInterpolator) {
            phase = Phase.SHOWN
            updateShake()
            invalidate()
            callback?.onEnterFinished()
        }
    }

    fun playExit(fast: Boolean) {
        if (phase == Phase.HIDDEN) {
            callback?.onExitFinished()
            return
        }
        phase = Phase.EXITING
        updateShake()
        rootView.accessibilityPaneTitle = null
        isExpanded = false
        expand.setSpring(COLLAPSE_STIFFNESS, 1f)
        expand.animateTo(0f)
        press.animateTo(0f)
        animateDrop(0f, if (fast) EXIT_FAST_DURATION else EXIT_DURATION, exitInterpolator) {
            phase = Phase.HIDDEN
            drag.snapTo(0f)
            callback?.onExitFinished()
        }
        invalidate()
    }

    fun playSwipeExit() {
        val width = geometry?.cardWidth ?: 0f
        if (phase != Phase.SHOWN || swipeOffset == 0f || width <= 0f) {
            playExit(fast = true)
            return
        }
        phase = Phase.EXITING
        swipeExiting = true
        updateShake()
        rootView.accessibilityPaneTitle = null
        swipe.cancel()
        val direction =
            when {
                swipeOffset > 0f -> 1f
                swipeOffset < 0f -> -1f
                else -> if (swipeVelocity >= 0f) 1f else -1f
            }
        val target = direction * width * SWIPE_EXIT_DISTANCE
        val speed = max(abs(swipeVelocity), SWIPE_MIN_EXIT_SPEED_DP * density)
        if (!ValueAnimator.areAnimatorsEnabled()) {
            finishSwipeExit()
            return
        }
        var canceled = false
        swipeAnimator =
            ValueAnimator.ofFloat(swipeOffset, target).apply {
                duration =
                    (abs(target - swipeOffset) / speed * 1000f)
                        .toLong()
                        .coerceIn(SWIPE_EXIT_MIN_DURATION, SWIPE_EXIT_MAX_DURATION)
                interpolator = swipeExitInterpolator
                addUpdateListener {
                    swipeOffset = it.animatedValue as Float
                    applySwipe()
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationCancel(animation: Animator) {
                            canceled = true
                        }

                        override fun onAnimationEnd(animation: Animator) {
                            if (swipeAnimator === animation) swipeAnimator = null
                            if (!canceled) finishSwipeExit()
                        }
                    }
                )
                start()
            }
    }

    private fun finishSwipeExit() {
        swipeExiting = false
        dropAnimator?.cancel()
        drop = 0f
        phase = Phase.HIDDEN
        isExpanded = false
        expand.snapTo(0f)
        drag.snapTo(0f)
        resetSwipe()
        callback?.onExitFinished()
    }

    private fun onSwipeSpring() {
        swipeOffset = swipe.value
        applySwipe()
    }

    private fun applySwipe() {
        val width = geometry?.cardWidth ?: return
        if (width <= 0f) return
        val fraction = swipeOffset / width
        val progress = abs(fraction)
        translationX = swipeOffset
        rotation = SWIPE_TILT_DEGREES * fraction.coerceIn(-SWIPE_MAX_FRACTION, SWIPE_MAX_FRACTION)
        val scale = 1f - SWIPE_SCALE * progress.coerceAtMost(1f)
        scaleX = scale
        scaleY = scale
        alpha = 1f - smooth(SWIPE_FADE_START, SWIPE_FADE_END, progress)
        updateFrame()
    }

    private fun resetSwipe() {
        swipeAnimator?.cancel()
        swipeAnimator = null
        swipeBase = 0f
        swipeVelocity = 0f
        if (swipeOffset == 0f && swipe.value == 0f && translationX == 0f && alpha == 1f) return
        swipe.snapTo(0f)
        swipeOffset = 0f
        translationX = 0f
        rotation = 0f
        scaleX = 1f
        scaleY = 1f
        alpha = 1f
        updateFrame()
    }

    fun snapToShown(expanded: Boolean) {
        dropAnimator?.cancel()
        drop = 1f
        landed = true
        phase = Phase.SHOWN
        isExpanded = expanded
        expand.snapTo(if (expanded) 1f else 0f)
        wobble.snapTo(0f)
        press.snapTo(0f)
        drag.snapTo(0f)
        resetSwipe()
        updateShake()
        invalidate()
    }

    fun reset() {
        dropAnimator?.cancel()
        swapAnimator?.cancel()
        drop = 0f
        swapAlpha = 1f
        phase = Phase.HIDDEN
        isExpanded = false
        isTouching = false
        dragAxis = AXIS_NONE
        swipeExiting = false
        resetSwipe()
        hideReply()
        fillAnimator?.cancel()
        expand.snapTo(0f)
        wobble.snapTo(0f)
        press.snapTo(0f)
        drag.snapTo(0f)
        content = null
        updateShake()
        rootView.accessibilityPaneTitle = null
        setBackEnabled(false)
    }

    fun setExpanded(expanded: Boolean) {
        if (isExpanded == expanded || phase == Phase.EXITING || phase == Phase.HIDDEN) return
        isExpanded = expanded
        if (expanded) {
            expand.setSpring(EXPAND_STIFFNESS, EXPAND_DAMPING)
        } else {
            expand.setSpring(COLLAPSE_STIFFNESS, COLLAPSE_DAMPING)
            hideReply()
        }
        expand.animateTo(if (expanded) 1f else 0f)
        updateShake()
        invalidate()
    }

    fun showReply(action: LiquidIslandAction.Reply) {
        activeReply = action
        replyChoices.removeAllViews()
        action.choices.forEachIndexed { index, choice ->
            replyChoices.addView(
                makeButton(choice, tonalButtonColor, primaryTextColor) {
                    callback?.onReplySent(action, choice, isChoice = true)
                },
                buttonParams(index),
            )
        }
        replyChoices.visibility = if (action.choices.isEmpty()) GONE else VISIBLE
        replyRow.visibility = if (action.allowsFreeForm) VISIBLE else GONE
        replyRow.background = pill(tonalButtonColor)
        replyText.hint = action.input.label?.takeUnless { it.isBlank() }
            ?: context.getString(R.string.liquid_island_reply_hint)
        replyText.text = null
        replyContainer.visibility = VISIBLE
        actionsRow.visibility = GONE
        if (action.allowsFreeForm) {
            showImeWhenFocused = true
            replyText.requestFocus()
            if (hasWindowFocus()) showIme()
        }
        requestLayout()
    }

    fun hideReply() {
        if (activeReply == null && replyContainer.visibility != VISIBLE) return
        activeReply = null
        showImeWhenFocused = false
        replyText.windowInsetsController?.hide(WindowInsets.Type.ime())
        replyText.clearFocus()
        replyText.text = null
        replyContainer.visibility = GONE
        actionsRow.visibility = if (actionsRow.childCount > 0) VISIBLE else GONE
        requestLayout()
    }

    val isImeVisible: Boolean
        get() = rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true

    fun setBackEnabled(enabled: Boolean) {
        if (enabled == backRegistered) return
        val dispatcher = findOnBackInvokedDispatcher()
        if (dispatcher == null) {
            if (!enabled) backRegistered = false
            return
        }
        if (enabled) {
            dispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                backCallback,
            )
        } else {
            dispatcher.unregisterOnBackInvokedCallback(backCallback)
        }
        backRegistered = enabled
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus && showImeWhenFocused) showIme()
    }

    private fun showIme() {
        showImeWhenFocused = false
        replyText.requestFocus()
        replyText.windowInsetsController?.show(WindowInsets.Type.ime())
    }

    private fun sendReply() {
        val action = activeReply ?: return
        val text = replyText.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        callback?.onReplySent(action, text, isChoice = false)
    }

    private fun applyContent(content: LiquidIslandContent) {
        val previous = this.content
        this.content = content
        applyColors(animate = previous != null && phase != Phase.HIDDEN)
        compactTitle.text = content.title
        compactText.text = content.text
        compactText.visibility = if (content.text.isBlank()) GONE else VISIBLE
        compactIcon.setImageDrawable(copyOf(content.largeIcon ?: content.appIcon))
        compact.contentDescription = content.accessibilityText

        expandedAppIcon.setImageDrawable(copyOf(content.appIcon))
        expandedAppName.text = content.appName
        expandedTime.text = content.time
        expandedTime.visibility = if (content.time.isNullOrEmpty()) GONE else VISIBLE
        expandedTitle.text = content.title
        expandedText.text = content.expandedText
        expandedText.visibility = if (content.expandedText.isBlank()) GONE else VISIBLE
        expandedLargeIcon.setImageDrawable(copyOf(content.largeIcon))
        expandedLargeIcon.visibility = if (content.largeIcon != null) VISIBLE else GONE

        actionsRow.removeAllViews()
        content.actions.forEachIndexed { index, action ->
            val (background, foreground) = actionColors(action)
            actionsRow.addView(
                makeButton(action.label, background, foreground) {
                    callback?.onActionClicked(action)
                },
                buttonParams(index),
            )
        }
        val reply = activeReply
        if (reply != null) {
            val updated =
                content.actions.filterIsInstance<LiquidIslandAction.Reply>().firstOrNull {
                    it.index == reply.index
                }
            if (previous?.key != content.key || updated == null) {
                hideReply()
            } else {
                activeReply = updated
            }
        }
        actionsRow.visibility =
            if (content.actions.isEmpty() || activeReply != null) GONE else VISIBLE
        if (phase != Phase.HIDDEN) {
            rootView.accessibilityPaneTitle =
                context.getString(R.string.liquid_island_pane_title, content.appName)
        }
        updateShake()
        requestLayout()
    }

    private fun softHaptic() {
        if (!isHapticFeedbackEnabled) return
        val effect = softTick
        val vibrator = vibrator
        if (effect != null && vibrator != null && vibrator.hasVibrator()) {
            vibrator.vibrate(effect, TOUCH_VIBRATION)
        } else {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    private fun updateShake() {
        val shouldShake =
            content?.isRinging == true &&
                phase == Phase.SHOWN &&
                !isExpanded &&
                !isTouching &&
                !dragging &&
                isAttachedToWindow &&
                ValueAnimator.areAnimatorsEnabled()
        if (shouldShake == shaking) return
        shaking = shouldShake
        if (shouldShake) {
            startShakeCycle()
        } else {
            stopShake()
            updateFrame()
        }
    }

    private fun stopShake() {
        shaking = false
        removeCallbacks(shakeRunnable)
        shakeAnimator?.cancel()
        shakeAnimator = null
        shakeOffset = 0f
    }

    private fun startShakeCycle() {
        if (!shaking) return
        val amplitude = SHAKE_AMPLITUDE_DP * density
        shakeAnimator?.cancel()
        shakeAnimator =
            ValueAnimator.ofFloat(0f, SHAKE_ACTIVE.toFloat()).apply {
                duration = SHAKE_ACTIVE
                interpolator = null
                addUpdateListener {
                    val t = it.animatedValue as Float
                    shakeOffset =
                        amplitude *
                            sin(PI.toFloat() * t / SHAKE_ACTIVE) *
                            sin(2f * PI.toFloat() * t / SHAKE_CYCLE)
                    updateFrame()
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        private var canceled = false

                        override fun onAnimationCancel(animation: Animator) {
                            canceled = true
                        }

                        override fun onAnimationEnd(animation: Animator) {
                            if (shakeAnimator === animation) shakeAnimator = null
                            if (canceled || !shaking) return
                            shakeOffset = 0f
                            updateFrame()
                            postDelayed(shakeRunnable, SHAKE_PERIOD - SHAKE_ACTIVE)
                        }
                    }
                )
                start()
            }
    }

    private fun applyColors(animate: Boolean) {
        val fill =
            when (style) {
                LiquidIslandStyle.SURFACE_DARK -> surfaceColor
                LiquidIslandStyle.AX_BLUR -> glassColor
                LiquidIslandStyle.APP_ICON ->
                    content?.iconColor?.let { ColorUtils.setAlphaComponent(it, 0xFF) }
                        ?: surfaceColor
            }
        if (style == LiquidIslandStyle.APP_ICON) {
            val light =
                ColorUtils.calculateContrast(DARK_TEXT, fill) >
                    ColorUtils.calculateContrast(Color.WHITE, fill)
            primaryTextColor = if (light) DARK_TEXT else Color.WHITE
            secondaryTextColor =
                ColorUtils.setAlphaComponent(primaryTextColor, SECONDARY_TEXT_ALPHA)
            tonalButtonColor =
                ColorUtils.setAlphaComponent(
                    primaryTextColor,
                    if (light) LIGHT_TONAL_ALPHA else DARK_TONAL_ALPHA,
                )
        } else {
            primaryTextColor = onSurface
            secondaryTextColor = onSurfaceVariant
            tonalButtonColor =
                if (style == LiquidIslandStyle.AX_BLUR) {
                    GLASS_BUTTON_COLOR
                } else {
                    context.getColor(com.android.internal.R.color.materialColorSurfaceContainerHigh)
                }
        }
        compactTitle.setTextColor(primaryTextColor)
        expandedTitle.setTextColor(primaryTextColor)
        compactText.setTextColor(secondaryTextColor)
        expandedText.setTextColor(secondaryTextColor)
        expandedAppName.setTextColor(secondaryTextColor)
        expandedTime.setTextColor(secondaryTextColor)
        replyText.setTextColor(primaryTextColor)
        replyText.setHintTextColor(secondaryTextColor)
        replySend.imageTintList = ColorStateList.valueOf(primaryTextColor)
        replySend.background =
            RippleDrawable(
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(primaryTextColor, 0x33)),
                GradientDrawable().apply {
                    setShape(GradientDrawable.OVAL)
                    setColor(ColorUtils.setAlphaComponent(primaryTextColor, SEND_BUTTON_ALPHA))
                },
                null,
            )

        fillAnimator?.cancel()
        if (!animate || fill == fillColor || !ValueAnimator.areAnimatorsEnabled()) {
            fillColor = fill
            invalidate()
            return
        }
        fillAnimator =
            ValueAnimator.ofArgb(fillColor, fill).apply {
                duration = SWAP_DURATION
                addUpdateListener {
                    fillColor = it.animatedValue as Int
                    invalidate()
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            if (fillAnimator === animation) fillAnimator = null
                        }
                    }
                )
                start()
            }
    }

    private fun copyOf(drawable: Drawable?): Drawable? =
        drawable?.constantState?.newDrawable()?.mutate() ?: drawable

    private fun swapContent(apply: () -> Unit) {
        swapAnimator?.cancel()
        var applied = false
        swapAnimator =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = SWAP_DURATION
                addUpdateListener {
                    val t = it.animatedFraction
                    if (!applied && t >= 0.5f) {
                        applied = true
                        apply()
                    }
                    swapAlpha = abs(1f - 2f * t)
                    updateFrame()
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            if (!applied) apply()
                            swapAlpha = 1f
                            updateFrame()
                        }
                    }
                )
                start()
            }
    }

    private fun animateDrop(
        target: Float,
        fullDuration: Long,
        interpolator: PathInterpolator,
        onEnd: () -> Unit,
    ) {
        dropAnimator?.cancel()
        val start = drop
        if (target > start && start < LANDING_PROGRESS) landed = false
        if (!ValueAnimator.areAnimatorsEnabled() || start == target) {
            drop = target
            updateFrame()
            onEnd()
            return
        }
        var canceled = false
        dropAnimator =
            ValueAnimator.ofFloat(start, target).apply {
                duration = (abs(target - start) * fullDuration).toLong().coerceAtLeast(MIN_DURATION)
                this.interpolator = interpolator
                addUpdateListener {
                    drop = it.animatedValue as Float
                    if (!landed && target > start && drop >= LANDING_PROGRESS) {
                        landed = true
                        wobble.animateTo(0f, LANDING_WOBBLE_VELOCITY)
                    }
                    updateFrame()
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationCancel(animation: Animator) {
                            canceled = true
                        }

                        override fun onAnimationEnd(animation: Animator) {
                            if (dropAnimator === animation) dropAnimator = null
                            if (!canceled) onEnd()
                        }
                    }
                )
                start()
            }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val g = geometry
        if (g != null) {
            val pillHeight = MeasureSpec.makeMeasureSpec(g.pillHeight.roundToInt(), MeasureSpec.EXACTLY)
            compact.measure(
                MeasureSpec.makeMeasureSpec(g.pillMaxWidth.roundToInt(), MeasureSpec.AT_MOST),
                pillHeight,
            )
            val pillWidth =
                compact.measuredWidth.toFloat().coerceIn(g.pillMinWidth, g.pillMaxWidth).roundToInt()
            compact.measure(MeasureSpec.makeMeasureSpec(pillWidth, MeasureSpec.EXACTLY), pillHeight)
            expanded.measure(
                MeasureSpec.makeMeasureSpec(g.cardWidth.roundToInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(g.cardMaxHeight.roundToInt(), MeasureSpec.AT_MOST),
            )
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        compact.layout(0, 0, compact.measuredWidth, compact.measuredHeight)
        expanded.layout(0, 0, expanded.measuredWidth, expanded.measuredHeight)
        val g = geometry ?: return
        val pill = compact.measuredWidth.toFloat()
        val card = max(expanded.measuredHeight.toFloat(), g.pillHeight)
        val visible = phase == Phase.SHOWN && pillWidth.value > 0f
        if (pill != pillWidth.target || pillWidth.value <= 0f) {
            if (visible && !isExpanded) pillWidth.animateTo(pill) else pillWidth.snapTo(pill)
        }
        if (card != cardHeight.target || cardHeight.value <= 0f) {
            if (visible && isExpanded) cardHeight.animateTo(card) else cardHeight.snapTo(card)
        }
    }

    private fun updateFrame() {
        val g = geometry ?: return
        if (pillWidth.value <= 0f) return
        val x = expand.value.coerceIn(-0.05f, 1.06f)
        val settledX = x.coerceIn(0f, 1f)
        val pillW = pillWidth.value
        val pillH = g.pillHeight
        var w = lerp(pillW, g.cardWidth, x)
        var h = lerp(pillH, cardHeight.value, x)
        val radius = lerp(pillH / 2f, g.cardRadius, settledX)
        val cx = lerp(g.centerXFor(pillW), g.centerXFor(g.cardWidth), settledX) + shakeOffset
        val wob = wobble.value
        w *= 1f + WOBBLE_X * wob
        h *= 1f - WOBBLE_Y * wob
        val pressScale = 1f - PRESS_SCALE * press.value
        var top = g.top + h * (1f - pressScale) / 2f
        w *= pressScale
        h *= pressScale
        val dragValue = drag.value
        val down = max(dragValue, 0f)
        val pull = (-min(dragValue, 0f) / pullRange).coerceIn(0f, 1f)
        if (down > 0f) {
            w *= 1f - DRAG_SQUEEZE * (down / dragDownRange).coerceAtMost(1f)
            h += down * DRAG_STRETCH
            top += down * DRAG_SHIFT
        }

        val e = drop
        if (e >= 1f) {
            setBody(cx, top + h / 2f, w, h, radius)
            shape.sourceRadius = 0f
            shape.smoothing = 0f
        } else {
            val source = g.sourceRadius
            val grow = smooth(0f, 0.42f, e)
            val travel = smooth(0.2f, 0.78f, e)
            val spread = smooth(0.56f, 1f, e)
            val dropRadius = lerp(source * 0.55f, pillH * 0.5f, grow) * smooth(0f, 0.08f, e)
            val stretch = sin(PI.toFloat() * travel) * 0.45f * (1f - spread)
            val bodyW = lerp(2f * dropRadius * (1f - 0.3f * stretch), w, spread)
            val bodyH = lerp(2f * dropRadius * (1f + stretch), h, spread)
            val bodyRadius = lerp(min(bodyW, bodyH) / 2f, radius, spread)
            val startY = g.sourceY + source * 0.2f
            setBody(
                lerp(g.sourceX, cx, travel),
                lerp(startY, top + bodyH / 2f, travel),
                bodyW,
                bodyH,
                bodyRadius,
            )
            shape.sourceX = g.sourceX
            shape.sourceY = g.sourceY
            shape.sourceRadius = source * 0.95f * smooth(0f, 0.1f, e) * (1f - smooth(0.5f, 0.86f, e))
            shape.smoothing = (source * 2.6f + dropRadius) * (1f - smooth(0.4f, 0.7f, e))
        }
        if (pull > 0f && shape.hasBody) {
            val p = pull * smooth(0f, 0.15f, e)
            shape.bodyCenterY -= p * max(shape.bodyTop - g.sourceY, 0f) * PULL_SHIFT
            shape.bodyHalfWidth *= 1f - PULL_SQUEEZE * p
            shape.bodyHalfHeight *= 1f - PULL_FLATTEN * p
            shape.sourceX = g.sourceX
            shape.sourceY = g.sourceY
            shape.sourceRadius = max(shape.sourceRadius, g.sourceRadius * 0.9f * p)
            shape.smoothing =
                max(shape.smoothing, (g.sourceRadius * 2.6f + shape.bodyHalfHeight) * p)
        }

        val swipeProgress = if (g.cardWidth > 0f) abs(swipeOffset) / g.cardWidth else 0f
        blurAlpha =
            if (style == LiquidIslandStyle.AX_BLUR) {
                smooth(0.86f, 1f, e) *
                    (1f - smooth(0f, 0.35f, pull)) *
                    (1f - smooth(0f, SWIPE_BLUR_FADE, swipeProgress))
            } else {
                0f
            }
        val active = blurAlpha > 0f && isAttachedToWindow
        if (blurActive && !active) blur.clearCrossWindowBlur()
        blurActive = active

        val reveal = smooth(0.8f, 1f, e) * (1f - PULL_CONTENT_FADE * smooth(0f, 1f, pull))
        val compactAlpha = reveal * swapAlpha * (1f - smooth(0f, 0.35f, settledX))
        val expandedAlpha = reveal * smooth(0.45f, 1f, settledX)
        compact.alpha = compactAlpha
        compact.visibility = if (compactAlpha > 0.01f) VISIBLE else INVISIBLE
        compact.translationX = shape.bodyCenterX - compact.width / 2f
        compact.translationY = shape.bodyCenterY - compact.height / 2f
        val scale = lerp(0.9f, 1f, reveal) * pressScale
        compact.scaleX = scale
        compact.scaleY = scale
        expanded.alpha = expandedAlpha
        expanded.visibility = if (expandedAlpha > 0.01f) VISIBLE else INVISIBLE
        expanded.translationX = shape.bodyCenterX - expanded.width / 2f
        expanded.translationY = shape.bodyTop
        invalidate()
    }

    private fun setBody(cx: Float, cy: Float, width: Float, height: Float, radius: Float) {
        shape.bodyCenterX = cx
        shape.bodyCenterY = cy
        shape.bodyHalfWidth = max(width, 0f) / 2f
        shape.bodyHalfHeight = max(height, 0f) / 2f
        shape.bodyRadius = radius
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (shape.isEmpty || phase == Phase.HIDDEN) return
        drawLiquid(canvas)
        if (!shape.hasBody) return
        if (compact.visibility != VISIBLE && expanded.visibility != VISIBLE) return
        val save = canvas.save()
        bodyRect.set(shape.bodyLeft, shape.bodyTop, shape.bodyRight, shape.bodyBottom)
        val radius = min(shape.bodyRadius, min(shape.bodyHalfWidth, shape.bodyHalfHeight))
        clipPath.rewind()
        clipPath.addRoundRect(bodyRect, radius, radius, Path.Direction.CW)
        canvas.clipPath(clipPath)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(save)
    }

    private fun drawLiquid(canvas: Canvas) {
        val radius = min(shape.bodyRadius, min(shape.bodyHalfWidth, shape.bodyHalfHeight))
        val expandedAmount = expand.value.coerceIn(0f, 1f)
        if (style != LiquidIslandStyle.AX_BLUR && expandedAmount > 0f && shape.hasBody) {
            shadowPaint.color = fillColor
            shadowPaint.setShadowLayer(
                SHADOW_RADIUS_DP * density * expandedAmount,
                0f,
                SHADOW_OFFSET_DP * density * expandedAmount,
                Color.argb((SHADOW_ALPHA * expandedAmount).roundToInt(), 0, 0, 0),
            )
            canvas.drawRoundRect(
                shape.bodyLeft,
                shape.bodyTop,
                shape.bodyRight,
                shape.bodyBottom,
                radius,
                radius,
                shadowPaint,
            )
        }
        var drewBlur = false
        if (blurActive && shape.hasBody) {
            drewBlur =
                blur.draw(
                    canvas,
                    shape.bodyLeft.roundToInt(),
                    shape.bodyTop.roundToInt(),
                    shape.bodyRight.roundToInt(),
                    shape.bodyBottom.roundToInt(),
                    radius,
                    blurTint,
                    (blurAlpha * 255).roundToInt(),
                )
        }
        when (style) {
            LiquidIslandStyle.SURFACE_DARK,
            LiquidIslandStyle.APP_ICON ->
                renderer.draw(canvas, shape, fillColor, DARK_RIM, DARK_GLOSS)
            LiquidIslandStyle.AX_BLUR -> {
                val fill =
                    if (drewBlur) {
                        ColorUtils.setAlphaComponent(
                            glassColor,
                            (GLASS_FALLBACK_ALPHA * (1f - blurAlpha)).roundToInt(),
                        )
                    } else {
                        glassColor
                    }
                renderer.draw(canvas, shape, fill, GLASS_RIM, GLASS_GLOSS)
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> {
                callback?.onOutsideTouch()
                return true
            }
            MotionEvent.ACTION_DOWN -> {
                targetBounds(targetRect)
                if (!isInteractive || !targetRect.contains(ev.x, ev.y)) return false
                downX = ev.x
                downY = ev.y
                dragDelta = 0f
                dragAxis = AXIS_NONE
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain()
                setTouching(true)
                if (!isExpanded) press.animateTo(1f)
            }
        }
        velocityTracker?.addMovement(ev)
        val handled = super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (dragging) finishDrag(ev.actionMasked == MotionEvent.ACTION_CANCEL)
            velocityTracker?.recycle()
            velocityTracker = null
            press.animateTo(0f)
            setTouching(false)
        }
        return handled
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_MOVE && !dragging) {
            val axis = dragAxisFor(ev)
            if (axis != AXIS_NONE) startDrag(ev, axis)
        }
        return dragging
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_MOVE) {
            if (!dragging) {
                val axis = dragAxisFor(event)
                if (axis != AXIS_NONE) startDrag(event, axis)
            }
            when (dragAxis) {
                AXIS_VERTICAL -> {
                    updateDrag(event.y - downY)
                    return true
                }
                AXIS_HORIZONTAL -> {
                    updateSwipe(event.x - downX)
                    return true
                }
            }
        }
        if (dragging) return true
        gestures.onTouchEvent(event)
        return true
    }

    private fun dragAxisFor(event: MotionEvent): Int {
        if (phase != Phase.SHOWN) return AXIS_NONE
        val dx = abs(event.x - downX)
        val dy = abs(event.y - downY)
        return when {
            dy > touchSlopPx && dy > dx -> AXIS_VERTICAL
            isExpanded && activeReply == null && dx > touchSlopPx && dx > dy -> AXIS_HORIZONTAL
            else -> AXIS_NONE
        }
    }

    private fun startDrag(event: MotionEvent, axis: Int) {
        dragAxis = axis
        dragArmed = 0
        if (axis == AXIS_HORIZONTAL) {
            swipe.cancel()
            swipeBase = swipeOffset
            pivotX = shape.bodyCenterX
            pivotY = shape.bodyCenterY
        }
        press.animateTo(0f)
        val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
        gestures.onTouchEvent(cancel)
        cancel.recycle()
        updateShake()
    }

    private fun updateDrag(delta: Float) {
        dragDelta = delta
        val visual =
            if (delta >= 0f) {
                dragDownRange * (1f - exp(-delta / dragDownRange))
            } else {
                -pullRange * (1f - exp(delta / pullRange))
            }
        drag.snapTo(visual)
        val armed =
            when {
                delta <= -dismissDistance -> -1
                !isExpanded && delta >= expandDistance -> 1
                else -> 0
            }
        if (armed != dragArmed) {
            if (armed != 0) softHaptic()
            dragArmed = armed
        }
    }

    private fun updateSwipe(delta: Float) {
        val width = geometry?.cardWidth ?: return
        swipe.snapTo(swipeBase + delta)
        val armed = if (abs(swipeOffset) >= width * SWIPE_DISMISS_FRACTION) 1 else 0
        if (armed != dragArmed) {
            if (armed != 0) softHaptic()
            dragArmed = armed
        }
    }

    private fun finishSwipe(canceled: Boolean) {
        val velocity =
            velocityTracker?.let {
                it.computeCurrentVelocity(1000)
                it.xVelocity
            } ?: 0f
        val width = geometry?.cardWidth ?: 0f
        val offset = swipeOffset
        val flung =
            abs(velocity) > flingVelocity &&
                offset != 0f &&
                (velocity > 0f) == (offset > 0f)
        val dismiss =
            !canceled && width > 0f && (abs(offset) >= width * SWIPE_DISMISS_FRACTION || flung)
        if (dismiss) {
            swipeVelocity = velocity
            callback?.onSwipeDismissRequested()
            if (!swipeExiting) swipe.animateTo(0f, velocity)
        } else {
            swipe.animateTo(0f, velocity)
        }
    }

    private fun finishDrag(canceled: Boolean) {
        val axis = dragAxis
        dragAxis = AXIS_NONE
        dragArmed = 0
        if (axis == AXIS_HORIZONTAL) {
            finishSwipe(canceled)
            updateShake()
            return
        }
        val velocity =
            velocityTracker?.let {
                it.computeCurrentVelocity(1000)
                it.yVelocity
            } ?: 0f
        val delta = dragDelta
        val dismiss =
            !canceled && (delta <= -dismissDistance || (delta < 0f && velocity < -flingVelocity))
        val expandNow =
            !canceled &&
                !isExpanded &&
                (delta >= expandDistance || (delta > 0f && velocity > flingVelocity))
        when {
            dismiss -> {
                drag.cancel()
                callback?.onDismissRequested()
                if (phase != Phase.EXITING) drag.animateTo(0f)
            }
            expandNow -> {
                drag.animateTo(0f)
                callback?.onExpandRequested()
            }
            else -> drag.animateTo(0f)
        }
        updateShake()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) callback?.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun setTouching(touching: Boolean) {
        if (isTouching == touching) return
        isTouching = touching
        updateShake()
        callback?.onInteractionChanged(touching)
    }

    private fun targetBounds(out: RectF) {
        val g = geometry
        if (g == null) {
            out.setEmpty()
            return
        }
        val width = if (isExpanded) g.cardWidth else pillWidth.target
        val height = if (isExpanded) cardHeight.target else g.pillHeight
        val cx = g.centerXFor(width)
        out.set(cx - width / 2f, g.top, cx + width / 2f, g.top + height)
        out.inset(-touchSlop, -touchSlop)
    }

    private fun applyStyle() {
        blur.setEnabled(style == LiquidIslandStyle.AX_BLUR)
        if (style != LiquidIslandStyle.AX_BLUR && blurActive) {
            blur.clearCrossWindowBlur()
            blurActive = false
        }
        if (!::actionsRow.isInitialized) return
        applyColors(animate = false)
        content?.let { applyContent(it) }
        activeReply?.let { replyRow.background = pill(tonalButtonColor) }
    }

    private fun actionColors(action: LiquidIslandAction): Pair<Int, Int> =
        if (action is LiquidIslandAction.Call) {
            val color =
                if (action.kind == LiquidIslandAction.Call.Kind.ANSWER) {
                    context.getColor(R.color.liquid_island_call_answer)
                } else {
                    context.getColor(R.color.liquid_island_call_decline)
                }
            color to Color.WHITE
        } else {
            tonalButtonColor to primaryTextColor
        }

    private fun makeButton(
        label: CharSequence,
        background: Int,
        foreground: Int,
        onClick: () -> Unit,
    ): Button =
        Button(context).apply {
            text = label
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minHeight = 0
            minimumHeight = 0
            minWidth = 0
            minimumWidth = 0
            stateListAnimator = null
            setTextColor(foreground)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = compactTitle.typeface
            val horizontal = (12 * density).roundToInt()
            setPadding(horizontal, 0, horizontal, 0)
            this.background =
                RippleDrawable(
                    ColorStateList.valueOf(ColorUtils.setAlphaComponent(foreground, 0x33)),
                    pill(background),
                    null,
                )
            setOnClickListener { onClick() }
        }

    private fun pill(color: Int) =
        GradientDrawable().apply {
            cornerRadius = resources.getDimension(R.dimen.liquid_island_action_height) / 2f
            setColor(color)
        }

    private fun buttonParams(index: Int) =
        LinearLayout.LayoutParams(
                0,
                resources.getDimensionPixelSize(R.dimen.liquid_island_action_height),
                1f,
            )
            .apply {
                if (index > 0) {
                    marginStart = resources.getDimensionPixelSize(R.dimen.liquid_island_action_spacing)
                }
            }

    private fun islandAccessibility(compactMode: Boolean) =
        object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.isClickable = true
                info.isLongClickable = true
                info.isDismissable = true
                info.addAction(
                    AccessibilityAction(
                        AccessibilityNodeInfo.ACTION_CLICK,
                        context.getString(
                            if (compactMode) {
                                R.string.liquid_island_accessibility_expand
                            } else {
                                R.string.liquid_island_accessibility_open
                            }
                        ),
                    )
                )
                info.addAction(
                    AccessibilityAction(
                        AccessibilityNodeInfo.ACTION_LONG_CLICK,
                        context.getString(R.string.liquid_island_accessibility_open),
                    )
                )
                info.addAction(
                    AccessibilityAction(
                        AccessibilityNodeInfo.ACTION_DISMISS,
                        context.getString(R.string.liquid_island_accessibility_dismiss),
                    )
                )
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                when (action) {
                    AccessibilityNodeInfo.ACTION_CLICK ->
                        if (compactMode) callback?.onExpandRequested() else callback?.onOpenRequested()
                    AccessibilityNodeInfo.ACTION_LONG_CLICK -> callback?.onOpenRequested()
                    AccessibilityNodeInfo.ACTION_DISMISS -> callback?.onDismissRequested()
                    else -> return super.performAccessibilityAction(host, action, args)
                }
                return true
            }
        }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnComputeInternalInsetsListener(insetsListener)
        blur.onAttachedToWindow()
        updateShake()
    }

    override fun onDetachedFromWindow() {
        stopShake()
        velocityTracker?.recycle()
        velocityTracker = null
        viewTreeObserver.removeOnComputeInternalInsetsListener(insetsListener)
        setBackEnabled(false)
        blur.onDetachedFromWindow()
        blurActive = false
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        blur.onVisibilityAggregated(isVisible)
    }

    override fun verifyDrawable(who: Drawable): Boolean =
        super.verifyDrawable(who) || blur.verifyDrawable(who)

    private companion object {
        const val ENTER_DURATION = 680L
        const val EXIT_DURATION = 520L
        const val EXIT_FAST_DURATION = 300L
        const val MIN_DURATION = 120L
        const val SWAP_DURATION = 300L
        const val LANDING_PROGRESS = 0.9f
        const val INTERACTIVE_PROGRESS = 0.5f

        const val EXPAND_STIFFNESS = 420f
        const val EXPAND_DAMPING = 0.72f
        const val COLLAPSE_STIFFNESS = 600f
        const val COLLAPSE_DAMPING = 0.88f
        const val WOBBLE_STIFFNESS = 380f
        const val WOBBLE_DAMPING = 0.32f
        const val PRESS_STIFFNESS = 1500f
        const val SIZE_STIFFNESS = 700f
        const val SIZE_DAMPING = 0.82f
        const val PIXEL_CHANGE = 0.5f
        const val DRAG_STIFFNESS = 520f
        const val DRAG_DAMPING = 0.55f

        const val DRAG_DOWN_RANGE_DP = 32f
        const val PULL_RANGE_DP = 72f
        const val DISMISS_DISTANCE_DP = 40f
        const val EXPAND_DISTANCE_DP = 28f
        const val DRAG_SQUEEZE = 0.06f
        const val DRAG_STRETCH = 0.3f
        const val DRAG_SHIFT = 0.35f
        const val PULL_SHIFT = 0.45f
        const val PULL_SQUEEZE = 0.2f
        const val PULL_FLATTEN = 0.08f
        const val PULL_CONTENT_FADE = 0.6f

        const val AXIS_NONE = 0
        const val AXIS_VERTICAL = 1
        const val AXIS_HORIZONTAL = 2

        const val SWIPE_STIFFNESS = 600f
        const val SWIPE_DAMPING = 0.72f
        const val SWIPE_TILT_DEGREES = 8f
        const val SWIPE_MAX_FRACTION = 1.2f
        const val SWIPE_SCALE = 0.05f
        const val SWIPE_FADE_START = 0.1f
        const val SWIPE_FADE_END = 0.9f
        const val SWIPE_BLUR_FADE = 0.12f
        const val SWIPE_DISMISS_FRACTION = 0.32f
        const val SWIPE_EXIT_DISTANCE = 1.05f
        const val SWIPE_MIN_EXIT_SPEED_DP = 900f
        const val SWIPE_EXIT_MIN_DURATION = 140L
        const val SWIPE_EXIT_MAX_DURATION = 300L

        const val SHAKE_PERIOD = 1500L
        const val SHAKE_ACTIVE = 560L
        const val SHAKE_CYCLE = 92f
        const val SHAKE_AMPLITUDE_DP = 3f

        const val SOFT_TICK_SCALE = 0.45f
        val TOUCH_VIBRATION: VibrationAttributes =
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)

        const val DARK_TEXT = 0xFF1B1B1F.toInt()
        const val SECONDARY_TEXT_ALPHA = 0xB8
        const val LIGHT_TONAL_ALPHA = 0x1F
        const val DARK_TONAL_ALPHA = 0x2E
        const val SEND_BUTTON_ALPHA = 0x24

        const val LANDING_WOBBLE_VELOCITY = 2.4f
        const val SWAP_WOBBLE_VELOCITY = 1.6f
        const val UPDATE_WOBBLE_VELOCITY = 0.8f
        const val WOBBLE_X = 0.045f
        const val WOBBLE_Y = 0.06f
        const val PRESS_SCALE = 0.035f

        const val GLASS_FALLBACK_ALPHA = 0xEB
        const val MIN_BLUR_TINT_ALPHA = 0xA6
        val GLASS_BUTTON_COLOR = Color.argb(0x29, 0xFF, 0xFF, 0xFF)
        const val GLASS_RIM = 0.12f
        const val GLASS_GLOSS = 0.22f
        const val DARK_RIM = 0.07f
        const val DARK_GLOSS = 0.16f
        const val SHADOW_RADIUS_DP = 18f
        const val SHADOW_OFFSET_DP = 6f
        const val SHADOW_ALPHA = 90f

        val ovalOutline =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }

        fun roundedOutline(radius: Float) =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radius)
                }
            }

        fun lerp(start: Float, end: Float, fraction: Float) = start + (end - start) * fraction

        fun smooth(edge0: Float, edge1: Float, x: Float): Float {
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}
