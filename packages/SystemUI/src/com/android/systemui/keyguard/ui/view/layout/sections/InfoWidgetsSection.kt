/*
 * Copyright (C) 2025 the RisingOS Revived Android Project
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
package com.android.systemui.keyguard.ui.view.layout.sections

import com.android.systemui.dagger.SysUISingleton
import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.constraintlayout.widget.Barrier
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.android.systemui.keyguard.domain.interactor.KeyguardClockInteractor
import com.android.systemui.keyguard.shared.model.ClockSize
import com.android.systemui.keyguard.shared.model.KeyguardSection
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.res.R
import com.android.systemui.lockscreen.ExtraInfoWidgetsController
import com.android.systemui.lockscreen.LockscreenClockSizeTracker
import com.android.systemui.util.WallpaperDepthUtils
import javax.inject.Inject
import kotlinx.coroutines.DisposableHandle
import org.lunaris.extrainfowidgets.ExtraInfoFreeformView

@SysUISingleton
class InfoWidgetsSection
@Inject
constructor(
    private val context: Context,
    private val infoWidgetsController: ExtraInfoWidgetsController,
    private val clockInteractor: KeyguardClockInteractor,
    private val clockSizeTracker: LockscreenClockSizeTracker,
) : KeyguardSection() {
    
    private var infoWidgetsView: View? = null
    private var freeformView: ExtraInfoFreeformView? = null
    private var clockSizeHandle: DisposableHandle? = null
    
    override fun addViews(constraintLayout: ConstraintLayout) {
        
        constraintLayout.findViewById<View?>(R.id.keyguard_info_widgets)?.let { existingView ->
            (existingView.parent as? ViewGroup)?.removeView(existingView)
        }
        
        constraintLayout.findViewById<View>(R.id.keyguard_independent_info_widgets)?.let {
            constraintLayout.removeView(it)
        }
        val overlay = ExtraInfoFreeformView(context).apply {
            id = R.id.keyguard_independent_info_widgets
            contentVisible = false
        }
        freeformView = overlay
        constraintLayout.addView(overlay)
        infoWidgetsView = infoWidgetsController.createView(context, overlay).apply {
            id = R.id.keyguard_info_widgets
            layoutParams = ConstraintLayout.LayoutParams(
                ConstraintLayout.LayoutParams.MATCH_PARENT,
                ConstraintLayout.LayoutParams.WRAP_CONTENT
            )
        }
        
        constraintLayout.addView(infoWidgetsView)
    }
    
    override fun bindData(constraintLayout: ConstraintLayout) {
        // ProgressImageView components handle their own data binding
        clockSizeHandle?.dispose()
        clockSizeHandle = null
        val overlay = freeformView ?: return
        var stockSmall = clockInteractor.clockSize.value == ClockSize.SMALL
        fun follow(animate: Boolean) {
            val fraction = clockSizeTracker.customClockFraction
            if (fraction != null) overlay.setClockSmallFraction(fraction)
            else overlay.setClockSmall(stockSmall, animate)
        }
        val listener: (Float?) -> Unit = { follow(true) }
        clockSizeTracker.addListener(listener)
        val collector = overlay.repeatWhenAttached {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                clockInteractor.clockSize.collect {
                    stockSmall = it == ClockSize.SMALL
                    follow(true)
                }
            }
        }
        follow(false)
        clockSizeHandle = DisposableHandle {
            collector.dispose()
            clockSizeTracker.removeListener(listener)
        }
    }
    
    override fun applyConstraints(constraintSet: ConstraintSet) {
        
        constraintSet.apply {
            val overlayId = R.id.keyguard_independent_info_widgets
            connect(overlayId, ConstraintSet.LEFT, ConstraintSet.PARENT_ID, ConstraintSet.LEFT)
            connect(overlayId, ConstraintSet.RIGHT, ConstraintSet.PARENT_ID, ConstraintSet.RIGHT)
            connect(overlayId, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP)
            connect(overlayId, ConstraintSet.BOTTOM, ConstraintSet.PARENT_ID, ConstraintSet.BOTTOM)
            constrainWidth(overlayId, ConstraintSet.MATCH_CONSTRAINT)
            constrainHeight(overlayId, ConstraintSet.MATCH_CONSTRAINT)
            setVisibilityMode(overlayId, ConstraintSet.VISIBILITY_MODE_IGNORE)
            setElevation(overlayId, WallpaperDepthUtils.ABOVE_DEPTH_SUBJECT_Z + 1f)
            // Info widgets positioning - below WEATHER (3rd in hierarchy)
            connect(R.id.keyguard_info_widgets, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
            connect(R.id.keyguard_info_widgets, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
            
            // Chain to weather (primary) or fallback hierarchy
            when {
                constraintSet.getConstraint(R.id.keyguard_weather) != null -> {
                    connect(R.id.keyguard_info_widgets, ConstraintSet.TOP, R.id.keyguard_weather, ConstraintSet.BOTTOM, 12)
                }
                constraintSet.getConstraint(R.id.default_weather_image) != null -> {
                    connect(R.id.keyguard_info_widgets, ConstraintSet.TOP, R.id.default_weather_image, ConstraintSet.BOTTOM, 12)
                }
                constraintSet.getConstraint(R.id.clock_ls) != null -> {
                    connect(R.id.keyguard_info_widgets, ConstraintSet.TOP, R.id.clock_ls, ConstraintSet.BOTTOM, 12)
                }
                constraintSet.getConstraint(R.id.keyguard_slice_view) != null -> {
                    connect(R.id.keyguard_info_widgets, ConstraintSet.TOP, R.id.keyguard_slice_view, ConstraintSet.BOTTOM, 12)
                }
                else -> {
                    connect(R.id.keyguard_info_widgets, ConstraintSet.TOP, R.id.lockscreen_clock_view, ConstraintSet.BOTTOM, 12)
                }
            }
            
            setVisibilityMode(R.id.keyguard_info_widgets, ConstraintSet.VISIBILITY_MODE_IGNORE)
            constrainHeight(R.id.keyguard_info_widgets, ConstraintSet.WRAP_CONTENT)
            constrainWidth(R.id.keyguard_info_widgets, ConstraintSet.MATCH_CONSTRAINT)
            setMargin(R.id.keyguard_info_widgets, ConstraintSet.START, 0)
            setMargin(R.id.keyguard_info_widgets, ConstraintSet.END, 0)
            // Add small bottom margin for AOD to prevent notification overlap
            setMargin(R.id.keyguard_info_widgets, ConstraintSet.BOTTOM, 6) // 6dp bottom margin for AOD
            setElevation(R.id.keyguard_info_widgets, WallpaperDepthUtils.ABOVE_DEPTH_SUBJECT_Z)
            
            // UNIFIED BARRIER - Create barrier in every section that could be last
            createUnifiedBarrierAndNotificationConstraints(constraintSet)
        }
    }
    
    private fun createUnifiedBarrierAndNotificationConstraints(constraintSet: ConstraintSet) {
        constraintSet.apply {
            // UNIFIED BARRIER - Include ALL status area elements
            createBarrier(
                R.id.smart_space_barrier_bottom,
                Barrier.BOTTOM,
                0,
                *intArrayOf(
                    R.id.keyguard_slice_view,
                    R.id.keyguard_weather,
                    R.id.default_weather_image,
                    R.id.default_weather_text,
                    R.id.clock_ls,
                    R.id.keyguard_info_widgets,
                    R.id.keyguard_widgets,
                    R.id.lockscreen_clock_view // Include fallback clock
                )
            )
            
            // Position notifications below ALL status area content
            if (constraintSet.getConstraint(R.id.left_aligned_notification_icon_container) != null) {
                connect(
                    R.id.left_aligned_notification_icon_container,
                    ConstraintSet.TOP,
                    R.id.smart_space_barrier_bottom,
                    ConstraintSet.BOTTOM,
                    context.resources.getDimensionPixelSize(R.dimen.below_clock_padding_start_icons)
                )
            }
        }
    }
    
    override fun removeViews(constraintLayout: ConstraintLayout) {
        clockSizeHandle?.dispose()
        clockSizeHandle = null
        infoWidgetsView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
        }
        infoWidgetsView = null
        freeformView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        freeformView = null
    }
}
