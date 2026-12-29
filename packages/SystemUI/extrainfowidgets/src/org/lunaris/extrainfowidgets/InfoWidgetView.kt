/* SPDX-License-Identifier: GPL-3.0-only */
package org.lunaris.extrainfowidgets

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.SystemClock
import android.os.Vibrator
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import com.android.axion.blur.AxBlurBackgroundRenderer
import com.android.axion.blur.AxBlurColors
import com.android.internal.util.lunaris.FontController
import org.lunaris.clockmaker.ClockGlass
import org.lunaris.clockmaker.ClockGlassStyle
import org.lunaris.clockmaker.GlassSurfaceRenderer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import org.json.JSONObject

data class InfoAppearance(
    val colorMode: String = "default",
    val customColor: Int = Color.WHITE,
    val opacity: Int = 100,
    val blur: Boolean = false,
    val dozing: Boolean = false,
    val backgroundStyle: String = InfoBackground.AX_BLUR,
    val glassStyle: ClockGlassStyle = InfoBackground.GLASS_DEFAULT,
    val userId: Int? = null,
) {
    val liquidGlass: Boolean get() = blur && backgroundStyle == InfoBackground.LIQUID_GLASS
    val axBlur: Boolean get() = blur && !liquidGlass
}

class InfoWidgetView(context: Context, val widget: InfoWidget) : View(context) {
    var data: InfoData = InfoData()
        set(value) {
            if (field != value) {
                if (field.weather?.icon !== value.weather?.icon) {
                    weatherIcon =
                        value.weather?.icon?.let {
                            (it.constantState?.newDrawable(resources) ?: it).mutate()
                        }
                }
                val ringerOnlyUnchanged =
                    hasRingerSlider &&
                        field.tile("RINGER") == value.tile("RINGER") &&
                        field.tile("DND") == value.tile("DND")
                val irrelevantOnly =
                    field ==
                        value.copy(
                            lyrics = if (usesLyrics) value.lyrics else field.lyrics,
                            lyricLine = if (usesLyrics) value.lyricLine else field.lyricLine,
                            lyricNext = if (usesLyrics) value.lyricNext else field.lyricNext,
                            duo = if (usesDuo) value.duo else field.duo,
                        )
                field = value
                if (ringerOnlyUnchanged) return
                if (hasRingerSlider) syncRingerTarget()
                if (!irrelevantOnly) refresh()
            }
        }

    internal var aodAlpha = 1f
        set(value) {
            if (field == value) return
            field = value
            if (value <= 0f) {
                isPressed = false
                tap = null
                cancelRingerGesture()
                shown.clear()
                changes.clear()
                gaugeValues.clear()
                gaugeAnims.clear()
            }
        }

    val opacityAlpha: Float
        get() =
            appearance.opacity.coerceIn(0, if (appearance.dozing) 70 else 100) / 100f * aodAlpha

    var appearance = InfoAppearance()
        set(value) {
            if (field == value) return
            field = value
            alpha = opacityAlpha
            blurs.values.forEach { it.setEnabled(value.axBlur && !value.dozing) }
            glass.userId = value.userId ?: context.userId
            glass.enabled = value.liquidGlass && !value.dozing
            glass.prepare(value.glassStyle.takeIf { value.liquidGlass })
            if (value.dozing) {
                jelly.reset()
                isPressed = false
                tap = null
                cancelRingerGesture()
                gaugeAnims.clear()
            }
            updateClickability()
            refresh()
        }

    var onAction: ((String) -> Unit)? = null
        set(value) {
            field = value
            updateClickability()
        }

