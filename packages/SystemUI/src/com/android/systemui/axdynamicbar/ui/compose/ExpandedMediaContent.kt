package com.android.systemui.axdynamicbar.ui.compose

import android.os.SystemClock
import android.text.format.DateUtils
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.axdynamicbar.domain.AxDynamicBarInteractor
import com.android.systemui.axdynamicbar.shared.*
import com.android.systemui.axdynamicbar.shared.IslandActions
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.islandevents.model.IslandEvent
import com.android.systemui.media.controls.shared.MediaSeekBarStyle
import com.android.systemui.media.controls.ui.compose.AndroidMediaSeekBar
import com.android.systemui.media.remedia.shared.model.LockscreenMediaStyle
import com.android.systemui.qs.composefragment.cosMediaRipple
import com.android.systemui.qs.panels.shared.model.LunarisQsNotificationMediaStyle
import com.android.systemui.qs.panels.ui.media.AxMediaArtworkScrim
import com.android.systemui.qs.panels.ui.media.LocalMediaButtonSquish
import com.android.systemui.qs.panels.ui.media.MediaArtwork
import com.android.systemui.qs.panels.ui.media.OneUiMediaLayout
import com.android.systemui.qs.panels.ui.media.lockscreenMediaCornerRadius
import com.android.systemui.qs.panels.ui.media.mediaActionPressFeedback
import com.android.systemui.qs.panels.ui.media.mediaSeekBarHeight
import com.android.systemui.qs.panels.ui.media.notificationMediaHeight
import com.android.systemui.qs.panels.ui.media.rememberAxMediaArtwork
import com.android.systemui.qs.panels.ui.media.rememberLunarisMotionArtFile
import com.android.systemui.res.R
import kotlin.math.abs
import kotlinx.coroutines.delay

private val ControlButtonSize = 48.dp
private val ControlIconSize = 24.dp

private val AlbumNameColor = Color.White
private val ArtistNameColor = Color.White.copy(alpha = 0.8f)

