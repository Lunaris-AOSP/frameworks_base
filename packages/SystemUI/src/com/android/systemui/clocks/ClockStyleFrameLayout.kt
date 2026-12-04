/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.clocks

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout
import org.lunaris.clockmaker.ClockDesignView
import org.lunaris.clockmaker.ClockViewTransform

class ClockStyleFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
    var clockScale: Float = 1f
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    init {
        clipChildren = false
        clipToPadding = false
    }

    internal fun layoutHeightFor(clockWidth: Int, clockHeight: Int, clockMaker: Boolean): Int {
        val height = paddingTop + ClockViewTransform.layoutHeight(
            clockWidth, clockHeight, clockScale, clockMaker) + paddingBottom
        return height.coerceAtLeast(suggestedMinimumHeight)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val clock = getChildAt(0)?.takeIf { it.visibility != GONE } ?: return
        setMeasuredDimension(
            measuredWidthAndState,
            resolveSizeAndState(
                layoutHeightFor(clock.measuredWidth, clock.measuredHeight, clock is ClockDesignView),
                heightMeasureSpec,
                measuredState shl MEASURED_HEIGHT_STATE_SHIFT,
            ),
        )
    }
}
