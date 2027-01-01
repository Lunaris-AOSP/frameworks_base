/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.statusbar.featurepods.popups.ui.viewmodel

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import com.android.internal.util.lunaris.LunarisBarSettings
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.res.R
import com.android.systemui.settings.UserTracker
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.statusbar.featurepods.alarm.ui.viewmodel.AlarmPopupChipViewModel
import com.android.systemui.statusbar.featurepods.av.ui.viewmodel.AvControlsChipViewModel
import com.android.systemui.statusbar.featurepods.flashlight.ui.viewmodel.FlashlightPopupChipViewModel
import com.android.systemui.statusbar.featurepods.info.ui.viewmodel.InfoPopupChipsViewModel
import com.android.systemui.statusbar.featurepods.livescore.ui.viewmodel.LiveScorePopupChipViewModel
import com.android.systemui.statusbar.featurepods.media.ui.viewmodel.MediaControlChipViewModel
import com.android.systemui.statusbar.featurepods.popups.StatusBarPopupChips
import com.android.systemui.statusbar.featurepods.popups.data.repository.DynamicIslandState
import com.android.systemui.islandevents.data.ForegroundApp
import com.android.systemui.islandevents.data.observeForegroundApp
import com.android.systemui.statusbar.featurepods.popups.domain.interactor.PopupChipPrivacyInteractor
import com.android.systemui.statusbar.featurepods.popups.domain.interactor.PopupChipVisibility
import com.android.systemui.statusbar.featurepods.popups.shared.DynamicIslandFeatureSettings.CALLS
import com.android.systemui.statusbar.featurepods.popups.shared.DynamicIslandFeatureSettings.HIDE_NOTIFICATION_CONTENT_ON_LOCKSCREEN
import com.android.systemui.statusbar.featurepods.popups.shared.DynamicIslandFeatureSettings.LOCKSCREEN
import com.android.systemui.statusbar.featurepods.popups.shared.DynamicIslandFeatureSettings.NOTIFICATIONS
import com.android.systemui.statusbar.featurepods.popups.shared.DynamicIslandFeatureSettings.observeDynamicIslandEnabled
import com.android.systemui.statusbar.featurepods.popups.shared.DynamicIslandFeatureSettings.readDynamicIslandEnabled
import com.android.systemui.statusbar.featurepods.popups.shared.DynamicIslandFeatureSettings.readDynamicIslandFeatureEnabled
import com.android.systemui.statusbar.featurepods.popups.ui.compose.observeLunarisBarState
import com.android.systemui.statusbar.featurepods.popups.ui.compose.readLunarisBarState
import com.android.systemui.statusbar.featurepods.popups.ui.model.ChipIcon
import com.android.systemui.statusbar.featurepods.popups.ui.model.LUNARIS_BAR_HOME_CARD_ID
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipId
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupContentModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.SystemEventKind
import com.android.systemui.statusbar.featurepods.popups.ui.model.dismissalKey
import com.android.systemui.statusbar.featurepods.popups.ui.model.isAmbientPopup
import com.android.systemui.statusbar.featurepods.popups.ui.model.isNotificationPopup
import com.android.systemui.statusbar.featurepods.popups.ui.model.isRecentAppsPopup
import com.android.systemui.statusbar.featurepods.popups.ui.model.isUrgent
import com.android.systemui.statusbar.featurepods.popups.ui.model.isWeatherAlertPopup
import com.android.systemui.statusbar.featurepods.popups.ui.model.redacted
import com.android.systemui.statusbar.featurepods.popups.ui.model.sourceAppName
import com.android.systemui.statusbar.featurepods.popups.ui.model.withoutCalendarEntries
import com.android.systemui.statusbar.featurepods.popups.ui.model.withoutContent
import com.android.systemui.statusbar.featurepods.screenrecord.ui.viewmodel.ScreenRecordPopupChipViewModel
import com.android.systemui.statusbar.featurepods.sharescreen.ui.viewmodel.ShareScreenPrivacyIndicatorViewModel
import com.android.systemui.statusbar.featurepods.stopwatch.ui.viewmodel.StopwatchPopupChipViewModel
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * View model deciding which system process chips to show in the status bar. Emits a list of
 * PopupChipModels.
 */
