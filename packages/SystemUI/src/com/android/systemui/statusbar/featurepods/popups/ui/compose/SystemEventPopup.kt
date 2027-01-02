/*
 * Copyright (C) 2024-2026 Lunaris AOSP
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

package com.android.systemui.statusbar.featurepods.popups.ui.compose

import android.media.AudioManager
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreTime
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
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
import androidx.compose.ui.unit.sp
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.common.ui.compose.Icon as StatusBarIcon
import com.android.systemui.res.R
import com.android.systemui.statusbar.featurepods.popups.shared.NotificationOtpExtractor
import com.android.systemui.statusbar.featurepods.popups.shared.model.PopupActionModel
import com.android.systemui.statusbar.featurepods.popups.shared.model.PopupActionRole
import com.android.systemui.statusbar.featurepods.popups.ui.model.BluetoothBatteryComponent
import com.android.systemui.statusbar.featurepods.popups.ui.model.BluetoothBatteryModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.ChargingDetailModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupContentModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.SystemEventKind
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
fun SystemEventPopup(
    model: PopupContentModel.SystemEvent,
    modifier: Modifier = Modifier,
    onDismissNotification: () -> Unit = {},
    onReplyInputExpanded: (Boolean) -> Unit = {},
    notificationExpanded: Boolean = false,
    onNotificationExpandedChange: (Boolean) -> Unit = {},
    compact: Boolean = false,
    onDismiss: () -> Unit = {},
) {
    when (model.kind) {
        SystemEventKind.Call ->
            CallPopup(
                model = model,
                modifier = modifier,
                onDismiss = onDismiss,
                onDismissNotification = onDismissNotification,
                compact = compact,
            )
        SystemEventKind.Timer -> IosTimerPopup(model, compact = compact, modifier = modifier)
        SystemEventKind.Bluetooth ->
            IosBluetoothPopup(model, compact = compact, onDismiss = onDismiss, modifier = modifier)
        SystemEventKind.Recording ->
            IosRecordingPopup(model, compact = compact, modifier = modifier)
        SystemEventKind.Ringer -> IosRingerPopup(model, compact = compact, modifier = modifier)
        SystemEventKind.Dnd -> IosDndPopup(model, compact = compact, modifier = modifier)
        SystemEventKind.Charging ->
            IosChargingPopup(model, compact = compact, onDismiss = onDismiss, modifier = modifier)
        SystemEventKind.Unlock -> IosUnlockPopup(model, compact = compact, modifier = modifier)
        SystemEventKind.Hotspot ->
            IosHotspotPopup(model, compact = compact, onDismiss = onDismiss, modifier = modifier)
        SystemEventKind.Vpn ->
            IosVpnPopup(model, compact = compact, onDismiss = onDismiss, modifier = modifier)
        SystemEventKind.NowPlaying ->
            IosNowPlayingPopup(model, compact = compact, onDismiss = onDismiss, modifier = modifier)
        SystemEventKind.RecentApps ->
            IosRecentAppsPopup(model, compact = compact, onDismiss = onDismiss, modifier = modifier)
        SystemEventKind.Ongoing ->
            IosOngoingPopup(model, compact = compact, onDismiss = onDismiss, modifier = modifier)
        SystemEventKind.Notification ->
            IosNotificationPopup(
                model = model,
                compact = compact,
                expanded = notificationExpanded,
                onExpandedChange = onNotificationExpandedChange,
                onDismiss = onDismiss,
                onDismissNotification = onDismissNotification,
                onReplyInputExpanded = onReplyInputExpanded,
                modifier = modifier,
            )
    }
}

@Composable
private fun IosTimerPopup(
    model: PopupContentModel.SystemEvent,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val primary = iosPrimaryText()
    val neutral = iosNeutralContainer()
    val remaining = rememberTimerText(model)
    val (toggleAction, stopAction, addMinuteAction) =
        remember(model.actions) {
            val toggle =
                model.actions.firstOrNull {
                    it.role == PopupActionRole.PauseTimer || it.role == PopupActionRole.ResumeTimer
                } ?: model.actions.firstOrNull {
                    it.role == PopupActionRole.Default &&
                        it.label.lowercase().let { l ->
                            l.contains("pause") ||
                                l.contains("resume") ||
                                l.contains("play") ||
                                (l.contains("start") && !l.contains("restart"))
                        }
                }
            val addMinute =
                model.actions.firstOrNull { it.role == PopupActionRole.AddMinuteTimer }
                    ?: model.actions.firstOrNull {
                        it != toggle &&
                            it.role == PopupActionRole.Default &&
                            it.label.lowercase().let { l ->
                                l.contains("+1") ||
                                    l.contains("add 1") ||
                                    l.contains("add min") ||
                                    l.contains("1 min")
                            }
                    }
            val stop =
                model.actions.firstOrNull { it.role == PopupActionRole.StopTimer }
                    ?: model.actions.firstOrNull {
                        it != toggle &&
                            it != addMinute &&
                            it.role == PopupActionRole.Default &&
                            it.label.lowercase().let { l ->
                                l.contains("cancel") ||
                                    l.contains("delete") ||
                                    l.contains("stop") ||
                                    l.contains("dismiss") ||
                                    l.contains("reset")
                            }
                    }
            Triple(toggle, stop, addMinute)
        }
    val buttonCount =
        (if (toggleAction != null) 1 else 0) +
            (if (stopAction != null) 1 else 0) +
            (if (addMinuteAction != null) 1 else 0)
    val btnSize =
        when {
            buttonCount >= 3 -> if (compact) 38.dp else 42.dp
            compact -> 42.dp
            else -> 46.dp
        }

    Row(
        modifier =
            modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) 14.dp else 18.dp,
                    vertical = if (compact) 12.dp else 14.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            toggleAction?.let { action ->
                val showPlay =
                    action.role == PopupActionRole.ResumeTimer ||
                        (action.role == PopupActionRole.Default &&
                            (model.timerPaused ||
                                action.label.contains("resume", ignoreCase = true) ||
                                action.label.contains("start", ignoreCase = true) ||
                                action.label.contains("play", ignoreCase = true)))
                IosCircleButton(
                    icon = if (showPlay) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    contentDescription = action.label,
                    containerColor = IosColors.OrangeSoftBg,
                    contentColor = IosColors.Orange,
                    size = btnSize,
                    iconSize = 22.dp,
                    onClick = action.onClick,
                )
            }
            stopAction?.let { action ->
                IosCircleButton(
                    icon = Icons.Filled.Close,
                    contentDescription = action.label,
                    containerColor = neutral,
                    contentColor = primary,
                    size = btnSize,
                    iconSize = 21.dp,
                    onClick = action.onClick,
                )
            }
            addMinuteAction?.let { action ->
                IosCircleButton(
                    icon = Icons.Filled.MoreTime,
                    contentDescription = action.label,
                    containerColor = neutral,
                    contentColor = IosColors.Orange,
                    size = btnSize,
                    iconSize = 21.dp,
                    onClick = action.onClick,
                )
            }
        }
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = model.text.ifBlank { model.title },
                style = MaterialTheme.typography.labelLarge,
                color = IosColors.Orange.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).padding(bottom = 4.dp),
            )
            Text(
                text = remaining,
                modifier = Modifier.lunarisBarMorphTarget(LunarisBarMorphSlot.Trailing),
                style =
                    MaterialTheme.typography.headlineSmall.copy(
                        fontFeatureSettings = "tnum",
                        fontSize = if (compact) 25.sp else 30.sp,
                    ),
                fontWeight = FontWeight.Medium,
                color = IosColors.Orange,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun IosBluetoothPopup(
    model: PopupContentModel.SystemEvent,
    compact: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = iosPrimaryText()
    val secondary = iosSecondaryText()
    val settings = LocalLunarisBarState.current.settings
    val showBattery = settings.enabled("feature_bluetooth_show_battery", true)
    val openAction = model.actions.firstOrNull { it.role == PopupActionRole.OpenApp }
    val disconnectAction = model.actions.firstOrNull { it.role != PopupActionRole.OpenApp }
    val artwork = (model.image as? IconModel.Loaded)?.drawable

    val overallBattery: Int? =
        if (!showBattery) null
        else {
            val buds =
                model.bluetoothBatteries.filter {
                    it.component != BluetoothBatteryComponent.Case && it.level in 0..100
                }
            buds.takeIf { it.isNotEmpty() }?.let { it.sumOf { b -> b.level } / it.size }
                ?: model.bluetoothBatteries
                    .firstOrNull { it.level in 0..100 }
                    ?.level
                ?: model.progress?.takeIf { it in 0f..1f }?.let { (it * 100f).roundToInt() }
                ?: model.prominentText?.filter { it.isDigit() }?.toIntOrNull()
        }

    Column(
        modifier =
            modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clickable(enabled = openAction != null) {
                    onDismiss()
                    openAction?.onClick?.invoke()
                }
                .padding(
                    horizontal = if (compact) 14.dp else 18.dp,
                    vertical = if (compact) 12.dp else 14.dp,
                ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier =
                    Modifier.size(if (compact) 40.dp else 44.dp)
                        .lunarisBarMorphTarget(LunarisBarMorphSlot.Leading),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    artwork != null ->
                        Image(
                            painter = rememberDrawablePainter(artwork),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                        )
                    model.icon != null ->
                        StatusBarIcon(
                            icon = model.icon,
                            tint = if (model.icon is IconModel.Loaded) Color.Unspecified else primary,
                            modifier = Modifier.size(32.dp),
                        )
                    else ->
                        Icon(
                            imageVector = Icons.Filled.Bluetooth,
                            contentDescription = null,
                            tint = IosColors.Blue,
                            modifier = Modifier.size(28.dp),
                        )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = model.text.ifBlank { stringResource(R.string.dynamic_island_event_connected) },
                    style = MaterialTheme.typography.labelMedium,
                    color = secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = model.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (overallBattery != null) {
                IosBatteryRingBadge(
                    level = overallBattery,
                    size = if (compact) 42.dp else 46.dp,
                    strokeWidth = 3.2.dp,
                    fontSize = 11.sp,
                )
            } else if (disconnectAction != null) {
                IosCircleButton(
                    icon = Icons.Filled.BluetoothDisabled,
                    contentDescription = disconnectAction.label,
                    containerColor = IosColors.RedSoftBg,
                    contentColor = IosColors.RedText,
                    size = if (compact) 40.dp else 44.dp,
                    iconSize = 19.dp,
                    onClick = disconnectAction.onClick,
                )
            }
        }

        if (showBattery && model.bluetoothBatteries.isNotEmpty()) {
            IosBluetoothBatteriesRow(model.bluetoothBatteries)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IosBluetoothBatteriesRow(batteries: List<BluetoothBatteryModel>) {
    val primary = iosPrimaryText()
    val secondary = iosSecondaryText()
    val elevated = iosElevatedContainer()
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = 3,
    ) {
        batteries.forEach { battery ->
            val ringColor = if (battery.level <= 20) IosColors.Red else IosColors.Green
            Row(
                modifier =
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(elevated)
                        .semantics(mergeDescendants = true) {}
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IosCircularProgressRing(
                    progress = battery.level / 100f,
                    color = ringColor,
                    size = 30.dp,
                    strokeWidth = 2.5.dp,
                ) {
                    Icon(
                        painter =
                            painterResource(
                                if (battery.component == BluetoothBatteryComponent.Case)
                                    R.drawable.dynamic_island_earbuds_case
                                else R.drawable.dynamic_island_earbud
                            ),
                        contentDescription = null,
                        tint = primary,
                        modifier =
                            Modifier.size(14.dp).graphicsLayer {
                                scaleX =
                                    if (battery.component == BluetoothBatteryComponent.RightEarbud)
                                        -1f
                                    else 1f
                            },
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = battery.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = secondary,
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
                                contentDescription = stringResource(R.string.lunaris_bar_charging),
                                tint = IosColors.Green,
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
                            color = ringColor,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IosRecordingPopup(
    model: PopupContentModel.SystemEvent,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val startMs = model.recordingStartTimeMs
    val isRecording = model.pulse
    val pausedAtMs = model.recordingPausedAtMs
    val pausedDurationMs = model.recordingPausedDurationMs
    fun currentElapsedSeconds(): Long =
        if (startMs == null) 0L
        else
            ((pausedAtMs ?: System.currentTimeMillis()) - startMs - pausedDurationMs)
                .coerceAtLeast(0L) / 1000L
    var totalSeconds by
        remember(startMs, pausedDurationMs, pausedAtMs) {
            mutableLongStateOf(currentElapsedSeconds())
        }
    LaunchedEffect(startMs, isRecording, pausedDurationMs, pausedAtMs) {
        if (startMs == null) return@LaunchedEffect
        totalSeconds = currentElapsedSeconds()
        if (isRecording) {
            while (true) {
                delay(500L)
                totalSeconds = currentElapsedSeconds()
            }
        }
    }
    val timeText =
        if (startMs != null) {
            val hrs = totalSeconds / 3600L
            val mins = (totalSeconds % 3600L) / 60L
            val secs = totalSeconds % 60L
            if (hrs > 0L) "%d:%02d:%02d".format(hrs, mins, secs)
            else "%02d:%02d".format(mins, secs)
        } else {
            model.prominentText ?: model.title
        }

    val pauseAction =
        model.actions.firstOrNull {
            it.role == PopupActionRole.PauseRecording || it.role == PopupActionRole.ResumeRecording
        }
    val stopAction =
        model.actions.firstOrNull { it.role == PopupActionRole.StopRecording }
            ?: model.actions.firstOrNull {
                val l = it.label.lowercase()
                it != pauseAction &&
                    (l.contains("stop") ||
                        l.contains("save") ||
                        l.contains("done") ||
                        l.contains("finish"))
            }

    Row(
        modifier =
            modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) 16.dp else 20.dp,
                    vertical = if (compact) 12.dp else 14.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IosLiveWaveform(
            color = IosColors.Red,
            isAnimating = isRecording,
            barCount = if (compact) 10 else 13,
            showTrailingDots = true,
            modifier = Modifier.weight(1f).height(26.dp),
        )
        Text(
            text = timeText,
            modifier = Modifier.lunarisBarMorphTarget(LunarisBarMorphSlot.Trailing),
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            color = IosColors.RedText,
            maxLines = 1,
        )
        pauseAction?.let { action ->
            val showPlay = !isRecording || action.role == PopupActionRole.ResumeRecording
            IosCircleButton(
                icon = if (showPlay) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                contentDescription = action.label,
                containerColor = iosNeutralContainer(),
                contentColor = iosPrimaryText(),
                size = if (compact) 38.dp else 42.dp,
                iconSize = 18.dp,
                onClick = action.onClick,
            )
        }
        stopAction?.let { action ->
            IosStopRecordButton(
                contentDescription = action.label,
                onClick = action.onClick,
                size = if (compact) 42.dp else 46.dp,
            )
        }
    }
}

@Composable
private fun IosRingerPopup(
    model: PopupContentModel.SystemEvent,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val primary = iosPrimaryText()
    val secondary = iosSecondaryText()
    val neutral = iosNeutralContainer()
    val mode = model.ringerMode
    val isSilentOrVibrate =
        mode == AudioManager.RINGER_MODE_SILENT || mode == AudioManager.RINGER_MODE_VIBRATE

    val icon =
        when (mode) {
            AudioManager.RINGER_MODE_SILENT -> Icons.Filled.NotificationsOff
            AudioManager.RINGER_MODE_VIBRATE -> Icons.Filled.Vibration
            else -> Icons.Filled.Notifications
        }
    val modeHeader =
        when (mode) {
            AudioManager.RINGER_MODE_SILENT -> stringResource(R.string.lunaris_bar_silent_mode)
            AudioManager.RINGER_MODE_VIBRATE -> stringResource(R.string.lunaris_bar_vibrate_mode)
            else -> stringResource(R.string.lunaris_bar_ring_mode)
        }
    val statusValue = stringResource(R.string.lunaris_bar_on)

    val ringAction = model.actions.getOrNull(0)
    val vibrateAction = model.actions.getOrNull(1)
    val silentAction = model.actions.getOrNull(2) ?: model.actions.lastOrNull()
    val cycleAction =
        when (mode) {
            AudioManager.RINGER_MODE_SILENT -> vibrateAction ?: ringAction
            AudioManager.RINGER_MODE_VIBRATE -> ringAction
            else -> silentAction
        }
    val toggleAction = if (isSilentOrVibrate) ringAction else silentAction
    val toggleLabel =
        stringResource(if (isSilentOrVibrate) R.string.lunaris_bar_unmute else R.string.lunaris_bar_mute)

    Row(
        modifier =
            modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clickable(enabled = cycleAction != null) { cycleAction?.onClick?.invoke() }
                .padding(
                    horizontal = if (compact) 16.dp else 20.dp,
                    vertical = if (compact) 12.dp else 14.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (mode == AudioManager.RINGER_MODE_SILENT) IosColors.RedText else primary,
            modifier =
                Modifier.size(26.dp).lunarisBarMorphTarget(LunarisBarMorphSlot.Leading),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = modeHeader,
                style = MaterialTheme.typography.labelMedium,
                color = secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = statusValue,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = primary,
                maxLines = 1,
            )
        }
        toggleAction?.let { action ->
            IosPillButton(
                label = toggleLabel,
                containerColor = neutral,
                contentColor = primary,
                height = if (compact) 34.dp else 36.dp,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                onClick = action.onClick,
            )
        }
    }
}

@Composable
private fun IosDndPopup(
    model: PopupContentModel.SystemEvent,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val dark = LocalLunarisBarColors.current.dark
    val turnOffAction = model.actions.firstOrNull()
    val discColor = if (dark) Color.White else IosColors.Lavender
    val moonColor = if (dark) IosColors.Lavender else Color.White

    Row(
        modifier =
            modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clickable(
                    enabled = turnOffAction != null,
                    onClickLabel = turnOffAction?.label,
                ) {
                    turnOffAction?.onClick?.invoke()
                }
                .padding(
                    start = if (compact) 12.dp else 14.dp,
                    end = if (compact) 18.dp else 22.dp,
                    top = if (compact) 12.dp else 14.dp,
                    bottom = if (compact) 12.dp else 14.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier =
                Modifier.size(if (compact) 42.dp else 46.dp)
                    .clip(CircleShape)
                    .background(discColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Bedtime,
                contentDescription = null,
                tint = moonColor,
                modifier =
                    Modifier.size(if (compact) 24.dp else 26.dp)
                        .lunarisBarMorphTarget(LunarisBarMorphSlot.Leading),
            )
        }
        Text(
            text = model.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = iosPrimaryText(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = model.text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = IosColors.Lavender,
            maxLines = 1,
            modifier = Modifier.lunarisBarMorphTarget(LunarisBarMorphSlot.Trailing),
        )
    }
}

@Composable
private fun IosChargingPopup(
    model: PopupContentModel.SystemEvent,
    compact: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = iosPrimaryText()
    val secondary = iosSecondaryText()
    val openAction = model.actions.firstOrNull { it.role == PopupActionRole.OpenApp }
    val batteryLevel =
        model.progress?.let { (it * 100f).roundToInt() }
            ?: model.prominentText?.filter { it.isDigit() }?.toIntOrNull()
            ?: 0

    Column(
        modifier =
            modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clickable(enabled = openAction != null) {
                    onDismiss()
                    openAction?.onClick?.invoke()
                }
                .padding(
                    horizontal = if (compact) 16.dp else 20.dp,
                    vertical = if (compact) 12.dp else 14.dp,
                ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier =
                    Modifier.size(if (compact) 38.dp else 42.dp)
                        .lunarisBarMorphTarget(LunarisBarMorphSlot.Leading)
                        .clip(CircleShape)
                        .background(IosColors.GreenSoftBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Bolt,
                    contentDescription = null,
                    tint = IosColors.Green,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = model.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (model.text.isNotBlank()) {
                    Text(
                        text = model.text,
                        style = MaterialTheme.typography.labelMedium,
                        color = secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IosBatteryRingBadge(
                level = batteryLevel,
                size = if (compact) 42.dp else 46.dp,
                strokeWidth = 3.2.dp,
                fontSize = 11.sp,
            )
        }

        if (model.chargingDetails.isNotEmpty()) {
            IosChargingDetailsGrid(model.chargingDetails, compact = compact)
        }
    }
}

@Composable
private fun IosChargingDetailsGrid(details: List<ChargingDetailModel>, compact: Boolean) {
    val primary = iosPrimaryText()
    val secondary = iosSecondaryText()
    val elevated = iosElevatedContainer()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        details.take(4).forEach { detail ->
            Column(
                modifier =
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(elevated)
                        .semantics(mergeDescendants = true) {}
                        .padding(horizontal = 8.dp, vertical = if (compact) 6.dp else 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "${detail.value}${detail.unit}",
                    style =
                        MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = primary,
                    maxLines = 1,
                )
                Text(
                    text = detail.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun IosUnlockPopup(
    model: PopupContentModel.SystemEvent,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val primary = iosPrimaryText()
    val secondary = iosSecondaryText()
    Row(
        modifier =
            modifier
                .widthIn(max = 300.dp)
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) 16.dp else 20.dp,
                    vertical = if (compact) 11.dp else 13.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IosUnlockGlyph(
            isFingerprint = model.isFingerprintUnlock,
            size = if (compact) 26.dp else 30.dp,
            modifier = Modifier.lunarisBarMorphTarget(LunarisBarMorphSlot.Leading),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = model.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (model.text.isNotBlank()) {
                Text(
                    text = model.text,
                    style = MaterialTheme.typography.labelMedium,
                    color = secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun IosHotspotPopup(
    model: PopupContentModel.SystemEvent,
    compact: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = iosPrimaryText()
    val secondary = iosSecondaryText()
    val openAction = model.actions.firstOrNull()
    Row(
        modifier =
            modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) 16.dp else 20.dp,
                    vertical = if (compact) 12.dp else 14.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier =
                Modifier.size(if (compact) 38.dp else 42.dp)
                    .lunarisBarMorphTarget(LunarisBarMorphSlot.Leading)
                    .clip(CircleShape)
                    .background(IosColors.GreenSoftBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.WifiTethering,
                contentDescription = null,
                tint = IosColors.Green,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = model.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (model.text.isNotBlank()) {
                Text(
                    text = model.text,
                    style = MaterialTheme.typography.labelMedium,
                    color = secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        openAction?.let { action ->
            IosPillButton(
                label = action.label,
                containerColor = iosNeutralContainer(),
                contentColor = primary,
                height = 34.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                onClick = {
                    onDismiss()
                    action.onClick()
                },
            )
        }
    }
}

@Composable
private fun IosVpnPopup(
    model: PopupContentModel.SystemEvent,
    compact: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = iosPrimaryText()
    val secondary = iosSecondaryText()
    val openAction = model.actions.firstOrNull()
    Row(
        modifier =
            modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) 16.dp else 20.dp,
                    vertical = if (compact) 12.dp else 14.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier =
                Modifier.size(if (compact) 38.dp else 42.dp)
                    .lunarisBarMorphTarget(LunarisBarMorphSlot.Leading)
                    .clip(CircleShape)
                    .background(IosColors.Indigo.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.VpnLock,
                contentDescription = null,
                tint = IosColors.Indigo,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = model.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = primary,
                maxLines = 1,
            )
            if (model.text.isNotBlank()) {
                Text(
                    text = model.text,
                    style = MaterialTheme.typography.labelMedium,
                    color = secondary,
                    maxLines = 1,
                )
            }
        }
        openAction?.let { action ->
            IosPillButton(
                label = action.label,
                containerColor = iosNeutralContainer(),
                contentColor = primary,
                height = 34.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                onClick = {
                    onDismiss()
                    action.onClick()
                },
            )
        }
    }
}

@Composable
private fun IosNowPlayingPopup(
    model: PopupContentModel.SystemEvent,
    compact: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = iosPrimaryText()
    val secondary = iosSecondaryText()
    val openAction = model.actions.firstOrNull { it.role == PopupActionRole.OpenApp }
    Row(
        modifier =
            modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clickable(enabled = openAction != null) {
                    onDismiss()
                    openAction?.onClick?.invoke()
                }
                .padding(
                    horizontal = if (compact) 16.dp else 20.dp,
                    vertical = if (compact) 12.dp else 14.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IosMinimalWaveformGlyph(
            colors = listOf(primary),
            size = 26.dp,
            animated = true,
            modifier = Modifier.lunarisBarMorphTarget(LunarisBarMorphSlot.Leading),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = model.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (model.text.isNotBlank()) {
                Text(
                    text = model.text,
                    style = MaterialTheme.typography.labelMedium,
                    color = secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun IosOngoingPopup(
    model: PopupContentModel.SystemEvent,
    compact: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (model.live != null) {
        LiveActivityPopup(model, model.live, compact, onDismiss, modifier)
        return
    }
    val primary = iosPrimaryText()
    val secondary = iosSecondaryText()
    val openAction = model.actions.firstOrNull { it.role == PopupActionRole.OpenApp }
    val nonOpenActions = model.actions.filter { it.role != PopupActionRole.OpenApp }

    if (model.progress != null || model.indeterminate) {
        val cancelAction = nonOpenActions.firstOrNull()
        Row(
            modifier =
                modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .clickable(enabled = openAction != null) {
                        onDismiss()
                        openAction?.onClick?.invoke()
                    }
                    .padding(
                        horizontal = if (compact) 16.dp else 18.dp,
                        vertical = if (compact) 12.dp else 14.dp,
                    ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier.size(40.dp).lunarisBarMorphTarget(LunarisBarMorphSlot.Leading),
                contentAlignment = Alignment.Center,
            ) {
                if (model.icon != null) {
                    StatusBarIcon(
                        icon = model.icon,
                        tint = if (model.icon is IconModel.Loaded) Color.Unspecified else IosColors.Blue,
                        modifier = Modifier.size(34.dp).clip(CircleShape),
                    )
                    if (model.isUpload && !model.hasTransferIcon) {
                        Box(
                            modifier =
                                Modifier.align(Alignment.BottomEnd)
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(IosColors.Blue)
                                    .border(
                                        1.5.dp,
                                        LocalLunarisBarColors.current.surface,
                                        CircleShape,
                                    ),
                            contentAlignment = Alignment.Center,
                        ) {
                            IosTransferArrowGlyph(
                                isUpload = true,
                                color = Color.White,
                                size = 9.dp,
                            )
                        }
                    }
                } else {
                    Box(
                        modifier =
                            Modifier.size(34.dp).clip(CircleShape).background(IosColors.BlueSoftBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        IosTransferArrowGlyph(
                            isUpload = model.isUpload,
                            color = IosColors.Blue,
                            size = 17.dp,
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = model.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (model.text.isNotBlank()) {
                    Text(
                        text = model.text,
                        style = MaterialTheme.typography.labelMedium,
                        color = secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IosCircularProgressRing(
                progress = model.progress,
                color = IosColors.Blue,
                indeterminate = model.indeterminate,
                size = if (compact) 42.dp else 46.dp,
                strokeWidth = 3.5.dp,
                modifier =
                    Modifier.clip(CircleShape).clickable(enabled = cancelAction != null) {
                        onDismiss()
                        cancelAction?.onClick?.invoke()
                    },
            ) {
                if (cancelAction != null) {
                    Box(
                        modifier =
                            Modifier.size(14.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(IosColors.Blue)
                    )
                } else if (!model.indeterminate && model.progress != null) {
                    Text(
                        text = "${(model.progress * 100f).roundToInt()}%",
                        style =
                            MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = IosColors.Blue,
                    )
                } else {
                    IosTransferArrowGlyph(
                        isUpload = model.isUpload,
                        color = IosColors.Blue,
                        size = 17.dp,
                    )
                }
            }
        }
        return
    }

    IosNotificationPopup(
        model = model,
        compact = compact,
        expanded = true,
        onExpandedChange = {},
        onDismiss = onDismiss,
        onDismissNotification = onDismiss,
        onReplyInputExpanded = {},
        modifier = modifier,
    )
}

@Composable
private fun IosNotificationAvatar(
    model: PopupContentModel.SystemEvent,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val primary = iosPrimaryText()
    val neutral = iosNeutralContainer()
    val surface = LocalLunarisBarColors.current.surface.copy(alpha = 1f)
    val senderIcon = model.icon
    val appIcon = model.appIcon
    val badgeSize = (size * 0.41f).coerceIn(15.dp, 19.dp)

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier.fillMaxSize().clip(CircleShape).background(neutral),
            contentAlignment = Alignment.Center,
        ) {
            when {
                senderIcon != null ->
                    StatusBarIcon(
                        icon = senderIcon,
                        tint = if (senderIcon is IconModel.Loaded) Color.Unspecified else primary,
                        modifier =
                            if (senderIcon is IconModel.Loaded) Modifier.fillMaxSize()
                            else Modifier.size(size * 0.52f),
                    )
                appIcon != null ->
                    StatusBarIcon(
                        icon = appIcon,
                        tint = if (appIcon is IconModel.Loaded) Color.Unspecified else primary,
                        modifier =
                            if (appIcon is IconModel.Loaded) Modifier.fillMaxSize()
                            else Modifier.size(size * 0.52f),
                    )
                else ->
                    Icon(
                        imageVector = Icons.Filled.Notifications,
                        contentDescription = null,
                        tint = primary,
                        modifier = Modifier.size(size * 0.52f),
                    )
            }
        }
        if (senderIcon != null && appIcon != null) {
            Box(
                modifier =
                    Modifier.align(Alignment.BottomEnd)
                        .size(badgeSize)
                        .clip(CircleShape)
                        .background(surface)
                        .border(1.5.dp, surface, CircleShape)
                        .padding(1.dp),
                contentAlignment = Alignment.Center,
            ) {
                StatusBarIcon(
                    icon = appIcon,
                    tint = if (appIcon is IconModel.Loaded) Color.Unspecified else primary,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                )
            }
        }
    }
}

@Composable
private fun IosNotificationPopup(
    model: PopupContentModel.SystemEvent,
    compact: Boolean,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onDismissNotification: () -> Unit,
    onReplyInputExpanded: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings = LocalLunarisBarState.current.settings
    val view = LocalView.current
    val primary = iosPrimaryText()
    val secondary = iosSecondaryText()
    val elevated = iosElevatedContainer()
    val neutral = iosNeutralContainer()
    val openAction = remember(model.actions) {
        model.actions.firstOrNull { it.role == PopupActionRole.OpenApp }
    }
    val markAsReadAction = remember(model.actions) {
        model.actions.firstOrNull { it.role == PopupActionRole.MarkAsRead }
    }
    val otherActions = remember(model.actions) {
        model.actions.filter {
            it.role != PopupActionRole.OpenApp && it.role != PopupActionRole.MarkAsRead
        }
    }
    val otpCode = model.otpCode
    val onCopyOtp = model.onCopyOtp
    var otpCopied by remember(otpCode) { mutableStateOf(false) }

    LaunchedEffect(otpCopied) {
        if (otpCopied) {
            delay(1_400L)
            otpCopied = false
        }
    }

    fun copyOtp() {
        val copy = onCopyOtp ?: return
        if (settings.isHapticsEnabled) {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        }
        if (copy()) {
            otpCopied = true
        }
    }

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
    LaunchedEffect(expanded) {
        if (!expanded && replyExpanded) {
            replyExpanded = false
            replyText = ""
            currentReplyInputExpanded(false)
            keyboardController?.hide()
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

    AnimatedContent(
        targetState = expanded,
        transitionSpec = {
            val fadeSpec =
                if (settings.isReducedMotion) snap<Float>()
                else tween<Float>((180 / settings.animationSpeed).roundToInt().coerceAtLeast(60))
            val sizeSpec =
                if (settings.isReducedMotion) snap<androidx.compose.ui.unit.IntSize>()
                else
                    spring<androidx.compose.ui.unit.IntSize>(
                        dampingRatio = 0.86f,
                        stiffness = 500f * settings.animationSpeed * settings.animationSpeed,
                    )
            (fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)).using(
                SizeTransform(clip = false) { _, _ -> sizeSpec }
            )
        },
        modifier = modifier.widthIn(max = 420.dp).fillMaxWidth(),
        label = "lunarisbar_notification_stage",
    ) { isExpanded ->
        if (!isExpanded) {
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .combinedClickable(
                            onLongClickLabel = openAction?.label,
                            onLongClick =
                                openAction?.let { action ->
                                    {
                                        onDismiss()
                                        action.onClick()
                                    }
                                },
                            hapticFeedbackEnabled = settings.isHapticsEnabled,
                        ) {
                            if (settings.isHapticsEnabled) {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                            }
                            onExpandedChange(true)
                        }
                        .padding(
                            horizontal = if (compact) 12.dp else 14.dp,
                            vertical = if (compact) 10.dp else 11.dp,
                        ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                IosNotificationAvatar(
                    model = model,
                    size = if (compact) 38.dp else 42.dp,
                    modifier = Modifier.lunarisBarMorphTarget(LunarisBarMorphSlot.Leading),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = model.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (model.notificationCount > 1) {
                            Box(
                                modifier =
                                    Modifier.clip(CircleShape)
                                        .background(elevated)
                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text =
                                        if (model.notificationCount > 99) "99+"
                                        else model.notificationCount.toString(),
                                    style =
                                        MaterialTheme.typography.labelSmall.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                    fontWeight = FontWeight.SemiBold,
                                    color = secondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    val preview = model.text.ifBlank { model.appName.orEmpty() }
                    if (preview.isNotBlank()) {
                        Text(
                            text = preview,
                            style = MaterialTheme.typography.bodySmall,
                            color = secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (otpCode != null && onCopyOtp != null) {
                    val otpBg by
                        animateColorAsState(
                            if (otpCopied) IosColors.GreenSoftBg else IosColors.BlueSoftBg,
                            tween(180),
                            label = "stage1_otp_bg",
                        )
                    val otpFg by
                        animateColorAsState(
                            if (otpCopied) IosColors.Green else IosColors.Blue,
                            tween(180),
                            label = "stage1_otp_fg",
                        )
                    Row(
                        modifier =
                            Modifier.height(34.dp)
                                .clip(CircleShape)
                                .background(otpBg)
                                .clickable { copyOtp() }
                                .padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector =
                                if (otpCopied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                            contentDescription =
                                stringResource(
                                    if (otpCopied) R.string.lunaris_bar_otp_copied
                                    else R.string.lunaris_bar_copy_otp
                                ),
                            tint = otpFg,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text =
                                if (otpCopied) stringResource(R.string.lunaris_bar_otp_copied)
                                else otpCode,
                            style =
                                MaterialTheme.typography.labelMedium.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                            fontWeight = FontWeight.SemiBold,
                            color = otpFg,
                            maxLines = 1,
                        )
                    }
                } else {
                    IosCircleButton(
                        icon = Icons.Filled.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.lunaris_bar_expand_notification),
                        containerColor = neutral,
                        contentColor = secondary,
                        size = 34.dp,
                        iconSize = 18.dp,
                        onClick = { onExpandedChange(true) },
                    )
                }
            }
        } else {
            Column(
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(
                            horizontal = if (compact) 14.dp else 18.dp,
                            vertical = if (compact) 14.dp else 16.dp,
                        ),
                verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp),
            ) {
                Row(
                    modifier =
                        Modifier.fillMaxWidth()
                            .clickable(enabled = openAction != null && !replyExpanded) {
                                onDismiss()
                                openAction?.onClick?.invoke()
                            },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IosNotificationAvatar(
                        model = model,
                        size = if (compact) 40.dp else 44.dp,
                        modifier = Modifier.lunarisBarMorphTarget(LunarisBarMorphSlot.Leading),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        val headerSub =
                            remember(model.appName, model.title, model.notificationCount) {
                                buildString {
                                    if (
                                        !model.appName.isNullOrBlank() &&
                                            model.appName != model.title
                                    ) {
                                        append(model.appName)
                                    }
                                    if (model.notificationCount > 1) {
                                        if (isNotEmpty()) append(" · ")
                                        append(model.notificationCount)
                                    }
                                }
                            }
                        if (headerSub.isNotBlank()) {
                            Text(
                                text = headerSub,
                                style = MaterialTheme.typography.labelSmall,
                                color = secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = model.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (openAction != null) {
                            IosCircleButton(
                                icon = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = openAction.label,
                                containerColor = neutral,
                                contentColor = primary,
                                size = 34.dp,
                                iconSize = 16.dp,
                                onClick = {
                                    onDismiss()
                                    openAction.onClick()
                                },
                            )
                        }
                        IosCircleButton(
                            icon = Icons.Filled.KeyboardArrowUp,
                            contentDescription =
                                stringResource(R.string.lunaris_bar_collapse_notification),
                            containerColor = neutral,
                            contentColor = secondary,
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = onDismiss,
                        )
                    }
                }

                if (model.text.isNotBlank()) {
                    val scrollState = rememberScrollState()
                    SelectionContainer {
                        Text(
                            text = model.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = primary.copy(alpha = 0.90f),
                            modifier =
                                Modifier.fillMaxWidth()
                                    .heightIn(max = 150.dp)
                                    .verticalScroll(scrollState, enabled = scrollState.maxValue > 0),
                        )
                    }
                }

                (model.image as? IconModel.Loaded)?.drawable?.let { drawable ->
                    Image(
                        painter = rememberDrawablePainter(drawable),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier =
                            Modifier.fillMaxWidth()
                                .heightIn(max = 140.dp)
                                .clip(RoundedCornerShape(16.dp)),
                    )
                }

                if (otpCode != null && onCopyOtp != null) {
                    val formattedOtp = remember(otpCode) {
                        NotificationOtpExtractor.formatForDisplay(otpCode)
                    }
                    Row(
                        modifier =
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(elevated)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.lunaris_bar_otp_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = secondary,
                                maxLines = 1,
                            )
                            Text(
                                text = formattedOtp,
                                style =
                                    MaterialTheme.typography.titleMedium.copy(
                                        fontFeatureSettings = "tnum",
                                        letterSpacing = 1.4.sp,
                                    ),
                                fontWeight = FontWeight.Bold,
                                color = primary,
                                maxLines = 1,
                            )
                        }
                        IosPillButton(
                            label =
                                stringResource(
                                    if (otpCopied) R.string.lunaris_bar_otp_copied
                                    else R.string.lunaris_bar_copy_otp
                                ),
                            icon =
                                if (otpCopied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                            containerColor =
                                if (otpCopied) IosColors.GreenSoftBg else IosColors.BlueSoftBg,
                            contentColor = if (otpCopied) IosColors.Green else IosColors.Blue,
                            height = 36.dp,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            onClick = { copyOtp() },
                        )
                    }
                }

                if (replyExpanded && reply != null) {
                    val replyLabel = stringResource(R.string.lunaris_bar_reply)
                    val textStyle = MaterialTheme.typography.bodyMedium
                    val canSend = replyText.isNotBlank()
                    Row(
                        modifier =
                            Modifier.fillMaxWidth()
                                .clip(CircleShape)
                                .background(elevated)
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
                            textStyle = textStyle.copy(color = primary),
                            cursorBrush = SolidColor(IosColors.Blue),
                            singleLine = true,
                            decorationBox = { innerTextField ->
                                Box(
                                    modifier =
                                        Modifier.fillMaxWidth()
                                            .heightIn(min = 42.dp)
                                            .padding(
                                                start = 16.dp,
                                                end = 4.dp,
                                                top = 10.dp,
                                                bottom = 10.dp,
                                            ),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (replyText.isEmpty()) {
                                        Text(
                                            text = replyLabel,
                                            modifier = Modifier.clearAndSetSemantics {},
                                            style = textStyle,
                                            color = secondary,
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
                                    onDismiss()
                                }
                            },
                            enabled = canSend,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = stringResource(R.string.lunaris_bar_send_reply),
                                modifier = Modifier.size(18.dp),
                                tint =
                                    if (canSend) IosColors.Blue else secondary.copy(alpha = 0.45f),
                            )
                        }
                    }
                }

                val buttonSpecs =
                    buildList {
                        if (reply != null) {
                            if (replyExpanded) {
                                add(
                                    NotificationButtonSpec(
                                        label = stringResource(android.R.string.cancel),
                                        onClick = {
                                            replyExpanded = false
                                            onReplyInputExpanded(false)
                                            replyText = ""
                                            keyboardController?.hide()
                                        },
                                    )
                                )
                            } else {
                                add(
                                    NotificationButtonSpec(
                                        label = reply.label,
                                        icon = Icons.AutoMirrored.Filled.Reply,
                                        emphasized = true,
                                        onClick = {
                                            replyExpanded = true
                                            onReplyInputExpanded(true)
                                        },
                                    )
                                )
                            }
                        }
                        if (markAsReadAction != null) {
                            add(
                                NotificationButtonSpec(
                                    label = markAsReadAction.label,
                                    icon = Icons.Filled.DoneAll,
                                    onClick = {
                                        markAsReadAction.onClick()
                                        onDismiss()
                                    },
                                )
                            )
                        }
                        val remainingSlots = (3 - size).coerceAtLeast(0)
                        otherActions.take(remainingSlots).forEach { action ->
                            add(
                                NotificationButtonSpec(
                                    label = action.label,
                                    onClick = {
                                        action.onClick()
                                        onDismiss()
                                    },
                                )
                            )
                        }
                        if (isEmpty() && otpCode == null) {
                            if (openAction != null) {
                                add(
                                    NotificationButtonSpec(
                                        label = openAction.label,
                                        emphasized = true,
                                        onClick = {
                                            onDismiss()
                                            openAction.onClick()
                                        },
                                    )
                                )
                            }
                            add(
                                NotificationButtonSpec(
                                    label = stringResource(R.string.lunaris_bar_dismiss),
                                    onClick = onDismissNotification,
                                )
                            )
                        }
                    }

                if (buttonSpecs.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        buttonSpecs.forEach { button ->
                            IosPillButton(
                                label = button.label,
                                icon = button.icon,
                                containerColor =
                                    if (button.emphasized) IosColors.BlueSoftBg else neutral,
                                contentColor =
                                    if (button.emphasized) IosColors.Blue else primary,
                                height = if (compact) 38.dp else 42.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f),
                                onClick = button.onClick,
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class NotificationButtonSpec(
    val label: String,
    val icon: ImageVector? = null,
    val emphasized: Boolean = false,
    val onClick: () -> Unit,
)

internal val SystemEventKind.glyph: ImageVector
    get() =
        when (this) {
            SystemEventKind.Charging -> Icons.Default.BatteryChargingFull
            SystemEventKind.Unlock -> Icons.Default.LockOpen
            SystemEventKind.Bluetooth -> Icons.Default.Bluetooth
            SystemEventKind.Hotspot -> Icons.Default.WifiTethering
            SystemEventKind.Vpn -> Icons.Default.VpnLock
            SystemEventKind.Ringer -> Icons.Default.VolumeUp
            SystemEventKind.Dnd -> Icons.Default.Bedtime
            SystemEventKind.Call -> Icons.Default.Call
            SystemEventKind.Notification,
            SystemEventKind.Ongoing -> Icons.Default.Notifications
            SystemEventKind.Timer -> Icons.Default.Timer
            SystemEventKind.Recording -> Icons.Default.Mic
            SystemEventKind.NowPlaying -> Icons.Default.MusicNote
            SystemEventKind.RecentApps -> Icons.Default.Apps
        }
