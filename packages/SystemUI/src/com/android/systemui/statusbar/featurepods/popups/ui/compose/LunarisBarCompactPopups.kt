/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.featurepods.popups.ui.compose

import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.format.DateUtils
import android.view.HapticFeedbackConstants
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.android.internal.util.lunaris.LunarisBarSettings
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.common.ui.compose.Icon as StatusBarIcon
import com.android.systemui.media.controls.shared.MediaSeekBarStyle
import com.android.systemui.media.controls.shared.model.MediaAction
import com.android.systemui.media.controls.ui.composable.StyledMediaSeekBar
import com.android.systemui.res.R
import com.android.systemui.statusbar.featurepods.info.ui.compose.InfoPopup
import com.android.systemui.statusbar.featurepods.media.shared.model.MediaControlChipModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupContentModel
import kotlinx.coroutines.delay

@Composable
internal fun LunarisBarCompactPopupContent(
    viewModel: PopupChipModel.Shown,
    onDismiss: () -> Unit,
    onReplyInputExpanded: (Boolean) -> Unit = {},
    notificationExpanded: Boolean = false,
    onNotificationExpandedChange: (Boolean) -> Unit = {},
) {
    when (val popupContent = viewModel.popupContent) {
        is PopupContentModel.Utility ->
            LunarisBarUtilityCard(popupContent.card, onDismiss, compact = true)
        is PopupContentModel.Media ->
            LunarisBarCompactMediaPopup(
                model = popupContent.model,
                seekBarStyle = popupContent.seekBarStyle,
                onDismiss = onDismiss,
            )
        is PopupContentModel.ScreenRecord ->
            LunarisBarScreenRecordPopup(model = popupContent.model, compact = true)
        is PopupContentModel.LiveScore ->
            LunarisBarLiveScorePopup(model = popupContent.model, compact = true, onDismiss = onDismiss)
        is PopupContentModel.Flashlight ->
            LunarisBarFlashlightPopup(model = popupContent.model, compact = true)
        is PopupContentModel.Info ->
            InfoPopup(popupContent, compact = true, onDismiss = onDismiss)
        is PopupContentModel.Stopwatch ->
            LunarisBarStopwatchPopup(model = popupContent.model, compact = true, onDismiss = onDismiss)
        is PopupContentModel.Alarm ->
            LunarisBarAlarmPopup(model = popupContent.model, compact = true, onDismiss = onDismiss)
        is PopupContentModel.SystemEvent ->
            SystemEventPopup(
                model = popupContent,
                compact = true,
                onDismiss = onDismiss,
                onDismissNotification = {
                    onDismiss()
                    viewModel.dismissNotification?.invoke()
                },
                onReplyInputExpanded = onReplyInputExpanded,
                notificationExpanded = notificationExpanded,
                onNotificationExpandedChange = onNotificationExpandedChange,
            )
        PopupContentModel.None ->
            LunarisBarPrivacyPopup(model = viewModel, compact = true, onDismiss = onDismiss)
    }
}

