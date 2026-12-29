/* SPDX-License-Identifier: Apache-2.0 */
package com.android.systemui.lockscreen

import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.res.R
import com.android.systemui.settings.UserTracker
import com.android.systemui.statusbar.NotificationLockscreenUserManager
import com.android.systemui.statusbar.StatusBarState
import com.android.systemui.statusbar.SysuiStatusBarStateController
import com.android.systemui.statusbar.connectivity.NetworkController
import com.android.systemui.statusbar.notification.collection.NotifPipeline
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.collection.notifcollection.NotifCollectionListener
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoBatteryState
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoConnection
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoStatusModel
import com.android.systemui.statusbar.pipeline.duo.ui.viewmodel.DuoStatusViewModel
import com.android.systemui.statusbar.policy.BluetoothController
import com.android.systemui.statusbar.policy.FlashlightController
import com.android.systemui.statusbar.policy.HotspotController
import com.android.systemui.statusbar.policy.KeyguardStateController
import com.android.systemui.util.ProgressImageView
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.lunaris.clockmaker.ClockJellySettings
import org.lunaris.extrainfowidgets.ExtraInfoCatalog
import org.lunaris.extrainfowidgets.ExtraInfoFreeformLayout
import org.lunaris.extrainfowidgets.ExtraInfoFreeformView
import org.lunaris.extrainfowidgets.ExtraInfoGridView
import org.lunaris.extrainfowidgets.ExtraInfoLayout
import org.lunaris.extrainfowidgets.InfoAppearance
import org.lunaris.extrainfowidgets.InfoBackground
import org.lunaris.extrainfowidgets.InfoData
import org.lunaris.extrainfowidgets.InfoDuoBatteryState
import org.lunaris.extrainfowidgets.InfoDuoConnection
import org.lunaris.extrainfowidgets.InfoDuoStatus
import org.lunaris.extrainfowidgets.InfoWidgetJellyAnimator

