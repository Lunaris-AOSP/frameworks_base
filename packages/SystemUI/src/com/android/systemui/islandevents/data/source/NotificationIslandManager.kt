package com.android.systemui.islandevents.data.source

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import com.android.systemui.res.R
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.TextView
import com.android.systemui.islandevents.model.IslandEvent
import com.android.systemui.islandevents.model.IslandEventOwner
import com.android.systemui.islandevents.model.RecordingState
import com.android.systemui.islandevents.shared.CallNotificationInfo
import com.android.systemui.islandevents.shared.LiveActivityType
import com.android.systemui.islandevents.shared.isSportsNotification
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.util.ScrimUtils
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

open class NotificationIslandManager
@Inject
constructor(
    @Application private val context: Context,
    @Application private val applicationScope: CoroutineScope,
) {
    companion object {
        private const val TAG = "NotificationIslandManager"
        private const val PENDING_STOP_TIMER_TIMEOUT_MS = 2_000L

        private val CLOCK_PACKAGES = setOf("com.google.android.deskclock", "com.android.deskclock")
        private val ALARM_PACKAGES = setOf("com.google.android.deskclock", "com.android.deskclock")

        private val SCORE_PATTERN =
            Regex("""(.+?)\s+(\d+)\s*[-–—:]\s*(\d+)\s+(.+)""")
        private val VS_PATTERN =
            Regex("""(.+?)\s+(?:vs\.?|v\.?|at)\s+(.+)""", RegexOption.IGNORE_CASE)

        private const val NOW_PLAYING_PACKAGE = "com.google.android.as"
        private const val NOW_PLAYING_CHANNEL = "ambientmusic"

        private val RECORDER_PACKAGES =
            setOf("com.google.android.apps.recorder", "com.android.soundrecorder")

        private val RECORDER_CHANNELS = mapOf("com.google.android.apps.recorder" to "Record")

        private val RECORDER_AUDIO_SOURCES =
            setOf(
                MediaRecorder.AudioSource.DEFAULT,
                MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.UNPROCESSED,
                MediaRecorder.AudioSource.VOICE_PERFORMANCE,
            )

        private val SUPPRESSED_PACKAGES: Set<String> = buildSet {
            addAll(CLOCK_PACKAGES)
            addAll(ALARM_PACKAGES)
            addAll(RECORDER_PACKAGES)
        }

        fun needsHeadsUp(sbn: StatusBarNotification): Boolean =
            sbn.notification.fullScreenIntent != null ||
                sbn.notification.flags and Notification.FLAG_FSI_REQUESTED_BUT_DENIED != 0 ||
                CallNotificationInfo.from(sbn) != null

        private fun isRecorderChannel(sbn: StatusBarNotification): Boolean {
            val channel = RECORDER_CHANNELS[sbn.packageName] ?: return false
            return sbn.notification?.channelId == channel
        }

        fun isMediaNotification(sbn: StatusBarNotification): Boolean {
            if (isRecorderChannel(sbn)) return false
            val notification = sbn.notification ?: return false
            if (notification.category == Notification.CATEGORY_TRANSPORT) return true
            val extras = notification.extras ?: return false
            if (extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return true
            val template = extras.getString(Notification.EXTRA_TEMPLATE)
            return template == Notification.MediaStyle::class.java.name ||
                template == Notification.DecoratedMediaCustomViewStyle::class.java.name
        }

        fun isPresentedAsAlert(sbn: StatusBarNotification): Boolean {
            if (sbn.isOngoing || sbn.packageName in SUPPRESSED_PACKAGES) return false
            if (needsHeadsUp(sbn)) return false
            if (isMediaNotification(sbn)) return false
            val extras = sbn.notification.extras
            return when (sbn.notification.category) {
                Notification.CATEGORY_SERVICE ->
                    extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false) ||
                        extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0
                else -> true
            }
        }
    }

    private val _timerEvent = MutableStateFlow<IslandEvent.Timer?>(null)
    val timerEvent: StateFlow<IslandEvent.Timer?> = _timerEvent.asStateFlow()

    private val _stopwatchEvent = MutableStateFlow<IslandEvent.Stopwatch?>(null)
    val stopwatchEvent: StateFlow<IslandEvent.Stopwatch?> = _stopwatchEvent.asStateFlow()

    private val _alarmEvent = MutableStateFlow<IslandEvent.Alarm?>(null)
    val alarmEvent: StateFlow<IslandEvent.Alarm?> = _alarmEvent.asStateFlow()

    private val _notificationEvents = MutableStateFlow<List<IslandEvent.Notification>>(emptyList())
    val notificationEvents: StateFlow<List<IslandEvent.Notification>> =
        _notificationEvents.asStateFlow()

    private val _audioRecordingEvent = MutableStateFlow<IslandEvent.AudioRecording?>(null)
    val audioRecordingEvent: StateFlow<IslandEvent.AudioRecording?> =
        _audioRecordingEvent.asStateFlow()

    private val _promotedOngoingEvents =
        MutableStateFlow<List<IslandEvent.PromotedOngoing>>(emptyList())
    val promotedOngoingEvents: StateFlow<List<IslandEvent.PromotedOngoing>> =
        _promotedOngoingEvents.asStateFlow()

    private val _sportsEvents = MutableStateFlow<List<IslandEvent.Sports>>(emptyList())
    val sportsEvents: StateFlow<List<IslandEvent.Sports>> = _sportsEvents.asStateFlow()

    private val _nowPlayingEvent = MutableStateFlow<IslandEvent.NowPlaying?>(null)
    val nowPlayingEvent: StateFlow<IslandEvent.NowPlaying?> = _nowPlayingEvent.asStateFlow()

    private val _callEvents = MutableStateFlow<List<IslandEvent.Call>>(emptyList())
    val callEvents: StateFlow<List<IslandEvent.Call>> = _callEvents.asStateFlow()

    /** Optional consumer policy; the AxDynamicBar session keeps the original behavior. */
    var acceptNotification: (StatusBarNotification) -> Boolean = { true }
    /** FeaturePods keeps already-visible cards current without treating updates as new alerts. */
    var updateVisibleNotifications: Boolean = false
    var detectLiveActivities: Boolean = false
    var canAlert: (StatusBarNotification) -> Boolean = { true }

    @Volatile var disabledTypes: Set<String> = emptySet()

    private var recorderPackage: String? = null

    @Volatile private var recorderNotifKey: String? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var recordingUids: Set<Int> = emptySet()
    private val foregroundServiceNotifications = mutableMapOf<String, StatusBarNotification>()

    private val audioRecordingCallback =
        object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
                if (!listening) return
                val previous = recordingUids
                recordingUids =
                    configs
                        .filter { it.clientAudioSource in RECORDER_AUDIO_SOURCES }
                        .mapTo(mutableSetOf()) { it.clientUid }
                if (previous == recordingUids || "audio_recording" in disabledTypes) return
                foregroundServiceNotifications.values
                    .filter { (it.uid in previous) != (it.uid in recordingUids) }
                    .forEach(scrimListener::onNotificationPosted)
            }
        }

    val notificationFlow = MutableSharedFlow<IslandEvent.Notification>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val activeNotifications = mutableMapOf<String, StatusBarNotification>()

    var activeMediaPackageProvider: (() -> String?)? = null

    private val seenNotificationKeys = mutableSetOf<String>()
    private val seenMessagingTimestamps = mutableMapOf<String, Long>()

    var onTimerEvent: ((IslandEvent.Timer) -> Unit)? = null
    var onAlarmEvent: ((IslandEvent.Alarm) -> Unit)? = null
    var onNotificationPosted: ((IslandEvent.Notification) -> Unit)? = null
    var onNotificationRemoved: ((String) -> Unit)? = null

    @Volatile private var listening = false
    @Volatile private var timerJob: Job? = null

    @Volatile private var timerNotificationKey: String? = null
    @Volatile private var pendingStopTimerKey: String? = null
    @Volatile private var pendingStopTimerUntilMs: Long = 0L
    private var timerOriginalDurationMs: Long = 0L
    @Volatile private var stopwatchNotificationKey: String? = null
    @Volatile private var alarmNotificationKey: String? = null

    val timerNotifKey: String?
        get() = timerNotificationKey
    val stopwatchNotifKey: String?
        get() = stopwatchNotificationKey
    val alarmNotifKey: String?
        get() = alarmNotificationKey
    val audioRecordingNotifKey: String?
        get() = recorderNotifKey

    private val scrimListener =
        object : ScrimUtils.ScrimEventListener {
            override fun onNotificationRemoved(sbn: StatusBarNotification) {
                if (!listening) return
                foregroundServiceNotifications.remove(sbn.key)
                activeNotifications.remove(sbn.key)
                seenNotificationKeys.remove(sbn.key)
                seenMessagingTimestamps.remove(sbn.key)

                if (sbn.key == timerNotificationKey) {
                    timerNotificationKey = null
                    clearPendingTimerStop()
                    timerJob?.cancel()
                    timerJob = null
                    _timerEvent.value = null
                } else if (sbn.key == pendingStopTimerKey) {
                    clearPendingTimerStop()
                }
                if (sbn.key == stopwatchNotificationKey) {
                    stopwatchNotificationKey = null
                    _stopwatchEvent.value = null
                }
                if (sbn.key == alarmNotificationKey) {
                    alarmNotificationKey = null
                    _alarmEvent.value = null
                }

                if (sbn.key == recorderNotifKey) {
                    recorderNotifKey = null
                    recorderPackage = null
                    _audioRecordingEvent.value = null
                }

                _callEvents.value =
                    _callEvents.value.filter { it.sbn.key != sbn.key }

                _promotedOngoingEvents.value =
                    _promotedOngoingEvents.value.filter { it.sbn.key != sbn.key }

                _sportsEvents.value =
                    _sportsEvents.value.filter { it.key != sbn.key }

                if (_nowPlayingEvent.value?.key == sbn.key) {
                    _nowPlayingEvent.value = null
                }

                _notificationEvents.value =
                    _notificationEvents.value.filter { it.sbn.key != sbn.key }

                onNotificationRemoved?.invoke(sbn.key)
            }

            override fun onNotificationPosted(sbn: StatusBarNotification) {
                if (!listening) return
                if (!acceptNotification(sbn)) return
                val pkg = sbn.packageName ?: return
                val extras = sbn.notification?.extras ?: return
                val isForegroundService =
                    sbn.notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0
                if (isForegroundService) foregroundServiceNotifications[sbn.key] = sbn
                else foregroundServiceNotifications.remove(sbn.key)

                if (sbn.isOngoing) {
                    activeNotifications.remove(sbn.key)
                    seenNotificationKeys.remove(sbn.key)
                    seenMessagingTimestamps.remove(sbn.key)
                    _notificationEvents.value = _notificationEvents.value.filter {
                        it.sbn.key != sbn.key
                    }
                }

                if (pkg in CLOCK_PACKAGES) {
                    if (sbn.notification.flags and Notification.FLAG_AUTOGROUP_SUMMARY != 0) return
                    val channelId = sbn.notification?.channelId?.lowercase() ?: ""
                    val actionLabels =
                        sbn.notification?.actions?.map { it.title?.toString()?.lowercase() ?: "" }
                            ?: emptyList()
                    val actionIntents =
                        sbn.notification?.actions?.map { actionIntentString(it) ?: "" }
                            ?: emptyList()
                    val hasStopwatchIntent = actionIntents.any {
                        it == DeskClockActions.START_STOPWATCH ||
                            it == DeskClockActions.PAUSE_STOPWATCH ||
                            it == DeskClockActions.RESET_STOPWATCH ||
                            it == DeskClockActions.LAP_STOPWATCH ||
                            it == DeskClockActions.SHOW_STOPWATCH
                    }
                    val hasTimerIntent = actionIntents.any {
                        it == DeskClockActions.START_TIMER ||
                            it == DeskClockActions.PAUSE_TIMER ||
                            it == DeskClockActions.RESET_TIMER ||
                            it == DeskClockActions.RESET_EXPIRED_TIMERS ||
                            it == DeskClockActions.RESET_UNEXPIRED_TIMERS ||
                            it == DeskClockActions.RESET_MISSED_TIMERS ||
                            it == DeskClockActions.DELETE_TIMER ||
                            it == DeskClockActions.ADD_MINUTE_TIMER ||
                            it == DeskClockActions.SHOW_TIMER
                    }
                    val hasLap = actionLabels.any { it.contains("lap") }
                    val isCountDown = extras.getBoolean("android.chronometerCountDown", false)

                    val isStopwatch = hasStopwatchIntent || channelId.contains("stopwatch") || hasLap
                    val isTimer = !isStopwatch && (
                        hasTimerIntent ||
                            channelId.contains("timer") ||
                            channelId.contains("firing") ||
                            isCountDown ||
                            actionLabels.any { it.contains("+1") || it.contains("add") }
                    )

                    if (isStopwatch && "stopwatch" !in disabledTypes) {
                        handleStopwatch(sbn, extras, actionLabels, actionIntents)
                        return
                    }
                    if (isTimer && "timer" !in disabledTypes) {
                        handleTimer(sbn, extras, actionLabels, actionIntents)
                        return
                    }
                    if (isStopwatch || isTimer) return
                }

                val isAlarmCategory = sbn.notification?.category == Notification.CATEGORY_ALARM
                if ((isAlarmCategory || pkg in ALARM_PACKAGES) && sbn.isOngoing) {
                    if ("alarm" !in disabledTypes) handleAlarm(sbn, extras)
                    return
                }

                val callInfo = CallNotificationInfo.from(sbn)
                if (callInfo != null && "call" !in disabledTypes) {
                    handleCallNotification(sbn, extras, callInfo)
                    return
                }
                clearCall(sbn.key)

                val hasRecorderChannel = pkg in RECORDER_CHANNELS
                val isKnownRecorder =
                    isRecorderChannel(sbn) || (!hasRecorderChannel && pkg in RECORDER_PACKAGES)
                val isRecorder =
                    "audio_recording" !in disabledTypes &&
                        ((isKnownRecorder && (sbn.isOngoing || isForegroundService)) ||
                            (isForegroundService &&
                                pkg != context.packageName &&
                                callInfo == null &&
                                sbn.notification.category != Notification.CATEGORY_CALL &&
                                sbn.notification.category != Notification.CATEGORY_NAVIGATION &&
                                (sbn.uid in recordingUids || isPausedRecording(sbn))))
                if (!isRecorder && isMediaNotification(sbn)) {
                    clearStaleRecording(sbn)
                    activeNotifications.remove(sbn.key)
                    seenNotificationKeys.remove(sbn.key)
                    seenMessagingTimestamps.remove(sbn.key)
                    clearPromotedOngoing(sbn.key)
                    val currentNotifs = _notificationEvents.value
                    if (currentNotifs.any { it.sbn.key == sbn.key }) {
                        _notificationEvents.value = currentNotifs.filter { it.sbn.key != sbn.key }
                    }
                    return
                }
                val allActions = sbn.notification?.actions ?: emptyArray()
                val liveType =
                    if (
                        detectLiveActivities &&
                            sbn.isOngoing &&
                            pkg !in SUPPRESSED_PACKAGES
                    )
                        LiveActivityExtractor.classify(sbn, isPromotable(sbn, extras))
                    else null
                if (
                    (sbn.isOngoing || isRecorder) &&
                        liveType == null &&
                        pkg != context.packageName &&
                        "audio_recording" !in disabledTypes
                ) {
                    val customView = if (isRecorder) inflateCustomView(sbn) else null
                    val candidateActions =
                        allActions.toList() +
                            customView?.let { extractCustomViewActions(it) }.orEmpty()
                    val actionIntentMap =
                        candidateActions.associateWith {
                            actionIntentString(it)?.lowercase().orEmpty()
                        }
                    val iconResMap =
                        candidateActions.associateWith {
                            actionIconResName(it, pkg)?.lowercase().orEmpty()
                        }
                    val recActions = candidateActions.filter { a ->
                        val intent = actionIntentMap[a].orEmpty()
                        val icon = iconResMap[a].orEmpty()
                        val lbl = a.title?.toString()?.lowercase().orEmpty()
                        intent.contains("stop") ||
                            intent.contains("pause") ||
                            intent.contains("resume") ||
                            intent.contains("save") ||
                            intent.contains("finish") ||
                            intent.contains("done") ||
                            icon.matchesMaterial(MaterialIconSet.Stop) ||
                            icon.matchesMaterial(MaterialIconSet.Pause) ||
                            icon.matchesMaterial(MaterialIconSet.Play) ||
                            lbl.contains("stop") ||
                            lbl.contains("pause") ||
                            lbl.contains("resume") ||
                            lbl.contains("save") ||
                            lbl.contains("finish") ||
                            lbl.contains("done")
                    }
                    val hasStop = recActions.any { a ->
                        val intent = actionIntentMap[a].orEmpty()
                        val lbl = a.title?.toString()?.lowercase().orEmpty()
                        intent.contains("stop") ||
                            intent.contains("save") ||
                            intent.contains("finish") ||
                            intent.contains("done") ||
                            iconResMap[a].orEmpty().matchesMaterial(MaterialIconSet.Stop) ||
                            lbl.contains("stop") ||
                            lbl.contains("save") ||
                            lbl.contains("finish") ||
                            lbl.contains("done")
                    }
                    if (isRecorder || (hasStop && recActions.size >= 2)) {
                        clearPromotedOngoing(sbn.key)
                        if (!sbn.isOngoing) {
                            seenNotificationKeys.add(sbn.key)
                            _notificationEvents.value =
                                _notificationEvents.value.filter { it.sbn.key != sbn.key }
                        }
                        val hasResumeAction = recActions.any {
                            actionIntentMap[it].orEmpty().contains("resume")
                        }
                        val hasPauseAction = recActions.any {
                            actionIntentMap[it].orEmpty().contains("pause")
                        }
                        val isPaused = when {
                            hasResumeAction && hasPauseAction -> sbn.uid !in recordingUids
                            hasResumeAction -> true
                            hasPauseAction -> false
                            else -> recActions.any { a ->
                                iconResMap[a].orEmpty().matchesMaterial(MaterialIconSet.Play) ||
                                    a.title?.toString()?.lowercase().orEmpty().contains("resume")
                            }
                        }
                        val selectedActions =
                            if (recActions.isEmpty() && isKnownRecorder) candidateActions
                            else recActions
                        val notifActions =
                            selectedActions.mapNotNull { a ->
                                a.title?.let {
                                    IslandEvent.NotificationAction(
                                        label = it,
                                        action = a,
                                        recordingControl =
                                            recordingControl(
                                                intent = actionIntentMap[a].orEmpty(),
                                                icon = iconResMap[a].orEmpty(),
                                                label = it.toString().lowercase(),
                                            ),
                                    )
                                }
                            }
                        val appName = resolveAppName(pkg)
                        val existing =
                            _audioRecordingEvent.value?.takeIf {
                                it.state != RecordingState.SAVED && recorderNotifKey == sbn.key
                            }
                        val now = System.currentTimeMillis()
                        val chronometerElapsedMs = customView?.let { visibleChronometerElapsedMs(it) }
                        val parsedElapsedMs = parseRecorderElapsedMs(extras)
                        val reportedElapsedMs = chronometerElapsedMs ?: parsedElapsedMs

                        val startTime = when {
                            reportedElapsedMs != null -> now - reportedElapsedMs
                            existing != null -> existing.startTimeMs
                            sbn.notification?.extras?.getBoolean("android.showChronometer") == true &&
                                sbn.notification.`when` > 0L -> sbn.notification.`when`
                            else -> now
                        }
                        val pausedAt = when {
                            !isPaused -> null
                            chronometerElapsedMs != null ->
                                sbn.postTime.coerceIn(startTime, now)
                            reportedElapsedMs != null -> now
                            else -> existing?.pausedAtMs ?: now
                        }
                        val previousPausedAt = existing?.pausedAtMs
                        val pausedDuration = when {
                            reportedElapsedMs != null || existing == null -> 0L
                            !isPaused && previousPausedAt != null ->
                                existing.pausedDurationMs + (now - previousPausedAt)
                            else -> existing.pausedDurationMs
                        }

                        recorderPackage = pkg
                        recorderNotifKey = sbn.key
                        _audioRecordingEvent.value =
                            IslandEvent.AudioRecording(
                                owner = IslandEventOwner(sbn),
                                appName = appName,
                                state =
                                    if (isPaused) RecordingState.PAUSED
                                    else RecordingState.RECORDING,
                                startTimeMs = startTime,
                                actions = notifActions,
                                appIcon = loadNotificationIcon(sbn, pkg),
                                pausedDurationMs = pausedDuration,
                                pausedAtMs = pausedAt,
                            )
                        return
                    }
                }
                clearStaleRecording(sbn)

                if (
                    pkg == recorderPackage &&
                        _audioRecordingEvent.value != null &&
                        !sbn.isOngoing &&
                        (!hasRecorderChannel || sbn.key == recorderNotifKey)
                ) {
                    val notifActions =
                        allActions.mapNotNull { a ->
                            a.title?.let { IslandEvent.NotificationAction(label = it, action = a) }
                        }
                    val title = extras.getString("android.title") ?: ""
                    val existing = _audioRecordingEvent.value ?: return
                    recorderNotifKey = sbn.key
                    _audioRecordingEvent.value =
                        existing.copy(
                            appName = title.ifEmpty { existing.appName },
                            state = RecordingState.SAVED,
                            actions = notifActions,
                        )
                    return
                }

                if (pkg == NOW_PLAYING_PACKAGE) {
                    val channel = sbn.notification?.channelId ?: ""
                    if (channel.contains(NOW_PLAYING_CHANNEL)) {
                        if ("now_playing" !in disabledTypes) handleNowPlaying(sbn, extras)
                        return
                    }
                }

                if (pkg in SUPPRESSED_PACKAGES) return

                if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

                if (
                    "sports" !in disabledTypes &&
                        isSportsNotification(pkg, sbn.groupKey) &&
                        handleSportsScore(sbn, extras, forceCapture = true)
                ) {
                    clearPromotedOngoing(sbn.key)
                    return
                }

                if (
                    sbn.isOngoing &&
                        (liveType != null ||
                            sbn.notification.category == Notification.CATEGORY_NAVIGATION ||
                            isPromotable(sbn, extras))
                ) {
                    if ("promoted_ongoing" !in disabledTypes)
                        handlePromotedOngoing(sbn, extras, pkg, liveType)
                    return
                }

                val indeterminate = extras.getBoolean("android.progressIndeterminate", false)
                val progressRaw = extras.getInt("android.progress", -1)
                val progressMax = extras.getInt("android.progressMax", 0)
                val hasProgress =
                    indeterminate ||
                        (extras.containsKey("android.progress") &&
                            progressMax > 0 &&
                            progressRaw >= 0)

                if (sbn.isOngoing && hasProgress) {
                    if ("promoted_ongoing" !in disabledTypes) handlePromotedOngoing(sbn, extras, pkg)
                    return
                }
                if (!sbn.isOngoing || updateVisibleNotifications) {
                    _promotedOngoingEvents.value =
                        _promotedOngoingEvents.value.filter { it.sbn.key != sbn.key }
                }
                if (sbn.isOngoing) return
                if ("notification" in disabledTypes) return
                val category = sbn.notification?.category
                if (category == Notification.CATEGORY_SERVICE && !hasProgress) return
                if (sbn.packageName == activeMediaPackageProvider?.invoke()) return

                val notif = sbn.notification
                val isMessagingStyle =
                    notif != null && notif.isStyle(Notification.MessagingStyle::class.java)
                val lastMessage = if (isMessagingStyle) extractLatestMessage(notif) else null
                val latestMessageTime = lastMessage?.timestamp ?: 0L

                val refreshVisible = updateVisibleNotifications &&
                    _notificationEvents.value.any { it.sbn.key == sbn.key }
                if (!refreshVisible && !canAlert(sbn)) return
                if (isMessagingStyle && latestMessageTime > 0L) {
                    val previous = seenMessagingTimestamps.put(sbn.key, latestMessageTime)
                    if (previous != null && previous == latestMessageTime && !refreshVisible) return
                } else {
                    val alertsAgain =
                        updateVisibleNotifications &&
                            !hasProgress &&
                            sbn.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE == 0
                    if (!seenNotificationKeys.add(sbn.key) && !refreshVisible && !alertsAgain) return
                }

                val event = buildNotificationEvent(sbn) ?: return
                activeNotifications[sbn.key] = sbn
                onNotificationPosted?.invoke(event)
                notificationFlow.tryEmit(event)
            }
        }

    private fun extractLatestMessage(notif: Notification?): Notification.MessagingStyle.Message? {
        val msgs =
            notif?.extras?.getParcelableArray(
                Notification.EXTRA_MESSAGES,
                Parcelable::class.java,
            )
        return if (msgs != null && msgs.isNotEmpty()) {
            Notification.MessagingStyle.Message
                .getMessagesFromBundleArray(msgs)
                .maxByOrNull { it.timestamp }
        } else {
            null
        }
    }

    fun buildNotificationEvent(
        sbn: StatusBarNotification,
        createdAt: Long = System.currentTimeMillis(),
    ): IslandEvent.Notification? {
        val pkg = sbn.packageName ?: return null
        val notif = sbn.notification ?: return null
        val extras = notif.extras ?: return null

        val indeterminate = extras.getBoolean("android.progressIndeterminate", false)
        val progressRaw = extras.getInt("android.progress", -1)
        val progressMax = extras.getInt("android.progressMax", 0)
        val hasProgress =
            indeterminate ||
                (extras.containsKey("android.progress") &&
                    progressMax > 0 &&
                    progressRaw >= 0)

        val groupKey = if (sbn.isGroup) sbn.groupKey else null

        val title = extras.getCharSequence("android.title")?.toString()
        val text =
            extras.getCharSequence("android.bigText")?.toString()?.takeIf {
                it.isNotEmpty()
            } ?: extras.getCharSequence("android.text")?.toString()

        val isMessagingStyle = notif.isStyle(Notification.MessagingStyle::class.java)
        val lastMessage = if (isMessagingStyle) extractLatestMessage(notif) else null

        val icon =
            try {
                context.packageManager.getApplicationIcon(pkg)
            } catch (_: Exception) {
                null
            }
        val appName =
            try {
                context.packageManager
                    .getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0))
                    .toString()
            } catch (_: Exception) {
                pkg
            }

        val allNotifActions = notif.actions ?: emptyArray()

        val actions =
            allNotifActions
                .filter { a -> a.remoteInputs.isNullOrEmpty() && a.actionIntent != null }
                .take(3)
                .mapNotNull { a ->
                    a.title?.let { IslandEvent.NotificationAction(label = it, action = a) }
                }

        val replyAction =
            allNotifActions
                .firstOrNull { a ->
                    !a.remoteInputs.isNullOrEmpty() && a.actionIntent != null
                }
                ?.let { a ->
                    val remoteInput = a.remoteInputs!!.first()
                    IslandEvent.ReplyAction(
                        label = a.title ?: remoteInput.label ?: "Reply",
                        action = a,
                        remoteInput = remoteInput,
                    )
                }

        var senderIcon: Drawable? = null
        var senderName: String? = null
        var latestMessageText: String? = null
        var isConversation = false
        var isGroupConversation = false
        var conversationTitle: String? = null
        if (isMessagingStyle) {
            isConversation = true
            isGroupConversation = extras.getBoolean(
                Notification.EXTRA_IS_GROUP_CONVERSATION, false
            )
            conversationTitle = extras.getCharSequence(
                Notification.EXTRA_CONVERSATION_TITLE
            )?.toString()?.takeIf { it.isNotEmpty() }
            if (lastMessage != null) {
                val sender = lastMessage.senderPerson
                senderName = sender?.name?.toString()
                latestMessageText = lastMessage.text?.toString()
                senderIcon =
                    try {
                        sender?.icon?.loadDrawable(context)
                    } catch (_: Exception) {
                        null
                    }
            }

            if (senderIcon == null) {
                senderIcon =
                    try {
                        extras
                            .getParcelable(
                                Notification.EXTRA_CONVERSATION_ICON,
                                Icon::class.java,
                            )
                            ?.loadDrawable(context)
                    } catch (_: Exception) {
                        null
                    }
            }

            if (senderIcon == null) {
                senderIcon =
                    try {
                        notif.getLargeIcon()?.loadDrawable(context)
                    } catch (_: Exception) {
                        null
                    }
            }
        } else {
            val people =
                runCatching {
                        extras.getParcelableArrayList(
                            Notification.EXTRA_PEOPLE_LIST,
                            Person::class.java,
                        )
                    }
                    .getOrNull()
            senderIcon =
                people
                    ?.firstNotNullOfOrNull { person ->
                        runCatching { person.icon?.loadDrawable(context) }.getOrNull()
                    }
                    ?: runCatching { notif.getLargeIcon()?.loadDrawable(context) }.getOrNull()
        }

        val notificationImage = extractNotificationImage(extras, sbn)

        return IslandEvent.Notification(
            sbn = sbn,
            title = title,
            text = latestMessageText ?: text,
            appIcon = icon,
            appName = appName,
            progress = if (hasProgress && !indeterminate) progressRaw else -1,
            progressMax = progressMax.coerceAtLeast(1),
            isProgressIndeterminate = indeterminate,
            actions = actions,
            replyAction = replyAction,
            isConversation = isConversation,
            isGroupConversation = isGroupConversation,
            conversationTitle = conversationTitle,
            senderIcon = senderIcon,
            senderName = senderName,
            groupKey = groupKey,
            notificationImage = notificationImage,
            createdAt = createdAt,
        )
    }

    fun startListening() {
        if (listening) return
        listening = true
        ScrimUtils.get().addListener(scrimListener)
        audioManager.registerAudioRecordingCallback(audioRecordingCallback, mainHandler)
        mainHandler.post {
            audioRecordingCallback.onRecordingConfigChanged(
                audioManager.activeRecordingConfigurations
            )
        }
    }

    fun stopListening() {
        if (!listening) return
        listening = false
        ScrimUtils.get().removeListener(scrimListener)
        audioManager.unregisterAudioRecordingCallback(audioRecordingCallback)
        recordingUids = emptySet()
        foregroundServiceNotifications.clear()
        activeNotifications.clear()
        seenNotificationKeys.clear()
        seenMessagingTimestamps.clear()
        timerJob?.cancel()
        timerJob = null
        _timerEvent.value = null
        _stopwatchEvent.value = null
        _alarmEvent.value = null
        _callEvents.value = emptyList()
        _notificationEvents.value = emptyList()
        _promotedOngoingEvents.value = emptyList()
        _sportsEvents.value = emptyList()
        _nowPlayingEvent.value = null
        _audioRecordingEvent.value = null
        timerNotificationKey = null
        clearPendingTimerStop()
        timerOriginalDurationMs = 0L
        stopwatchNotificationKey = null
        alarmNotificationKey = null
        recorderPackage = null
        recorderNotifKey = null
    }

    private fun isPausedRecording(sbn: StatusBarNotification): Boolean =
        sbn.key == recorderNotifKey &&
            _audioRecordingEvent.value?.state != RecordingState.SAVED &&
            sbn.notification.actions.orEmpty().any {
                actionIntentString(it)?.contains("resume", ignoreCase = true) == true ||
                    it.title?.contains("resume", ignoreCase = true) == true
            }

    private fun clearStaleRecording(sbn: StatusBarNotification) {
        val isLive =
            sbn.isOngoing || sbn.notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0
        if (isLive && sbn.key == recorderNotifKey) clearAudioRecording()
    }

    fun clearAudioRecording() {
        _audioRecordingEvent.value = null
        recorderPackage = null
        recorderNotifKey = null
    }

    fun dismissNotification(event: IslandEvent.Notification) {
        _notificationEvents.value = _notificationEvents.value.filter { it.id != event.id }
    }

    fun coalesceNotification(event: IslandEvent.Notification) {
        if (!isActiveNotification(event)) return
        val current = _notificationEvents.value.toMutableList()
        current.removeAll { it.id == event.id }
        current.add(0, event)
        _notificationEvents.value = current
    }

    fun isActiveNotification(event: IslandEvent.Notification): Boolean =
        listening && activeNotifications[event.sbn.key] === event.sbn

    fun clearTimer() {
        timerNotificationKey = null
        clearPendingTimerStop()
        _timerEvent.value = null
        timerOriginalDurationMs = 0L
    }

    fun stopTimer() {
        val event = _timerEvent.value ?: return
        val stopAction =
            event.actions.firstOrNull { it.timerControl == IslandEvent.TimerControl.STOP }
        if (stopAction != null) {
            clearPendingTimerStop()
            sendTimerAction(stopAction.action)
            return
        }
        val pauseAction =
            event.actions.firstOrNull { it.timerControl == IslandEvent.TimerControl.PAUSE }
        val key = timerNotificationKey
        if (pauseAction != null && key != null) {
            pendingStopTimerKey = key
            pendingStopTimerUntilMs = SystemClock.elapsedRealtime() + PENDING_STOP_TIMER_TIMEOUT_MS
            if (!sendTimerAction(pauseAction.action)) {
                clearPendingTimerStop()
            }
        }
    }

    private fun clearPendingTimerStop() {
        pendingStopTimerKey = null
        pendingStopTimerUntilMs = 0L
    }

    private fun sendTimerAction(action: Notification.Action): Boolean {
        val pi = action.actionIntent ?: return false
        return try {
            val options =
                ActivityOptions.makeBasic().apply {
                    pendingIntentBackgroundActivityStartMode =
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                }
            pi.send(context, 0, null, null, null, null, options.toBundle())
            true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to send timer action", e)
            false
        }
    }

    fun clearStopwatch() {
        stopwatchNotificationKey = null
        _stopwatchEvent.value = null
    }

    fun clearAlarm() {
        alarmNotificationKey = null
        _alarmEvent.value = null
    }

    fun clearCall(key: String) {
        _callEvents.value = _callEvents.value.filter { it.sbn.key != key }
    }

    private fun handleTimer(
        sbn: StatusBarNotification,
        extras: Bundle,
        actionLabels: List<String> = emptyList(),
        actionIntents: List<String> = emptyList(),
    ) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val actions = extractTimerActions(sbn)
        val pendingKey = pendingStopTimerKey
        if (pendingKey != null) {
            if (nowElapsed > pendingStopTimerUntilMs || pendingKey != sbn.key) {
                clearPendingTimerStop()
            } else {
                val stopAction =
                    actions.firstOrNull { it.timerControl == IslandEvent.TimerControl.STOP }
                if (stopAction != null) {
                    clearPendingTimerStop()
                    if (sendTimerAction(stopAction.action)) return
                } else if (actions.any { it.timerControl == IslandEvent.TimerControl.RESUME }) {
                    clearPendingTimerStop()
                }
            }
        }

        val label = extras.getString("android.title") ?: context.getString(R.string.ax_dynamic_bar_timer)
        val icon =
            try {
                context.packageManager.getApplicationIcon(sbn.packageName)
            } catch (_: Exception) {
                null
            }

        val hasPauseIntent = actionIntents.any { it == DeskClockActions.PAUSE_TIMER }
        val hasStartIntent = actionIntents.any { it == DeskClockActions.START_TIMER }
        val isPaused = when {
            hasStartIntent -> true
            hasPauseIntent -> false
            else -> {
                val hasPauseLabel = actionLabels.any { it.contains("pause") }
                val hasResumeLabel = actionLabels.any {
                    it.contains("resume") || it.contains("play") ||
                        (it.contains("start") && !it.contains("stop"))
                }
                hasResumeLabel && !hasPauseLabel
            }
        }

        val nowWall = System.currentTimeMillis()
        val chronoBase = extractChronometerBase(sbn)
        val previous = _timerEvent.value.takeIf { timerNotificationKey == sbn.key }
        val endElapsed = chronoBase.takeIf { it > 0L }
            ?: sbn.notification.`when`.takeIf { it > nowWall }?.let { nowElapsed + it - nowWall }
            ?: previous?.endElapsedRealtimeMs
        val remaining = if (isPaused && previous?.isPaused == true) previous.remainingMs
            else endElapsed?.let { (it - nowElapsed).coerceAtLeast(0L) }
        val endTimeMs = endElapsed?.let { nowWall + it - nowElapsed } ?: 0L

        val isNewTimer = timerNotificationKey != sbn.key
        if (isNewTimer && endTimeMs > 0L) {
            timerOriginalDurationMs = (endTimeMs - System.currentTimeMillis()).coerceAtLeast(1000L)
        }
        val event =
            IslandEvent.Timer(
                owner = IslandEventOwner(sbn),
                label = label,
                endTimeMs = endTimeMs,
                endElapsedRealtimeMs = endElapsed,
                remainingMs = remaining,
                originalDurationMs = timerOriginalDurationMs,
                appIcon = icon,
                isPaused = isPaused,
                actions = actions,
            )
        timerNotificationKey = sbn.key
        _timerEvent.value = event
        onTimerEvent?.invoke(event)

        timerJob?.cancel()
        if (endTimeMs > 0L && !isPaused) {
            val remainingMs = endTimeMs - System.currentTimeMillis()
            timerJob =
                applicationScope.launch {
                    delay((remainingMs + 3_000L).coerceAtLeast(3_000L))
                    _timerEvent.value = null
                }
        }
    }

    private fun handleStopwatch(
        sbn: StatusBarNotification,
        extras: Bundle,
        actionLabels: List<String> = emptyList(),
        actionIntents: List<String> = emptyList(),
    ) {
        val label = extras.getString("android.title") ?: ""
        val icon =
            try {
                context.packageManager.getApplicationIcon(sbn.packageName)
            } catch (_: Exception) {
                null
            }

        val hasPauseIntent = actionIntents.any { it == DeskClockActions.PAUSE_STOPWATCH }
        val hasStartIntent = actionIntents.any { it == DeskClockActions.START_STOPWATCH }
        val hasLapIntent = actionIntents.any { it == DeskClockActions.LAP_STOPWATCH }
        val isRunning = when {
            hasPauseIntent || hasLapIntent -> true
            hasStartIntent -> false
            else -> actionLabels.any { it.contains("pause") || it.contains("lap") }
        }

        var startTimeMs = System.currentTimeMillis()
        val chronoBase = extractChronometerBase(sbn)
        if (chronoBase > 0L) {
            val elapsed = SystemClock.elapsedRealtime() - chronoBase
            if (elapsed > 0L) startTimeMs = System.currentTimeMillis() - elapsed
        }

        val actions = extractNotificationActions(sbn)
        val event =
            IslandEvent.Stopwatch(
                owner = IslandEventOwner(sbn),
                label = label,
                startTimeMs = startTimeMs,
                isRunning = isRunning,
                appIcon = icon,
                actions = actions,
            )
        stopwatchNotificationKey = sbn.key
        _stopwatchEvent.value = event
    }

    private fun extractChronometerBase(sbn: StatusBarNotification): Long {
        val notification = sbn.notification
        val packageContext = runCatching {
            context.createPackageContext(sbn.packageName, Context.CONTEXT_RESTRICTED)
        }.getOrDefault(context)
        sequenceOf(notification.bigContentView, notification.contentView, notification.headsUpContentView)
            .filterNotNull().forEach { remoteViews ->
                val base = runCatching {
                    findChronometer(remoteViews.apply(packageContext, FrameLayout(packageContext)))?.base
                }.getOrNull()
                if (base != null) return base
            }
        if (notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) && notification.`when` > 0L) {
            return SystemClock.elapsedRealtime() + notification.`when` - System.currentTimeMillis()
        }
        return 0L
    }

    private fun findChronometer(view: View): Chronometer? {
        if (view is Chronometer) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findChronometer(view.getChildAt(i))?.let {
                    return it
                }
            }
        }
        return null
    }

    private fun inflateCustomView(sbn: StatusBarNotification): View? {
        val notification = sbn.notification ?: return null
        val remoteViews = notification.bigContentView ?: notification.contentView ?: return null
        return runCatching {
                val packageContext =
                    context.createPackageContext(sbn.packageName, Context.CONTEXT_RESTRICTED)
                remoteViews.apply(packageContext, FrameLayout(packageContext))
            }
            .getOrNull()
    }

    private fun visibleChronometerElapsedMs(view: View): Long? =
        findChronometer(view)
            ?.takeIf { it.visibility == View.VISIBLE }
            ?.let { SystemClock.elapsedRealtime() - it.base }
            ?.takeIf { it >= 0L }

    private fun extractCustomViewActions(view: View): List<Notification.Action> {
        if (view.visibility != View.VISIBLE) return emptyList()
        val intent =
            view.getTag(com.android.internal.R.id.pending_intent_tag) as? PendingIntent
        val label = view.contentDescription ?: (view as? TextView)?.text
        val own =
            if (intent != null && !label.isNullOrBlank()) {
                listOf(Notification.Action.Builder(null as Icon?, label, intent).build())
            } else {
                emptyList()
            }
        val children =
            (view as? ViewGroup)?.let { group ->
                (0 until group.childCount).flatMap { extractCustomViewActions(group.getChildAt(it)) }
            }
        return own + children.orEmpty()
    }

    private fun recordingControl(
        intent: String,
        icon: String,
        label: String,
    ): IslandEvent.RecordingControl? =
        when {
            intent.contains("pause") -> IslandEvent.RecordingControl.PAUSE
            intent.contains("resume") -> IslandEvent.RecordingControl.RESUME
            intent.isStopKeyword() -> IslandEvent.RecordingControl.STOP
            icon.matchesMaterial(MaterialIconSet.Pause) -> IslandEvent.RecordingControl.PAUSE
            icon.matchesMaterial(MaterialIconSet.Stop) -> IslandEvent.RecordingControl.STOP
            icon.matchesMaterial(MaterialIconSet.Play) -> IslandEvent.RecordingControl.RESUME
            label.contains("pause") -> IslandEvent.RecordingControl.PAUSE
            label.contains("resume") -> IslandEvent.RecordingControl.RESUME
            label.isStopKeyword() -> IslandEvent.RecordingControl.STOP
            else -> null
        }

    private fun String.isStopKeyword(): Boolean =
        contains("stop") || contains("save") || contains("finish") || contains("done")

    private fun extractTimerActions(
        sbn: StatusBarNotification
    ): List<IslandEvent.NotificationAction> {
        val pkg = sbn.packageName.orEmpty()
        return sbn.notification
            ?.actions
            ?.filter { a -> a.remoteInputs.isNullOrEmpty() && a.actionIntent != null }
            ?.take(3)
            ?.mapNotNull { a ->
                val title = a.title ?: return@mapNotNull null
                val intent = actionIntentString(a).orEmpty()
                val control =
                    timerControlFromIntent(intent)
                        ?: timerControlFromIcon(actionIconResName(a, pkg)?.lowercase().orEmpty())
                        ?: timerControlFromLabel(title.toString().lowercase())
                IslandEvent.NotificationAction(
                    label = title,
                    action = a,
                    timerControl = control,
                )
            } ?: emptyList()
    }

    private fun timerControlFromIntent(intent: String): IslandEvent.TimerControl? =
        when {
            intent == DeskClockActions.PAUSE_TIMER -> IslandEvent.TimerControl.PAUSE
            intent == DeskClockActions.START_TIMER -> IslandEvent.TimerControl.RESUME
            intent == DeskClockActions.ADD_MINUTE_TIMER -> IslandEvent.TimerControl.ADD_MINUTE
            intent == DeskClockActions.RESET_TIMER ||
                intent == DeskClockActions.RESET_EXPIRED_TIMERS ||
                intent == DeskClockActions.RESET_UNEXPIRED_TIMERS ||
                intent == DeskClockActions.RESET_MISSED_TIMERS ||
                intent == DeskClockActions.DELETE_TIMER -> IslandEvent.TimerControl.STOP
            intent.contains("add_minute", ignoreCase = true) -> IslandEvent.TimerControl.ADD_MINUTE
            intent.contains("reset", ignoreCase = true) ||
                intent.contains("stop", ignoreCase = true) ||
                intent.contains("delete", ignoreCase = true) ||
                intent.contains("cancel", ignoreCase = true) ||
                intent.contains("dismiss", ignoreCase = true) -> IslandEvent.TimerControl.STOP
            intent.contains("pause", ignoreCase = true) -> IslandEvent.TimerControl.PAUSE
            intent.contains("resume", ignoreCase = true) ||
                (intent.contains("start", ignoreCase = true) &&
                    !intent.contains("restart", ignoreCase = true)) -> IslandEvent.TimerControl.RESUME
            else -> null
        }

    private fun timerControlFromIcon(icon: String): IslandEvent.TimerControl? =
        when {
            icon.isEmpty() -> null
            icon.contains("more_time") ||
                icon.contains("plus") ||
                icon.contains("ic_add") ||
                icon.contains("add_") -> IslandEvent.TimerControl.ADD_MINUTE
            icon.matchesMaterial(MaterialIconSet.Pause) -> IslandEvent.TimerControl.PAUSE
            icon.matchesMaterial(MaterialIconSet.Play) -> IslandEvent.TimerControl.RESUME
            icon.matchesMaterial(MaterialIconSet.Stop) ||
                icon.contains("reset") ||
                icon.contains("delete") ||
                icon.contains("close") -> IslandEvent.TimerControl.STOP
            else -> null
        }

    private fun timerControlFromLabel(label: String): IslandEvent.TimerControl? =
        when {
            label.contains("+1") ||
                label.contains("add 1") ||
                label.contains("add min") ||
                label.contains("1 min") -> IslandEvent.TimerControl.ADD_MINUTE
            label.contains("pause") -> IslandEvent.TimerControl.PAUSE
            label.contains("resume") ||
                label.contains("play") ||
                (label.contains("start") && !label.contains("restart")) ->
                IslandEvent.TimerControl.RESUME
            label.contains("stop") ||
                label.contains("reset") ||
                label.contains("delete") ||
                label.contains("cancel") ||
                label.contains("dismiss") -> IslandEvent.TimerControl.STOP
            else -> null
        }

    private fun extractNotificationActions(
        sbn: StatusBarNotification
    ): List<IslandEvent.NotificationAction> {
        return sbn.notification
            ?.actions
            ?.filter { a -> a.remoteInputs.isNullOrEmpty() && a.actionIntent != null }
            ?.take(3)
            ?.mapNotNull { a ->
                a.title?.let { IslandEvent.NotificationAction(label = it, action = a) }
            } ?: emptyList()
    }

    private fun handleAlarm(sbn: StatusBarNotification, extras: Bundle) {
        val label = extras.getString("android.title") ?: context.getString(R.string.ax_dynamic_bar_alarm)
        val isRinging = sbn.notification.category == Notification.CATEGORY_ALARM
        val icon =
            try {
                context.packageManager.getApplicationIcon(sbn.packageName)
            } catch (_: Exception) {
                null
            }
        val event =
            IslandEvent.Alarm(
                owner = IslandEventOwner(sbn),
                label = label,
                triggerTimeMs = sbn.notification.`when`,
                isRinging = isRinging,
                appIcon = icon,
            )
        alarmNotificationKey = sbn.key
        _alarmEvent.value = event
        onAlarmEvent?.invoke(event)
    }

    private fun resolveAppName(packageName: String): String =
        try {
            val ai = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(ai).toString()
        } catch (_: Exception) {
            ""
        }

    private fun handleCallNotification(
        sbn: StatusBarNotification,
        extras: Bundle,
        callInfo: CallNotificationInfo,
    ) {
        val person = extras.getParcelable(Notification.EXTRA_CALL_PERSON, Person::class.java)
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val callerName =
            if (callInfo.isLegacyTelegram) text?.takeIf { it.isNotBlank() } ?: title
            else title ?: person?.name?.toString()
        val number = if (callInfo.isLegacyTelegram) null else text
        val callerPhoto =
            try {
                sbn.notification?.getLargeIcon()?.loadDrawable(context)
                    ?: person?.icon?.loadDrawable(context)
            } catch (_: Exception) {
                null
            }

        val allActions = sbn.notification?.actions ?: emptyArray()
        val actions =
            allActions
                .filter { a -> a.remoteInputs.isNullOrEmpty() && a.actionIntent != null }
                .take(3)
                .mapNotNull { a ->
                    a.title?.let { IslandEvent.NotificationAction(label = it, action = a) }
                }

        val callType = if (callInfo.isIncoming) "Phone:incoming" else "Phone:active"

        val icon =
            try {
                context.packageManager.getApplicationIcon(sbn.packageName)
            } catch (_: Exception) {
                null
            }

        val callWhen = sbn.notification?.`when` ?: 0L
        val previousCall = _callEvents.value.firstOrNull { it.sbn.key == sbn.key }
        val callStart = when {
            callType == "Phone:incoming" -> 0L
            callWhen > 0L && extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) -> callWhen
            previousCall?.callType == callType -> previousCall.callStartTimeMs
            else -> 0L
        }

        val event =
            IslandEvent.Call(
                sbn = sbn,
                callerName = callerName,
                number = number,
                appIcon = icon,
                callerPhoto = callerPhoto,
                callType = callType,
                callStartTimeMs = callStart,
                actions = actions,
                createdAt = previousCall?.takeIf { it.callType == callType }?.createdAt
                    ?: System.currentTimeMillis(),
            )

        val current = _callEvents.value.toMutableList()
        current.removeAll { it.sbn.key == sbn.key }
        current.add(0, event)
        _callEvents.value = current
    }

    private fun actionIconResName(action: Notification.Action, pkg: String): String? {
        val icon = action.getIcon() ?: return null
        val resId = try { icon.resId } catch (_: Exception) { 0 }
        if (resId == 0) return null
        return try {
            context.packageManager.getResourcesForApplication(pkg).getResourceEntryName(resId)
        } catch (_: Exception) {
            null
        }
    }

    private fun actionIntentString(action: Notification.Action): String? {
        val pi = action.actionIntent ?: return null
        return try {
            pi.intent?.action
        } catch (_: Exception) {
            null
        }
    }

    private fun parseRecorderElapsedMs(extras: Bundle): Long? {
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return null
        val match = Regex("""(\d+):(\d+)(?::(\d+))?""").find(text) ?: return null
        val a = match.groupValues[1].toLongOrNull() ?: return null
        val b = match.groupValues[2].toLongOrNull() ?: return null
        val c = match.groupValues[3].toLongOrNull()
        val secs = if (c != null) a * 3600 + b * 60 + c else a * 60 + b
        return secs * 1000L
    }

    private enum class MaterialIconSet(val patterns: List<String>) {
        Play(listOf("play_arrow", "media_play", "play_circle", "play")),
        Pause(listOf("pause_circle", "media_pause", "pause")),
        Stop(listOf("stop_circle", "media_stop", "stop")),
    }

    private object DeskClockActions {
        private const val PREFIX = "com.android.deskclock.action."
        const val START_TIMER = PREFIX + "START_TIMER"
        const val PAUSE_TIMER = PREFIX + "PAUSE_TIMER"
        const val RESET_TIMER = PREFIX + "RESET_TIMER"
        const val RESET_EXPIRED_TIMERS = PREFIX + "RESET_EXPIRED_TIMERS"
        const val RESET_UNEXPIRED_TIMERS = PREFIX + "RESET_UNEXPIRED_TIMERS"
        const val RESET_MISSED_TIMERS = PREFIX + "RESET_MISSED_TIMERS"
        const val DELETE_TIMER = PREFIX + "DELETE_TIMER"
        const val ADD_MINUTE_TIMER = PREFIX + "ADD_MINUTE_TIMER"
        const val SHOW_TIMER = PREFIX + "SHOW_TIMER"
        const val START_STOPWATCH = PREFIX + "START_STOPWATCH"
        const val PAUSE_STOPWATCH = PREFIX + "PAUSE_STOPWATCH"
        const val RESET_STOPWATCH = PREFIX + "RESET_STOPWATCH"
        const val LAP_STOPWATCH = PREFIX + "LAP_STOPWATCH"
        const val SHOW_STOPWATCH = PREFIX + "SHOW_STOPWATCH"
        const val ALARM_SNOOZE = "com.android.deskclock.ALARM_SNOOZE"
        const val ALARM_DISMISS = "com.android.deskclock.ALARM_DISMISS"
    }

    private fun String.matchesMaterial(set: MaterialIconSet): Boolean =
        set.patterns.any { this.contains(it) }

    private fun isPromotable(sbn: StatusBarNotification, extras: Bundle): Boolean {
        val notification = sbn.notification ?: return false

        if (notification.flags and Notification.FLAG_PROMOTED_ONGOING != 0) return true

        return notification.hasPromotableCharacteristics()
    }

    private fun handlePromotedOngoing(
        sbn: StatusBarNotification,
        extras: Bundle,
        pkg: String,
        liveType: LiveActivityType? = null,
    ) {
        val shortCritical =
            try {
                sbn.notification?.shortCriticalText?.toString()
                    ?: extras.getCharSequence("android.shortCriticalText")?.toString().orEmpty()
            } catch (_: Exception) {
                extras.getCharSequence("android.shortCriticalText")?.toString().orEmpty()
            }
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val appName = resolveAppName(pkg)
        val icon = loadNotificationIcon(sbn, pkg)

        val actions = extractNotificationActions(sbn)

        val progressRaw = extras.getInt("android.progress", -1)
        val progressMax = extras.getInt("android.progressMax", 0)
        val indeterminate = extras.getBoolean("android.progressIndeterminate", false)
        val progress =
            if (progressRaw >= 0 && progressMax > 0)
                (progressRaw.toFloat() / progressMax.toFloat()).coerceIn(0f, 1f)
            else -1f

        val event =
            IslandEvent.PromotedOngoing(
                shortText = shortCritical,
                title = title,
                text = text,
                appName = appName,
                appIcon = icon,
                sbn = sbn,
                actions = actions,
                progress = progress,
                isIndeterminate = indeterminate,
                live =
                    liveType?.let {
                        LiveActivityExtractor.extract(
                            context = context,
                            sbn = sbn,
                            type = it,
                            shortText = shortCritical,
                            appName = appName,
                            progress = progress.takeIf { value -> value >= 0f && !indeterminate },
                            indeterminate = indeterminate,
                        )
                    },
            )

        val current = _promotedOngoingEvents.value.toMutableList()
        current.removeAll { it.sbn.key == sbn.key }
        current.add(0, event)
        _promotedOngoingEvents.value = current
    }

    fun clearPromotedOngoing(key: String) {
        val current = _promotedOngoingEvents.value
        if (current.any { it.sbn.key == key }) {
            _promotedOngoingEvents.value = current.filter { it.sbn.key != key }
        }
    }

    fun clearSportsEvent(key: String) {
        _sportsEvents.value = _sportsEvents.value.filter { it.key != key }
    }

    fun clearNowPlaying() {
        _nowPlayingEvent.value = null
    }

    private fun handleNowPlaying(sbn: StatusBarNotification, extras: Bundle) {
        val title = extras.getCharSequence("android.title")?.toString() ?: return
        val byMatch = Regex("""(.+?)\s+by\s+(.+)""", RegexOption.IGNORE_CASE).find(title)
        val dashParts = if (byMatch == null) title.split(" - ", " – ", limit = 2) else null
        val songTitle: String
        val artist: String
        when {
            byMatch != null -> {
                songTitle = byMatch.groupValues[1].trim()
                artist = byMatch.groupValues[2].trim()
            }
            dashParts != null && dashParts.size == 2 -> {
                songTitle = dashParts[0].trim()
                artist = dashParts[1].trim()
            }
            else -> {
                songTitle = title
                artist = ""
            }
        }

        val allActions = sbn.notification?.actions ?: emptyArray()
        val notifActions = allActions.mapNotNull { a ->
            a.title?.let { IslandEvent.NotificationAction(label = it, action = a) }
        }
        val appIcon = loadNotificationIcon(sbn, sbn.packageName)

        _nowPlayingEvent.value = IslandEvent.NowPlaying(
            songTitle = songTitle,
            artist = artist,
            key = sbn.key,
            sbn = sbn,
            appIcon = appIcon,
            actions = notifActions,
        )
    }

    private fun handleSportsScore(
        sbn: StatusBarNotification,
        extras: Bundle,
        forceCapture: Boolean = false,
    ): Boolean {
        val title = extras.getCharSequence("android.title")?.toString() ?: return false
        val text = extras.getCharSequence("android.text")?.toString() ?: ""

        val allFields = listOf(title.trim(), text.trim())
        val scoreMatch = allFields.firstNotNullOfOrNull { SCORE_PATTERN.find(it) }

        var team1Name: String
        var team2Name: String
        var score1 = ""
        var score2 = ""

        if (scoreMatch != null) {
            team1Name = scoreMatch.groupValues[1].trim()
            score1 = scoreMatch.groupValues[2]
            score2 = scoreMatch.groupValues[3]
            team2Name = scoreMatch.groupValues[4].trim()
                .replace(Regex("""\s*[·•|].*"""), "")
        } else {
            val combined = "$title $text"
            val vsMatch = VS_PATTERN.find(combined)
            if (vsMatch != null) {
                team1Name = vsMatch.groupValues[1].trim()
                    .replace(Regex("""^.*[·•|]\s*"""), "")
                team2Name = vsMatch.groupValues[2].trim()
                    .replace(Regex("""\s*[·•|].*$"""), "")
            } else if (forceCapture) {
                val parts = text.split("·", "•", "|", " - ", " – ")
                    .map { it.trim() }.filter { it.isNotEmpty() }
                if (parts.size >= 2) {
                    team1Name = parts[0]
                    team2Name = parts[1]
                } else {
                    team1Name = text.ifEmpty { title }
                    team2Name = ""
                }
            } else {
                return false
            }
        }

        val isOngoing = sbn.isOngoing
        val status = when {
            score1.isNotEmpty() && !isOngoing -> IslandEvent.GameStatus.FINAL
            score1.isNotEmpty() && isOngoing -> IslandEvent.GameStatus.LIVE
            isOngoing -> IslandEvent.GameStatus.PRE_GAME
            else -> IslandEvent.GameStatus.FINAL
        }

        var statusDetail = ""
        if (score1.isNotEmpty()) {
            val shortCritical = try {
                sbn.notification?.shortCriticalText?.toString()
                    ?: extras.getCharSequence("android.shortCriticalText")?.toString().orEmpty()
            } catch (_: Exception) {
                extras.getCharSequence("android.shortCriticalText")?.toString().orEmpty()
            }
            statusDetail = shortCritical
                .replace(score1, "").replace(score2, "")
                .replace("-", "").replace("–", "").replace(":", "")
                .trim()
        }

        val allText = "$title · $text"
        val league = allText.split("·", "•", "|")
            .map { it.trim() }
            .firstOrNull { part ->
                part.length in 2..30 &&
                    !part.any { it.isDigit() } &&
                    part != team1Name && part != team2Name
            } ?: ""

        val commentary = extras.getCharSequence("android.bigText")?.toString()
            ?: extras.getString("android.subText") ?: ""

        val appIcon = loadNotificationIcon(sbn, sbn.packageName)

        val event = IslandEvent.Sports(
            team1Name = team1Name,
            team2Name = team2Name,
            score1 = score1,
            score2 = score2,
            status = status,
            statusDetail = statusDetail,
            league = league,
            commentary = commentary,
            key = sbn.key,
            sbn = sbn,
            appIcon = appIcon,
        )

        val current = _sportsEvents.value.toMutableList()
        current.removeAll { it.key == sbn.key }
        current.add(0, event)
        _sportsEvents.value = current
        return true
    }

    private fun extractNotificationImage(extras: Bundle, sbn: StatusBarNotification): Drawable? {
        try {
            extras.getParcelable(Notification.EXTRA_PICTURE_ICON, Icon::class.java)
                ?.loadDrawable(context)?.let { return it }
        } catch (_: Exception) {}

        try {
            extras.getParcelable(Notification.EXTRA_PICTURE, Bitmap::class.java)
                ?.let { return BitmapDrawable(context.resources, it) }
        } catch (_: Exception) {}

        return null
    }

    private fun loadNotificationIcon(sbn: StatusBarNotification, pkg: String): Drawable? {
        return try {
            sbn.notification?.smallIcon?.loadDrawable(context)
        } catch (_: Exception) {
            null
        }
            ?: try {
                context.packageManager.getApplicationIcon(pkg)
            } catch (_: Exception) {
                null
            }
    }
}
