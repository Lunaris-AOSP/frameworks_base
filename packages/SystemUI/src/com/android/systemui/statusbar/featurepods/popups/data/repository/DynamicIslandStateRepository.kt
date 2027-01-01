/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.systemui.statusbar.featurepods.popups.data.repository

import android.app.NotificationManager
import android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK
import android.os.UserHandle
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.StatusBarNotification
import android.view.Display
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.islandevents.data.source.NotificationIslandManager
import com.android.systemui.islandevents.shared.CallNotificationInfo
import com.android.systemui.statusbar.NotificationListener
import com.android.systemui.statusbar.NotificationLockscreenUserManager
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DynamicIslandState(
    val isShown: Boolean = false,
    val canShowCalls: Boolean = false,
    val canShowNotifications: Boolean = false,
    val callNotificationKeys: Set<String> = emptySet(),
    val isScreenRecordingShown: Boolean = false,
    val notificationKeys: Set<String> = emptySet(),
    val pillNotificationKeys: Set<String> = emptySet(),
    val pillNotificationGroupKeys: Set<String> = emptySet(),
    val isScreenRecordingDismissed: Boolean = false,
    val dismissedNotificationKeys: Set<String> = emptySet(),
)

@SysUISingleton
class DynamicIslandStateRepository
@Inject
constructor(
    private val lockscreenUserManager: NotificationLockscreenUserManager,
    private val notificationListener: NotificationListener,
) {
    private val mutableStates = MutableStateFlow<Map<Int, DynamicIslandState>>(emptyMap())
    val states = mutableStates.asStateFlow()

    fun setState(displayId: Int, state: DynamicIslandState) {
        mutableStates.update { it + (displayId to state) }
    }

    fun removeDisplay(displayId: Int) {
        mutableStates.update { it - displayId }
    }

    fun shouldSuppressCallHeadsUp(sbn: StatusBarNotification): Boolean {
        val state = states.value[Display.DEFAULT_DISPLAY] ?: return false
        return state.canShowCalls && isForCurrentUser(sbn) && CallNotificationInfo.from(sbn) != null
    }

    fun canAlert(sbn: StatusBarNotification): Boolean {
        if (!NotificationIslandManager.isPresentedAsAlert(sbn) || sbn.notification.isSilent) {
            return false
        }
        val ranking = Ranking()
        if (notificationListener.currentRanking?.getRanking(sbn.key, ranking) != true) return false
        return ranking.importance >= NotificationManager.IMPORTANCE_DEFAULT &&
            ranking.suppressedVisualEffects and SUPPRESSED_EFFECT_PEEK == 0
    }

    fun shouldSuppressNotificationHeadsUp(sbn: StatusBarNotification): Boolean {
        val state = states.value[Display.DEFAULT_DISPLAY] ?: return false
        if (!state.canShowNotifications || !isForCurrentUser(sbn)) return false
        return canAlert(sbn) ||
            (sbn.key in state.notificationKeys && !NotificationIslandManager.needsHeadsUp(sbn))
    }

    private fun isForCurrentUser(sbn: StatusBarNotification): Boolean =
        sbn.userId == UserHandle.USER_ALL || lockscreenUserManager.isCurrentProfile(sbn.userId)
}
