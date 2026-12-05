/*
 * SPDX-FileCopyrightText: 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.keyguard.data.quickaffordance

import android.content.Context
import android.content.Intent
import android.os.UserHandle
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.statusbar.policy.KeyguardStateController
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

abstract class LockscreenAppQuickAffordanceConfig(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: LockscreenAppRepository,
    private val activityStarter: ActivityStarter,
    private val keyguardStateController: KeyguardStateController,
    private val settingKey: String,
    private val pickerNameRes: Int,
) : KeyguardQuickAffordanceConfig {

    @Volatile private var current: LockscreenAppRepository.Target? = null
    private var launching = false

    override val pickerIconResourceId: Int
        get() = R.drawable.ic_lockscreen_app

    override fun pickerName(): String = context.getString(pickerNameRes)

    override val lockScreenState: Flow<KeyguardQuickAffordanceConfig.LockScreenState>
        get() =
            repository
                .target(settingKey)
                .onEach { current = it }
                .map { target ->
                    if (target == null) {
                        KeyguardQuickAffordanceConfig.LockScreenState.Hidden
                    } else {
                        KeyguardQuickAffordanceConfig.LockScreenState.Visible(
                            icon =
                                Icon.Loaded(
                                    drawable = target.icon,
                                    contentDescription =
                                        ContentDescription.Loaded(
                                            context.getString(
                                                R.string.lockscreen_app_open,
                                                target.label,
                                            )
                                        ),
                                    resId = target.iconRes,
                                )
                        )
                    }
                }

    override fun onTriggered(
        expandable: Expandable?
    ): KeyguardQuickAffordanceConfig.OnTriggeredResult {
        val target = current
        if (target == null || launching) {
            return KeyguardQuickAffordanceConfig.OnTriggeredResult.Handled(false)
        }
        val controller = expandable?.activityTransitionController()
        val user = UserHandle.of(target.userId)
        if (keyguardStateController.isUnlocked) {
            activityStarter.startActivity(
                launchIntent(target, false),
                true,
                controller,
                false,
                user,
            )
            return KeyguardQuickAffordanceConfig.OnTriggeredResult.Handled(true)
        }
        launching = true
        scope.launch {
            val allowed =
                try {
                    repository.startSession(target)
                } finally {
                    launching = false
                }
            if (allowed && !keyguardStateController.isUnlocked) {
                activityStarter.startActivity(
                    launchIntent(target, true),
                    true,
                    controller,
                    true,
                    user,
                )
            } else {
                activityStarter.postStartActivityDismissingKeyguard(
                    launchIntent(target, false),
                    0,
                    controller,
                    context.getString(R.string.lockscreen_app_unlock_to_open, target.label),
                    user,
                )
            }
        }
        return KeyguardQuickAffordanceConfig.OnTriggeredResult.Handled(true)
    }

    private fun launchIntent(target: LockscreenAppRepository.Target, fresh: Boolean): Intent =
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(target.component)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    if (fresh) Intent.FLAG_ACTIVITY_CLEAR_TASK
                    else Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            )
}

@SysUISingleton
class StartLockscreenAppQuickAffordanceConfig
@Inject
constructor(
    @ShadeDisplayAware context: Context,
    @Application scope: CoroutineScope,
    repository: LockscreenAppRepository,
    activityStarter: ActivityStarter,
    keyguardStateController: KeyguardStateController,
) :
    LockscreenAppQuickAffordanceConfig(
        context,
        scope,
        repository,
        activityStarter,
        keyguardStateController,
        SETTING_START,
        R.string.lockscreen_app_shortcut_start,
    ) {

    override val key: String
        get() = BuiltInKeyguardQuickAffordanceKeys.LOCKSCREEN_APP_START

    companion object {
        const val SETTING_START = "lockscreen_app_shortcut_start"
    }
}

@SysUISingleton
class EndLockscreenAppQuickAffordanceConfig
@Inject
constructor(
    @ShadeDisplayAware context: Context,
    @Application scope: CoroutineScope,
    repository: LockscreenAppRepository,
    activityStarter: ActivityStarter,
    keyguardStateController: KeyguardStateController,
) :
    LockscreenAppQuickAffordanceConfig(
        context,
        scope,
        repository,
        activityStarter,
        keyguardStateController,
        SETTING_END,
        R.string.lockscreen_app_shortcut_end,
    ) {

    override val key: String
        get() = BuiltInKeyguardQuickAffordanceKeys.LOCKSCREEN_APP_END

    companion object {
        const val SETTING_END = "lockscreen_app_shortcut_end"
    }
}
