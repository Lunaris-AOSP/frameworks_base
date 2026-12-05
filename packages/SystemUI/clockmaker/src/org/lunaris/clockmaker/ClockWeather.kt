/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lunaris.clockmaker

import android.content.ContentProvider
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import com.android.internal.util.lunaris.OmniJawsClient
import kotlin.math.roundToInt

internal data class ClockWeather(val temperature: String, val condition: String, val iconKey: String) {

    fun text(showCondition: Boolean, icon: ClockWeatherIconSpan?): CharSequence {
        if (temperature.isEmpty()) return ""
        val text = SpannableStringBuilder()
        if (icon != null) {
            text.append(ICON_PLACEHOLDER, icon, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.append(' ')
        }
        text.append(temperature).append('°')
        if (showCondition && condition.isNotEmpty()) text.append(" · ").append(condition)
        return text
    }

    class Reading(val weather: ClockWeather, val icon: Drawable?)

    companion object {
        val EMPTY = ClockWeather("", "", "")
        val URI: Uri = OmniJawsClient.WEATHER_URI
        private const val ICON_PLACEHOLDER = "￼"
        private const val DEFAULT_ICON_PACKAGE = "org.omnirom.omnijaws"
        private const val DEFAULT_ICON_PREFIX = "google_new"

        fun query(context: Context, userId: Int): Reading {
            val resolver = context.contentResolver
            val row = runCatching {
                resolver.query(ContentProvider.maybeAddUserId(URI, userId),
                    arrayOf("temperature", "condition", "condition_code"), null, null, null)?.use {
                    if (it.moveToFirst()) Triple(it.getString(0), it.getString(1),
                        if (it.isNull(2)) -1 else it.getInt(2)) else null
                }
            }.getOrNull() ?: return Reading(EMPTY, null)
            val raw = row.first?.trim().orEmpty()
            val temperature = raw.toFloatOrNull()?.takeIf { it.isFinite() }?.roundToInt()?.toString() ?: raw
            if (temperature.isEmpty()) return Reading(EMPTY, null)
            val condition = row.second.orEmpty().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                .joinToString(" ") { word -> word.lowercase().replaceFirstChar { it.uppercaseChar() } }
            val pack = runCatching {
                resolver.query(ContentProvider.maybeAddUserId(OmniJawsClient.SETTINGS_URI, userId),
                    arrayOf("icon_pack"), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "$DEFAULT_ICON_PACKAGE.$DEFAULT_ICON_PREFIX"
            val iconKey = "$pack/${row.third}"
            return Reading(ClockWeather(temperature, condition, iconKey), icon(context, pack, row.third))
        }

        private fun icon(context: Context, pack: String, code: Int): Drawable? {
            val split = pack.lastIndexOf('.')
            if (split > 0 && split < pack.length - 1) {
                drawable(context, pack.substring(0, split), "${pack.substring(split + 1)}_$code")?.let { return it }
            }
            return drawable(context, DEFAULT_ICON_PACKAGE, "${DEFAULT_ICON_PREFIX}_$code")
                ?: drawable(context, DEFAULT_ICON_PACKAGE, "${DEFAULT_ICON_PREFIX}_na")
        }

        private fun drawable(context: Context, packageName: String, name: String): Drawable? = runCatching {
            val res = context.packageManager.getResourcesForApplication(packageName)
            val id = res.getIdentifier(name, "drawable", packageName)
            if (id == 0) null else res.getDrawable(id, null)
        }.getOrNull()
    }
}

internal class ClockWeatherIconSpan(icon: Drawable) : ReplacementSpan() {
    private val drawable = icon.mutate()
    private val greyMatrix = ColorMatrix()
    var saturation = 1f
        set(value) {
            val clamped = value.coerceIn(0f, 1f)
            if (field == clamped) return
            field = clamped
            greyMatrix.setSaturation(clamped)
            drawable.colorFilter = if (clamped < 1f) ColorMatrixColorFilter(greyMatrix) else null
        }

    private fun size(paint: Paint): Int = (paint.textSize * ICON_SCALE).roundToInt().coerceAtLeast(1)

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int,
        fm: Paint.FontMetricsInt?): Int {
        if (fm != null) paint.getFontMetricsInt(fm)
        return size(paint)
    }

    override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float,
        top: Int, y: Int, bottom: Int, paint: Paint) {
        val size = size(paint)
        val metrics = paint.fontMetrics
        val centre = y + (metrics.ascent + metrics.descent) / 2f
        val save = canvas.save()
        try {
            canvas.translate(x, centre - size / 2f)
            drawable.setBounds(0, 0, size, size)
            drawable.alpha = paint.alpha
            drawable.draw(canvas)
        } finally {
            canvas.restoreToCount(save)
        }
    }

    companion object {
        private const val ICON_SCALE = 1.1f
    }
}
