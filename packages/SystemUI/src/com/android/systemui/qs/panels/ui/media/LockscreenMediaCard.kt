/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.media

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.axion.blur.AxBlurBackgroundRenderer
import com.android.axion.blur.AxBlurLifecycle
import com.android.axion.blur.LocalAxBlurEnabled
import com.android.axion.blur.model.AxBackdropBlurSettingsSpec
import com.android.compose.animation.Expandable
import com.android.compose.animation.rememberExpandableController
import com.android.systemui.axdynamicbar.ui.AxDynamicBarColorOsController
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.media.remedia.shared.model.LockscreenMediaStyle
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.media.remedia.ui.compose.LocalMediaAnimationsEnabled
import com.android.systemui.media.remedia.ui.compose.LocalMediaCardExpand
import com.android.systemui.qs.composefragment.cosMediaRipple
import com.android.systemui.qs.panels.shared.model.LunarisQsNotificationMediaStyle
import com.android.systemui.qs.panels.ui.compose.AxNotificationMediaCornerRadius
import com.android.systemui.qs.panels.ui.compose.AxTileDefaults
import com.android.systemui.qs.panels.ui.viewmodel.AxMediaViewModel
import kotlin.math.roundToInt

internal fun lockscreenMediaCornerRadius(style: LockscreenMediaStyle): Dp =
    when (style) {
        LockscreenMediaStyle.ALBUM_ART -> AxNotificationMediaCornerRadius
        LockscreenMediaStyle.ONE_UI -> AxNotificationMediaCornerRadius
        else -> 32.dp
    }

private class LockscreenMediaBlurHost(context: Context) : View(context) {
    private val blur =
        AxBlurBackgroundRenderer(this, AxBackdropBlurSettingsSpec.system(), false)
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var hasAppearance = false
    private var cornerRadiusPx = 0f
    private var overlayColor = 0
    private var fallbackColor = 0
    private var surfaceColor = 0
    private var blurEnabled = false
    private var blurFraction = 1f
    var onSolidSurfaceChanged: (Boolean) -> Unit = {}

    fun updateAppearance(
        cornerRadiusPx: Float,
        overlayColor: Int,
        fallbackColor: Int,
        surfaceColor: Int,
        enabled: Boolean,
        blurFraction: Float,
    ) {
        val clamped = blurFraction.coerceIn(0f, 1f)
        if (
            hasAppearance &&
                this.cornerRadiusPx == cornerRadiusPx &&
                this.overlayColor == overlayColor &&
                this.fallbackColor == fallbackColor &&
                this.surfaceColor == surfaceColor &&
                this.blurEnabled == enabled &&
                this.blurFraction == clamped
        ) {
            return
        }
        hasAppearance = true
        val alphaInt = (clamped * 255f).roundToInt()
        this.cornerRadiusPx = cornerRadiusPx
        this.overlayColor = overlayColor
        this.fallbackColor = fallbackColor
        this.surfaceColor = surfaceColor
        this.blurEnabled = enabled
        this.blurFraction = clamped
        blur.setSurfaceAlpha(alphaInt)
        blur.setEnabled(enabled)
        if (!enabled || alphaInt <= 1) {
            blur.clear()
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) blur.clear()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        blur.onAttachedToWindow()
        (parent as? ViewGroup)?.layoutTransition = null
    }

    override fun onDetachedFromWindow() {
        blur.onDetachedFromWindow()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        blur.onVisibilityAggregated(isVisible)
    }

    override fun verifyDrawable(who: Drawable): Boolean =
        blur.verifyDrawable(who) || super.verifyDrawable(who)

    override fun draw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return
        val alphaInt = (blurFraction * 255f).roundToInt()
        val blurActive = blurEnabled && blur.isCrossWindowBlurActive()
        if (!blurActive) {
            onSolidSurfaceChanged(true)
            fallbackPaint.color = surfaceColor
            canvas.drawRoundRect(
                0f,
                0f,
                width.toFloat(),
                height.toFloat(),
                cornerRadiusPx,
                cornerRadiusPx,
                fallbackPaint,
            )
            return
        }
        val drewBlur =
            alphaInt > 1 &&
                blur.draw(canvas, 0, 0, width, height, cornerRadiusPx, overlayColor, alphaInt)
        val useSolidSurface = !drewBlur && alphaInt > 1
        onSolidSurfaceChanged(useSolidSurface)
        if (useSolidSurface) {
            fallbackPaint.color = surfaceColor
            canvas.drawRoundRect(
                0f,
                0f,
                width.toFloat(),
                height.toFloat(),
                cornerRadiusPx,
                cornerRadiusPx,
                fallbackPaint,
            )
        } else if (blurFraction < 1f) {
            val weight = if (drewBlur) (1f - blurFraction) * 0.72f else 0.72f
            val fallbackAlpha = (AndroidColor.alpha(fallbackColor) * weight).roundToInt()
            if (fallbackAlpha > 0) {
                fallbackPaint.color =
                    AndroidColor.argb(
                        fallbackAlpha,
                        AndroidColor.red(fallbackColor),
                        AndroidColor.green(fallbackColor),
                        AndroidColor.blue(fallbackColor),
                    )
                canvas.drawRoundRect(
                    0f,
                    0f,
                    width.toFloat(),
                    height.toFloat(),
                    cornerRadiusPx,
                    cornerRadiusPx,
                    fallbackPaint,
                )
            }
        }
    }
}

