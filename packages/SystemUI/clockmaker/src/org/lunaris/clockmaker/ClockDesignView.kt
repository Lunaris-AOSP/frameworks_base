/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lunaris.clockmaker

import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ImageDecoder
import android.graphics.RectF
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateFormat
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.android.axion.quicklook.QuickLookAction
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

object ClockFonts {
    val uri: Uri = Uri.parse("content://org.lunaris.lockstyles.clockfonts/fonts")
    val families = listOf("sans-serif", "sans-serif-condensed", "sans-serif-light", "serif", "monospace")
    fun bundled(context: Context): List<Pair<String, String>> = runCatching {
        bundledResources(context).map { (name, _) ->
            "bundled:$name" to name.replace('_', ' ').replace('-', ' ')
        }.sortedBy { it.second.lowercase(Locale.ROOT) }
    }.getOrDefault(emptyList())

    private fun bundledResources(context: Context): List<Pair<String, Int>> {
        val res = context.resources
        val arrayIds = sequenceOf(
            res.getIdentifier("clock_maker_fonts", "array", context.packageName),
            res.getIdentifier("clock_maker_fonts", "array", "org.lunaris.clockmaker.fonts"),
            org.lunaris.clockmaker.fonts.R.array.clock_maker_fonts,
        ).filter { it != 0 }.distinct()
        for (arrayId in arrayIds) {
            val fonts = runCatching { res.obtainTypedArray(arrayId) }.getOrNull() ?: continue
            return try {
                (0 until fonts.length()).mapNotNull { index ->
                    fonts.getResourceId(index, 0).takeIf { it != 0 }?.let {
                        res.getResourceEntryName(it) to it
                    }
                }
            } finally {
                fonts.recycle()
            }
        }
        return emptyList()
    }

    fun openBundled(context: Context, family: String): java.io.InputStream {
        require(family.startsWith("bundled:"))
        val id = bundledResources(context).first { it.first == family.removePrefix("bundled:") }.second
        return context.resources.openRawResource(id)
    }

    internal val worker = Executors.newSingleThreadExecutor()
    private val cache = ConcurrentHashMap<String, Typeface>()
    private val generation = AtomicInteger()
    fun clear() { generation.incrementAndGet(); cache.clear() }
    fun cached(user: Int, font: String): Typeface? = if (font.startsWith("import:") || font.startsWith("bundled:")) {
        cache["$user/$font"]
    } else Typeface.create(font.takeIf { it in families } ?: "sans-serif", Typeface.NORMAL)

    fun load(context: Context, user: Int, font: String): Typeface {
        cached(user, font)?.let { return it }
        val version = generation.get()
        val face = runCatching {
            if (font.startsWith("bundled:")) {
                val id = bundledResources(context).first { it.first == font.removePrefix("bundled:") }.second
                context.resources.getFont(id)
            } else {
                val id = font.removePrefix("import:")
                require(id.matches(Regex("[a-f0-9-]{36}\\.(ttf|otf)")))
                val target = ContentProvider.maybeAddUserId(Uri.withAppendedPath(uri, id), user)
                context.contentResolver.openFileDescriptor(target, "r")!!.use {
                    Typeface.Builder(it.fileDescriptor).build()
                }
            }
        }.getOrDefault(Typeface.DEFAULT)
        if (cache.size >= 128) cache.clear()
        if (generation.get() == version) cache["$user/$font"] = face
        return face
    }
}