class StatusBarPopupChipsViewModel
@AssistedInject
constructor(
    @Application private val context: Context,
    private val keyguardTransitionInteractor: KeyguardTransitionInteractor,
    private val shadeInteractor: ShadeInteractor,
    private val userTracker: UserTracker,
    private val privacyInteractor: PopupChipPrivacyInteractor,
    systemEventChipsFactory: SystemEventPopupChipsViewModel.Factory,
    infoChipsFactory: InfoPopupChipsViewModel.Factory,
    mediaControlChipFactory: MediaControlChipViewModel.Factory,
    screenRecordChipFactory: ScreenRecordPopupChipViewModel.Factory,
    liveScoreChipFactory: LiveScorePopupChipViewModel.Factory,
    flashlightChipFactory: FlashlightPopupChipViewModel.Factory,
    stopwatchChipFactory: StopwatchPopupChipViewModel.Factory,
    alarmChipFactory: AlarmPopupChipViewModel.Factory,
    avControlsChipFactory: AvControlsChipViewModel.Factory,
    shareScreenPrivacyIndicatorFactory: ShareScreenPrivacyIndicatorViewModel.Factory,
) : ExclusiveActivatable() {

    private val systemEventChips by lazy { systemEventChipsFactory.create() }
    private val infoChips by lazy { infoChipsFactory.create() }
    private val mediaControlChip by lazy { mediaControlChipFactory.create() }
    private val screenRecordChip by lazy { screenRecordChipFactory.create() }
    private val liveScoreChip by lazy { liveScoreChipFactory.create() }
    private val flashlightChip by lazy { flashlightChipFactory.create() }
    private val stopwatchChip by lazy { stopwatchChipFactory.create() }
    private val alarmChip by lazy { alarmChipFactory.create() }
    private val avControlsChip by lazy { avControlsChipFactory.create() }
    private val shareScreenPrivacyIndicator by lazy { shareScreenPrivacyIndicatorFactory.create() }
    private var isDynamicIslandEnabled by mutableStateOf(readDynamicIslandEnabled(context))
    private var foregroundApp by mutableStateOf<ForegroundApp?>(null)
    private var previousForegroundApp by mutableStateOf<ForegroundApp?>(null)
    private var mediaHiddenAfterPause by mutableStateOf(false)
    private var lunarisBarState by mutableStateOf(readLunarisBarState(context))
    private var isCallsEnabled by
        mutableStateOf(context.contentResolver.readDynamicIslandFeatureEnabled(CALLS, false))
    private var isNotificationsEnabled by
        mutableStateOf(
            context.contentResolver.readDynamicIslandFeatureEnabled(NOTIFICATIONS, false)
        )
    private var isLockscreenEnabled by
        mutableStateOf(
            context.contentResolver.readDynamicIslandFeatureEnabled(
                LOCKSCREEN,
                defaultValue = false,
            )
        )
    private var hideNotificationContentOnLockscreen by
        mutableStateOf(
            context.contentResolver.readDynamicIslandFeatureEnabled(
                HIDE_NOTIFICATION_CONTENT_ON_LOCKSCREEN,
                defaultValue = true,
            )
        )
    private val dynamicIslandObserver =
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                isDynamicIslandEnabled = readDynamicIslandEnabled(context)
                isCallsEnabled =
                    context.contentResolver.readDynamicIslandFeatureEnabled(CALLS, false)
                isNotificationsEnabled =
                    context.contentResolver.readDynamicIslandFeatureEnabled(NOTIFICATIONS, false)
                isLockscreenEnabled =
                    context.contentResolver.readDynamicIslandFeatureEnabled(
                        LOCKSCREEN,
                        defaultValue = false,
                    )
                hideNotificationContentOnLockscreen =
                    context.contentResolver.readDynamicIslandFeatureEnabled(
                        HIDE_NOTIFICATION_CONTENT_ON_LOCKSCREEN,
                        defaultValue = true,
                    )
                if (
                    !isDynamicIslandEnabled ||
                        (isLocked && !isLockscreenEnabled) ||
                        currentShownPopupChipId?.let(::isContentHidden) == true
                ) {
                    hidePopupForSystem()
                }
            }
        }
    private val userChangedCallback =
        object : UserTracker.Callback {
            override fun onUserChanged(newUser: Int, userContext: Context) {
                suspendedWeatherAlertId = null
                showPopup(null)
                foregroundApp = null
                previousForegroundApp = null
                dismissedChips = emptyMap()
                dynamicIslandObserver.onChange(false)
            }
        }

    private var isOnLockscreen by
        mutableStateOf(
            keyguardTransitionInteractor.currentKeyguardState.value == KeyguardState.LOCKSCREEN
        )
    var isShadeVisible by
        mutableStateOf(
            (shadeInteractor.isAnyExpanded.value && !isOnLockscreen) ||
                shadeInteractor.anyExpansion.value > 0f ||
                shadeInteractor.isUserInteracting.value
        )
        private set
    var isStatusBarVisible by mutableStateOf(true)
        internal set
    private var isReadyForAutoPopup by mutableStateOf(false)
    private var autoPopupJob: Job? = null

    private var isKeyguardShowing by mutableStateOf(privacyInteractor.isKeyguardShowing)
    private var privacyRevision by mutableIntStateOf(0)

    private val isLocked: Boolean
        get() = isOnLockscreen || (isKeyguardShowing && !isReadyForAutoPopup)

    private val chipVisibilities: Map<PopupChipId, PopupChipVisibility> by
        derivedStateOf(structuralEqualityPolicy()) {
            privacyRevision
            val locked = isLocked
            val hideContent = locked && hideNotificationContentOnLockscreen
            (systemEventChips.chips + candidateEventChips).associate {
                it.chipId to privacyInteractor.visibilityOf(it, locked, hideContent)
            }
        }

    private fun protect(chip: PopupChipModel.Shown): PopupChipModel.Shown? =
        when (chipVisibilities[chip.chipId] ?: PopupChipVisibility.Full) {
            PopupChipVisibility.Full ->
                if (isLocked && hideNotificationContentOnLockscreen) chip.withoutCalendarEntries()
                else chip
            PopupChipVisibility.Redacted ->
                chip.redacted(context.getString(R.string.liquid_island_contents_hidden))
            PopupChipVisibility.IconOnly ->
                chip.withoutContent(
                    contentDescription =
                        chip.notificationCount?.coerceAtLeast(1)?.let { count ->
                            context.resources.getQuantityString(
                                R.plurals.lunaris_bar_notification_count_a11y,
                                count,
                                count,
                            )
                        } ?: chip.sourceAppName
                )
            PopupChipVisibility.Hidden -> null
        }

    private fun isContentHidden(id: PopupChipId): Boolean =
        when (chipVisibilities[id]) {
            PopupChipVisibility.IconOnly,
            PopupChipVisibility.Hidden -> true
            else -> false
        }

    private fun showPopup(
        id: PopupChipId?,
        isConnectAnimation: Boolean = false,
        isStacked: Boolean = false,
    ) {
        if (
            id != null &&
                (!isDynamicIslandEnabled ||
                    isShadeVisible ||
                    (isLocked && !isLockscreenEnabled) ||
                    isContentHidden(id))
        ) {
            return
        }
        autoPopupJob?.cancel()
        autoPopupJob = null
        if (currentShownPopupChipId != id) {
            replyingNotificationPopupId = null
            touchedNotificationPopupId = null
            expandedNotificationPopupId = null
            systemEventChips.chips
                .firstOrNull { it.chipId == currentShownPopupChipId }
                ?.onPopupHidden
                ?.invoke()
        }
        val isStandalone =
            id != null &&
                (systemEventChips.chips.any {
                    it.chipId == id &&
                        (isConnectAnimation ||
                            it.popupContent.isNotificationPopup ||
                            (it.popupContent as? PopupContentModel.SystemEvent)?.kind ==
                                SystemEventKind.Unlock)
                } ||
                    infoChips.chips.any {
                        it.chipId == id && it.popupContent.isWeatherAlertPopup
                    })
        if (id != null && suspendedWeatherAlertId == id) {
            suspendedWeatherAlertId = null
        }
        currentShownPopupChipId = id
        currentShownPopupIsStandalone = isStandalone
        currentShownPopupIsStacked = isStacked && id != null && !isStandalone
        currentShownPopupIsConnectAnimation = isConnectAnimation
        systemEventChips.chips.firstOrNull { it.chipId == id }?.onPopupShown?.invoke()
    }

    private fun isWeatherAlertChip(id: PopupChipId?): Boolean =
        id != null &&
            infoChips.chips.any { it.chipId == id && it.popupContent.isWeatherAlertPopup }

    private fun hidePopupForSystem() {
        if (isWeatherAlertChip(currentShownPopupChipId)) {
            suspendedWeatherAlertId = currentShownPopupChipId
        }
        showPopup(null)
    }

    private val resolvedSettings: LunarisBarSettings by derivedStateOf {
        lunarisBarState.settings.forScreen(
            lunarisBarState.screenWidth,
            lunarisBarState.screenHeight,
        )
    }

    private fun nextStackablePopupId(): PopupChipId? {
        val isStacked = resolvedSettings.isStackedCompact || currentShownPopupIsStacked
        if (!isStacked || currentShownPopupIsStandalone) return null
        return visiblePopupChips
            .firstOrNull { chip ->
                chip.chipId != currentShownPopupChipId &&
                    !chip.popupContent.isNotificationPopup &&
                    (chip.popupContent as? PopupContentModel.SystemEvent)?.kind !=
                        SystemEventKind.Unlock &&
                    !(chip.popupContent == PopupContentModel.None &&
                        chip.chipId is PopupChipId.SystemEvent)
            }
            ?.chipId
    }

    private var currentShownPopupChipId by mutableStateOf<PopupChipId?>(null)
    private var suspendedWeatherAlertId by mutableStateOf<PopupChipId?>(null)
    private var currentShownPopupIsStandalone by mutableStateOf(false)
    private var currentShownPopupIsStacked by mutableStateOf(false)
    private var currentShownPopupIsConnectAnimation by mutableStateOf(false)

    private fun canPlayConnectAnimation(chip: PopupChipModel.Shown): Boolean {
        val connectedAt = chip.autoPopupRequest ?: return false
        return (currentShownPopupChipId == null || currentShownPopupIsConnectAnimation) &&
            !resolvedSettings.isReducedMotion &&
            SystemClock.elapsedRealtime() - connectedAt <= CONNECT_ANIMATION_MAX_AGE_MS
    }

    private var replyingNotificationPopupId by mutableStateOf<PopupChipId?>(null)
    private var touchedNotificationPopupId by mutableStateOf<PopupChipId?>(null)
    private var expandedNotificationPopupId by mutableStateOf<PopupChipId?>(null)

    private val incomingPopupChipBundle: PopupChipBundle by derivedStateOf {
        PopupChipBundle(
            media = mediaControlChip.chip,
            screenRecord = screenRecordChip.chip,
            liveScore = liveScoreChip.chip,
            flashlight = flashlightChip.chip,
            stopwatch = stopwatchChip.chip,
            alarm = alarmChip.chip,
            privacy = avControlsChip.chip,
            shareScreen = shareScreenPrivacyIndicator.chip,
        )
    }

    private var dismissedChips by mutableStateOf<Map<PopupChipId, Any>>(emptyMap())

    private fun isDismissed(chip: PopupChipModel.Shown): Boolean {
        val key = dismissedChips[chip.chipId] ?: return false
        return !chip.isUrgent && key == chip.dismissalKey
    }

    private fun dismissChip(chip: PopupChipModel.Shown) {
        if (chip.isUrgent) return
        val key = chip.dismissalKey ?: return
        dismissedChips = dismissedChips + (chip.chipId to key)
        if (suspendedWeatherAlertId == chip.chipId) {
            suspendedWeatherAlertId = null
        }
        (chip.popupContent as? PopupContentModel.Info)?.onDismissAlert?.invoke()
        if (currentShownPopupChipId == chip.chipId) {
            showPopup(nextStackablePopupId(), isStacked = currentShownPopupIsStacked)
        }
    }

    private fun activeDismissals(): Map<PopupChipId, Any> {
        if (dismissedChips.isEmpty()) return dismissedChips
        val bundle = incomingPopupChipBundle
        val activeKeys = buildMap<PopupChipId, Any?> {
            listOf(
                    bundle.media,
                    bundle.screenRecord,
                    bundle.liveScore,
                    bundle.flashlight,
                    bundle.stopwatch,
                    bundle.alarm,
                )
                .filterIsInstance<PopupChipModel.Shown>()
                .plus(systemEventChips.chips)
                .plus(infoChips.chips)
                .forEach { put(it.chipId, it.dismissalKey) }
            resolvedSettings.cards
                .filter { it.isEnabled }
                .forEach { put(PopupChipId.Utility(it.id), it) }
        }
        return dismissedChips.filter { (id, key) -> activeKeys[id] == key }
    }

    val shownPopupChips: List<PopupChipModel.Shown>
        get() = if (isOnLockscreen) emptyList() else availablePopupChips

    val mediaTransitionChip: PopupChipModel.Shown? by derivedStateOf {
        if (!isDynamicIslandEnabled || !isReadyForAutoPopup || isOnLockscreen || isShadeVisible) {
            return@derivedStateOf null
        }
        val settings = resolvedSettings
        if (settings.isReducedMotion || !settings.enabled("media_mini", true)) {
            return@derivedStateOf null
        }
        val chip = mediaControlChip.chip as? PopupChipModel.Shown ?: return@derivedStateOf null
        val media =
            (chip.popupContent as? PopupContentModel.Media)?.model ?: return@derivedStateOf null
        chip.takeIf { media.isPlaying && (media.sourceUserId ?: -1) >= 0 && !isDismissed(it) }
    }

    val lockscreenPopupChips: List<PopupChipModel.Shown>
        get() = if (isOnLockscreen) availablePopupChips else emptyList()

    internal val dynamicIslandState: DynamicIslandState
        get() {
            val pillNotifications =
                if (isOnLockscreen) emptyList()
                else
                    visiblePopupChips.filter { chip ->
                        chip.popupContent.isNotificationPopup ||
                            (chip.chipId as? PopupChipId.SystemEvent)
                                ?.eventId
                                ?.startsWith("notification_") == true
                    }
            return DynamicIslandState(
                isShown = availablePopupChips.isNotEmpty(),
                canShowCalls =
                    isDynamicIslandEnabled &&
                        isCallsEnabled &&
                        !isShadeVisible &&
                        (isReadyForAutoPopup || (isOnLockscreen && isLockscreenEnabled)),
                canShowNotifications =
                    isDynamicIslandEnabled &&
                        isNotificationsEnabled &&
                        (isReadyForAutoPopup || (isOnLockscreen && isLockscreenEnabled)),
                callNotificationKeys =
                    visiblePopupChips
                        .mapNotNull { chip ->
                            (chip.chipId as? PopupChipId.SystemEvent)
                                ?.eventId
                                ?.takeIf { it.startsWith("call_") }
                                ?.removePrefix("call_")
                        }
                        .toSet(),
                isScreenRecordingShown =
                    visiblePopupChips.any { it.chipId == PopupChipId.ScreenRecord },
                notificationKeys = visiblePopupChips.mapNotNull { it.sourceNotificationKey }.toSet(),
                pillNotificationKeys =
                    pillNotifications.mapNotNull { it.sourceNotificationKey }.toSet(),
                pillNotificationGroupKeys =
                    pillNotifications.mapNotNull { it.sourceNotificationGroupKey }.toSet(),
                isScreenRecordingDismissed =
                    isDynamicIslandEnabled &&
                        (screenRecordChip.chip as? PopupChipModel.Shown)?.let(::isDismissed) ==
                            true,
                dismissedNotificationKeys =
                    if (!isDynamicIslandEnabled) emptySet()
                    else
                        systemEventChips.chips
                            .filter(::isDismissed)
                            .mapNotNull { it.sourceNotificationKey }
                            .toSet(),
            )
        }

    private fun hiddenByForeground(chip: PopupChipModel.Shown): Boolean {
        if (isOnLockscreen || chip.isUrgent) return false
        if (chip.chipId == currentShownPopupChipId && chip.popupContent.isNotificationPopup) {
            return false
        }
        return chip.isOwnedBy(foregroundApp)
    }

    private fun PopupChipModel.Shown.isOwnedBy(app: ForegroundApp?): Boolean {
        if (app == null) return false
        val media = (popupContent as? PopupContentModel.Media)?.model
        val packageName = sourcePackageName ?: media?.packageName ?: return false
        val userId = sourceUserId ?: media?.sourceUserId ?: userTracker.userId
        return packageName == app.packageName &&
            (userId == app.userId || userId == UserHandle.USER_ALL)
    }

    private val visiblePopupChips: List<PopupChipModel.Shown> by derivedStateOf {
        if (isShadeVisible) emptyList() else availablePopupChips
    }

    private val visiblePopupChipIds: Set<PopupChipId> by
        derivedStateOf(structuralEqualityPolicy()) {
            visiblePopupChips.mapTo(HashSet(visiblePopupChips.size)) { it.chipId }
        }

    private val candidateEventChips: List<PopupChipModel.Shown> by derivedStateOf {
        if (!isDynamicIslandEnabled || (isLocked && !isLockscreenEnabled)) {
            return@derivedStateOf emptyList()
        }

        val bundle = incomingPopupChipBundle
        val candidateChips =
            if (StatusBarPopupChips.isEnabled) {
                listOfNotNull(
                    bundle.media,
                    bundle.screenRecord,
                    bundle.liveScore,
                    bundle.stopwatch,
                    bundle.alarm,
                    bundle.flashlight,
                    bundle.privacy,
                    bundle.shareScreen,
                )
            } else {
                listOfNotNull(
                    bundle.media,
                    bundle.screenRecord,
                    bundle.liveScore,
                    bundle.stopwatch,
                    bundle.alarm,
                    bundle.flashlight,
                )
            }

        candidateChips.filterIsInstance<PopupChipModel.Shown>()
            .filterNot { it.chipId == PopupChipId.MediaControl && mediaHiddenAfterPause }
    }

    private fun eventChips(candidates: List<PopupChipModel.Shown>): Sequence<PopupChipModel.Shown> {
        val candidateNotificationKeys = candidates.mapNotNull { it.sourceNotificationKey }.toSet()
        return systemEventChips.chips.asSequence()
            .filterNot { it.sourceNotificationKey in candidateNotificationKeys }
            .plus(candidates)
    }

    val eventTransitionChip: PopupChipModel.Shown? by derivedStateOf {
        if (!isDynamicIslandEnabled || !isReadyForAutoPopup || isOnLockscreen ||
            isShadeVisible || resolvedSettings.isReducedMotion
        ) return@derivedStateOf null

        val foreground = foregroundApp
        val previous = previousForegroundApp
        if (foreground == null && previous == null) return@derivedStateOf null

        var previousTarget: PopupChipModel.Shown? = null
        for (chip in eventChips(candidateEventChips)) {
            if (chip.chipId == PopupChipId.MediaControl || chip.sourcePackageName == null ||
                chip.sourceUserId == null || chip.requiresFullIsland ||
                chip.popupContent.isNotificationPopup || isDismissed(chip)
            ) continue
            if (chip.isOwnedBy(foreground)) return@derivedStateOf protect(chip)
            if (previousTarget == null && chip.isOwnedBy(previous)) previousTarget = chip
        }
        previousTarget?.let(::protect)
    }

    private val availablePopupChips: List<PopupChipModel.Shown> by derivedStateOf {
        if (!isDynamicIslandEnabled || (isLocked && !isLockscreenEnabled)) {
            return@derivedStateOf emptyList()
        }
        val activeChips = eventChips(candidateEventChips.filterNot(::hiddenByForeground))
            .filterNot(::hiddenByForeground)
            .filterNot { !isReadyForAutoPopup && it.popupContent.isRecentAppsPopup }
            .distinctBy { it.sourceNotificationKey ?: it.chipId }
            .filterNot(::isDismissed)
            .toList()
        val activeInfoChips = infoChips.chips.filterNot(::isDismissed)
        val (ambientEvents, liveEvents) = activeChips.partition { it.popupContent.isAmbientPopup }
        val (ambientChips, alertChips) = activeInfoChips.partition { it.popupContent.isAmbientPopup }
        val settings = resolvedSettings
        val utilityCards =
            settings.cards
                .filter { it.isEnabled && (!isLocked || it.isAllowedOnLockscreen) }
                .ifEmpty {
                    if (
                        settings.isAlwaysVisible &&
                            !isLocked &&
                            activeChips.isEmpty() &&
                            activeInfoChips.isEmpty()
                    ) {
                        listOf(
                            LunarisBarSettings.Card.create("shortcuts", "LunarisBar")
                                .with("id", LUNARIS_BAR_HOME_CARD_ID)
                                .with(
                                    "actions",
                                    "[{\"label\":\"LunarisBar\",\"action\":\"settings\"}]",
                                )
                        )
                    } else emptyList()
                }
        val utilities =
            utilityCards.map { card ->
                PopupChipModel.Shown(
                    chipId = PopupChipId.Utility(card.id),
                    icons = listOf(ChipIcon(Icon.Resource(android.R.drawable.ic_menu_view, null))),
                    chipText = card.title,
                    contentDescription = card.title,
                    popupContent = PopupContentModel.Utility(card),
                )
            }.filterNot(::isDismissed)
        (liveEvents + alertChips + utilities + ambientChips + ambientEvents).mapNotNull { chip ->
            val content = chip.popupContent
            val shownChip = chip.copy(
                popupContent =
                    if (
                        currentShownPopupIsConnectAnimation &&
                            chip.chipId == currentShownPopupChipId &&
                            content is PopupContentModel.SystemEvent
                    ) {
                        content.copy(isConnectAnimation = true)
                    } else content,
                isPopupShown = chip.chipId == currentShownPopupChipId,
                isPopupStacked =
                    chip.chipId == currentShownPopupChipId && currentShownPopupIsStacked,
                showPopup = { showPopup(chip.chipId) },
                showStackedPopup = { showPopup(chip.chipId, isStacked = true) },
                hidePopup = {
                    if (suspendedWeatherAlertId == chip.chipId) {
                        suspendedWeatherAlertId = null
                    }
                    if (currentShownPopupChipId == chip.chipId) showPopup(null)
                },
                dismiss = { dismissChip(chip) },
                onNotificationPopupReplyChanged = { replying ->
                    if (replying && currentShownPopupChipId == chip.chipId) {
                        replyingNotificationPopupId = chip.chipId
                    } else if (!replying && replyingNotificationPopupId == chip.chipId) {
                        replyingNotificationPopupId = null
                    }
                },
                onNotificationPopupTouchChanged = { touching ->
                    if (touching && currentShownPopupChipId == chip.chipId) {
                        touchedNotificationPopupId = chip.chipId
                    } else if (!touching && touchedNotificationPopupId == chip.chipId) {
                        touchedNotificationPopupId = null
                    }
                },
                onNotificationPopupExpandedChanged = { expanded ->
                    if (expanded && currentShownPopupChipId == chip.chipId) {
                        expandedNotificationPopupId = chip.chipId
                    } else if (!expanded && expandedNotificationPopupId == chip.chipId) {
                        expandedNotificationPopupId = null
                    }
                },
            )
            protect(shownChip)
        }
    }

    override suspend fun onActivated(): Nothing {
        coroutineScope {
            launch {
                snapshotFlow { isDynamicIslandEnabled }.collectLatest { enabled ->
                    if (enabled) {
                        observeForegroundApp().collect { app ->
                            if (app != foregroundApp) {
                                foregroundApp?.let { previousForegroundApp = it }
                                foregroundApp = app
                            }
                        }
                    } else {
                        foregroundApp = null
                        previousForegroundApp = null
                    }
                }
            }
            launch { snapshotFlow { activeDismissals() }.collect { dismissedChips = it } }
            launch {
                snapshotFlow { visiblePopupChipIds }
                    .collect { ids ->
                        if (currentShownPopupChipId != null && currentShownPopupChipId !in ids)
                            showPopup(
                                nextStackablePopupId(),
                                isStacked = currentShownPopupIsStacked,
                            )
                    }
            }
            launch {
                observeLunarisBarState(context).collect { state ->
                    val previous = lunarisBarState
                    if (previous.userId != state.userId) showPopup(null)
                    lunarisBarState = state
                    if (previous.userId == state.userId) {
                        val remaining =
                            state.settings.cards
                                .filter { it.type == "widget" }
                                .map { it.widgetId }
                                .toSet()
                        val removed =
                            previous.settings.cards.filter {
                                it.type == "widget" && it.widgetId >= 0 && it.widgetId !in remaining
                            }
                        if (removed.isNotEmpty()) {
                            val userContext =
                                context.createContextAsUser(UserHandle.of(state.userId), 0)
                            val host =
                                android.appwidget.AppWidgetHost(
                                    userContext,
                                    LunarisBarSettings.WIDGET_HOST_ID,
                                )
                            removed.forEach { runCatching { host.deleteAppWidgetId(it.widgetId) } }
                        }
                    }
                    val current = currentShownPopupChipId as? PopupChipId.Utility
                    if (
                        current != null &&
                            state.settings.cards.none { it.id == current.cardId && it.isEnabled }
                    )
                        showPopup(null)
                }
            }
            context.contentResolver.registerContentObserver(
                Settings.System.getUriFor(CALLS),
                false,
                dynamicIslandObserver,
                UserHandle.USER_ALL,
            )
            context.contentResolver.registerContentObserver(
                Settings.System.getUriFor(NOTIFICATIONS),
                false,
                dynamicIslandObserver,
                UserHandle.USER_ALL,
            )
            context.contentResolver.registerContentObserver(
                Settings.System.getUriFor(LOCKSCREEN),
                false,
                dynamicIslandObserver,
                UserHandle.USER_ALL,
            )
            context.contentResolver.registerContentObserver(
                Settings.System.getUriFor(HIDE_NOTIFICATION_CONTENT_ON_LOCKSCREEN),
                false,
                dynamicIslandObserver,
                UserHandle.USER_ALL,
            )
            userTracker.addCallback(userChangedCallback, context.mainExecutor)
            dynamicIslandObserver.onChange(false)
            launch {
                observeDynamicIslandEnabled(context).collect { enabled ->
                    isDynamicIslandEnabled = enabled
                    if (!enabled) hidePopupForSystem()
                }
            }
            launch {
                combine(
                        shadeInteractor.isAnyExpanded,
                        shadeInteractor.anyExpansion.map { it > 0f }.distinctUntilChanged(),
                        shadeInteractor.isUserInteracting,
                        keyguardTransitionInteractor.isFinishedIn(KeyguardState.LOCKSCREEN),
                    ) { expanded, hasExpansion, interacting, onLockscreen ->
                        (expanded && !onLockscreen) || hasExpansion || interacting
                    }
                    .distinctUntilChanged()
                    .collect { visible ->
                        isShadeVisible = visible
                        if (visible) hidePopupForSystem()
                    }
            }
            launch {
                keyguardTransitionInteractor.isFinishedIn(KeyguardState.LOCKSCREEN).collectLatest {
                    if (isOnLockscreen != it) hidePopupForSystem()
                    isOnLockscreen = it
                }
            }
            launch {
                keyguardTransitionInteractor.isFinishedIn(KeyguardState.GONE).collectLatest {
                    isReadyForAutoPopup = it
                }
            }
            launch {
                privacyInteractor.changes.collect {
                    val showing = privacyInteractor.isKeyguardShowing
                    if (showing && !isKeyguardShowing) hidePopupForSystem()
                    isKeyguardShowing = showing
                    privacyRevision++
                }
            }
            launch {
                val consumedRequests = mutableMapOf<PopupChipId, Long>()
                snapshotFlow {
                        AutoPopupSnapshot(
                            candidates =
                                (systemEventChips.chips + infoChips.chips).map { chip ->
                                    Triple(
                                        chip,
                                        hiddenByForeground(chip),
                                        (replyingNotificationPopupId == null &&
                                            expandedNotificationPopupId == null) ||
                                            chip.chipId == replyingNotificationPopupId ||
                                            chip.chipId == expandedNotificationPopupId ||
                                            !chip.popupContent.isNotificationPopup,
                                    )
                                },
                            visibleIds = visiblePopupChipIds,
                            shownPopupId = currentShownPopupChipId,
                            suspendedAlertId = suspendedWeatherAlertId,
                            enabled = isDynamicIslandEnabled,
                            canAutoPopup =
                                (isReadyForAutoPopup || (isOnLockscreen && isLockscreenEnabled)) &&
                                    !isShadeVisible,
                        )
                    }
                    .collect { (candidates, visibleIds, shownPopupId, suspendedAlertId, enabled, canAutoPopup) ->
                        val chips = candidates.map { it.first }
                        val ids = chips.mapTo(HashSet(chips.size)) { it.chipId }
                        consumedRequests.keys.retainAll(ids)
                        if (suspendedAlertId != null && suspendedAlertId !in ids) {
                            suspendedWeatherAlertId = null
                        }
                        if (!enabled || !canAutoPopup) {
                            hidePopupForSystem()
                            return@collect
                        }
                        if (
                            currentShownPopupChipId is PopupChipId.SystemEvent &&
                                currentShownPopupChipId !in ids
                        ) {
                            showPopup(
                                nextStackablePopupId(),
                                isStacked = currentShownPopupIsStacked,
                            )
                        }
                        val shownIsWeatherAlert =
                            shownPopupId != null &&
                                chips.any {
                                    it.chipId == shownPopupId && it.popupContent.isWeatherAlertPopup
                                }
                        val requests =
                            candidates
                                .filter { it.third }
                                .map { it.first }
                                .filter { chip ->
                                    chip.autoPopupRequest != null &&
                                        consumedRequests[chip.chipId] != chip.autoPopupRequest
                                }
                        val pendingAlert =
                            suspendedWeatherAlertId?.let { pendingId ->
                                chips.firstOrNull {
                                    it.chipId == pendingId &&
                                        it.popupContent.isWeatherAlertPopup &&
                                        it.chipId in visibleIds
                                }
                            }
                        val nextChip =
                            requests.firstOrNull { request ->
                                request.chipId in visibleIds &&
                                    (!request.isBluetooth || canPlayConnectAnimation(request)) &&
                                    (!request.popupContent.isWeatherAlertPopup ||
                                        !shownIsWeatherAlert)
                            }
                                ?: pendingAlert?.takeIf { shownPopupId == null }
                        requests
                            .filter {
                                it.chipId != nextChip?.chipId &&
                                    !it.popupContent.isWeatherAlertPopup
                            }
                            .forEach { consumedRequests[it.chipId] = it.autoPopupRequest!! }
                        nextChip?.let { chip ->
                            chip.autoPopupRequest?.let { consumedRequests[chip.chipId] = it }
                            if (
                                chip.chipId != currentShownPopupChipId &&
                                    isWeatherAlertChip(currentShownPopupChipId)
                            ) {
                                suspendedWeatherAlertId = currentShownPopupChipId
                            }
                            showPopup(
                                chip.chipId,
                                isConnectAnimation = chip.isBluetooth,
                                isStacked = currentShownPopupIsStacked,
                            )
                            chip.onAutoPopupShown()
                            if (
                                chip.autoPopupDurationMs > 0L &&
                                    !chip.popupContent.isNotificationPopup
                            )
                                autoPopupJob = launch {
                                    delay(chip.autoPopupDurationMs)
                                    if (currentShownPopupChipId == chip.chipId) {
                                        showPopup(null)
                                    }
                                }
                        }
                    }
            }
            launch {
                snapshotFlow {
                        systemEventChips.chips
                            .firstOrNull {
                                it.chipId == currentShownPopupChipId &&
                                    it.chipId != replyingNotificationPopupId &&
                                    it.chipId != touchedNotificationPopupId &&
                                    it.chipId != expandedNotificationPopupId &&
                                    it.popupContent.isNotificationPopup
                            }
                            ?.let { Triple(it.chipId, it.autoPopupRequest, it.autoPopupDurationMs) }
                    }
                    .collectLatest { popup ->
                        if (popup != null && popup.third > 0L) {
                            delay(popup.third)
                            if (
                                currentShownPopupChipId == popup.first &&
                                    replyingNotificationPopupId != popup.first &&
                                    touchedNotificationPopupId != popup.first &&
                                    expandedNotificationPopupId != popup.first
                            ) {
                                showPopup(null)
                            }
                        }
                    }
            }
            launch { systemEventChips.activate() }
            launch { infoChips.activate() }
            launch { avControlsChip.activate() }
            launch { mediaControlChip.activate() }
            launch {
                snapshotFlow {
                        val media =
                            (mediaControlChip.chip as? PopupChipModel.Shown)?.popupContent
                                as? PopupContentModel.Media
                        Triple(
                            media?.model?.isPlaying,
                            lunarisBarState.settings.enabled("media_hide_paused", false),
                            lunarisBarState.settings.integer("media_hide_delay", 0, 0, 300),
                        )
                    }
                    .collectLatest { (playing, hide, seconds) ->
                        mediaHiddenAfterPause = false
                        if (playing == false && hide) {
                            delay(seconds * 1000L)
                            if (currentShownPopupChipId == PopupChipId.MediaControl) showPopup(null)
                            mediaHiddenAfterPause = true
                        }
                    }
            }
            launch { screenRecordChip.activate() }
            launch { liveScoreChip.activate() }
            launch { flashlightChip.activate() }
            launch { stopwatchChip.activate() }
            launch { alarmChip.activate() }
            launch { shareScreenPrivacyIndicator.activate() }
            try {
                awaitCancellation()
            } finally {
                showPopup(null)
                userTracker.removeCallback(userChangedCallback)
                context.contentResolver.unregisterContentObserver(dynamicIslandObserver)
            }
        }
    }

    private val PopupChipModel.Shown.isBluetooth: Boolean
        get() =
            (popupContent as? PopupContentModel.SystemEvent)?.kind == SystemEventKind.Bluetooth

    private companion object {
        const val CONNECT_ANIMATION_MAX_AGE_MS = 8_000L
    }

    private data class AutoPopupSnapshot(
        val candidates: List<Triple<PopupChipModel.Shown, Boolean, Boolean>>,
        val visibleIds: Set<PopupChipId>,
        val shownPopupId: PopupChipId?,
        val suspendedAlertId: PopupChipId?,
        val enabled: Boolean,
        val canAutoPopup: Boolean,
    )

    private data class PopupChipBundle(
        val media: PopupChipModel = PopupChipModel.Hidden(chipId = PopupChipId.MediaControl),
        val screenRecord: PopupChipModel = PopupChipModel.Hidden(chipId = PopupChipId.ScreenRecord),
        val liveScore: PopupChipModel = PopupChipModel.Hidden(chipId = PopupChipId.LiveScore),
        val flashlight: PopupChipModel = PopupChipModel.Hidden(chipId = PopupChipId.Flashlight),
        val stopwatch: PopupChipModel = PopupChipModel.Hidden(chipId = PopupChipId.Stopwatch),
        val alarm: PopupChipModel = PopupChipModel.Hidden(chipId = PopupChipId.Alarm),
        val privacy: PopupChipModel =
            PopupChipModel.Hidden(chipId = PopupChipId.AvControlsIndicator),
        val shareScreen: PopupChipModel =
            PopupChipModel.Hidden(chipId = PopupChipId.ShareScreenPrivacyIndicator),
    )

    @AssistedFactory
    interface Factory {
        fun create(): StatusBarPopupChipsViewModel
    }
}
