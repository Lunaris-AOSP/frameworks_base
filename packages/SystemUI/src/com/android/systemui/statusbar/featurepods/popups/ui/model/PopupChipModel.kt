/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.featurepods.popups.ui.model

import android.graphics.drawable.Drawable
import com.android.internal.util.lunaris.LunarisBarSettings
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.haptics.slider.compose.ui.SliderHapticsViewModel
import com.android.systemui.islandevents.model.LiveActivityInfo
import com.android.systemui.media.controls.shared.MediaSeekBarStyle
import com.android.systemui.statusbar.featurepods.alarm.shared.model.AlarmPopupModel
import com.android.systemui.statusbar.featurepods.flashlight.shared.model.FlashlightPopupModel
import com.android.systemui.statusbar.featurepods.info.shared.model.InfoModel
import com.android.systemui.statusbar.featurepods.livescore.shared.model.LiveScoreChipModel
import com.android.systemui.statusbar.featurepods.media.shared.model.MediaControlChipModel
import com.android.systemui.statusbar.featurepods.screenrecord.shared.model.ScreenRecordPopupModel
import com.android.systemui.statusbar.featurepods.stopwatch.shared.model.StopwatchPopupModel

/**
 * Ids used to track different types of popup chips. Will be used to ensure only one chip is
 * displaying its popup at a time.
 */
sealed class PopupChipId(val value: String) {
    data class Utility(val cardId: String) : PopupChipId("Utility:$cardId")

    data class SystemEvent(val eventId: String) : PopupChipId("SystemEvent:$eventId")

    data class Info(val infoId: String) : PopupChipId("Info:$infoId")

    data object MediaControl : PopupChipId("MediaControl")

    data object ScreenRecord : PopupChipId("ScreenRecord")

    data object LiveScore : PopupChipId("LiveScore")

    data object Flashlight : PopupChipId("Flashlight")

    data object Stopwatch : PopupChipId("Stopwatch")

    data object Alarm : PopupChipId("Alarm")

    data object AvControlsIndicator : PopupChipId("AvControlsIndicator")

    data object ShareScreenPrivacyIndicator : PopupChipId("ShareScreenPrivacyIndicator")
}

/** Model for an optionally clickable icon that is displayed on the chip. */
data class ChipIcon(val icon: Icon, val onClick: (() -> Unit)? = null, val tint: Boolean = true)

/** Defines the behavior of the chip when hovered over. */
sealed interface HoverBehavior {
    /** No specific hover behavior. The default icon will be shown. */
    data object None : HoverBehavior

    /** Shows a list of buttons on hover with the given [icons] */
    data class Buttons(val icons: List<ChipIcon>) : HoverBehavior
}

enum class BluetoothBatteryComponent {
    LeftEarbud,
    RightEarbud,
    Case,
}

data class BluetoothBatteryModel(
    val label: String,
    val level: Int,
    val component: BluetoothBatteryComponent,
    val isCharging: Boolean = false,
)

data class ChargingDetailModel(val label: String, val value: String, val unit: String)

data class RecentAppModel(
    val label: String,
    val icon: Drawable?,
    val onOpen: () -> Unit,
    val onClose: () -> Unit,
)

data class NotificationReplyModel(
    val label: String,
    val isAvailable: () -> Boolean = { true },
    val submit: (String) -> Boolean,
)

/** Rich popup contents associated with a status bar chip. */
sealed interface PopupContentModel {
    data class Utility(val card: LunarisBarSettings.Card) : PopupContentModel

    data class Info(
        val model: InfoModel,
        val onOpen: (() -> Unit)? = null,
        val onDismissAlert: (() -> Unit)? = null,
    ) : PopupContentModel

