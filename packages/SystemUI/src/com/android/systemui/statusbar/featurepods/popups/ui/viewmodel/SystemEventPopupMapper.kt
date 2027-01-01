package com.android.systemui.statusbar.featurepods.popups.ui.viewmodel

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.hardware.biometrics.BiometricSourceType
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.UserHandle
import android.provider.ContactsContract
import android.provider.Telephony
import android.service.notification.StatusBarNotification
import android.util.LruCache
import com.android.settingslib.fuelgauge.BatteryStatus
import com.android.systemui.ActivityIntentHelper
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.islandevents.model.IslandEvent
import com.android.systemui.islandevents.model.LiveActivityInfo
import com.android.systemui.islandevents.shared.CallNotificationInfo
import com.android.systemui.islandevents.shared.LiveActivityType
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.statusbar.NotificationLockscreenUserManager
import com.android.systemui.statusbar.featurepods.popups.shared.NotificationOtpExtractor
import com.android.systemui.statusbar.featurepods.popups.shared.model.PopupActionModel
import com.android.systemui.statusbar.featurepods.popups.shared.model.PopupActionRole
import com.android.systemui.statusbar.featurepods.popups.shared.toActivityLaunchAction
import com.android.systemui.statusbar.featurepods.popups.shared.toSendAction
import com.android.systemui.statusbar.featurepods.popups.ui.model.BluetoothBatteryComponent
import com.android.systemui.statusbar.featurepods.popups.ui.model.BluetoothBatteryModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.ChargingDetailModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.ChipIcon
import com.android.systemui.statusbar.featurepods.popups.ui.model.ColorsModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipId
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupContentModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.NotificationReplyModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.RecentAppModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.SystemEventKind
import com.android.systemui.statusbar.featurepods.popups.ui.model.labelRes
import com.android.systemui.statusbar.policy.KeyguardStateController
import javax.inject.Inject

