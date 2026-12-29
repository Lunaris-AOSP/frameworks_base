/*
 * Copyright (C) 2025 The AxionAOSP Project
 * Copyright (C) 2025 Lunaris Project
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
package com.android.systemui.media

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.TransitionDrawable
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.UserHandle
import android.provider.Settings
import android.transition.ChangeBounds
import android.transition.TransitionManager
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.VisibleForTesting
import com.android.axion.blur.AxWindowBlurSource
import com.android.internal.graphics.ColorUtils
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.media.MediaScrimState.STATE_SCRIM_HIDDEN
import com.android.systemui.media.MediaScrimState.STATE_SCRIM_VISIBLE
import com.android.systemui.media.remedia.motionart.LunarisMotionArt
import com.android.systemui.util.ScrimUtils

import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.*
import javax.inject.Inject

enum class MediaScrimState {
    STATE_SCRIM_VISIBLE,
    STATE_SCRIM_HIDDEN
}

@SysUISingleton
class MediaViewController @VisibleForTesting internal constructor(
    private val context: Context,
    private val backgroundDispatcher: CoroutineDispatcher,
    private val mediaSessionManager: MediaSessionManager,
    private val scrimUtils: ScrimUtils
) : MediaSessionManager.MediaDataListener, ScrimUtils.ScrimEventListener {

    @Inject
    constructor(
        context: Context,
        @Background backgroundDispatcher: CoroutineDispatcher
    ) : this(context, backgroundDispatcher, MediaSessionManager.get(), ScrimUtils.get(context))

    private val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var scrimState = STATE_SCRIM_HIDDEN

    private var listening = false
    private var featureEnabled = false
    data class MusicClockLayout(val offsetDp: Int = 0, val sizeSp: Int = 18)

    private val _musicClockLayout = MutableStateFlow(MusicClockLayout())
    val musicClockLayout = _musicClockLayout.asStateFlow()
    private var musicClockBottom = 0
    private var scrimAlphaTarget: Float? = null
    private var musicClockEnabled = false
    private val _musicClockVisible = MutableStateFlow(false)
    val musicClockVisible = _musicClockVisible.asStateFlow()
    private var framedAlbumShowing = false
    private var aodEnabled = false
    private var artworkDrawable: Drawable? = null
    private var highResArtworkDrawable: Drawable? = null
    private var artworkSource: MediaSessionManager.ArtworkSource? = null
    private var isMediaPlaying = false
    private var bouncerShowing = false
    private var keyguardGoingAway = false
    private var keyguardFadingAway = false
    private var screenInteractive = context.getSystemService(PowerManager::class.java).isInteractive

    private var mediaFilter = 0
    private var mediaFadeLevel = 40
    private var mediaBlurLevel = 90
    private var pixelSize = 20
    private var aodDimLevel = 35

    private var expandedMusicOpen = false

    private val _fullscreenPlayer = MutableStateFlow(false)
    val fullscreenPlayer = _fullscreenPlayer.asStateFlow()
    private var fullscreenPlayerEnabled = false
    private var fullscreenPlayerAvailable = false
    private var fullscreenPlayerRequested = false
    private var fullscreenPlayerCardTop = 0
    private var fullscreenArtLayout = false
    private var fullscreenPlayerDrawn = false
    private var fullscreenMorph = 0f
    private var artworkClearJob: Job? = null
    private var playbackState = PlaybackState.STATE_NONE

    private val EXPANDED_MUSIC_BLUR_LEVEL = 120
    private val EXPANDED_MUSIC_FADE_LEVEL = 50
    private val EXPANDED_MUSIC_FILTER = 1

    private val settingsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            when (uri?.lastPathSegment) {
                Settings.System.LS_MEDIA_ART_MUSIC_CLOCK,
                Settings.System.LS_MEDIA_ART_MUSIC_CLOCK_OFFSET,
                Settings.System.LS_MEDIA_ART_MUSIC_CLOCK_SIZE -> updateMusicClockSettings()
                else -> updateSettings()
            }
        }
    }

    private val mediaBackground = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
    }
    private val framedAlbum = FramedMediaArtView(context).apply { visibility = View.GONE }

    private val mediaScrim = object : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val parentWidth = View.MeasureSpec.getSize(widthMeasureSpec)
            val parentHeight = View.MeasureSpec.getSize(heightMeasureSpec)
            val lp = framedAlbum.layoutParams as FrameLayout.LayoutParams
            if (fullscreenArtLayout) {
                val top = musicClockBottom / 2
                val bottom =
                    if (fullscreenPlayerCardTop > top) fullscreenPlayerCardTop
                    else (parentHeight * FULLSCREEN_ART_FALLBACK_BOTTOM).roundToInt()
                lp.width = parentWidth
                lp.height = (bottom - top).coerceAtLeast(1)
                lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                lp.topMargin = top
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                return
            }
            if (framedAlbum.style == FramedMediaArtView.Style.FADE_BLUR) {
                val size = minOf(
                    parentWidth,
                    (parentHeight * FADE_BLUR_MAX_HEIGHT_FRACTION).roundToInt()
                ).coerceAtLeast(1)
                val remainingHeight = (parentHeight - size).coerceAtLeast(0)
                lp.width = size
                lp.height = size
                lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                lp.topMargin = (remainingHeight * FADE_BLUR_TOP_SPACE_RATIO).roundToInt()
            } else {
                val size = minOf(
                    parentWidth * 0.86f,
                    parentHeight * 0.44f,
                    480f * resources.displayMetrics.density
                ).roundToInt().coerceAtLeast(1)
                lp.width = size
                lp.height = size
                lp.gravity = Gravity.CENTER
                lp.topMargin = 0
            }
            if (musicClockBottom > 0) {
                val clockBottom = musicClockBottom.coerceAtMost((parentHeight - 1).coerceAtLeast(0))
                val top = if (lp.gravity == Gravity.CENTER) (parentHeight - lp.height) / 2 else lp.topMargin
                val size = minOf(lp.width, (parentHeight - clockBottom).coerceAtLeast(1))
                lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                lp.topMargin = maxOf(top, clockBottom)
                lp.width = size
                lp.height = size
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }

        override fun onConfigurationChanged(newConfig: Configuration) {
            super.onConfigurationChanged(newConfig)
            coroutineScope.launch {
                if (isAlbumArtVisible && shouldShowMediaArt()) updateMediaArt()
                updateMediaState()
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            updateBlurSource()
            coroutineScope.launch { updateFramedAlbum() }
        }

        override fun onDetachedFromWindow() {
            _musicClockVisible.value = false
            clearBlurSource()
            stopMotionArt()
            super.onDetachedFromWindow()
        }
    }.apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        clipChildren = false
        clipToPadding = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(mediaBackground, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        addView(framedAlbum, FrameLayout.LayoutParams(0, 0, Gravity.CENTER))
        visibility = View.GONE
    }

    private var mediaArtJob: Job? = null
    private var backgroundCrossfadeJob: Job? = null
    private var highResArtworkJob: Job? = null
    private var highResArtworkRequestId = 0L
    private var highResResolvedDrawable: Drawable? = null
    private var highResResolvedSource: MediaSessionManager.ArtworkSource? = null
    private var highResResolvedWithNetwork = false
    private var motionArtJob: Job? = null
    private var motionArtKey: Pair<String, String>? = null
    private var motionArtFile: File? = null
    private var motionArtResolved = false
    private var trackTitle = ""
    private var trackArtist = ""
    private var isAlbumArtVisible = false
        set(visible) {
            if (field == visible) return
            field = visible
            updateBlurSource()
            scrimUtils.setMediaArtVisible(visible)
        }
    private var blurSourceRoot: View? = null
    private var dismissingKeyguard = false
    private var artworkRequestId = 0L
    
    private var showDelayJob: Job? = null
    private var hideDelayJob: Job? = null
    
    private val MEDIA_SHOW_DELAY_MS = 200L
    private val MEDIA_HIDE_DELAY_MS = 100L

    private val sharedTypedValue = TypedValue()
    private val grayscaleMatrix = ColorMatrix().apply { setSaturation(0f) }

    init {
        INSTANCE = this

        context.contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.LS_MEDIA_ART_ENABLED),
            false,
            settingsObserver,
            UserHandle.USER_ALL
        )
        context.contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.LS_MEDIA_ART_AOD_ENABLED),
            false,
            settingsObserver,
            UserHandle.USER_ALL
        )
        for (key in listOf(
            Settings.System.LS_MEDIA_ART_FULLSCREEN_PLAYER,
            Settings.System.LS_MEDIA_ART_MUSIC_CLOCK,
            Settings.System.LS_MEDIA_ART_MUSIC_CLOCK_OFFSET,
            Settings.System.LS_MEDIA_ART_MUSIC_CLOCK_SIZE,
        )) {
            context.contentResolver.registerContentObserver(
                Settings.System.getUriFor(key), false, settingsObserver, UserHandle.USER_ALL
            )
        }
        context.contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.LS_MEDIA_ART_FILTER),
            false,
            settingsObserver,
            UserHandle.USER_ALL
        )
        context.contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.LS_MEDIA_ART_FADE_LEVEL),
            false,
            settingsObserver,
            UserHandle.USER_ALL
        )
        context.contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.LS_MEDIA_ART_BLUR_LEVEL),
            false,
            settingsObserver,
            UserHandle.USER_ALL
        )
        context.contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.LS_MEDIA_ART_PIXEL_SIZE),
            false,
            settingsObserver,
            UserHandle.USER_ALL
        )
        context.contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.LS_MEDIA_ART_AOD_DIM_LEVEL),
            false,
            settingsObserver,
            UserHandle.USER_ALL
        )

        // Keep user/keyguard state fresh even while the media-art setting is disabled.
        scrimUtils.addListener(this)
        updateSettings()
    }

    private fun updateSettings() {
        featureEnabled = Settings.System.getIntForUser(
            context.contentResolver,
            Settings.System.LS_MEDIA_ART_ENABLED,
            0,
            UserHandle.USER_CURRENT
        ) == 1

        aodEnabled = Settings.System.getIntForUser(
            context.contentResolver,
            Settings.System.LS_MEDIA_ART_AOD_ENABLED,
            0,
            UserHandle.USER_CURRENT
        ) == 1

        fullscreenPlayerEnabled = Settings.System.getIntForUser(
            context.contentResolver,
            Settings.System.LS_MEDIA_ART_FULLSCREEN_PLAYER,
            0,
            UserHandle.USER_CURRENT
        ) == 1

        mediaFilter = Settings.System.getIntForUser(
            context.contentResolver,
            Settings.System.LS_MEDIA_ART_FILTER,
            1,
            UserHandle.USER_CURRENT
        )

        updateMusicClockSettings()

        mediaFadeLevel = Settings.System.getIntForUser(
            context.contentResolver,
            Settings.System.LS_MEDIA_ART_FADE_LEVEL,
            40,
            UserHandle.USER_CURRENT
        ).coerceIn(0, 100)

        mediaBlurLevel = Settings.System.getIntForUser(
            context.contentResolver,
            Settings.System.LS_MEDIA_ART_BLUR_LEVEL,
            90,
            UserHandle.USER_CURRENT
        ).coerceIn(0, 200)

        pixelSize = Settings.System.getIntForUser(
            context.contentResolver,
            Settings.System.LS_MEDIA_ART_PIXEL_SIZE,
            20,
            UserHandle.USER_CURRENT
        ).coerceIn(5, 50)

        aodDimLevel = Settings.System.getIntForUser(
            context.contentResolver,
            Settings.System.LS_MEDIA_ART_AOD_DIM_LEVEL,
            35,
            UserHandle.USER_CURRENT
        ).coerceIn(0, 100)

        if (!featureEnabled) {
            resetHighResArtwork()
        }
        if (!featureEnabled && !expandedMusicOpen) {
            refreshListening()
            cleanupResources(isAlbumArtVisible)
            return
        }

        refreshListening()
        coroutineScope.launch {
            if (isAlbumArtVisible && shouldShowMediaArt()) updateMediaArt()
            updateMediaState()
        }
    }

    private fun refreshListening() {
        val shouldListen = featureEnabled || expandedMusicOpen
        if (shouldListen && !listening) {
            mediaSessionManager.addListener(this)
            listening = true
        } else if (!shouldListen && listening) {
            mediaSessionManager.removeListener(this)
            listening = false
        }
    }

    private fun isDozing(): Boolean = scrimUtils.isDozing()
    private fun isPulsing(): Boolean = scrimUtils.isPulsing()

    private val effectiveArtworkDrawable: Drawable?
        get() = highResArtworkDrawable ?: artworkDrawable

    private val effectiveMediaFilter: Int
        get() = when {
            expandedMusicOpen -> EXPANDED_MUSIC_FILTER
            _fullscreenPlayer.value -> FILTER_FADE_BLUR
            else -> mediaFilter
        }

    private val effectiveMediaBlurLevel: Int
        get() = if (expandedMusicOpen) EXPANDED_MUSIC_BLUR_LEVEL else mediaBlurLevel

    private val effectiveMediaFadeLevel: Int
        get() = if (expandedMusicOpen) EXPANDED_MUSIC_FADE_LEVEL else mediaFadeLevel

    private fun isLayeredMediaArtFilter(filter: Int): Boolean =
        filter == FILTER_FRAMED_ALBUM || filter == FILTER_FADE_BLUR

    private fun isBlurredMediaArtFilter(filter: Int): Boolean =
        filter == FILTER_BLUR || filter == FILTER_GRAYSCALE_BLUR || isLayeredMediaArtFilter(filter)

    private fun mediaColorMatrix(filter: Int): ColorMatrix? = when (filter) {
        FILTER_GRAYSCALE, FILTER_GRAYSCALE_BLUR -> ColorMatrix().apply { setSaturation(0f) }
        FILTER_SEPIA -> ColorMatrix().apply {
            setSaturation(0f)
            postConcat(
                ColorMatrix(
                    floatArrayOf(
                        1f, 0f, 0f, 0f, 30f,
                        0f, 1f, 0f, 0f, 20f,
                        0f, 0f, 1f, 0f, -10f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
        FILTER_INVERT -> ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        else -> null
    }

    private fun createTintFilter(alpha: Int): PorterDuffColorFilter {
        context.theme.resolveAttribute(android.R.attr.colorAccent, sharedTypedValue, true)
        val accent = sharedTypedValue.data
        return PorterDuffColorFilter(
            Color.argb(alpha, Color.red(accent), Color.green(accent), Color.blue(accent)),
            PorterDuff.Mode.SRC_ATOP
        )
    }

    private fun applyFullscreenMorphFilter(ambient: Boolean) {
        val target = if (ambient) ColorMatrix(grayscaleMatrix) else mediaColorMatrix(mediaFilter)
        val colorEffect = target?.takeIf { fullscreenMorph < 1f }?.let {
            val values = it.array
            for (i in values.indices) {
                val identity = if (i % 6 == 0) 1f else 0f
                values[i] += (identity - values[i]) * fullscreenMorph
            }
            RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(it))
        }
        framedAlbum.setRenderEffect(if (ambient) colorEffect else null)
        val blurred =
            if (ambient) isLayeredMediaArtFilter(mediaFilter)
            else isBlurredMediaArtFilter(mediaFilter)
        val base = if (blurred) mediaBlurLevel.toFloat() else 0f
        val level = base + (EXPANDED_MUSIC_BLUR_LEVEL - base) * fullscreenMorph
        val blurEffect = if (level > 0f) {
            RenderEffect.createBlurEffect(level, level, Shader.TileMode.MIRROR)
        } else null
        mediaBackground.setRenderEffect(
            if (blurEffect != null && colorEffect != null) {
                RenderEffect.createChainEffect(blurEffect, colorEffect)
            } else blurEffect ?: colorEffect
        )
        mediaBackground.colorFilter =
            if (!ambient && mediaFilter == FILTER_TINT && fullscreenMorph < 1f) {
                createTintFilter((TINT_ALPHA * (1f - fullscreenMorph)).roundToInt())
            } else null
    }

    private fun setupMediaFilter() {
        val ambient = (isDozing() || isPulsing()) && aodEnabled
        if (!expandedMusicOpen && (_fullscreenPlayer.value || fullscreenMorph > 0f)) {
            applyFullscreenMorphFilter(ambient)
            return
        }

        val grayscaleEffect = if (ambient) RenderEffect.createColorFilterEffect(
            ColorMatrixColorFilter(grayscaleMatrix)
        ) else null
        framedAlbum.setRenderEffect(grayscaleEffect)

        if (isLayeredMediaArtFilter(effectiveMediaFilter)) {
            val blurEffect = if (effectiveMediaBlurLevel > 0) RenderEffect.createBlurEffect(
                effectiveMediaBlurLevel.toFloat(),
                effectiveMediaBlurLevel.toFloat(),
                Shader.TileMode.MIRROR
            ) else null
            mediaBackground.setRenderEffect(
                if (blurEffect != null && grayscaleEffect != null) {
                    RenderEffect.createChainEffect(grayscaleEffect, blurEffect)
                } else blurEffect ?: grayscaleEffect
            )
            mediaBackground.colorFilter = null
            return
        }

        if (ambient) {
            mediaBackground.setRenderEffect(grayscaleEffect)
            mediaBackground.colorFilter = null
            return
        }

        val effect = when (effectiveMediaFilter) {
            1 -> if (effectiveMediaBlurLevel > 0) RenderEffect.createBlurEffect(
                effectiveMediaBlurLevel.toFloat(),
                effectiveMediaBlurLevel.toFloat(),
                Shader.TileMode.MIRROR
            ) else null
            FILTER_GRAYSCALE, FILTER_SEPIA, FILTER_INVERT ->
                mediaColorMatrix(effectiveMediaFilter)?.let {
                    RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(it))
                }
            4 -> null
            6 -> {
                val grayMatrix = ColorMatrix().apply { setSaturation(0f) }
                val grayscaleEffect = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(grayMatrix))
                if (effectiveMediaBlurLevel > 0) {
                    val blurEffect = RenderEffect.createBlurEffect(
                        effectiveMediaBlurLevel.toFloat(),
                        effectiveMediaBlurLevel.toFloat(),
                        Shader.TileMode.MIRROR
                    )
                    RenderEffect.createChainEffect(blurEffect, grayscaleEffect)
                } else grayscaleEffect
            }
            7 -> null
            else -> null
        }

        mediaBackground.setRenderEffect(effect)
        if (effectiveMediaFilter == FILTER_TINT) {
            mediaBackground.colorFilter = createTintFilter(TINT_ALPHA)
        } else {
            mediaBackground.colorFilter = null
        }
    }

    private fun shouldShowMediaArt(): Boolean {
        if (!featureEnabled && !expandedMusicOpen) return false
        
        val dozing = isDozing()
        val pulsing = isPulsing()

        if ((dozing || pulsing) && !aodEnabled && !expandedMusicOpen) return false
        
        if (artworkDrawable == null) return false
        val isPortrait = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        val isKeyguard = scrimUtils.isKeyguardShowing()
        val isCollapsed = scrimUtils.isPanelFullyCollapsed()
        if (!isPortrait || !isKeyguard || !isCollapsed) return false
        if (!isMediaPlaying && !(_fullscreenPlayer.value && isPlaybackResumable())) return false
        if (bouncerShowing || keyguardGoingAway || keyguardFadingAway) return false
        return true
    }

    private fun isPlaybackResumable(): Boolean =
        playbackState != PlaybackState.STATE_NONE &&
            playbackState != PlaybackState.STATE_STOPPED &&
            playbackState != PlaybackState.STATE_ERROR

    private fun canOpenFullscreenPlayer(): Boolean =
        fullscreenPlayerEnabled && featureEnabled && fullscreenPlayerAvailable &&
            !expandedMusicOpen && isAlbumArtVisible && !dismissingKeyguard &&
            mediaScrim.isAttachedToWindow && screenInteractive && !isDozing() && !isPulsing() &&
            shouldShowMediaArt()

    private fun updateFullscreenPlayer() {
        val open = fullscreenPlayerRequested && canOpenFullscreenPlayer()
        if (_fullscreenPlayer.value == open) return
        _fullscreenPlayer.value = open
        if (mediaFilter == FILTER_PIXELATE && isAlbumArtVisible) updateMediaArt()
    }

    fun expandFullscreenPlayer(): Boolean {
        if (!canOpenFullscreenPlayer()) return false
        fullscreenPlayerRequested = true
        updateMediaState()
        return true
    }

    fun collapseFullscreenPlayer() {
        fullscreenPlayerRequested = false
        updateMediaState()
    }

    fun setFullscreenPlayerAvailable(available: Boolean) {
        if (fullscreenPlayerAvailable == available) return
        fullscreenPlayerAvailable = available
        if (fullscreenPlayerEnabled) updateMediaState()
    }

    fun setFullscreenPlayerCardTop(top: Int) {
        if (fullscreenPlayerCardTop == top) return
        fullscreenPlayerCardTop = top
        if (fullscreenArtLayout) mediaScrim.requestLayout()
    }

    enum class FullscreenPlayerTransition { MORPH, FADE, NONE }

    fun fullscreenPlayerTransition(): FullscreenPlayerTransition = when {
        !screenInteractive -> FullscreenPlayerTransition.NONE
        isDozing() -> FullscreenPlayerTransition.FADE
        else -> FullscreenPlayerTransition.MORPH
    }

    fun isScreenInteractive(): Boolean = screenInteractive

    fun setFullscreenPlayerDrawn(drawn: Boolean) {
        if (fullscreenPlayerDrawn == drawn) return
        fullscreenPlayerDrawn = drawn
        updateMediaElevation()
    }

    fun setFullscreenPlayerMorph(progress: Float, opacity: Float, source: Rect?) {
        val morph = progress.coerceIn(0f, 1f) * opacity
        if (fullscreenMorph != morph) {
            fullscreenMorph = morph
            if (scrimState == STATE_SCRIM_VISIBLE && !dismissingKeyguard) setupMediaFilter()
        }
        if (
            progress <= 0f || progress == 1f || source == null || framedAlbum.height == 0 ||
                isLayeredMediaArtFilter(mediaFilter)
        ) {
            framedAlbum.scaleX = 1f
            framedAlbum.scaleY = 1f
            framedAlbum.translationX = 0f
            framedAlbum.translationY = 0f
            return
        }
        val remaining = 1f - progress
        val scale = progress + remaining * source.height() / framedAlbum.height
        framedAlbum.scaleX = scale
        framedAlbum.scaleY = scale
        framedAlbum.translationX =
            remaining * (source.exactCenterX() - (framedAlbum.left + framedAlbum.right) / 2f)
        framedAlbum.translationY =
            remaining * (source.exactCenterY() - (framedAlbum.top + framedAlbum.bottom) / 2f)
    }

    private fun cancelScrimAnim() {
        scrimAlphaTarget = null
        mediaScrim.animate().setListener(null).cancel()
    }

    private fun showMediaArt() {
        if (isAlbumArtVisible && scrimState == STATE_SCRIM_VISIBLE) {
            updateAodAlpha()
            return
        }
        if (mediaArtJob?.isActive != true) updateMediaArt()
    }

    private fun getTargetAlpha(): Float {
        return if ((isDozing() || isPulsing()) && aodEnabled) {
            aodDimLevel / 100f
        } else {
            1f
        }
    }

    private fun updateAodAlpha() {
        if (scrimState != STATE_SCRIM_VISIBLE) return
        
        val targetAlpha = getTargetAlpha()
        
        dismissingKeyguard = false
        updateFullscreenPlayer()
        setupMediaFilter()
        updateFramedAlbum()
        updateBlurSource()
        if (scrimAlphaTarget == targetAlpha) return
        cancelScrimAnim()
        scrimAlphaTarget = targetAlpha
        if (abs(mediaScrim.alpha - targetAlpha) > 0.005f) {
            mediaScrim.animate()
                .alpha(targetAlpha)
                .setDuration(300)
                .setListener(null)
                .start()
        } else {
            mediaScrim.alpha = targetAlpha
        }
    }

    private fun updateMediaArt() {
        cancelArtworkUpdate()
        if (!shouldShowMediaArt()) return
        val source = effectiveArtworkDrawable ?: return
        val requestId = artworkRequestId
        val filter = effectiveMediaFilter
        val blockSize = pixelSize
        val fadeLevel = if ((isDozing() || isPulsing()) && aodEnabled && !expandedMusicOpen) {
            min(effectiveMediaFadeLevel + 15, 100)
        } else effectiveMediaFadeLevel

        mediaArtJob = coroutineScope.launch {
            delay(40)
            val drawable = try {
                withContext(backgroundDispatcher) {
                    processArtwork(source, filter, blockSize, fadeLevel)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "processArtwork failed", e)
                null
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "Not enough memory for lockscreen artwork", e)
                null
            }
            // A lock/unlock, settings change or newer track can invalidate an in-flight render.
            if (
                requestId != artworkRequestId ||
                    source !== effectiveArtworkDrawable ||
                    !shouldShowMediaArt()
            ) {
                return@launch
            }
            if (drawable == null) {
                cleanupResources(isAlbumArtVisible)
                return@launch
            }

            val shouldCrossfade =
                isAlbumArtVisible &&
                    mediaScrim.visibility == View.VISIBLE &&
                    mediaBackground.drawable != null
            if (!isAlbumArtVisible) mediaScrim.alpha = 0f
            applyBackgroundDrawable(drawable, shouldCrossfade)
            mediaScrim.visibility = View.VISIBLE
            scrimState = STATE_SCRIM_VISIBLE
            // Depth wallpaper and notification blur must only react to successfully applied art.
            isAlbumArtVisible = true
            updateMediaElevation()
            updateAodAlpha()
        }
    }

    private fun applyBackgroundDrawable(drawable: Drawable, animate: Boolean) {
        backgroundCrossfadeJob?.cancel()
        backgroundCrossfadeJob = null
        val previous =
            (mediaBackground.drawable as? TransitionDrawable)?.getDrawable(1)
                ?: mediaBackground.drawable
        if (animate && previous != null && previous !== drawable) {
            val transition =
                TransitionDrawable(arrayOf(previous, drawable)).apply {
                    isCrossFadeEnabled = false
                }
            mediaBackground.setImageDrawable(transition)
            transition.startTransition(ARTWORK_CROSSFADE_MS)
            backgroundCrossfadeJob =
                coroutineScope.launch {
                    delay(ARTWORK_CROSSFADE_MS.toLong())
                    if (mediaBackground.drawable === transition) {
                        mediaBackground.setImageDrawable(drawable)
                    }
                }
        } else {
            mediaBackground.setImageDrawable(drawable)
        }
    }

    private fun cancelArtworkUpdate() {
        artworkRequestId++
        mediaArtJob?.cancel()
        mediaArtJob = null
    }

    private fun cancelHighResArtworkJob() {
        highResArtworkRequestId++
        highResArtworkJob?.cancel()
        highResArtworkJob = null
        if (highResArtworkDrawable == null) {
            highResResolvedDrawable = null
            highResResolvedSource = null
            highResResolvedWithNetwork = false
        }
    }

    private fun resetHighResArtwork() {
        highResArtworkRequestId++
        highResArtworkJob?.cancel()
        highResArtworkJob = null
        highResArtworkDrawable = null
        highResResolvedDrawable = null
        highResResolvedSource = null
        highResResolvedWithNetwork = false
    }

    private fun maybeLoadHighResArtwork() {
        if (!featureEnabled || !shouldShowMediaArt()) return
        val base = artworkDrawable ?: return
        val resolvedSource =
            artworkSource
                ?: MediaSessionManager.ArtworkSource(title = trackTitle, artist = trackArtist)
        val allowNetwork = screenInteractive && !isDozing() && !isPulsing()

        val sameTarget =
            highResResolvedDrawable === base && highResResolvedSource == resolvedSource
        if (
            sameTarget &&
                (highResArtworkDrawable != null || highResResolvedWithNetwork || !allowNetwork)
        ) {
            return
        }

        highResArtworkJob?.cancel()
        val requestId = ++highResArtworkRequestId
        highResResolvedDrawable = base
        highResResolvedSource = resolvedSource
        highResResolvedWithNetwork = allowNetwork

        val displayBounds =
            context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        val targetMaxDimension = max(displayBounds.width(), displayBounds.height())

        highResArtworkJob =
            coroutineScope.launch {
                delay(40)
                val bitmap =
                    try {
                        LockscreenHighResArtworkLoader.load(
                            context = context,
                            source = resolvedSource,
                            baselineDrawable = base,
                            targetMaxDimension = targetMaxDimension,
                            allowNetwork = allowNetwork,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to load lockscreen HD artwork", e)
                        null
                    }
                if (
                    requestId != highResArtworkRequestId ||
                        base !== artworkDrawable ||
                        !featureEnabled
                ) {
                    if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
                    return@launch
                }
                if (bitmap == null) return@launch
                if (!shouldShowMediaArt()) {
                    if (!bitmap.isRecycled) bitmap.recycle()
                    highResResolvedDrawable = null
                    highResResolvedSource = null
                    highResResolvedWithNetwork = false
                    return@launch
                }
                highResArtworkDrawable = BitmapDrawable(context.resources, bitmap)
                if (scrimState == STATE_SCRIM_VISIBLE) {
                    updateMediaArt()
                    updateFramedAlbum()
                }
            }
    }

    private fun animateAlbumBounds() {
        if (framedAlbumShowing && mediaScrim.isLaidOut && mediaScrim.isAttachedToWindow) {
            TransitionManager.beginDelayedTransition(mediaScrim, ChangeBounds().apply {
                addTarget(framedAlbum)
                duration = ARTWORK_CROSSFADE_MS.toLong()
            })
        }
    }

    fun setMusicClockBottom(bottom: Int) {
        if (musicClockBottom == bottom) return
        animateAlbumBounds()
        musicClockBottom = bottom
        mediaScrim.requestLayout()
    }

    private fun updateMusicClockSettings() {
        fun read(key: String, default: Int) = Settings.System.getIntForUser(
            context.contentResolver, key, default, UserHandle.USER_CURRENT
        )
        musicClockEnabled = read(Settings.System.LS_MEDIA_ART_MUSIC_CLOCK, 0) == 1
        _musicClockLayout.value = MusicClockLayout(
            offsetDp = read(Settings.System.LS_MEDIA_ART_MUSIC_CLOCK_OFFSET, 0).coerceIn(0, 96),
            sizeSp = read(Settings.System.LS_MEDIA_ART_MUSIC_CLOCK_SIZE, 18).coerceIn(12, 32),
        )
        updateMusicClock()
    }

    private fun updateMusicClock() {
        _musicClockVisible.value = (musicClockEnabled || _fullscreenPlayer.value) &&
            isAlbumArtVisible && !dismissingKeyguard &&
            mediaScrim.isAttachedToWindow && screenInteractive && !isDozing() && !isPulsing() &&
            isLayeredMediaArtFilter(effectiveMediaFilter) && shouldShowMediaArt()
    }

    private fun updateFramedAlbum() {
        updateMusicClock()
        val style = when (effectiveMediaFilter) {
            FILTER_FRAMED_ALBUM -> FramedMediaArtView.Style.FRAMED
            FILTER_FADE_BLUR -> FramedMediaArtView.Style.FADE_BLUR
            else -> null
        }
        if (style == null || !isAlbumArtVisible ||
            !shouldShowMediaArt() || dismissingKeyguard) {
            if (framedAlbumShowing) {
                framedAlbumShowing = false
                framedAlbum.animate().alpha(0f).setDuration(ARTWORK_CROSSFADE_MS.toLong())
                    .withEndAction {
                        framedAlbum.visibility = View.GONE
                        framedAlbum.clear()
                        resetMotionArt()
                    }.start()
            }
            return
        }
        val entering = !framedAlbumShowing
        if (entering) {
            framedAlbum.animate().cancel()
            if (framedAlbum.visibility != View.VISIBLE) framedAlbum.alpha = 0f
            framedAlbumShowing = true
        }
        val layoutChanged = fullscreenArtLayout != _fullscreenPlayer.value
        if (!entering && (framedAlbum.style != style || layoutChanged)) animateAlbumBounds()
        fullscreenArtLayout = _fullscreenPlayer.value
        val styleChanged = framedAlbum.updateStyle(style)
        effectiveArtworkDrawable?.let(framedAlbum::setArtwork)
        framedAlbum.visibility = View.VISIBLE
        if (entering) {
            framedAlbum.animate().alpha(1f).setDuration(ARTWORK_CROSSFADE_MS.toLong()).start()
        }
        if (styleChanged || layoutChanged || entering) {
            mediaScrim.requestLayout()
        }

        if (!mediaScrim.isAttachedToWindow || !screenInteractive || isDozing() || isPulsing()) {
            stopMotionArt()
            return
        }
        if (trackTitle.isBlank() || trackArtist.isBlank() ||
            trackTitle == "Unknown" || trackArtist == "Unknown") {
            resetMotionArt()
            return
        }

        val key = trackArtist to trackTitle
        if (key != motionArtKey) {
            resetMotionArt()
            motionArtKey = key
        }
        if (motionArtResolved) {
            framedAlbum.setMotionArt(motionArtFile)
            return
        }
        if (motionArtJob?.isActive == true) return
        motionArtJob = coroutineScope.launch {
            val file = try {
                LunarisMotionArt.find(context, key.first, key.second)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Cannot load lockscreen motion art", e)
                null
            }
            ensureActive()
            if (motionArtKey != key || !isLayeredMediaArtFilter(effectiveMediaFilter) ||
                !mediaScrim.isAttachedToWindow || !isAlbumArtVisible || dismissingKeyguard ||
                !shouldShowMediaArt() || !screenInteractive || isDozing() || isPulsing()) return@launch
            motionArtFile = file
            motionArtResolved = true
            framedAlbum.setMotionArt(file)
        }
    }

    private fun stopMotionArt() {
        motionArtJob?.cancel()
        motionArtJob = null
        framedAlbum.clearMotionArt()
    }

    private fun resetMotionArt() {
        stopMotionArt()
        motionArtKey = null
        motionArtFile = null
        motionArtResolved = false
    }

    private fun processArtwork(
        drawable: Drawable,
        filter: Int,
        blockSize: Int,
        fadeLevel: Int
    ): LayerDrawable {
        val resizedBitmap = renderResizedBitmap(drawable)

        val processedBitmap = if (filter == 7) {
            applyPixelation(resizedBitmap, blockSize)
        } else {
            resizedBitmap
        }

        val bitmapDrawable = BitmapDrawable(context.resources, processedBitmap).apply {
            alpha = 255
        }

        val fadeColor = ColorUtils.blendARGB(
            Color.TRANSPARENT,
            Color.BLACK,
            fadeLevel / 100f
        )

        val overlay = ColorDrawable(fadeColor)

        val layers = arrayOf<Drawable>(bitmapDrawable, overlay)
        return LayerDrawable(layers).apply {
            setBounds(0, 0, processedBitmap.width, processedBitmap.height)
            setLayerInset(1, 0, 0, 0, 0)
        }
    }

    private fun applyPixelation(source: Bitmap, pixelSize: Int): Bitmap {
        val width = source.width
        val height = source.height
        val config = source.config ?: Bitmap.Config.ARGB_8888
        val pixelated = Bitmap.createBitmap(width, height, config)
        val canvas = Canvas(pixelated)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFilterBitmap = false
        }

        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                val blockWidth = min(pixelSize, width - x)
                val blockHeight = min(pixelSize, height - y)
                
                val sampleX = x + blockWidth / 2
                val sampleY = y + blockHeight / 2
                val color = source.getPixel(
                    min(sampleX, width - 1),
                    min(sampleY, height - 1)
                )
                
                paint.color = color
                canvas.drawRect(
                    x.toFloat(),
                    y.toFloat(),
                    (x + blockWidth).toFloat(),
                    (y + blockHeight).toFloat(),
                    paint
                )
                
                x += pixelSize
            }
            y += pixelSize
        }

        if (source != pixelated && !source.isRecycled) {
            source.recycle()
        }

        return pixelated
    }

    private fun renderResizedBitmap(drawable: Drawable): Bitmap {
        val displayBounds =
            context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        val targetWidth = displayBounds.width().coerceAtLeast(1)
        val targetHeight = displayBounds.height().coerceAtLeast(1)

        if (drawable is BitmapDrawable) {
            val raw = requireNotNull(drawable.bitmap?.takeUnless { it.isRecycled })
            val swBitmap =
                if (raw.config == Bitmap.Config.HARDWARE) {
                    requireNotNull(raw.copy(Bitmap.Config.ARGB_8888, false))
                } else {
                    raw
                }
            return try {
                centerCropBitmap(swBitmap, targetWidth, targetHeight)
            } finally {
                if (swBitmap !== raw && !swBitmap.isRecycled) {
                    swBitmap.recycle()
                }
            }
        }

        val bitmap = drawableToBitmap(drawable)
        return try {
            centerCropBitmap(bitmap, targetWidth, targetHeight)
        } finally {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    private fun centerCropBitmap(bitmap: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
        val srcWidth = bitmap.width.coerceAtLeast(1)
        val srcHeight = bitmap.height.coerceAtLeast(1)
        val scale = max(targetWidth.toFloat() / srcWidth, targetHeight.toFloat() / srcHeight)
        val visibleSrcW = (targetWidth / scale).coerceAtMost(srcWidth.toFloat())
        val visibleSrcH = (targetHeight / scale).coerceAtMost(srcHeight.toFloat())
        val left = ((srcWidth - visibleSrcW) * 0.5f).roundToInt().coerceIn(0, srcWidth - 1)
        val top = ((srcHeight - visibleSrcH) * 0.5f).roundToInt().coerceIn(0, srcHeight - 1)
        val right = (left + visibleSrcW.roundToInt()).coerceIn(left + 1, srcWidth)
        val bottom = (top + visibleSrcH.roundToInt()).coerceIn(top + 1, srcHeight)

        val output = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(
            bitmap,
            Rect(left, top, right, bottom),
            Rect(0, 0, targetWidth, targetHeight),
            paint,
        )
        return output
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        val source = drawable.constantState?.newDrawable(context.resources)?.mutate() ?: drawable

        val w = max(1, source.intrinsicWidth)
        val h = max(1, source.intrinsicHeight)

        val cfg = if (source.opacity == PixelFormat.OPAQUE) {
            Bitmap.Config.RGB_565
        } else {
            Bitmap.Config.ARGB_8888
        }
        val bitmap = Bitmap.createBitmap(w, h, cfg)
        val canvas = Canvas(bitmap)
        val oldBounds = Rect(source.bounds)
        try {
            source.setBounds(0, 0, canvas.width, canvas.height)
            source.draw(canvas)
        } finally {
            source.setBounds(oldBounds)
        }
        return bitmap
    }

    private fun clearResources() {
        TransitionManager.endTransitions(mediaScrim)
        backgroundCrossfadeJob?.cancel()
        backgroundCrossfadeJob = null
        _musicClockVisible.value = false
        framedAlbum.animate().cancel()
        framedAlbumShowing = false
        framedAlbum.clear()
        framedAlbum.visibility = View.GONE
        mediaBackground.setImageDrawable(null)
        mediaBackground.setRenderEffect(null)
        mediaBackground.colorFilter = null
        mediaScrim.visibility = View.GONE
        resetMotionArt()
        resetHighResArtwork()
        scrimState = STATE_SCRIM_HIDDEN
        isAlbumArtVisible = false
        dismissingKeyguard = false
    }

    private fun updateBlurSource() {
        if (!isAlbumArtVisible || !mediaScrim.isAttachedToWindow) {
            clearBlurSource()
            return
        }
        val root = mediaScrim.rootView
        if (blurSourceRoot !== root) clearBlurSource()
        blurSourceRoot = root
        AxWindowBlurSource.setSource(root, mediaScrim)
    }

    private fun clearBlurSource() {
        blurSourceRoot?.let { AxWindowBlurSource.setSource(it, null) }
        blurSourceRoot = null
    }

    fun cleanupResources(animate: Boolean) {
        showDelayJob?.cancel()
        hideDelayJob?.cancel()
        backgroundCrossfadeJob?.cancel()
        backgroundCrossfadeJob = null
        cancelArtworkUpdate()
        cancelHighResArtworkJob()
        _fullscreenPlayer.value = false
        _musicClockVisible.value = false
        cancelScrimAnim()
        
        if (!animate) {
            dismissingKeyguard = false
            clearResources()
            return
        }
        
        dismissingKeyguard = true
        mediaScrim.animate()
            .alpha(0f)
            .setDuration(ARTWORK_CROSSFADE_MS.toLong())
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    clearResources()
                }
            })
            .start()
    }

    override fun onAlbumArtChanged(drawable: Drawable?) {
        coroutineScope.launch {
            artworkClearJob?.cancel()
            artworkClearJob = null
            if (drawable == null && _fullscreenPlayer.value) {
                artworkClearJob = coroutineScope.launch {
                    delay(FULLSCREEN_ARTWORK_CLEAR_DELAY_MS)
                    applyAlbumArt(null)
                }
            } else {
                applyAlbumArt(drawable)
            }
        }
    }

    private fun applyAlbumArt(drawable: Drawable?) {
        if (artworkDrawable === drawable) return
        artworkDrawable = drawable
        resetHighResArtwork()
        cancelArtworkUpdate()
        if (scrimState == STATE_SCRIM_VISIBLE && shouldShowMediaArt()) {
            updateMediaArt()
            maybeLoadHighResArtwork()
        }
        updateMediaState()
    }

    override fun onArtworkSourceChanged(source: MediaSessionManager.ArtworkSource?) {
        coroutineScope.launch {
            if (artworkSource == source) return@launch
            val hadHighRes = highResArtworkDrawable != null
            artworkSource = source
            resetHighResArtwork()
            if (scrimState == STATE_SCRIM_VISIBLE && shouldShowMediaArt()) {
                if (hadHighRes) {
                    updateMediaArt()
                    updateFramedAlbum()
                }
                maybeLoadHighResArtwork()
            } else if (shouldShowMediaArt()) {
                maybeLoadHighResArtwork()
            }
        }
    }

    override fun onPlaybackStateChanged(state: Int) {
        coroutineScope.launch {
            playbackState = state
            isMediaPlaying = state == PlaybackState.STATE_PLAYING
            if (!isPlaybackResumable()) fullscreenPlayerRequested = false
            // Pause/buffering does not necessarily trigger a new artwork callback on resume.
            // Only the artwork producer clears the cached source when a session/artwork is lost.
            updateMediaState()
        }
    }

    override fun onMetadataChanged(track: String, artist: String) {
        coroutineScope.launch {
            if (trackTitle == track && trackArtist == artist) return@launch
            trackTitle = track
            trackArtist = artist
            resetMotionArt()
            updateFramedAlbum()
            if (artworkSource == null && shouldShowMediaArt()) {
                resetHighResArtwork()
                maybeLoadHighResArtwork()
            }
        }
    }

    override fun onUserChanged() {
        coroutineScope.launch {
            fullscreenPlayerRequested = false
            cleanupResources(false)
            updateSettings()
        }
    }

    override fun onPrimaryBouncerShowingChanged(showing: Boolean) {
        bouncerShowing = showing
        if (showing) {
            showDelayJob?.cancel()
            hideDelayJob?.cancel()
            cleanupResources(true)
        } else {
            updateMediaState()
        }
    }

    override fun onKeyguardGoingAwayChanged(goingAway: Boolean) {
        keyguardGoingAway = goingAway
        if (goingAway) {
            showDelayJob?.cancel()
            hideDelayJob?.cancel()
            cleanupResources(true)
        } else {
            updateMediaState()
        }
    }

    override fun onKeyguardFadingAwayChanged(fadingAway: Boolean) {
        keyguardFadingAway = fadingAway
        if (fadingAway) {
            showDelayJob?.cancel()
            hideDelayJob?.cancel()
            cleanupResources(true)
        } else {
            updateMediaState()
        }
    }

    override fun onDozingChanged(dozing: Boolean) {
        if (dozing) fullscreenPlayerRequested = false
        coroutineScope.launch {
            if (isAlbumArtVisible && shouldShowMediaArt()) updateMediaArt()
            updateMediaElevation()
            updateMediaState()
        }
    }

    override fun setPulsing(pulsing: Boolean) {
        coroutineScope.launch {
            if (isAlbumArtVisible && shouldShowMediaArt()) updateMediaArt()
            updateMediaElevation()
            updateMediaState()
        }
    }

    private fun updateMediaElevation() {
        val ambient = isDozing() || isPulsing()
        mediaScrim.translationZ = if (ambient && !fullscreenPlayerDrawn) 1f else 0f
    }

    override fun onExpandedFractionChanged(expandedFraction: Float) {
        coroutineScope.launch {
            updateMediaState()
        }
    }

    override fun onBarStateChanged(state: Int) {
        coroutineScope.launch {
            updateMediaState()
        }
    }

    override fun onQsVisibilityChanged(visible: Boolean) {
        coroutineScope.launch {
            updateMediaState()
        }
    }

    override fun onKeyguardShowingChanged(showing: Boolean) {
        if (showing) {
            dismissingKeyguard = false
        } else {
            fullscreenPlayerRequested = false
            showDelayJob?.cancel()
            hideDelayJob?.cancel()
            cleanupResources(false)
        }
        coroutineScope.launch {
            updateMediaState()
        }
    }

    override fun onScreenTurnedOff() {
        screenInteractive = false
        fullscreenPlayerRequested = false
        showDelayJob?.cancel()
        hideDelayJob?.cancel()
        dismissingKeyguard = false
        cleanupResources(false)
    }

    override fun onStartedWakingUp() {
        screenInteractive = true
        dismissingKeyguard = false
        coroutineScope.launch {
            updateMediaState()
        }
    }

    private fun updateMediaState() {
        updateFullscreenPlayer()
        val shouldShow = shouldShowMediaArt()
        if (!shouldShow && musicClockVisible.value) {
            cleanupResources(true)
            return
        }
        updateMusicClock()
        
        if (shouldShow) {
            hideDelayJob?.cancel()
        } else {
            showDelayJob?.cancel()
            cancelArtworkUpdate()
            cancelHighResArtworkJob()
        }

        if (shouldShow && scrimState == STATE_SCRIM_HIDDEN) {
            if (showDelayJob?.isActive == true) return
            maybeLoadHighResArtwork()
            showDelayJob = coroutineScope.launch {
                delay(MEDIA_SHOW_DELAY_MS)
                if (shouldShowMediaArt() && scrimState == STATE_SCRIM_HIDDEN) {
                    showMediaArt()
                }
            }
        } else if (!shouldShow && scrimState == STATE_SCRIM_VISIBLE) {
            if (dismissingKeyguard || hideDelayJob?.isActive == true) return
            hideDelayJob = coroutineScope.launch {
                delay(MEDIA_HIDE_DELAY_MS)
                if (!shouldShowMediaArt() && scrimState == STATE_SCRIM_VISIBLE) {
                    cleanupResources(true)
                }
            }
        } else if (shouldShow && scrimState == STATE_SCRIM_VISIBLE) {
            maybeLoadHighResArtwork()
            updateAodAlpha()
        }
    }

    fun getMediaArtScrim() = mediaScrim

    fun albumArtVisible() = isAlbumArtVisible

    fun setSubjectAlpha(alpha: Float) {
        mediaScrim.post {
            cancelScrimAnim()
            mediaScrim.alpha = alpha.coerceIn(0f, 1f)
        }
    }

    fun setExpandedMusicOpen(open: Boolean) {
        if (expandedMusicOpen == open) return
        expandedMusicOpen = open
        coroutineScope.launch {
            refreshListening()
            if (scrimState == STATE_SCRIM_VISIBLE) {
                updateMediaArt()
                setupMediaFilter()
            }
            updateMediaState()
        }
    }

    fun onDetachedFromWindow() {
        context.contentResolver.unregisterContentObserver(settingsObserver)
        scrimUtils.removeListener(this)
        if (listening) {
            mediaSessionManager.removeListener(this)
            listening = false
        }
        cleanupResources(false)
        resetHighResArtwork()
        artworkSource = null
        artworkDrawable = null
        expandedMusicOpen = false
        coroutineScope.cancel()
        if (INSTANCE === this) INSTANCE = null
    }

    companion object {
        private const val TAG = "MediaViewController"
        private const val FILTER_BLUR = 1
        private const val FILTER_GRAYSCALE = 2
        private const val FILTER_SEPIA = 3
        private const val FILTER_TINT = 4
        private const val FILTER_INVERT = 5
        private const val FILTER_GRAYSCALE_BLUR = 6
        private const val FILTER_PIXELATE = 7
        private const val FILTER_FRAMED_ALBUM = 8
        private const val FILTER_FADE_BLUR = 9
        private const val FADE_BLUR_MAX_HEIGHT_FRACTION = 0.65f
        private const val FADE_BLUR_TOP_SPACE_RATIO = 0.22f
        private const val FULLSCREEN_ART_FALLBACK_BOTTOM = 0.72f
        private const val FULLSCREEN_ARTWORK_CLEAR_DELAY_MS = 600L
        private const val TINT_ALPHA = 150
        private const val ARTWORK_CROSSFADE_MS = 240

        @Volatile
        private var INSTANCE: MediaViewController? = null

        @JvmStatic
        fun get(context: Context): MediaViewController {
            return INSTANCE ?: throw IllegalStateException(
                "MediaViewController not initialized"
            )
        }
        @JvmStatic
        fun getOrNull(): MediaViewController? = INSTANCE
    }
}