@Composable
internal fun MediaCard(
    event: IslandEvent.Media,
    interactor: IslandActions,
    modifier: Modifier = Modifier,
    onCollapse: () -> Unit = interactor::collapseIsland,
) {
    val bar = interactor as? AxDynamicBarInteractor
    val seekBarStyle = bar?.mediaSeekBarStyle?.collectAsStateWithLifecycle()?.value ?: MediaSeekBarStyle.DEFAULT
    val colors = rememberMediaColors(event)
    val motionArtEnabled = bar?.mediaMotionArt?.collectAsStateWithLifecycle()?.value == true
    val isDozing = bar?.isDozing?.collectAsStateWithLifecycle()?.value == true
    val shadeInteracting = bar?.isShadeInteracting?.collectAsStateWithLifecycle()?.value == true
    val playMotionArt = motionArtEnabled && event.isPlaying && !isDozing
    val motionArt = rememberLunarisMotionArtFile(event.artist, event.track, playMotionArt)
    val background by animateColorAsState(
        lerp(colors.surfaceTint, Color.Black, 0.8f),
        tween(250),
        label = "DynamicBarMediaBackground",
    )
    val radius = lockscreenMediaCornerRadius(LockscreenMediaStyle.ONE_UI)
    val shape = RoundedCornerShape(radius)
    val artwork = remember(event.albumArt) { event.albumArt?.let { IconModel.Loaded(it, null) } }
    val title = event.track.ifBlank { stringResource(R.string.ax_dynamic_bar_now_playing) }
    Box(
        modifier.fillMaxWidth()
            .height(notificationMediaHeight(LunarisQsNotificationMediaStyle.ONE_UI))
            .clip(shape)
            .cosMediaRipple(Triple(event.packageName, event.track, event.artist), radius, !isDozing)
            .background(background)
            .clickable {
                interactor.openMediaApp()
                onCollapse()
            }
    ) {
        MediaArtwork(
            artwork = rememberAxMediaArtwork(artwork, "${event.packageName}:${event.track}:${event.artist}"),
            overlayColor = background,
            motionArt = motionArt,
            motionArtPlaying = playMotionArt && !shadeInteracting,
            scrim = AxMediaArtworkScrim.TopLit,
        )
        CompositionLocalProvider(LocalMediaButtonSquish provides true) {
            OneUiMediaLayout(
                metadata = if (event.artist.isBlank()) title else "$title · ${event.artist}",
                foreground = Color.White,
                output = { minHeight ->
                    val interaction = remember { MutableInteractionSource() }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = minHeight).clip(CircleShape)
                            .mediaActionPressFeedback(interaction, enabled = true)
                            .clickable(interactionSource = interaction, indication = ripple(), role = Role.Button) {
                                interactor.openMediaOutputSwitcher()
                                onCollapse()
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            event.outputDeviceName.ifBlank {
                                stringResource(com.android.settingslib.R.string.media_transfer_this_device_name)
                            },
                            modifier = Modifier.weight(1f),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            painterResource(R.drawable.ic_qs_notification_media_output),
                            stringResource(R.string.media_output_dialog_accessibility_title),
                            Modifier.size(24.dp),
                            tint = Color.White,
                        )
                    }
                },
                appIcon = {
                    val icon = event.appIcon
                    if (icon != null) {
                        Image(
                            bitmap = icon.toScaledBitmap(14.dp),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp).clip(CircleShape),
                            colorFilter = ColorFilter.tint(Color.White),
                        )
                    } else {
                        Icon(painterResource(R.drawable.ic_music_note), null, Modifier.size(14.dp), tint = Color.White)
                    }
                },
                seekBar = {
                    key(event.packageName, event.track, event.artist, event.duration, seekBarStyle) {
                        MediaSeekBar(
                            event, interactor, colors.accent, seekBarStyle,
                            animationsAllowed = !isDozing && !shadeInteracting,
                        )
                    }
                },
                actions = { showSecondarySlots ->
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        MediaControls(event, interactor, showSecondarySlots)
                    }
                },
            )
        }
    }
}

@Composable
private fun MediaControls(
    event: IslandEvent.Media,
    interactor: IslandActions,
    showSecondarySlots: Boolean,
) {
    val background = Color.White.copy(alpha = 0.12f)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showSecondarySlots) MediaSecondaryAction(event, interactor, 0)
        MediaButton(background, interactor::skipPrev) {
            Icon(Icons.Filled.SkipPrevious, stringResource(R.string.ax_dynamic_bar_previous),
                Modifier.size(ControlIconSize), tint = Color.White)
        }
        MediaButton(background, interactor::togglePlayPause) {
            Icon(
                painter = rememberAnimatedVectorPainter(
                    AnimatedImageVector.animatedVectorResource(R.drawable.ic_media_play_button),
                    atEnd = event.isPlaying,
                ),
                contentDescription = stringResource(
                    if (event.isPlaying) R.string.ax_dynamic_bar_pause else R.string.ax_dynamic_bar_play
                ),
                modifier = Modifier.size(26.dp),
                tint = Color.White,
            )
        }
        MediaButton(background, interactor::skipNext) {
            Icon(Icons.Filled.SkipNext, stringResource(R.string.ax_dynamic_bar_next),
                Modifier.size(ControlIconSize), tint = Color.White)
        }
        if (showSecondarySlots) MediaSecondaryAction(event, interactor, 1)
    }
}

@Composable
private fun MediaButton(background: Color, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.size(ControlButtonSize).clip(CircleShape)
            .clickable(interaction, ripple(), role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxSize().mediaActionPressFeedback(interaction, enabled = true)
                .background(background, CircleShape),
            contentAlignment = Alignment.Center,
        ) { icon() }
    }
}

