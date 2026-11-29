/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.featurepods.popups.ui.compose

import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.media.projection.StopReason
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateUtils
import android.view.HapticFeedbackConstants
import android.widget.ImageView
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.SportsScore
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.internal.util.lunaris.LunarisBarSettings
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.common.ui.compose.Icon as StatusBarIcon
import com.android.systemui.media.controls.shared.MediaSeekBarStyle
import com.android.systemui.media.controls.shared.model.MediaAction
import com.android.systemui.media.controls.ui.composable.StyledMediaSeekBar
import com.android.systemui.res.R
import com.android.systemui.statusbar.featurepods.alarm.shared.model.AlarmPopupModel
import com.android.systemui.statusbar.featurepods.flashlight.shared.model.FlashlightPopupModel
import com.android.systemui.statusbar.featurepods.livescore.shared.model.LiveScoreChipModel
import com.android.systemui.statusbar.featurepods.media.shared.model.MediaControlChipModel
import com.android.systemui.statusbar.featurepods.popups.shared.model.PopupActionModel
import com.android.systemui.statusbar.featurepods.popups.shared.model.PopupActionRole
import com.android.systemui.statusbar.featurepods.popups.ui.model.BluetoothBatteryComponent
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipId
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupContentModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.SystemEventKind
import com.android.systemui.statusbar.featurepods.screenrecord.shared.model.ScreenRecordPopupModel
import com.android.systemui.statusbar.featurepods.stopwatch.shared.model.StopwatchPopupModel
import kotlinx.coroutines.delay

internal fun lunarisBarCompactShape(settings: LunarisBarSettings): Shape {
    val radius = minOf(settings.cornerRadius, 28).dp
    return when (settings.expandedShape) {
        0 -> RoundedCornerShape(28.dp)
        1 -> RoundedCornerShape(radius)
        else -> LunarisBarSquircle(radius)
    }
}

@Composable
internal fun LunarisBarCompactPopupContent(
    viewModel: PopupChipModel.Shown,
    onDismiss: () -> Unit,
    onReplyInputExpanded: (Boolean) -> Unit = {},
) {
    when (val popupContent = viewModel.popupContent) {
        is PopupContentModel.Utility ->
            LunarisBarUtilityCard(popupContent.card, onDismiss, compact = true)
        is PopupContentModel.Media ->
            CompactMediaPopup(
                model = popupContent.model,
                seekBarStyle = popupContent.seekBarStyle,
                onDismiss = onDismiss,
            )
        is PopupContentModel.ScreenRecord ->
            CompactScreenRecordPopup(model = popupContent.model)
        is PopupContentModel.LiveScore ->
            CompactLiveScorePopup(model = popupContent.model, onDismiss = onDismiss)
        is PopupContentModel.Flashlight ->
            CompactFlashlightPopup(model = popupContent.model)
        is PopupContentModel.Stopwatch ->
            CompactStopwatchPopup(model = popupContent.model, onDismiss = onDismiss)
        is PopupContentModel.Alarm ->
            CompactAlarmPopup(model = popupContent.model, onDismiss = onDismiss)
        is PopupContentModel.SystemEvent ->
            CompactSystemEventPopup(
                model = popupContent,
                onDismiss = onDismiss,
                onDismissNotification = {
                    onDismiss()
                    viewModel.dismissNotification?.invoke()
                },
                onReplyInputExpanded = onReplyInputExpanded,
            )
        PopupContentModel.None ->
            CompactPrivacyPopup(model = viewModel, onDismiss = onDismiss)
    }
}