@Composable
internal fun LunarisBarCompactMediaPopup(
    model: MediaControlChipModel,
    seekBarStyle: MediaSeekBarStyle,
    onDismiss: () -> Unit,
    morph: Boolean = false,
) {
    val state = LocalLunarisBarState.current
    val settings = state.settings
    val colors = LocalLunarisBarColors.current
    val secondary = iosSecondaryText()
    val artwork = (model.artworkIcon as? IconModel.Loaded)?.drawable
    val accent = rememberAlbumArtAccent(artwork, fallback = colors.accent)
    val prevAction = model.transportActions?.prevOrCustom ?: model.previousAction
    val playPauseAction = model.transportActions?.playOrPause ?: model.playOrPause
    val nextAction = model.transportActions?.nextOrCustom ?: model.nextAction
    val showSlider = settings.isSliderVisible && model.durationMs > 0L
    val morphGlow =
        morph && settings.morphMediaStyle == LunarisBarSettings.MORPH_MEDIA_STYLE_GLOW
    val styled = !morph && !state.alternativeMedia
    val mediaBackground = if (settings.isDepthGlass) 0 else settings.mediaBackground
    val artShape =
        if (styled) lunarisBarIconShape(settings.artworkShape)
        else RoundedCornerShape(12.dp)
    val openMediaApp: () -> Unit = {
        if (model.openAppFromIsland == null) onDismiss()
        model.openApp?.invoke()
    }

    Box(Modifier.fillMaxWidth()) {
        if (morphGlow) {
            val darkSurface = colors.surface.luminance() <= 0.5f
            LunarisBarMorphMediaGlow(
                artwork = artwork ?: (model.appIcon as? IconModel.Loaded)?.drawable,
                trackKey = "${model.packageName}\u0000${model.songName}\u0000${model.artistName}",
                isPlaying = model.isPlaying,
                reducedMotion = settings.isReducedMotion,
                darkSurface = darkSurface,
                fallbackColor = if (darkSurface) Color.White else colors.accent,
                modifier = Modifier.matchParentSize(),
            )
        } else if (styled && artwork != null && mediaBackground in 1..2) {
            AndroidView(
                factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
                update = { it.setImageDrawable(artwork) },
                modifier =
                    Modifier.matchParentSize()
                        .then(if (mediaBackground == 2) Modifier.blur(20.dp) else Modifier),
            )
            Box(
                Modifier.matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                colors.surface.copy(alpha = 0.88f),
                                colors.surface.copy(alpha = 0.62f),
                            )
                        )
                    )
            )
        } else if (styled && mediaBackground in 3..4) {
            Box(
                Modifier.matchParentSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.tertiaryContainer,
                            )
                        )
                    )
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val artIcon =
                    model.artworkIcon
                        ?: model.appIcon
                        ?: IconModel.Resource(com.android.internal.R.drawable.ic_audio_media, null)
                Box(
                    modifier =
                        Modifier.size(50.dp)
                            .lunarisBarMorphTarget(LunarisBarMorphSlot.Leading)
                            .clip(artShape)
                            .background(colors.content.copy(alpha = 0.08f))
                            .clickable(
                                enabled = model.openApp != null,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = openMediaApp,
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    StatusBarIcon(
                        icon = artIcon,
                        modifier = Modifier.fillMaxSize(),
                        tint = Color.Unspecified,
                    )
                }
                Column(
                    modifier =
                        Modifier.weight(1f)
                            .clickable(
                                enabled = model.openApp != null,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = openMediaApp,
                            ),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = model.songName?.toString().orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!model.artistName.isNullOrBlank()) {
                        Text(
                            text = model.artistName.toString(),
                            style = MaterialTheme.typography.bodySmall,
                            color = secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                AudioReactiveBars(
                    isPlaying = model.isPlaying && !settings.isReducedMotion,
                    color = if (morph) colors.content else accent,
                    modifier = Modifier.lunarisBarMorphTarget(LunarisBarMorphSlot.Trailing),
                    artworkDrawable = artwork,
                    barWidth = 2.dp,
                    maxBarHeight = 20.dp,
                    spacing = 1.8.dp,
                )
            }
            if (showSlider) {
                CompactMediaProgressRow(
                    model = model,
                    seekBarStyle = seekBarStyle,
                    accent = accent,
                    artwork = artwork,
                )
            }
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            ) {
                if (morph) {
                    model.customActions
                        .firstOrNull { it.icon != null }
                        ?.let { action ->
                            CompactMediaIconButton(
                                action = action,
                                iconTint = colors.content,
                                size = 40.dp,
                                iconSize = 22.dp,
                                modifier = Modifier.align(Alignment.CenterStart),
                            )
                        }
                }
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    CompactMediaIconButton(
                        action = prevAction,
                        iconOverrideId = R.drawable.ic_skip_previous_filled,
                        iconTint = colors.content,
                        size = 42.dp,
                        iconSize = 28.dp,
                    )
                    CompactMediaIconButton(
                        action = playPauseAction,
                        iconTint = colors.content,
                        size = 46.dp,
                        iconSize = 34.dp,
                    )
                    CompactMediaIconButton(
                        action = nextAction,
                        iconOverrideId = R.drawable.ic_skip_next_filled,
                        iconTint = colors.content,
                        size = 42.dp,
                        iconSize = 28.dp,
                    )
                }
                model.openOutput?.let { openOutput ->
                    CompactMediaCircleButton(
                        icon = Icons.Outlined.Sensors,
                        contentDescription = stringResource(R.string.lunaris_bar_media_output),
                        iconTint = colors.content,
                        size = 40.dp,
                        iconSize = 22.dp,
                        modifier = Modifier.align(Alignment.CenterEnd),
                        onClick = {
                            onDismiss()
                            openOutput()
                        },
                    )
                } ?: Spacer(Modifier.width(40.dp).align(Alignment.CenterEnd))
            }
        }
    }
}