    data class SystemEvent(
        val kind: SystemEventKind,
        val title: String,
        val text: String,
        val actions:
            List<com.android.systemui.statusbar.featurepods.popups.shared.model.PopupActionModel>,
        val progress: Float? = null,
        val callStartTimeMs: Long? = null,
        val timerEndTimeMs: Long? = null,
        val timerEndElapsedRealtimeMs: Long? = null,
        val timerRemainingMs: Long? = null,
        val timerOriginalDurationMs: Long? = null,
        val timerPaused: Boolean = false,
        val indeterminate: Boolean = false,
        val isUpload: Boolean = false,
        val hasTransferIcon: Boolean = false,
        val icon: Icon? = null,
        val appName: String? = null,
        val prominentText: String? = null,
        val pulse: Boolean = false,
        val image: Icon? = null,
        val bluetoothBatteries: List<BluetoothBatteryModel> = emptyList(),
        val chargingDetails: List<ChargingDetailModel> = emptyList(),
        val appIcon: Icon? = null,
        val reply: NotificationReplyModel? = null,
        val recordingStartTimeMs: Long? = null,
        val recordingPausedDurationMs: Long = 0L,
        val recordingPausedAtMs: Long? = null,
        val live: LiveActivityInfo? = null,
        val ringerMode: Int? = null,
        val isFingerprintUnlock: Boolean = false,
        val callPhoneNumber: String? = null,
        val callContactUri: String? = null,
        val callHasRealPhoto: Boolean = false,
        val callHasCallerImage: Boolean = false,
        val callRecordingActive: Boolean = false,
        val callAudioRoute: Int? = null,
        val callAudioMuted: Boolean? = null,
        val isConnectAnimation: Boolean = false,
        val recentApps: List<RecentAppModel> = emptyList(),
        val notificationCount: Int = 1,
        val otpCode: String? = null,
        val onCopyOtp: (() -> Boolean)? = null,
    ) : PopupContentModel

    data object None : PopupContentModel

    data class Media(
        val model: MediaControlChipModel,
        val seekBarStyle: MediaSeekBarStyle = MediaSeekBarStyle.DEFAULT,
        val useRedesignedMedia: Boolean = true,
    ) : PopupContentModel

    data class ScreenRecord(val model: ScreenRecordPopupModel) : PopupContentModel

    data class LiveScore(val model: LiveScoreChipModel) : PopupContentModel

    data class Flashlight(
        val model: FlashlightPopupModel,
        val hapticsViewModelFactory: SliderHapticsViewModel.Factory,
    ) : PopupContentModel

    data class Stopwatch(val model: StopwatchPopupModel) : PopupContentModel

    data class Alarm(val model: AlarmPopupModel) : PopupContentModel
}

internal val PopupContentModel.isNotificationPopup: Boolean
    get() = this is PopupContentModel.SystemEvent && kind == SystemEventKind.Notification

internal val PopupContentModel.isWeatherAlertPopup: Boolean
    get() = this is PopupContentModel.Info && model is InfoModel.WeatherAlert

internal val PopupContentModel.isConnectPopup: Boolean
    get() = this is PopupContentModel.SystemEvent && isConnectAnimation

internal val PopupContentModel.isRecentAppsPopup: Boolean
    get() = this is PopupContentModel.SystemEvent && kind == SystemEventKind.RecentApps

internal val PopupContentModel.isAmbientPopup: Boolean
    get() = isRecentAppsPopup || (this is PopupContentModel.Info && model.isAmbient)

internal val PopupChipModel.Shown.dismissalKey: Any?
    get() =
        when (val content = popupContent) {
            PopupContentModel.None -> null
            is PopupContentModel.Utility ->
                content.card.takeUnless { it.id == LUNARIS_BAR_HOME_CARD_ID }
            is PopupContentModel.Info ->
                when (val info = content.model) {
                    is InfoModel.Weather -> info.condition
                    is InfoModel.Calendar -> info
                    is InfoModel.WeatherAlert,
                    is InfoModel.Steps -> info.id
                }
            is PopupContentModel.Media ->
                listOf(
                    content.model.packageName,
                    content.model.sourceUserId,
                    content.model.songName?.toString(),
                    content.model.artistName?.toString(),
                )
            is PopupContentModel.Alarm -> content.model.triggerTimeMs
            is PopupContentModel.LiveScore -> content.model.key
            is PopupContentModel.ScreenRecord,
            is PopupContentModel.Flashlight,
            is PopupContentModel.Stopwatch -> chipId
            is PopupContentModel.SystemEvent ->
                when (content.kind) {
                    SystemEventKind.Notification,
                    SystemEventKind.Unlock -> autoPopupRequest
                    SystemEventKind.Bluetooth -> content.title
                    SystemEventKind.NowPlaying -> content.title to content.text
                    SystemEventKind.Ringer -> content.ringerMode
                    SystemEventKind.Timer -> content.timerOriginalDurationMs
                    SystemEventKind.Ongoing -> chipId to content.live?.content?.stage
                    SystemEventKind.Charging,
                    SystemEventKind.Hotspot,
                    SystemEventKind.Vpn,
                    SystemEventKind.Dnd,
                    SystemEventKind.Call,
                    SystemEventKind.Recording,
                    SystemEventKind.RecentApps -> chipId
                }
        }

