/*
 * Copyright (C) 2021 The Android Open Source Project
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
package com.android.systemui.biometrics

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.os.SystemClock
import android.util.AttributeSet
import android.util.Log
import android.view.RoundedCorner
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import com.android.lunaris.waterripple.WaterRippleView
import com.android.internal.graphics.ColorUtils
import com.android.app.animation.Interpolators
import com.android.settingslib.Utils
import com.android.systemui.surfaceeffects.ripple.GlowRippleShader
import com.android.systemui.surfaceeffects.ripple.RainbowBurstShader
import com.android.systemui.surfaceeffects.ripple.RippleShader
import kotlin.math.roundToInt

private const val RIPPLE_SPARKLE_STRENGTH: Float = 0.7f
private const val FULLSCREEN_WATER_DURATION: Long = 1400L
private const val PRESS_WATER_DURATION: Long = 850L
private const val PRESS_WATER_EXTENT: Float = 5.4f

/**
 * Handles two ripple effects: dwell ripple and unlocked ripple
 * Dwell Ripple:
 *     - startDwellRipple: dwell ripple expands outwards around the biometric area
 *     - retractDwellRipple: retracts the dwell ripple to radius 0 to signal a failure
 *     - fadeDwellRipple: fades the dwell ripple away to alpha 0
 * Unlocked ripple:
 *     - startUnlockedRipple: ripple expands from biometric auth location to the edges of the screen
 */