class ClockDesignView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    ViewGroup(context, attrs) {
    var design = ClockDesign()
        private set
    var appearance = ClockDesignAppearance()
        private set
    private var aodProgress = 0f
    private var layoutTarget: ClockDesign? = null
    private var layoutFraction = 0f
    private var layoutTargetColor: Int? = null
    private var fastLayoutMorph = false
    private var fastAodMorph = false
    var retainAnimationBounds = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }
    private val renderProgress: Float
        get() = if (appearance.aodAnimation) aodProgress else if (appearance.dozing) 1f else 0f
    private val inFastAodMotion: Boolean
        get() = fastAodMorph && layoutTarget == null && renderProgress > 0f && renderProgress < 1f
    val layoutHeight: Int
        get() = if (inFastAodMotion && measuredWidth > 0) contentHeight(measuredWidth) else measuredHeight
    var animationsEnabled = true
        set(value) {
            if (field == value) return
            field = value
            updateImages()
            scheduleTick()
        }
    var userId: Int = context.userId
        set(value) {
            if (field == value) return
            field = value
            glass.userId = value
            setWeather(ClockWeather.EMPTY, null)
            lastWeatherRequest = 0L
            if (registered) {
                context.contentResolver.unregisterContentObserver(observer)
                registerObservers()
            }
            applyElements()
            updateQuickLook()
            refreshTime()
        }
    var selectedId: String? = null
        set(value) { field = value; invalidate() }
    var selectionColor: Int = Color.CYAN
    val transformPivotY: Float get() = width / 2f
    var onSelect: ((String) -> Unit)? = null
        set(value) {
            field = value
            val next = canFastAod()
            if (fastAodMorph != next) {
                fastAodMorph = next
                requestLayout()
            }
        }
    var onMove: ((String, Float, Float) -> Unit)? = null
    var onDragFinished: (() -> Unit)? = null
    var onQuickLookClick: ((QuickLookAction) -> Unit)? = null
        set(value) { field = value; refreshTime() }
    private val main = Handler(Looper.getMainLooper())
    private val glass = ClockGlassController(this)
    val hasGlassElements: Boolean
        get() = glass.hasGlassElements
    var glassBlurAmount = 1f
        set(value) {
            if (!value.isFinite()) return
            val amount = value.coerceIn(0f, 1f)
            if (field == amount) return
            field = amount
            glass.blurAmount = minOf(1f - renderProgress, amount)
        }
    var wallpaperFlags: Int
        get() = glass.wallpaperFlags
        set(value) { glass.wallpaperFlags = value }
    private val quickLook = ClockQuickLook(context) { refreshTime() }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pendingFonts = mutableSetOf<String>()
    private var weather = ClockWeather.EMPTY
    private var weatherSpan: ClockWeatherIconSpan? = null
    private var weatherText: CharSequence = ""
    private var weatherTextCondition = false
    private var weatherPending = false
    private var lastWeatherRequest = 0L
    private var touchId: String? = null
    private var grabX = 0f
    private var grabY = 0f
    private var registered = false
    private var aggregatedVisible = false
    private var screenInteractive = context.getSystemService(PowerManager::class.java)?.isInteractive ?: true
    private val tick = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow || !isShown || windowVisibility != VISIBLE ||
                (!screenInteractive && !appearance.dozing)) return
            refreshTime()
            val interval = if (!appearance.dozing && renderProgress == 0f && screenInteractive && animationsEnabled && design.elements.any {
                it.visible && it.needsSecondTicks
            }) 1000L else 60000L
            main.postDelayed(this, interval - System.currentTimeMillis() % interval)
        }
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF || intent.action == Intent.ACTION_SCREEN_ON) {
                screenInteractive = intent.action == Intent.ACTION_SCREEN_ON
                updateImages()
                updateQuickLook()
            }
            refreshTime()
            scheduleTick()
        }
    }
    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            if (uri?.authority?.endsWith("clockfonts") == true) {
                ClockFonts.clear()
                applyElements()
            } else {
                refreshTime()
                queryWeather()
            }
        }
    }

    init {
        clipChildren = false
        clipToPadding = false
        setWillNotDraw(false)
        setDesign(design)
    }

    fun setDesign(value: ClockDesign) {
        layoutTarget = null
        layoutFraction = 0f
        layoutTargetColor = null
        fastLayoutMorph = false
        val rebuild = childCount != value.elements.size ||
            design.elements.map { it.id to it.kind } != value.elements.map { it.id to it.kind }
        design = value
        fastAodMorph = canFastAod()
        if (rebuild) {
            glass.clear()
            removeAllViews()
            value.elements.forEach { element ->
                val child = if (element.kind == ClockElementKind.IMAGE) ClockImageView(context) else
                    (if (element.kind == ClockElementKind.QUICKLOOK) ClockQuickLookView(context) else ClockOutlineTextView(context)).apply {
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    maxLines = 4
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                }
                child.tag = element.id
                addView(child)
            }
        }
        applyElements()
        updateQuickLook()
        refreshTime(forceAlignment = true)
        scheduleTick()
    }

    private fun canFastMorph(target: ClockDesign): Boolean =
        design.elements.none { it.imageFill } &&
            design.elements.zip(target.elements).all { (from, to) ->
                from.letterSpacing == to.letterSpacing
            }

    private fun canFastAod(): Boolean =
        onSelect == null &&
            appearance.aodAnimation &&
            design.elements.isNotEmpty() &&
            design.elements.none {
                it.kind == ClockElementKind.IMAGE ||
                    it.kind == ClockElementKind.QUICKLOOK ||
                    it.imageFill
            } &&
            design.elements.all { it.letterSpacing == it.aodStyle.letterSpacing }

    private fun fastMorphBaseSize(element: ClockElement, index: Int): Float {
        val target = layoutTarget?.elements?.getOrNull(index)
        return when {
            fastLayoutMorph && target != null && renderProgress == 0f ->
                maxOf(element.size, target.size).toFloat()
            fastAodMorph && layoutTarget == null ->
                maxOf(element.size, element.aodStyle.size).toFloat()
            else -> elementFrame(element, index).size
        }
    }

    private fun applyTextGradient(child: TextView, element: ClockElement, progress: Float, y: Int) {
        val inheritGradient = element.color == null && appearance.gradient
        child.paint.shader = if (progress < 1f && !element.glass && (element.gradient || inheritGradient)) {
            val start = ClockElementAnimation.color(
                if (element.gradient) element.gradientStart else appearance.gradientStart, Color.WHITE, progress)
            val end = ClockElementAnimation.color(
                if (element.gradient) element.gradientEnd else appearance.gradientEnd, Color.WHITE, progress)
            val inheritedHeight = if (inFastAodMotion) layoutHeight else height
            val center = if (element.gradient) child.height / 2f
                else inheritedHeight * appearance.gradientAnchor / 100f - y
            val radius = if (element.gradient) child.height / 2f
                else inheritedHeight * appearance.gradientRadius / 200f
            LinearGradient(0f, center - radius, 0f, center + radius.coerceAtLeast(1f), start, end, Shader.TileMode.CLAMP)
        } else null
    }

    private fun applyTextShadow(child: TextView, element: ClockElement, progress: Float, w: Int) {
        val alpha = (Color.alpha(element.shadowColor) * element.shadowOpacity / 100f * (1f - progress)).roundToInt()
        if (element.shadow && alpha > 0) {
            val nextColor = (element.shadowColor and 0xFFFFFF) or (alpha shl 24)
            val nextRadius = (element.shadowSoftness * w / 360f).coerceAtLeast(0.01f)
            val nextDy = w / 180f
            if (child.shadowRadius != nextRadius || child.shadowDy != nextDy || child.shadowColor != nextColor) {
                child.setShadowLayer(nextRadius, 0f, nextDy, nextColor)
            }
        } else if (child.shadowRadius != 0f) {
            child.setShadowLayer(0f, 0f, 0f, 0)
        }
    }

    private fun applyFastChildTransform(
        child: TextView,
        element: ClockElement,
        index: Int,
        frame: ClockElementFrame,
        w: Int,
        progress: Float = 0f,
    ) {
        val nextVisibility = if (frame.visibility > 0f &&
            (element.kind != ClockElementKind.WEATHER || appearance.weather)) View.VISIBLE else View.INVISIBLE
        if (child.visibility != nextVisibility) child.visibility = nextVisibility
        child.alpha = frame.alpha
        child.rotation = frame.rotation
        if (child.currentTextColor != frame.color) child.setTextColor(frame.color)
        val baseSize = fastMorphBaseSize(element, index).coerceAtLeast(1f)
        val sizeScale = frame.size / baseSize
        child.scaleX = frame.stretchX * sizeScale
        child.scaleY = frame.stretchY * sizeScale
        ClockViewTransform.applyElementTilt(child, frame, w)
        val scaledHeight = child.measuredHeight * sizeScale
        val targetX = frame.x * w - child.measuredWidth / 2f + frame.textOffsetX(scaledHeight)
        val targetY = frame.y * w - child.measuredHeight / 2f + frame.textOffsetY(scaledHeight)
        child.translationX = targetX - child.left
        child.translationY = targetY - child.top
        if (!element.glass && (element.gradient || (element.color == null && appearance.gradient))) {
            applyTextGradient(child, element, progress, targetY.roundToInt())
            child.invalidate()
        }
        if (element.shadow || child.shadowRadius != 0f) {
            applyTextShadow(child, element, progress, w)
        }
    }

    private fun applyFastLayoutFrame() {
        val w = width
        if (w <= 0) return
        design.elements.forEachIndexed { index, element ->
            val child = getChildAt(index) as? TextView ?: return@forEachIndexed
            val frame = elementFrame(element, index)
            applyFastChildTransform(child, element, index, frame, w, 0f)
        }
    }

    private fun applyFastAodFrame(progress: Float) {
        val w = width
        if (w <= 0) return
        glass.enabled = progress < 1f
        glass.aodProgress = progress
        glass.blurAmount = minOf(1f - progress, glassBlurAmount)
        updateWeatherIconSaturation()
        design.elements.forEachIndexed { index, element ->
            val child = getChildAt(index) as? TextView ?: return@forEachIndexed
            val frame = elementFrame(element, index)
            applyFastChildTransform(child, element, index, frame, w, progress)
        }
        updateTextEffects()
    }

    fun setLayoutTransition(target: ClockDesign?, fraction: Float, targetColor: Int? = null) {
        if (!fraction.isFinite()) return
        val next = if (target === layoutTarget) target
            else target?.takeIf { ClockDesignTransition.canMorphLayouts(design, it) }
        val progress = ClockElementAnimation.progress(fraction)
        val nextColor = if (next != null) targetColor else null
        if (layoutTarget == next && layoutFraction == progress && layoutTargetColor == nextColor) return
        val previous = layoutTarget
        val previousColor = layoutTargetColor
        val previousFast = fastLayoutMorph
        layoutTarget = next
        layoutFraction = progress
        layoutTargetColor = nextColor
        fastLayoutMorph = next != null && next != design && canFastMorph(next)
        if (next == null && previous == null) return
        val sameColor = (nextColor ?: appearance.color) == appearance.color &&
            (previousColor ?: appearance.color) == appearance.color
        if (next != null && next == design && (previous == null || previous == design) && sameColor) return
        if (fastLayoutMorph && previousFast && previous === next && renderProgress == 0f && width > 0 && !isLayoutRequested) {
            applyFastLayoutFrame()
            return
        }
        applyElements(updateFonts = false)
        if (design.elements.any { it.kind == ClockElementKind.QUICKLOOK }) updateQuickLook()
    }

    private fun elementFrame(element: ClockElement, index: Int): ClockElementFrame {
        val target = layoutTarget?.elements?.getOrNull(index)
        return if (target != null && renderProgress == 0f)
            ClockElementAnimation.layoutFrame(element, target, layoutFraction,
                appearance.color, layoutTargetColor ?: appearance.color)
        else ClockElementAnimation.frame(element, renderProgress, appearance.color)
    }

    fun setAppearance(value: ClockDesignAppearance) {
        if (appearance == value) return
        val alignmentChanged = appearance.digitAlignment != value.digitAlignment
        if (alignmentChanged) glass.clear()
        appearance = value
        fastAodMorph = canFastAod()
        if (fastLayoutMorph) {
            val target = layoutTarget
            fastLayoutMorph = target != null && target != design && canFastMorph(target)
        }
        applyElements()
        updateQuickLook()
        refreshTime(forceAlignment = alignmentChanged)
        scheduleTick()
    }

    fun setAodProgress(value: Float) {
        if (!value.isFinite()) return
        val progress = value.coerceIn(0f, 1f)
        if (aodProgress == progress) return
        val previousRender = renderProgress
        aodProgress = progress
        val nextRender = renderProgress
        val canUseFastAod = fastAodMorph && layoutTarget == null && width > 0 && !isLayoutRequested
        if (canUseFastAod) {
            applyFastAodFrame(nextRender)
            if (previousRender == 0f || previousRender == 1f || nextRender == 0f || nextRender == 1f) {
                requestLayout()
            }
        } else {
            applyElements(updateFonts = false)
            updateQuickLook()
        }
        if (previousRender > 0f && nextRender == 0f) {
            refreshTime()
            scheduleTick()
        }
    }

    private fun updateTextEffects() {
        design.elements.forEachIndexed { index, element ->
            val view = getChildAt(index) as? ClockOutlineTextView ?: return@forEachIndexed
            val progress = when {
                !element.aodStyle.animateOutline -> if (appearance.dozing) 1f else 0f
                else -> renderProgress
            }
            view.setTextEffects(element, width / 360f, renderProgress, progress)
        }
    }

    fun setGlassPreview(background: ClockGlass?, coordinateRoot: View) {
        if (previewWallpaper !== background) {
            previewWallpaper = background
            requestLayout()
        }
        glass.setPreview(background, coordinateRoot)
    }

    private fun scheduleTick() {
        main.removeCallbacks(tick)
        if (isAttachedToWindow && isShown && windowVisibility == VISIBLE &&
            (screenInteractive || appearance.dozing)) main.post(tick)
    }

    private fun updateQuickLook() {
        quickLook.update(isAttachedToWindow && aggregatedVisible && isShown && windowVisibility == VISIBLE &&
            (screenInteractive || appearance.dozing || renderProgress > 0f) && design.elements.any {
                it.kind == ClockElementKind.QUICKLOOK &&
                    ClockElementAnimation.frame(it, renderProgress).alpha > 0f
            }, userId)
    }

    private fun updateImages() {
        design.elements.forEachIndexed { index, element ->
            (getChildAt(index) as? ClockImageView)?.bind(element, userId,
                animationsEnabled && screenInteractive && !appearance.dozing && renderProgress == 0f,
                renderProgress)
        }
    }

    private fun applyElements(updateFonts: Boolean = true) {
        val progress = renderProgress
        glass.enabled = progress < 1f
        glass.aodProgress = progress
        glass.blurAmount = minOf(1f - progress, glassBlurAmount)
        updateWeatherIconSaturation()
        design.elements.forEachIndexed { index, element ->
            val view = getChildAt(index)
            val frame = elementFrame(element, index)
            val nextVisibility = if (frame.visibility > 0f &&
                (element.kind != ClockElementKind.WEATHER || appearance.weather)) View.VISIBLE else View.INVISIBLE
            if (view.visibility != nextVisibility) view.visibility = nextVisibility
            view.alpha = frame.alpha
            view.rotation = frame.rotation
            if (view is ClockImageView) {
                view.bind(element, userId, animationsEnabled && screenInteractive &&
                    !appearance.dozing && progress == 0f, progress)
                return@forEachIndexed
            }
            view as TextView
            view.scaleX = frame.stretchX
            view.scaleY = frame.stretchY
            view.letterSpacing = frame.letterSpacing
            if (view.currentTextColor != frame.color) view.setTextColor(frame.color)
            (view as? ClockQuickLookView)?.setAodProgress(progress)
            if (!updateFonts) return@forEachIndexed
            val face = ClockFonts.cached(userId, element.font)
            view.typeface = Typeface.create(face ?: Typeface.DEFAULT, element.weight, element.italic)
            val fontKey = "$userId/${element.font}"
            if (face == null && pendingFonts.add(fontKey)) {
                val fontUser = userId
                ClockFonts.worker.execute {
                    ClockFonts.load(context, fontUser, element.font)
                    main.post {
                        pendingFonts.remove(fontKey)
                        if (fontUser == userId) applyElements()
                    }
                }
            }
        }
        updateTextEffects()
        requestLayout()
        invalidate()
    }

    fun refreshTime() = refreshTime(forceAlignment = false)

    private fun refreshTime(forceAlignment: Boolean) {
        val now = Date()
        val locale = resources.configuration.locales[0]
        design.elements.forEachIndexed { index, element ->
            val view = getChildAt(index) as? TextView ?: return@forEachIndexed
            if (view is ClockQuickLookView) {
                val pattern = element.format.ifEmpty { DateFormat.getBestDateTimePattern(locale, "EEEMMMd") }
                val date = runCatching { SimpleDateFormat(pattern, locale).format(now) }.getOrDefault("")
                val allowSensitive = Settings.Secure.getIntForUser(context.contentResolver,
                    Settings.Secure.LOCK_SCREEN_ALLOW_PRIVATE_NOTIFICATIONS, 0, userId) != 0 &&
                    Settings.Secure.getIntForUser(context.contentResolver,
                        Settings.Secure.LOCK_SCREEN_SHOW_NOTIFICATIONS, 1, userId) != 0
                val dozing = appearance.dozing || renderProgress > 0f
                view.bind(ClockQuickLookContent.create(quickLook.targets, date,
                    element.quickLookDateFallback, appearance.weather, allowSensitive), dozing,
                    onQuickLookClick.takeIf { !dozing && onSelect == null })
                return@forEachIndexed
            }
            val text = when (element.kind) {
                ClockElementKind.IMAGE, ClockElementKind.QUICKLOOK -> ""
                ClockElementKind.TEXT -> element.text
                ClockElementKind.WEATHER -> weatherText()
                ClockElementKind.TIME -> ClockTime.format(element.timePart, element.hourFormat,
                    element.format, now, locale, DateFormat.is24HourFormat(context, userId))
                ClockElementKind.DATE -> {
                    val pattern = element.format.ifEmpty { DateFormat.getBestDateTimePattern(locale, "EEEEMMMMd") }
                    runCatching { SimpleDateFormat(pattern, locale).format(now) }.getOrDefault("")
                }
            }
            if (ClockDigits.sourceText(view.text).toString() != text.toString() ||
                (element.kind == ClockElementKind.WEATHER && view.text != text) ||
                (forceAlignment && element.kind == ClockElementKind.TIME)) {
                view.text = if (element.kind == ClockElementKind.TIME) {
                    ClockDigits.align(text, element.digitAlignmentOverride ?: appearance.digitAlignment,
                        element.timePart)
                } else text
            }
        }
        if (System.currentTimeMillis() - lastWeatherRequest > 15 * 60000L) queryWeather()
    }

    private fun weatherText(): CharSequence {
        if (weatherTextCondition != appearance.weatherCondition) {
            weatherTextCondition = appearance.weatherCondition
            weatherText = weather.text(weatherTextCondition, weatherSpan)
        }
        return weatherText
    }

    private fun setWeather(value: ClockWeather, icon: Drawable?) {
        weather = value
        weatherSpan = icon?.let(::ClockWeatherIconSpan)
        weatherText = value.text(appearance.weatherCondition, weatherSpan)
        weatherTextCondition = appearance.weatherCondition
        updateWeatherIconSaturation()
    }

    private fun updateWeatherIconSaturation() {
        val span = weatherSpan ?: return
        val saturation = 1f - maxOf(renderProgress, if (appearance.dozing) 1f else 0f)
        if (span.saturation == saturation) return
        span.saturation = saturation
        design.elements.forEachIndexed { index, element ->
            if (element.kind == ClockElementKind.WEATHER) getChildAt(index)?.invalidate()
        }
    }

    private fun queryWeather() {
        if (weatherPending || !appearance.weather || design.elements.none { it.kind == ClockElementKind.WEATHER }) return
        weatherPending = true
        lastWeatherRequest = System.currentTimeMillis()
        val user = userId
        ClockFonts.worker.execute {
            val reading = ClockWeather.query(context, user)
            main.post {
                weatherPending = false
                if (user == userId && weather != reading.weather) {
                    setWeather(reading.weather, reading.icon)
                    refreshTime()
                }
            }
        }
    }

    private fun elementExtent(
        child: View,
        element: ClockElement,
        index: Int,
        frame: ClockElementFrame,
        w: Int,
        retainHidden: Boolean = retainAnimationBounds && frame.visibility > 0f,
    ): Float {
        if (element.kind == ClockElementKind.WEATHER && !appearance.weather) return 0f
        val aod = element.aodStyle
        val target = layoutTarget?.elements?.getOrNull(index)
        val fastSized = (fastLayoutMorph && renderProgress == 0f) || (fastAodMorph && layoutTarget == null)
        val sizeScale = if (fastSized && child is TextView && child.textSize > 0f) {
            (frame.size * w / 360f) / child.textSize
        } else 1f
        val effectiveWidth = child.measuredWidth * sizeScale
        val effectiveHeight = child.measuredHeight * sizeScale
        val stretched = child is TextView && (element.stretchX != 100 || element.stretchY != 100 ||
            aod.stretchX != 100 || aod.stretchY != 100 ||
            target != null && (target.stretchX != 100 || target.stretchY != 100))
        val offset = if (stretched) frame.textOffsetY(effectiveHeight) else 0f
        val tilted = element.tiltX != 0 || element.tiltY != 0 || aod.tiltX != 0 || aod.tiltY != 0 ||
            target != null && (target.tiltX != 0 || target.tiltY != 0)
        val halfHeight = if (tilted) {
            val text = child is TextView
            ClockViewTransform.tiltedHalfHeight(frame, w,
                effectiveWidth * (if (text) frame.stretchX else 1f) / 2f,
                effectiveHeight * (if (text) frame.stretchY else 1f) / 2f)
        } else if (stretched) {
            val radians = Math.toRadians(frame.rotation.toDouble())
            (abs(sin(radians)) * effectiveWidth * frame.stretchX +
                abs(cos(radians)) * effectiveHeight * frame.stretchY).toFloat() / 2f
        } else effectiveHeight / 2f
        val extent = (frame.y * w + offset + halfHeight + w * 0.04f).coerceAtLeast(0f)
        return if (retainHidden) extent else extent * frame.visibility
    }

    private fun aodMotionExtent(child: View, element: ClockElement, index: Int, w: Int): Float {
        if (!element.visible && !element.aodStyle.visible) return 0f
        return AOD_MOTION_SAMPLES.maxOf {
            elementExtent(child, element, index,
                ClockElementAnimation.frame(element, it, appearance.color), w, retainHidden = true)
        }
    }

    fun contentHeight(widthPx: Int = measuredWidth.takeIf { it > 0 } ?: width): Int {
        if (widthPx <= 0) return measuredHeight
        var bottom = 1f
        design.elements.forEachIndexed { index, element ->
            val child = getChildAt(index) ?: return@forEachIndexed
            bottom = maxOf(bottom, elementExtent(child, element, index, elementFrame(element, index), widthPx))
        }
        return ceil(bottom).toInt()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        var bottom = 1f
        design.elements.forEachIndexed { index, element ->
            val child = getChildAt(index)
            val frame = elementFrame(element, index)
            if (child is TextView) {
                val baseSize = fastMorphBaseSize(element, index)
                val nextSize = baseSize * w / 360f
                if (child.textSize != nextSize) {
                    child.setTextSize(TypedValue.COMPLEX_UNIT_PX, nextSize)
                }
                child.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            } else {
                child.measure(MeasureSpec.makeMeasureSpec((frame.imageWidth * w / 360f).roundToInt(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec((frame.imageHeight * w / 360f).roundToInt(), MeasureSpec.EXACTLY))
            }
            bottom = maxOf(bottom, elementExtent(child, element, index, frame, w))
            if (inFastAodMotion) bottom = maxOf(bottom, aodMotionExtent(child, element, index, w))
            if (fastLayoutMorph && renderProgress == 0f) {
                val target = layoutTarget?.elements?.getOrNull(index)
                if (target != null) {
                    val targetColor = layoutTargetColor ?: appearance.color
                    bottom = maxOf(
                        bottom,
                        elementExtent(child, element, index,
                            ClockElementAnimation.frame(element, 0f, appearance.color), w),
                        elementExtent(child, element, index,
                            ClockElementAnimation.layoutFrame(element, target, 0.5f, appearance.color, targetColor), w),
                        elementExtent(child, element, index,
                            ClockElementAnimation.frame(target, 0f, targetColor), w),
                    )
                }
            }
        }
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            MeasureSpec.getSize(heightMeasureSpec)
        } else ceil(bottom).toInt()
        setMeasuredDimension(w, h)
    }

    private var fillKey: Pair<Int, String>? = null
    private var fillBitmap: Bitmap? = null
    private var watchingFillWallpaper = false
    private val wallpaperReady = Runnable { requestLayout() }
    private var previewWallpaper: ClockGlass? = null

    private fun applyImageFill() {
        val members = design.elements.indices.filter {
            design.elements[it].imageFill && getChildAt(it) is ClockOutlineTextView &&
                getChildAt(it).visibility == View.VISIBLE
        }
        val source = members.firstOrNull()?.let { design.elements[it].image }
        val watch = source == "" && previewWallpaper == null && isAttachedToWindow
        if (watch != watchingFillWallpaper) {
            watchingFillWallpaper = watch
            if (watch) ClockGlassWallpaper.listen(context, wallpaperReady)
            else ClockGlassWallpaper.unlisten(wallpaperReady)
        }
        val key = source?.takeIf { it.isNotEmpty() }?.let { userId to it }
        if (key != fillKey) {
            fillKey = key
            fillBitmap = null
            if (key != null) ClockImages.worker.execute {
                val uri = ContentProvider.maybeAddUserId(Uri.withAppendedPath(ClockImages.uri, key.second), key.first)
                val bitmap = runCatching {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                        ClockImages.configureDecoder(decoder, info)
                    }
                }.getOrNull()
                main.post {
                    if (fillKey == key) {
                        fillBitmap = bitmap
                        requestLayout()
                    }
                }
            }
        }
        if (source == null || renderProgress >= 1f) return
        val bitmap = (if (source.isEmpty()) previewWallpaper?.clear ?:
            ClockGlassWallpaper.get(context, userId, intArrayOf(), wallpaperFlags)?.clear else fillBitmap) ?: return
        val bounds = RectF()
        for (index in members) {
            val child = getChildAt(index)
            val rect = RectF(0f, 0f, child.width.toFloat(), child.height.toFloat())
            child.matrix.mapRect(rect)
            rect.offset(child.left.toFloat(), child.top.toFloat())
            bounds.union(rect)
        }
        if (bounds.isEmpty) return
        val scale = maxOf(bounds.width() / bitmap.width, bounds.height() / bitmap.height) * design.fillZoom / 100f
        val left = bounds.left + (bounds.width() - bitmap.width * scale) * (100 + design.fillX) / 200f
        val top = bounds.top + (bounds.height() - bitmap.height * scale) * (100 + design.fillY) / 200f
        for (index in members) {
            val child = getChildAt(index) as TextView
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate(left - child.left, top - child.top)
            }
            val inverse = Matrix()
            if (!child.matrix.invert(inverse)) continue
            matrix.postConcat(inverse)
            matrix.postTranslate(-child.compoundPaddingLeft.toFloat(), -child.totalPaddingTop.toFloat())
            child.paint.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
                setLocalMatrix(matrix)
            }
            child.invalidate()
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        glass.beginUpdate()
        glass.userId = userId
        val progress = renderProgress
        design.elements.forEachIndexed { index, element ->
            val child = getChildAt(index)
            val frame = elementFrame(element, index)
            val x: Int
            val y: Int
            if (((fastLayoutMorph && progress == 0f) || (fastAodMorph && layoutTarget == null)) && child is TextView) {
                x = (frame.x * width - child.measuredWidth / 2f).roundToInt()
                y = (frame.y * width - child.measuredHeight / 2f).roundToInt()
                child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
                applyFastChildTransform(child, element, index, frame, width, progress)
                if (element.glass) {
                    glass.add(child, element.glassStyle, element.kind == ClockElementKind.DATE)
                }
                return@forEachIndexed
            }
            val targetX = frame.x * width - child.measuredWidth / 2f +
                (if (child is TextView) frame.textOffsetX(child.measuredHeight) else 0f)
            val targetY = frame.y * width - child.measuredHeight / 2f +
                (if (child is TextView) frame.textOffsetY(child.measuredHeight) else 0f)
            x = targetX.roundToInt()
            y = targetY.roundToInt()
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
            child.translationX = targetX - x
            child.translationY = targetY - y
            ClockViewTransform.applyElementTilt(child, frame, width)
            if (child !is TextView) {
                child.setRenderEffect(if (element.shadow && progress < 1f) ClockEffects.shadow(
                    element.shadowColor, (element.shadowOpacity * (1f - progress)).roundToInt(),
                    element.shadowSoftness, width / 360f) else null)
                return@forEachIndexed
            }
            applyTextGradient(child, element, progress, y)
            applyTextShadow(child, element, progress, width)
            if (element.glass) {
                glass.add(child, element.glassStyle, element.kind == ClockElementKind.DATE)
            }
        }
        glass.commit()
        applyImageFill()
        updateTextEffects()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (onSelect == null) return
        val child = (0 until childCount).map { getChildAt(it) }
            .firstOrNull { it.tag == selectedId && it.visibility == View.VISIBLE } ?: return
        selectionPaint.color = selectionColor
        selectionPaint.strokeWidth = maxOf(1f, width / 200f)
        canvas.save()
        canvas.translate(child.left.toFloat(), child.top.toFloat())
        canvas.concat(child.matrix)
        canvas.drawRect(0f, 0f, child.width.toFloat(), child.height.toFloat(), selectionPaint)
        canvas.restore()
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = onSelect != null

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (onSelect == null) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = (childCount - 1 downTo 0).firstOrNull { i ->
                    val child = getChildAt(i)
                    val point = floatArrayOf(event.x - child.left, event.y - child.top)
                    val inverse = Matrix()
                    child.matrix.invert(inverse)
                    inverse.mapPoints(point)
                    child.visibility == View.VISIBLE && point[0] in 0f..child.width.toFloat() &&
                        point[1] in 0f..child.height.toFloat()
                } ?: return false
                touchId = design.elements[hit].id
                selectedId = touchId
                onSelect?.invoke(touchId!!)
                val frame = elementFrame(design.elements[hit], hit)
                grabX = event.x - frame.x * width
                grabY = event.y - frame.y * width
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val element = design.elements.firstOrNull { it.id == touchId } ?: return false
                onMove?.invoke(element.id,
                    ((event.x - grabX) / width).coerceIn(ClockElement.MIN_POSITION, ClockElement.MAX_POSITION),
                    ((event.y - grabY) / width).coerceIn(ClockElement.MIN_POSITION, ClockElement.MAX_POSITION))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touchId = null
                parent?.requestDisallowInterceptTouchEvent(false)
                onDragFinished?.invoke()
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (registered) return
        screenInteractive = context.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        updateImages()
        context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_LOCALE_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }, Context.RECEIVER_NOT_EXPORTED)
        registerObservers()
        registered = true
        updateQuickLook()
        scheduleTick()
        queryWeather()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        aggregatedVisible = isVisible
        updateQuickLook()
        if (isVisible) scheduleTick() else main.removeCallbacks(tick)
    }

    private fun registerObservers() {
        runCatching { context.contentResolver.registerContentObserver(
            ContentProvider.maybeAddUserId(ClockFonts.uri, userId), true, observer) }
        runCatching { context.contentResolver.registerContentObserver(
            ContentProvider.maybeAddUserId(ClockWeather.URI, userId), true, observer) }
        runCatching { context.contentResolver.registerContentObserver(
            ContentProvider.maybeAddUserId(Settings.System.getUriFor(Settings.System.TIME_12_24), userId),
            false, observer) }
        for (key in listOf(Settings.Secure.LOCK_SCREEN_ALLOW_PRIVATE_NOTIFICATIONS,
            Settings.Secure.LOCK_SCREEN_SHOW_NOTIFICATIONS)) {
            context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(key), false, observer, userId)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (watchingFillWallpaper) ClockGlassWallpaper.unlisten(wallpaperReady)
        watchingFillWallpaper = false
        main.removeCallbacks(tick)
        quickLook.update(false, userId)
        if (registered) {
            context.unregisterReceiver(receiver)
            context.contentResolver.unregisterContentObserver(observer)
            registered = false
        }
    }

    private companion object {
        val AOD_MOTION_SAMPLES = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)
    }
}