    private val blurs = mutableMapOf<String, AxBlurBackgroundRenderer>()
    private val glass = GlassSurfaceRenderer(this)
    var glassBlurAmount: Float
        get() = glass.blurAmount
        set(value) { glass.blurAmount = value }
    private var blurSource: View? = null
    private val paint =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = Rect()
    private val path = Path()
    private val duoArcRect = RectF()
    private val duoPath = Path()
    private val layers =
        widget.design.getJSONArray("layers").let { array ->
            (0 until array.length()).associate { i ->
                array.getJSONObject(i).let { it.getString("id") to it }
            }
        }
    private val usesLyrics = layers.values.any { it.optString("type").startsWith("LYRIC_") }
    private val usesDuo = layers.values.any { it.optString("type") == "DUO_STATUS" }
    private val hasRingerSlider = layers.values.any { it.optString("type") == "RINGER_SLIDER" }
    private val ringerModes: List<Int> by lazy {
        val vibrator = context.getSystemService(Vibrator::class.java)
        if (vibrator?.hasVibrator() == true) listOf(RINGER_SILENT, RINGER_VIBRATE, RINGER_NORMAL)
        else listOf(RINGER_SILENT, RINGER_NORMAL)
    }
    private val ringerBox = RectF()
    private var ringerDragging = false
    private var ringerLongPressed = false
    private var ringerDragPos = 0f
    private var ringerDragStartPos = 0f
    private var ringerDragStartX = 0f
    private var ringerAnimStartPos = 0f
    private var ringerAnimTargetPos = 0f
    private var ringerAnimStartTime = 0L
    private var ringerAnimInitialized = false
    private var ringerLastMode = -1
    private val touchSlop by lazy { ViewConfiguration.get(context).scaledTouchSlop }
    private val ringerInterpolator = DecelerateInterpolator(1.5f)
    private val ringerSecondTick = Runnable {
        performHapticFeedback(
            HapticFeedbackConstants.CLOCK_TICK,
            HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING,
        )
    }
    private val ringerLongPress = Runnable {
        if (!appearance.dozing && onAction != null) {
            ringerLongPressed = true
            ringerDragging = false
            performHapticFeedback(
                HapticFeedbackConstants.LONG_PRESS,
                HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING,
            )
            onAction?.invoke("RINGER_DND")
            playJelly(InfoWidgetJellyAnimator.Impulse.RINGER_SNAP)
        }
    }
    private var baseScaleX = 1f
    private var baseScaleY = 1f
    private var baseTranslationX = 0f
    private var baseTranslationY = 0f
    private val jelly = InfoWidgetJellyAnimator(this, ::applyComposedTransform)
    private val actions =
        layers.values.mapNotNull { it.optString("tile").takeIf(String::isNotEmpty) }.distinct()
    private val hits = mutableMapOf<String, RectF>()
    private var frames: Frame? = null
    private var downX = 0f
    private var downY = 0f
    private var tap: String? = null
    private val fonts = mutableMapOf<String, Typeface>()
    private val rippleMask = GradientDrawable().apply { setColor(Color.WHITE) }
    private val ripple = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), null, rippleMask)
    private val mediaPlaceholder = JSONObject().put("type", "MEDIA_ICON").put("weight", 500)
    private var weatherIcon: Drawable? = null
    private val shown = mutableMapOf<String, String>()
    private val changes = mutableMapOf<String, Pair<String, Long>>()
    private val gaugeValues = mutableMapOf<String, Float>()
    private val gaugeAnims = mutableMapOf<String, Triple<Float, Float, Long>>()
    private val slideInterpolator = DecelerateInterpolator(1.6f)
    private val weatherSampleIcon by lazy {
        context.getDrawable(R.drawable.extra_info_weather_sunny)!!.mutate()
    }
    private val weatherUnavailableIcon by lazy {
        context.getDrawable(R.drawable.extra_info_weather_unavailable)!!.mutate()
    }
    private val earbudsIcon by lazy {
        context.getDrawable(R.drawable.extra_info_earbuds)!!.mutate()
    }
    private val ringerSilentIcon by lazy {
        context.getDrawable(R.drawable.extra_info_ringer_silent)!!.mutate()
    }
    private val ringerVibrateIcon by lazy {
        context.getDrawable(R.drawable.extra_info_ringer_vibrate)!!.mutate()
    }
    private val ringerNormalIcon by lazy {
        context.getDrawable(R.drawable.extra_info_ringer_normal)!!.mutate()
    }
    private val ringerDndIcon by lazy {
        context.getDrawable(R.drawable.extra_info_ringer_dnd)!!.mutate()
    }
    private val duoBoltIcon by lazy {
        context.getDrawable(R.drawable.extra_info_duo_bolt)!!.mutate()
    }
    private val duoEthernetIcon by lazy {
        context.getDrawable(R.drawable.extra_info_duo_ethernet)!!.mutate()
    }
    private val duoAirplaneIcon by lazy {
        context.getDrawable(R.drawable.extra_info_duo_airplane)!!.mutate()
    }
    private val weatherDozeFilter by lazy {
        ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        refresh()
    }

    private fun updateClickability() {
        isClickable = onAction != null && actions.isNotEmpty() && !appearance.dozing
        isFocusable = isClickable
        foreground = if (isClickable && !hasRingerSlider) ripple else null
    }

    fun setBlurSource(source: View?) {
        blurSource = source
        blurs.values.forEach { configureSource(it) }
    }

    fun setGlassPreview(material: ClockGlass?, space: View, offsetY: Float = 0f) = glass.setPreview(material, space, offsetY)

    internal fun setBaseTransform(
        scaleX: Float,
        scaleY: Float,
        translationX: Float,
        translationY: Float,
    ) {
        if (
            baseScaleX == scaleX &&
                baseScaleY == scaleY &&
                baseTranslationX == translationX &&
                baseTranslationY == translationY
        ) {
            return
        }
        baseScaleX = scaleX
        baseScaleY = scaleY
        baseTranslationX = translationX
        baseTranslationY = translationY
        applyComposedTransform()
    }

    internal fun playJelly(impulse: InfoWidgetJellyAnimator.Impulse) {
        if (appearance.dozing) return
        jelly.play(impulse)
    }

    internal fun resetJelly() {
        jelly.reset()
    }

    private fun applyComposedTransform() {
        if (width > 0 && height > 0) {
            val cx = width / 2f
            val cy = height / 2f
            if (pivotX != cx) pivotX = cx
            if (pivotY != cy) pivotY = cy
        }
        scaleX = baseScaleX * jelly.scaleX
        scaleY = baseScaleY * jelly.scaleY
        translationX = baseTranslationX
        translationY = baseTranslationY + jelly.translationY
    }

    private fun configureSource(blur: AxBlurBackgroundRenderer) {
        blur.setSourceView(blurSource)
        blur.setPreferSourceBlur(blurSource != null)
        blur.setRequireSourceBlur(blurSource != null)
        if (blurSource != null) blur.refreshSourceBlur()
    }

    private fun backgroundBlur(id: String): AxBlurBackgroundRenderer =
        blurs.getOrPut(id) {
            AxBlurBackgroundRenderer(this, enabled = appearance.axBlur && !appearance.dozing).also {
                configureSource(it)
                if (isAttachedToWindow) it.onAttachedToWindow()
            }
        }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        glass.onAttachedToWindow()
        blurs.values.forEach {
            configureSource(it)
            it.onAttachedToWindow()
        }
    }

    override fun onDetachedFromWindow() {
        jelly.reset()
        isPressed = false
        tap = null
        cancelRingerGesture()
        shown.clear()
        changes.clear()
        gaugeValues.clear()
        gaugeAnims.clear()
        blurs.values.forEach { it.onDetachedFromWindow() }
        glass.onDetachedFromWindow()
        super.onDetachedFromWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        fonts.clear()
        refresh()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rippleMask.cornerRadius =
            min(w, h) * (layers["bg"]?.optDouble("radius", 0.5)?.toFloat() ?: 0.5f)
        applyComposedTransform()
    }

    override fun onVisibilityAggregated(visible: Boolean) {
        super.onVisibilityAggregated(visible)
        if (!visible) {
            jelly.reset()
            cancelRingerGesture()
            gaugeAnims.clear()
        }
        blurs.values.forEach { it.onVisibilityAggregated(visible) }
        glass.onVisibilityAggregated(visible)
    }

    override fun verifyDrawable(who: Drawable): Boolean =
        blurs.values.any { it.verifyDrawable(who) } || super.verifyDrawable(who)

    private fun refresh() {
        frames = null
        contentDescription =
            (listOf(widget.name) +
                    layers.values.mapNotNull {
                        when {
                            it.optString("type") in setOf("BT_DEVICE_ICON", "BT_DEVICE_IMAGE") ->
                                data.text(context, "BT_DEVICE_NAME", "")
                            it.optString("type") == "GAUGE" &&
                                it.optString("format") == "bluetooth" ->
                                data.text(context, "BT_DEVICE_STATUS", "")
                            it.optString("type") == "RINGER_SLIDER" ->
                                context.getString(
                                    when {
                                        data.tile("DND") != 0 -> R.string.extra_info_ringer_dnd
                                        data.tile("RINGER") == RINGER_VIBRATE ->
                                            R.string.extra_info_ringer_vibrate
                                        data.tile("RINGER") == RINGER_NORMAL ->
                                            R.string.extra_info_ringer_normal
                                        else -> R.string.extra_info_ringer_silent
                                    }
                                )
                            it.optString("type") == "DUO_STATUS" -> {
                                val duo = effectiveDuoStatus()
                                listOfNotNull(
                                        duo.batteryLevel?.let { "$it%" },
                                        if (duo.batteryState == InfoDuoBatteryState.CHARGING)
                                            context.getString(R.string.extra_info_charging)
                                        else null,
                                        duo.description.takeIf(String::isNotBlank),
                                        when {
                                            duo.bluetoothConnected ->
                                                context.getString(R.string.extra_info_bt_connected)
                                            duo.bluetoothEnabled ->
                                                context.getString(R.string.extra_info_bt_no_device)
                                            else -> null
                                        },
                                    )
                                    .joinToString(", ")
                            }
                            else -> null
                        }
                    } +
                    layers.values
                        .filter {
                            !(it.optBoolean("hideIdle") && data.idle(it.optString("type"))) &&
                                it.optString("type") !in
                                setOf(
                                    "TEXT",
                                    "CARD",
                                    "GAUGE",
                                    "TILE",
                                    "MEDIA_ART",
                                    "BT_DEVICE_IMAGE",
                                    "RINGER_SLIDER",
                                    "DUO_STATUS",
                                ) &&
                                (!it.optString("type").endsWith("_ICON") ||
                                    it.optString("type") == "WEATHER_ICON")
                        }
                        .map { text(it) })
                .filter(String::isNotBlank)
                .distinct()
                .joinToString(", ")
        invalidate()
    }

    private fun text(layer: JSONObject): String {
        val result =
            if (layer.optString("type") == "TILE") data.glyph(layer.optString("tile"))
            else data.text(context, layer.optString("type"), layer.optString("format"))
        return if (layer.optBoolean("caps")) result.uppercase(Locale.getDefault()) else result
    }

    private fun prepare(layer: JSONObject, size: Float) {
        val symbol =
            layer.optString("type").endsWith("_ICON") ||
                layer.optString("type") == "TILE" ||
                layer.optString("font").startsWith("res:symbols")
        val weight =
            if (appearance.dozing) layer.optInt("sleepWeight", 250) else layer.optInt("weight", 500)
        val fill = if (layer.has("tile") && data.tile(layer.optString("tile")) == 0) 0 else 1
        val key = "$symbol/$weight/$fill"
        paint.typeface =
            fonts.getOrPut(key) {
                val customTypeface =
                    if (symbol) null
                    else
                        FontController.getOverrideTypeface(
                            if (weight >= 500) "sans-serif-medium" else "sans-serif"
                        )
                val resource =
                    if (symbol) R.font.extra_info_symbols else R.font.extra_info_google_sans_flex
                val base = customTypeface ?: resources.getFont(resource)
                TextPaint().apply {
                    typeface = Typeface.create(base, weight, false)
                    fontVariationSettings =
                        when {
                            symbol -> "'FILL' $fill, 'wght' $weight"
                            customTypeface == null -> "'opsz' 144, 'wght' $weight"
                            else -> null
                        }
                }.typeface
            }
        paint.textSize = size
        paint.letterSpacing = layer.optDouble("tracking", 0.0).toFloat()
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.WHITE
    }

    private data class Frame(
        val node: JSONObject,
        val width: Float,
        val height: Float,
        val children: List<Frame> = emptyList(),
        val text: String = "",
        val cap: Float = height,
        val content: Float = width,
    )

    private fun measure(node: JSONObject): Frame {
        if (node.has("layer")) {
            val layer = layers.getValue(node.getString("layer"))
            val size = node.getDouble("size").toFloat()
            if (
                layer.optString("type") in
                    setOf(
                        "CARD",
                        "GAUGE",
                        "MEDIA_ART",
                        "WEATHER_ICON",
                        "BT_DEVICE_ICON",
                        "BT_DEVICE_IMAGE",
                        "RINGER_SLIDER",
                        "DUO_STATUS",
                    )
            ) {
                return Frame(node, size, size / layer.optDouble("aspect", 1.0).toFloat())
            }
            prepare(layer, 1000f)
            var value = text(layer)
            if (layer.has("maxEms"))
                value =
                    TextUtils.ellipsize(
                            value,
                            paint,
                            layer.getDouble("maxEms").toFloat() * 1000f,
                            TextUtils.TruncateAt.END,
                        )
                        .toString()
            paint.getTextBounds("0", 0, 1, rect)
            val icon =
                layer.optString("type").endsWith("_ICON") ||
                    layer.optString("type") == "TILE" ||
                    layer.optString("font").startsWith("res:symbols")
            val cap = size * if (icon) 1f else rect.height() / 1000f
            val content = paint.measureText(value) / 1000f * size
            val reserved =
                if (layer.optString("type").startsWith("LYRIC_"))
                    layer.optDouble("maxEms", 0.0).toFloat() * size
                else 0f
            return Frame(
                node,
                maxOf(content, reserved),
                cap + size * 0.24f,
                text = value,
                cap = cap,
                content = content,
            )
        }
        val kind = listOf("stack", "row", "column").first { node.has(it) }
        val group = node.getJSONObject(kind)
        val array = group.getJSONArray("children")
        val children = (0 until array.length()).map { measure(array.getJSONObject(it)) }
        val gap = group.optDouble("gap", 0.0).toFloat() * (children.size - 1).coerceAtLeast(0)
        val width =
            when (kind) {
                "row" -> children.sumOf { it.width.toDouble() }.toFloat() + gap
                "stack" ->
                    group
                        .optDouble("width", children.maxOfOrNull { it.width }?.toDouble() ?: 0.0)
                        .toFloat()
                else -> children.maxOfOrNull { it.width } ?: 0f
            }
        val height =
            when (kind) {
                "column" -> children.sumOf { it.height.toDouble() }.toFloat() + gap
                "stack" ->
                    group
                        .optDouble("height", children.maxOfOrNull { it.height }?.toDouble() ?: 0.0)
                        .toFloat()
                else -> children.maxOfOrNull { it.height } ?: 0f
            }
        val descent =
            when (kind) {
                "column" -> children.lastOrNull()?.let { it.height - it.cap } ?: 0f
                "row" -> children.maxOfOrNull { it.height - it.cap } ?: 0f
                else -> 0f
            }
        return Frame(node, width, height, children, cap = height - descent)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val frame = frames ?: measure(widget.design.getJSONObject("large")).also { frames = it }
        val unit =
            min(width / frame.width.coerceAtLeast(0.001f), height / maxOf(0.171f, frame.height))
        hits.clear()
        drawFrame(
            canvas,
            frame,
            (width - frame.width * unit) / 2f,
            (height - frame.height * unit) / 2f,
            unit,
        )
    }

    private fun offset(align: String, outer: Float, inner: Float) =
        when (align) {
            "END" -> outer - inner
            "CENTER" -> (outer - inner) / 2f
            else -> 0f
        }

    private fun drawFrame(
        canvas: Canvas,
        frame: Frame,
        x: Float,
        y: Float,
        unit: Float,
        align: String = "START",
    ) {
        val node = frame.node
        if (node.has("layer")) {
            drawLayer(canvas, frame, x, y, unit, align)
            return
        }
        val kind = listOf("stack", "row", "column").first { node.has(it) }
        val group = node.getJSONObject(kind)
        var cursor = 0f
        frame.children.forEach { child ->
            val align =
                if (kind == "stack") child.node.optString("anchor", "START")
                else group.optString("align", "START")
            val left =
                when (kind) {
                    "row" -> cursor
                    else -> offset(align, frame.width, child.content)
                } + child.node.optDouble("x", 0.0).toFloat()
            val top =
                when (kind) {
                    "column" -> cursor
                    "stack" -> (frame.height - child.cap) / 2f
                    else -> offset(align, frame.height, child.height)
                } + child.node.optDouble("y", 0.0).toFloat()
            drawFrame(
                canvas,
                child,
                x + left * unit,
                y + top * unit,
                unit,
                if (kind == "row") "START" else align,
            )
            cursor +=
                (if (kind == "row") child.width else child.height) +
                    group.optDouble("gap", 0.0).toFloat()
        }
    }

    private fun color(value: String): Int {
        val original =
            if (value == "accent1") context.getColor(android.R.color.system_accent1_100)
            else runCatching { Color.parseColor(value) }.getOrDefault(Color.WHITE)
        if (appearance.dozing) return (original and -0x1000000) or 0xFFFFFF
        val foreground = value == "accent1" || (original and 0xFFFFFF) == 0xFFFFFF
        if (!foreground) return original
        val tint =
            when (appearance.colorMode) {
                "accent" -> context.getColor(android.R.color.system_accent1_100)
                "custom" -> appearance.customColor
                else -> return original
            }
        return (original and -0x1000000) or (tint and 0xFFFFFF)
    }

    private fun drawLayer(
        canvas: Canvas,
        frame: Frame,
        x: Float,
        y: Float,
        unit: Float,
        align: String,
    ) {
        val id = frame.node.getString("layer")
        val layer = layers.getValue(id)
        val type = layer.getString("type")
        if (
            (appearance.dozing && layer.optString("sleepStyle") == "HIDE") ||
                (layer.optBoolean("hideIdle") && data.idle(type))
        ) {
            shown.remove(id)
            changes.remove(id)
            return
        }
        val box = RectF(x, y, x + frame.width * unit, y + frame.cap * unit)
        var ink = color(layer.optString("color", "#FFFFFF"))
        val tile = layer.optString("tile")
        if (tile.isNotEmpty()) {
            hits[tile]?.union(box) ?: run { hits[tile] = RectF(box) }
            if (!appearance.dozing && data.tile(tile) != 0 && layer.has("activeColor"))
                ink = color(layer.getString("activeColor"))
        }
        paint.color = ink
        paint.style = Paint.Style.FILL
        paint.shader = null
        val radius = min(box.width(), box.height()) * layer.optDouble("radius", 0.5).toFloat()
        when (type) {
            "CARD" -> {
                val outlined = layer.optBoolean("outline") || appearance.dozing
                if (appearance.liquidGlass && !appearance.dozing && !outlined) {
                    val tint = if (tile.isNotEmpty() && data.tile(tile) != 0) ink else color("#FFFFFF")
                    if (glass.draw(canvas, id, box, radius, appearance.glassStyle, tint)) return
                }
                if (appearance.axBlur && !appearance.dozing && !outlined) {
                    val overlay =
                        if (tile.isNotEmpty() && data.tile(tile) != 0)
                            (ink and 0xFFFFFF) or (0x73 shl 24)
                        else AxBlurColors.surfaceLightTint(context)
                    if (
                        backgroundBlur(id)
                            .draw(
                                canvas,
                                id,
                                box.left.roundToInt(),
                                box.top.roundToInt(),
                                box.right.roundToInt(),
                                box.bottom.roundToInt(),
                                radius,
                                overlay,
                                255,
                            )
                    )
                        return
                    paint.color = (overlay and 0xFFFFFF) or 0xCC000000.toInt()
                }
                if (outlined) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = layer.optDouble("outlineWidth", 1.5).toFloat() * unit / 400f
                    box.inset(paint.strokeWidth / 2f, paint.strokeWidth / 2f)
                }
                canvas.drawRoundRect(box, radius, radius, paint)
            }
            "GAUGE" -> {
                val format = layer.optString("format")
                val value =
                    when (format) {
                        "steps" -> (data.steps ?: 0) / 10000f
                        "bluetooth" ->
                            data.bluetooth?.takeIf { it.connected }?.battery?.div(100f) ?: 0f
                        "cpu" -> (data.cpu ?: 0) / 100f
                        "ram" -> (data.ram ?: 0) / 100f
                        "temperature" -> (data.temperature ?: 0) / MAX_TEMPERATURE
                        else -> (data.battery ?: 0) / 100f
                    }
                val start = layer.optDouble("start", 135.0).toFloat()
                val sweep = layer.optDouble("sweep", 270.0).toFloat()
                val targetProgress = value.coerceIn(0f, 1f)
                val progress =
                    if (format == "cpu" || format == "ram" || format == "temperature")
                        animateGauge(id, targetProgress)
                    else targetProgress
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                val bar = layer.optDouble("aspect", 1.0) > 4
                paint.strokeWidth =
                    if (bar) box.height()
                    else box.width() * layer.optDouble("strokeWidth", 0.1).toFloat()
                if (appearance.dozing) paint.strokeWidth *= 0.5f
                box.inset(paint.strokeWidth / 2f, paint.strokeWidth / 2f)
                paint.color = (ink and 0xFFFFFF) or ((Color.alpha(ink) * 0.28f).toInt() shl 24)
                if (bar) canvas.drawLine(box.left, box.centerY(), box.right, box.centerY(), paint)
                else canvas.drawArc(box, start, sweep, false, paint)
                paint.color = ink
                if (progress > 0f) {
                    if (bar)
                        canvas.drawLine(
                            box.left,
                            box.centerY(),
                            box.left + box.width() * progress,
                            box.centerY(),
                            paint,
                        )
                    else canvas.drawArc(box, start, sweep * progress, false, paint)
                }
            }
            "WEATHER_ICON" -> {
                val icon =
                    weatherIcon?.takeUnless { it is ColorDrawable && Color.alpha(it.color) == 0 }
                        ?: if (data.weather?.conditionCode == 32) weatherSampleIcon
                        else weatherUnavailableIcon
                val iconWidth = icon.intrinsicWidth.takeIf { it > 0 } ?: 1
                val iconHeight = icon.intrinsicHeight.takeIf { it > 0 } ?: 1
                val scale = min(box.width() / iconWidth, box.height() / iconHeight)
                val halfWidth = iconWidth * scale / 2f
                val halfHeight = iconHeight * scale / 2f
                icon.setBounds(
                    (box.centerX() - halfWidth).roundToInt(),
                    (box.centerY() - halfHeight).roundToInt(),
                    (box.centerX() + halfWidth).roundToInt(),
                    (box.centerY() + halfHeight).roundToInt(),
                )
                icon.colorFilter = if (appearance.dozing) weatherDozeFilter else null
                icon.draw(canvas)
            }
            "BT_DEVICE_ICON",
            "BT_DEVICE_IMAGE" -> {
                val dim = if (data.bluetooth?.connected == true) 1f else 0.55f
                val image = data.bluetooth?.image?.takeIf { type == "BT_DEVICE_IMAGE" }
                if (image != null) {
                    val scale = min(box.width() / image.width, box.height() / image.height)
                    val halfWidth = image.width * scale / 2f
                    val halfHeight = image.height * scale / 2f
                    box.set(
                        box.centerX() - halfWidth,
                        box.centerY() - halfHeight,
                        box.centerX() + halfWidth,
                        box.centerY() + halfHeight,
                    )
                    paint.alpha = (Color.alpha(ink) * dim).roundToInt()
                    paint.colorFilter = if (appearance.dozing) weatherDozeFilter else null
                    canvas.drawBitmap(image, null, box, paint)
                    paint.colorFilter = null
                    return
                }
                val icon = earbudsIcon
                val fill = if (type == "BT_DEVICE_IMAGE") 0.7f else 1f
                val side = min(box.width(), box.height()) * fill / 2f
                icon.setBounds(
                    (box.centerX() - side).roundToInt(),
                    (box.centerY() - side).roundToInt(),
                    (box.centerX() + side).roundToInt(),
                    (box.centerY() + side).roundToInt(),
                )
                icon.setTint(ink or -0x1000000)
                icon.alpha = (Color.alpha(ink) * dim).roundToInt()
                icon.draw(canvas)
            }
            "RINGER_SLIDER" -> {
                ringerBox.set(box)
                if (!ringerAnimInitialized) syncRingerTarget()
                val isDnd = data.tile("DND") != 0
                val pos = currentRingerPosition()
                val h = box.height()
                val w = box.width()
                val count = ringerModes.size
                val step = if (count > 1) (w - h) / (count - 1) else 0f
                val dotRadius = h * 0.0417f
                val thumbPadding = h * 0.1111f
                val thumbRadius = (h - 2f * thumbPadding) / 2f
                val iconSide = h * 0.3333f

                if (!isDnd) {
                    val dotBase = if (appearance.dozing) Color.WHITE else ink
                    paint.style = Paint.Style.FILL
                    for (index in 0 until count) {
                        val distance = abs(pos - index)
                        val dotAlpha = ((distance - 0.35f) / 0.35f).coerceIn(0f, 1f) * 0.4f
                        if (dotAlpha > 0.01f) {
                            paint.color =
                                (dotBase and 0xFFFFFF) or
                                    ((Color.alpha(dotBase) * dotAlpha).roundToInt() shl 24)
                            canvas.drawCircle(
                                box.left + h / 2f + step * index,
                                box.centerY(),
                                dotRadius,
                                paint,
                            )
                        }
                    }
                }

                val thumbCx = if (isDnd) box.centerX() else box.left + h / 2f + step * pos
                val thumbCy = box.centerY()
                if (appearance.dozing) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = h * 0.028f
                    paint.color = Color.WHITE
                    canvas.drawCircle(
                        thumbCx,
                        thumbCy,
                        thumbRadius - paint.strokeWidth / 2f,
                        paint,
                    )
                } else if (!isDnd) {
                    paint.style = Paint.Style.FILL
                    paint.color = color(layer.optString("activeColor", "accent1"))
                    canvas.drawCircle(thumbCx, thumbCy, thumbRadius, paint)
                }

                val currentIndex = pos.roundToInt().coerceIn(0, ringerModes.lastIndex)
                val icon =
                    when {
                        isDnd -> ringerDndIcon
                        ringerModes[currentIndex] == RINGER_SILENT -> ringerSilentIcon
                        ringerModes[currentIndex] == RINGER_VIBRATE -> ringerVibrateIcon
                        else -> ringerNormalIcon
                    }
                val iconTint =
                    if (appearance.dozing) Color.WHITE
                    else color(layer.optString("iconColor", "#1C1C1E"))
                val halfIcon = iconSide / 2f
                icon.setBounds(
                    (thumbCx - halfIcon).roundToInt(),
                    (thumbCy - halfIcon).roundToInt(),
                    (thumbCx + halfIcon).roundToInt(),
                    (thumbCy + halfIcon).roundToInt(),
                )
                icon.setTint(iconTint or -0x1000000)
                icon.alpha = Color.alpha(iconTint)
                icon.draw(canvas)

                if (ringerAnimStartTime != 0L) postInvalidateOnAnimation()
            }
            "DUO_STATUS" -> drawDuoStatus(canvas, layer, box, ink)
            "MEDIA_ART" -> {
                canvas.save()
                path.reset()
                path.addRoundRect(box, radius, radius, Path.Direction.CW)
                canvas.clipPath(path)
                val art = data.art
                if (art != null && !art.isRecycled) {
                    val side = min(art.width, art.height)
                    rect.set(
                        (art.width - side) / 2,
                        (art.height - side) / 2,
                        (art.width + side) / 2,
                        (art.height + side) / 2,
                    )
                    canvas.drawBitmap(art, rect, box, paint)
                } else {
                    paint.color = 0x33FFFFFF
                    canvas.drawRect(box, paint)
                    prepare(mediaPlaceholder, box.height() * 0.45f)
                    paint.color = ink
                    val icon = "\uE405"
                    val metrics = paint.fontMetrics
                    canvas.drawText(
                        icon,
                        box.centerX() - paint.measureText(icon) / 2f,
                        box.centerY() - (metrics.ascent + metrics.descent) / 2f,
                        paint,
                    )
                }
                canvas.restore()
            }
            else -> {
                val size = frame.node.getDouble("size").toFloat() * unit
                prepare(layer, size)
                paint.color = ink
                val baseline = y + frame.cap * unit
                val slide = slide(id, layer, frame.text)
                if (slide == null) {
                    canvas.drawText(frame.text, x, baseline, paint)
                } else {
                    val (old, progress) = slide
                    val shift = size * 0.4f
                    val alpha = Color.alpha(ink)
                    paint.alpha = (alpha * (1f - progress)).roundToInt()
                    canvas.drawText(
                        old,
                        x + offset(align, frame.content * unit, paint.measureText(old)),
                        baseline - shift * progress,
                        paint,
                    )
                    paint.alpha = (alpha * progress).roundToInt()
                    canvas.drawText(frame.text, x, baseline + shift * (1f - progress), paint)
                    postInvalidateOnAnimation()
                }
            }
        }
    }

    private fun effectiveDuoStatus(): InfoDuoStatus =
        data.duo
            ?: InfoDuoStatus(
                batteryLevel = data.battery,
                batteryState =
                    if (data.charging) InfoDuoBatteryState.CHARGING
                    else InfoDuoBatteryState.NORMAL,
                bluetoothEnabled = data.bluetooth?.enabled == true,
                bluetoothConnected = data.bluetooth?.connected == true,
            )

    private fun drawDuoStatus(canvas: Canvas, layer: JSONObject, box: RectF, ink: Int) {
        val duo = effectiveDuoStatus()
        val side = min(box.width(), box.height())
        if (side <= 0f) return
        val u = side / DUO_VIEWPORT
        val ox = box.centerX() - side / 2f
        val oy = box.centerY() - side / 2f
        val baseAlpha = Color.alpha(ink)
        val strokeScale = if (appearance.dozing) 0.55f else 1f
        val unlit = duoAlpha(ink, baseAlpha, DUO_UNLIT_ALPHA)
        val arcColor =
            if (appearance.dozing) ink
            else
                when (duo.batteryState) {
                    InfoDuoBatteryState.NORMAL -> ink
                    InfoDuoBatteryState.CHARGING -> duoAlpha(DUO_COLOR_CHARGING, baseAlpha)
                    InfoDuoBatteryState.POWER_SAVE -> duoAlpha(DUO_COLOR_POWER_SAVE, baseAlpha)
                    InfoDuoBatteryState.LOW -> duoAlpha(DUO_COLOR_LOW, baseAlpha)
                }

        val cx = DUO_CENTER
        val cy = DUO_CENTER
        val ringR = DUO_RING_RADIUS
        duoArcRect.set(
            ox + (cx - ringR) * u,
            oy + (cy - ringR) * u,
            ox + (cx + ringR) * u,
            oy + (cy + ringR) * u,
        )
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = DUO_RING_STROKE * strokeScale * u
        paint.color = unlit
        canvas.drawArc(duoArcRect, DUO_START_ANGLE, DUO_SWEEP_ANGLE, false, paint)
        val level = duo.batteryLevel?.coerceIn(0, 100)
        if (level != null && level > 0) {
            paint.color = arcColor
            canvas.drawArc(
                duoArcRect,
                DUO_START_ANGLE,
                DUO_SWEEP_ANGLE * level / 100f,
                false,
                paint,
            )
        }

        val signalDots = duo.signalDots
        for (index in 0 until DUO_MAX_SIGNAL_DOTS) {
            val dx = ox + DUO_DOT_X[index] * u
            val dy = oy + DUO_DOT_Y[index] * u
            if (signalDots == null) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 0.45f * strokeScale * u
                paint.color = duoAlpha(ink, baseAlpha, 0.55f)
                canvas.drawCircle(dx, dy, (DUO_DOT_RADIUS - 0.2f) * u, paint)
            } else {
                paint.style = Paint.Style.FILL
                paint.color = if (index < signalDots) ink else unlit
                canvas.drawCircle(dx, dy, DUO_DOT_RADIUS * u, paint)
            }
        }

        val showBolt = duo.batteryState == InfoDuoBatteryState.CHARGING
        val showBluetooth = duo.bluetoothEnabled
        val hasBadges = showBolt || showBluetooth

        val connY = if (hasBadges) 9.5f else 11.8f
        val glyphSize = if (hasBadges) 8.8f else 11.0f
        val labelWidth = if (hasBadges) 12.6f else 13.6f
        val labelHeight = if (hasBadges) 5.4f else 6.2f

        when (val conn = duo.connection) {
            is InfoDuoConnection.Wifi -> {
                val litSegments = (conn.level * 3 + 3) / 4
                drawDuoWifiFan(canvas, ox, oy, u, cx, connY, glyphSize, litSegments, ink, unlit, strokeScale)
                if (!conn.isValidated) {
                    val s = glyphSize / DUO_WIFI_WIDTH
                    val ex = ox + (cx + 5f * s) * u
                    paint.style = Paint.Style.STROKE
                    paint.strokeCap = Paint.Cap.ROUND
                    paint.strokeWidth = 1.4f * s * strokeScale * u
                    paint.color = ink
                    canvas.drawLine(
                        ex,
                        oy + (connY + 0.6f * s) * u,
                        ex,
                        oy + (connY + 2.4f * s) * u,
                        paint,
                    )
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(ex, oy + (connY + 4.6f * s) * u, 0.8f * s * u, paint)
                }
            }
            is InfoDuoConnection.Mobile ->
                drawDuoLabel(canvas, layer, conn.label, ox + cx * u, oy + connY * u, labelWidth * u, labelHeight * u, ink)
            InfoDuoConnection.Sos ->
                drawDuoLabel(canvas, layer, DUO_SOS_LABEL, ox + cx * u, oy + connY * u, labelWidth * u, labelHeight * u, ink)
            InfoDuoConnection.Ethernet ->
                drawDuoDrawable(canvas, duoEthernetIcon, ox + cx * u, oy + connY * u, glyphSize * u, ink)
            InfoDuoConnection.Airplane ->
                drawDuoDrawable(canvas, duoAirplaneIcon, ox + cx * u, oy + connY * u, glyphSize * u, ink)
            InfoDuoConnection.Disconnected -> {
                drawDuoWifiFan(canvas, ox, oy, u, cx, connY, glyphSize, 0, ink, unlit, strokeScale)
                val s = glyphSize / DUO_WIFI_WIDTH
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = 1.5f * s * strokeScale * u
                paint.color = ink
                canvas.drawLine(
                    ox + (cx - 4.2f * s) * u,
                    oy + (connY - 4.2f * s) * u,
                    ox + (cx + 4.2f * s) * u,
                    oy + (connY + 4.2f * s) * u,
                    paint,
                )
            }
        }

        if (hasBadges) {
            val badgeY = oy + 16.3f * u
            val boltTint = if (appearance.dozing) ink else duoAlpha(DUO_COLOR_CHARGING, baseAlpha)
            val btTint = if (duo.bluetoothConnected) ink else duoAlpha(ink, baseAlpha, 0.65f)
            when {
                showBolt && showBluetooth -> {
                    drawDuoDrawable(canvas, duoBoltIcon, ox + 8.9f * u, badgeY, 4.4f * u, boltTint)
                    drawDuoBluetoothGlyph(canvas, ox + 14.8f * u, badgeY, 4.4f * u, u, strokeScale, btTint, duo.bluetoothConnected)
                }
                showBolt -> drawDuoDrawable(canvas, duoBoltIcon, ox + cx * u, badgeY, 4.6f * u, boltTint)
                showBluetooth ->
                    drawDuoBluetoothGlyph(canvas, ox + cx * u, badgeY, 4.6f * u, u, strokeScale, btTint, duo.bluetoothConnected)
            }
        }

        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeJoin = Paint.Join.MITER
        paint.style = Paint.Style.FILL
    }

    private fun duoAlpha(rgb: Int, baseAlpha: Int, factor: Float = 1f): Int =
        (rgb and 0xFFFFFF) or ((baseAlpha * factor).roundToInt().coerceIn(0, 255) shl 24)

    private fun drawDuoWifiFan(
        canvas: Canvas,
        ox: Float,
        oy: Float,
        u: Float,
        cx: Float,
        cy: Float,
        width: Float,
        litSegments: Int,
        ink: Int,
        unlit: Int,
        strokeScale: Float,
    ) {
        val s = width / DUO_WIFI_WIDTH
        val originX = ox + cx * u
        val originY = oy + (cy + 3.2f * s) * u

        paint.style = Paint.Style.FILL
        paint.color = if (litSegments >= 1) ink else unlit
        canvas.drawCircle(originX, originY, 1.4f * s * u, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 1.7f * s * strokeScale * u

        val r2 = 3.7f * s * u
        duoArcRect.set(originX - r2, originY - r2, originX + r2, originY + r2)
        paint.color = if (litSegments >= 2) ink else unlit
        canvas.drawArc(duoArcRect, -135f, 90f, false, paint)

        val r3 = 7.0f * s * u
        duoArcRect.set(originX - r3, originY - r3, originX + r3, originY + r3)
        paint.color = if (litSegments >= 3) ink else unlit
        canvas.drawArc(duoArcRect, -135f, 90f, false, paint)
    }

    private fun drawDuoDrawable(
        canvas: Canvas,
        drawable: Drawable,
        cx: Float,
        cy: Float,
        size: Float,
        tint: Int,
    ) {
        val iw = drawable.intrinsicWidth.takeIf { it > 0 } ?: 1
        val ih = drawable.intrinsicHeight.takeIf { it > 0 } ?: 1
        val fit = size / maxOf(iw, ih)
        val halfW = iw * fit / 2f
        val halfH = ih * fit / 2f
        drawable.setBounds(
            (cx - halfW).roundToInt(),
            (cy - halfH).roundToInt(),
            (cx + halfW).roundToInt(),
            (cy + halfH).roundToInt(),
        )
        drawable.setTint(tint or -0x1000000)
        drawable.alpha = Color.alpha(tint)
        drawable.draw(canvas)
    }

    private fun drawDuoLabel(
        canvas: Canvas,
        layer: JSONObject,
        text: String,
        cx: Float,
        cy: Float,
        maxWidth: Float,
        capHeight: Float,
        ink: Int,
    ) {
        if (text.isEmpty()) return
        prepare(layer, capHeight / DUO_CAP_HEIGHT_RATIO)
        paint.color = ink
        paint.getTextBounds(text, 0, text.length, rect)
        val boundsWidth = (rect.right - rect.left).toFloat().coerceAtLeast(1f)
        val scaleX = min(1f, maxWidth / boundsWidth)
        canvas.save()
        if (scaleX < 1f) canvas.scale(scaleX, 1f, cx, cy)
        canvas.drawText(
            text,
            cx - (rect.left + rect.right) / 2f,
            cy - (rect.top + rect.bottom) / 2f,
            paint,
        )
        canvas.restore()
    }

    private fun drawDuoBluetoothGlyph(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        height: Float,
        u: Float,
        strokeScale: Float,
        tint: Int,
        connected: Boolean,
    ) {
        val halfH = height * 0.5f
        val halfW = halfH * 0.56f
        duoPath.reset()
        duoPath.moveTo(cx - halfW, cy - halfH * 0.45f)
        duoPath.lineTo(cx + halfW, cy + halfH * 0.45f)
        duoPath.lineTo(cx, cy + halfH)
        duoPath.lineTo(cx, cy - halfH)
        duoPath.lineTo(cx + halfW, cy - halfH * 0.45f)
        duoPath.lineTo(cx - halfW, cy + halfH * 0.45f)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = 0.72f * strokeScale * u
        paint.color = tint
        canvas.drawPath(duoPath, paint)
        if (connected) {
            paint.style = Paint.Style.FILL
            val dotOffset = halfW + 0.9f * u
            val dotR = 0.42f * u
            canvas.drawCircle(cx - dotOffset, cy, dotR, paint)
            canvas.drawCircle(cx + dotOffset, cy, dotR, paint)
        }
    }

    private fun animateGauge(id: String, target: Float): Float {
        if (appearance.dozing || !isAttachedToWindow) {
            gaugeAnims.remove(id)
            gaugeValues[id] = target
            return target
        }
        val now = SystemClock.uptimeMillis()
        val active = gaugeAnims[id]
        val current =
            if (active != null) {
                val (from, to, start) = active
                val elapsed = ((now - start) / GAUGE_ANIM_MS).coerceIn(0f, 1f)
                val value = from + (to - from) * ringerInterpolator.getInterpolation(elapsed)
                if (elapsed >= 1f) gaugeAnims.remove(id)
                value
            } else {
                gaugeValues[id]
            }
        val previous = gaugeValues.put(id, target)
        if (previous != null && abs(previous - target) > 0.001f) {
            gaugeAnims[id] = Triple(current ?: previous, target, now)
            postInvalidateOnAnimation()
            return current ?: previous
        }
        if (id in gaugeAnims) {
            postInvalidateOnAnimation()
            return current ?: target
        }
        return target
    }

    private fun slide(id: String, layer: JSONObject, text: String): Pair<String, Float>? {
        val previous = shown.put(id, text)
        if (layer.optString("change") != "SLIDE_UP" || appearance.dozing || !isAttachedToWindow) {
            changes.remove(id)
            return null
        }
        val now = SystemClock.uptimeMillis()
        if (previous != null && previous != text) changes[id] = previous to now
        val (old, start) = changes[id] ?: return null
        val elapsed = (now - start) / SLIDE_MS
        if (elapsed >= 1f) {
            changes.remove(id)
            return null
        }
        return old to slideInterpolator.getInterpolation(elapsed.coerceAtLeast(0f))
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isClickable || appearance.dozing) return false
        if (hasRingerSlider) return handleRingerTouch(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                tap =
                    if (actions.size == 1) actions.first()
                    else
                        hits.entries
                            .filter {
                                RectF(it.value)
                                    .apply {
                                        inset(
                                            -8 * resources.displayMetrics.density,
                                            -8 * resources.displayMetrics.density,
                                        )
                                    }
                                    .contains(event.x, event.y)
                            }
                            .minByOrNull {
                                val dx = it.value.centerX() - event.x
                                val dy = it.value.centerY() - event.y
                                dx * dx + dy * dy
                            }
                            ?.key
                if (tap != null) {
                    drawableHotspotChanged(event.x, event.y)
                    press(true)
                }
                return tap != null
            }
            MotionEvent.ACTION_MOVE -> {
                val slop = ViewConfiguration.get(context).scaledTouchSlop
                if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) {
                    tap = null
                    press(false, clicked = false)
                }
            }
            MotionEvent.ACTION_UP -> {
                val slop = ViewConfiguration.get(context).scaledTouchSlop
                if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) tap = null
                val clicked = tap != null
                if (clicked) performClick()
                tap = null
                press(false, clicked = clicked)
            }
            MotionEvent.ACTION_CANCEL -> {
                tap = null
                press(false, clicked = false)
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (!appearance.dozing && onAction != null) {
            if (hasRingerSlider) {
                if (data.tile("DND") != 0) {
                    onAction?.invoke("RINGER_DND")
                } else {
                    val idx = ringerModes.indexOf(data.tile("RINGER")).coerceAtLeast(0)
                    val nextIdx = (idx + 1) % ringerModes.size
                    animateRingerTo(currentRingerPosition(), nextIdx.toFloat())
                    commitRingerMode(ringerModes[nextIdx])
                }
                return true
            }
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            (tap ?: actions.firstOrNull { it == "MEDIA" } ?: actions.firstOrNull())?.let {
                onAction?.invoke(it)
            }
        }
        return true
    }

    private fun ringerTargetPosition(): Float {
        if (data.tile("DND") != 0) return (ringerModes.size - 1) / 2f
        val idx = ringerModes.indexOf(data.tile("RINGER"))
        return if (idx >= 0) idx.toFloat() else 0f
    }

    private fun syncRingerTarget() {
        val target = ringerTargetPosition()
        if (!ringerAnimInitialized || appearance.dozing || !isAttachedToWindow) {
            ringerAnimInitialized = true
            ringerAnimStartPos = target
            ringerAnimTargetPos = target
            ringerAnimStartTime = 0L
            ringerLastMode = data.tile("RINGER")
            return
        }
        if (!ringerDragging && target != ringerAnimTargetPos) {
            animateRingerTo(currentRingerPosition(), target)
        }
        ringerLastMode = data.tile("RINGER")
    }

    private fun animateRingerTo(from: Float, to: Float) {
        ringerAnimInitialized = true
        if (appearance.dozing || !isAttachedToWindow || abs(to - from) < 0.001f) {
            ringerAnimStartPos = to
            ringerAnimTargetPos = to
            ringerAnimStartTime = 0L
            invalidate()
            return
        }
        ringerAnimStartPos = from
        ringerAnimTargetPos = to
        ringerAnimStartTime = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    private fun currentRingerPosition(): Float {
        if (ringerDragging) return ringerDragPos
        if (ringerAnimStartTime == 0L) return ringerAnimTargetPos
        val elapsed = (SystemClock.uptimeMillis() - ringerAnimStartTime) / RINGER_SLIDE_MS
        if (elapsed >= 1f) {
            ringerAnimStartTime = 0L
            ringerAnimStartPos = ringerAnimTargetPos
            return ringerAnimTargetPos
        }
        val fraction = ringerInterpolator.getInterpolation(elapsed.coerceAtLeast(0f))
        return ringerAnimStartPos + (ringerAnimTargetPos - ringerAnimStartPos) * fraction
    }

    private fun ringerPositionForDrag(x: Float): Float {
        val h = ringerBox.height()
        val trackWidth = (ringerBox.width() - h).coerceAtLeast(1f)
        val maxOffset = (ringerModes.size - 1).coerceAtLeast(1).toFloat()
        return (ringerDragStartPos + ((x - ringerDragStartX) / trackWidth) * maxOffset)
            .coerceIn(0f, maxOffset)
    }

    private fun commitRingerMode(mode: Int) {
        val changed = mode != ringerLastMode
        if (changed) {
            ringerLastMode = mode
            removeCallbacks(ringerSecondTick)
            performHapticFeedback(
                HapticFeedbackConstants.CLOCK_TICK,
                HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING,
            )
            if (mode == RINGER_VIBRATE) postDelayed(ringerSecondTick, 80L)
        }
        val action =
            when (mode) {
                RINGER_SILENT -> "RINGER_SILENT"
                RINGER_VIBRATE -> "RINGER_VIBRATE"
                else -> "RINGER_NORMAL"
            }
        onAction?.invoke(action)
    }

    private fun cancelRingerGesture() {
        removeCallbacks(ringerLongPress)
        removeCallbacks(ringerSecondTick)
        ringerDragging = false
        ringerLongPressed = false
        if (ringerAnimInitialized) {
            ringerAnimStartPos = ringerAnimTargetPos
            ringerAnimStartTime = 0L
        }
    }

    private fun handleRingerTouch(event: MotionEvent): Boolean {
        if (ringerBox.isEmpty) return false
        val slop = touchSlop
        val isDnd = data.tile("DND") != 0
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!ringerBox.contains(event.x, event.y)) return false
                downX = event.x
                downY = event.y
                ringerDragging = false
                ringerLongPressed = false
                removeCallbacks(ringerLongPress)
                postDelayed(ringerLongPress, ViewConfiguration.getLongPressTimeout().toLong())
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (ringerLongPressed) return true
                val dx = event.x - downX
                val dy = event.y - downY
                if (!ringerDragging) {
                    if (abs(dx) > slop * 0.5f && abs(dx) >= abs(dy)) {
                        removeCallbacks(ringerLongPress)
                        if (!isDnd) {
                            ringerDragging = true
                            ringerDragStartPos = currentRingerPosition()
                            ringerDragStartX = event.x
                            parent?.requestDisallowInterceptTouchEvent(true)
                            ringerDragPos = ringerPositionForDrag(event.x)
                            invalidate()
                        }
                    } else if (abs(dy) > slop) {
                        removeCallbacks(ringerLongPress)
                        parent?.requestDisallowInterceptTouchEvent(false)
                        return false
                    }
                } else if (!isDnd) {
                    ringerDragPos = ringerPositionForDrag(event.x)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(ringerLongPress)
                parent?.requestDisallowInterceptTouchEvent(false)
                val wasLongPressed = ringerLongPressed
                ringerLongPressed = false
                if (wasLongPressed || isDnd) {
                    ringerDragging = false
                    return true
                }
                if (ringerDragging) {
                    ringerDragging = false
                    val targetIndex = ringerDragPos.roundToInt().coerceIn(0, ringerModes.lastIndex)
                    animateRingerTo(ringerDragPos, targetIndex.toFloat())
                    commitRingerMode(ringerModes[targetIndex])
                    playJelly(InfoWidgetJellyAnimator.Impulse.RINGER_SNAP)
                } else if (abs(event.x - downX) <= slop && abs(event.y - downY) <= slop) {
                    val sectionWidth = ringerBox.width() / ringerModes.size.toFloat()
                    val targetIndex =
                        ((event.x - ringerBox.left) / sectionWidth)
                            .toInt()
                            .coerceIn(0, ringerModes.lastIndex)
                    animateRingerTo(currentRingerPosition(), targetIndex.toFloat())
                    commitRingerMode(ringerModes[targetIndex])
                    playJelly(InfoWidgetJellyAnimator.Impulse.RINGER_SNAP)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(ringerLongPress)
                parent?.requestDisallowInterceptTouchEvent(false)
                ringerLongPressed = false
                if (ringerDragging) {
                    ringerDragging = false
                    animateRingerTo(ringerDragPos, ringerTargetPosition())
                }
                return true
            }
        }
        return true
    }

    private fun press(down: Boolean, clicked: Boolean = false) {
        val wasPressed = isPressed
        isPressed = down
        if (down) {
            jelly.pressDown()
        } else if (wasPressed || clicked) {
            jelly.release(clicked)
        }
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (onAction == null || appearance.dozing || hasRingerSlider) return
        actions.forEachIndexed { index, action ->
            val title =
                when (action) {
                    "MEDIA_PREVIOUS" -> context.getString(R.string.extra_info_previous)
                    "MEDIA_NEXT" -> context.getString(R.string.extra_info_next)
                    "MEDIA" -> context.getString(R.string.extra_info_play_pause)
                    else -> widget.name
                }
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(0x01000000 + index, title))
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (onAction != null && !appearance.dozing) {
            if (hasRingerSlider && action == AccessibilityNodeInfo.ACTION_CLICK) {
                performClick()
                return true
            }
            val target =
                if (action == AccessibilityNodeInfo.ACTION_CLICK)
                    actions.firstOrNull { it == "MEDIA" } ?: actions.firstOrNull()
                else actions.getOrNull(action - 0x01000000)
            if (target != null) {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                onAction?.invoke(target)
                return true
            }
        }
        return super.performAccessibilityAction(action, arguments)
    }

    private companion object {
        const val SLIDE_MS = 420f
        const val RINGER_SLIDE_MS = 250f
        const val GAUGE_ANIM_MS = 300f
        const val MAX_TEMPERATURE = 60f
        const val RINGER_SILENT = 0
        const val RINGER_NORMAL = 1
        const val RINGER_VIBRATE = 2
        const val DUO_VIEWPORT = 24f
        const val DUO_CENTER = DUO_VIEWPORT / 2f
        const val DUO_RING_STROKE = 2.1f
        const val DUO_RING_RADIUS = 10.8f
        const val DUO_START_ANGLE = 140f
        const val DUO_SWEEP_ANGLE = 260f
        const val DUO_MAX_SIGNAL_DOTS = 4
        const val DUO_DOT_RADIUS = 1.15f
        const val DUO_FIRST_DOT_ANGLE = 118.5f
        const val DUO_DOT_ANGLE_STEP = 19f
        const val DUO_UNLIT_ALPHA = 0.28f
        const val DUO_WIFI_WIDTH = 11.6f
        const val DUO_CAP_HEIGHT_RATIO = 0.71f
        const val DUO_SOS_LABEL = "SOS"
        const val DUO_COLOR_CHARGING = 0x18CC47
        const val DUO_COLOR_POWER_SAVE = 0xFFC917
        const val DUO_COLOR_LOW = 0xFF0E01
        val DUO_DOT_X =
            FloatArray(DUO_MAX_SIGNAL_DOTS) { index ->
                val angle =
                    Math.toRadians((DUO_FIRST_DOT_ANGLE - index * DUO_DOT_ANGLE_STEP).toDouble())
                DUO_CENTER + DUO_RING_RADIUS * cos(angle).toFloat()
            }
        val DUO_DOT_Y =
            FloatArray(DUO_MAX_SIGNAL_DOTS) { index ->
                val angle =
                    Math.toRadians((DUO_FIRST_DOT_ANGLE - index * DUO_DOT_ANGLE_STEP).toDouble())
                DUO_CENTER + DUO_RING_RADIUS * sin(angle).toFloat()
            }
    }
}