class AuthRippleView(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
    private val retractInterpolator = PathInterpolator(.05f, .93f, .1f, 1f)

    private val dwellPulseDuration = 100L
    private val dwellExpandDuration = 2000L - dwellPulseDuration

    private var drawDwell: Boolean = false
    private var drawRipple: Boolean = false
    private var drawGlow: Boolean = false
    private var drawRainbowFallback: Boolean = false

    private var lockScreenColorVal = Color.WHITE
    private val fadeDuration = 83L
    private val retractDuration = 400L
    private val dwellShader = DwellRippleShader()
    private val dwellPaint = Paint()
    private val rippleShader = RippleShader()
    private val ripplePaint = Paint()
    private var glowShader: GlowRippleShader? = null
    private var rainbowFallbackShader: RainbowBurstShader? = null
    private val glowPaint = Paint()
    private var unlockedRippleAnimator: Animator? = null
    private var waterRipple: WaterRippleView? = null
    private var rainbowBurst: RainbowBurstView? = null
    private var pressRipple: WaterRippleView? = null
    private var pressFingerDown = false
    private var fingerprintSensorRadius = 0f
    private var unlockCompletion: Runnable? = null
    private var fadeDwellAnimator: Animator? = null
    private var retractDwellAnimator: Animator? = null
    private var dwellPulseOutAnimator: Animator? = null
    private var dwellRadius: Float = 0f
        set(value) {
            dwellShader.maxRadius = value
            field = value
        }
    private var dwellOrigin: Point = Point()
        set(value) {
            dwellShader.origin = value
            field = value
        }
    private var radius: Float = 0f
        set(value) {
            field = value * .9f
            rippleShader.rippleSize.setMaxSize(field * 2.2f, field * 2.2f)
        }
    private var origin: Point = Point()
        set(value) {
            rippleShader.setCenter(value.x.toFloat(), value.y.toFloat())
            field = value
        }

    init {
        setWillNotDraw(false)
        rippleShader.rawProgress = 0f
        rippleShader.pixelDensity = resources.displayMetrics.density
        rippleShader.sparkleStrength = RIPPLE_SPARKLE_STRENGTH
        updateRippleFadeParams()
        ripplePaint.shader = rippleShader
        setLockScreenColor(Utils.getColorAttr(context,
                android.R.attr.colorAccent).defaultColor) // default color

        dwellShader.color = 0xffffffff.toInt() // default color
        dwellShader.progress = 0f
        dwellShader.distortionStrength = .8f
        dwellPaint.shader = dwellShader
        visibility = GONE
    }

    fun setSensorLocation(location: Point) {
        origin = location
        radius = maxOf(location.x, location.y, width - location.x, height - location.y).toFloat()
    }

    fun setFingerprintSensorLocation(location: Point, sensorRadius: Float) {
        origin = location
        radius = maxOf(location.x, location.y, width - location.x, height - location.y).toFloat()
        dwellOrigin = location
        dwellRadius = sensorRadius * 1.7f
        fingerprintSensorRadius = sensorRadius
    }

    /**
     * Animate dwell ripple inwards back to radius 0
     */
    fun retractDwellRipple() {
        pressFingerDown = false
        if (retractDwellAnimator?.isRunning == true || fadeDwellAnimator?.isRunning == true) {
            return // let the animation finish
        }

        if (dwellPulseOutAnimator?.isRunning == true) {
            val retractDwellRippleAnimator = ValueAnimator.ofFloat(dwellShader.progress, 0f)
                    .apply {
                interpolator = retractInterpolator
                duration = retractDuration
                addUpdateListener { animator ->
                    val now = animator.currentPlayTime
                    dwellShader.progress = animator.animatedValue as Float
                    dwellShader.time = now.toFloat()

                    invalidate()
                }
            }

            val retractAlphaAnimator = ValueAnimator.ofInt(255, 0).apply {
                interpolator = Interpolators.LINEAR
                duration = retractDuration
                addUpdateListener { animator ->
                    dwellShader.color = ColorUtils.setAlphaComponent(
                            dwellShader.color,
                            animator.animatedValue as Int
                    )
                    invalidate()
                }
            }

            retractDwellAnimator = AnimatorSet().apply {
                playTogether(retractDwellRippleAnimator, retractAlphaAnimator)
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationStart(animation: Animator) {
                        dwellPulseOutAnimator?.cancel()
                        drawDwell = true
                    }

                    override fun onAnimationEnd(animation: Animator) {
                        drawDwell = false
                        resetDwellAlpha()
                        invalidate()
                    }
                })
                start()
            }
        }
    }

    /**
     * Animate ripple fade to alpha=0
     */
    fun fadeDwellRipple() {
        if (fadeDwellAnimator?.isRunning == true) {
            return // let the animation finish
        }

        if (dwellPulseOutAnimator?.isRunning == true || retractDwellAnimator?.isRunning == true) {
            fadeDwellAnimator = ValueAnimator.ofInt(Color.alpha(dwellShader.color), 0).apply {
                interpolator = Interpolators.LINEAR
                duration = fadeDuration
                addUpdateListener { animator ->
                    dwellShader.color = ColorUtils.setAlphaComponent(
                            dwellShader.color,
                            animator.animatedValue as Int
                    )
                    invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationStart(animation: Animator) {
                        retractDwellAnimator?.cancel()
                        dwellPulseOutAnimator?.cancel()
                        drawDwell = true
                    }

                    override fun onAnimationEnd(animation: Animator) {
                        drawDwell = false
                        resetDwellAlpha()
                        invalidate()
                    }
                })
                start()
            }
        }
    }

    /**
     * Plays a ripple animation that grows to the dwellRadius with distortion.
     */
    fun startDwellRipple(isDozing: Boolean) {
        if (waterRipple != null || rainbowBurst != null || pressRipple != null ||
                drawGlow || drawRainbowFallback ||
                unlockedRippleAnimator?.isRunning == true ||
                dwellPulseOutAnimator?.isRunning == true) {
            return
        }

        updateDwellRippleColor(isDozing)

        val dwellPulseOutRippleAnimator = ValueAnimator.ofFloat(0f, .8f).apply {
            interpolator = Interpolators.LINEAR
            duration = dwellPulseDuration
            addUpdateListener { animator ->
                val now = animator.currentPlayTime
                dwellShader.progress = animator.animatedValue as Float
                dwellShader.time = now.toFloat()

                invalidate()
            }
        }

        // slowly animate outwards until we receive a call to retractRipple or startUnlockedRipple
        val expandDwellRippleAnimator = ValueAnimator.ofFloat(.8f, 1f).apply {
            interpolator = Interpolators.LINEAR_OUT_SLOW_IN
            duration = dwellExpandDuration
            addUpdateListener { animator ->
                val now = animator.currentPlayTime
                dwellShader.progress = animator.animatedValue as Float
                dwellShader.time = now.toFloat()

                invalidate()
            }
        }

        dwellPulseOutAnimator = AnimatorSet().apply {
            playSequentially(
                    dwellPulseOutRippleAnimator,
                    expandDwellRippleAnimator
            )
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    retractDwellAnimator?.cancel()
                    fadeDwellAnimator?.cancel()
                    visibility = VISIBLE
                    drawDwell = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    drawDwell = false
                    invalidate()
                }
            })
            start()
        }
    }

    fun startPressRipple(highFrameRate: Boolean) {
        if (waterRipple != null || rainbowBurst != null || drawGlow || drawRainbowFallback ||
                unlockedRippleAnimator?.isRunning == true) {
            return
        }
        removePressRipple()
        val half = fingerprintSensorRadius * PRESS_WATER_EXTENT
        val x = dwellOrigin.x
        val y = dwellOrigin.y
        val maxWidth = rootView.width.takeIf { it > 0 } ?: Int.MAX_VALUE
        val maxHeight = rootView.height.takeIf { it > 0 } ?: Int.MAX_VALUE
        val rippleLeft = (x - half).roundToInt().coerceAtLeast(0)
        val rippleTop = (y - half).roundToInt().coerceAtLeast(0)
        val rippleRight = (x + half).roundToInt().coerceAtMost(maxWidth)
        val rippleBottom = (y + half).roundToInt().coerceAtMost(maxHeight)
        if (half <= 0f || rippleRight <= rippleLeft || rippleBottom <= rippleTop) {
            startDwellRipple(false)
            return
        }
        pressFingerDown = true
        visibility = VISIBLE
        val effect = WaterRippleView(context)
        pressRipple = effect
        addView(effect, LayoutParams(rippleRight - rippleLeft, rippleBottom - rippleTop).apply {
            leftMargin = rippleLeft
            topMargin = rippleTop
        })
        effect.play(
            x.toFloat(),
            y.toFloat(),
            PRESS_WATER_DURATION,
            WaterRippleView.EFFECT_WATER,
            highFrameRate,
            false,
            { if (pressRipple === effect) removePressRipple() },
            {
                if (pressRipple === effect) {
                    val fingerDown = pressFingerDown
                    removePressRipple()
                    if (fingerDown) startDwellRipple(false)
                }
            },
        )
    }

    fun cancelPressRipple() {
        removePressRipple()
    }

    private fun removePressRipple() {
        val effect = pressRipple ?: return
        pressRipple = null
        pressFingerDown = false
        effect.cancel()
        removeView(effect)
        if (!drawDwell && !drawRipple && !drawGlow && !drawRainbowFallback &&
                waterRipple == null && rainbowBurst == null) {
            visibility = GONE
        }
    }

    /**
     * Ripple that bursts outwards from the position of the sensor to the edges of the screen
     */
    fun startUnlockedRipple(onAnimationEnd: Runnable?) {
        cancelUnlockedRipple()
        removePressRipple()
        unlockCompletion = onAnimationEnd
        startPlatformUnlockedRipple()
    }

    /** LLE effects share the existing authentication ripple's shade window and lifetime. */
    fun startWaterUnlockedRipple(
        onAnimationEnd: Runnable?,
        animation: Int = WaterRippleView.EFFECT_WATER,
        highFrameRate: Boolean = false,
        fullscreen: Boolean = false,
    ) {
        cancelUnlockedRipple()
        removePressRipple()
        unlockCompletion = onAnimationEnd
        visibility = VISIBLE
        val effect = WaterRippleView(context)
        waterRipple = effect
        addView(effect, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        effect.playUnlock(
            origin.x.toFloat(),
            origin.y.toFloat(),
            if (fullscreen && animation == WaterRippleView.EFFECT_WATER) {
                FULLSCREEN_WATER_DURATION
            } else {
                AuthRippleController.RIPPLE_ANIMATION_DURATION
            },
            animation,
            highFrameRate,
            fullscreen,
            { finishUnlockedRipple() },
            {
                removeWaterRipple()
                startPlatformUnlockedRipple()
            },
        )
    }

    fun startGlowUnlockedRipple(
        onAnimationEnd: Runnable?,
        rainbow: Boolean = false,
        highFrameRate: Boolean = false,
    ) {
        cancelUnlockedRipple()
        removePressRipple()
        unlockCompletion = onAnimationEnd
        if (!ValueAnimator.areAnimatorsEnabled()) {
            finishUnlockedRipple()
            return
        }
        if (!isHardwareAccelerated) {
            startPlatformUnlockedRipple()
            return
        }
        if (rainbow) {
            visibility = VISIBLE
            val effect = RainbowBurstView(context)
            rainbowBurst = effect
            addView(effect, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            effect.play(
                origin.x.toFloat(),
                origin.y.toFloat(),
                fingerprintSensorRadius,
                RainbowBurstShader.DURATION_MS,
                highFrameRate,
                { finishUnlockedRipple() },
                {
                    removeRainbowBurst()
                    startRainbowFallbackRipple(highFrameRate, effect.drawnProgress)
                },
            )
            return
        }
        val shader = runCatching {
            (glowShader ?: GlowRippleShader().also { glowShader = it }).apply {
                setRainbow(false)
                setProgress(0f)
            }
        }.onFailure {
            Log.w(AuthRippleController.TAG, "Unable to create unlock glow; using default ripple", it)
        }.getOrNull()
        if (shader == null) {
            startPlatformUnlockedRipple()
            return
        }
        glowPaint.shader = shader
        setRequestedFrameRate(if (highFrameRate) View.REQUESTED_FRAME_RATE_CATEGORY_HIGH else 60f)
        var lastFrame = -1L
        unlockedRippleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = GlowRippleShader.DURATION_MS
            interpolator = Interpolators.LINEAR
            addUpdateListener { animator ->
                val frame = SystemClock.uptimeMillis() * 60L / 1000L
                if (highFrameRate || frame != lastFrame ||
                        animator.animatedFraction == 1f) {
                    lastFrame = frame
                    shader.setProgress(animator.animatedValue as Float)
                    invalidate()
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    drawGlow = true
                    visibility = VISIBLE
                }

                override fun onAnimationEnd(animation: Animator) {
                    unlockedRippleAnimator = null
                    finishUnlockedRipple()
                }
            })
        }
        unlockedRippleAnimator?.start()
    }

    private fun startRainbowFallbackRipple(highFrameRate: Boolean, startProgress: Float) {
        val shader = runCatching {
            (rainbowFallbackShader ?: RainbowBurstShader().also { rainbowFallbackShader = it })
                .apply {
                    setContentShader(null)
                    setProgress(startProgress)
                }
        }.onFailure {
            Log.w(AuthRippleController.TAG, "Unable to create rainbow burst; using default ripple", it)
        }.getOrNull()
        if (shader == null) {
            startPlatformUnlockedRipple()
            return
        }
        glowPaint.shader = shader
        setRequestedFrameRate(if (highFrameRate) View.REQUESTED_FRAME_RATE_CATEGORY_HIGH else 60f)
        var lastFrame = -1L
        unlockedRippleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = RainbowBurstShader.DURATION_MS
            interpolator = Interpolators.LINEAR
            setCurrentFraction(startProgress)
            addUpdateListener { animator ->
                val frame = SystemClock.uptimeMillis() * 60L / 1000L
                if (highFrameRate || frame != lastFrame ||
                        animator.animatedFraction == 1f) {
                    lastFrame = frame
                    shader.setProgress(animator.animatedValue as Float)
                    invalidate()
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    drawRainbowFallback = true
                    visibility = VISIBLE
                }

                override fun onAnimationEnd(animation: Animator) {
                    unlockedRippleAnimator = null
                    finishUnlockedRipple()
                }
            })
        }
        unlockedRippleAnimator?.start()
    }

    private fun removeWaterRipple() {
        val effect = waterRipple ?: return
        waterRipple = null
        effect.cancel()
        removeView(effect)
    }

    private fun removeRainbowBurst() {
        val effect = rainbowBurst ?: return
        rainbowBurst = null
        effect.cancel()
        removeView(effect)
    }

    private fun finishUnlockedRipple() {
        removeWaterRipple()
        removeRainbowBurst()
        if (drawGlow || drawRainbowFallback) {
            setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT)
        }
        drawGlow = false
        drawRainbowFallback = false
        glowPaint.shader = null
        drawRipple = false
        visibility = GONE
        val completion = unlockCompletion
        unlockCompletion = null
        completion?.run()
    }

    fun cancelUnlockedRipple() {
        unlockedRippleAnimator?.cancel()
        unlockedRippleAnimator = null
        finishUnlockedRipple()
    }

    override fun onDetachedFromWindow() {
        cancelUnlockedRipple()
        removePressRipple()
        super.onDetachedFromWindow()
    }

    private fun startPlatformUnlockedRipple() {
        val rippleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = AuthRippleController.RIPPLE_ANIMATION_DURATION
            addUpdateListener { animator ->
                val now = animator.currentPlayTime
                rippleShader.rawProgress = animator.animatedValue as Float
                rippleShader.time = now.toFloat()

                invalidate()
            }
        }

        unlockedRippleAnimator = rippleAnimator.apply {
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    drawRipple = true
                    visibility = VISIBLE
                }

                override fun onAnimationEnd(animation: Animator) {
                    unlockedRippleAnimator = null
                    finishUnlockedRipple()
                }
            })
        }
        unlockedRippleAnimator?.start()
    }

    fun setLockScreenColor(color: Int) {
        lockScreenColorVal = color
        rippleShader.color = ColorUtils.setAlphaComponent(
                lockScreenColorVal,
                62
        )
    }

    fun updateDwellRippleColor(isDozing: Boolean) {
        if (isDozing) {
            dwellShader.color = Color.WHITE
        } else {
            dwellShader.color = lockScreenColorVal
        }
        resetDwellAlpha()
    }

    fun resetDwellAlpha() {
        dwellShader.color = ColorUtils.setAlphaComponent(
                dwellShader.color,
                255
        )
    }

    private fun updateRippleFadeParams() {
        with(rippleShader) {
            baseRingFadeParams.fadeInStart = 0f
            baseRingFadeParams.fadeInEnd = .2f
            baseRingFadeParams.fadeOutStart = .2f
            baseRingFadeParams.fadeOutEnd = 1f

            centerFillFadeParams.fadeInStart = 0f
            centerFillFadeParams.fadeInEnd = .15f
            centerFillFadeParams.fadeOutStart = .15f
            centerFillFadeParams.fadeOutEnd = .56f
        }
    }

    override fun onDraw(canvas: Canvas) {
        // To reduce overdraw, we mask the effect to a circle whose radius is big enough to cover
        // the active effect area. Values here should be kept in sync with the
        // animation implementation in the ripple shader. (Twice bigger)
        if (drawDwell) {
            val maskRadius = (1 - (1 - dwellShader.progress) * (1 - dwellShader.progress) *
                    (1 - dwellShader.progress)) * dwellRadius * 2f
            canvas?.drawCircle(dwellOrigin.x.toFloat(), dwellOrigin.y.toFloat(),
                    maskRadius, dwellPaint)
        }

        if (drawRipple) {
            canvas?.drawCircle(origin.x.toFloat(), origin.y.toFloat(),
                    rippleShader.rippleSize.currentWidth, ripplePaint)
        }

        if (drawGlow && canvas.isHardwareAccelerated) {
            glowShader?.setGeometry(width, height, origin.x.toFloat(), origin.y.toFloat(),
                resources.displayMetrics.density)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glowPaint)
        }

        if (drawRainbowFallback && canvas.isHardwareAccelerated) {
            val insets = rootWindowInsets
            val topLeft = insets?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0
            val bottomLeft =
                insets?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0
            val corner = maxOf(topLeft, bottomLeft).toFloat()
            rainbowFallbackShader?.setGeometry(
                width.toFloat(),
                height.toFloat(),
                origin.x.toFloat(),
                origin.y.toFloat(),
                fingerprintSensorRadius,
                corner,
            )
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glowPaint)
        }
    }
}