/** Presentation adapter owned by featurepods; shares no AxDynamicBar rendering code. */
class SystemEventPopupMapper
@Inject
constructor(
    @Application private val context: Context,
    private val activityStarter: ActivityStarter,
    private val activityIntentHelper: ActivityIntentHelper,
    private val lockscreenUserManager: NotificationLockscreenUserManager,
    private val keyguardStateController: KeyguardStateController,
) {
    private val iconEntryNameCache = LruCache<Triple<String, Int, Int>, String>(32)

    private fun loadAppIcon(sbn: StatusBarNotification): Icon.Loaded? =
        try {
            val appContext =
                if (sbn.user == UserHandle.ALL) context
                else context.createContextAsUser(sbn.user, 0)
            val packageManager = appContext.packageManager
            val appInfo =
                packageManager.getApplicationInfo(
                    sbn.packageName,
                    PackageManager.GET_SHARED_LIBRARY_FILES,
                )
            Icon.Loaded(
                packageManager.getApplicationIcon(appInfo),
                ContentDescription.Loaded(packageManager.getApplicationLabel(appInfo).toString()),
            )
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

    private fun notificationReply(event: IslandEvent.Notification): NotificationReplyModel? {
        fun canReply(): Boolean =
            !keyguardStateController.isShowing &&
                !lockscreenUserManager.isLockscreenPublicMode(event.sbn.userId) &&
                (event.sbn.userId == UserHandle.USER_ALL ||
                    lockscreenUserManager.isCurrentProfile(event.sbn.userId))
        val replyAction = event.replyAction ?: return null
        val remoteInputs = replyAction.action.remoteInputs ?: return null
        val remoteInput = remoteInputs.firstOrNull { it.allowFreeFormInput } ?: return null
        val pendingIntent = replyAction.action.actionIntent ?: return null
        return NotificationReplyModel(replyAction.label.toString(), isAvailable = ::canReply) { text ->
            if (text.isBlank() || !canReply()) {
                return@NotificationReplyModel false
            }
            val fillInIntent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            RemoteInput.addResultsToIntent(
                remoteInputs,
                fillInIntent,
                Bundle().apply { putCharSequence(remoteInput.resultKey, text) },
            )
            RemoteInput.setResultsSource(fillInIntent, RemoteInput.SOURCE_FREE_FORM_INPUT)
            try {
                pendingIntent.send(context, 0, fillInIntent)
                true
            } catch (_: PendingIntent.CanceledException) {
                false
            } catch (_: SecurityException) {
                false
            }
        }
    }

    fun toChargingDetails(intent: Intent): List<ChargingDetailModel> {
        val status = BatteryStatus(intent)
        if (!status.isPluggedIn) return emptyList()

        val divider =
            context.resources.getInteger(R.integer.config_currentInfoDivider).coerceAtLeast(1)
        val locale = context.resources.configuration.locales[0]
        val voltage = intent.getIntExtra(BatteryManager.EXTRA_MAX_CHARGING_VOLTAGE, -1)
        return buildList {
            val currentMa = status.maxChargingCurrent / divider
            if (currentMa > 0f) {
                val useAmps = currentMa >= 1000f
                add(
                    ChargingDetailModel(
                        label = context.getString(R.string.dynamic_island_charging_current),
                        value =
                            String.format(
                                locale,
                                if (useAmps) "%.1f" else "%.0f",
                                if (useAmps) currentMa / 1000f else currentMa,
                            ),
                        unit = if (useAmps) "A" else "mA",
                    )
                )
            }
            if (status.maxChargingWattage > 0f && voltage > 0) {
                add(
                    ChargingDetailModel(
                        label = context.getString(R.string.dynamic_island_charging_power),
                        value =
                            String.format(
                                locale,
                                "%.1f",
                                status.maxChargingWattage / divider / 1000f,
                            ),
                        unit = "W",
                    )
                )
            }
            if (voltage > 0) {
                add(
                    ChargingDetailModel(
                        label = context.getString(R.string.dynamic_island_charging_voltage),
                        value = String.format(locale, "%.1f", status.maxChargingVoltage / 1000000f),
                        unit = "V",
                    )
                )
            }
            if (status.temperature > 0f) {
                add(
                    ChargingDetailModel(
                        label = context.getString(R.string.dynamic_island_charging_temperature),
                        value = String.format(locale, "%.1f", status.temperature / 10f),
                        unit = "°C",
                    )
                )
            }
        }
    }

    fun toChip(
        event: IslandEvent,
        disconnect: (String) -> Unit,
        setRinger: (Int) -> Unit,
        turnOffDnd: () -> Unit,
        switchToApp: (Int) -> Unit,
        closeApp: (Int) -> Unit,
        stopTimer: () -> Unit = {},
        notificationCount: Int = 1,
        chargingDetails: List<ChargingDetailModel> = emptyList(),
    ): PopupChipModel.Shown? {
        val live = (event as? IslandEvent.PromotedOngoing)?.live
        val ongoing =
            (event as? IslandEvent.PromotedOngoing)?.let {
                ongoingActivityContent(
                    shortText = it.shortText,
                    title = it.title,
                    text = it.text,
                    appName = it.appName,
                    progress = it.progress.takeIf { progress -> progress >= 0f },
                    indeterminate = it.isIndeterminate,
                )
            }
        val kind =
            when (event) {
                is IslandEvent.Charging -> SystemEventKind.Charging
                is IslandEvent.BiometricUnlock -> SystemEventKind.Unlock
                is IslandEvent.Bluetooth -> SystemEventKind.Bluetooth
                is IslandEvent.Hotspot -> SystemEventKind.Hotspot
                is IslandEvent.Vpn -> SystemEventKind.Vpn
                is IslandEvent.RingerMode -> SystemEventKind.Ringer
                is IslandEvent.DoNotDisturb -> SystemEventKind.Dnd
                is IslandEvent.Call -> SystemEventKind.Call
                is IslandEvent.Notification -> SystemEventKind.Notification
                is IslandEvent.PromotedOngoing -> SystemEventKind.Ongoing
                is IslandEvent.Timer -> SystemEventKind.Timer
                is IslandEvent.AudioRecording -> SystemEventKind.Recording
                is IslandEvent.NowPlaying -> SystemEventKind.NowPlaying
                is IslandEvent.AppSwitch -> SystemEventKind.RecentApps
                else -> return null
            }
        var prominentText: String? = null
        var bluetoothBatteries = emptyList<BluetoothBatteryModel>()
        var appName: String? = null
        var pulse = false
        var image: Icon? = null
        var appIcon: Icon? = null
        var icon: Drawable? = null
        var chipDrawable: Drawable? = null
        var iconRes = android.R.drawable.ic_dialog_info
        var progress: Float? = null
        var timerEndTimeMs: Long? = null
        var timerPaused = false
        var indeterminate = false
        var transferInfo: OngoingTransferInfo? = null
        var callPhoneNumber: String? = null
        var callContactUri: String? = null
        var callHasRealPhoto = false
        var callHasCallerImage = false
        var callRecordingActive = false
        var callAudioRoute: Int? = null
        var callAudioMuted: Boolean? = null
        var otpCode: String? = null
        var onCopyOtp: (() -> Boolean)? = null
        val isFingerprintUnlock =
            event is IslandEvent.BiometricUnlock &&
                event.sourceType == BiometricSourceType.FINGERPRINT.ordinal
        val actions = mutableListOf<PopupActionModel>()
        fun send(intent: PendingIntent?, authenticationRequired: Boolean = false): (() -> Unit)? =
            intent.toSendAction(context, activityStarter, authenticationRequired)

        fun notificationActions(
            items: List<IslandEvent.NotificationAction>,
            skipCopyOtpActions: Boolean = false,
        ) {
            items.forEach { item ->
                val labelText = item.label.toString()
                if (skipCopyOtpActions && NotificationOtpExtractor.isCopyOtpActionLabel(labelText)) {
                    return@forEach
                }
                send(item.action.actionIntent, item.action.isAuthenticationRequired)?.let {
                    val lower = labelText.trim().lowercase()
                    val isMarkAsRead =
                        item.action.semanticAction == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ ||
                            lower == "mark as read" ||
                            lower == "mark read" ||
                            lower == "read" ||
                            lower.contains("mark as read")
                    val role =
                        when {
                            item.recordingControl == IslandEvent.RecordingControl.PAUSE ->
                                PopupActionRole.PauseRecording
                            item.recordingControl == IslandEvent.RecordingControl.RESUME ->
                                PopupActionRole.ResumeRecording
                            item.recordingControl == IslandEvent.RecordingControl.STOP ->
                                PopupActionRole.StopRecording
                            item.timerControl == IslandEvent.TimerControl.PAUSE ->
                                PopupActionRole.PauseTimer
                            item.timerControl == IslandEvent.TimerControl.RESUME ->
                                PopupActionRole.ResumeTimer
                            item.timerControl == IslandEvent.TimerControl.ADD_MINUTE ->
                                PopupActionRole.AddMinuteTimer
                            item.timerControl == IslandEvent.TimerControl.STOP ->
                                PopupActionRole.StopTimer
                            isMarkAsRead -> PopupActionRole.MarkAsRead
                            else -> PopupActionRole.Default
                        }
                    actions += PopupActionModel(labelText, it, role = role)
                }
            }
        }
        fun open(intent: PendingIntent?) {
            intent
                .toActivityLaunchAction(
                    activityStarter,
                    activityIntentHelper,
                    lockscreenUserManager,
                    keyguardStateController,
                )
                ?.let {
                    actions +=
                        PopupActionModel(
                            context.getString(R.string.dynamic_island_event_open),
                            it,
                            role = PopupActionRole.OpenApp,
                        )
                }
        }
        fun settings(action: String) {
            actions +=
                PopupActionModel(
                    context.getString(R.string.lunaris_bar_settings),
                    {
                        activityStarter.postStartActivityDismissingKeyguard(
                            Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            0,
                        )
                    },
                    role = PopupActionRole.OpenApp,
                )
        }
        val (title, text) =
            when (event) {
                is IslandEvent.Charging -> {
                    iconRes = R.drawable.dynamic_island_charging
                    prominentText = "${event.level}%"
                    settings(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS)
                    pulse = event.isCharging
                    progress = event.level / 100f
                    context.getString(
                        if (event.isWireless) R.string.dynamic_island_event_wireless_charging
                        else R.string.dynamic_island_event_charging
                    ) to
                        listOfNotNull(
                                event.timeRemaining,
                                context
                                    .getString(R.string.dynamic_island_event_battery_saver)
                                    .takeIf { event.isPowerSave },
                            )
                            .joinToString(" · ")
                }
                is IslandEvent.BiometricUnlock -> {
                    iconRes =
                        if (isFingerprintUnlock) R.drawable.dynamic_island_fingerprint
                        else R.drawable.dynamic_island_unlock
                    context.getString(R.string.dynamic_island_event_unlocked) to event.sourceName
                }
                is IslandEvent.Bluetooth -> {
                    prominentText = "${event.batteryLevel}%".takeIf { event.batteryLevel >= 0 }
                    progress = event.batteryLevel.takeIf { it >= 0 }?.div(100f)
                    settings(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
                    icon = event.deviceIcon
                    image = event.deviceImage?.let { Icon.Loaded(it, null) }
                    bluetoothBatteries =
                        listOfNotNull(
                            event.leftBatteryLevel
                                ?.takeIf { it in 0..100 }
                                ?.let {
                                    BluetoothBatteryModel(
                                        label =
                                            context.getString(
                                                R.string.dynamic_island_bluetooth_left_earbud
                                            ),
                                        level = it,
                                        component = BluetoothBatteryComponent.LeftEarbud,
                                        isCharging = event.leftCharging,
                                    )
                                },
                            event.rightBatteryLevel
                                ?.takeIf { it in 0..100 }
                                ?.let {
                                    BluetoothBatteryModel(
                                        label =
                                            context.getString(
                                                R.string.dynamic_island_bluetooth_right_earbud
                                            ),
                                        level = it,
                                        component = BluetoothBatteryComponent.RightEarbud,
                                        isCharging = event.rightCharging,
                                    )
                                },
                            event.caseBatteryLevel
                                ?.takeIf { it in 0..100 }
                                ?.let {
                                    BluetoothBatteryModel(
                                        label =
                                            context.getString(
                                                R.string.dynamic_island_bluetooth_case
                                            ),
                                        level = it,
                                        component = BluetoothBatteryComponent.Case,
                                        isCharging = event.caseCharging,
                                    )
                                },
                        )
                    iconRes = R.drawable.dynamic_island_headphones
                    if (event.address.isNotEmpty())
                        actions +=
                            PopupActionModel(
                                context.getString(R.string.dynamic_island_event_disconnect),
                                { disconnect(event.address) },
                            )
                    event.deviceName to
                        event.deviceTypeLabel.ifBlank {
                            context.getString(R.string.dynamic_island_event_connected)
                        }
                }
                is IslandEvent.Hotspot -> {
                    settings(android.provider.Settings.ACTION_TETHER_SETTINGS)
                    iconRes = R.drawable.dynamic_island_hotspot
                    context.getString(R.string.dynamic_island_event_hotspot) to
                        context.getString(
                            R.string.dynamic_island_event_connected_devices,
                            event.numDevices,
                        )
                }
                is IslandEvent.Vpn -> {
                    settings(android.provider.Settings.ACTION_VPN_SETTINGS)
                    context.getString(R.string.dynamic_island_event_vpn) to
                        context.getString(
                            if (event.isValidated) R.string.dynamic_island_event_connected
                            else R.string.dynamic_island_event_connecting
                        )
                }
                is IslandEvent.RingerMode -> {
                    listOf(
                            R.string.dynamic_island_event_ring to AudioManager.RINGER_MODE_NORMAL,
                            R.string.dynamic_island_event_vibrate to
                                AudioManager.RINGER_MODE_VIBRATE,
                            R.string.dynamic_island_event_silent to AudioManager.RINGER_MODE_SILENT,
                        )
                        .forEach { (label, mode) ->
                            actions +=
                                PopupActionModel(
                                    context.getString(label),
                                    { setRinger(mode) },
                                    emphasized = mode == event.mode,
                                )
                        }
                    iconRes =
                        when (event.mode) {
                            AudioManager.RINGER_MODE_VIBRATE -> R.drawable.dynamic_island_vibrate
                            AudioManager.RINGER_MODE_SILENT -> R.drawable.dynamic_island_silent
                            else -> R.drawable.dynamic_island_ringer
                        }
                    context.getString(
                        when (event.mode) {
                            AudioManager.RINGER_MODE_VIBRATE ->
                                R.string.dynamic_island_event_vibrate
                            AudioManager.RINGER_MODE_SILENT -> R.string.dynamic_island_event_silent
                            else -> R.string.dynamic_island_event_ring
                        }
                    ) to ""
                }
                is IslandEvent.DoNotDisturb -> {
                    iconRes = R.drawable.dynamic_island_dnd
                    actions +=
                        PopupActionModel(
                            context.getString(R.string.lunaris_bar_dnd_turn_off),
                            turnOffDnd,
                        )
                    context.getString(R.string.quick_settings_dnd_label) to
                        context.getString(R.string.lunaris_bar_on)
                }
                is IslandEvent.Call -> {
                    val extras = event.sbn.notification.extras
                    val loadedAppIcon = loadAppIcon(event.sbn)
                    appIcon =
                        loadedAppIcon
                            ?: event.appIcon?.let {
                                Icon.Loaded(it, ContentDescription.Loaded(event.sbn.packageName))
                            }
                    appName =
                        (loadedAppIcon?.contentDescription as? ContentDescription.Loaded)
                            ?.description
                    icon = event.callerPhoto ?: event.appIcon
                    callHasCallerImage = event.callerPhoto != null
                    iconRes = android.R.drawable.sym_action_call
                    prominentText =
                        context.getString(
                            when {
                                event.callType == "Phone:incoming" ->
                                    R.string.dynamic_island_incoming_call
                                event.callStartTimeMs > 0L ->
                                    R.string.ongoing_call_content_description
                                else -> R.string.dynamic_island_event_call
                            }
                        )
                    val people = buildList {
                        runCatching {
                            extras
                                ?.getParcelableArrayList(
                                    Notification.EXTRA_PEOPLE_LIST,
                                    Person::class.java,
                                )
                                ?.let(::addAll)
                        }
                        runCatching {
                            extras
                                ?.getParcelable(Notification.EXTRA_CALL_PERSON, Person::class.java)
                                ?.let(::add)
                        }
                    }
                    callContactUri =
                        extras?.getString(EXTRA_CALL_CONTACT_URI)?.takeIf { it.isNotBlank() }
                            ?: people
                                .firstNotNullOfOrNull { person ->
                                    person.uri?.takeIf { it.startsWith("content:") }
                                }
                    callPhoneNumber =
                        extras?.getString(EXTRA_CALL_NUMBER)?.takeIf { it.isNotBlank() }
                            ?: people
                                .firstNotNullOfOrNull { person ->
                                    person.uri
                                        ?.takeIf { it.startsWith("tel:", ignoreCase = true) }
                                        ?.let { Uri.parse(it).schemeSpecificPart }
                                        ?.takeIf { it.isNotBlank() }
                                }
                            ?: extractDialablePhoneNumber(event.number)
                            ?: extractDialablePhoneNumber(event.callerName)
                    callHasRealPhoto = extras?.getBoolean(EXTRA_CALL_HAS_REAL_PHOTO, false) == true
                    callRecordingActive =
                        extras?.getBoolean(EXTRA_CALL_RECORDING_ACTIVE, false) == true
                    callAudioRoute =
                        if (extras?.containsKey(EXTRA_CALL_AUDIO_ROUTE) == true)
                            extras.getInt(EXTRA_CALL_AUDIO_ROUTE)
                        else null
                    callAudioMuted =
                        if (extras?.containsKey(EXTRA_CALL_AUDIO_MUTED) == true)
                            extras.getBoolean(EXTRA_CALL_AUDIO_MUTED)
                        else null

                    val callInfo = CallNotificationInfo.from(event.sbn)
                    val answerIntent = callInfo?.answerIntent
                    val declineIntent = callInfo?.declineIntent
                    val hangUpIntent = callInfo?.hangUpIntent
                    event.actions.forEach { item ->
                        val intent = item.action.actionIntent
                        send(intent, item.action.isAuthenticationRequired)?.let { onClick ->
                            val label = item.label.toString().trim()
                            fun matches(vararg labels: String) =
                                labels.any { label.equals(it, ignoreCase = true) }

                            val role =
                                when {
                                    intent == answerIntent -> PopupActionRole.AnswerCall
                                    intent == declineIntent || intent == hangUpIntent ->
                                        PopupActionRole.EndCall
                                    matches(
                                        context.getString(R.string.lunaris_bar_answer),
                                        "answer",
                                        "accept",
                                    ) -> PopupActionRole.AnswerCall
                                    matches(
                                        context.getString(R.string.lunaris_bar_end_call),
                                        context.getString(
                                            com.android.internal.R.string
                                                .call_notification_decline_action
                                        ),
                                        context.getString(
                                            com.android.internal.R.string
                                                .call_notification_hang_up_action
                                        ),
                                        "decline",
                                        "reject",
                                        "hang up",
                                        "end call",
                                        "end",
                                    ) -> PopupActionRole.EndCall
                                    label.contains("speaker", ignoreCase = true) ->
                                        PopupActionRole.CallSpeaker
                                    label.contains("mute", ignoreCase = true) ->
                                        PopupActionRole.CallMute
                                    label.contains("record", ignoreCase = true) ->
                                        PopupActionRole.CallRecord
                                    else -> PopupActionRole.Default
                                }
                            actions +=
                                PopupActionModel(
                                    item.label.toString(),
                                    onClick,
                                    emphasized =
                                        role == PopupActionRole.CallRecord && callRecordingActive,
                                    role = role,
                                )
                        }
                    }
                    val dialerSpeakerIntent =
                        runCatching {
                            extras?.getParcelable(
                                EXTRA_CALL_SPEAKER_INTENT,
                                PendingIntent::class.java,
                            )
                        }
                            .getOrNull()
                    if (dialerSpeakerIntent != null) {
                        send(dialerSpeakerIntent)?.let { onClick ->
                            actions.removeAll { it.role == PopupActionRole.CallSpeaker }
                            actions +=
                                PopupActionModel(
                                    context.getString(R.string.lunaris_bar_speaker),
                                    onClick,
                                    role = PopupActionRole.CallSpeaker,
                                )
                        }
                    }
                    val dialerRecordIntent =
                        runCatching {
                            extras?.getParcelable(
                                EXTRA_CALL_RECORD_INTENT,
                                PendingIntent::class.java,
                            )
                        }
                            .getOrNull()
                    if (dialerRecordIntent != null) {
                        send(dialerRecordIntent)?.let { onClick ->
                            actions.removeAll { it.role == PopupActionRole.CallRecord }
                            actions +=
                                PopupActionModel(
                                    context.getString(
                                        if (callRecordingActive) R.string.lunaris_bar_stop_recording
                                        else R.string.lunaris_bar_record_call
                                    ),
                                    onClick,
                                    emphasized = callRecordingActive,
                                    role = PopupActionRole.CallRecord,
                                )
                        }
                    }
                    if (event.callType != "Phone:incoming") {
                        val numberSnapshot = callPhoneNumber
                        val contactUriSnapshot = callContactUri
                        val callerNameSnapshot = event.callerName
                        actions +=
                            PopupActionModel(
                                context.getString(R.string.lunaris_bar_message),
                                {
                                    launchCallMessage(
                                        numberSnapshot,
                                        contactUriSnapshot,
                                        callerNameSnapshot,
                                    )
                                },
                                role = PopupActionRole.CallMessage,
                            )
                    }
                    listOf(
                            Triple(
                                answerIntent,
                                PopupActionRole.AnswerCall,
                                R.string.lunaris_bar_answer,
                            ),
                            Triple(
                                declineIntent ?: hangUpIntent,
                                PopupActionRole.EndCall,
                                R.string.lunaris_bar_end_call,
                            ),
                        )
                        .forEach { (intent, role, label) ->
                            if (
                                intent != null &&
                                    event.actions.none { it.action.actionIntent == intent }
                            ) {
                                send(intent)?.let {
                                    actions +=
                                        PopupActionModel(context.getString(label), it, role = role)
                                }
                            }
                        }
                    open(event.sbn.notification.contentIntent)
                    (event.callerName
                        ?: event.number
                        ?: context.getString(R.string.dynamic_island_event_call)) to
                        event.number.orEmpty()
                }
                is IslandEvent.Notification -> {
                    appName = event.appName
                    val loadedAppIcon = loadAppIcon(event.sbn)
                    appIcon =
                        loadedAppIcon
                            ?: event.appIcon?.let {
                                Icon.Loaded(it, ContentDescription.Loaded(event.appName))
                            }
                    chipDrawable = loadedAppIcon?.drawable ?: event.appIcon
                    iconRes = R.drawable.dynamic_island_notification
                    image = event.notificationImage?.let { Icon.Loaded(it, null) }
                    indeterminate = event.isProgressIndeterminate
                    icon = event.senderIcon
                    otpCode = NotificationOtpExtractor.extract(event.title, event.text)
                    onCopyOtp =
                        otpCode?.let { code ->
                            val clipLabel = context.getString(R.string.lunaris_bar_otp_label)
                            ({ NotificationOtpExtractor.copyToClipboard(context, clipLabel, code) })
                        }
                    notificationActions(event.actions, skipCopyOtpActions = otpCode != null)
                    open(event.sbn.notification.contentIntent)
                    if (event.progress >= 0 && event.progressMax > 0)
                        progress = event.progress.toFloat() / event.progressMax
                    (event.title ?: event.appName) to event.text.orEmpty()
                }
                is IslandEvent.PromotedOngoing -> {
                    iconRes = R.drawable.dynamic_island_notification
                    appName = event.appName
                    val navigation = live?.type == LiveActivityType.Navigation
                    val launcherIcon = if (navigation) null else loadAppIcon(event.sbn)
                    chipDrawable = if (navigation) event.appIcon else launcherIcon?.drawable
                    appIcon = launcherIcon.takeIf { live != null }
                    indeterminate = !navigation && event.isIndeterminate
                    icon = event.appIcon
                    notificationActions(event.actions)
                    open(event.sbn.notification.contentIntent)
                    progress = event.progress.takeIf { !navigation && it >= 0f }
                    if (live == null && (progress != null || indeterminate)) {
                        transferInfo = ongoingTransfer(event)
                    }
                    prominentText = live?.content?.let { it.distance ?: it.eta }
                    if (live != null) live.content.headline to live.content.detail
                    else checkNotNull(ongoing).title to ongoing.text
                }
                is IslandEvent.Timer -> {
                    icon = event.appIcon
                    notificationActions(event.actions)
                    if (
                        actions.none { it.role == PopupActionRole.StopTimer } &&
                            actions.any { it.role == PopupActionRole.PauseTimer }
                    ) {
                        actions +=
                            PopupActionModel(
                                context.getString(R.string.lunaris_bar_stop_timer),
                                stopTimer,
                                role = PopupActionRole.StopTimer,
                            )
                    }
                    timerEndTimeMs = event.endTimeMs.takeIf { it > 0L }
                    timerPaused = event.isPaused
                    context.getString(R.string.dynamic_island_event_timer) to event.label
                }
                is IslandEvent.AudioRecording -> {
                    pulse =
                        event.state ==
                            com.android.systemui.islandevents.model.RecordingState.RECORDING
                    prominentText =
                        context.getString(
                            when (event.state) {
                                com.android.systemui.islandevents.model.RecordingState.RECORDING ->
                                    R.string.dynamic_island_event_recording
                                com.android.systemui.islandevents.model.RecordingState.PAUSED ->
                                    R.string.dynamic_island_event_paused
                                com.android.systemui.islandevents.model.RecordingState.SAVED ->
                                    R.string.dynamic_island_event_saved
                            }
                        )
                    icon = event.appIcon
                    notificationActions(event.actions)
                    context.getString(R.string.dynamic_island_event_recording) to event.appName
                }
                is IslandEvent.NowPlaying -> {
                    icon = event.appIcon
                    notificationActions(event.actions)
                    open(event.sbn?.notification?.contentIntent)
                    event.songTitle to event.artist
                }
                is IslandEvent.AppSwitch -> {
                    iconRes = R.drawable.ic_apps_expressive
                    icon = (event.previousApp ?: event.recentApps.firstOrNull())?.appIcon
                    context.getString(R.string.dynamic_island_recent_apps) to
                        context.getString(
                            R.string.dynamic_island_recent_apps_count,
                            event.recentApps.size,
                        )
                }
                else -> return null
            }
        val compactIcon =
            when (event) {
                is IslandEvent.Bluetooth -> Icon.Resource(R.drawable.dynamic_island_bluetooth, null)
                is IslandEvent.BiometricUnlock,
                is IslandEvent.Call,
                is IslandEvent.Hotspot,
                is IslandEvent.RingerMode,
                is IslandEvent.DoNotDisturb -> Icon.Resource(iconRes, null)
                is IslandEvent.Notification ->
                    chipDrawable?.let { Icon.Loaded(it, null) }
                        ?: Icon.Resource(iconRes, null)
                else ->
                    (chipDrawable ?: icon)?.let { Icon.Loaded(it, null) }
                        ?: Icon.Resource(iconRes, null)
            }
        val description =
            listOfNotNull(title, text, prominentText)
                .distinct()
                .filter { it.isNotBlank() }
                .joinToString(": ")
        val callStartTimeMs =
            (event as? IslandEvent.Call)
                ?.takeIf { it.callType == "Phone:active" && it.callStartTimeMs > 0L }
                ?.callStartTimeMs
        return PopupChipModel.Shown(
            chipId = PopupChipId.SystemEvent(event.id),
            requiresFullIsland =
                when (event) {
                    is IslandEvent.Call -> event.callType == "Phone:incoming"
                    is IslandEvent.Alarm -> event.isRinging
                    else -> false
                },
            sourceNotificationKey =
                when (event) {
                    is IslandEvent.Call -> event.sbn.key
                    is IslandEvent.Notification -> event.sbn.key
                    is IslandEvent.PromotedOngoing -> event.sbn.key
                    else -> null
                },
            sourceNotificationGroupKey = (event as? IslandEvent.Notification)?.groupKey,
            sourcePackageName = event.owner?.packageName,
            sourceUserId = event.owner?.userId,
            icons = listOf(ChipIcon(icon = compactIcon, tint = compactIcon is Icon.Resource)),
            notificationCount = notificationCount.takeIf { event is IslandEvent.Notification },
            chipText =
                when (event) {
                    is IslandEvent.Charging -> "${event.level}%"
                    is IslandEvent.Call,
                    is IslandEvent.BiometricUnlock -> null
                    is IslandEvent.Notification ->
                        when {
                            indeterminate -> null
                            progress != null -> "${(progress.coerceIn(0f, 1f) * 100).toInt()}%"
                            else -> notificationCount.toString()
                        }
                    is IslandEvent.PromotedOngoing ->
                        if (live != null) live.chipText(event.shortText, ongoing?.chipText)
                        else ongoing?.chipText
                    is IslandEvent.Bluetooth -> null
                    is IslandEvent.Hotspot -> event.numDevices.toString()
                    is IslandEvent.DoNotDisturb -> text
                    is IslandEvent.AppSwitch -> event.recentApps.size.toString()
                    is IslandEvent.AudioRecording -> if (pulse) title else prominentText
                    else -> title
                },
            callStartTimeMs = callStartTimeMs,
            autoPopupRequest =
                when (event) {
                    is IslandEvent.Call ->
                        event.createdAt.takeIf { event.callType == "Phone:incoming" }
                    is IslandEvent.BiometricUnlock -> event.createdAt
                    is IslandEvent.Notification -> event.createdAt
                    is IslandEvent.Bluetooth ->
                        event.connectedAtElapsedMs.takeIf { event.deviceImage != null }
                    else -> null
                },
            autoPopupDurationMs =
                when (event) {
                    is IslandEvent.BiometricUnlock -> 2_000L
                    is IslandEvent.Notification -> 3_000L
                    is IslandEvent.Bluetooth -> 1_600L
                    else -> 0L
                },
            colors = ColorsModel.DynamicIsland,
            contentDescription = description,
            popupContent =
                PopupContentModel.SystemEvent(
                    kind = kind,
                    title = title,
                    text = text,
                    actions = actions,
                    progress = progress?.coerceIn(0f, 1f)?.takeIf { bluetoothBatteries.isEmpty() },
                    callStartTimeMs = callStartTimeMs,
                    timerEndTimeMs = timerEndTimeMs,
                    timerEndElapsedRealtimeMs = (event as? IslandEvent.Timer)?.endElapsedRealtimeMs,
                    timerRemainingMs = (event as? IslandEvent.Timer)?.remainingMs,
                    timerOriginalDurationMs = (event as? IslandEvent.Timer)?.originalDurationMs,
                    timerPaused = timerPaused,
                    indeterminate = indeterminate,
                    isUpload = transferInfo?.isUpload == true,
                    hasTransferIcon = transferInfo?.hasTransferIcon == true,
                    icon =
                        if (event is IslandEvent.RingerMode) Icon.Resource(iconRes, null)
                        else icon?.let { Icon.Loaded(it, null) },
                    appName = appName,
                    appIcon = appIcon,
                    prominentText = prominentText.takeIf { bluetoothBatteries.isEmpty() },
                    pulse = pulse,
                    image = image,
                    bluetoothBatteries = bluetoothBatteries,
                    chargingDetails =
                        chargingDetails.takeIf { event is IslandEvent.Charging }.orEmpty(),
                    reply = (event as? IslandEvent.Notification)?.let(::notificationReply),
                    recordingStartTimeMs =
                        (event as? IslandEvent.AudioRecording)?.startTimeMs,
                    recordingPausedDurationMs =
                        (event as? IslandEvent.AudioRecording)?.pausedDurationMs ?: 0L,
                    recordingPausedAtMs = (event as? IslandEvent.AudioRecording)?.pausedAtMs,
                    live = live,
                    ringerMode = (event as? IslandEvent.RingerMode)?.mode,
                    isFingerprintUnlock = isFingerprintUnlock,
                    callPhoneNumber = callPhoneNumber,
                    callContactUri = callContactUri,
                    callHasRealPhoto = callHasRealPhoto,
                    callHasCallerImage = callHasCallerImage,
                    callRecordingActive = callRecordingActive,
                    callAudioRoute = callAudioRoute,
                    callAudioMuted = callAudioMuted,
                    recentApps =
                        (event as? IslandEvent.AppSwitch)
                            ?.recentApps
                            ?.map { app ->
                                RecentAppModel(
                                    label = app.appName,
                                    icon = app.appIcon,
                                    onOpen = { switchToApp(app.taskId) },
                                    onClose = { closeApp(app.taskId) },
                                )
                            }
                            .orEmpty(),
                    notificationCount = notificationCount.coerceAtLeast(1),
                    otpCode = otpCode,
                    onCopyOtp = onCopyOtp,
                ),
        )
    }

    private fun ongoingTransfer(event: IslandEvent.PromotedOngoing): OngoingTransferInfo {
        val notification = event.sbn.notification
        val smallIcon = notification?.smallIcon
        var iconResId = 0
        var iconEntryName: String? = null
        if (smallIcon != null && smallIcon.type == android.graphics.drawable.Icon.TYPE_RESOURCE) {
            iconResId = smallIcon.resId
            val isSystemTransferIcon =
                iconResId == android.R.drawable.stat_sys_upload ||
                    iconResId == android.R.drawable.stat_sys_upload_done ||
                    iconResId == android.R.drawable.stat_sys_download ||
                    iconResId == android.R.drawable.stat_sys_download_done
            if (iconResId != 0 && !isSystemTransferIcon) {
                val resPkg = smallIcon.resPackage.orEmpty().ifEmpty { "android" }
                val isFramework = (iconResId ushr 24) == 0x01 || resPkg == "android"
                val cacheKey =
                    Triple(
                        if (isFramework) "android" else resPkg,
                        if (isFramework) 0 else event.sbn.userId,
                        iconResId,
                    )
                iconEntryName =
                    iconEntryNameCache.get(cacheKey)
                        ?: runCatching {
                                if (isFramework) {
                                    context.resources.getResourceEntryName(iconResId)
                                } else {
                                    val appContext =
                                        if (event.sbn.user == UserHandle.ALL) context
                                        else context.createContextAsUser(event.sbn.user, 0)
                                    appContext.packageManager
                                        .getResourcesForApplication(resPkg)
                                        .getResourceEntryName(iconResId)
                                }
                            }
                            .getOrDefault("")
                            .also { iconEntryNameCache.put(cacheKey, it) }
            }
        }
        val extras = notification?.extras
        return ongoingTransferInfo(
            iconResId = iconResId,
            iconEntryName = iconEntryName,
            shortText = event.shortText,
            title = event.title,
            text = event.text,
            subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            tickerText = notification?.tickerText?.toString(),
            channelId = notification?.channelId,
            tag = event.sbn.tag,
        )
    }

    private fun LiveActivityInfo.chipText(shortText: String, fallback: String?): String? =
        when (type) {
            LiveActivityType.Navigation ->
                content.distance
                    ?: shortText.trim().ifEmpty { null }
                    ?: content.eta
                    ?: content.headline
            LiveActivityType.Delivery,
            LiveActivityType.Ride ->
                content.eta
                    ?: shortText.trim().ifEmpty { null }
                    ?: content.stage?.let { context.getString(it.labelRes) }
                    ?: fallback
        }

    private fun extractDialablePhoneNumber(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        var digits = 0
        for (ch in value) {
            when {
                ch.isDigit() -> digits++
                ch in "+-() .*" || ch == '#' -> Unit
                else -> return null
            }
        }
        return value.takeIf { digits >= 3 }
    }

    private fun launchCallMessage(
        phoneNumber: String?,
        contactUri: String?,
        callerName: String?,
    ) {
        if (!phoneNumber.isNullOrBlank()) {
            startSmsActivity(phoneNumber)
            return
        }
        Thread {
            val resolved = resolvePhoneNumberFromContacts(contactUri, callerName)
            startSmsActivity(resolved)
        }.start()
    }

    private fun startSmsActivity(phoneNumber: String?) {
        val intent =
            if (!phoneNumber.isNullOrBlank()) {
                Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", phoneNumber, null))
            } else {
                Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_APP_MESSAGING)
                    Telephony.Sms.getDefaultSmsPackage(context)?.let { setPackage(it) }
                }
            }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activityStarter.postStartActivityDismissingKeyguard(intent, 0)
    }

    private fun resolvePhoneNumberFromContacts(
        contactUri: String?,
        callerName: String?,
    ): String? {
        val resolver = context.contentResolver
        return try {
            var contactId: Long? = null
            if (!contactUri.isNullOrBlank()) {
                val parsed = Uri.parse(contactUri)
                val lookup =
                    ContactsContract.Contacts.lookupContact(resolver, parsed) ?: parsed
                resolver
                    .query(lookup, arrayOf(ContactsContract.Contacts._ID), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) contactId = cursor.getLong(0)
                    }
            }
            if (contactId == null && !callerName.isNullOrBlank()) {
                resolver
                    .query(
                        ContactsContract.Contacts.CONTENT_URI,
                        arrayOf(ContactsContract.Contacts._ID),
                        "${ContactsContract.Contacts.DISPLAY_NAME} = ? COLLATE NOCASE AND ${ContactsContract.Contacts.HAS_PHONE_NUMBER} > 0",
                        arrayOf(callerName),
                        null,
                    )
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) contactId = cursor.getLong(0)
                    }
            }
            val id = contactId ?: return null
            resolver
                .query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                    arrayOf(id.toString()),
                    "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC, ${ContactsContract.CommonDataKinds.Phone.IS_PRIMARY} DESC",
                )
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() }
                    else null
                }
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        private const val EXTRA_CALL_NUMBER = "com.android.incallui.extra.CALL_NUMBER"
        private const val EXTRA_CALL_CONTACT_URI = "com.android.incallui.extra.CALL_CONTACT_URI"
        private const val EXTRA_CALL_HAS_REAL_PHOTO =
            "com.android.incallui.extra.CALL_HAS_REAL_PHOTO"
        private const val EXTRA_CALL_SPEAKER_INTENT =
            "com.android.incallui.extra.CALL_SPEAKER_INTENT"
        private const val EXTRA_CALL_AUDIO_ROUTE = "com.android.incallui.extra.CALL_AUDIO_ROUTE"
        private const val EXTRA_CALL_AUDIO_MUTED = "com.android.incallui.extra.CALL_AUDIO_MUTED"
        private const val EXTRA_CALL_RECORD_INTENT = "com.android.incallui.extra.CALL_RECORD_INTENT"
        private const val EXTRA_CALL_RECORDING_ACTIVE =
            "com.android.incallui.extra.CALL_RECORDING_ACTIVE"
    }
}