@Composable
private fun MediaSeekBar(
    event: IslandEvent.Media,
    interactor: IslandActions,
    accent: Color,
    seekBarStyle: MediaSeekBarStyle,
    animationsAllowed: Boolean,
) {
    val duration = event.duration.coerceAtLeast(0L)
    var scrubProgress by remember { mutableStateOf<Float?>(null) }
    var position by remember(event.position, event.positionUpdateTime) { mutableStateOf(event.position) }
    LaunchedEffect(event.position, event.positionUpdateTime, event.isPlaying, event.playbackSpeed, duration) {
        if (event.isPlaying && duration > 0 && event.positionUpdateTime > 0) {
            do {
                val elapsed = (SystemClock.elapsedRealtime() - event.positionUpdateTime).coerceAtLeast(0L)
                position = (event.position + (elapsed * event.playbackSpeed).toLong()).coerceIn(0L, duration)
                delay(100L)
            } while (position < duration)
        }
    }
    val progress = scrubProgress ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val elapsed = DateUtils.formatElapsedTime((progress * duration).toLong() / 1000L)
    val total = DateUtils.formatElapsedTime(duration / 1000L)
    val swipeLock = LocalDismissSwipeLock.current
    val timestampStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp)
    val timestampColor = Color.White.copy(alpha = 0.65f)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(elapsed, color = timestampColor, style = timestampStyle)
            AndroidMediaSeekBar(
                progress = progress,
                durationMs = duration,
                onScrubChange = { scrubProgress = it },
                onScrubFinished = { delta ->
                    if (abs(delta.x) >= abs(delta.y)) {
                        scrubProgress?.let { interactor.seekTo((it * duration).toLong()) }
                    }
                    scrubProgress = null
                },
                style = seekBarStyle,
                artwork = event.albumArt,
                isPlaying = event.isPlaying,
                enabled = duration > 0L,
                animationsAllowed = animationsAllowed,
                contentDescription = stringResource(R.string.controls_media_seekbar_description, elapsed, total),
                color = accent,
                backgroundColor = Color.White.copy(alpha = 0.3f),
                modifier = Modifier.weight(1f).height(mediaSeekBarHeight(seekBarStyle, dense = false))
                    .pointerInput(swipeLock) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            swipeLock.value = true
                            try {
                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                } while (event.changes.any { it.pressed })
                            } finally {
                                swipeLock.value = false
                            }
                        }
                    },
            )
            Text(total, color = timestampColor, style = timestampStyle)
        }
    }
}

@Composable
private fun MediaSecondaryAction(event: IslandEvent.Media, interactor: IslandActions, index: Int) {
    val action = event.customActions.getOrNull(index)
    if (action == null) {
        Spacer(Modifier.size(ControlButtonSize))
    } else {
        MediaButton(Color.Transparent, { interactor.sendCustomAction(action.action) }) {
            CustomActionIcon(action, tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
internal fun RowScope.CompactMediaRow(
    event: IslandEvent.Media,
    interactor: IslandActions,
) {
    event.albumArt?.let {
        Image(
            bitmap = it.toScaledBitmap(SizeCompactIcon),
            null,
            modifier = Modifier.size(SizeCompactIcon).clip(ShapeCompact),
            contentScale = ContentScale.Crop,
        )
    } ?: run {
        val accent = rememberMediaColors(event).accent
        Box(
            modifier = Modifier.size(SizeCompactIcon)
                .clip(ShapeCompact)
                .background(accent.copy(alpha = AlphaIconBg)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.MusicNote, null, tint = accent, modifier = Modifier.size(20.dp))
        }
    }
    Spacer(Modifier.width(SpaceLg))
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(SpaceXxs)) {
        Text(
            event.track.ifEmpty { stringResource(R.string.ax_dynamic_bar_music) },
            color = AlbumNameColor,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (event.artist.isNotEmpty())
            Text(
                event.artist,
                color = ArtistNameColor,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
    }
    Spacer(Modifier.width(SpaceMd))
    Surface(
        onClick = { interactor.togglePlayPause() },
        shape = CircleShape,
        color = ActionBg,
        modifier = Modifier.size(36.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                if (event.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                null,
                tint = OnActionText,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
