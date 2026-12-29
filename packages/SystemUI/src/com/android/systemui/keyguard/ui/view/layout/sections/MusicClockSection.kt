/*
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.keyguard.ui.view.layout.sections

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Paint
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.TextClock
import androidx.constraintlayout.widget.Barrier
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.keyguard.domain.interactor.KeyguardBlueprintInteractor
import com.android.systemui.keyguard.shared.model.KeyguardSection
import com.android.systemui.keyguard.ui.view.KeyguardRootView
import com.android.systemui.keyguard.ui.viewmodel.KeyguardClockViewModel
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.media.MediaViewController
import com.android.systemui.res.R
import com.android.systemui.util.Utils
import dagger.Lazy
import javax.inject.Inject
import kotlinx.coroutines.DisposableHandle
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@SysUISingleton
class MusicClockSection @Inject constructor(
    private val media: MediaViewController,
    private val clocks: KeyguardClockViewModel,
    private val blueprint: Lazy<KeyguardBlueprintInteractor>,
) : KeyguardSection() {
    private var clock: MusicClock? = null
    private var binding: DisposableHandle? = null

    override fun addViews(constraintLayout: ConstraintLayout) {
        clock = MusicClock(constraintLayout.context).also {
            it.onDimensionsChanged = ::refreshPosition
            constraintLayout.addView(it)
        }
    }

    override fun bindData(constraintLayout: ConstraintLayout) {
        binding?.dispose()
        val root = constraintLayout as? KeyguardRootView ?: return
        binding = root.repeatWhenAttached {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                launch {
                    clocks.currentClock.collect { controller ->
                        root.musicClockReplacedFaces = controller?.let {
                            (it.smallClock.layout.views + it.largeClock.layout.views).toSet()
                        }.orEmpty()
                    }
                }
                launch {
                    media.musicClockLayout.collect { layout ->
                        clock?.setClockLayout(layout)
                    }
                }
                media.musicClockVisible.collect { visible ->
                    val followPlayer = media.musicClockFollowsPlayer
                    root.showMusicClock(
                        visible,
                        media.isScreenInteractive(),
                        followPlayer,
                        if (followPlayer) ::updateReservedSpace else ::refreshPosition,
                    )
                }
            }
        }
    }

    private fun updateReservedSpace() {
        val view = clock ?: return
        media.setMusicClockBottom(if (view.visibility == View.VISIBLE) view.reservedBottom else 0)
    }

    private fun refreshPosition() {
        if (clock == null) return
        updateReservedSpace()
        blueprint.get().refreshBlueprint()
    }

    override fun applyConstraints(constraintSet: ConstraintSet) {
        val view = clock ?: return
        constraintSet.apply {
            val id = view.id
            constrainWidth(id, ConstraintSet.MATCH_CONSTRAINT)
            constrainHeight(id, view.rowHeight)
            connect(id, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
            connect(id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
            connect(id, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP,
                view.topMargin)
            setVisibilityMode(id, ConstraintSet.VISIBILITY_MODE_IGNORE)

            if (view.visibility == View.VISIBLE) {
                media.setMusicClockBottom(view.reservedBottom)
                if (media.musicClockFollowsPlayer) return
                val placeholder = R.id.nssl_placeholder
                val layout = getConstraint(placeholder)?.layout ?: return
                val anchor = layout.topToBottom
                val spacing = view.resources.getDimensionPixelSize(R.dimen.music_clock_spacing)
                if (anchor != ConstraintSet.UNSET && anchor != ConstraintSet.PARENT_ID) {
                    createBarrier(R.id.music_clock_notification_barrier, Barrier.BOTTOM, 0, id, anchor)
                    connect(placeholder, ConstraintSet.TOP, R.id.music_clock_notification_barrier,
                        ConstraintSet.BOTTOM, maxOf(spacing, layout.topMargin))
                } else {
                    val margin = maxOf(spacing, layout.topMargin - view.topMargin - view.rowHeight)
                    connect(placeholder, ConstraintSet.TOP, id, ConstraintSet.BOTTOM, margin)
                }
            }
        }
    }

    override fun removeViews(constraintLayout: ConstraintLayout) {
        binding?.dispose()
        binding = null
        (constraintLayout as? KeyguardRootView)?.resetMusicClock()
        constraintLayout.findViewById<View>(R.id.music_clock_notification_barrier)
            ?.let(constraintLayout::removeView)
        clock?.onDimensionsChanged = null
        media.setMusicClockBottom(0)
        clock?.let(constraintLayout::removeView)
        clock = null
    }

    private class MusicClock(context: Context) : TextClock(context) {
        var onDimensionsChanged: (() -> Unit)? = null
        private var clockLayout = MediaViewController.MusicClockLayout()
        private val measurementPaint = Paint()
        private val spacing get() = resources.getDimensionPixelSize(R.dimen.music_clock_spacing)

        val topMargin: Int
            get() = Utils.getStatusBarHeaderHeightKeyguard(resources, display?.cutout) +
                (clockLayout.offsetDp * resources.displayMetrics.density).roundToInt()
        var rowHeight = 0
            private set
        val reservedBottom: Int get() = topMargin + rowHeight + spacing

        init {
            id = R.id.music_clock
            visibility = View.GONE
            gravity = Gravity.CENTER
            setSingleLine()
            setHorizontallyScrolling(false)
            setTextColor(Color.WHITE)
            setShadowLayer(resources.displayMetrics.density * 2, 0f, 0f, Color.DKGRAY)
            setShowCurrentUserTime(true)
            updateFormat()
            updateDimensions()
        }

        fun setClockLayout(newLayout: MediaViewController.MusicClockLayout) {
            if (clockLayout == newLayout) return
            clockLayout = newLayout
            updateDimensions()
        }

        override fun onConfigurationChanged(newConfig: Configuration) {
            super.onConfigurationChanged(newConfig)
            updateFormat()
            updateDimensions()
        }

        private fun updateDimensions() {
            val sizes = (10..clockLayout.sizeSp).toList().toIntArray()
            setAutoSizeTextTypeUniformWithPresetSizes(sizes, TypedValue.COMPLEX_UNIT_SP)
            measurementPaint.set(paint)
            measurementPaint.textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, clockLayout.sizeSp.toFloat(), resources.displayMetrics
            )
            val metrics = measurementPaint.fontMetrics
            rowHeight = ceil(metrics.bottom - metrics.top).toInt() + spacing * 2
            setPaddingRelative(spacing, 0, spacing, 0)
            if (visibility == View.VISIBLE) onDimensionsChanged?.invoke()
        }

        private fun updateFormat() {
            val locale = resources.configuration.locales[0]
            val date = DateFormat.getBestDateTimePattern(locale, "MMMEd")
            format12Hour = DateFormat.getBestDateTimePattern(locale, "hm") + "  " + date
            format24Hour = DateFormat.getBestDateTimePattern(locale, "Hm") + "  " + date
        }
    }
}