@Composable
private fun CompactMediaPopup(
    model: MediaControlChipModel,
    seekBarStyle: MediaSeekBarStyle,
    onDismiss: () -> Unit,
) {
    val state = LocalLunarisBarState.current
    val settings = state.settings
    val colors = LocalLunarisBarColors.current
    val artwork = (model.artworkIcon as? IconModel.Loaded)?.drawable
    val accent = rememberAlbumArtAccent(artwork, fallback = colors.accent)
    val onAccent = if (accent.luminance() > 0.5f) Color.Black else Color.White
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

    val prevAction = model.transportActions?.prevOrCustom ?: model.previousAction
    val playPauseAction = model.transportActions?.playOrPause ?: model.playOrPause
    val nextAction = model.transportActions?.nextOrCustom ?: model.nextAction
    val showSliderRow = (settings.isSliderVisible && model.durationMs > 0L) || model.openOutput != null
    val artShape =
        if (!state.alternativeMedia) lunarisBarIconShape(settings.artworkShape)
        else RoundedCornerShape(12.dp)
    val openMediaApp: () -> Unit = {
        if (model.openAppFromIsland == null) onDismiss()
        model.openApp?.invoke()
    }

    Box(Modifier.fillMaxWidth()) {
        if (!state.alternativeMedia && artwork != null && settings.mediaBackground in 1..2) {
            AndroidView(
                factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
                update = { it.setImageDrawable(artwork) },
                modifier =
                    Modifier.matchParentSize()
                        .then(if (settings.mediaBackground == 2) Modifier.blur(20.dp) else Modifier),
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
        } else if (!state.alternativeMedia && settings.mediaBackground in 3..4) {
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val artIcon =
                    model.artworkIcon
                        ?: model.appIcon
                        ?: IconModel.Resource(com.android.internal.R.drawable.ic_audio_media, null)
                Box(
                    modifier =
                        Modifier.size(46.dp)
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
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!model.artistName.isNullOrBlank()) {
                        Text(
                            text = model.artistName.toString(),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.content.copy(alpha = 0.68f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CompactMediaIconButton(
                        action = prevAction,
                        iconOverrideId = R.drawable.ic_skip_previous_filled,
                        containerColor = colors.content.copy(alpha = 0.12f),
                        iconTint = colors.content,
                        size = 34.dp,
                        iconSize = 18.dp,
                    )
                    CompactMediaIconButton(
                        action = playPauseAction,
                        containerColor = accent,
                        iconTint = onAccent,
                        size = 40.dp,
                        iconSize = 22.dp,
                    )
                    CompactMediaIconButton(
                        action = nextAction,
                        iconOverrideId = R.drawable.ic_skip_next_filled,
                        containerColor = colors.content.copy(alpha = 0.12f),
                        iconTint = colors.content,
                        size = 34.dp,
                        iconSize = 18.dp,
                    )
                }
            }
            if (showSliderRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (settings.isSliderVisible && model.durationMs > 0L) {
                        Text(
                            text = DateUtils.formatElapsedTime(position / 1000L),
                            style =
                                MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                            color = colors.content.copy(alpha = 0.65f),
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
                            modifier = Modifier.weight(1f).height(26.dp),
                        )
                        Text(
                            text = DateUtils.formatElapsedTime(model.durationMs / 1000L),
                            style =
                                MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                            color = colors.content.copy(alpha = 0.65f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    model.openOutput?.let { openOutput ->
                        CompactCircleIconButton(
                            icon = Icons.Outlined.Sensors,
                            contentDescription = stringResource(R.string.lunaris_bar_media_output),
                            containerColor = colors.content.copy(alpha = 0.14f),
                            iconTint = colors.content,
                            size = 30.dp,
                            iconSize = 16.dp,
                            onClick = {
                                onDismiss()
                                openOutput()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactMediaIconButton(
    action: MediaAction?,
    containerColor: Color,
    iconTint: Color,
    size: Dp,
    iconSize: Dp,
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
            Modifier.size(size)
                .clip(CircleShape)
                .background(containerColor.copy(alpha = if (enabled) containerColor.alpha else 0.06f))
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
private fun CompactFlashlightPopup(model: FlashlightPopupModel) {
    val settings = LocalLunarisBarState.current.settings
    val colors = LocalLunarisBarColors.current
    val view = LocalView.current
    val accent = IslandAccents.Flashlight
    val level = model.level
    val max = model.maxLevel
    val hasStrength = level != null && max != null && max > 1
    var dragging by remember(max) { mutableStateOf(false) }
    var value by remember(max) { mutableIntStateOf((level ?: 1).coerceIn(1, (max ?: 1).coerceAtLeast(1))) }
    val latest by rememberUpdatedState(model)
    if (hasStrength) {
        LaunchedEffect(level, dragging) {
            if (!dragging) value = level!!.coerceIn(1, max!!)
        }
        DisposableEffect(max) { onDispose { if (dragging) latest.setLevel(value) } }
    }
    val statusText =
        if (hasStrength) "${stringResource(R.string.lunaris_bar_on)} · ${value * 100 / max!!}%"
        else stringResource(R.string.lunaris_bar_on)

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CompactBadge(
                glyph = Icons.Default.FlashlightOn,
                containerColor = accent.copy(alpha = 0.18f),
                tint = accent,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.quick_settings_flashlight_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.content.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            CompactCircleIconButton(
                icon = Icons.Filled.PowerSettingsNew,
                contentDescription = stringResource(R.string.flashlight_dialog_turn_off),
                containerColor = colors.accent,
                iconTint = if (colors.accent.luminance() > 0.45f) Color.Black else Color.White,
                size = 42.dp,
                iconSize = 22.dp,
                onClick = model.turnOff,
            )
        }
        if (hasStrength) {
            Slider(
                value = value.toFloat(),
                valueRange = 1f..max!!.toFloat(),
                steps = (max - 2).coerceAtLeast(0),
                onValueChange = {
                    dragging = true
                    val next = it.toInt().coerceIn(1, max)
                    if (next != value && settings.isHapticsEnabled) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    value = next
                    model.setLevelTemporary(value)
                },
                onValueChangeFinished = {
                    model.setLevel(value)
                    dragging = false
                },
                modifier = Modifier.fillMaxWidth().height(28.dp),
                colors =
                    SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = colors.content.copy(alpha = 0.18f),
                    ),
            )
        }
    }
}

@Composable
private fun CompactLiveScorePopup(model: LiveScoreChipModel, onDismiss: () -> Unit) {
    val colors = LocalLunarisBarColors.current
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clickable(enabled = model.onOpen != null) {
                    onDismiss()
                    model.onOpen?.invoke()
                }
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (model.appName.isNotBlank() && model.appName != model.title) {
            Text(
                text = model.appName,
                style = MaterialTheme.typography.labelSmall,
                color = colors.content.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CompactBadge(
                icon = model.icon,
                glyph = Icons.Default.SportsScore,
                size = 38.dp,
            )
            Text(
                text = model.title ?: model.appName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.content,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier =
                    Modifier.clip(RoundedCornerShape(12.dp))
                        .background(colors.accent.copy(alpha = 0.18f))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = model.score,
                    style =
                        MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = colors.content,
                    maxLines = 1,
                )
            }
        }
        if (!model.subtitle.isNullOrBlank()) {
            Text(
                text = model.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.content.copy(alpha = 0.85f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.content.copy(alpha = 0.08f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun CompactStopwatchPopup(model: StopwatchPopupModel, onDismiss: () -> Unit) {
    val colors = LocalLunarisBarColors.current
    val elapsed = rememberStopwatchText(model)
    val canInline = model.actions.isNotEmpty() && model.actions.size <= 3 &&
        model.actions.all { compactActionIcon(it) != null }
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clickable(enabled = model.onOpen != null) {
                    onDismiss()
                    model.onOpen?.invoke()
                }
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CompactBadge(icon = model.icon, glyph = Icons.Default.Timer)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = elapsed,
                    style =
                        MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = colors.content,
                    maxLines = 1,
                )
                Text(
                    text = model.subtitle?.takeIf { it.isNotBlank() } ?: model.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.content.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (canInline) {
                InlineCompactActionCircles(model.actions)
            }
        }
        if (!canInline && model.actions.isNotEmpty()) {
            PopupActionChips(model.actions, colors.accent, compact = true)
        }
    }
}

@Composable
private fun CompactAlarmPopup(model: AlarmPopupModel, onDismiss: () -> Unit) {
    val colors = LocalLunarisBarColors.current
    val canInline = model.actions.isNotEmpty() && model.actions.size <= 3 &&
        model.actions.all { compactActionIcon(it) != null }
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clickable(enabled = model.onOpen != null) {
                    onDismiss()
                    model.onOpen?.invoke()
                }
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CompactBadge(glyph = Icons.Default.Alarm)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = model.fullTimeText,
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = colors.content,
                    maxLines = 1,
                )
                val subtitle = listOf(model.title, model.dayText).filter { it.isNotBlank() }.joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.content.copy(alpha = 0.68f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (canInline) {
                InlineCompactActionCircles(model.actions)
            }
        }
        if (!canInline && model.actions.isNotEmpty()) {
            PopupActionChips(model.actions, colors.accent, compact = true)
        }
    }
}

@Composable
private fun CompactScreenRecordPopup(model: ScreenRecordPopupModel) {
    val colors = LocalLunarisBarColors.current
    val recordingAccent = IslandAccents.Recording
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CompactBadge(
            glyph = Icons.Default.Videocam,
            containerColor = recordingAccent.copy(alpha = 0.18f),
            tint = recordingAccent,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val primaryText =
                when (model) {
                    is ScreenRecordPopupModel.Starting ->
                        stringResource(
                            R.string.dynamic_island_screen_record_countdown,
                            model.secondsUntilStarted,
                        )
                    is ScreenRecordPopupModel.Recording ->
                        rememberElapsedDurationText(model.startElapsedRealtimeMs)
                }
            Text(
                text = primaryText,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = colors.content,
                maxLines = 1,
            )
            Text(
                text = stringResource(R.string.screenrecord_ongoing_screen_only),
                style = MaterialTheme.typography.bodySmall,
                color = colors.content.copy(alpha = 0.68f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (model is ScreenRecordPopupModel.Recording) {
            CompactCircleIconButton(
                icon = Icons.Filled.Stop,
                contentDescription = stringResource(R.string.screenrecord_stop_label),
                containerColor = recordingAccent,
                iconTint = Color.White,
                size = 40.dp,
                iconSize = 20.dp,
                onClick = model.stopRecording,
            )
        }
    }
}

@Composable
private fun CompactPrivacyPopup(model: PopupChipModel.Shown, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalLunarisBarColors.current
    val sharing = model.chipId == PopupChipId.ShareScreenPrivacyIndicator
    val title =
        model.contentDescription
            ?: stringResource(
                if (sharing) R.string.lunaris_bar_screen_sharing else R.string.lunaris_bar_privacy
            )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CompactBadge(
            icon = model.icons.firstOrNull()?.icon,
            glyph = if (sharing) Icons.Default.ScreenShare else Icons.Default.PrivacyTip,
            size = 38.dp,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        PopupActionChips(
            actions =
                listOf(
                    PopupActionModel(
                        label =
                            stringResource(
                                if (sharing) R.string.screen_share_privacy_indicator_stop_sharing
                                else R.string.lunaris_bar_privacy_settings
                            ),
                        onClick = {
                            if (sharing) {
                                context
                                    .getSystemService(MediaProjectionManager::class.java)
                                    ?.stopActiveProjection(StopReason.STOP_PRIVACY_CHIP)
                            } else {
                                lunarisBarLaunch(context, Intent(Settings.ACTION_PRIVACY_SETTINGS))
                            }
                            onDismiss()
                        },
                        emphasized = true,
                    )
                ),
            accent = colors.accent,
            compact = true,
        )
    }
}

@Composable
private fun CompactSystemEventPopup(
    model: PopupContentModel.SystemEvent,
    onDismiss: () -> Unit,
    onDismissNotification: () -> Unit,
    onReplyInputExpanded: (Boolean) -> Unit,
) {
    when (model.kind) {
        SystemEventKind.Call ->
            CallPopup(model, onDismissNotification = onDismissNotification, compact = true)
        SystemEventKind.Bluetooth -> CompactBluetoothPopup(model, onDismiss = onDismiss)
        SystemEventKind.Timer -> CompactTimerPopup(model)
        SystemEventKind.Charging -> CompactChargingPopup(model, onDismiss = onDismiss)
        SystemEventKind.Unlock -> CompactUnlockPopup(model)
        else ->
            CompactGenericEventPopup(
                model = model,
                onDismiss = onDismiss,
                onReplyInputExpanded = onReplyInputExpanded,
            )
    }
}

@Composable
private fun CompactUnlockPopup(model: PopupContentModel.SystemEvent) {
    val colors = LocalLunarisBarColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CompactBadge(icon = model.icon, glyph = model.kind.glyph, size = 36.dp)
        Column(Modifier.weight(1f)) {
            Text(
                text = model.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (model.text.isNotBlank()) {
                Text(
                    text = model.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.content.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CompactBluetoothPopup(model: PopupContentModel.SystemEvent, onDismiss: () -> Unit) {
    val colors = LocalLunarisBarColors.current
    val settings = LocalLunarisBarState.current.settings
    val showBattery = settings.enabled("feature_bluetooth_show_battery", true)
    val caseBattery =
        if (showBattery) {
            model.bluetoothBatteries.firstOrNull { it.component == BluetoothBatteryComponent.Case }
        } else null
    val earbuds =
        if (showBattery) {
            model.bluetoothBatteries.filter { it.component != BluetoothBatteryComponent.Case }
        } else emptyList()
    val artwork = (model.image as? IconModel.Loaded)?.drawable
    val openAction = model.actions.firstOrNull { it.role == PopupActionRole.OpenApp }
    val disconnectAction = model.actions.firstOrNull { it.role != PopupActionRole.OpenApp }
    val disconnectIcon =
        disconnectAction?.let { compactActionIcon(it) } ?: Icons.Filled.BluetoothDisabled
    val extraActions = model.actions.filter { it != openAction && it != disconnectAction }

    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clickable(enabled = openAction != null) {
                    onDismiss()
                    openAction?.onClick?.invoke()
                }
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (artwork != null) {
                Box(
                    modifier =
                        Modifier.size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.content.copy(alpha = 0.08f))
                            .padding(4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = rememberDrawablePainter(artwork),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                CompactBadge(icon = model.icon, glyph = Icons.Filled.Bluetooth)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = model.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val badgeText = model.text.takeIf { it.isNotBlank() }
                    if (badgeText != null) {
                        Box(
                            modifier =
                                Modifier.clip(RoundedCornerShape(8.dp))
                                    .background(colors.accent.copy(alpha = 0.16f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.accent,
                                maxLines = 1,
                            )
                        }
                    }
                    if (caseBattery != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.dynamic_island_earbuds_case),
                                contentDescription = null,
                                tint = colors.content.copy(alpha = 0.72f),
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "${caseBattery.label} ${caseBattery.level}%",
                                style =
                                    MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                color = colors.content.copy(alpha = 0.78f),
                                maxLines = 1,
                            )
                        }
                    } else if (showBattery && !model.prominentText.isNullOrBlank()) {
                        Text(
                            text = model.prominentText,
                            style =
                                MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                            fontWeight = FontWeight.SemiBold,
                            color = colors.content.copy(alpha = 0.82f),
                            maxLines = 1,
                        )
                    }
                }
            }
            if (disconnectAction != null) {
                CompactCircleIconButton(
                    icon = disconnectIcon,
                    contentDescription = disconnectAction.label,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    iconTint = MaterialTheme.colorScheme.onErrorContainer,
                    size = 38.dp,
                    iconSize = 18.dp,
                    onClick = disconnectAction.onClick,
                )
            }
        }
        if (earbuds.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                earbuds.forEach { battery ->
                    Row(
                        modifier =
                            Modifier.weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.content.copy(alpha = 0.08f))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.dynamic_island_earbud),
                            contentDescription = null,
                            tint = colors.content,
                            modifier =
                                Modifier.size(18.dp).graphicsLayer {
                                    scaleX =
                                        if (battery.component == BluetoothBatteryComponent.RightEarbud)
                                            -1f
                                        else 1f
                                },
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = battery.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.content.copy(alpha = 0.68f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                if (battery.isCharging) {
                                    Icon(
                                        imageVector = Icons.Filled.Bolt,
                                        contentDescription =
                                            stringResource(R.string.lunaris_bar_charging),
                                        tint = colors.accent,
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                                Text(
                                    text = "${battery.level}%",
                                    style =
                                        MaterialTheme.typography.labelLarge.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.content,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        } else if (showBattery && model.progress != null) {
            CompactProgressBar(progress = model.progress, indeterminate = false)
        }
        if (extraActions.isNotEmpty()) {
            PopupActionChips(extraActions, colors.accent, compact = true)
        }
    }
}

@Composable
private fun CompactTimerPopup(model: PopupContentModel.SystemEvent) {
    val colors = LocalLunarisBarColors.current
    val remaining = rememberTimerText(model)
    val progress = rememberTimerProgress(model) ?: model.progress
    val canInline = model.actions.isNotEmpty() && model.actions.size <= 3 &&
        model.actions.all { compactActionIcon(it) != null }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CompactBadge(icon = model.icon, glyph = Icons.Filled.Timer)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = remaining,
                    style =
                        MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = colors.content,
                    maxLines = 1,
                )
                Text(
                    text = model.text.ifBlank { model.title },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.content.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (canInline) {
                InlineCompactActionCircles(model.actions)
            }
        }
        if (progress != null) {
            CompactProgressBar(progress = progress, indeterminate = false)
        }
        if (!canInline && model.actions.isNotEmpty()) {
            PopupActionChips(model.actions, colors.accent, compact = true)
        }
    }
}

@Composable
private fun CompactChargingPopup(model: PopupContentModel.SystemEvent, onDismiss: () -> Unit) {
    val colors = LocalLunarisBarColors.current
    val openAction = model.actions.firstOrNull { it.role == PopupActionRole.OpenApp }
    val secondaryActions = model.actions.filter { it.role != PopupActionRole.OpenApp }
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clickable(enabled = openAction != null) {
                    onDismiss()
                    openAction?.onClick?.invoke()
                }
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CompactBadge(
                icon = model.icon,
                glyph = model.kind.glyph,
                containerColor = IslandAccents.Battery.copy(alpha = 0.18f),
                tint = IslandAccents.Battery,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = model.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (model.text.isNotBlank()) {
                    Text(
                        text = model.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.content.copy(alpha = 0.68f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            model.prominentText?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = IslandAccents.Battery,
                    maxLines = 1,
                )
            }
        }
        if (model.progress != null || model.indeterminate) {
            CompactProgressBar(progress = model.progress, indeterminate = model.indeterminate)
        }
        if (model.chargingDetails.isNotEmpty()) {
            val summary =
                model.chargingDetails.joinToString(" · ") { detail ->
                    "${detail.value} ${detail.unit}".trim()
                }
            Text(
                text = summary,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = colors.content.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (secondaryActions.isNotEmpty()) {
            PopupActionChips(secondaryActions, colors.accent, compact = true)
        }
    }
}

@Composable
private fun CompactGenericEventPopup(
    model: PopupContentModel.SystemEvent,
    onDismiss: () -> Unit,
    onReplyInputExpanded: (Boolean) -> Unit,
) {
    val colors = LocalLunarisBarColors.current
    val reply = model.reply?.takeIf { it.isAvailable() }
    var replyExpanded by remember { mutableStateOf(false) }
    var replyText by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val currentReplyInputExpanded by rememberUpdatedState(onReplyInputExpanded)

    DisposableEffect(Unit) {
        onDispose {
            currentReplyInputExpanded(false)
            if (replyExpanded) keyboardController?.hide()
        }
    }
    LaunchedEffect(replyExpanded, reply != null) {
        if (replyExpanded && reply == null) {
            replyExpanded = false
            replyText = ""
            currentReplyInputExpanded(false)
            keyboardController?.hide()
        } else if (replyExpanded) {
            withFrameNanos {}
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    val openAction = model.actions.firstOrNull { it.role == PopupActionRole.OpenApp }
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clickable(enabled = openAction != null) {
                    onDismiss()
                    openAction?.onClick?.invoke()
                }
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CompactBadge(icon = model.icon, glyph = model.kind.glyph, size = 38.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!model.appName.isNullOrBlank() && model.appName != model.title) {
                    Text(
                        text = model.appName,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = model.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (model.text.isNotBlank()) {
                    Text(
                        text = model.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.content.copy(alpha = 0.74f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            model.prominentText?.let { prominent ->
                Box(
                    modifier =
                        Modifier.clip(RoundedCornerShape(10.dp))
                            .background(colors.content.copy(alpha = 0.1f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = prominent,
                        style =
                            MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = colors.content,
                        maxLines = 1,
                    )
                }
            }
        }
        if (model.indeterminate || model.progress != null) {
            CompactProgressBar(progress = model.progress, indeterminate = model.indeterminate)
        }
        if (replyExpanded && reply != null) {
            val replyLabel = stringResource(R.string.lunaris_bar_reply)
            val textStyle = MaterialTheme.typography.bodySmall
            val canSend = replyText.isNotBlank()
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f))
                        .padding(end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = replyText,
                    onValueChange = { replyText = it },
                    modifier =
                        Modifier.weight(1f)
                            .focusRequester(focusRequester)
                            .semantics { contentDescription = replyLabel },
                    textStyle = textStyle.copy(color = colors.content),
                    cursorBrush = SolidColor(colors.accent),
                    singleLine = true,
                    decorationBox = { innerTextField ->
                        Box(
                            modifier =
                                Modifier.fillMaxWidth()
                                    .heightIn(min = 38.dp)
                                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (replyText.isEmpty()) {
                                Text(
                                    text = replyLabel,
                                    modifier = Modifier.clearAndSetSemantics {},
                                    style = textStyle,
                                    color = colors.content.copy(alpha = 0.7f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                IconButton(
                    onClick = {
                        if (reply.submit(replyText)) {
                            replyText = ""
                            replyExpanded = false
                            onReplyInputExpanded(false)
                            keyboardController?.hide()
                        }
                    },
                    enabled = canSend,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = stringResource(R.string.lunaris_bar_send_reply),
                        modifier = Modifier.size(18.dp),
                        tint = if (canSend) colors.accent else colors.content.copy(alpha = 0.38f),
                    )
                }
            }
        }
        val visibleActions = model.actions.filter { it.role != PopupActionRole.OpenApp }
        val popupActions =
            when {
                reply == null -> visibleActions
                replyExpanded ->
                    listOf(
                        PopupActionModel(
                            label = stringResource(android.R.string.cancel),
                            onClick = {
                                replyExpanded = false
                                onReplyInputExpanded(false)
                                replyText = ""
                                keyboardController?.hide()
                            },
                        )
                    ) + visibleActions
                else ->
                    listOf(
                        PopupActionModel(
                            label = reply.label,
                            onClick = {
                                replyExpanded = true
                                onReplyInputExpanded(true)
                            },
                        )
                    ) + visibleActions
            }
        if (popupActions.isNotEmpty()) {
            PopupActionChips(popupActions, colors.accent, compact = true)
        }
    }
}

@Composable
private fun CompactBadge(
    icon: IconModel? = null,
    glyph: ImageVector? = null,
    size: Dp = 42.dp,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    tint: Color = LocalLunarisBarColors.current.accent,
) {
    val settings = LocalLunarisBarState.current.settings
    Box(
        modifier =
            Modifier.size(size)
                .clip(lunarisBarIconShape(settings.integer("card_icon_shape", 2, 0, 31)))
                .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            StatusBarIcon(
                icon = icon,
                tint = if (icon is IconModel.Loaded) Color.Unspecified else tint,
                modifier =
                    if (icon is IconModel.Loaded) Modifier.fillMaxSize()
                    else Modifier.size(size * 0.52f),
            )
        } else if (glyph != null) {
            Icon(
                imageVector = glyph,
                contentDescription = null,
                modifier = Modifier.size(size * 0.52f),
                tint = tint,
            )
        }
    }
}

@Composable
private fun CompactCircleIconButton(
    icon: ImageVector,
    contentDescription: String?,
    containerColor: Color,
    iconTint: Color,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    onClick: () -> Unit,
) {
    val settings = LocalLunarisBarState.current.settings
    val view = LocalView.current
    Box(
        modifier =
            Modifier.size(size)
                .clip(CircleShape)
                .background(containerColor)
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

@Composable
private fun InlineCompactActionCircles(actions: List<PopupActionModel>) {
    val colors = LocalLunarisBarColors.current
    val onAccent = if (colors.accent.luminance() > 0.45f) Color.Black else Color.White
    val hasExplicitEmphasis = actions.any { it.emphasized }
    val buttonSize = if (actions.size >= 3) 36.dp else 40.dp
    val iconSize = if (actions.size >= 3) 18.dp else 20.dp
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (actions.size >= 3) 6.dp else 8.dp),
    ) {
        actions.forEachIndexed { index, action ->
            val icon = compactActionIcon(action) ?: return@forEachIndexed
            val isPrimary = if (hasExplicitEmphasis) action.emphasized else index == 0
            val isDestructive = action.role == PopupActionRole.EndCall
            val container =
                when {
                    isDestructive -> MaterialTheme.colorScheme.error
                    isPrimary -> colors.accent
                    else -> colors.content.copy(alpha = 0.14f)
                }
            val tint =
                when {
                    isDestructive -> MaterialTheme.colorScheme.onError
                    isPrimary -> onAccent
                    else -> colors.content
                }
            CompactCircleIconButton(
                icon = icon,
                contentDescription = action.label,
                containerColor = container,
                iconTint = tint,
                size = buttonSize,
                iconSize = iconSize,
                onClick = action.onClick,
            )
        }
    }
}

@Composable
private fun CompactProgressBar(progress: Float?, indeterminate: Boolean) {
    val settings = LocalLunarisBarState.current.settings
    val colors = LocalLunarisBarColors.current
    val foreground =
        rememberLunarisBarPalette(
                settings.integer("progress_palette", 5, 0, 20),
                lunarisBarPartColors("progress", colors.accent to colors.content),
            )
            .first
    val track =
        rememberLunarisBarPalette(
                settings.integer("track_palette", 2, 0, 20),
                lunarisBarPartColors("track", colors.content.copy(alpha = 0.16f) to colors.content),
            )
            .first
    val barModifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
    if (indeterminate) {
        LinearProgressIndicator(
            modifier = barModifier,
            color = foreground,
            trackColor = track,
        )
    } else {
        LinearProgressIndicator(
            progress = { progress?.coerceIn(0f, 1f) ?: 0f },
            modifier = barModifier,
            color = foreground,
            trackColor = track,
        )
    }
}

private fun compactActionIcon(action: PopupActionModel): ImageVector? {
    if (action.role == PopupActionRole.AnswerCall) return Icons.Filled.Call
    if (action.role == PopupActionRole.EndCall) return Icons.Filled.CallEnd
    val label = action.label.trim().lowercase()
    if (label.startsWith("+") || label.startsWith("add ")) return Icons.Filled.Add
    return when (label) {
        "pause" -> Icons.Filled.Pause
        "resume",
        "play",
        "start" -> Icons.Filled.PlayArrow
        "stop" -> Icons.Filled.Stop
        "cancel",
        "close",
        "dismiss",
        "delete" -> Icons.Filled.Close
        "reset",
        "restart" -> Icons.Filled.Refresh
        "disconnect" -> Icons.Filled.BluetoothDisabled
        "lap",
        "flag" -> Icons.Filled.Flag
        "snooze" -> Icons.Filled.Snooze
        else -> null
    }
}