@Composable
internal fun LockscreenMediaBlurBackground(
    cornerRadius: Dp,
    overlayColor: Int,
    fallbackColor: Int,
    surfaceColor: Int,
    enabled: Boolean,
    blurFraction: Float,
    onSolidSurfaceChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cornerRadiusPx = with(LocalDensity.current) { cornerRadius.toPx() }
    AndroidView(
        factory = { LockscreenMediaBlurHost(it) },
        update = { view ->
            view.onSolidSurfaceChanged = onSolidSurfaceChanged
            view.updateAppearance(
                cornerRadiusPx = cornerRadiusPx,
                overlayColor = overlayColor,
                fallbackColor = fallbackColor,
                surfaceColor = surfaceColor,
                enabled = enabled,
                blurFraction = blurFraction,
            )
        },
        modifier = modifier,
    )
}

@Composable
internal fun LockscreenMediaCard(
    session: MediaSessionModel,
    viewModel: AxMediaViewModel,
    style: LockscreenMediaStyle,
    isCurrentCard: Boolean,
    isVisibleCard: Boolean,
    modifier: Modifier,
) {
    val animationsEnabled = LocalMediaAnimationsEnabled.current
    val expandCard = LocalMediaCardExpand.current
    val interactive = isCurrentCard && animationsEnabled
    val blurVisible = isCurrentCard || isVisibleCard
    val motionArtEnabled by viewModel.mediaMotionArt.collectAsStateWithLifecycle()
    val isShadeInteracting by viewModel.isShadeInteracting.collectAsStateWithLifecycle()
    val keyguardState by viewModel.currentKeyguardState.collectAsStateWithLifecycle()
    val motionArtActive =
        (style == LockscreenMediaStyle.ALBUM_ART || style == LockscreenMediaStyle.ONE_UI) &&
            interactive &&
            session.state == MediaSessionState.Playing &&
            keyguardState != KeyguardState.OFF &&
            keyguardState != KeyguardState.DOZING &&
            keyguardState != KeyguardState.AOD
    val motionArt =
        rememberLunarisMotionArtFile(
            artist = session.subtitle,
            title = session.title,
            enabled = motionArtEnabled && motionArtActive,
        )
    val motionArtPlaying = motionArtEnabled && motionArtActive && !isShadeInteracting
    DisposableEffect(session.key, session.title, session.subtitle, isCurrentCard) {
        if (isCurrentCard) viewModel.synchronizeSession(session.key)
        onDispose { if (isCurrentCard) viewModel.cancelScrubbing() }
    }
    val primary by
        animateColorAsState(
            session.colorScheme?.primary ?: MaterialTheme.colorScheme.primaryFixed,
            tween(if (animationsEnabled) 250 else 0),
            label = "LockscreenMediaAccent",
        )
    val background by
        animateColorAsState(
            when (style) {
                LockscreenMediaStyle.ALBUM_ART -> AxTileDefaults.backgroundColor()
                LockscreenMediaStyle.ONE_UI ->
                    lerp(session.colorScheme?.background ?: Color(0xFF30242C), Color.Black, 0.8f)
                else -> session.colorScheme?.background ?: Color(0xFF30242C)
            },
            tween(if (animationsEnabled) 250 else 0),
            label = "LockscreenMediaBackground",
        )
    val foreground = Color.White
    val colors = AxMediaColors(primary, Color.Black, background, foreground)
    val cornerRadius = lockscreenMediaCornerRadius(style)
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val pressWave = rememberMediaPressWaveState(interactive)
    val hasMultipleSessions = viewModel.sessionCount > 1
    val pagerPadding = if (hasMultipleSessions && style == LockscreenMediaStyle.COS) 16.dp else 0.dp
    val seekBarStyle by viewModel.seekBarStyle.collectAsStateWithLifecycle()
    val seekBarHeight = mediaSeekBarHeight(seekBarStyle, dense = true)
    val timestampHeight = with(LocalDensity.current) { 12.sp.toDp() }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cardHeight =
            when (style) {
                LockscreenMediaStyle.ALBUM_ART ->
                    notificationMediaHeight(LunarisQsNotificationMediaStyle.ALBUM_COVER)
                LockscreenMediaStyle.ONE_UI ->
                    notificationMediaHeight(LunarisQsNotificationMediaStyle.ONE_UI)
                else ->
                    maxOf(156.dp, maxWidth * (220f / 598f)) +
                        with(LocalDensity.current) {
                            (24.sp.toDp() + 20.sp.toDp() - 44.dp).coerceAtLeast(0.dp)
                        } +
                        maxOf(seekBarHeight, timestampHeight) - 20.dp
            }
        AxBlurLifecycle(enabled = blurVisible) {
            val themeColors = MaterialTheme.colorScheme
            val blurEnabled = blurVisible && LocalAxBlurEnabled.current
            var solidSurface by remember(style, blurEnabled) { mutableStateOf(true) }
            val colorOsBlurFraction by
                AxDynamicBarColorOsController.mediaBlurFractionFlow.collectAsStateWithLifecycle()
            Expandable(
                controller =
                    rememberExpandableController(color = { Color.Transparent }, shape = shape),
                modifier =
                    Modifier.fillMaxWidth()
                        .height(cardHeight)
                        .clip(shape)
                        .cosMediaRipple(
                            trigger = Triple(session.key, session.title, session.subtitle),
                            cornerRadius = cornerRadius,
                            enabled = interactive && style != LockscreenMediaStyle.DEFAULT,
                            suppressed = { pressWave.isRunning },
                        ),
                defaultMinSize = false,
                useModifierBasedImplementation = true,
            ) { expandable ->
                val glass =
                    style == LockscreenMediaStyle.ALBUM_ART || style == LockscreenMediaStyle.COS
                val waveModifier = Modifier.mediaPressWave(pressWave, cornerRadius)
                Box(
                    Modifier.fillMaxSize()
                        .then(if (glass) Modifier else waveModifier.background(background))
                ) {
                    if (glass) {
                        LockscreenMediaBlurBackground(
                            cornerRadius = cornerRadius,
                            overlayColor = Color.Black.copy(alpha = 0.32f).toArgb(),
                            fallbackColor = background.toArgb(),
                            surfaceColor = themeColors.surface.toArgb(),
                            enabled = blurEnabled,
                            blurFraction = colorOsBlurFraction,
                            onSolidSurfaceChanged = { solidSurface = it },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (style == LockscreenMediaStyle.ONE_UI) {
                        MediaArtwork(
                            artwork =
                                rememberAxMediaArtwork(
                                    session.background,
                                    "${session.key}:${session.title}:${session.subtitle}",
                                ),
                            overlayColor = colors.background,
                            motionArt = motionArt,
                            motionArtPlaying = motionArtPlaying,
                            scrim = AxMediaArtworkScrim.TopLit,
                        )
                    }
                    Column(
                        Modifier.fillMaxSize()
                            .then(if (glass) waveModifier else Modifier)
                            .padding(bottom = pagerPadding)
                            .clickable(enabled = interactive, role = Role.Button) {
                                if (!expandCard()) viewModel.openSession(session, expandable)
                            }
                    ) {
                        AnimatedContent(
                            targetState = style,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            transitionSpec = {
                                (fadeIn(tween(if (animationsEnabled) 180 else 0)) togetherWith
                                        fadeOut(tween(if (animationsEnabled) 120 else 0)))
                                    .using(sizeTransform = null)
                            },
                            label = "LockscreenMediaStyle",
                        ) { currentStyle ->
                            val useSurfaceColors =
                                solidSurface &&
                                    (currentStyle == LockscreenMediaStyle.ALBUM_ART ||
                                        currentStyle == LockscreenMediaStyle.COS)
                            val contentColor =
                                if (useSurfaceColors) themeColors.onSurface else Color.White
                            CompositionLocalProvider(LocalMediaPressWave provides pressWave) {
                            when (currentStyle) {
                                LockscreenMediaStyle.ALBUM_ART ->
                                    LunarisWideMediaPlayer(
                                        session = session,
                                        viewModel = viewModel,
                                        interactive = interactive,
                                        hasMultipleSessions = hasMultipleSessions,
                                        motionArt = motionArt,
                                        motionArtPlaying = motionArtPlaying,
                                        foreground = contentColor,
                                        secondaryForeground =
                                            if (useSurfaceColors) themeColors.onSurfaceVariant
                                            else contentColor,
                                    )
                                LockscreenMediaStyle.ONE_UI ->
                                    NotificationMediaContent(
                                        session = session,
                                        viewModel = viewModel,
                                        colors = colors,
                                        interactive = interactive,
                                        hasMultipleSessions = hasMultipleSessions,
                                    )
                                else ->
                                    LunarisCosMediaPlayer(
                                        session = session,
                                        viewModel = viewModel,
                                        colors =
                                            if (useSurfaceColors) {
                                                colors.copy(
                                                    primary = themeColors.primary,
                                                    background = themeColors.surface,
                                                    foreground = contentColor,
                                                )
                                            } else {
                                                colors.copy(primary = Color(0xFF80DEEA))
                                            },
                                        subtitleColor =
                                            if (useSurfaceColors) themeColors.onSurfaceVariant
                                            else contentColor.copy(alpha = 0.55f),
                                        interactive = interactive,
                                        onOpenApp =
                                            remember(viewModel, session, expandable, expandCard) {
                                                {
                                                    if (!expandCard()) {
                                                        viewModel.openSession(session, expandable)
                                                    }
                                                }
                                            },
                                        seekBarStyle = seekBarStyle,
                                    )
                            }
                            }
                        }
                    }
                }
            }
        }
    }
}
