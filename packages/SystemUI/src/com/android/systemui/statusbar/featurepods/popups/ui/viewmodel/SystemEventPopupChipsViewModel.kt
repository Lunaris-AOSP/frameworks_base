package com.android.systemui.statusbar.featurepods.popups.ui.viewmodel

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.UserHandle
import androidx.compose.runtime.getValue
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.islandevents.data.source.AppTrackingIslandManager
import com.android.systemui.islandevents.data.source.BiometricIslandManager
import com.android.systemui.islandevents.data.source.ConnectivityIslandManager
import com.android.systemui.islandevents.data.source.NotificationIslandManager
import com.android.systemui.islandevents.data.source.SmartspaceIslandManager
import com.android.systemui.islandevents.data.source.SystemIslandManager
import com.android.systemui.islandevents.model.IslandEvent
import com.android.systemui.islandevents.model.RecordingState
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.lifecycle.Hydrator
import com.android.systemui.settings.UserTracker
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.statusbar.NotificationLockscreenUserManager
import com.android.systemui.statusbar.featurepods.popups.data.repository.DynamicIslandStateRepository
import com.android.systemui.statusbar.featurepods.popups.shared.DynamicIslandFeatureSettings
import com.android.systemui.statusbar.featurepods.popups.shared.SystemEventFeature
import com.android.systemui.statusbar.featurepods.popups.shared.SystemEventFeature.*
import com.android.systemui.statusbar.featurepods.popups.ui.model.ChargingDetailModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipModel
import com.android.systemui.statusbar.policy.domain.interactor.ZenModeInteractor
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import java.util.concurrent.Executor
import javax.inject.Provider
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Owns an isolated session of the shared sources, never the AxDynamicBar UI/interactor. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SystemEventPopupChipsViewModel
@AssistedInject
constructor(
    @Application private val context: Context,
    private val systemProvider: Provider<SystemIslandManager>,
    private val connectivityProvider: Provider<ConnectivityIslandManager>,
    private val biometricProvider: Provider<BiometricIslandManager>,
    private val notificationsProvider: Provider<NotificationIslandManager>,
    private val smartspaceProvider: Provider<SmartspaceIslandManager>,
    private val appTrackingProvider: Provider<AppTrackingIslandManager>,
    private val zenModeInteractor: ZenModeInteractor,
    private val shadeInteractor: ShadeInteractor,
    private val dynamicIslandStateRepository: DynamicIslandStateRepository,
    private val mapper: SystemEventPopupMapper,
    private val userTracker: UserTracker,
    private val lockscreenUserManager: NotificationLockscreenUserManager,
) : ExclusiveActivatable() {
    private val hydrator = Hydrator("SystemEventPopupChipsViewModel")

    private val users = callbackFlow {
        val callback =
            object : UserTracker.Callback {
                override fun onUserChanged(newUser: Int, userContext: Context) {
                    trySend(newUser)
                }
            }
        userTracker.addCallback(callback, Executor { it.run() })
        trySend(userTracker.userId)
        awaitClose { userTracker.removeCallback(callback) }
    }

    private fun chargingDetails(): Flow<List<ChargingDetailModel>> =
        callbackFlow {
                val receiver =
                    object : BroadcastReceiver() {
                        override fun onReceive(context: Context, intent: Intent) {
                            if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                                trySend(mapper.toChargingDetails(intent))
                            }
                        }
                    }
                val stickyIntent =
                    context.registerReceiver(
                        receiver,
                        IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                        Context.RECEIVER_NOT_EXPORTED,
                    )
                trySend(stickyIntent?.let(mapper::toChargingDetails).orEmpty())
                awaitClose { context.unregisterReceiver(receiver) }
            }
            .distinctUntilChanged()

    val chips: List<PopupChipModel.Shown> by
        hydrator.hydratedStateOf(
            traceName = "systemEventChips",
            initialValue = emptyList(),
            source =
                users.flatMapLatest {
                    DynamicIslandFeatureSettings.observeDynamicIslandEnabled(context)
                        .distinctUntilChanged()
                        .flatMapLatest { enabled -> if (enabled) events() else flowOf(emptyList()) }
                        .onStart { emit(emptyList()) }
                },
        )

    private fun events(): Flow<List<PopupChipModel.Shown>> = channelFlow {
        val system = systemProvider.get()
        val connectivity = connectivityProvider.get()
        val biometric = biometricProvider.get()
        val notifications = notificationsProvider.get()
        val smartspace = smartspaceProvider.get()
        val appTracking = appTrackingProvider.get()

        val features = SystemEventFeature.values().toList()
        val enabledFeatures =
            combine(
                    features.map { feature ->
                        DynamicIslandFeatureSettings.observeDynamicIslandFeatureEnabled(
                            context,
                            feature.settingKey,
                            defaultValue = false,
                        )
                    }
                ) { enabled ->
                    features.filterIndexed { index, _ -> enabled[index] }.toSet()
                }
                .distinctUntilChanged()
                .stateIn(this, SharingStarted.Eagerly, emptySet())

        val chargingDetailsFlow =
            enabledFeatures
                .map { BATTERY in it }
                .distinctUntilChanged()
                .flatMapLatest { enabled ->
                    if (enabled) chargingDetails() else flowOf(emptyList())
                }

        val expiryJobs = mutableMapOf<String, Job>()
        fun expire(event: IslandEvent, duration: Long, clear: () -> Unit) {
            launch {
                expiryJobs.remove(event.id)?.cancel()
                expiryJobs[event.id] = launch {
                    delay(duration)
                    clear()
                    expiryJobs.remove(event.id)
                }
            }
        }
        val dndEvent = MutableStateFlow<IslandEvent.DoNotDisturb?>(null)
        fun expireDnd() =
            expire(IslandEvent.DoNotDisturb, 2_500L) { dndEvent.value = null }
        system.storageNamespace = "_dynamic_island_${userTracker.userId}"
        system.persistWhilePluggedIn = true
        system.onRingerChanged = { event -> expire(event, 2_500L, system::clearRinger) }
        biometric.onBiometricUnlock = { event -> expire(event, 10_000L, biometric::clear) }
        notifications.updateVisibleNotifications = true
        notifications.detectLiveActivities = true
        notifications.canAlert = dynamicIslandStateRepository::canAlert
        notifications.acceptNotification = { sbn ->
            sbn.userId == UserHandle.USER_ALL || lockscreenUserManager.isCurrentProfile(sbn.userId)
        }

        notifications.onNotificationPosted = { event ->
            val previous = notifications.notificationEvents.value.firstOrNull { it.id == event.id }
            if (
                NOTIFICATIONS in enabledFeatures.value &&
                    NotificationIslandManager.isPresentedAsAlert(event.sbn)
            ) {
                val update =
                    if (
                        previous != null && (event.progress >= 0 || event.isProgressIndeterminate)
                    ) {
                        event.copy(createdAt = previous.createdAt)
                    } else event
                notifications.coalesceNotification(update)
            }
            if (event.progress < 0 && !event.isProgressIndeterminate) {
                expire(event, 35_000L) { notifications.dismissNotification(event) }
            } else {
                launch { expiryJobs.remove(event.id)?.cancel() }
            }
        }
        val connectivityEvents =
            combine(
                system.chargingEvent,
                system.ringerEvent,
                connectivity.bluetoothEvent,
                connectivity.hotspotEvent,
                dndEvent,
            ) { battery, ringer, bluetooth, hotspot, dnd ->
                listOfNotNull(battery, ringer, bluetooth, hotspot, dnd)
            }
        val statusEvents =
            combine(
                connectivity.vpnEvent,
                biometric.biometricEvent,
                notifications.timerEvent,
                notifications.audioRecordingEvent,
                appTracking.appSwitchEvent,
            ) { vpn, unlock, timer, recording, recentApps ->
                listOfNotNull(vpn, unlock, timer, recording, recentApps)
            }
        val notificationEvents =
            combine(
                notifications.callEvents,
                notifications.notificationEvents,
                notifications.promotedOngoingEvents,
                notifications.nowPlayingEvent,
                smartspace.nowPlayingEvent,
            ) { calls, alerts, ongoing, nowPlaying, recognized ->
                calls +
                    alerts.filter { alert -> calls.none { it.sbn.key == alert.sbn.key } } +
                    ongoing +
                    listOfNotNull(recognized ?: nowPlaying)
            }
        try {
            launch(start = CoroutineStart.UNDISPATCHED) {
                notifications.audioRecordingEvent.collect { event ->
                    if (event?.state == RecordingState.SAVED) {
                        expire(event, 5_000L, notifications::clearAudioRecording)
                    }
                }
            }
            launch {
                enabledFeatures
                    .map { RINGER in it }
                    .distinctUntilChanged()
                    .flatMapLatest { enabled ->
                        if (enabled) {
                            zenModeInteractor.dndMode
                                .mapNotNull { it?.isActive }
                                .distinctUntilChanged()
                                .drop(1)
                        } else flowOf(false)
                    }
                    .collectLatest { active ->
                        expiryJobs.remove(IslandEvent.DoNotDisturb.id)?.cancel()
                        dndEvent.value = if (active) IslandEvent.DoNotDisturb else null
                        if (active) {
                            shadeInteractor.anyExpansion.first { it <= 0f }
                            expireDnd()
                        }
                    }
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
                combine(
                        connectivityEvents,
                        statusEvents,
                        notificationEvents,
                        enabledFeatures,
                        chargingDetailsFlow,
                    ) { a, b, c, enabled, details ->
                        (a + b + c)
                            .filter { SystemEventFeature.forEvent(it) in enabled }
                            .sorted() to details
                    }
                    .collect { (events, details) ->
                        val notificationCounts =
                            events.filterIsInstance<IslandEvent.Notification>()
                                .groupBy { it.sbn.packageName to it.sbn.userId }
                                .mapValues { (_, list) ->
                                    list.sumOf { it.sbn.notification.number.coerceAtLeast(1) }
                                }
                        send(
                            events.mapNotNull { event ->
                                mapper
                                    .toChip(
                                        event,
                                        connectivity::disconnectBluetooth,
                                        system::setRingerMode,
                                        {
                                            zenModeInteractor.dndMode.value?.let(
                                                zenModeInteractor::deactivateMode
                                            )
                                        },
                                        appTracking::switchToApp,
                                        appTracking::killApp,
                                        stopTimer = notifications::stopTimer,
                                        notificationCount =
                                            if (event is IslandEvent.Notification) {
                                                notificationCounts.getValue(
                                                    event.sbn.packageName to event.sbn.userId
                                                )
                                            } else 0,
                                        chargingDetails = details,
                                    )
                                    ?.let { chip ->
                                        fun expireNotification() {
                                            if (
                                                event is IslandEvent.Notification &&
                                                    event.progress < 0 &&
                                                    !event.isProgressIndeterminate
                                            ) {
                                                expire(event, 30_000L) {
                                                    if (
                                                        notifications.notificationEvents.value.any {
                                                            it.id == event.id &&
                                                                it.createdAt == event.createdAt
                                                        }
                                                    )
                                                        notifications.dismissNotification(event)
                                                }
                                            }
                                        }
                                        chip.copy(
                                            dismissNotification =
                                                if (event is IslandEvent.Notification)
                                                    ({
                                                        expiryJobs.remove(event.id)?.cancel()
                                                        notifications.dismissNotification(event)
                                                    })
                                                else null,
                                            onAutoPopupShown = {
                                                if (event is IslandEvent.BiometricUnlock)
                                                    expire(
                                                        event,
                                                        chip.autoPopupDurationMs,
                                                        biometric::clear,
                                                    )
                                            },
                                            onPopupShown = {
                                                if (
                                                    event is IslandEvent.Notification ||
                                                        event is IslandEvent.DoNotDisturb
                                                )
                                                    launch { expiryJobs.remove(event.id)?.cancel() }
                                            },
                                            onPopupHidden = {
                                                if (event is IslandEvent.DoNotDisturb) expireDnd()
                                                else expireNotification()
                                            },
                                        )
                                    }
                            }
                        )
                    }
            }
            launch {
                enabledFeatures.collect { enabled ->
                    if (BATTERY in enabled) system.startCharging() else system.stopCharging()
                    if (RINGER in enabled) system.startRinger() else system.stopRinger()
                    if (BLUETOOTH in enabled) connectivity.startBluetooth()
                    else connectivity.stopBluetooth()
                    if (HOTSPOT in enabled) connectivity.startHotspot()
                    else connectivity.stopHotspot()
                    if (VPN in enabled) connectivity.startVpn() else connectivity.stopVpn()
                    if (UNLOCK in enabled) biometric.startListening() else biometric.stopListening()
                    if (NOW_PLAYING in enabled) smartspace.startListening()
                    else smartspace.stopListening()
                    if (RECENT_APPS in enabled) appTracking.startListening()
                    else appTracking.stopListening()

                    val notificationTypes = enabled.mapNotNull { it.notificationType }.toSet()
                    notifications.disabledTypes =
                        setOf("alarm", "stopwatch", "sports") +
                            (features.mapNotNull { it.notificationType }.toSet() -
                                notificationTypes)
                    if (notificationTypes.isNotEmpty()) notifications.startListening()
                    else notifications.stopListening()
                }
            }
            awaitCancellation()
        } finally {
            expiryJobs.values.forEach { it.cancel() }
            system.onChargingStarted = null
            system.onRingerChanged = null
            biometric.onBiometricUnlock = null
            notifications.onNotificationPosted = null
            system.stopCharging()
            system.stopRinger()
            connectivity.stopBluetooth()
            connectivity.stopHotspot()
            connectivity.stopVpn()
            biometric.stopListening()
            notifications.stopListening()
            smartspace.stopListening()
            appTracking.stopListening()
        }
    }

    override suspend fun onActivated(): Nothing = hydrator.activate()

    @AssistedFactory
    interface Factory {
        fun create(): SystemEventPopupChipsViewModel
    }
}
