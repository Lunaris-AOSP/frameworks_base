/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.liquidisland

import android.content.res.Resources
import android.graphics.Rect
import android.view.WindowManager
import com.android.systemui.res.R
import kotlin.math.ceil
import kotlin.math.min

data class LiquidIslandGeometry(
    val displayWidth: Int,
    val sourceX: Float,
    val sourceY: Float,
    val sourceRadius: Float,
    val fromCutout: Boolean,
    val top: Float,
    val pillHeight: Float,
    val pillMinWidth: Float,
    val pillMaxWidth: Float,
    val cardWidth: Float,
    val cardMaxHeight: Float,
    val cardRadius: Float,
    val sideMargin: Float,
    private val windowPadding: Float,
) {
    fun centerXFor(width: Float): Float {
        val half = width / 2f
        val min = sideMargin + half
        val max = displayWidth - sideMargin - half
        return if (min >= max) displayWidth / 2f else sourceX.coerceIn(min, max)
    }

    val compactWindowHeight: Int
        get() = ceil(top + pillHeight + windowPadding).toInt()

    val expandedWindowHeight: Int
        get() = ceil(top + cardMaxHeight + windowPadding).toInt()

    companion object {
        private const val MAX_SOURCE_RADIUS_DP = 16f
        private const val MIN_SOURCE_RADIUS_DP = 4f
        private const val MAX_CARD_HEIGHT_FRACTION = 0.8f

        fun compute(windowManager: WindowManager, res: Resources): LiquidIslandGeometry {
            val metrics = windowManager.currentWindowMetrics
            val bounds = metrics.bounds
            val width = bounds.width()
            val density = res.displayMetrics.density
            val sideMargin = res.getDimension(R.dimen.liquid_island_side_margin)

            val cutout: Rect? =
                metrics.windowInsets.displayCutout
                    ?.boundingRectTop
                    ?.takeUnless { it.isEmpty }
                    ?.let { Rect(it).apply { offset(-bounds.left, -bounds.top) } }

            val sourceX: Float
            val sourceY: Float
            val sourceRadius: Float
            val top: Float
            if (cutout != null) {
                sourceX = cutout.exactCenterX()
                sourceY = cutout.exactCenterY()
                sourceRadius =
                    (min(cutout.width(), cutout.height()) / 2f).coerceIn(
                        MIN_SOURCE_RADIUS_DP * density,
                        MAX_SOURCE_RADIUS_DP * density,
                    )
                top = cutout.bottom + res.getDimension(R.dimen.liquid_island_cutout_gap)
            } else {
                sourceRadius = res.getDimension(R.dimen.liquid_island_virtual_source_radius)
                sourceX = width / 2f
                sourceY = -sourceRadius * 0.4f
                top = res.getDimension(R.dimen.liquid_island_top_without_cutout)
            }

            val available = (width - 2f * sideMargin).coerceAtLeast(0f)
            val pillMaxWidth = min(res.getDimension(R.dimen.liquid_island_pill_max_width), available)
            return LiquidIslandGeometry(
                displayWidth = width,
                sourceX = sourceX,
                sourceY = sourceY,
                sourceRadius = sourceRadius,
                fromCutout = cutout != null,
                top = top,
                pillHeight = res.getDimension(R.dimen.liquid_island_pill_height),
                pillMinWidth = min(res.getDimension(R.dimen.liquid_island_pill_min_width), pillMaxWidth),
                pillMaxWidth = pillMaxWidth,
                cardWidth = min(res.getDimension(R.dimen.liquid_island_card_max_width), available),
                cardMaxHeight =
                    min(
                        res.getDimension(R.dimen.liquid_island_card_max_height),
                        bounds.height() * MAX_CARD_HEIGHT_FRACTION,
                    ),
                cardRadius = res.getDimension(R.dimen.liquid_island_card_radius),
                sideMargin = sideMargin,
                windowPadding = res.getDimension(R.dimen.liquid_island_window_padding),
            )
        }
    }
}
