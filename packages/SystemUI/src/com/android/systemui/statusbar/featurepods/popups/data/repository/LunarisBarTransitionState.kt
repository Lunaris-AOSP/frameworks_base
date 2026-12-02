/*
 * Copyright (C) 2024-2026 Lunaris AOSP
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

import android.animation.ValueAnimator
import android.graphics.Rect
import android.os.SystemClock
import com.android.systemui.islandevents.model.IslandEventOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object LunarisBarTransitionState {
    private data class Target(
        val owners: Set<IslandEventOwner>,
        val displayId: Int,
        val rotation: Int,
        val bounds: Rect,
        val requestMediaArrival: Boolean,
        val lastRequestUptime: Long? = null,
    ) {
        fun matches(packageName: String, userId: Int, displayId: Int, rotation: Int): Boolean =
            this.displayId == displayId && this.rotation == rotation &&
                owners.any { it.matches(packageName, userId) }
    }

    private val targets = mutableMapOf<Any, Target>()
    private val _targetRequestVersion = MutableStateFlow(0L)
    val targetRequestVersion = _targetRequestVersion.asStateFlow()

    @Synchronized
    fun update(
        owner: Any,
        apps: Set<IslandEventOwner>,
        displayId: Int,
        rotation: Int,
        bounds: Rect,
        requestMediaArrival: Boolean = false,
    ) {
        if (bounds.isEmpty || apps.isEmpty()) {
            clear(owner)
            return
        }
        val previous = targets[owner]
        val sameTarget = previous != null && previous.owners == apps &&
            previous.displayId == displayId && previous.rotation == rotation &&
            previous.requestMediaArrival == requestMediaArrival
        if (sameTarget && previous?.bounds == bounds) return
        targets[owner] =
            Target(
                apps,
                displayId,
                rotation,
                Rect(bounds),
                requestMediaArrival,
                previous?.lastRequestUptime?.takeIf { sameTarget && requestMediaArrival },
            )
    }

    @Synchronized
    fun clear(owner: Any) {
        targets.remove(owner)
    }

    @JvmStatic
    @Synchronized
    fun getTarget(packageName: String?, userId: Int, displayId: Int, rotation: Int): Rect? {
        if (packageName.isNullOrEmpty() || userId < 0) return null
        var entry: Map.Entry<Any, Target>? = null
        for (candidate in targets.entries) {
            if (!candidate.value.matches(packageName, userId, displayId, rotation)) continue
            if (entry == null || candidate.value.requestMediaArrival) entry = candidate
            if (candidate.value.requestMediaArrival) break
        }
        val match = entry ?: return null
        val current = match.value
        if (current.requestMediaArrival) {
            targets[match.key] = current.copy(lastRequestUptime = SystemClock.uptimeMillis())
            _targetRequestVersion.value += 1L
        }
        return Rect(current.bounds)
    }

    @Synchronized
    fun consumeTargetRequest(
        packageName: String?,
        userId: Int,
        displayId: Int,
        rotation: Int,
    ): Boolean {
        if (packageName == null) return false
        val entry = targets.entries.firstOrNull { (_, target) ->
            target.lastRequestUptime != null && target.matches(packageName, userId, displayId, rotation)
        } ?: return false
        val current = entry.value
        val requestedAt = current.lastRequestUptime ?: return false
        targets[entry.key] = current.copy(lastRequestUptime = null)
        val timeout = (1500L * ValueAnimator.getDurationScale().coerceAtLeast(1f)).toLong()
        return SystemClock.uptimeMillis() - requestedAt in 0L until timeout
    }
}