class ExtraInfoWidgetsController
@Inject
constructor(
    @Application private val applicationScope: CoroutineScope,
    private val users: UserTracker,
    private val status: SysuiStatusBarStateController,
    private val notifications: NotifPipeline,
    private val privacy: NotificationLockscreenUserManager,
    private val starter: ActivityStarter,
    private val bluetooth: BluetoothController,
    private val flashlight: FlashlightController,
    private val hotspot: HotspotController,
    private val network: NetworkController,
    private val keyguardStateController: KeyguardStateController,
    private val duoStatusViewModel: DuoStatusViewModel,
) {
    fun createView(context: Context, freeform: ExtraInfoFreeformView): View =
        Container(context, freeform)

    fun setClockSmallFraction(view: View?, fraction: Float, animate: Boolean) {
        (view as? Container)?.setClockSmallFraction(fraction, animate)
    }

    fun setClockSmall(view: View?, small: Boolean, animate: Boolean) {
        (view as? Container)?.setClockSmall(small, animate)
    }

    private inner class Container(context: Context, private val freeform: ExtraInfoFreeformView) :
        FrameLayout(context) {
        private val main = Handler(Looper.getMainLooper())
        private val legacy =
            LayoutInflater.from(context).inflate(R.layout.keyguard_info_widgets, this, false)
        private val extra = ExtraInfoGridView(context)
        private val catalog = ExtraInfoCatalog.load(context)
        private var source: ExtraInfoDataSource? = null
        private var sourceKey: String? = null
        private var data = InfoData()
        private var enabled = false
        private var independent = false
        private var showOnAod = true
        private var jellyEnabled = true
        private var attached = false
        private var switchingUser = false
        private var tileKinds = emptySet<String>()
        private var showsNotifications = false
        private var showsDuo = false
        private var duoJob: Job? = null
        private var duoModel: DuoStatusModel? = null
        private var lastDozeAmount = 0f
        private val keyguardCallback =
            object : KeyguardStateController.Callback {
                override fun onKeyguardFadingAwayChanged() {
                    updateJellySuppression()
                    applyDozeAmount()
                }

                override fun onKeyguardGoingAwayChanged() {
                    updateJellySuppression()
                    applyDozeAmount()
                }
            }
        private val settings =
            object : ContentObserver(main) {
                override fun onChange(selfChange: Boolean) {
                    updateSettings()
                }
            }
        private val userCallback =
            object : UserTracker.Callback {
                override fun onBeforeUserSwitching(newUser: Int) {
                    switchingUser = true
                    resetJelly()
                    updateJellySuppression()
                    stopDuo()
                    source?.stop()
                    source = null
                    sourceKey = null
                    data = InfoData()
                    extra.data = data
                    freeform.data = data
                    freeform.contentVisible = false
                    visibility = GONE
                }

                override fun onUserChanged(newUser: Int, userContext: Context) {
                    switchingUser = false
                    stopDuo()
                    source?.stop()
                    source = null
                    sourceKey = null
                    data = InfoData()
                    updateSettings()
                }
            }
        private val privacyCallback =
            NotificationLockscreenUserManager.NotificationStateChangedListener {
                main.post { if (attached) render() }
            }
        private val statusCallback =
            object : StatusBarStateController.StateListener {
                override fun onDozingChanged(dozing: Boolean) {
                    if (dozing) resetJelly()
                    updateSettings()
                }

                override fun onDozeAmountChanged(linear: Float, eased: Float) {
                    val amount = if (eased.isFinite()) eased.coerceIn(0f, 1f) else 0f
                    val previous = lastDozeAmount
                    lastDozeAmount = amount
                    updateGlassBlur(amount)
                    applyDozeAmount()
                    if (status.isDozing || amount > previous) {
                        resetJelly()
                    } else if (
                        previous > InfoWidgetJellyAnimator.AOD_WAKE_THRESHOLD &&
                            amount <= InfoWidgetJellyAnimator.AOD_WAKE_THRESHOLD
                    ) {
                        playWakeJelly()
                    }
                }

                override fun onStateChanged(newState: Int) {
                    updateJellySuppression()
                    syncDuo()
                    updateAwake()
                    render()
                }
            }
        private val notificationCallback =
            object : NotifCollectionListener {
                override fun onEntryAdded(entry: NotificationEntry) {
                    main.post { if (attached) render() }
                }

                override fun onEntryRemoved(entry: NotificationEntry, reason: Int) {
                    main.post { if (attached) render() }
                }

                override fun onEntryUpdated(entry: NotificationEntry) {
                    main.post { if (attached) render() }
                }
            }
        private val torchCallback =
            object : FlashlightController.FlashlightListener {
                override fun onFlashlightChanged(enabled: Boolean) {
                    main.post { if (attached) render() }
                }

                override fun onFlashlightError() {
                    main.post { if (attached) render() }
                }

                override fun onFlashlightAvailabilityChanged(available: Boolean) {
                    main.post { if (attached) render() }
                }
            }

        private val bluetoothCallback =
            object : BluetoothController.Callback {
                override fun onBluetoothStateChange(enabled: Boolean) {
                    main.post { if (attached) refreshBluetooth() }
                }

                override fun onBluetoothDevicesChanged() {
                    main.post { if (attached) refreshBluetooth() }
                }
            }

        private val ringerReceiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (enabled && ("RINGER" in tileKinds || "DND" in tileKinds)) {
                        main.post { if (attached) render() }
                    }
                }
            }

        private fun isDuoActive(): Boolean =
            attached &&
                enabled &&
                showsDuo &&
                !switchingUser &&
                !users.isUserSwitching &&
                (if (status.isDozing) showOnAod else status.state == StatusBarState.KEYGUARD)

        private fun refreshBluetooth() {
            if ("BLUETOOTH" in tileKinds || isDuoActive()) render()
            source?.refreshBluetooth()
        }

        private fun stopDuo(clearModel: Boolean = true) {
            duoJob?.cancel()
            duoJob = null
            if (clearModel) duoModel = null
        }

        private fun syncDuo() {
            if (!enabled || !showsDuo) {
                stopDuo(clearModel = true)
                return
            }
            if (!isDuoActive()) {
                stopDuo(clearModel = false)
                return
            }
            if (duoJob?.isActive == true) return
            duoJob =
                applicationScope.launch {
                    duoStatusViewModel.liveRingStatus.collect { model ->
                        main.post {
                            if (isDuoActive() && duoModel != model) {
                                duoModel = model
                                render()
                            }
                        }
                    }
                }
        }

        init {
            clipChildren = false
            clipToPadding = false
            addView(legacy, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(
                extra,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (12 * resources.displayMetrics.density).toInt()
                },
            )
            extra.onAction = ::performAction
            freeform.contentVisible = false
        }

        fun setClockSmallFraction(fraction: Float, animate: Boolean) {
            freeform.setClockSmallFraction(fraction, animate)
            extra.setClockSmallFraction(fraction, animate)
        }

        fun setClockSmall(small: Boolean, animate: Boolean) {
            freeform.setClockSmall(small, animate)
            extra.setClockSmall(small, animate)
        }

        private fun isJellySuppressed(): Boolean =
            !attached ||
                !enabled ||
                !jellyEnabled ||
                switchingUser ||
                users.isUserSwitching ||
                status.isDozing ||
                status.state != StatusBarState.KEYGUARD ||
                isKeyguardLeaving()

        private fun isKeyguardLeaving(): Boolean =
            keyguardStateController.isKeyguardFadingAway ||
                keyguardStateController.isKeyguardGoingAway

        private fun applyDozeAmount() {
            val amount =
                if (!showOnAod && isKeyguardLeaving()) maxOf(lastDozeAmount, extra.dozeAmount)
                else lastDozeAmount
            extra.dozeAmount = amount
            freeform.dozeAmount = amount
        }

        private fun updateJellySuppression() {
            val suppressed = isJellySuppressed()
            extra.jellySuppressed = suppressed
            freeform.jellySuppressed = suppressed
        }

        private fun resetJelly() {
            extra.resetJelly()
            freeform.resetJelly()
        }

        private fun playWakeJelly() {
            if (isJellySuppressed()) return
            if (independent) freeform.playAodWakeJelly() else extra.playAodWakeJelly()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            attached = true
            lastDozeAmount = status.interpolatedDozeAmount.coerceIn(0f, 1f)
            extra.dozeAmount = lastDozeAmount
            freeform.dozeAmount = lastDozeAmount
            freeform.onAction = ::performAction
            freeform.onVisibilityChanged = { if (attached) updateAwake() }
            switchingUser = users.isUserSwitching
            KEYS.forEach {
                context.contentResolver.registerContentObserver(
                    Settings.System.getUriFor(it),
                    false,
                    settings,
                    UserHandle.USER_ALL,
                )
            }
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(ClockJellySettings.ENABLED),
                false,
                settings,
                UserHandle.USER_ALL,
            )
            users.addCallback(userCallback, context.mainExecutor)
            status.addCallback(statusCallback)
            keyguardStateController.addCallback(keyguardCallback)
            notifications.addCollectionListener(notificationCallback)
            privacy.addNotificationStateChangedListener(privacyCallback)
            flashlight.addCallback(torchCallback)
            bluetooth.addCallback(bluetoothCallback)
            context.registerReceiver(
                ringerReceiver,
                IntentFilter().apply {
                    addAction(AudioManager.INTERNAL_RINGER_MODE_CHANGED_ACTION)
                    addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
                    addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
                },
                Context.RECEIVER_EXPORTED,
            )
            updateSettings()
        }

        override fun onDetachedFromWindow() {
            attached = false
            resetJelly()
            updateJellySuppression()
            stopDuo()
            freeform.contentVisible = false
            freeform.onAction = null
            freeform.onVisibilityChanged = null
            source?.stop()
            source = null
            sourceKey = null
            context.contentResolver.unregisterContentObserver(settings)
            users.removeCallback(userCallback)
            status.removeCallback(statusCallback)
            keyguardStateController.removeCallback(keyguardCallback)
            notifications.removeCollectionListener(notificationCallback)
            privacy.removeNotificationStateChangedListener(privacyCallback)
            flashlight.removeCallback(torchCallback)
            bluetooth.removeCallback(bluetoothCallback)
            runCatching { context.unregisterReceiver(ringerReceiver) }
            main.removeCallbacksAndMessages(null)
            super.onDetachedFromWindow()
        }

        override fun onVisibilityAggregated(isVisible: Boolean) {
            super.onVisibilityAggregated(isVisible)
            if (attached) updateAwake()
        }

        private fun integer(key: String, default: Int) =
            Settings.System.getIntForUser(context.contentResolver, key, default, users.userId)

        private fun string(key: String) =
            Settings.System.getStringForUser(context.contentResolver, key, users.userId)

        private fun updateSettings() {
            if (!attached || switchingUser) return
            updateGlassBlur(status.interpolatedDozeAmount)
            enabled = integer(ExtraInfoLayout.ENABLED, 0) == 1
            independent = integer(ExtraInfoFreeformLayout.MODE, 0) == 1
            showOnAod = integer(ExtraInfoLayout.SHOW_ON_AOD, 1) == 1
            jellyEnabled =
                Settings.Secure.getIntForUser(
                    context.contentResolver,
                    ClockJellySettings.ENABLED,
                    1,
                    users.userId,
                ) != 0
            extra.showOnAod = showOnAod
            freeform.showOnAod = showOnAod
            val oldEnabled = integer("lockscreen_info_widgets_enabled", 0) == 1
            val layout = ExtraInfoLayout.parse(string(ExtraInfoLayout.LAYOUT), catalog)
            val floating =
                ExtraInfoFreeformLayout.parse(
                    string(ExtraInfoFreeformLayout.LAYOUT),
                    catalog,
                    layout,
                )
            val smallFloating =
                if (integer(ExtraInfoFreeformLayout.SMALL_MODE, 0) == 1)
                    ExtraInfoFreeformLayout.parse(
                        string(ExtraInfoFreeformLayout.SMALL_LAYOUT),
                        catalog,
                        floating,
                    )
                else null
            val selectedIds =
                if (independent)
                    (floating.widgets + smallFloating?.widgets.orEmpty()).map { it.id }.distinct()
                else layout.rows.flatten()
            val selected = catalog.filter { it.id in selectedIds }
            val layers =
                selected.flatMap { widget ->
                    val array = widget.design.getJSONArray("layers")
                    (0 until array.length()).map { array.getJSONObject(it) }
                }
            tileKinds =
                layers
                    .flatMap { layer ->
                        when (val tile = layer.optString("tile")) {
                            "" -> emptyList()
                            "RINGER_SLIDER" -> listOf("RINGER", "DND")
                            else -> if (tile.startsWith("MEDIA")) emptyList() else listOf(tile)
                        }
                    }
                    .toSet()
            showsNotifications = layers.any { it.optString("type").startsWith("NOTIFICATION_") }
            showsDuo = layers.any { it.optString("type") == "DUO_STATUS" }
            extra.selection = layout
            freeform.selection = if (enabled && independent) floating else ExtraInfoFreeformLayout()
            freeform.smallSelection = smallFloating.takeIf { enabled && independent }
            extra.appearance =
                InfoAppearance(
                    string("lockscreen_widgets_color_mode") ?: "default",
                    integer("lockscreen_widgets_custom_color", -1),
                    integer("lockscreen_widgets_transparency", 100),
                    integer(ExtraInfoLayout.BLUR, 0) == 1,
                    status.isDozing && showOnAod,
                    backgroundStyle = InfoBackground.style(string(InfoBackground.SETTING)),
                    glassStyle = InfoBackground.glass(string(InfoBackground.GLASS_SETTING)),
                    userId = users.userId,
                )
            freeform.appearance = extra.appearance
            listOf(
                    R.id.battery_progress,
                    R.id.memory_progress,
                    R.id.temperature_progress,
                    R.id.volume_progress,
                )
                .forEach { legacy.findViewById<ProgressImageView>(it)?.refreshSettings() }
            legacy.visibility = if (oldEnabled && !enabled) VISIBLE else GONE
            extra.visibility = if (enabled && !independent) VISIBLE else GONE
            visibility =
                if ((enabled && !independent && selected.isNotEmpty()) || (!enabled && oldEnabled))
                    VISIBLE
                else GONE
            val key =
                if (enabled && selected.isNotEmpty())
                    "${users.userId}:${selectedIds.sorted().joinToString()}"
                else null
            if (sourceKey != key) {
                source?.stop()
                source = null
                sourceKey = key
                data = InfoData()
                if (key != null) {
                    val sourceUser = users.userId
                    source =
                        ExtraInfoDataSource(
                                users.userContext,
                                users.userId,
                                selected,
                                bluetooth,
                            ) { snapshot ->
                                if (
                                    !switchingUser &&
                                        !users.isUserSwitching &&
                                        sourceUser == users.userId
                                ) {
                                    val lyricsOnly =
                                        data != snapshot &&
                                            data ==
                                                snapshot.copy(
                                                    lyrics = data.lyrics,
                                                    lyricLine = data.lyricLine,
                                                    lyricNext = data.lyricNext,
                                                )
                                    data = snapshot
                                    if (lyricsOnly) renderLyrics() else render()
                                }
                            }
                            .also { it.start() }
                }
            }
            syncDuo()
            updateJellySuppression()
            updateAwake()
            render()
        }

        private fun updateGlassBlur(dozeAmount: Float) {
            val amount = 1f - dozeAmount.coerceIn(0f, 1f)
            extra.glassBlurAmount = amount
            freeform.glassBlurAmount = amount
        }

        private fun updateAwake() {
            source?.setAwake(
                (if (independent) freeform.isShown else isShown) &&
                    status.state == StatusBarState.KEYGUARD &&
                    !status.isDozing
            )
        }

        private fun render() {
            freeform.contentVisible =
                attached &&
                    enabled &&
                    independent &&
                    !switchingUser &&
                    !users.isUserSwitching &&
                    freeform.hasContent &&
                    (status.state == StatusBarState.KEYGUARD || status.isDozing)
            if (!attached || !enabled || switchingUser || users.isUserSwitching) return
            val user = users.userId
            val userContext = users.userContext
            val tiles =
                tileKinds.associateWith { tile ->
                    runCatching {
                            when (tile) {
                                "WIFI" ->
                                    if (
                                        userContext
                                            .getSystemService(WifiManager::class.java)
                                            ?.isWifiEnabled == true
                                    )
                                        1
                                    else 0
                                "BLUETOOTH" -> if (bluetooth.isBluetoothEnabled) 1 else 0
                                "FLASHLIGHT" -> if (flashlight.isEnabled) 1 else 0
                                "HOTSPOT" -> if (hotspot.isHotspotEnabled) 1 else 0
                                "MOBILE_DATA" ->
                                    if (network.mobileDataController.isMobileDataEnabled) 1 else 0
                                "RINGER" ->
                                    when (
                                        userContext
                                            .getSystemService(AudioManager::class.java)
                                            ?.ringerModeInternal
                                    ) {
                                        AudioManager.RINGER_MODE_NORMAL -> 1
                                        AudioManager.RINGER_MODE_VIBRATE -> 2
                                        else -> 0
                                    }
                                "DND" ->
                                    when (
                                        userContext
                                            .getSystemService(NotificationManager::class.java)
                                            ?.currentInterruptionFilter
                                    ) {
                                        null,
                                        NotificationManager.INTERRUPTION_FILTER_UNKNOWN,
                                        NotificationManager.INTERRUPTION_FILTER_ALL -> 0
                                        else -> 1
                                    }
                                else -> 0
                            }
                        }
                        .getOrDefault(0)
                }
            val count =
                if (
                    showsNotifications &&
                        privacy.shouldShowLockscreenNotifications() &&
                        privacy.userAllowsNotificationsInPublic(user)
                )
                    notifications.allNotifs.count { entry ->
                        (entry.sbn.userId == user || entry.sbn.userId == UserHandle.USER_ALL) &&
                            (entry.sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) ==
                                0 &&
                            entry.sbn.notification.visibility != Notification.VISIBILITY_SECRET
                    }
                else 0
            val private =
                !privacy.isLockscreenPublicMode(user) ||
                    privacy.userAllowsPrivateNotificationsInPublic(user)
            val duo =
                if (showsDuo) {
                    val model = duoModel
                    val btEnabled = bluetooth.isBluetoothEnabled
                    val btConnected = btEnabled && bluetooth.isBluetoothConnected
                    InfoDuoStatus(
                        batteryLevel = model?.batteryLevel ?: data.battery,
                        batteryState =
                            when (model?.batteryState) {
                                DuoBatteryState.Charging -> InfoDuoBatteryState.CHARGING
                                DuoBatteryState.PowerSave -> InfoDuoBatteryState.POWER_SAVE
                                DuoBatteryState.Low -> InfoDuoBatteryState.LOW
                                DuoBatteryState.Normal -> InfoDuoBatteryState.NORMAL
                                null ->
                                    if (data.charging) InfoDuoBatteryState.CHARGING
                                    else InfoDuoBatteryState.NORMAL
                            },
                        connection =
                            when (val conn = model?.connection) {
                                is DuoConnection.Wifi ->
                                    InfoDuoConnection.Wifi(conn.level, conn.isValidated)
                                is DuoConnection.Mobile -> InfoDuoConnection.Mobile(conn.label)
                                DuoConnection.Ethernet -> InfoDuoConnection.Ethernet
                                DuoConnection.Airplane -> InfoDuoConnection.Airplane
                                DuoConnection.Sos -> InfoDuoConnection.Sos
                                DuoConnection.Disconnected,
                                null -> InfoDuoConnection.Disconnected
                            },
                        signalDots = model?.signalDots,
                        bluetoothEnabled = btEnabled,
                        bluetoothConnected = btConnected,
                        description = model?.networkDescription.orEmpty(),
                    )
                } else null
            val snapshot =
                data.copy(
                    tiles = tiles,
                    notifications = count,
                    eventTitle = data.eventTitle.takeIf { private },
                    eventTime = data.eventTime.takeIf { private },
                    duo = duo,
                )
            extra.data = snapshot
            freeform.data = snapshot
        }

        private fun renderLyrics() {
            if (!attached || !enabled || switchingUser || users.isUserSwitching) return
            val snapshot =
                extra.data.copy(
                    lyrics = data.lyrics,
                    lyricLine = data.lyricLine,
                    lyricNext = data.lyricNext,
                )
            extra.data = snapshot
            freeform.data = snapshot
        }

        private fun performAction(action: String) {
            if (!enabled || status.isDozing || switchingUser || users.isUserSwitching) return
            if (action.startsWith("MEDIA")) {
                source?.mediaAction(action)
                return
            }
            if (action == "FLASHLIGHT") {
                flashlight.setFlashlight(!flashlight.isEnabled)
                return
            }
            if (action.startsWith("RINGER_")) {
                runCatching {
                    val userContext = users.userContext
                    when (action) {
                        "RINGER_SILENT" ->
                            userContext
                                .getSystemService(AudioManager::class.java)
                                ?.ringerModeInternal = AudioManager.RINGER_MODE_SILENT
                        "RINGER_VIBRATE" ->
                            userContext
                                .getSystemService(AudioManager::class.java)
                                ?.ringerModeInternal = AudioManager.RINGER_MODE_VIBRATE
                        "RINGER_NORMAL" ->
                            userContext
                                .getSystemService(AudioManager::class.java)
                                ?.ringerModeInternal = AudioManager.RINGER_MODE_NORMAL
                        "RINGER_DND" ->
                            userContext
                                .getSystemService(NotificationManager::class.java)
                                ?.let {
                                    it.setInterruptionFilter(
                                        if (
                                            it.currentInterruptionFilter ==
                                                NotificationManager.INTERRUPTION_FILTER_ALL
                                        )
                                            NotificationManager.INTERRUPTION_FILTER_PRIORITY
                                        else NotificationManager.INTERRUPTION_FILTER_ALL
                                    )
                                }
                    }
                }
                render()
                return
            }
            val user = users.userId
            starter.dismissKeyguardThenExecute(
                {
                    if (
                        users.userId == user &&
                            !users.isUserSwitching &&
                            integer(ExtraInfoLayout.ENABLED, 0) == 1
                    ) {
                        runCatching {
                            val userContext = users.userContext
                            when (action) {
                                "WIFI" ->
                                    network.setWifiEnabled(
                                        !userContext
                                            .getSystemService(WifiManager::class.java)
                                            .isWifiEnabled
                                    )
                                "BLUETOOTH" ->
                                    bluetooth.setBluetoothEnabled(!bluetooth.isBluetoothEnabled)
                                "HOTSPOT" -> hotspot.setHotspotEnabled(!hotspot.isHotspotEnabled)
                                "MOBILE_DATA" ->
                                    network.mobileDataController.let {
                                        it.setMobileDataEnabled(!it.isMobileDataEnabled)
                                    }
                                "RINGER" ->
                                    userContext.getSystemService(AudioManager::class.java).let {
                                        it.ringerMode =
                                            when (it.ringerMode) {
                                                AudioManager.RINGER_MODE_NORMAL ->
                                                    AudioManager.RINGER_MODE_VIBRATE
                                                AudioManager.RINGER_MODE_VIBRATE ->
                                                    AudioManager.RINGER_MODE_SILENT
                                                else -> AudioManager.RINGER_MODE_NORMAL
                                            }
                                    }
                                "DND" ->
                                    userContext
                                        .getSystemService(NotificationManager::class.java)
                                        .let {
                                            it.setInterruptionFilter(
                                                if (
                                                    it.currentInterruptionFilter ==
                                                        NotificationManager.INTERRUPTION_FILTER_ALL
                                                )
                                                    NotificationManager.INTERRUPTION_FILTER_PRIORITY
                                                else NotificationManager.INTERRUPTION_FILTER_ALL
                                            )
                                        }
                            }
                        }
                        main.postDelayed(
                            {
                                if (attached) {
                                    render()
                                    source?.refresh()
                                }
                            },
                            400,
                        )
                    }
                    false
                },
                null,
                true,
            )
        }
    }

    companion object {
        private val KEYS =
            listOf(
                ExtraInfoLayout.ENABLED,
                ExtraInfoLayout.LAYOUT,
                ExtraInfoLayout.BLUR,
                ExtraInfoLayout.SHOW_ON_AOD,
                InfoBackground.SETTING,
                InfoBackground.GLASS_SETTING,
                ExtraInfoFreeformLayout.MODE,
                ExtraInfoFreeformLayout.LAYOUT,
                ExtraInfoFreeformLayout.SMALL_MODE,
                ExtraInfoFreeformLayout.SMALL_LAYOUT,
                "lockscreen_info_widgets_enabled",
                "lockscreen_widgets_color_mode",
                "lockscreen_widgets_custom_color",
                "lockscreen_widgets_transparency",
            )
    }
}
