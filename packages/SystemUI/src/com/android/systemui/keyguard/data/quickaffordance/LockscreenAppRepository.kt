/*
 * SPDX-FileCopyrightText: 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.keyguard.data.quickaffordance

import android.app.ActivityManager
import android.app.ActivityTaskManager
import android.app.AxSandboxManager
import android.app.role.OnRoleHoldersChangedListener
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.BlendMode
import android.graphics.ColorFilter
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.InsetDrawable
import android.os.Process
import android.os.RemoteException
import android.os.UserHandle
import android.provider.AlarmClock
import android.util.Log
import androidx.annotation.DrawableRes
import com.android.internal.app.IAppLockStateListener
import com.android.internal.widget.LockPatternUtils
import com.android.systemui.common.domain.interactor.PackageChangeInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.res.R
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.util.settings.SecureSettings
import com.android.systemui.util.settings.SettingsProxyExt.observerFlow
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
@SysUISingleton
class LockscreenAppRepository
@Inject
constructor(
    @Application private val context: Context,
    @Application private val scope: CoroutineScope,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Background private val backgroundExecutor: Executor,
    private val secureSettings: SecureSettings,
    private val selectedUserInteractor: SelectedUserInteractor,
    private val packageChangeInteractor: PackageChangeInteractor,
    private val lockPatternUtils: LockPatternUtils,
    private val roleManager: RoleManager,
    private val sandboxManager: AxSandboxManager?,
) {

    data class Target(
        val packageName: String,
        val userId: Int,
        val component: ComponentName,
        val label: String,
        val icon: Drawable,
        @DrawableRes val iconRes: Int?,
    )

    private val sandboxChanges: Flow<Unit> =
        merge(
                lockStateChanges(),
                secureSettings.observerFlow(
                    UserHandle.USER_ALL,
                    AxSandboxManager.SETTING_SANDBOX_CONFIG,
                ),
            )
            .shareIn(scope, SharingStarted.WhileSubscribed())

    private val roleChanges: Flow<Unit> =
        conflatedCallbackFlow {
                val listener =
                    OnRoleHoldersChangedListener { role, _ ->
                        if (role in GENERIC_ROLES) {
                            trySend(Unit)
                        }
                    }
                roleManager.addOnRoleHoldersChangedListenerAsUser(
                    backgroundExecutor,
                    listener,
                    UserHandle.ALL,
                )
                awaitClose {
                    roleManager.removeOnRoleHoldersChangedListenerAsUser(listener, UserHandle.ALL)
                }
            }
            .shareIn(scope, SharingStarted.WhileSubscribed())

    fun target(settingKey: String): Flow<Target?> =
        selectedUserInteractor.selectedUser
            .flatMapLatest { userId ->
                secureSettings
                    .observerFlow(userId, settingKey)
                    .onStart { emit(Unit) }
                    .map { secureSettings.getStringForUser(settingKey, userId) }
                    .distinctUntilChanged()
                    .flatMapLatest { packageName ->
                        if (packageName.isNullOrEmpty()) {
                            flowOf(null)
                        } else {
                            merge(
                                    packageChangeInteractor
                                        .packageChanged(UserHandle.of(userId), packageName)
                                        .map {},
                                    sandboxChanges,
                                    roleChanges,
                                )
                                .onStart { emit(Unit) }
                                .map { describe(packageName, userId) }
                                .distinctUntilChanged { old, new -> old?.key == new?.key }
                                .map { snapshot -> snapshot?.let { load(it, userId) } }
                        }
                    }
            }
            .flowOn(backgroundDispatcher)

    suspend fun startSession(target: Target): Boolean =
        withContext(backgroundDispatcher) {
            if (
                lockPatternUtils.getStrongAuthForUser(target.userId) !=
                    LockPatternUtils.StrongAuthTracker.STRONG_AUTH_NOT_REQUIRED
            ) {
                return@withContext false
            }
            try {
                ActivityTaskManager.getService()
                    .startLockscreenAppSession(target.packageName, target.userId)
            } catch (e: RemoteException) {
                Log.w(TAG, "Unable to start session for ${target.packageName}", e)
                false
            } catch (e: SecurityException) {
                Log.w(TAG, "Unable to start session for ${target.packageName}", e)
                false
            }
        }

    private class Snapshot(val info: ActivityInfo, @DrawableRes val genericIcon: Int) {
        val key: String =
            "${info.packageName}/${info.name}@${info.applicationInfo.sourceDir}:" +
                "${info.applicationInfo.longVersionCode}#$genericIcon"
    }

    private fun describe(packageName: String, userId: Int): Snapshot? {
        if (isGuardedBySandbox(packageName, userId)) {
            return null
        }
        val info =
            context.packageManager
                .queryIntentActivitiesAsUser(
                    Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_LAUNCHER)
                        .setPackage(packageName),
                    PackageManager.ResolveInfoFlags.of(0),
                    userId,
                )
                .firstOrNull()
                ?.activityInfo ?: return null
        if (!info.applicationInfo.enabled ||
            UserHandle.getAppId(info.applicationInfo.uid) < Process.FIRST_APPLICATION_UID
        ) {
            return null
        }
        return Snapshot(info, genericIcon(packageName, userId))
    }

    @DrawableRes
    private fun genericIcon(packageName: String, userId: Int): Int {
        GENERIC_ICONS[packageName]?.let {
            return it
        }
        val user = UserHandle.of(userId)
        return when {
            holdsRole(RoleManager.ROLE_DIALER, packageName, user) ->
                R.drawable.ic_lockscreen_app_dialer
            holdsRole(RoleManager.ROLE_SMS, packageName, user) ->
                R.drawable.ic_lockscreen_app_messages
            handles(Intent(Intent.ACTION_CREATE_NOTE), packageName, userId) ->
                R.drawable.ic_lockscreen_app_notes
            handles(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR),
                packageName,
                userId,
            ) -> R.drawable.ic_lockscreen_app_calculator
            handles(Intent(AlarmClock.ACTION_SHOW_ALARMS), packageName, userId) ->
                R.drawable.ic_lockscreen_app_clock
            else -> 0
        }
    }

    private fun holdsRole(role: String, packageName: String, user: UserHandle): Boolean =
        try {
            packageName in roleManager.getRoleHoldersAsUser(role, user)
        } catch (e: RuntimeException) {
            false
        }

    private fun handles(intent: Intent, packageName: String, userId: Int): Boolean =
        context.packageManager
            .queryIntentActivitiesAsUser(
                intent.setPackage(packageName),
                PackageManager.ResolveInfoFlags.of(0),
                userId,
            )
            .isNotEmpty()

    private fun load(snapshot: Snapshot, userId: Int): Target {
        val packageManager = context.packageManager
        val info = snapshot.info
        val genericDrawable =
            snapshot.genericIcon.takeIf { it != 0 }?.let { context.getDrawable(it)?.mutate() }
        val generic = snapshot.genericIcon.takeIf { genericDrawable != null }
        return Target(
            packageName = info.packageName,
            userId = userId,
            component = ComponentName(info.packageName, info.name),
            label = info.loadLabel(packageManager).toString(),
            icon = genericDrawable ?: shortcutIcon(info.loadIcon(packageManager)),
            iconRes = generic,
        )
    }

    private fun isGuardedBySandbox(packageName: String, userId: Int): Boolean {
        return try {
            val activityManager = ActivityManager.getService()
            AxSandboxManager.AppLockState.fromOrdinal(
                    activityManager.getSandboxAppLockState(packageName, userId)
                )
                .hasAppLock() ||
                activityManager.isSandboxPackageHidden(packageName, userId) ||
                activityManager.isSandboxPackageHiddenFromLauncher(packageName, userId)
        } catch (e: RemoteException) {
            Log.w(TAG, "Sandbox state unavailable for $packageName", e)
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "Sandbox state unavailable for $packageName", e)
            true
        }
    }

    private fun lockStateChanges(): Flow<Unit> {
        val manager = sandboxManager ?: return emptyFlow()
        return conflatedCallbackFlow {
            val listener =
                object : IAppLockStateListener.Stub() {
                    override fun onAppLockStateChanged(packageName: String?, locked: Boolean) {
                        trySend(Unit)
                    }
                }
            val registered =
                try {
                    manager.registerAppLockStateListener(listener)
                    true
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Unable to observe app lock state", e)
                    false
                }
            awaitClose {
                if (registered) {
                    try {
                        manager.unregisterAppLockStateListener(listener)
                    } catch (e: RuntimeException) {
                        Log.w(TAG, "Unable to stop observing app lock state", e)
                    }
                }
            }
        }
    }

    private fun shortcutIcon(icon: Drawable): Drawable {
        val monochrome = (icon as? AdaptiveIconDrawable)?.monochrome
        if (monochrome != null) {
            return InsetDrawable(monochrome.mutate(), MONOCHROME_INSET)
        }
        return UntintedDrawable(icon.mutate())
    }

    private class UntintedDrawable(drawable: Drawable) : DrawableWrapper(drawable) {
        override fun setTintList(tint: ColorStateList?) {}

        override fun setTintBlendMode(blendMode: BlendMode?) {}

        override fun setColorFilter(colorFilter: ColorFilter?) {}
    }

    private companion object {
        const val TAG = "LockscreenAppRepository"
        const val MONOCHROME_INSET = -0.3f

        val GENERIC_ROLES = setOf(RoleManager.ROLE_DIALER, RoleManager.ROLE_SMS)

        val GENERIC_ICONS: Map<String, Int> =
            mapOf(
                "com.google.android.dialer" to R.drawable.ic_lockscreen_app_dialer,
                "com.android.dialer" to R.drawable.ic_lockscreen_app_dialer,
                "com.google.android.apps.messaging" to R.drawable.ic_lockscreen_app_messages,
                "com.android.messaging" to R.drawable.ic_lockscreen_app_messages,
                "com.google.android.calculator" to R.drawable.ic_lockscreen_app_calculator,
                "com.android.calculator2" to R.drawable.ic_lockscreen_app_calculator,
                "com.google.android.apps.recorder" to R.drawable.ic_lockscreen_app_recorder,
                "com.android.soundrecorder" to R.drawable.ic_lockscreen_app_recorder,
                "com.coloros.soundrecorder" to R.drawable.ic_lockscreen_app_recorder,
                "com.sec.android.app.voicenote" to R.drawable.ic_lockscreen_app_recorder,
                "com.miui.soundrecorder" to R.drawable.ic_lockscreen_app_recorder,
                "com.google.android.apps.bard" to R.drawable.ic_lockscreen_app_gemini,
                "com.google.android.googlequicksearchbox" to R.drawable.ic_lockscreen_app_google,
                "com.google.android.keep" to R.drawable.ic_lockscreen_app_notes,
                "com.google.android.deskclock" to R.drawable.ic_lockscreen_app_clock,
                "com.android.deskclock" to R.drawable.ic_lockscreen_app_clock,
            )
    }
}
