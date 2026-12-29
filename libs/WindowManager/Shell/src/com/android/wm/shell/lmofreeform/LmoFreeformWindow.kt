/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.wm.shell.lmofreeform

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityOptions
import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.app.PendingIntent
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.content.ComponentName
import android.content.Intent
import android.graphics.Insets
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.os.Binder
import android.os.UserHandle
import android.util.Slog
import android.util.SparseArray
import android.util.TypedValue
import android.view.Choreographer
import android.view.Display
import android.view.SurfaceControl
import android.view.WindowInsets
import android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManager.TRANSIT_CLOSE
import android.view.WindowManager.TRANSIT_OPEN
import android.view.WindowManager.TRANSIT_TO_BACK
import android.view.WindowManager.TRANSIT_TO_FRONT
import android.view.animation.Interpolator
import android.view.animation.PathInterpolator
import android.window.TaskOrganizer.CreateRootTaskRequest
import android.window.TransitionInfo
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.lmofreeform.LmoFreeformController.Action
import com.android.wm.shell.lmofreeform.LmoFreeformController.Companion.NO_KEYBOARD
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.transition.Transitions
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

class LmoFreeformWindow(
    private val controller: LmoFreeformController,
    val request: LaunchRequest,
) : ShellTaskOrganizer.TaskListener {

    private enum class State { CREATING, OPENING, OPEN, MINIMIZED, CLOSING, FULLSCREEN, RELEASED }

    private val context = controller.context
    private var state = State.CREATING
    private var rootInfo: RunningTaskInfo? = null
    private var rootLeash: SurfaceControl? = null
    private val leaves = ArrayList<RunningTaskInfo>()
    private val leafLeashes = SparseArray<SurfaceControl>()
    private val bounds = Rect()
    private val placement = Rect()
    private val normalPlacement = Rect()
    private val resizeStart = Rect()
    private var pendingBounds: Rect? = null
    private var contentWidth = 1
    private var contentHeight = 1
    private var referenceSize = 1
    private var densityDpi = 0
    private var decor: LmoFreeformDecor? = null
    private var minimizedIcon: LmoFreeformMinimizedIcon? = null
    private var animator: ValueAnimator? = null
    private val transaction = SurfaceControl.Transaction()
    private val motion = LmoFreeformMotion(::onMotionFrame)
    private val layout = LmoFreeformDecor.Layout()
    private val rootCrop = Rect()
    private val insetsOwner = Binder()
    private var pivotY = 0.5f
    private var moveStartLeft = 0f
    private var moveStartTop = 0f
    private var keyboardTop = NO_KEYBOARD
    private var moving = false
    private var resizing = false
    private var resizeLift = 0
    private var resizeAnchorRight = false
    private var resizeKeepsContent = true
    private var arcsHighlighted = false
    private val arcsIdleRunnable = Runnable {
        arcsHighlighted = false
        updateArcs()
    }
    private var closeFromSwipe = false
    private var movingToSplit = false
    private var fullscreenTaskId = INVALID_TASK_ID
    var minimizedY: Int? = null

    var isMini = false
        private set

    val rootTaskId: Int
        get() = rootInfo?.taskId ?: INVALID_TASK_ID

    val topLeafTaskId: Int
        get() = leaves.lastOrNull()?.taskId ?: INVALID_TASK_ID

    val isFocused: Boolean
        get() = leaves.any { it.isFocused }

    val canInteract: Boolean
        get() = state == State.OPEN

    val canMinimize: Boolean
        get() = !request.isSidebarAllApps

    val canEnterFullscreen: Boolean
        get() = !request.isSidebarAllApps

    fun matches(other: LaunchRequest): Boolean {
        if (state == State.CLOSING || state == State.RELEASED || state == State.FULLSCREEN) {
            return false
        }
        if (other.taskId != INVALID_TASK_ID && hasTask(other.taskId)) {
            return true
        }
        return other.freeformId == request.freeformId
    }

    fun hasTask(taskId: Int): Boolean = leaves.any { it.taskId == taskId }

    fun create() {
        val layout = controller.displayLayout()
        if (layout == null) {
            release()
            return
        }
        computeInitialBounds(layout)
        resetToPlacement()
        controller.taskOrganizer.createRootTask(
            CreateRootTaskRequest()
                .setName("LmoFreeform")
                .setDisplayId(Display.DEFAULT_DISPLAY)
                .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                .setRemoveWithTaskOrganizer(true),
            this
        )
    }

    private fun computeInitialBounds(layout: DisplayLayout) {
        val displayWidth = layout.width()
        val displayHeight = layout.height()
        val size = defaultSize(displayWidth, displayHeight)
        val baseDensity = if (request.densityDpi > 0) request.densityDpi else layout.densityDpi()
        val scale = min(
            min(displayWidth, displayHeight).toFloat() / min(size.x, size.y),
            max(displayWidth, displayHeight).toFloat() / max(size.x, size.y)
        ).coerceAtLeast(1f)
        densityDpi = (baseDensity / scale).roundToInt().coerceAtLeast(MIN_DENSITY_DPI)

        referenceSize = min(size.x, size.y).coerceAtLeast(1)

        if (!restorePlacement(layout)) {
            val stable = windowArea(layout)
            val left: Int
            val top: Int
            if (displayWidth > displayHeight) {
                left = stable.left + SIDE_MARGIN_PX
                top = stable.centerY() - size.y / 2
            } else {
                left = (displayWidth - size.x) / 2
                top = displayHeight / 2 - displayHeight / 8 - size.y / 2
            }
            placement.set(left, top, left + size.x, top + size.y)
            clampInto(placement, stable)
        }
        normalPlacement.set(placement)
        applyContentBounds(contentBounds(normalizedContent(), layout))
    }

    private fun restorePlacement(layout: DisplayLayout): Boolean {
        if (request.isSidebarAllApps) return false
        val area = windowArea(layout)
        if (area.isEmpty) return false
        val saved = controller.placements.load(request, layout) ?: return false
        val ratio = (saved.width() / saved.height()).coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
        val wanted = max(
            sqrt(saved.width() * saved.height()), displaySize(layout) * NORMAL_MIN_SIZE
        )
        val size = fitSize(wanted, ratio, area)
        val left = (saved.centerX() - size.x / 2f).roundToInt()
        val top = saved.top.roundToInt()
        placement.set(left, top, left + size.x, top + size.y)
        clampInto(placement, area)
        return true
    }

    private fun rememberPlacement() {
        if (request.isSidebarAllApps || isMini) return
        val layout = controller.displayLayout() ?: return
        controller.placements.save(request, layout, normalPlacement)
    }

    private fun normalizedContent(): Rect {
        val scale = min(placement.width(), placement.height()).toFloat() / referenceSize
        return Rect(
            0, 0,
            (placement.width() / scale).roundToInt().coerceAtLeast(1),
            (placement.height() / scale).roundToInt().coerceAtLeast(1)
        )
    }

    private fun contentBounds(
        content: Rect,
        layout: DisplayLayout? = controller.displayLayout(),
    ): Rect {
        val next = Rect(0, 0, content.width(), content.height())
        next.offsetTo(placement.left, placement.top)
        if (next.width() != placement.width() || next.height() != placement.height()) {
            val area = controller.stableBounds(layout)
            if (keyboardTop != NO_KEYBOARD && !isMini) {
                val covered = placement.bottom - keyboardTop
                if (covered > 0) {
                    val coveredContent = covered * next.height() / placement.height().toFloat()
                    next.offsetTo(
                        next.left, keyboardTop + coveredContent.roundToInt() - next.height()
                    )
                } else {
                    area.bottom = min(area.bottom, keyboardTop)
                }
            }
            clampInto(next, area)
        }
        return next
    }

    private fun defaultSize(displayWidth: Int, displayHeight: Int): Point {
        val portrait = displayHeight >= displayWidth
        val height = (displayHeight * if (portrait) 0.4 else 0.7).roundToInt()
        val width = if (portrait) {
            (displayWidth * 0.7).roundToInt()
        } else {
            (displayHeight.toDouble() * displayHeight / displayWidth * 1.6).roundToInt()
        }
        return Point(width, height)
    }

    override fun onTaskAppeared(taskInfo: RunningTaskInfo, leash: SurfaceControl) {
        val root = rootInfo
        when {
            root == null -> onRootAppeared(taskInfo, leash)
            taskInfo.taskId == root.taskId -> Unit
            taskInfo.parentTaskId == root.taskId -> {
                leafLeashes.put(taskInfo.taskId, leash)
                onLeafAppeared(taskInfo)
            }
        }
    }

    override fun attachChildSurfaceToTask(taskId: Int, b: SurfaceControl.Builder) {
        taskSurface(taskId)?.let { b.setParent(it) }
    }

    override fun reparentChildSurfaceToTask(
        taskId: Int,
        sc: SurfaceControl,
        t: SurfaceControl.Transaction,
    ) {
        taskSurface(taskId)?.let { t.reparent(sc, it) }
    }

    private fun taskSurface(taskId: Int): SurfaceControl? =
        leafLeashes.get(taskId) ?: rootLeash

    override fun onTaskInfoChanged(taskInfo: RunningTaskInfo) {
        if (taskInfo.taskId == rootTaskId) {
            rootInfo = taskInfo
            return
        }
        val index = leaves.indexOfFirst { it.taskId == taskInfo.taskId }
        if (index >= 0) leaves[index] = taskInfo
        updateAppearance()
        controller.onWindowFocusChanged(this)
    }

    override fun onBackPressedOnTaskRoot(taskInfo: RunningTaskInfo) {
        if (!canInteract) return
        if (leaves.size <= 1) close() else controller.removeTask(taskInfo.taskId)
    }

    override fun onTaskVanished(taskInfo: RunningTaskInfo) {
        if (taskInfo.taskId == rootTaskId) {
            release()
            return
        }
        leafLeashes.remove(taskInfo.taskId)
        if (!leaves.removeIf { it.taskId == taskInfo.taskId } || leaves.isNotEmpty()) return
        when (state) {
            State.OPEN, State.MINIMIZED, State.OPENING -> {
                state = State.CLOSING
                decor?.dismissMenu()
                minimizedIcon?.remove()
                minimizedIcon = null
            }
            else -> Unit
        }
        deleteRootIfIdle()
    }

    private fun onRootAppeared(taskInfo: RunningTaskInfo, leash: SurfaceControl) {
        rootInfo = taskInfo
        rootLeash = leash
        if (state != State.CREATING) {
            deleteRoot()
            return
        }
        val decor = LmoFreeformDecor(this, controller)
        if (!decor.attach(leash, contentWidth, contentHeight)) {
            Slog.e(TAG, "Could not create the window controls for ${request.freeformId}")
            abort()
            return
        }
        this.decor = decor

        val token = taskInfo.token
        val wct = WindowContainerTransaction()
            .setBounds(token, bounds)
            .setDensityDpi(token, densityDpi)
            .setDisablePip(token, true)
            .setDisableLaunchAdjacent(token, true)
            .setInterceptBackPressedOnTaskRoot(token, true)
            .addInsetsSource(
                token, insetsOwner, 0, WindowInsets.Type.captionBar(),
                Insets.of(0, decor.topInset, 0, 0), null, 0
            )
            .addInsetsSource(
                token, insetsOwner, 1, WindowInsets.Type.captionBar(),
                Insets.of(0, 0, 0, decor.bottomInset), null, 0
            )
            .setAlwaysOnTop(token, true)
            .reorder(token, true)
        val type = when {
            moveExistingTask(wct, token) -> TRANSIT_CHANGE
            launchActivity(wct, token) -> TRANSIT_OPEN
            else -> {
                abort()
                return
            }
        }
        state = State.OPENING
        controller.startTransition(type, wct, this, Action.OPEN)
    }

    private fun moveExistingTask(wct: WindowContainerTransaction, root: WindowContainerToken):
            Boolean {
        val task = existingTask() ?: return false
        wct.reparent(task.token, root, true)
            .setWindowingMode(task.token, WINDOWING_MODE_UNDEFINED)
            .setBounds(task.token, Rect())
        return true
    }

    private fun existingTask(): RunningTaskInfo? {
        val organizer = controller.taskOrganizer
        if (request.taskId != INVALID_TASK_ID) {
            return organizer.getRunningTaskInfo(request.taskId)?.takeIf { canFloat(it) }
        }
        if (request.pendingIntent != null) return null
        val component = ComponentName(request.packageName, request.activityName)
        return organizer.getRunningTasks(Display.DEFAULT_DISPLAY).firstOrNull {
            it.userId == request.userId && canFloat(it) &&
                    (it.baseActivity == component || it.realActivity == component)
        }
    }

    private fun canFloat(task: RunningTaskInfo): Boolean =
        task.displayId == Display.DEFAULT_DISPLAY &&
                task.parentTaskId == INVALID_TASK_ID &&
                task.activityType == ACTIVITY_TYPE_STANDARD &&
                (task.windowingMode == WINDOWING_MODE_FULLSCREEN ||
                        task.windowingMode == WINDOWING_MODE_UNDEFINED)

    private fun launchActivity(wct: WindowContainerTransaction, root: WindowContainerToken):
            Boolean {
        val pendingIntent = request.pendingIntent ?: createLaunchIntent() ?: return false
        val options = ActivityOptions.makeBasic()
            .setLaunchRootTask(root)
            .setPendingIntentBackgroundActivityStartMode(
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
            )
        wct.sendPendingIntent(pendingIntent, null, options.toBundle())
        return true
    }

    private fun createLaunchIntent(): PendingIntent? {
        if (request.userId < 0) return null
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(request.packageName, request.activityName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            PendingIntent.getActivityAsUser(
                context, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                null, UserHandle.of(request.userId)
            )
        }.onFailure { Slog.e(TAG, "Could not create the launch intent", it) }.getOrNull()
    }

    private fun onLeafAppeared(taskInfo: RunningTaskInfo) {
        leaves.removeIf { it.taskId == taskInfo.taskId }
        leaves.add(taskInfo)
        controller.taskOrganizer.applyTransaction(
            WindowContainerTransaction().setTaskForceExcludedFromRecents(taskInfo.token, true)
        )
        updateAppearance()
        controller.onWindowFocusChanged(this)
        if (state == State.OPEN) motion.wake()
    }

    private fun updateAppearance() {
        val appearance = leaves.lastOrNull()?.taskDescription?.systemBarsAppearance ?: 0
        decor?.setLightAppearance(appearance and APPEARANCE_LIGHT_STATUS_BARS != 0)
    }

    fun startAnimation(
        action: Action,
        info: TransitionInfo,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ) {
        when (action) {
            Action.OPEN -> animateOpen(info, startT, finishT, finishCallback)
            Action.BOUNDS -> applyBounds(info, startT, finishT, finishCallback)
            Action.CLOSE, Action.TASK_GONE -> animateClose(startT, finishT, finishCallback)
            Action.TO_RECENTS -> animateClose(startT, finishT, finishCallback, ::releaseToRecents)
            Action.MINIMIZE -> animateMinimize(startT, finishT, finishCallback)
            Action.RESTORE -> animateRestore(info, startT, finishT, finishCallback)
            Action.FULLSCREEN -> animateFullscreen(info, startT, finishT, finishCallback)
        }
    }

    fun onTransitionConsumed(action: Action) {
        when (action) {
            Action.OPEN -> if (state == State.OPENING) {
                state = if (leaves.isEmpty()) State.CLOSING else State.OPEN
                if (state == State.OPEN) {
                    updateArcs()
                    avoidKeyboard()
                }
                deleteRootIfIdle()
            }
            Action.BOUNDS -> {
                pendingBounds?.let { applyContentBounds(it) }
                pendingBounds = null
                hideVeil()
            }
            Action.MINIMIZE -> if (state == State.MINIMIZED) showMinimizedIcon()
            Action.TO_RECENTS -> releaseToRecents()
            Action.RESTORE -> motion.wake()
            Action.CLOSE, Action.TASK_GONE, Action.FULLSCREEN -> deleteRootIfIdle()
        }
    }

    fun participatesIn(info: TransitionInfo): Boolean = info.changes.any {
        val taskId = it.taskInfo?.taskId ?: return@any false
        taskId == rootTaskId || leafLeashes.indexOfKey(taskId) >= 0
    }

    fun onParticipantTransitionReady(
        info: TransitionInfo,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
    ): Boolean {
        val root = rootLeash ?: return false
        if (movingToSplit) {
            val leaving = info.changes.filter {
                val task = it.taskInfo
                task != null && task.parentTaskId != rootTaskId &&
                        leafLeashes.indexOfKey(task.taskId) >= 0
            }
            if (leaving.isNotEmpty()) {
                for (change in leaving) {
                    val taskId = change.taskInfo?.taskId ?: continue
                    startT.setMatrix(change.leash, 1f, 0f, 0f, 1f)
                        .setCornerRadius(change.leash, 0f)
                    leafLeashes.remove(taskId)
                }
                startT.hide(root)
                finishT.hide(root)
                return false
            }
        }
        if (state != State.OPEN) return false
        val change = info.changes.firstOrNull { it.taskInfo?.taskId == rootTaskId }
        if (change != null) {
            if (TransitionUtil.isClosingMode(change.mode)) return false
            val end = change.endAbsBounds
            if (!end.isEmpty && pendingBounds == null &&
                (end.width() != bounds.width() || end.height() != bounds.height())
            ) {
                applyContentBounds(end)
            }
        }
        writeCurrent(startT, info)
        writeCurrent(finishT, info)
        return true
    }

    fun onParticipantTransitionStarting(info: TransitionInfo, startT: SurfaceControl.Transaction) {
        if (state != State.OPEN) return
        writeCurrent(startT, info)
        motion.wake()
    }

    fun onParticipantTransitionFinished() {
        if (state != State.OPEN || rootLeash == null) return
        writeCurrent(transaction)
        transaction.apply()
    }

    fun ownsAllChanges(info: TransitionInfo): Boolean {
        if (state != State.OPEN || info.changes.isEmpty()) return false
        return info.changes.all {
            val task = it.taskInfo
            task != null && it.mode == TRANSIT_CHANGE &&
                    (task.taskId == rootTaskId || task.parentTaskId == rootTaskId)
        }
    }

    fun isClosedBy(info: TransitionInfo): Boolean {
        if (state != State.OPEN) return false
        val root = rootInfo ?: return false
        var closing = false
        for (change in info.changes) {
            val task = change.taskInfo
            if (task == null) {
                if (change.parent != root.token && leaves.none { it.token == change.parent }) {
                    return false
                }
                continue
            }
            val ours = task.taskId == root.taskId || task.parentTaskId == root.taskId ||
                    leaves.any { it.taskId == task.taskId }
            if (!ours) return false
            if (change.mode == TRANSIT_CLOSE &&
                (task.taskId == root.taskId || leaves.size <= 1)
            ) {
                closing = true
            }
        }
        if (closing) state = State.CLOSING
        return closing
    }

    private fun animateOpen(
        info: TransitionInfo,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ) {
        val leash = rootLeash
        val launched = info.changes.any {
            val task = it.taskInfo
            task != null && task.parentTaskId == rootTaskId && !TransitionUtil.isClosingMode(it.mode)
        }
        if (leash == null || state != State.OPENING || (!launched && leaves.isEmpty())) {
            startT.apply()
            finishCallback.onTransitionFinished(null)
            state = State.CLOSING
            deleteRootIfIdle()
            return
        }
        state = State.OPEN
        pivotY = 0.5f
        motion.scale.snapTo(OPEN_START_SCALE)
        motion.alpha.snapTo(0f)
        motion.configure(OPEN_RESPONSE, OPEN_DAMPING, FADE_IN_RESPONSE)
        motion.scale.target = 1f
        motion.alpha.target = 1f
        updateArcs()
        avoidKeyboard()
        playOpening(leash, info, startT, finishT, finishCallback)
    }

    private fun playOpening(
        leash: SurfaceControl,
        info: TransitionInfo,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ) {
        prepareTaskSurfaces(info, startT, finishT)
        writeCurrent(startT, info)
        writeRest(finishT, info)
        startT.show(leash)
        finishT.show(leash)
        startT.apply()
        motion.start {
            finishCallback.onTransitionFinished(null)
            motion.wake()
        }
    }

    private fun applyBounds(
        info: TransitionInfo,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ) {
        val end = info.changes.firstOrNull { it.taskInfo?.taskId == rootTaskId }?.endAbsBounds
            ?.takeIf { !it.isEmpty } ?: pendingBounds
        if (end != null) {
            applyContentBounds(end)
            if (pendingBounds == end) pendingBounds = null
        }
        prepareTaskSurfaces(info, startT, finishT)
        writeCurrent(startT, info)
        writeCurrent(finishT, info)
        startT.apply()
        finishCallback.onTransitionFinished(null)
        if (pendingBounds == null) hideVeil()
        motion.wake()
    }

    private fun applyContentBounds(next: Rect) {
        bounds.set(next)
        contentWidth = next.width().coerceAtLeast(1)
        contentHeight = next.height().coerceAtLeast(1)
        decor?.setContentWidth(contentWidth)
    }

    private fun hideVeil() {
        if (resizing) return
        motion.veil.target = 0f
        motion.wake()
    }

    private fun animateClose(
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
        onFinished: () -> Unit = ::deleteRootIfIdle,
    ) {
        state = State.CLOSING
        decor?.dismissMenu()
        val leash = rootLeash
        if (leash == null) {
            startT.apply()
            finishCallback.onTransitionFinished(null)
            onFinished()
            return
        }
        finishT.hide(leash)
        startT.apply()
        motion.cancel()
        if (closeFromSwipe) {
            motion.configure(SWIPE_CLOSE_RESPONSE, 1f, FADE_OUT_RESPONSE)
            motion.scale.target = min(motion.scale.value, 1f) * SWIPE_CLOSE_SCALE
            motion.shiftY.target = motion.shiftY.value - dp(SWIPE_CLOSE_TRAVEL_DP)
        } else {
            pivotY = 0.5f
            motion.configure(CLOSE_RESPONSE, 1f, FADE_OUT_RESPONSE)
            motion.scale.target = CLOSE_SCALE
        }
        motion.alpha.target = 0f
        motion.start(until = { motion.alpha.value < HIDDEN_ALPHA }) {
            finishCallback.onTransitionFinished(null)
            onFinished()
        }
    }

    private fun animateMinimize(
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ) {
        val leash = rootLeash
        if (leash == null) {
            startT.apply()
            finishCallback.onTransitionFinished(null)
            return
        }
        writeRest(finishT)
        finishT.hide(leash)
        startT.apply()
        motion.cancel()
        settleScale()
        val icon = minimizedIconCenter()
        motion.configure(MINIMIZE_RESPONSE, 1f)
        motion.left.target = icon.x - placement.width() / 2f
        motion.top.target = icon.y - placement.height() / 2f
        motion.scale.target = minimizedScale()
        motion.alpha.target = 0f
        motion.start(until = { motion.alpha.value < HIDDEN_ALPHA }) {
            finishCallback.onTransitionFinished(null)
            if (state == State.MINIMIZED) {
                resetToPlacement()
                showMinimizedIcon()
            }
        }
    }

    private fun animateRestore(
        info: TransitionInfo,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ) {
        val leash = rootLeash
        if (leash == null) {
            startT.apply()
            finishCallback.onTransitionFinished(null)
            return
        }
        resetToPlacement()
        val icon = minimizedIconCenter()
        motion.left.snapTo(icon.x - placement.width() / 2f)
        motion.top.snapTo(icon.y - placement.height() / 2f)
        motion.scale.snapTo(minimizedScale())
        motion.alpha.snapTo(0f)
        motion.configure(OPEN_RESPONSE, OPEN_DAMPING, FADE_IN_RESPONSE)
        motion.left.target = placement.left.toFloat()
        motion.top.target = placement.top.toFloat()
        motion.scale.target = 1f
        motion.alpha.target = 1f
        playOpening(leash, info, startT, finishT, finishCallback)
    }

    private fun minimizedIconCenter(): Point {
        val display = controller.displayLayout()
        val displayWidth = display?.width() ?: placement.right
        val displayHeight = display?.height() ?: placement.bottom
        val offset = minimizedY ?: (-displayHeight * 0.35f).roundToInt()
        return Point(
            displayWidth - dp(MINIMIZED_ICON_INSET_DP).roundToInt(), displayHeight / 2 + offset
        )
    }

    private fun minimizedScale(): Float =
        (dp(MINIMIZED_ICON_SIZE_DP) / max(placement.width(), placement.height()))
            .coerceIn(0.05f, 1f)

    private fun animateFullscreen(
        info: TransitionInfo,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ) {
        val root = rootLeash
        if (root != null) {
            startT.hide(root)
            finishT.hide(root)
        }
        val change = info.changes.firstOrNull {
            it.taskInfo?.taskId == fullscreenTaskId && !TransitionUtil.isClosingMode(it.mode)
        }
        if (change == null) {
            startT.apply()
            finishCallback.onTransitionFinished(null)
            deleteRootIfIdle()
            return
        }
        val leash = change.leash
        val end = Rect(change.endAbsBounds)
        val endOffset = change.endRelOffset
        val start = currentVisualRect()
        motion.cancel()
        finishT.setMatrix(leash, 1f, 0f, 0f, 1f)
            .setPosition(leash, endOffset.x.toFloat(), endOffset.y.toFloat())
            .setWindowCrop(leash, end.width(), end.height())
            .setCornerRadius(leash, 0f)
            .setAlpha(leash, 1f)
            .show(leash)
        startT.show(leash).setAlpha(leash, 1f).setWindowCrop(leash, end.width(), end.height())
        applyExpandFrame(startT, leash, start, end, 0f)
        startT.apply()
        runAnimation(FULLSCREEN_DURATION_MS, EMPHASIZED_INTERPOLATOR, { fraction ->
            applyExpandFrame(transaction, leash, start, end, fraction)
            applyFrame(transaction)
        }) {
            finishCallback.onTransitionFinished(null)
            deleteRootIfIdle()
        }
    }

    private fun applyExpandFrame(
        t: SurfaceControl.Transaction,
        leash: SurfaceControl,
        start: RectF,
        end: Rect,
        fraction: Float,
    ) {
        val left = start.left + (end.left - start.left) * fraction
        val top = start.top + (end.top - start.top) * fraction
        val width = start.width() + (end.width() - start.width()) * fraction
        val height = start.height() + (end.height() - start.height()) * fraction
        val scale = max(
            width / end.width().coerceAtLeast(1),
            height / end.height().coerceAtLeast(1) * fraction
        ).coerceAtLeast(0.01f)
        t.setMatrix(leash, scale, 0f, 0f, scale)
            .setPosition(leash, left, top)
            .setWindowCrop(
                leash,
                min((width / scale).roundToInt(), end.width()),
                min((height / scale).roundToInt(), end.height())
            )
            .setCornerRadius(
                leash, dp(LmoFreeformDecor.CORNER_RADIUS_DP) * (1f - fraction) / scale
            )
    }

    private fun prepareTaskSurfaces(
        info: TransitionInfo,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
    ) {
        for (change in info.changes) {
            val task = change.taskInfo ?: continue
            if (task.parentTaskId != rootTaskId || TransitionUtil.isClosingMode(change.mode)) {
                continue
            }
            for (t in arrayOf(startT, finishT)) {
                t.show(change.leash)
                    .setAlpha(change.leash, 1f)
            }
        }
    }

    private fun resetToPlacement() {
        pivotY = 0.5f
        motion.left.snapTo(placement.left.toFloat())
        motion.top.snapTo(placement.top.toFloat())
        motion.width.snapTo(placement.width().toFloat())
        motion.height.snapTo(placement.height().toFloat())
        motion.scale.snapTo(1f)
        motion.shiftY.snapTo(0f)
        motion.alpha.snapTo(1f)
    }

    private fun onMotionFrame() {
        if (state == State.MINIMIZED && !motion.isAnimating) return
        if (state == State.RELEASED || state == State.FULLSCREEN || rootLeash == null) return
        writeCurrent(transaction)
        applyFrame(transaction)
    }

    private fun writeCurrent(t: SurfaceControl.Transaction, info: TransitionInfo? = null) {
        layout.width = motion.width.value.roundToInt().coerceAtLeast(1)
        layout.height = motion.height.value.roundToInt().coerceAtLeast(1)
        layout.ring = motion.ring.value
        layout.veil = motion.veil.value
        layout.bars = motion.bars.value
        layout.leftArc = motion.leftArc.value
        layout.rightArc = motion.rightArc.value
        writeWindow(
            t, info, motion.left.value, motion.top.value,
            motion.scale.value, motion.shiftY.value, motion.alpha.value
        )
    }

    private fun writeRest(t: SurfaceControl.Transaction, info: TransitionInfo? = null) {
        layout.width = placement.width().coerceAtLeast(1)
        layout.height = placement.height().coerceAtLeast(1)
        layout.ring = motion.ring.target
        layout.veil = motion.veil.target
        layout.bars = motion.bars.target
        layout.leftArc = motion.leftArc.target
        layout.rightArc = motion.rightArc.target
        writeWindow(
            t, info, placement.left.toFloat(), placement.top.toFloat(), 1f, 0f, 1f
        )
    }

    private fun writeWindow(
        t: SurfaceControl.Transaction,
        info: TransitionInfo?,
        left: Float,
        top: Float,
        scale: Float,
        shiftY: Float,
        alpha: Float,
    ) {
        val leash = rootLeash ?: return
        val decor = decor ?: return
        layout.scaleX = layout.width.toFloat() / contentWidth
        layout.scaleY = layout.height.toFloat() / contentHeight
        val outset = decor.outset
        rootCrop.set(-outset, -outset, layout.width + outset, layout.height + outset)
        t.setPosition(
            leash,
            left + layout.width * (1f - scale) / 2f,
            top + layout.height * (1f - scale) * pivotY + shiftY
        )
            .setMatrix(leash, scale, 0f, 0f, scale)
            .setWindowCrop(leash, rootCrop)
            .setCornerRadius(leash, 0f)
            .setShadowRadius(leash, 0f)
            .setAlpha(leash, alpha.coerceIn(0f, 1f))

        val radius = decor.contentRadius(layout.ring.coerceIn(0f, 1f)) /
                sqrt(layout.scaleX * layout.scaleY).coerceAtLeast(0.01f)
        for (i in 0 until leafLeashes.size()) {
            val taskId = leafLeashes.keyAt(i)
            val leaving = info?.changes?.any {
                it.taskInfo?.taskId == taskId && it.taskInfo?.parentTaskId != rootTaskId
            } ?: false
            if (!leaving) writeLeaf(t, leafLeashes.valueAt(i), radius)
        }
        info?.changes?.forEach {
            if (it.taskInfo?.parentTaskId == rootTaskId) writeLeaf(t, it.leash, radius)
        }
        decor.applyLayout(t, layout)
    }

    private fun writeLeaf(t: SurfaceControl.Transaction, leaf: SurfaceControl, radius: Float) {
        t.setPosition(leaf, 0f, 0f)
            .setMatrix(leaf, layout.scaleX, 0f, 0f, layout.scaleY)
            .setWindowCrop(leaf, contentWidth, contentHeight)
            .setCornerRadius(leaf, radius)
    }

    private fun resetLeaf(t: SurfaceControl.Transaction, leaf: SurfaceControl) {
        t.setPosition(leaf, 0f, 0f)
            .setMatrix(leaf, 1f, 0f, 0f, 1f)
            .setWindowCrop(leaf, null)
            .setCornerRadius(leaf, 0f)
    }

    private fun currentVisualRect(): RectF {
        val scale = motion.scale.value
        val width = motion.width.value * scale
        val height = motion.height.value * scale
        val left = motion.left.value + (motion.width.value - width) / 2f
        val top = motion.top.value + (motion.height.value - height) * pivotY + motion.shiftY.value
        return RectF(left, top, left + width, top + height)
    }

    private fun applyFrame(t: SurfaceControl.Transaction) {
        t.setFrameTimelineVsync(Choreographer.getInstance().vsyncId)
        t.apply()
    }

    private fun runAnimation(
        duration: Long,
        interpolator: Interpolator,
        update: (Float) -> Unit,
        end: (cancelled: Boolean) -> Unit,
    ) {
        cancelTimedAnimation()
        val anim = ValueAnimator.ofFloat(0f, 1f)
        anim.duration = duration
        anim.interpolator = interpolator
        anim.addUpdateListener { update(it.animatedValue as Float) }
        anim.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false

            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (animator === animation) animator = null
                if (!cancelled) update(1f)
                end(cancelled)
            }
        })
        animator = anim
        anim.start()
    }

    private fun cancelTimedAnimation() {
        animator?.let {
            animator = null
            it.cancel()
        }
    }

    fun cancelAnimation() {
        cancelTimedAnimation()
        motion.cancel()
    }

    fun onDecorTouched() {
        if (state != State.OPEN) return
        if (!isMini) controller.focusTask(topLeafTaskId)
    }

    fun setMiniPressed(pressed: Boolean) {
        if (!canInteract || !isMini) return
        motion.scale.configure(PRESS_RESPONSE, 1f)
        motion.scale.target = if (pressed) MINI_PRESSED_SCALE else 1f
        motion.wake()
    }

    fun beginMove() {
        if (!canInteract) return
        cancelAnimation()
        settleScale()
        moving = true
        moveStartLeft = motion.left.value
        moveStartTop = motion.top.value
    }

    fun moveBy(dx: Float, dy: Float) {
        if (!canInteract) return
        motion.left.snapTo(moveStartLeft + dx)
        motion.top.snapTo(moveStartTop + dy)
        motion.wake()
    }

    fun endMove(velocityX: Float, velocityY: Float) {
        moving = false
        if (!canInteract) return
        val left = motion.left.value + velocityX * FLING_SECONDS
        val top = motion.top.value + velocityY * FLING_SECONDS
        placement.offsetTo(left.roundToInt(), top.roundToInt())
        if (isMini) {
            snapMiniToEdge()
        } else {
            clampInto(placement, windowArea())
            normalPlacement.set(placement)
            rememberPlacement()
            liftAboveKeyboard()
        }
        motion.left.velocity = velocityX
        motion.top.velocity = velocityY
        settle()
    }

    fun beginResize(anchorRight: Boolean) {
        if (!canInteract) return
        cancelAnimation()
        settleScale()
        decor?.dismissMenu()
        resizing = true
        resizeLift = if (isMini || placement.top == normalPlacement.top) {
            0
        } else {
            normalPlacement.top - motion.top.value.roundToInt()
        }
        resizeAnchorRight = anchorRight
        resizeKeepsContent = true
        val left = motion.left.value.roundToInt()
        val top = motion.top.value.roundToInt()
        resizeStart.set(
            left, top,
            left + motion.width.value.roundToInt(), top + motion.height.value.roundToInt()
        )
        motion.configure(FOLLOW_RESPONSE, 1f)
        motion.scale.target = 1f
        motion.alpha.target = 1f
        updateArcs()
        motion.wake()
    }

    fun resizeBy(dx: Float, dy: Float): Boolean {
        if (!canInteract || !resizing) return false
        val display = displaySize()
        val area = windowArea()
        val rawWidth = (resizeStart.width() + dx).coerceAtLeast(1f)
        val rawHeight = (resizeStart.height() + dy).coerceAtLeast(1f)
        val contentRatio = contentRatio()
        var ratio = (rawWidth / rawHeight).coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
        resizeKeepsContent = abs(ln(ratio / contentRatio)) < ASPECT_LOCK_TOLERANCE
        if (resizeKeepsContent) ratio = contentRatio

        val wasMini = isMini
        val requested = sqrt(rawWidth * rawHeight)
        if (canMinimize) {
            val threshold = display * if (isMini) MINI_EXIT_SIZE else MINI_ENTER_SIZE
            isMini = requested < threshold
        }
        val minimum = display * if (canMinimize) MINI_MIN_SIZE else NORMAL_MIN_SIZE
        val size = fitSize(max(requested, minimum), ratio, area)
        motion.width.target = size.x.toFloat()
        motion.height.target = size.y.toFloat()
        motion.left.target =
            (if (resizeAnchorRight) resizeStart.right - size.x else resizeStart.left).toFloat()
        motion.top.target = resizeStart.top.toFloat()
        motion.veil.target = if (resizeKeepsContent) 0f else 1f
        if (wasMini != isMini) updateMiniChrome()
        motion.wake()
        return wasMini != isMini
    }

    fun endResize() {
        if (!resizing) return
        resizing = false
        if (!canInteract) return
        val area = windowArea()
        val ratio = motion.width.target / motion.height.target.coerceAtLeast(1f)
        val current = sqrt(motion.width.target * motion.height.target)
        val wanted = displaySize() * if (isMini) MINI_SIZE else NORMAL_MIN_SIZE
        val size = fitSize(if (isMini) wanted else max(current, wanted), ratio, area)
        val left = if (resizeAnchorRight) resizeStart.right - size.x else resizeStart.left
        placement.set(left, resizeStart.top, left + size.x, resizeStart.top + size.y)
        if (isMini) {
            snapMiniToEdge()
        } else {
            normalPlacement.set(placement)
            normalPlacement.offset(0, resizeLift)
            clampInto(normalPlacement, area)
            rememberPlacement()
            liftAboveKeyboard()
        }
        highlightArcs()
        settle(keepContent = resizeKeepsContent)
    }

    fun expandFromMini() {
        if (!canInteract || !isMini) return
        cancelAnimation()
        settleScale()
        val area = windowArea()
        val ratio = contentRatio()
        val wanted = max(
            sqrt(normalPlacement.width().toFloat() * normalPlacement.height()),
            displaySize() * NORMAL_MIN_SIZE
        )
        val size = fitSize(wanted, ratio, area)
        val centerX = normalPlacement.centerX()
        val top = normalPlacement.top
        val left = centerX - size.x / 2
        isMini = false
        placement.set(left, top, left + size.x, top + size.y)
        clampInto(placement, area)
        normalPlacement.set(placement)
        liftAboveKeyboard()
        updateMiniChrome()
        highlightArcs()
        settle()
        controller.focusTask(topLeafTaskId)
    }

    fun onKeyboardChanged(top: Int) {
        if (keyboardTop == top) return
        keyboardTop = top
        avoidKeyboard()
    }

    private fun avoidKeyboard() {
        if (!canInteract || isMini || moving || resizing) return
        val previousTop = placement.top
        liftAboveKeyboard()
        if (placement.top != previousTop) {
            decor?.dismissMenu()
            if (placement.top < previousTop) {
                motion.top.configure(KEYBOARD_SHOW_RESPONSE, KEYBOARD_SHOW_DAMPING)
            } else {
                motion.top.configure(KEYBOARD_HIDE_RESPONSE, 1f)
            }
            motion.top.target = placement.top.toFloat()
            motion.wake()
        }
        commitBounds(keepContent = true)
    }

    private fun liftAboveKeyboard() {
        if (isMini) return
        placement.set(normalPlacement)
        if (keyboardTop == NO_KEYBOARD) return
        val area = areaAboveKeyboard()
        if (placement.bottom <= area.bottom) return
        placement.offsetTo(
            placement.left,
            max(area.top, area.bottom - placement.height()).coerceAtMost(placement.top)
        )
    }

    private fun areaAboveKeyboard(): Rect {
        val area = windowArea()
        if (keyboardTop != NO_KEYBOARD) {
            val margin = dp(WINDOW_MARGIN_DP).roundToInt()
            area.bottom = min(area.bottom, keyboardTop - margin).coerceAtLeast(area.top)
        }
        return area
    }

    private fun settleScale() {
        pivotY = 0.5f
        motion.shiftY.snapTo(0f)
        motion.alpha.snapTo(1f)
        motion.scale.target = 1f
    }

    private fun settle(keepContent: Boolean = true) {
        motion.configure(SETTLE_RESPONSE, SETTLE_DAMPING)
        targetPlacement()
        motion.scale.target = 1f
        updateArcs()
        decor?.setMini(isMini, placement.width(), placement.height())
        motion.wake()
        commitBounds(keepContent)
    }

    private fun targetPlacement() {
        motion.left.target = placement.left.toFloat()
        motion.top.target = placement.top.toFloat()
        motion.width.target = placement.width().toFloat()
        motion.height.target = placement.height().toFloat()
    }

    private fun commitBounds(keepContent: Boolean) {
        if (state != State.OPEN) return
        val root = rootInfo ?: return
        val current = pendingBounds ?: bounds
        val next = contentBounds(if (keepContent) current else normalizedContent())
        if (next == current) {
            if (pendingBounds == null) hideVeil()
            return
        }
        pendingBounds = next
        controller.startTransition(
            TRANSIT_CHANGE,
            WindowContainerTransaction().setBounds(root.token, next),
            this, Action.BOUNDS
        )
    }

    private fun contentRatio(): Float {
        val content = pendingBounds ?: bounds
        return content.width().toFloat() / content.height().coerceAtLeast(1)
    }

    private fun fitSize(size: Float, ratio: Float, area: Rect): Point {
        val width = size * sqrt(ratio)
        val height = size / sqrt(ratio)
        val fit = min(
            1f,
            min(area.width() / width, area.height() * MAX_HEIGHT_FRACTION / height)
        )
        return Point(
            (width * fit).roundToInt().coerceAtLeast(1),
            (height * fit).roundToInt().coerceAtLeast(1)
        )
    }

    private fun displaySize(layout: DisplayLayout? = controller.displayLayout()): Float {
        val display = layout ?: return referenceSize.toFloat()
        return sqrt(display.width().toFloat() * display.height())
    }

    private fun windowArea(layout: DisplayLayout? = controller.displayLayout()): Rect {
        val area = controller.stableBounds(layout)
        val margin = dp(WINDOW_MARGIN_DP).roundToInt()
        if (area.width() > 2 * margin && area.height() > 2 * margin) area.inset(margin, margin)
        return area
    }

    private fun snapMiniToEdge() {
        val area = areaAboveKeyboard()
        val ring = dp(LmoFreeformDecor.MINI_RING_DP).roundToInt()
        area.inset(ring, ring)
        val left = if (placement.centerX() < area.centerX()) {
            area.left
        } else {
            area.right - placement.width()
        }
        placement.offsetTo(left, placement.top)
        clampInto(placement, area)
    }

    private fun updateMiniChrome() {
        motion.ring.target = if (isMini) 1f else 0f
        motion.bars.target = if (isMini) 0f else 1f
        if (isMini) decor?.dismissMenu()
        if (!isMini) decor?.setMini(false, 0, 0)
        motion.wake()
    }

    private fun highlightArcs() {
        arcsHighlighted = true
        controller.mainExecutor.removeCallbacks(arcsIdleRunnable)
        controller.mainExecutor.executeDelayed(arcsIdleRunnable, ARC_HIGHLIGHT_MS)
    }

    private fun updateArcs() {
        if (state == State.RELEASED) return
        val display = controller.displayLayout()
        val leftIsPrimary = display == null || placement.exactCenterX() >= display.width() / 2f
        val primary = if (isMini || arcsHighlighted) 1f else IDLE_ARC_ALPHA
        val secondary = if (arcsHighlighted && !isMini) 1f else 0f
        if (resizing) {
            motion.leftArc.target = if (resizeAnchorRight) 1f else 0f
            motion.rightArc.target = if (resizeAnchorRight) 0f else 1f
        } else {
            motion.leftArc.target = if (leftIsPrimary) primary else secondary
            motion.rightArc.target = if (leftIsPrimary) secondary else primary
        }
        motion.wake()
    }

    fun updatePillDrag(deltaY: Float) {
        if (!canInteract) return
        cancelAnimation()
        pivotY = 1f
        val distance = max(motion.height.value, dp(PILL_SCALE_DISTANCE_DP))
        val delta = if (canEnterFullscreen) deltaY else deltaY.coerceAtMost(0f)
        val scale = max(0.01f, 1f + delta / distance)
        motion.scale.snapTo(scale)
        motion.shiftY.snapTo(if (scale < 1f) deltaY * 0.12f else 0f)
        motion.alpha.snapTo(min(scale, 1f))
        motion.wake()
    }

    fun resetPillDrag() {
        motion.configure(SETTLE_RESPONSE, SETTLE_DAMPING)
        targetPlacement()
        motion.scale.target = 1f
        motion.shiftY.target = 0f
        motion.alpha.target = 1f
        motion.wake()
    }

    fun goBack() {
        if (!canInteract) return
        controller.sendBack(topLeafTaskId)
    }

    fun showActions() {
        if (!canInteract || isMini) return
        val behind = controller.taskBehind(this)
        val leaf = leaves.lastOrNull()
        val canSplit = canEnterFullscreen && behind != null && leaf != null &&
                controller.canSplit(leaf, behind)
        val canSwap = canEnterFullscreen && behind != null
        decor?.showMenu(
            placement.centerX(), placement.top + dp(MENU_OFFSET_DP).roundToInt(),
            listOf(
                LmoFreeformMenu.Item(LmoFreeformMenu.ITEM_FULLSCREEN, canEnterFullscreen) {
                    enterFullscreen()
                },
                LmoFreeformMenu.Item(LmoFreeformMenu.ITEM_SPLIT, canSplit) { enterSplit() },
                LmoFreeformMenu.Item(LmoFreeformMenu.ITEM_MINIMIZE, canMinimize) { minimize() },
                LmoFreeformMenu.Item(LmoFreeformMenu.ITEM_CLOSE, true) { close() },
                LmoFreeformMenu.Item(LmoFreeformMenu.ITEM_SWAP, canSwap) { swapWithBehind() }
            )
        )
    }

    private fun enterSplit() {
        if (!canInteract) return
        val leaf = leaves.lastOrNull() ?: return
        val behind = controller.taskBehind(this) ?: return
        if (!controller.canSplit(leaf, behind)) return
        movingToSplit = true
        if (!controller.enterSplit(leaf)) movingToSplit = false
    }

    private fun swapWithBehind() {
        if (!canInteract) return
        val behind = controller.taskBehind(this) ?: return
        val component = behind.realActivity ?: behind.baseActivity ?: return
        if (!enterFullscreen()) return
        controller.startApp(
            LaunchRequest(
                component.packageName, component.className, behind.userId, behind.taskId,
                null, request.densityDpi
            )
        )
    }

    fun bringToFront() {
        when (state) {
            State.MINIMIZED -> restore()
            State.OPEN -> {
                val root = rootInfo ?: return
                expandFromMini()
                controller.taskOrganizer.applyTransaction(
                    WindowContainerTransaction().reorder(root.token, true)
                )
                controller.focusTask(topLeafTaskId)
            }
            else -> Unit
        }
    }

    fun minimize() {
        if (!canInteract || !canMinimize) return
        val root = rootInfo ?: return
        state = State.MINIMIZED
        keyboardTop = NO_KEYBOARD
        liftAboveKeyboard()
        decor?.dismissMenu()
        controller.startTransition(
            TRANSIT_TO_BACK,
            WindowContainerTransaction().setHidden(root.token, true),
            this, Action.MINIMIZE
        )
    }

    fun restore() {
        if (state != State.MINIMIZED) return
        val root = rootInfo ?: return
        cancelAnimation()
        minimizedIcon?.remove()
        minimizedIcon = null
        moving = false
        state = State.OPEN
        controller.startTransition(
            TRANSIT_TO_FRONT,
            WindowContainerTransaction()
                .setHidden(root.token, false)
                .reorder(root.token, true),
            this, Action.RESTORE
        )
        commitBounds(keepContent = true)
        controller.focusTask(topLeafTaskId)
    }

    private fun showMinimizedIcon() {
        if (minimizedIcon != null) return
        val icon = LmoFreeformMinimizedIcon(controller, this)
        if (icon.show()) {
            minimizedIcon = icon
        } else {
            restore()
        }
    }

    @JvmOverloads
    fun close(fromSwipe: Boolean = false) {
        if (state != State.OPEN && state != State.MINIMIZED) return
        val root = rootInfo ?: return
        closeFromSwipe = fromSwipe && state == State.OPEN
        state = State.CLOSING
        minimizedIcon?.remove()
        minimizedIcon = null
        decor?.dismissMenu()
        val wct = WindowContainerTransaction()
        if (leaves.isEmpty()) {
            wct.removeRootTask(root.token)
        } else {
            leaves.forEach { wct.removeTask(it.token) }
        }
        controller.startTransition(TRANSIT_CLOSE, wct, this, Action.CLOSE)
    }

    fun minimizeToRecents() {
        if (!canInteract) return
        val root = rootInfo ?: return
        if (!canMinimize || leaves.isEmpty()) {
            close(fromSwipe = true)
            return
        }
        closeFromSwipe = true
        state = State.CLOSING
        decor?.dismissMenu()
        controller.startTransition(
            TRANSIT_TO_BACK,
            WindowContainerTransaction().setHidden(root.token, true),
            this, Action.TO_RECENTS
        )
    }

    /** Moves the hidden tasks behind everything else as regular tasks, then drops the window. */
    private fun releaseToRecents() {
        if (state != State.CLOSING) return
        if (leaves.isNotEmpty()) {
            // Only the root was hidden by the transition. Hide the tasks as well, like any other
            // background task, so that they can't show through a translucent launcher.
            val t = SurfaceControl.Transaction()
            for (i in 0 until leafLeashes.size()) {
                val leash = leafLeashes.valueAt(i)
                resetLeaf(t, leash)
                t.hide(leash)
            }
            t.apply()
            val wct = WindowContainerTransaction()
            // Each task goes to the bottom, so start from the top one to keep their order.
            for (leaf in leaves.asReversed()) {
                wct.reparent(leaf.token, null, false)
                    .setWindowingMode(leaf.token, WINDOWING_MODE_UNDEFINED)
                    .setBounds(leaf.token, Rect())
                    .setTaskForceExcludedFromRecents(leaf.token, false)
            }
            controller.taskOrganizer.applyTransaction(wct)
        }
        // With tasks left, the root is deleted once they have all vanished from it.
        deleteRootIfIdle()
    }

    fun enterFullscreen(): Boolean {
        if (!canInteract || !canEnterFullscreen) return false
        val leaf = leaves.lastOrNull() ?: return false
        state = State.FULLSCREEN
        fullscreenTaskId = leaf.taskId
        decor?.dismissMenu()
        val wct = WindowContainerTransaction()
            .reparent(leaf.token, null, true)
            .setWindowingMode(leaf.token, WINDOWING_MODE_UNDEFINED)
            .setBounds(leaf.token, Rect())
            .setTaskForceExcludedFromRecents(leaf.token, false)
            .reorder(leaf.token, true)
        controller.startTransition(TRANSIT_CHANGE, wct, this, Action.FULLSCREEN)
        controller.focusTask(leaf.taskId)
        return true
    }

    fun onDisplayChanging(layout: DisplayLayout, wct: WindowContainerTransaction) {
        val root = rootInfo ?: return
        if (state != State.OPEN && state != State.MINIMIZED) return
        cancelAnimation()
        moving = false
        resizing = false
        keyboardTop = NO_KEYBOARD
        val size = defaultSize(layout.width(), layout.height())
        val oldLayout = controller.displayLayout()
        val oldWidth = oldLayout?.width()?.coerceAtLeast(1) ?: layout.width()
        val oldHeight = oldLayout?.height()?.coerceAtLeast(1) ?: layout.height()
        val centerX = placement.exactCenterX() / oldWidth * layout.width()
        val centerY = placement.exactCenterY() / oldHeight * layout.height()
        val left = (centerX - size.x / 2f).roundToInt()
        val top = (centerY - size.y / 2f).roundToInt()
        referenceSize = min(size.x, size.y).coerceAtLeast(1)
        if (!restorePlacement(layout)) {
            placement.set(left, top, left + size.x, top + size.y)
            clampInto(placement, windowArea(layout))
        }
        normalPlacement.set(placement)
        pendingBounds = null
        isMini = false
        applyContentBounds(contentBounds(normalizedContent(), layout))
        updateMiniChrome()
        motion.veil.snapTo(0f)
        resetToPlacement()
        updateArcs()
        wct.setBounds(root.token, bounds)
        minimizedIcon?.onDisplayChanged(layout)
    }

    fun refreshChrome() {
        val leash = rootLeash ?: return
        if (state == State.CLOSING || state == State.RELEASED) return
        decor?.dismissMenu()
        val old = decor
        val next = LmoFreeformDecor(this, controller)
        if (!next.attach(leash, contentWidth, contentHeight)) return
        decor = next
        old?.release()
        updateAppearance()
        moving = false
        if (state == State.OPEN) {
            if (resizing) endResize() else settle()
        } else {
            next.setMini(isMini, placement.width(), placement.height())
        }
        if (state == State.MINIMIZED) {
            minimizedIcon?.remove()
            minimizedIcon = null
            showMinimizedIcon()
        }
    }

    private fun abort() {
        state = State.CLOSING
        deleteRootIfIdle()
    }

    private fun deleteRootIfIdle() {
        if (state != State.CLOSING && state != State.FULLSCREEN) return
        if (leaves.isNotEmpty() || animator != null || motion.isAnimating) return
        if (controller.hasPendingTransition(this)) return
        deleteRoot()
    }

    private fun deleteRoot() {
        val root = rootInfo
        if (root == null) {
            release()
            return
        }
        if (!controller.taskOrganizer.deleteRootTask(root.token)) release()
    }

    private fun release() {
        if (state == State.RELEASED) return
        state = State.RELEASED
        controller.mainExecutor.removeCallbacks(arcsIdleRunnable)
        cancelTimedAnimation()
        motion.release()
        decor?.release()
        decor = null
        minimizedIcon?.remove()
        minimizedIcon = null
        controller.mainExecutor.execute { controller.taskOrganizer.removeListener(this) }
        controller.onWindowReleased(this)
    }

    private fun clampInto(rect: Rect, area: Rect) {
        if (area.isEmpty) return
        val dx = when {
            rect.width() > area.width() || rect.left < area.left -> area.left - rect.left
            rect.right > area.right -> area.right - rect.right
            else -> 0
        }
        val dy = when {
            rect.height() > area.height() || rect.top < area.top -> area.top - rect.top
            rect.bottom > area.bottom -> area.bottom - rect.bottom
            else -> 0
        }
        rect.offset(dx, dy)
    }

    private fun dp(value: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics
    )

    override fun toString(): String = "LmoFreeformWindow{${request.freeformId} root=$rootTaskId}"

    private companion object {
        const val TAG = LmoFreeformController.TAG
        const val MIN_DENSITY_DPI = 120
        const val SIDE_MARGIN_PX = 80
        const val WINDOW_MARGIN_DP = 8f
        const val MENU_OFFSET_DP = 10f
        const val PILL_SCALE_DISTANCE_DP = 180f
        const val SWIPE_CLOSE_TRAVEL_DP = 48f
        const val MINIMIZED_ICON_INSET_DP = 32f
        const val MINIMIZED_ICON_SIZE_DP = 64f
        const val MIN_ASPECT_RATIO = 0.5f
        const val MAX_ASPECT_RATIO = 1.78f
        const val ASPECT_LOCK_TOLERANCE = 0.2f
        const val MAX_HEIGHT_FRACTION = 0.9f
        const val MINI_MIN_SIZE = 0.19f
        const val MINI_SIZE = 0.215f
        const val MINI_ENTER_SIZE = 0.31f
        const val MINI_EXIT_SIZE = 0.345f
        const val NORMAL_MIN_SIZE = 0.35f
        const val MINI_PRESSED_SCALE = 0.95f
        const val OPEN_START_SCALE = 0.8f
        const val CLOSE_SCALE = 0.8f
        const val SWIPE_CLOSE_SCALE = 0.4f
        const val HIDDEN_ALPHA = 0.02f
        const val IDLE_ARC_ALPHA = 0.7f
        const val FLING_SECONDS = 0.1f
        const val OPEN_RESPONSE = 0.38f
        const val OPEN_DAMPING = 0.82f
        const val FADE_IN_RESPONSE = 0.2f
        const val FADE_OUT_RESPONSE = 0.2f
        const val CLOSE_RESPONSE = 0.3f
        const val SWIPE_CLOSE_RESPONSE = 0.3f
        const val MINIMIZE_RESPONSE = 0.32f
        const val SETTLE_RESPONSE = 0.36f
        const val SETTLE_DAMPING = 0.8f
        const val KEYBOARD_SHOW_RESPONSE = 0.34f
        const val KEYBOARD_SHOW_DAMPING = 0.86f
        const val KEYBOARD_HIDE_RESPONSE = 0.46f
        const val FOLLOW_RESPONSE = 0.16f
        const val PRESS_RESPONSE = 0.22f
        const val ARC_HIGHLIGHT_MS = 1200L
        const val FULLSCREEN_DURATION_MS = 380L
        val EMPHASIZED_INTERPOLATOR = PathInterpolator(0.2f, 0f, 0f, 1f)
    }
}