internal val PopupChipModel.Shown.isUrgent: Boolean
    get() = requiresFullIsland && !popupContent.isNotificationPopup

internal val PopupChipModel.Shown.canSwipeDismissExpanded: Boolean
    get() {
        if (isUrgent || dismissalKey == null) return false
        return when (val content = popupContent) {
            is PopupContentModel.Flashlight,
            is PopupContentModel.ScreenRecord,
            PopupContentModel.None -> false
            is PopupContentModel.SystemEvent ->
                when (content.kind) {
                    SystemEventKind.Recording,
                    SystemEventKind.Call,
                    SystemEventKind.Unlock,
                    SystemEventKind.Notification -> false
                    else -> true
                }
            else -> true
        }
    }

internal const val LUNARIS_BAR_HOME_CARD_ID = "lunarisbar_home"

internal fun PopupChipModel.Shown.withoutCalendarEntries(): PopupChipModel.Shown {
    val info = popupContent as? PopupContentModel.Info ?: return this
    val calendar = info.model as? InfoModel.Calendar ?: return this
    return copy(popupContent = info.copy(model = calendar.copy(entries = emptyList())))
}

/** Model for individual status bar popup chips. */
sealed class PopupChipModel {
    abstract val logName: String
    abstract val chipId: PopupChipId

    data class Hidden(override val chipId: PopupChipId, val shouldAnimate: Boolean = true) :
        PopupChipModel() {
        override val logName = "Hidden(id=$chipId, anim=$shouldAnimate)"
    }

    data class Shown(
        override val chipId: PopupChipId,
        /** Icons shown on the chip when no specific hover behavior. */
        val icons: List<ChipIcon>,
        val chipText: String?,
        /** Determines the colors used for the chip. Defaults to system themed colors. */
        val colors: ColorsModel = ColorsModel.SystemTheme,
        val isPopupShown: Boolean = false,
        val isPopupStacked: Boolean = false,
        val showPopup: () -> Unit = {},
        val showStackedPopup: () -> Unit = {},
        val hidePopup: () -> Unit = {},
        val dismiss: () -> Unit = {},
        val hoverBehavior: HoverBehavior = HoverBehavior.None,
        val contentDescription: String? = null,
        val popupContent: PopupContentModel = PopupContentModel.None,
        /** Wall-clock start of an active call; null for ringing calls and other chips. */
        val callStartTimeMs: Long? = null,
        /** A new event revision requests one automatic expansion once the device is unlocked. */
        val autoPopupRequest: Long? = null,
        val autoPopupDurationMs: Long = 0L,
        val onAutoPopupShown: () -> Unit = {},
        val onPopupShown: () -> Unit = {},
        val onPopupHidden: () -> Unit = {},
        val sourcePackageName: String? = null,
        val sourceUserId: Int? = null,
        val sourceNotificationKey: String? = null,
        val sourceNotificationGroupKey: String? = null,
        val dismissNotification: (() -> Unit)? = null,
        val notificationCount: Int? = null,
        val onNotificationPopupReplyChanged: (Boolean) -> Unit = {},
        val onNotificationPopupTouchChanged: (Boolean) -> Unit = {},
        val onNotificationPopupExpandedChanged: (Boolean) -> Unit = {},
        val requiresFullIsland: Boolean = false,
    ) : PopupChipModel() {
        override val logName = "Shown(id=$chipId, toggled=$isPopupShown)"
    }
}
