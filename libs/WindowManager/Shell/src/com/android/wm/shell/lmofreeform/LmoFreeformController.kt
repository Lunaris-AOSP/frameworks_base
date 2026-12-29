/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.wm.shell.lmofreeform

import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityTaskManager
import android.app.PendingIntent
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.content.Context
import android.graphics.Rect
import android.hardware.input.InputManager
import android.hardware.input.InputManagerGlobal
import android.os.Binder
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import android.os.ServiceManager
import android.os.SystemClock
import android.util.ArrayMap
import android.util.Slog
import android.view.Display
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.SurfaceControl
import android.window.DisplayAreaInfo
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.DisplayChangeController
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayImeController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.TaskStackListenerCallback
import com.android.wm.shell.common.TaskStackListenerImpl
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.sysui.ConfigurationChangeListener
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import com.libremobileos.freeform.ILMOFreeformShellController
import com.libremobileos.freeform.ILMOFreeformUIService
import dagger.Lazy
import java.util.Optional

class LmoFreeformController(
    val context: Context,
    shellInit: ShellInit,
    private val shellController: ShellController,
    val taskOrganizer: ShellTaskOrganizer,
    private val transitions: Transitions,
    val displayController: DisplayController,
    private val displayImeController: DisplayImeController,
    private val taskStackListener: TaskStackListenerImpl,
    val mainExecutor: ShellExecutor,
    private val bgExecutor: ShellExecutor,
    private val splitScreenController: Lazy<Optional<SplitScreenController>>,
) : Transitions.TransitionHandler, Transitions.TransitionObserver,
    DisplayChangeController.OnDisplayChangingListener, ConfigurationChangeListener,
    DisplayImeController.ImePositionProcessor, TaskStackListenerCallback {

    enum class Action { OPEN, BOUNDS, CLOSE, MINIMIZE, TO_RECENTS, RESTORE, FULLSCREEN, TASK_GONE }

    private class PendingAction(val window: LmoFreeformWindow, val action: Action)

    private class ReadyTransition(
        val windows: List<LmoFreeformWindow>,
        val info: TransitionInfo,
        val startT: SurfaceControl.Transaction,
    )

    private val windows = ArrayList<LmoFreeformWindow>()
    private val ready = ArrayMap<IBinder, ReadyTransition>()
    private val pending = ArrayMap<IBinder, PendingAction>()
    private val activityTaskManager = ActivityTaskManager.getService()
    private var registerAttempts = 0
    private val registerRunnable = Runnable { registerWithSystem() }
    private var keyboardTop = NO_KEYBOARD
    private val keyboardGoneRunnable = Runnable { updateKeyboard(NO_KEYBOARD) }

    val placements = LmoFreeformPlacementStore(context, bgExecutor)

    private var cachedResources: LmoFreeformResources? = null

    val resources: LmoFreeformResources
        get() = cachedResources ?: LmoFreeformResources(context).also { cachedResources = it }

    private val shellBinder = object : ILMOFreeformShellController.Stub() {
        override fun startAppInFreeform(
            packageName: String?, activityName: String?, userId: Int, taskId: Int,
            pendingIntent: PendingIntent?, width: Int, height: Int, densityDpi: Int,
        ) {
            enforceSystemCaller()
            if (packageName == null || activityName == null) return
            val request = LaunchRequest(
                packageName, activityName, userId, taskId, pendingIntent, densityDpi
            )
            mainExecutor.execute { startApp(request) }
        }

        override fun removeFreeform(freeformId: String?) {
            enforceSystemCaller()
            mainExecutor.execute {
                windows.firstOrNull { it.request.freeformId == freeformId }?.close()
            }
        }
    }

    init {
        shellInit.addInitCallback(::onInit, this)
    }

    private fun onInit() {
        transitions.addHandler(this)
        transitions.registerObserver(this)
        displayController.addDisplayChangingController(this)
        displayImeController.addPositionProcessor(this)
        taskStackListener.addListener(this)
        shellController.addConfigurationChangeListener(this)
        placements.preload()
        registerWithSystem()
    }

    private fun registerWithSystem() {
        val binder = ServiceManager.checkService(SERVICE_NAME)
        if (binder == null) {
            if (++registerAttempts < MAX_REGISTER_ATTEMPTS) {
                mainExecutor.executeDelayed(registerRunnable, REGISTER_RETRY_MS)
            } else {
                Slog.w(TAG, "$SERVICE_NAME is not running, native freeform disabled")
            }
            return
        }
        try {
            ILMOFreeformUIService.Stub.asInterface(binder).registerShellController(shellBinder)
        } catch (e: RemoteException) {
            Slog.e(TAG, "Could not register with $SERVICE_NAME", e)
        } catch (e: SecurityException) {
            Slog.e(TAG, "Not allowed to register with $SERVICE_NAME", e)
        }
    }

    private fun enforceSystemCaller() {
        if (Binder.getCallingUid() != Process.SYSTEM_UID) {
            throw SecurityException("Caller must be system")
        }
    }

    fun startApp(request: LaunchRequest) {
        windows.firstOrNull { it.matches(request) }?.let {
            it.bringToFront()
            return
        }
        val window = LmoFreeformWindow(this, request)
        windows.add(window)
        window.create()
    }

    override fun onActivityRestartAttempt(
        task: RunningTaskInfo,
        homeTaskVisible: Boolean,
        clearedTask: Boolean,
        wasVisible: Boolean,
    ) {
        windows.firstOrNull { it.hasTask(task.taskId) }?.restore()
    }

    fun onWindowReleased(window: LmoFreeformWindow) {
        windows.remove(window)
        for (i in pending.size - 1 downTo 0) {
            if (pending.valueAt(i).window === window) pending.removeAt(i)
        }
    }

    fun startTransition(
        type: Int,
        wct: WindowContainerTransaction,
        window: LmoFreeformWindow,
        action: Action,
    ) {
        pending[transitions.startTransition(type, wct, this)] = PendingAction(window, action)
    }

    fun hasPendingTransition(window: LmoFreeformWindow): Boolean =
        pending.values.any { it.window === window }

    override fun handleRequest(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): WindowContainerTransaction? = null

    override fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ): Boolean {
        val action = pending.remove(transition)
        if (action != null) {
            action.window.startAnimation(
                action.action, info, startTransaction, finishTransaction, finishCallback
            )
            return true
        }
        if (windows.any { it.ownsAllChanges(info) }) {
            startTransaction.apply()
            finishCallback.onTransitionFinished(null)
            return true
        }
        val window = windows.firstOrNull { it.isClosedBy(info) } ?: return false
        window.startAnimation(
            Action.TASK_GONE, info, startTransaction, finishTransaction, finishCallback
        )
        return true
    }

    override fun onTransitionConsumed(
        transition: IBinder,
        aborted: Boolean,
        finishTransaction: SurfaceControl.Transaction?,
    ) {
        val action = pending.remove(transition) ?: return
        action.window.onTransitionConsumed(action.action)
    }

    override fun onTransitionReady(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
    ) {
        if (windows.isEmpty()) return
        val participants = windows.filter {
            it.participatesIn(info) &&
                    it.onParticipantTransitionReady(info, startTransaction, finishTransaction)
        }
        if (participants.isNotEmpty()) {
            ready[transition] = ReadyTransition(participants, info, startTransaction)
        }
    }

    override fun onTransitionStarting(transition: IBinder) {
        val entry = ready[transition] ?: return
        entry.windows.forEach { it.onParticipantTransitionStarting(entry.info, entry.startT) }
    }

    override fun onTransitionMerged(merged: IBinder, playing: IBinder) {
        ready.remove(merged)
    }

    override fun onTransitionFinished(transition: IBinder, aborted: Boolean) {
        ready.remove(transition)?.windows?.forEach { it.onParticipantTransitionFinished() }
    }

    override fun onDisplayChange(
        displayId: Int,
        fromRotation: Int,
        toRotation: Int,
        newDisplayAreaInfo: DisplayAreaInfo?,
        wct: WindowContainerTransaction,
    ) {
        if (displayId != Display.DEFAULT_DISPLAY || windows.isEmpty()) return
        val layout = displayController.getDisplayLayout(displayId) ?: return
        val rotated = DisplayLayout(layout)
        if (fromRotation != toRotation) rotated.rotateTo(context.resources, toRotation)
        keyboardTop = NO_KEYBOARD
        windows.forEach { it.onDisplayChanging(rotated, wct) }
    }

    override fun onImeStartPositioning(
        displayId: Int,
        hiddenTop: Int,
        shownTop: Int,
        showing: Boolean,
        isFloating: Boolean,
        t: SurfaceControl.Transaction?,
    ): Int {
        if (displayId == Display.DEFAULT_DISPLAY) {
            updateKeyboard(if (showing && !isFloating) shownTop else NO_KEYBOARD)
        }
        return DisplayImeController.ImePositionProcessor.IME_ANIMATION_DEFAULT
    }

    override fun onImeControlTargetChanged(displayId: Int, controlling: Boolean) {
        if (displayId == Display.DEFAULT_DISPLAY && !controlling) scheduleKeyboardGone()
    }

    override fun onImeVisibilityChanged(displayId: Int, isShowing: Boolean) {
        if (displayId == Display.DEFAULT_DISPLAY && !isShowing) scheduleKeyboardGone()
    }

    private fun scheduleKeyboardGone() {
        if (keyboardTop == NO_KEYBOARD) return
        mainExecutor.removeCallbacks(keyboardGoneRunnable)
        mainExecutor.executeDelayed(keyboardGoneRunnable, KEYBOARD_GONE_DELAY_MS)
    }

    private fun updateKeyboard(top: Int) {
        mainExecutor.removeCallbacks(keyboardGoneRunnable)
        keyboardTop = top
        windows.toList().forEach(::onWindowFocusChanged)
    }

    fun onWindowFocusChanged(window: LmoFreeformWindow) =
        window.onKeyboardChanged(if (window.isFocused) keyboardTop else NO_KEYBOARD)

    override fun onThemeChanged() = refreshChrome()

    override fun onDensityOrFontScaleChanged() = refreshChrome()

    override fun onLocaleOrLayoutDirectionChanged() = refreshChrome()

    private fun refreshChrome() {
        cachedResources = null
        windows.toList().forEach { it.refreshChrome() }
    }

    fun displayLayout(): DisplayLayout? =
        displayController.getDisplayLayout(Display.DEFAULT_DISPLAY)

    fun stableBounds(layout: DisplayLayout? = displayLayout()): Rect {
        if (layout == null) return Rect()
        val insets = layout.stableInsets()
        return Rect(
            insets.left, insets.top,
            layout.width() - insets.right, layout.height() - insets.bottom
        )
    }

    fun taskBehind(window: LmoFreeformWindow): RunningTaskInfo? =
        taskOrganizer.getRunningTasks(Display.DEFAULT_DISPLAY).firstOrNull {
            it.taskId != window.rootTaskId && it.isVisible &&
                    it.parentTaskId == ActivityTaskManager.INVALID_TASK_ID &&
                    it.activityType == ACTIVITY_TYPE_STANDARD &&
                    (it.windowingMode == WINDOWING_MODE_FULLSCREEN ||
                            it.windowingMode == WINDOWING_MODE_UNDEFINED)
        }

    fun canSplit(task: RunningTaskInfo, behind: RunningTaskInfo): Boolean =
        task.supportsMultiWindow && behind.supportsMultiWindow &&
                ActivityTaskManager.supportsSplitScreenMultiWindow(context) &&
                splitScreenController.get().isPresent

    fun enterSplit(task: RunningTaskInfo): Boolean {
        val controller = splitScreenController.get().orElse(null) ?: return false
        val wct = WindowContainerTransaction()
            .setTaskForceExcludedFromRecents(task.token, false)
        return runCatching { controller.enterSplitScreen(task.taskId, false, wct) }
            .onFailure { Slog.e(TAG, "Could not move task ${task.taskId} to split", it) }
            .isSuccess
    }

    fun focusTask(taskId: Int) {
        if (taskId == ActivityTaskManager.INVALID_TASK_ID) return
        bgExecutor.execute {
            try {
                activityTaskManager.setFocusedTask(taskId)
            } catch (e: RemoteException) {
                Slog.w(TAG, "Could not focus task $taskId", e)
            }
        }
    }

    fun removeTask(taskId: Int) {
        bgExecutor.execute {
            try {
                activityTaskManager.removeTask(taskId)
            } catch (e: RemoteException) {
                Slog.w(TAG, "Could not remove task $taskId", e)
            }
        }
    }

    fun sendBack(taskId: Int) {
        focusTask(taskId)
        bgExecutor.execute {
            val now = SystemClock.uptimeMillis()
            for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                val event = KeyEvent(
                    now, now, action, KeyEvent.KEYCODE_BACK, 0, 0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                    KeyEvent.FLAG_FROM_SYSTEM or KeyEvent.FLAG_VIRTUAL_HARD_KEY,
                    InputDevice.SOURCE_KEYBOARD
                )
                event.displayId = Display.DEFAULT_DISPLAY
                InputManagerGlobal.getInstance()
                    .injectInputEvent(event, InputManager.INJECT_INPUT_EVENT_MODE_ASYNC)
            }
        }
    }

    companion object {
        const val TAG = "LmoFreeform"
        const val NO_KEYBOARD = Int.MAX_VALUE
        private const val KEYBOARD_GONE_DELAY_MS = 120L
        private const val SERVICE_NAME = "lmo_freeform"
        private const val MAX_REGISTER_ATTEMPTS = 30
        private const val REGISTER_RETRY_MS = 1000L
    }
}

data class LaunchRequest(
    val packageName: String,
    val activityName: String,
    val userId: Int,
    val taskId: Int,
    val pendingIntent: PendingIntent?,
    val densityDpi: Int,
) {
    val freeformId: String
        get() = "$packageName,$activityName,$userId"

    val isSidebarAllApps: Boolean
        get() = packageName == SIDEBAR_PACKAGE && activityName == ALL_APPS_ACTIVITY

    private companion object {
        const val SIDEBAR_PACKAGE = "com.libremobileos.sidebar"
        const val ALL_APPS_ACTIVITY = "com.libremobileos.sidebar.ui.all_app.AllAppActivity"
    }
}