@Composable
private fun CompactMediaProgressRow(
    model: MediaControlChipModel,
    seekBarStyle: MediaSeekBarStyle,
    accent: Color,
    artwork: Drawable?,
) {
    val colors = LocalLunarisBarColors.current
    val secondary = iosSecondaryText()
    var scrubbing by remember(model.packageName, model.songName) { mutableStateOf(false) }
    var position by
        remember(model.packageName, model.songName) { mutableLongStateOf(model.currentPositionMs()) }

    LaunchedEffect(
        model.packageName,
        model.songName,
        model.positionMs,
        model.positionUpdateTimeMs,
        model.durationMs,
        model.isPlaying,
        model.playbackSpeed,
        scrubbing,
    ) {
        if (scrubbing) return@LaunchedEffect
        val basePosition = model.currentPositionMs()
        val start = SystemClock.elapsedRealtime()
        do {
            position =
                (basePosition +
                        if (model.isPlaying)
                            ((SystemClock.elapsedRealtime() - start) * model.playbackSpeed).toLong()
                        else 0L)
                    .coerceIn(0L, model.durationMs.coerceAtLeast(0L))
            if (!model.isPlaying) break
            delay(200)
        } while (true)
    }

    val remainingMs = (model.durationMs - position).coerceAtLeast(0L)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = DateUtils.formatElapsedTime(position / 1000L),
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = secondary,
        )
        StyledMediaSeekBar(
            style = seekBarStyle,
            contentColor = accent.toArgb(),
            artwork = artwork,
            positionMs = position,
            durationMs = model.durationMs,
            isPlaying = model.isPlaying,
            isScrubbing = scrubbing,
            interactive = model.canBeScrubbed,
            onScrubStart = { scrubbing = true },
            onScrubStop = { scrubbing = false },
            onSeek = {
                position = it
                model.seekTo?.invoke(it)
            },
            modifier = Modifier.weight(1f).height(24.dp),
        )
        Text(
            text = "-${DateUtils.formatElapsedTime(remainingMs / 1000L)}",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = secondary,
        )
    }
}

@Composable
private fun CompactMediaIconButton(
    action: MediaAction?,
    iconTint: Color,
    size: Dp,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    iconOverrideId: Int? = null,
) {
    val settings = LocalLunarisBarState.current.settings
    val view = LocalView.current
    val enabled = action?.action != null
    val contentDescription =
        action?.contentDescription?.toString()?.let(ContentDescription::Loaded)
    val iconModel =
        if (iconOverrideId != null) {
            IconModel.Resource(iconOverrideId, contentDescription)
        } else {
            action?.icon?.let { IconModel.Loaded(it, contentDescription) }
        }
    Box(
        modifier =
            modifier
                .size(size)
                .clip(CircleShape)
                .clickable(enabled = enabled) {
                    if (settings.isHapticsEnabled) {
                        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    }
                    action?.action?.run()
                },
        contentAlignment = Alignment.Center,
    ) {
        iconModel?.let {
            StatusBarIcon(
                icon = it,
                modifier = Modifier.size(iconSize),
                tint = iconTint.copy(alpha = if (enabled) 1f else 0.35f),
            )
        }
    }
}

@Composable
private fun CompactMediaCircleButton(
    icon: ImageVector,
    contentDescription: String?,
    iconTint: Color,
    size: Dp,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val settings = LocalLunarisBarState.current.settings
    val view = LocalView.current
    Box(
        modifier =
            modifier
                .size(size)
                .clip(CircleShape)
                .clickable {
                    if (settings.isHapticsEnabled) {
                        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    }
                    onClick()
                },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(iconSize),
        )
    }
}
