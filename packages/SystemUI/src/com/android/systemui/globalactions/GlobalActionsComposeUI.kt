/*
 * Copyright (C) 2024-2026 Lunaris AOSP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:OptIn(ExperimentalFoundationApi::class)

package com.android.systemui.globalactions

import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.WindowManager
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.android.systemui.globalactions.GlobalActionsDialogLite.Action
import com.android.systemui.globalactions.GlobalActionsDialogLite.EmergencyAction
import com.android.systemui.globalactions.GlobalActionsDialogLite.LockAction
import com.android.systemui.globalactions.GlobalActionsDialogLite.LockDownAction
import com.android.systemui.globalactions.GlobalActionsDialogLite.LongPressAction
import com.android.systemui.globalactions.GlobalActionsDialogLite.RestartAction
import com.android.systemui.globalactions.GlobalActionsDialogLite.RestartBootloaderAction
import com.android.systemui.globalactions.GlobalActionsDialogLite.RestartRecoveryAction
import com.android.systemui.globalactions.GlobalActionsDialogLite.RestartSystemAction
import com.android.systemui.globalactions.GlobalActionsDialogLite.RestartSystemUIAction
import com.android.systemui.globalactions.GlobalActionsDialogLite.ShutDownAction
import com.android.systemui.globalactions.GlobalActionsDialogLite.SilentModeTriStateAction
import com.android.systemui.globalactions.GlobalActionsDialogLite.UsersAction
import com.android.systemui.res.R
import com.android.systemui.statusbar.BlurUtils
import com.android.systemui.statusbar.policy.KeyguardStateController
import kotlin.math.roundToInt
import lineageos.providers.LineageSettings

private enum class GlobalActionsView {
    MAIN,
    EXTRA_ACTIONS,
    RESTART_OPTIONS,
    USERS,
    CONFIRMATION
}

private val VividRed = Color(0xFFFA4141)

@Composable
private fun rememberHapticClick(): () -> Unit {
    val view = LocalView.current
    return remember(view) {
        { view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK) }
    }
}

@Composable
private fun rememberWindowBlursEnabled(blurUtils: BlurUtils): Boolean {
    val context = LocalContext.current
    var disabled by remember {
        mutableStateOf(
            Settings.Global.getInt(context.contentResolver,
                Settings.Global.DISABLE_WINDOW_BLURS, 0) == 1
        )
    }
    DisposableEffect(context) {
        val uri = Settings.Global.getUriFor(Settings.Global.DISABLE_WINDOW_BLURS)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                disabled = Settings.Global.getInt(
                    context.contentResolver, Settings.Global.DISABLE_WINDOW_BLURS, 0
                ) == 1
            }
        }
        context.contentResolver.registerContentObserver(uri, false, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return !disabled && blurUtils.supportsBlursOnWindows()
}

private fun getActionLabel(
    action: Action,
    context: Context,
    confirmation: Boolean = false
): String {
    if (confirmation && (action is RestartAction || action is RestartSystemAction)) {
        return context.getString(com.android.internal.R.string.global_action_restart)
    }
    return action.getMessage()?.toString()
        ?: context.getString(action.getMessageResId())
}

private fun isGridAction(action: Action): Boolean =
    action is EmergencyAction || action is LockDownAction || action is LockAction ||
        action is ShutDownAction || action is RestartAction

class GlobalActionsComposeUI(
    context: Context,
    private val actions: List<Action>,
    private val restartActions: List<Action>,
    private val userActions: List<Action>,
    private val userContext: Context,
    private val keyguardStateController: KeyguardStateController,
    private val canShowAdvancedRestart: () -> Boolean,
    private val onActionClick: (Action) -> Boolean,
    private val onActionLongClick: (Action) -> Boolean,
    private val onUserInteraction: Runnable,
    private val blurUtils: BlurUtils,
    private val sliderStyle: Boolean
) : Dialog(context, R.style.Theme_SystemUI_Dialog_GlobalActionsLite),
    LifecycleOwner,
    SavedStateRegistryOwner {

    private var backHandler: () -> Unit = { dismiss() }

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window?.apply {
            setType(WindowManager.LayoutParams.TYPE_VOLUME_OVERLAY)
            addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
            WindowCompat.setDecorFitsSystemWindows(this, false)

            setDimAmount(if (blurUtils.supportsBlursOnWindows()) 0.5f else 0.7f)

            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
        }

        val composeView = ComposeView(context).apply {
            setViewTreeLifecycleOwner(this@GlobalActionsComposeUI)
            setViewTreeSavedStateRegistryOwner(this@GlobalActionsComposeUI)
            setWindowInsetsAnimationCallback(null)
            fitsSystemWindows = false

            setContent {
                MaterialExpressiveTheme {
                    val advancedRestartAvailable = rememberAdvancedRestartAvailable()
                    GlobalActionsScreen(
                        actions = actions,
                        restartActions = restartActions,
                        userActions = userActions,
                        advancedRestartAvailable = advancedRestartAvailable,
                        registerBackHandler = { backHandler = it },
                        sliderStyle = sliderStyle,
                        onActionClick = onActionClick,
                        onActionLongClick = onActionLongClick,
                        blurUtils = blurUtils,
                        realDismiss = {
                            dismiss()
                        }
                    )
                }
            }
        }

        savedStateRegistryController.performRestore(null)
        setContentView(composeView)

        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    @Composable
    private fun rememberAdvancedRestartAvailable(): Boolean {
        var available by remember { mutableStateOf(canShowAdvancedRestart()) }
        DisposableEffect(Unit) {
            val resolver = userContext.contentResolver
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    available = canShowAdvancedRestart()
                }
            }
            val keyguardCallback = object : KeyguardStateController.Callback {
                override fun onKeyguardShowingChanged() {
                    available = canShowAdvancedRestart()
                }

                override fun onUnlockedChanged() {
                    available = canShowAdvancedRestart()
                }
            }
            resolver.registerContentObserver(
                LineageSettings.Secure.getUriFor(LineageSettings.Secure.ADVANCED_REBOOT),
                false,
                observer
            )
            resolver.registerContentObserver(
                LineageSettings.Secure.getUriFor(LineageSettings.Secure.ADVANCED_REBOOT_SECURED),
                false,
                observer
            )
            keyguardStateController.addCallback(keyguardCallback)
            available = canShowAdvancedRestart()
            onDispose {
                keyguardStateController.removeCallback(keyguardCallback)
                resolver.unregisterContentObserver(observer)
            }
        }
        return available
    }

    private val backCallback = OnBackInvokedCallback { backHandler() }

    override fun onStart() {
        super.onStart()
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback
        )
        if (lifecycleRegistry.currentState != Lifecycle.State.STARTED) {
            lifecycleRegistry.currentState = Lifecycle.State.STARTED
        }
    }

    override fun onStop() {
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback)
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onStop()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        onUserInteraction.run()
        return super.dispatchTouchEvent(ev)
    }
}

@Composable
private fun MaterialExpressiveTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val darkTheme = isSystemInDarkTheme()

    val colorScheme = remember(context, darkTheme) {
        if (darkTheme) {
            val accentPrimary = Color(context.getColor(android.R.color.system_accent1_200))
            val accentSecondary = Color(context.getColor(android.R.color.system_accent2_200))
            val surfaceContainer = Color(context.getColor(android.R.color.system_neutral1_900))
            val surfaceVariant = Color(context.getColor(android.R.color.system_neutral2_800))

            darkColorScheme(
                primary = accentPrimary,
                secondary = accentSecondary,
                surface = surfaceContainer,
                surfaceVariant = surfaceVariant,
                onSurface = Color.White,
                background = Color.Transparent,
                error = Color(0xFFE25C5C),
                onError = Color(0xFF410002)
            )
        } else {
            val accentPrimary = Color(context.getColor(android.R.color.system_accent1_600))
            val accentSecondary = Color(context.getColor(android.R.color.system_accent2_600))
            val surfaceContainer = Color(context.getColor(android.R.color.system_neutral1_50))
            val surfaceVariant = Color(context.getColor(android.R.color.system_neutral2_100))

            lightColorScheme(
                primary = accentPrimary,
                secondary = accentSecondary,
                surface = surfaceContainer,
                surfaceVariant = surfaceVariant,
                onSurface = Color.Black,
                background = Color.Transparent,
                onSurfaceVariant = Color.DarkGray,
                error = Color(0xFFB3261E),
                onError = Color.White
            )
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = Shapes(
            small = RoundedCornerShape(20.dp),
            medium = RoundedCornerShape(28.dp),
            large = RoundedCornerShape(36.dp)
        ),
        content = content
    )
}

@Composable
private fun GlobalActionsScreen(
    actions: List<Action>,
    restartActions: List<Action>,
    userActions: List<Action>,
    sliderStyle: Boolean,
    advancedRestartAvailable: Boolean,
    onActionClick: (Action) -> Boolean,
    onActionLongClick: (Action) -> Boolean,
    registerBackHandler: (() -> Unit) -> Unit,
    blurUtils: BlurUtils,
    realDismiss: () -> Unit
) {
    val blurEnabled = rememberWindowBlursEnabled(blurUtils)
    var currentView by remember { mutableStateOf(GlobalActionsView.MAIN) }
    var confirmation by remember { mutableStateOf<Action?>(null) }
    var exiting by remember { mutableStateOf(false) }
    val visibleState = remember { MutableTransitionState(false).apply { targetState = true } }
    val context = LocalContext.current
    val restart = actions.filterIsInstance<RestartAction>().firstOrNull()
    val shutdown = actions.filterIsInstance<ShutDownAction>().firstOrNull()
    val emergency = actions.filterIsInstance<EmergencyAction>().firstOrNull()
    val extraActions = remember(actions) {
        actions.filter { it != restart && it != shutdown && it != emergency }
    }
    val availableRestartActions = if (advancedRestartAvailable && restart != null) {
        restartActions
    } else {
        emptyList()
    }
    val systemUi = availableRestartActions.filterIsInstance<RestartSystemUIAction>().firstOrNull()
    val recovery = availableRestartActions.filterIsInstance<RestartRecoveryAction>().firstOrNull()
    val extraRestartActions = availableRestartActions.filter {
        it !is RestartSystemAction && it != systemUi && it != recovery
    }

    LaunchedEffect(visibleState.isIdle, exiting) {
        if (exiting && visibleState.isIdle) realDismiss()
    }

    fun startExit() {
        exiting = true
        visibleState.targetState = false
    }

    fun performAction(action: Action) {
        if (!exiting && onActionClick(action)) startExit()
    }

    val hasRestartOptions = if (sliderStyle) {
        extraRestartActions.isNotEmpty()
    } else {
        availableRestartActions.any { it !is RestartSystemAction }
    }
    LaunchedEffect(hasRestartOptions, currentView) {
        if (!hasRestartOptions && currentView == GlobalActionsView.RESTART_OPTIONS) {
            currentView = GlobalActionsView.MAIN
            confirmation = null
        }
    }

    val dismissOrGoBack: () -> Unit = {
        if (!exiting) {
            when {
                confirmation != null -> confirmation = null
                currentView != GlobalActionsView.MAIN -> {
                    currentView = if (currentView == GlobalActionsView.USERS && sliderStyle) {
                        GlobalActionsView.EXTRA_ACTIONS
                    } else {
                        GlobalActionsView.MAIN
                    }
                }
                else -> startExit()
            }
        }
    }
    SideEffect { registerBackHandler(dismissOrGoBack) }

    fun isActive(view: GlobalActionsView): Boolean =
        !exiting && confirmation == null && currentView == view

    fun selectAction(action: Action, view: GlobalActionsView) {
        if (!isActive(view)) return
        when (action) {
            is ShutDownAction -> confirmation = action
            is RestartAction -> {
                if (!hasRestartOptions) {
                    confirmation = action
                } else {
                    currentView = GlobalActionsView.RESTART_OPTIONS
                }
            }
            is UsersAction -> currentView = GlobalActionsView.USERS
            else -> performAction(action)
        }
    }

    fun longPressAction(action: Action, view: GlobalActionsView) {
        if (isActive(view) && onActionLongClick(action)) startExit()
    }

    Box(Modifier.fillMaxSize()) {
        val onBackdropTap by rememberUpdatedState(dismissOrGoBack)
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures { onBackdropTap() }
        })
        Box(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center
        ) {
            AnimatedVisibility(
                visibleState = visibleState,
                enter = fadeIn(tween(300)) + scaleIn(initialScale = 0.95f),
                exit = fadeOut(tween(250)) + scaleOut(targetScale = 0.95f)
            ) {
                AnimatedContent(
                    targetState = if (confirmation != null) GlobalActionsView.CONFIRMATION
                        else currentView,
                    transitionSpec = {
                        (fadeIn(tween(220)) + scaleIn(initialScale = 0.9f))
                            .togetherWith(fadeOut(tween(200)))
                    },
                    label = "power_menu_screen"
                ) { screen ->
                    when (screen) {
                        GlobalActionsView.CONFIRMATION -> confirmation?.let { action ->
                            ConfirmationSliderView(
                                title = if (action is RestartSystemUIAction) {
                                    stringResource(R.string.power_menu_choice_systemui)
                                } else {
                                    getActionLabel(action, context, confirmation = true)
                                },
                                message = stringResource(when (action) {
                                    is ShutDownAction -> R.string.power_menu_slide_to_power_off
                                    is RestartRecoveryAction -> R.string.power_menu_slide_to_recovery
                                    is RestartBootloaderAction -> R.string.power_menu_slide_to_bootloader
                                    else -> R.string.power_menu_slide_to_restart
                                }),
                                icon = when (action) {
                                    is ShutDownAction -> Icons.Rounded.PowerSettingsNew
                                    is RestartRecoveryAction -> Icons.Rounded.MedicalServices
                                    is RestartBootloaderAction -> Icons.Rounded.Settings
                                    else -> Icons.Rounded.Refresh
                                },
                                color = VividRed,
                                onConfirm = {
                                    if (confirmation == action) performAction(action)
                                },
                                onCancel = dismissOrGoBack,
                                blurEnabled = blurEnabled
                            )
                        }
                        GlobalActionsView.RESTART_OPTIONS -> {
                            val rebootChoices = when {
                                sliderStyle -> extraRestartActions
                                availableRestartActions.any { it is RestartSystemAction } ->
                                    availableRestartActions
                                else -> listOfNotNull(restart) + availableRestartActions
                            }
                            RestartChoiceMenu(
                                actions = rebootChoices,
                                onActionClick = { action ->
                                    if (isActive(screen) && action in rebootChoices) {
                                        confirmation = action
                                    }
                                },
                                onBack = dismissOrGoBack,
                                blurEnabled = blurEnabled
                            )
                        }
                        GlobalActionsView.USERS -> ActionMenu(
                            title = stringResource(R.string.global_action_users),
                            actions = userActions,
                            onActionClick = { if (isActive(screen)) performAction(it) },
                            onBack = dismissOrGoBack,
                            blurEnabled = blurEnabled
                        )
                        GlobalActionsView.EXTRA_ACTIONS -> PowerMenuCard(
                            actions = extraActions,
                            onActionClick = { selectAction(it, screen) },
                            onActionLongClick = { longPressAction(it, screen) },
                            onRingerModeChanged = { if (isActive(screen)) startExit() },
                            onBack = dismissOrGoBack,
                            blurEnabled = blurEnabled
                        )
                        GlobalActionsView.MAIN -> if (sliderStyle) {
                            SliderPowerMenu(
                                restart = restart,
                                shutdown = shutdown,
                                systemUi = systemUi,
                                recovery = recovery,
                                emergency = emergency,
                                onActionClick = { if (isActive(screen)) performAction(it) },
                                onRestartOptions = if (hasRestartOptions) {
                                    {
                                        if (isActive(screen)) {
                                            currentView = GlobalActionsView.RESTART_OPTIONS
                                        }
                                    }
                                } else {
                                    null
                                },
                                onMoreActions = if (extraActions.isNotEmpty()) {
                                    {
                                        if (isActive(screen)) {
                                            currentView = GlobalActionsView.EXTRA_ACTIONS
                                        }
                                    }
                                } else {
                                    null
                                }
                            )
                        } else {
                            PowerMenuCard(
                                actions = actions,
                                showRestartOptions = hasRestartOptions,
                                onActionClick = { selectAction(it, screen) },
                                onActionLongClick = { longPressAction(it, screen) },
                                onRingerModeChanged = { if (isActive(screen)) startExit() },
                                blurEnabled = blurEnabled
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class RestartChoice(val icon: ImageVector, val label: Int, val description: Int)

private fun restartChoice(action: Action): RestartChoice = when (action.getMessageResId()) {
    R.string.global_action_restart_systemui -> RestartChoice(
        Icons.Rounded.Refresh, R.string.power_menu_choice_systemui,
        R.string.power_menu_choice_systemui_description
    )
    R.string.global_action_restart_recovery -> RestartChoice(
        Icons.Rounded.MedicalServices, R.string.power_menu_choice_recovery,
        R.string.power_menu_choice_recovery_description
    )
    R.string.global_action_restart_bootloader -> RestartChoice(
        Icons.Rounded.Settings, R.string.power_menu_choice_bootloader,
        R.string.power_menu_choice_bootloader_description
    )
    R.string.global_action_restart_fastboot -> RestartChoice(
        Icons.Rounded.Adb, R.string.power_menu_choice_fastboot,
        R.string.power_menu_choice_fastboot_description
    )
    R.string.global_action_restart_download -> RestartChoice(
        Icons.Rounded.Settings, R.string.power_menu_choice_download,
        R.string.power_menu_choice_download_description
    )
    else -> RestartChoice(
        Icons.Rounded.PowerSettingsNew, R.string.power_menu_choice_system,
        R.string.power_menu_choice_system_description
    )
}

@Composable
private fun RestartChoiceMenu(
    actions: List<Action>,
    onActionClick: (Action) -> Unit,
    onBack: () -> Unit,
    blurEnabled: Boolean = false
) {
    Surface(
        modifier = Modifier
            .width(320.dp)
            .padding(16.dp)
            .clip(RoundedCornerShape(32.dp))
            .pointerInput(Unit) { detectTapGestures { } },
        shape = RoundedCornerShape(32.dp),
        color = menuCardColor(blurEnabled),
        tonalElevation = if (blurEnabled) 0.dp else 6.dp,
        shadowElevation = if (blurEnabled) 0.dp else 8.dp,
        border = menuCardBorder(blurEnabled)
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(com.android.internal.R.string.global_action_restart),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(24.dp))

            actions.forEachIndexed { index, action ->
                if (index > 0) Spacer(Modifier.height(12.dp))
                val choice = restartChoice(action)
                RestartChoiceRow(
                    icon = choice.icon,
                    label = stringResource(choice.label),
                    description = stringResource(choice.description),
                    enabled = action.isEnabled(),
                    onClick = { onActionClick(action) },
                    blurEnabled = blurEnabled
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            TextButton(
                onClick = onBack,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.textButtonColors(
                    containerColor = menuRowColor(blurEnabled)
                ),
                modifier = Modifier.height(44.dp)
            ) {
                Text(stringResource(R.string.cancel))
            }
        }
    }
}

@Composable
private fun RestartChoiceRow(
    icon: ImageVector,
    label: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    blurEnabled: Boolean = false
) {
    val haptic = rememberHapticClick()
    Surface(
        enabled = enabled,
        onClick = {
            haptic()
            onClick()
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp),
        shape = RoundedCornerShape(24.dp),
        color = menuRowColor(blurEnabled)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }
    }
}

@Composable
private fun ActionMenu(
    title: String,
    actions: List<Action>,
    onActionClick: (Action) -> Unit,
    onBack: () -> Unit,
    blurEnabled: Boolean
) {
    Surface(
        modifier = Modifier
            .width(320.dp)
            .padding(16.dp)
            .clip(RoundedCornerShape(32.dp))
            .pointerInput(Unit) { detectTapGestures { } },
        shape = RoundedCornerShape(32.dp),
        color = menuCardColor(blurEnabled),
        tonalElevation = if (blurEnabled) 0.dp else 6.dp,
        shadowElevation = if (blurEnabled) 0.dp else 8.dp,
        border = menuCardBorder(blurEnabled)
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            actions.forEach { action ->
                PillActionRow(action, { onActionClick(action) }, blurEnabled = blurEnabled)
            }
            TextButton(onClick = onBack) { Text(stringResource(R.string.cancel)) }
        }
    }
}

@Composable
private fun PowerMenuCard(
    actions: List<Action>,
    onActionClick: (Action) -> Unit,
    onActionLongClick: (Action) -> Unit,
    onRingerModeChanged: () -> Unit,
    blurEnabled: Boolean,
    showRestartOptions: Boolean = false,
    onBack: (() -> Unit)? = null
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val (gridActions, rowActions) = remember(actions) { actions.partition(::isGridAction) }
    val columns = if (isLandscape) 4 else 2
    val haptic = rememberHapticClick()

    Surface(
        modifier = Modifier
            .widthIn(max = 300.dp)
            .padding(16.dp)
            .clip(RoundedCornerShape(32.dp))
            .pointerInput(Unit) { detectTapGestures { } },
        shape = RoundedCornerShape(32.dp),
        color = menuCardColor(blurEnabled),
        tonalElevation = if (blurEnabled) 0.dp else 6.dp,
        shadowElevation = if (blurEnabled) 0.dp else 10.dp,
        border = if (blurEnabled) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.42f))
        } else {
            menuCardBorder(false)
        }
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .then(if (isLandscape) Modifier.width(420.dp) else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            gridActions.chunked(columns).forEach { gridRow ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    gridRow.forEach { action ->
                        SquareActionTile(
                            action = action,
                            showRestartOptions = showRestartOptions,
                            onClick = {
                                haptic()
                                onActionClick(action)
                            },
                            onLongClick = if (action is LongPressAction) {
                                { onActionLongClick(action) }
                            } else {
                                null
                            },
                            modifier = Modifier.weight(1f),
                            blurEnabled = blurEnabled
                        )
                    }
                    repeat(columns - gridRow.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(20.dp))
            }

            if (gridActions.isNotEmpty() && rowActions.isNotEmpty()) {
                HorizontalDivider(
                    modifier = Modifier.padding(bottom = 16.dp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                )
            }

            rowActions.forEachIndexed { index, action ->
                if (index > 0) Spacer(Modifier.height(12.dp))
                if (action is SilentModeTriStateAction) {
                    val onModeChanged by rememberUpdatedState(onRingerModeChanged)
                    AndroidView(factory = { context ->
                        action.createView(null, LayoutInflater.from(context)) { onModeChanged() }
                    })
                } else {
                    PillActionRow(
                        action = action,
                        onClick = { onActionClick(action) },
                        onLongClick = if (action is LongPressAction) {
                            { onActionLongClick(action) }
                        } else {
                            null
                        },
                        blurEnabled = blurEnabled
                    )
                }
            }

            if (onBack != null) {
                TextButton(onClick = onBack) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

@Composable
private fun SquareActionTile(
    action: Action,
    showRestartOptions: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    blurEnabled: Boolean = false
) {
    val context = LocalContext.current
    val label = if (action is RestartAction) {
        stringResource(
            if (showRestartOptions) R.string.global_action_restart_more
            else com.android.internal.R.string.global_action_restart
        )
    } else {
        getActionLabel(action, context)
    }
    val iconBitmap = action.getIcon(context)?.toBitmap(96, 96)?.asImageBitmap()
    val emergency = action is EmergencyAction
    val background = if (emergency) VividRed else menuRowColor(blurEnabled)
    val shape = RoundedCornerShape(28.dp)

    Column(
        modifier = modifier.combinedClickable(
            enabled = action.isEnabled(),
            role = Role.Button,
            onClick = onClick,
            onLongClick = onLongClick
        ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            shape = shape,
            color = background
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (emergency) {
                    Surface(
                        shape = CircleShape,
                        color = Color.White,
                        modifier = Modifier.size(52.dp)
                    ) {}
                }
                if (iconBitmap != null) {
                    Icon(
                        bitmap = iconBitmap,
                        contentDescription = null,
                        modifier = Modifier.size(30.dp),
                        tint = if (emergency) VividRed else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = label,
            maxLines = 1,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun PillActionRow(
    action: Action,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    blurEnabled: Boolean = false
) {
    val context = LocalContext.current
    val label = getActionLabel(action, context, confirmation = true)
    val iconBitmap = action.getIcon(context)?.toBitmap(96, 96)?.asImageBitmap()
    val haptic = rememberHapticClick()

    Surface(
        shape = RoundedCornerShape(32.dp),
        color = if (blurEnabled) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).combinedClickable(
                enabled = action.isEnabled(),
                role = Role.Button,
                onClick = {
                    haptic()
                    onClick()
                },
                onLongClick = onLongClick
            ).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (iconBitmap != null) {
                Icon(
                    bitmap = iconBitmap,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(10.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun menuCardColor(blurEnabled: Boolean): Color =
    if (blurEnabled) {
        MaterialTheme.colorScheme.surfaceDim.copy(alpha = 0.58f)
    } else {
        MaterialTheme.colorScheme.surfaceDim.copy(alpha = 0.92f)
    }

@Composable
private fun menuCardBorder(blurEnabled: Boolean) =
    if (blurEnabled) {
        BorderStroke(
            1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.37f)
        )
    } else {
        BorderStroke(
            1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
        )
    }

@Composable
private fun menuRowColor(blurEnabled: Boolean): Color =
    if (blurEnabled) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }

@Composable
private fun sliderTrackColor(blurEnabled: Boolean): Color =
    if (blurEnabled) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
    }

@Composable
private fun ConfirmationSliderView(
    title: String,
    message: String,
    icon: ImageVector,
    color: Color,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    blurEnabled: Boolean = false
) {
    var offsetX by remember { mutableFloatStateOf(0f) }
    var maxOffsetPx by remember { mutableFloatStateOf(0f) }
    val threshold = 0.75f
    var hasFiredThresholdHaptic by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val thumbInset = 10.dp
    val thumbSize = 56.dp
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val view = LocalView.current
    val cancelHaptic = rememberHapticClick()
    val confirm by rememberUpdatedState(onConfirm)

    val titleColor = if (isSystemInDarkTheme()) Color.White else Color.Black
    Column(
        modifier = Modifier.width(320.dp).padding(16.dp)
            .pointerInput(Unit) { detectTapGestures { } }
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        Spacer(Modifier.height(32.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = titleColor,
            textAlign = TextAlign.Center
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .clip(RoundedCornerShape(36.dp))
                .background(sliderTrackColor(blurEnabled))
                .border(
                    1.dp,
                    if (blurEnabled) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
                    },
                    RoundedCornerShape(36.dp)
                )
                .padding(thumbInset)
                .onGloballyPositioned { coordinates ->
                    maxOffsetPx = (coordinates.size.width - with(density) { thumbSize.toPx() })
                        .coerceAtLeast(0f)
                }
                .semantics(mergeDescendants = true) {
                    customActions = listOf(CustomAccessibilityAction(title) {
                        confirm()
                        true
                    })
                },
            contentAlignment = Alignment.CenterStart
        ) {
            Text(
                text = message,
                modifier = Modifier.fillMaxWidth().graphicsLayer {
                    alpha = if (maxOffsetPx > 0f) (1f - (offsetX / maxOffsetPx)).coerceIn(0f, 1f) else 1f
                },
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )

            Box(
                modifier = Modifier
                    .offset { IntOffset(offsetX.roundToInt(), 0) }
                    .size(thumbSize)
                    .clip(CircleShape)
                    .background(color)
                    .pointerInput(isRtl) {
                        detectHorizontalDragGestures(
                            onDragCancel = {
                                offsetX = 0f
                                hasFiredThresholdHaptic = false
                            },
                            onDragEnd = {
                                val confirmed = maxOffsetPx > 0 && offsetX / maxOffsetPx > threshold
                                offsetX = 0f
                                hasFiredThresholdHaptic = false
                                if (confirmed) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                    confirm()
                                }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val delta = if (isRtl) -dragAmount else dragAmount
                                offsetX = (offsetX + delta).coerceIn(0f, maxOffsetPx)
                                val pastThreshold = maxOffsetPx > 0 && offsetX / maxOffsetPx > threshold
                                if (pastThreshold && !hasFiredThresholdHaptic) {
                                    hasFiredThresholdHaptic = true
                                    view.performHapticFeedback(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE)
                                } else if (!pastThreshold && hasFiredThresholdHaptic) {
                                    hasFiredThresholdHaptic = false
                                    view.performHapticFeedback(HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE)
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onError,
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        TextButton(
            onClick = {
                cancelHaptic()
                onCancel()
            }
        ) {
            Text(
                text = stringResource(R.string.cancel),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun TwoWaySlider(
    upLabel: String?,
    downLabel: String?,
    color: Color,
    icon: ImageVector,
    onUp: (() -> Unit)?,
    onDown: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val thumbSize = 72.dp
    val currentOnUp by rememberUpdatedState(onUp)
    val currentOnDown by rememberUpdatedState(onDown)
    var offsetY by remember { mutableFloatStateOf(0f) }
    var maxOffsetPx by remember { mutableFloatStateOf(0f) }
    var pastThreshold by remember { mutableStateOf(false) }
    val threshold = 0.7f

    val animatedOffsetY by animateFloatAsState(
        targetValue = offsetY,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "slider_thumb_offset"
    )
    val accessibilityActions = buildList {
        if (upLabel != null && onUp != null) {
            add(CustomAccessibilityAction(upLabel) {
                onUp()
                true
            })
        }
        if (downLabel != null && onDown != null) {
            add(CustomAccessibilityAction(downLabel) {
                onDown()
                true
            })
        }
    }

    Column(
        modifier = modifier.width(140.dp).semantics(mergeDescendants = true) {
            customActions = accessibilityActions
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SliderDirectionLabel(upLabel, up = true)
        Box(
            modifier = Modifier
                .width(thumbSize + 7.dp)
                .height(280.dp)
                .clip(RoundedCornerShape(48.dp))
                .background(color.copy(alpha = 0.22f))
                .border(1.dp, color.copy(alpha = 0.48f), RoundedCornerShape(48.dp))
                .onGloballyPositioned { coordinates ->
                    maxOffsetPx = with(density) {
                        ((coordinates.size.height - thumbSize.toPx()) / 2 - 8.dp.toPx())
                            .coerceAtLeast(0f)
                    }
                }
                .pointerInput(upLabel, downLabel) {
                    offsetY = 0f
                    pastThreshold = false
                    detectVerticalDragGestures(
                        onDragCancel = {
                            offsetY = 0f
                            pastThreshold = false
                        },
                        onDragEnd = {
                            val progress = if (maxOffsetPx > 0f) -offsetY / maxOffsetPx else 0f
                            val action = when {
                                progress > threshold -> currentOnUp
                                progress < -threshold -> currentOnDown
                                else -> null
                            }
                            offsetY = 0f
                            pastThreshold = false
                            if (action != null) {
                                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                action()
                            }
                        },
                        onVerticalDrag = { change, drag ->
                            change.consume()
                            val min = if (currentOnUp != null) -maxOffsetPx else 0f
                            val max = if (currentOnDown != null) maxOffsetPx else 0f
                            offsetY = (offsetY + drag).coerceIn(min, max)
                            val past = kotlin.math.abs(offsetY) > threshold * maxOffsetPx
                            if (past != pastThreshold) {
                                pastThreshold = past
                                view.performHapticFeedback(
                                    if (past) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
                                    else HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE
                                )
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            if (upLabel != null) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardDoubleArrowUp,
                    contentDescription = null,
                    tint = color.copy(alpha = 0.7f),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp).size(18.dp)
                )
            }
            if (downLabel != null) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardDoubleArrowDown,
                    contentDescription = null,
                    tint = color.copy(alpha = 0.7f),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).size(18.dp)
                )
            }
            Box(
                modifier = Modifier
                    .offset { IntOffset(0, animatedOffsetY.roundToInt()) }
                    .size(thumbSize)
                    .shadow(elevation = 10.dp, shape = CircleShape)
                    .background(color, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
            }
        }
        SliderDirectionLabel(downLabel, up = false)
    }
}

@Composable
private fun SliderDirectionLabel(label: String?, up: Boolean) {
    Box(
        modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp),
        contentAlignment = if (up) Alignment.BottomCenter else Alignment.TopCenter
    ) {
        if (label != null) {
            Text(
                text = stringResource(
                    if (up) R.string.power_menu_slide_up else R.string.power_menu_slide_down,
                    label
                ),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
private fun SliderPowerMenu(
    restart: Action?,
    shutdown: Action?,
    systemUi: Action?,
    recovery: Action?,
    emergency: Action?,
    onActionClick: (Action) -> Unit,
    onRestartOptions: (() -> Unit)?,
    onMoreActions: (() -> Unit)?
) {
    val context = LocalContext.current
    val haptic = rememberHapticClick()
    val onClick: (Action) -> Unit = { action ->
        haptic()
        onActionClick(action)
    }

    Column(
        modifier = Modifier
            .padding(16.dp)
            .pointerInput(Unit) { detectTapGestures { } }
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text(
            text = stringResource(R.string.power_menu_options),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )

        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (restart != null || shutdown != null) {
                TwoWaySlider(
                    upLabel = restart?.let { getActionLabel(it, context, confirmation = true) },
                    downLabel = shutdown?.let { getActionLabel(it, context) },
                    color = VividRed,
                    icon = Icons.Rounded.PowerSettingsNew,
                    onUp = restart?.let { { onActionClick(it) } },
                    onDown = shutdown?.let { { onActionClick(it) } }
                )
            }
            if (systemUi != null || recovery != null) {
                TwoWaySlider(
                    upLabel = systemUi?.let { getActionLabel(it, context) },
                    downLabel = recovery?.let { getActionLabel(it, context) },
                    color = Color(0xFF4285F4),
                    icon = Icons.Rounded.Android,
                    onUp = systemUi?.let { { onActionClick(it) } },
                    onDown = recovery?.let { { onActionClick(it) } }
                )
            }
        }

        if (onRestartOptions != null) {
            Button(onClick = onRestartOptions) {
                Text(stringResource(R.string.power_menu_restart_options))
            }
        }
        if (onMoreActions != null) {
            Button(onClick = onMoreActions) { Text(stringResource(R.string.power_menu_more_actions)) }
        }
        if (emergency != null) {
            TextButton(
                shape = RoundedCornerShape(50),
                modifier = Modifier.height(44.dp),
                onClick = { onClick(emergency) },
                colors = ButtonDefaults.buttonColors(containerColor = VividRed, contentColor = Color.White)
            ) {
                Text(getActionLabel(emergency, context))
            }
        }
    }
}
