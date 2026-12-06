/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.liquidisland

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.annotation.MainThread
import com.android.internal.statusbar.IStatusBarService
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.keyguard.WakefulnessLifecycle
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.res.R
import com.android.systemui.settings.UserTracker
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.statusbar.NotificationClickNotifier
import com.android.systemui.statusbar.NotificationRemoteInputManager
import com.android.systemui.statusbar.StatusBarState
import com.android.systemui.statusbar.notification.NotificationActivityStarter
import com.android.systemui.statusbar.notification.collection.NotifPipeline
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.collection.notifcollection.NotifCollectionListener
import com.android.systemui.statusbar.notification.collection.render.NotificationVisibilityProvider
import com.android.systemui.statusbar.notification.row.OnUserInteractionCallback
import com.android.systemui.statusbar.policy.ConfigurationController
import com.android.systemui.statusbar.policy.KeyguardStateController
import com.android.systemui.statusbar.policy.SensitiveNotificationProtectionController
import com.android.systemui.util.kotlin.JavaAdapter
import com.axion.applocker.AxAppLockerHelper
import dagger.Lazy
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlin.math.max

@SysUISingleton
class LiquidIslandController
@Inject
constructor(
    private val context: Context,
    private val windowManager: WindowManager,
    @Main private val mainHandler: Handler,
    @Main private val mainExecutor: Executor,
    @Background private val bgExecutor: Executor,
    private val notifPipeline: NotifPipeline,
    private val shadeInteractor: ShadeInteractor,
    private val javaAdapter: JavaAdapter,
    private val statusBarStateController: StatusBarStateController,
    private val keyguardStateController: KeyguardStateController,
    private val wakefulnessLifecycle: WakefulnessLifecycle,
    private val configurationController: ConfigurationController,
    private val userTracker: UserTracker,
    private val activityStarter: Lazy<ActivityStarter>,
    private val notificationActivityStarter: Lazy<NotificationActivityStarter>,
    private val clickNotifier: NotificationClickNotifier,
    private val visibilityProvider: NotificationVisibilityProvider,
    private val userInteractionCallback: Lazy<OnUserInteractionCallback>,
    private val remoteInputManager: Lazy<NotificationRemoteInputManager>,
    private val statusBarService: IStatusBarService,
    private val sensitiveProtection: SensitiveNotificationProtectionController,
    private val appLocker: AxAppLockerHelper,
) {
    private data class Shown(val entry: NotificationEntry, val content: LiquidIslandContent)

    private data class PendingLoad(val generation: Int, val alert: Boolean)

    private val accessibilityManager = context.getSystemService(AccessibilityManager::class.java)
    private val contentFactory = LiquidIslandContentFactory(context)
    private val window = LiquidIslandWindow(windowManager)

    private var started = false
    private var config: LiquidIslandConfig? = null
    private var geometry: LiquidIslandGeometry? = null
    private var view: LiquidIslandView? = null
    private var current: Shown? = null
    private val queue = ArrayDeque<NotificationEntry>()
    private val pendingLoads = mutableMapOf<String, PendingLoad>()
    private var loadGeneration = 0
    private var shadeExpanded = false
    private var settingsObserved = false

    private var remainingTimeout = LiquidIslandConfig.NEVER
    private var timeoutDeadline = 0L
    private val timeoutRunnable = Runnable {
        timeoutDeadline = 0L
        if (isBusy()) {
            remainingTimeout = MIN_RESUMED_TIMEOUT_MS
        } else {
            remainingTimeout = LiquidIslandConfig.NEVER
            dismiss(fast = false)
        }
    }
    private val removeWindowRunnable = Runnable {
        if (current == null && pendingLoads.isEmpty()) releaseWindow()
    }

    @MainThread
    fun tryShow(entry: NotificationEntry, isPinnedByUser: Boolean): Boolean {
        if (isPinnedByUser) {
            if (current?.entry?.key == entry.key) dismiss(fast = true)
            return false
        }
        val config = readConfig()
        if (!config.enabled) return false
        start()
        if (!canShowNow() || isHiddenForGaming(config)) return false
        this.config = config
        if (!ensureWindow()) return false
        entry.setInterruption()
        load(entry, alert = true)
        return true
    }

    private fun readConfig() =
        LiquidIslandConfig.read(context.contentResolver, context.resources, userTracker.userId)

    private fun canShowNow(): Boolean {
        val wakefulness = wakefulnessLifecycle.wakefulness
        return !shadeExpanded &&
            !keyguardStateController.isShowing &&
            statusBarStateController.state == StatusBarState.SHADE &&
            !statusBarStateController.isDozing &&
            (wakefulness == WakefulnessLifecycle.WAKEFULNESS_AWAKE ||
                wakefulness == WakefulnessLifecycle.WAKEFULNESS_WAKING)
    }

    private fun isHiddenForGaming(config: LiquidIslandConfig?): Boolean =
        config?.hideWhileGaming == true &&
            Settings.Secure.getIntForUser(
                context.contentResolver,
                GAMING_MODE_ACTIVE,
                0,
                userTracker.userId,
            ) == 1

    private fun isBusy(): Boolean {
        val view = view ?: return false
        return view.isExpanded || view.activeReply != null || view.isTouching
    }

    private fun start() {
        if (started) return
        started = true
        shadeExpanded = shadeInteractor.isAnyExpanded.value
        notifPipeline.addCollectionListener(collectionListener)
        statusBarStateController.addCallback(stateListener)
        keyguardStateController.addCallback(keyguardCallback)
        wakefulnessLifecycle.addObserver(wakefulnessObserver)
        configurationController.addCallback(configurationListener)
        userTracker.addCallback(userCallback, mainExecutor)
        javaAdapter.alwaysCollectFlow(shadeInteractor.isAnyExpanded) { expanded ->
            shadeExpanded = expanded
            if (expanded) {
                queue.clear()
                dismiss(fast = true)
            }
        }
    }

    private fun ensureWindow(): Boolean {
        mainHandler.removeCallbacks(removeWindowRunnable)
        val cached = this.geometry
        val geometry =
            if (cached != null && window.isAttached) {
                cached
            } else {
                LiquidIslandGeometry.compute(windowManager, context.resources)
            }
        this.geometry = geometry
        val view = view ?: inflateView() ?: return false
        this.view = view
        view.setGeometry(geometry)
        config?.let { view.setStyle(it.style) }
        if (window.isAttached) return true
        if (!window.attach(view, geometry.compactWindowHeight)) return false
        observeSettings(true)
        return true
    }

    private fun inflateView(): LiquidIslandView? {
        val night =
            Configuration(context.resources.configuration).apply {
                uiMode =
                    (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                        Configuration.UI_MODE_NIGHT_YES
            }
        val themed =
            ContextThemeWrapper(context.createConfigurationContext(night), R.style.Theme_SystemUI)
        return try {
            (LayoutInflater.from(themed).inflate(R.layout.liquid_island, null) as LiquidIslandView)
                .also { it.callback = viewCallback }
        } catch (e: RuntimeException) {
            Log.e(TAG, "Unable to inflate liquid island", e)
            null
        }
    }

    private fun load(entry: NotificationEntry, alert: Boolean) {
        val key = entry.key
        val previous = pendingLoads[key]
        val generation = ++loadGeneration
        pendingLoads[key] = PendingLoad(generation, alert || previous?.alert == true)
        val redacted =
            sensitiveProtection.shouldProtectNotification(entry) ||
                appLocker.needsAuth(entry.sbn.packageName, entry.sbn.userId)
        bgExecutor.execute {
            val content =
                try {
                    contentFactory.create(entry, redacted)
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Unable to read notification $key", e)
                    null
                }
            mainExecutor.execute {
                val pending = pendingLoads[key]
                if (pending != null && pending.generation == generation) {
                    pendingLoads.remove(key)
                    if (content != null) present(entry, content, pending.alert)
                }
                if (current == null && pendingLoads.isEmpty()) scheduleWindowRelease()
            }
        }
    }

    private fun present(entry: NotificationEntry, content: LiquidIslandContent, alert: Boolean) {
        val view = view ?: return
        val shown = current
        if (!alert) {
            if (shown?.entry?.key == entry.key) {
                current = Shown(entry, content)
                view.bind(content, animate = true)
                updateTimeoutForStickiness()
            }
            val queued = queue.indexOfFirst { it.key == entry.key }
            if (queued >= 0) queue[queued] = entry
            return
        }
        if (config?.enabled != true ||
            !canShowNow() ||
            isHiddenForGaming(config) ||
            notifPipeline.getEntry(entry.key) == null) {
            return
        }
        when {
            shown == null || view.phase == LiquidIslandView.Phase.HIDDEN -> showNew(entry, content)
            view.phase == LiquidIslandView.Phase.EXITING -> {
                current = Shown(entry, content)
                view.bind(content, animate = false)
                view.playEnter()
                restartTimeout()
            }
            shown.entry.key == entry.key -> replace(entry, content)
            isCritical(entry) && !isCritical(shown.entry) -> replace(entry, content)
            isBusy() || isCritical(shown.entry) -> enqueue(entry)
            else -> replace(entry, content)
        }
    }

    private fun replace(entry: NotificationEntry, content: LiquidIslandContent) {
        val view = view ?: return
        if (current?.entry?.key != entry.key && view.isExpanded) collapse()
        current = Shown(entry, content)
        view.bind(content, animate = true)
        restartTimeout()
    }

    private fun showNew(entry: NotificationEntry, content: LiquidIslandContent) {
        val view = view ?: return
        val geometry = geometry ?: return
        if (!ensureWindow()) return
        current = Shown(entry, content)
        view.reset()
        window.setFocus(LiquidIslandWindow.Focus.NONE)
        window.setHeight(geometry.compactWindowHeight)
        view.bind(content, animate = false)
        view.playEnter()
        restartTimeout()
    }

    private fun enqueue(entry: NotificationEntry) {
        queue.removeAll { it.key == entry.key }
        queue.addLast(entry)
        while (queue.size > MAX_QUEUED) queue.removeFirst()
    }

    private fun dismiss(fast: Boolean, swipe: Boolean = false) {
        val view = view ?: return
        if (current == null) return
        if (view.phase == LiquidIslandView.Phase.EXITING) return
        cancelTimeout()
        view.hideReply()
        view.setBackEnabled(false)
        window.setFocus(LiquidIslandWindow.Focus.NONE)
        if (swipe) view.playSwipeExit() else view.playExit(fast)
    }

    private fun hideImmediately() {
        cancelTimeout()
        queue.clear()
        pendingLoads.clear()
        current = null
        releaseWindow()
    }

    private fun onExitFinished() {
        current = null
        while (queue.isNotEmpty()) {
            val next = notifPipeline.getEntry(queue.removeFirst().key) ?: continue
            if (!canShowNow() || isHiddenForGaming(config)) break
            load(next, alert = true)
            return
        }
        queue.clear()
        scheduleWindowRelease()
    }

    private fun scheduleWindowRelease() {
        mainHandler.removeCallbacks(removeWindowRunnable)
        mainHandler.postDelayed(removeWindowRunnable, WINDOW_LINGER_MS)
    }

    private fun releaseWindow() {
        mainHandler.removeCallbacks(removeWindowRunnable)
        view?.reset()
        window.detach()
        observeSettings(false)
    }

    private fun restartTimeout() {
        remainingTimeout = timeoutFor(current?.entry)
        scheduleTimeout()
    }

    private fun updateTimeoutForStickiness() {
        val entry = current?.entry ?: return
        val sticky = timeoutFor(entry) == LiquidIslandConfig.NEVER
        val scheduled = timeoutDeadline > 0L || remainingTimeout != LiquidIslandConfig.NEVER
        if (sticky && scheduled) {
            cancelTimeout()
        } else if (!sticky && !scheduled) {
            restartTimeout()
        }
    }

    private fun scheduleTimeout() {
        mainHandler.removeCallbacks(timeoutRunnable)
        timeoutDeadline = 0L
        if (remainingTimeout == LiquidIslandConfig.NEVER || isBusy()) return
        timeoutDeadline = SystemClock.uptimeMillis() + remainingTimeout
        mainHandler.postAtTime(timeoutRunnable, timeoutDeadline)
    }

    private fun pauseTimeout() {
        if (timeoutDeadline == 0L) return
        mainHandler.removeCallbacks(timeoutRunnable)
        remainingTimeout = max(timeoutDeadline - SystemClock.uptimeMillis(), 0L)
        timeoutDeadline = 0L
    }

    private fun resumeTimeout() {
        if (isBusy()) return
        if (remainingTimeout != LiquidIslandConfig.NEVER) {
            remainingTimeout = max(remainingTimeout, MIN_RESUMED_TIMEOUT_MS)
        }
        scheduleTimeout()
    }

    private fun cancelTimeout() {
        mainHandler.removeCallbacks(timeoutRunnable)
        timeoutDeadline = 0L
        remainingTimeout = LiquidIslandConfig.NEVER
    }

    private fun timeoutFor(entry: NotificationEntry?): Long {
        entry ?: return LiquidIslandConfig.NEVER
        if (entry.sbn.notification.fullScreenIntent != null) return LiquidIslandConfig.NEVER
        val configured = config?.timeoutMs ?: LiquidIslandConfig.NEVER
        if (configured == LiquidIslandConfig.NEVER) return LiquidIslandConfig.NEVER
        val base =
            if (entry.isStickyAndNotDemoted) {
                max(
                    context.resources.getInteger(R.integer.sticky_heads_up_notification_time).toLong(),
                    configured,
                )
            } else {
                configured
            }
        return accessibilityManager
            .getRecommendedTimeoutMillis(
                base.toInt(),
                AccessibilityManager.FLAG_CONTENT_TEXT or
                    AccessibilityManager.FLAG_CONTENT_ICONS or
                    AccessibilityManager.FLAG_CONTENT_CONTROLS,
            )
            .toLong()
    }

    private fun isCritical(entry: NotificationEntry): Boolean {
        val notification = entry.sbn.notification
        if (notification.fullScreenIntent != null) return true
        val incomingCall =
            notification.isStyle(Notification.CallStyle::class.java) &&
                notification.extras.getInt(Notification.EXTRA_CALL_TYPE) ==
                    Notification.CallStyle.CALL_TYPE_INCOMING
        return incomingCall ||
            (entry.sbn.isOngoing && Notification.CATEGORY_CALL == notification.category)
    }

    private fun expand() {
        val view = view ?: return
        val geometry = geometry ?: return
        if (view.isExpanded || current == null) return
        if (view.phase != LiquidIslandView.Phase.SHOWN &&
            view.phase != LiquidIslandView.Phase.ENTERING) {
            return
        }
        pauseTimeout()
        window.setHeight(geometry.expandedWindowHeight)
        window.setFocus(LiquidIslandWindow.Focus.BACK)
        view.setBackEnabled(true)
        view.setExpanded(true)
    }

    private fun collapse() {
        val view = view ?: return
        if (!view.isExpanded) return
        view.setExpanded(false)
        view.setBackEnabled(false)
        window.setFocus(LiquidIslandWindow.Focus.NONE)
        resumeTimeout()
    }

    private fun open() {
        val shown = current ?: return
        val entry = notifPipeline.getEntry(shown.entry.key) ?: shown.entry
        dismiss(fast = true)
        val row = entry.row
        if (entry.isBubble && row != null) {
            notificationActivityStarter.get().onNotificationClicked(entry, row)
            return
        }
        val notification = entry.sbn.notification
        val intent = notification.contentIntent ?: notification.fullScreenIntent
        if (intent == null) {
            launchApp(entry)
            return
        }
        val isActivity = intent.isActivity
        activityStarter.get().startPendingIntentDismissingKeyguard(
            intent,
            Runnable { onNotificationLaunched(entry, isActivity) },
        )
    }

    private fun launchApp(entry: NotificationEntry) {
        val user =
            if (entry.sbn.user == UserHandle.ALL) UserHandle.of(userTracker.userId) else entry.sbn.user
        val launch =
            try {
                context
                    .createContextAsUser(user, 0)
                    .packageManager
                    .getLaunchIntentForPackage(entry.sbn.packageName)
            } catch (e: RuntimeException) {
                null
            } ?: return
        activityStarter.get().startActivityDismissingKeyguard(
            launch,
            false,
            true,
            false,
            null,
            Intent.FLAG_ACTIVITY_NEW_TASK,
            null,
            user,
        )
    }

    private fun onNotificationLaunched(entry: NotificationEntry, isActivity: Boolean) {
        val key = entry.key
        val visibility = visibilityProvider.obtain(entry, true)
        val autoCancel =
            entry.sbn.notification.flags and Notification.FLAG_AUTO_CANCEL != 0 ||
                remoteInputManager.get().isNotificationKeptForRemoteInputHistory(key)
        if (autoCancel && notifPipeline.getEntry(key) != null) {
            val removal =
                userInteractionCallback
                    .get()
                    .registerFutureDismissal(entry, NotificationListenerService.REASON_CLICK)
            mainHandler.post(removal)
        }
        bgExecutor.execute { clickNotifier.onNotificationClick(key, visibility) }
        if (DEBUG) Log.d(TAG, "Opened $key (activity=$isActivity)")
    }

    private fun onAction(action: LiquidIslandAction) {
        val view = view ?: return
        val shown = current ?: return
        val entry = notifPipeline.getEntry(shown.entry.key) ?: shown.entry
        when (action) {
            is LiquidIslandAction.Reply -> {
                if (!action.allowsFreeForm && action.choices.isEmpty()) return
                pauseTimeout()
                if (action.allowsFreeForm) window.setFocus(LiquidIslandWindow.Focus.INPUT)
                view.showReply(action)
            }
            is LiquidIslandAction.Standard -> {
                sendIntent(action.action.actionIntent)
                clickNotifier.onNotificationActionClick(
                    entry.key,
                    action.index,
                    action.action,
                    visibilityProvider.obtain(entry, true),
                    false,
                )
                dismiss(fast = true)
            }
            is LiquidIslandAction.Call -> {
                sendIntent(action.intent)
                dismiss(fast = true)
            }
        }
    }

    private fun sendIntent(intent: PendingIntent) {
        if (intent.isActivity) {
            activityStarter.get().startPendingIntentDismissingKeyguard(intent)
            return
        }
        try {
            intent.send(context, 0, null, null, null, null, backgroundStartOptions())
        } catch (e: PendingIntent.CanceledException) {
            Log.w(TAG, "Notification action no longer available", e)
        }
    }

    private fun sendReply(action: LiquidIslandAction.Reply, text: CharSequence, isChoice: Boolean) {
        val shown = current ?: return
        val entry = notifPipeline.getEntry(shown.entry.key) ?: shown.entry
        val results = Bundle().apply { putString(action.input.resultKey, text.toString()) }
        val fillIn = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(action.action.remoteInputs, fillIn, results)
        RemoteInput.setResultsSource(
            fillIn,
            if (isChoice) RemoteInput.SOURCE_CHOICE else RemoteInput.SOURCE_FREE_FORM_INPUT,
        )
        try {
            action.action.actionIntent.send(
                context,
                0,
                fillIn,
                null,
                null,
                null,
                backgroundStartOptions(),
            )
            entry.setHasSentReply()
            val key = entry.key
            bgExecutor.execute {
                try {
                    statusBarService.onNotificationDirectReplied(key)
                } catch (e: android.os.RemoteException) {
                    Log.w(TAG, "Unable to report reply", e)
                }
            }
        } catch (e: PendingIntent.CanceledException) {
            Log.w(TAG, "Reply action no longer available", e)
        }
        view?.hideReply()
        dismiss(fast = false)
    }

    private fun backgroundStartOptions(): Bundle =
        ActivityOptions.makeBasic()
            .apply {
                setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                )
            }
            .toBundle()

    private fun refreshGeometry() {
        val view = view ?: return
        val geometry = LiquidIslandGeometry.compute(windowManager, context.resources)
        if (geometry == this.geometry) return
        this.geometry = geometry
        view.setGeometry(geometry)
        window.setHeight(
            if (view.isExpanded) geometry.expandedWindowHeight else geometry.compactWindowHeight
        )
        if (view.phase == LiquidIslandView.Phase.SHOWN ||
            view.phase == LiquidIslandView.Phase.ENTERING) {
            view.snapToShown(view.isExpanded)
        }
    }

    private fun recreateView() {
        hideImmediately()
        view?.callback = null
        view = null
        geometry = null
    }

    private fun observeSettings(observe: Boolean) {
        if (settingsObserved == observe) return
        settingsObserved = observe
        val resolver = context.contentResolver
        if (observe) {
            for (key in OBSERVED_SETTINGS) {
                resolver.registerContentObserver(
                    Settings.System.getUriFor(key),
                    false,
                    settingsObserver,
                    UserHandle.USER_ALL,
                )
            }
            resolver.registerContentObserver(
                Settings.Secure.getUriFor(GAMING_MODE_ACTIVE),
                false,
                settingsObserver,
                UserHandle.USER_ALL,
            )
        } else {
            resolver.unregisterContentObserver(settingsObserver)
        }
    }

    private val settingsObserver =
        object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                val config = readConfig()
                this@LiquidIslandController.config = config
                if (!config.enabled) {
                    queue.clear()
                    dismiss(fast = true)
                    return
                }
                if (isHiddenForGaming(config)) {
                    hideImmediately()
                    return
                }
                view?.setStyle(config.style)
                if (current != null && !isBusy()) restartTimeout()
            }
        }

    private val viewCallback =
        object : LiquidIslandView.Callback {
            override fun onExpandRequested() = expand()

            override fun onOpenRequested() = open()

            override fun onDismissRequested() = dismiss(fast = false)

            override fun onSwipeDismissRequested() = dismiss(fast = true, swipe = true)

            override fun onActionClicked(action: LiquidIslandAction) = onAction(action)

            override fun onReplySent(
                action: LiquidIslandAction.Reply,
                text: CharSequence,
                isChoice: Boolean,
            ) = sendReply(action, text, isChoice)

            override fun onInteractionChanged(interacting: Boolean) {
                if (interacting) pauseTimeout() else resumeTimeout()
            }

            override fun onOutsideTouch() {
                val view = view ?: return
                if (!view.isExpanded) return
                if (view.activeReply != null && view.isImeVisible) return
                dismiss(fast = false)
            }

            override fun onBackPressed() {
                val view = view ?: return
                if (view.activeReply != null) {
                    view.hideReply()
                    window.setFocus(LiquidIslandWindow.Focus.BACK)
                } else {
                    collapse()
                }
            }

            override fun onEnterFinished() {}

            override fun onExitFinished() = this@LiquidIslandController.onExitFinished()

            override fun onCollapseFinished() {
                val geometry = geometry ?: return
                if (view?.isExpanded == false) window.setHeight(geometry.compactWindowHeight)
            }
        }

    private val collectionListener =
        object : NotifCollectionListener {
            override fun onEntryUpdated(entry: NotificationEntry) {
                val tracked =
                    current?.entry?.key == entry.key || queue.any { it.key == entry.key }
                if (tracked) load(entry, alert = false)
            }

            override fun onEntryRemoved(entry: NotificationEntry, reason: Int) {
                queue.removeAll { it.key == entry.key }
                pendingLoads.remove(entry.key)
                if (current?.entry?.key == entry.key) dismiss(fast = false)
            }
        }

    private val stateListener =
        object : StatusBarStateController.StateListener {
            override fun onStateChanged(newState: Int) {
                if (newState != StatusBarState.SHADE) hideImmediately()
            }

            override fun onDozingChanged(isDozing: Boolean) {
                if (isDozing) hideImmediately()
            }
        }

    private val keyguardCallback =
        object : KeyguardStateController.Callback {
            override fun onKeyguardShowingChanged() {
                if (keyguardStateController.isShowing) hideImmediately()
            }
        }

    private val wakefulnessObserver =
        object : WakefulnessLifecycle.Observer {
            override fun onStartedGoingToSleep() = hideImmediately()
        }

    private val configurationListener =
        object : ConfigurationController.ConfigurationListener {
            override fun onConfigChanged(newConfig: Configuration?) = refreshGeometry()

            override fun onDensityOrFontScaleChanged() = recreateView()

            override fun onThemeChanged() = recreateView()

            override fun onLocaleListChanged() = recreateView()
        }

    private val userCallback =
        object : UserTracker.Callback {
            override fun onUserChanged(newUser: Int, userContext: Context) = hideImmediately()
        }

    private companion object {
        const val TAG = "LiquidIsland"
        const val DEBUG = false
        const val MAX_QUEUED = 4
        const val MIN_RESUMED_TIMEOUT_MS = 1500L
        const val WINDOW_LINGER_MS = 1500L
        const val GAMING_MODE_ACTIVE = "ax_gaming_mode_active"

        val OBSERVED_SETTINGS =
            listOf(
                Settings.System.HEADS_UP_LIQUID_ISLAND,
                Settings.System.HEADS_UP_LIQUID_ISLAND_STYLE,
                Settings.System.HEADS_UP_LIQUID_ISLAND_TIMEOUT,
                Settings.System.HEADS_UP_LIQUID_ISLAND_HIDE_GAMING,
                Settings.System.HEADS_UP_TIMEOUT,
            )
    }
}
