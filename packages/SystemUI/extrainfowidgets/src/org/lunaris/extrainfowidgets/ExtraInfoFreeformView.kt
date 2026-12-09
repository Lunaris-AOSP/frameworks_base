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

package org.lunaris.extrainfowidgets

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import org.lunaris.clockmaker.ClockGlass
import org.lunaris.clockmaker.DynamicClockSettings
import kotlin.math.abs
import kotlin.math.roundToInt

class ExtraInfoFreeformView(context: Context) : ViewGroup(context) {
    private val catalog = ExtraInfoCatalog.load(context)
    private val outline =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2f * resources.displayMetrics.density
        }

    private class Slot(val id: String, val large: InfoWidgetPosition?, val small: InfoWidgetPosition?)

    private var currentLayout = ExtraInfoFreeformLayout()
    private var smallLayout: ExtraInfoFreeformLayout? = null
    private var slots = emptyList<Slot>()
    private var fractionAnimator: ValueAnimator? = null
    private var fractionTarget = 0f
    private val morphing = HashSet<View>()
    var selection: ExtraInfoFreeformLayout
        get() = currentLayout
        set(value) {
            val bounded = bound(value)
            if (dragId != null) {
                if (bounded == start) return
                clearDrag()
            }
            applySelection(bounded)
        }

    var smallSelection: ExtraInfoFreeformLayout?
        get() = smallLayout
        set(value) {
            val bounded = value?.let(::bound)
            if (smallLayout == bounded) return
            smallLayout = bounded
            updateSlots()
        }

    val hasContent: Boolean
        get() = slots.isNotEmpty()

    var smallFraction = 0f
        private set

    fun setClockSmallFraction(value: Float) {
        cancelFractionAnimation()
        applySmallFraction(value)
    }

    fun setClockSmall(small: Boolean, animate: Boolean) {
        val target = if (small) 1f else 0f
        if (fractionAnimator != null && fractionTarget == target) return
        cancelFractionAnimation()
        if (!animate || smallLayout == null || !isShown || !ValueAnimator.areAnimatorsEnabled() ||
            smallFraction == target) {
            applySmallFraction(target)
            return
        }
        fractionTarget = target
        val animation = ValueAnimator.ofFloat(smallFraction, target)
        fractionAnimator = animation
        animation.duration = (DynamicClockSettings.TRANSITION_DURATION * abs(target - smallFraction))
            .toLong().coerceAtLeast(80L)
        animation.interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
        animation.addUpdateListener {
            if (fractionAnimator === animation) applySmallFraction(it.animatedValue as Float)
        }
        animation.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(ended: Animator) {
                if (fractionAnimator !== animation) return
                fractionAnimator = null
                applySmallFraction(target)
            }
        })
        animation.start()
    }

    private fun cancelFractionAnimation() {
        val running = fractionAnimator
        fractionAnimator = null
        running?.cancel()
    }

    private fun applySmallFraction(value: Float) {
        val fraction = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
        if (smallFraction == fraction) return
        val rebase = (smallFraction >= 1f) != (fraction >= 1f)
        smallFraction = fraction
        if (smallLayout == null) return
        applyTransforms()
        if (rebase) requestLayout()
    }

    private fun bound(value: ExtraInfoFreeformLayout) =
        value.copy(
            widgets =
                value.widgets
                    .distinctBy { it.id }
                    .filter { position -> catalog.any { it.id == position.id } }
                    .take(ExtraInfoFreeformLayout.MAX_WIDGETS)
                    .map {
                        it.copy(
                            x = coordinate(it.x, 0.5f),
                            y = coordinate(it.y, 0.35f),
                            scale = ExtraInfoFreeformLayout.clampScale(it.scale),
                        )
                    }
        )

    var contentVisible = true
        set(value) {
            field = value
            updateVisibility()
        }

    var suppressed = false
        set(value) {
            field = value
            updateVisibility()
        }

    var burnInOffsetX = 0f
        set(value) {
            field = if (value.isFinite()) value else 0f
            applyTransforms()
        }

    var burnInOffsetY = 0f
        set(value) {
            field = if (value.isFinite()) value else 0f
            applyTransforms()
        }

    var data = InfoData()
        set(value) {
            field = value
            children().forEach { it.data = value }
        }

    var appearance = InfoAppearance()
        set(value) {
            field = value
            children().forEach { it.appearance = value }
            applyTransforms()
        }

    var glassBlurAmount = 1f
        set(value) {
            if (!value.isFinite()) return
            val amount = value.coerceIn(0f, 1f)
            if (field == amount) return
            field = amount
            for (index in 0 until childCount) {
                (getChildAt(index) as InfoWidgetView).glassBlurAmount = amount
            }
        }

    private var glassPreview: ClockGlass? = null
    private var glassSpace: View? = null
    private var glassOffset = 0f

    fun setGlassPreview(material: ClockGlass?, space: View, offsetY: Float = 0f) {
        glassPreview = material
        glassSpace = space
        glassOffset = offsetY
        children().forEach { it.setGlassPreview(material, space, offsetY) }
    }

    var blurSource: View? = null
        set(value) {
            field = value
            children().forEach { it.setBlurSource(value) }
        }

    var onAction: ((String) -> Unit)? = null
        set(value) {
            field = value
            updateActions()
        }

    var previewScale = 1f
        set(value) {
            val scale = if (value.isFinite()) value.coerceAtLeast(0f) else 1f
            if (field != scale) {
                finishDrag(cancel = true)
                field = scale
                requestLayout()
            }
        }

    var editable = false
        set(value) {
            if (field == value) return
            if (!value) finishDrag(cancel = true)
            field = value
            updateActions()
            invalidate()
        }

    var selectedId: String? = null
        set(value) {
            field = value
            invalidate()
        }

    var onSelected: ((String) -> Unit)? = null
    var onEdit: ((ExtraInfoFreeformLayout) -> Unit)? = null
    var onVisibilityChanged: (() -> Unit)? = null
    private var dragId: String? = null
    private var pointerId = -1
    private var downX = 0f
    private var downY = 0f
    private var start = selection
    private var dragging = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        clipChildren = false
        clipToPadding = true
    }

    private fun coordinate(value: Float, fallback: Float) =
        if (value.isFinite()) value.coerceIn(0f, 1f) else fallback

    private fun applySelection(value: ExtraInfoFreeformLayout) {
        if (currentLayout == value) return
        currentLayout = value
        updateSlots()
    }

    private fun updateSlots() {
        val small = smallLayout
        val next =
            if (small == null) currentLayout.widgets.map { Slot(it.id, it, it) }
            else {
                val smallById = small.widgets.associateBy { it.id }
                val largeIds = currentLayout.widgets.mapTo(HashSet()) { it.id }
                currentLayout.widgets.map { Slot(it.id, it, smallById[it.id]) } +
                    small.widgets.filter { it.id !in largeIds }.map { Slot(it.id, null, it) }
            }
        val rebuild = slots.map { it.id } != next.map { it.id }
        slots = next
        if (rebuild) rebuild() else requestLayout()
        invalidate()
    }

    private fun updateVisibility() {
        val visible = contentVisible && !suppressed
        if (!visible) finishDrag(cancel = true)
        visibility = if (visible) VISIBLE else GONE
    }

    private fun children() = (0 until childCount).map { getChildAt(it) as InfoWidgetView }

    private fun updateActions() {
        children().forEach { it.onAction = if (editable) null else onAction }
    }

    private fun rebuild() {
        removeAllViews()
        morphing.clear()
        slots.forEach { slot ->
            val design = catalog.first { it.id == slot.id }
            addView(
                InfoWidgetView(context, design).also {
                    it.data = data
                    it.appearance = appearance
                    it.glassBlurAmount = glassBlurAmount
                    it.onAction = if (editable) null else onAction
                    it.setBlurSource(blurSource)
                    glassSpace?.let { space -> it.setGlassPreview(glassPreview, space, glassOffset) }
                }
            )
        }
        requestLayout()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) finishDrag(cancel = true)
        onVisibilityChanged?.invoke()
    }

    override fun onDetachedFromWindow() {
        finishDrag(cancel = true)
        cancelFractionAnimation()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw || h != oldh) finishDrag(cancel = true)
    }

    private fun cellSize(width: Int, height: Int): Float {
        val density = resources.displayMetrics.density * previewScale
        return minOf(
            64f * density,
            (width - 32f * density).coerceAtLeast(0f) / (4 + 3 * GAP),
            height.toFloat(),
        )
    }

    private fun basePosition(slot: Slot): InfoWidgetPosition =
        if (smallFraction >= 1f) slot.small ?: slot.large!! else slot.large ?: slot.small!!

    private fun frameSize(child: InfoWidgetView, scale: Float, cell: Float, width: Int, height: Int): Pair<Int, Int> {
        val span = child.widget.span(4)
        val aspect = span + GAP * (span - 1)
        val size = minOf(cell * scale, width / aspect, height.toFloat())
        return (size * aspect).roundToInt() to size.roundToInt()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        val cell = cellSize(width, height)
        children().forEachIndexed { index, child ->
            val (w, h) = frameSize(child, basePosition(slots[index]).scale, cell, width, height)
            child.measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        slots.forEachIndexed { index, slot ->
            val child = getChildAt(index)
            val position = basePosition(slot)
            val x = ((right - left - child.measuredWidth).coerceAtLeast(0) * position.x).roundToInt()
            val y = ((bottom - top - child.measuredHeight).coerceAtLeast(0) * position.y).roundToInt()
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
        }
        applyTransforms()
    }

    private fun applyTransforms() {
        val cell = cellSize(width, height)
        val fraction = if (smallLayout == null) 0f else smallFraction
        children().forEachIndexed { index, child ->
            val slot = slots.getOrNull(index) ?: return@forEachIndexed
            if (child.width <= 0 || child.height <= 0) return@forEachIndexed
            val large = slot.large
            val small = slot.small
            val from = large ?: small!!
            val to = small ?: large!!
            val (fromW, fromH) = frameSize(child, from.scale, cell, width, height)
            val (toW, toH) = frameSize(child, to.scale, cell, width, height)
            val fromX = ((width - fromW).coerceAtLeast(0) * from.x).roundToInt().toFloat()
            val fromY = ((height - fromH).coerceAtLeast(0) * from.y).roundToInt().toFloat()
            val toX = ((width - toW).coerceAtLeast(0) * to.x).roundToInt().toFloat()
            val toY = ((height - toH).coerceAtLeast(0) * to.y).roundToInt().toFloat()
            val frameW = lerp(fromW.toFloat(), toW.toFloat(), fraction)
            val frameH = lerp(fromH.toFloat(), toH.toFloat(), fraction)
            val presence = when {
                large == null -> ((fraction - FADE_OVERLAP) / (1f - FADE_OVERLAP)).coerceIn(0f, 1f)
                small == null -> (1f - fraction / (1f - FADE_OVERLAP)).coerceIn(0f, 1f)
                else -> 1f
            }
            val fade = lerp(0.92f, 1f, presence)
            val centerX = lerp(fromX + fromW / 2f, toX + toW / 2f, fraction)
            val centerY = lerp(fromY + fromH / 2f, toY + toH / 2f, fraction)
            val halfW = frameW * fade / 2f
            val halfH = frameH * fade / 2f
            val scaleX = frameW / child.width * fade
            val scaleY = frameH / child.height * fade
            if (scaleX != 1f || scaleY != 1f || child in morphing) {
                child.animate().cancel()
                child.pivotX = child.width / 2f
                child.pivotY = child.height / 2f
                child.scaleX = scaleX
                child.scaleY = scaleY
                if (scaleX != 1f || scaleY != 1f) morphing += child else morphing -= child
            }
            child.translationX = centerX - (child.left + child.width / 2f) +
                burnInOffsetX.coerceIn(halfW - centerX, (width - centerX - halfW).coerceAtLeast(halfW - centerX))
            child.translationY = centerY - (child.top + child.height / 2f) +
                burnInOffsetY.coerceIn(halfH - centerY, (height - centerY - halfH).coerceAtLeast(halfH - centerY))
            val shown = presence * presence * (3f - 2f * presence)
            child.alpha = child.opacityAlpha * shown
            child.visibility = if (shown > 0f) VISIBLE else INVISIBLE
        }
    }

    private fun lerp(start: Float, end: Float, amount: Float) = start + (end - start) * amount

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!editable) return
        val index = slots.indexOfFirst { it.id == selectedId }
        val child = getChildAt(index) ?: return
        val inset = outline.strokeWidth / 2f
        canvas.drawRoundRect(
            child.left + inset,
            child.top + inset,
            child.right - inset,
            child.bottom - inset,
            12f,
            12f,
            outline,
        )
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (!editable || event.actionMasked != MotionEvent.ACTION_DOWN) return false
        finishDrag(cancel = true)
        val child =
            children().asReversed().firstOrNull {
                event.x >= it.left && event.x < it.right && event.y >= it.top && event.y < it.bottom
            } ?: return false
        dragId = child.widget.id
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val id = dragId ?: return false
        if (!editable) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                start = selection
                pointerId = event.getPointerId(0)
                downX = event.x
                downY = event.y
                dragging = false
                selectedId = id
                parent?.requestDisallowInterceptTouchEvent(true)
                onSelected?.invoke(id)
            }
            MotionEvent.ACTION_MOVE,
            MotionEvent.ACTION_UP -> {
                val pointer = event.findPointerIndex(pointerId)
                if (pointer < 0) {
                    finishDrag(cancel = true)
                    return true
                }
                val dx = event.getX(pointer) - downX
                val dy = event.getY(pointer) - downY
                if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                    dragging = true
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                if (dragging) {
                    val position = start.widgets.firstOrNull { it.id == id }
                    val child = children().firstOrNull { it.widget.id == id }
                    if (position != null && child != null) {
                        applySelection(
                            start.move(
                                id,
                                position.x + dx / (width - child.measuredWidth).coerceAtLeast(1),
                                position.y + dy / (height - child.measuredHeight).coerceAtLeast(1),
                            )
                        )
                    }
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    if (!dragging) performClick()
                    finishDrag(cancel = false)
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == pointerId) finishDrag(cancel = true)
            }
            MotionEvent.ACTION_CANCEL -> finishDrag(cancel = true)
        }
        return true
    }

    private fun finishDrag(cancel: Boolean) {
        if (dragId == null) return
        val result = selection
        val previous = start
        val changed = dragging && result != previous
        clearDrag()
        if (cancel) applySelection(previous) else if (changed) onEdit?.invoke(result)
    }

    private fun clearDrag() {
        dragId = null
        pointerId = -1
        dragging = false
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    companion object {
        private const val GAP = 0.0315f / 0.171f
        private const val FADE_OVERLAP = 0.4f
    }
}
