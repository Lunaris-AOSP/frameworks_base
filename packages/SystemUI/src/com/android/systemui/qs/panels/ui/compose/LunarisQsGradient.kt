/*
 * Copyright (C) 2024-2026 AxionOS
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

package com.android.systemui.qs.panels.ui.compose

import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Shader
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.systemui.qs.composefragment.mist.LocalBlurEnabled
import com.android.systemui.qs.panels.shared.model.LunarisQsGradientSettings
import com.android.systemui.qs.panels.shared.model.LunarisQsRimSettings
import com.android.systemui.qs.panels.shared.model.LunarisQsTileBackgroundGradientSettings
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal val LocalLunarisQsGradientSettings = staticCompositionLocalOf {
    LunarisQsGradientSettings()
}

internal val LocalLunarisQsGradient = staticCompositionLocalOf<LunarisQsGradient?> { null }

internal val LocalLunarisQsTileBgGradientSettings = staticCompositionLocalOf {
    LunarisQsTileBackgroundGradientSettings()
}

internal val LocalLunarisQsTileBackgroundGradient =
    staticCompositionLocalOf<LunarisQsTileBackgroundGradient?> { null }

@Immutable
internal data class LunarisQsGradient(
    val enabled: Boolean,
    val sliderOnly: Boolean,
    val startColor: Color,
    val endColor: Color,
    val contentColor: Color,
    val rotation: Int,
    val brush: Brush,
) {
    val hasAlpha: Boolean
        get() = startColor.alpha < 1f || endColor.alpha < 1f

    fun tileBrush(): Brush? = brush.takeIf { enabled && !sliderOnly }

    fun sliderBrush(): Brush? = brush.takeIf { enabled }
}

@Immutable
internal data class LunarisQsTileBackgroundGradient(
    val enabled: Boolean,
    val startColor: Color,
    val endColor: Color,
    val contentColor: Color,
    val rotation: Int,
    val brush: ShaderBrush,
    val rim: LunarisQsRimSettings? = null,
) {
    val contentColorArgb: Int
        get() = contentColor.toArgb()

    val hasAlpha = enabled && (startColor.alpha < 1f || endColor.alpha < 1f)

    fun backgroundBrush(): Brush? = brush.takeIf { enabled }

    fun insetTileColor(): Color = contentColor.copy(alpha = INSET_TILE_CHIP_ALPHA)
}

private val TransparentGradientBrush =
    RotatedLinearGradientBrush(Color.Transparent, Color.Transparent, 0)

private val DisabledLunarisQsGradient =
    LunarisQsGradient(
        enabled = false,
        sliderOnly = false,
        startColor = Color.Transparent,
        endColor = Color.Transparent,
        contentColor = Color.White,
        rotation = 0,
        brush = TransparentGradientBrush,
    )

internal val DisabledLunarisQsTileBackgroundGradient =
    LunarisQsTileBackgroundGradient(
        enabled = false,
        startColor = Color.Transparent,
        endColor = Color.Transparent,
        contentColor = Color.White,
        rotation = 0,
        brush = TransparentGradientBrush,
    )

@Composable
internal fun rememberLunarisQsGradient(rotationOffset: Int = 0): LunarisQsGradient {
    val resolved = LocalLunarisQsGradient.current
    if (resolved != null) {
        if (!resolved.enabled || rotationOffset == 0) return resolved
        val rotatedAngle = normalizeRotation(resolved.rotation + rotationOffset)
        return remember(resolved, rotatedAngle) {
            resolved.copy(
                rotation = rotatedAngle,
                brush =
                    RotatedLinearGradientBrush(
                        resolved.startColor,
                        resolved.endColor,
                        rotatedAngle,
                    ),
            )
        }
    }
    return rememberLunarisQsGradient(
        settings = LocalLunarisQsGradientSettings.current,
        rotationOffset = rotationOffset,
    )
}

@Composable
internal fun rememberLunarisQsGradient(
    settings: LunarisQsGradientSettings,
    rotationOffset: Int = 0,
): LunarisQsGradient {
    if (!settings.enabled) return DisabledLunarisQsGradient
    val colorScheme = MaterialTheme.colorScheme
    val primary = colorScheme.primary
    val secondary = colorScheme.secondary
    val surface = colorScheme.surface
    return remember(settings, primary, secondary, surface, rotationOffset) {
        val (startColor, endColor) =
            when {
                settings.colorMode == 1 ->
                    (settings.startColor?.let(::Color) ?: primary) to
                        (settings.endColor?.let(::Color) ?: secondary)
                settings.autoStyle == 1 -> primary to secondary
                else -> lightenAndDarken(primary)
            }
        val contentColor =
            resolveGradientContentColor(
                startColor = startColor,
                endColor = endColor,
                backdrop = surface,
            )
        val angle = normalizeRotation(settings.rotation + rotationOffset)
        LunarisQsGradient(
            enabled = true,
            sliderOnly = settings.sliderOnly,
            startColor = startColor,
            endColor = endColor,
            contentColor = contentColor,
            rotation = angle,
            brush = RotatedLinearGradientBrush(startColor, endColor, angle),
        )
    }
}

@Composable
internal fun rememberLunarisQsTileBackgroundGradient(
    rotationOffset: Int = 0,
): LunarisQsTileBackgroundGradient {
    if (LocalLunarisQsCosTileBackground.current) return DisabledLunarisQsTileBackgroundGradient
    val resolved = LocalLunarisQsTileBackgroundGradient.current
    if (resolved != null) {
        if (!resolved.enabled || rotationOffset == 0) return resolved
        val rotatedAngle = normalizeRotation(resolved.rotation + rotationOffset)
        return remember(resolved, rotatedAngle) {
            resolved.copy(
                rotation = rotatedAngle,
                brush =
                    RotatedLinearGradientBrush(
                        resolved.startColor,
                        resolved.endColor,
                        rotatedAngle,
                    ),
            )
        }
    }
    return rememberLunarisQsTileBackgroundGradient(
        settings = LocalLunarisQsTileBgGradientSettings.current,
        cosTileBackground = false,
        blurEnabled = LocalBlurEnabled.current,
        rotationOffset = rotationOffset,
    )
}

@Composable
internal fun rememberLunarisQsTileBackgroundGradient(
    settings: LunarisQsTileBackgroundGradientSettings,
    cosTileBackground: Boolean = LocalLunarisQsCosTileBackground.current,
    blurEnabled: Boolean = LocalBlurEnabled.current,
    rotationOffset: Int = 0,
): LunarisQsTileBackgroundGradient {
    if (!settings.enabled || cosTileBackground) return DisabledLunarisQsTileBackgroundGradient
    val colorScheme = MaterialTheme.colorScheme
    val androidColorScheme = LocalAndroidColorScheme.current
    val baseBg =
        if (blurEnabled) androidColorScheme.surfaceEffect1 else colorScheme.surfaceBright
    val altBg =
        if (blurEnabled) androidColorScheme.surfaceEffect2 else colorScheme.surfaceContainerHigh
    val primary = colorScheme.primary
    val surface = colorScheme.surface
    val onSurface = colorScheme.onSurface
    return remember(settings, baseBg, altBg, primary, surface, onSurface, rotationOffset) {
        resolveLunarisQsTileBackgroundGradient(
            settings, baseBg, altBg, primary, surface, onSurface, rotationOffset,
        )
    }
}

internal fun resolveLunarisQsTileBackgroundGradient(
    settings: LunarisQsTileBackgroundGradientSettings,
    baseBg: Color,
    altBg: Color,
    primary: Color,
    surface: Color,
    onSurface: Color,
    rotationOffset: Int = 0,
): LunarisQsTileBackgroundGradient {
    val (startColor, endColor) =
        when {
            settings.colorMode == 1 ->
                (settings.startColor?.let(::Color) ?: baseBg) to
                    (settings.endColor?.let(::Color) ?: altBg)
            settings.autoStyle == 1 -> surfaceToAccent(baseBg, primary)
            else -> subtleSurfaceTone(baseBg)
        }
    val contentColor =
        resolveGradientContentColor(
            startColor = startColor,
            endColor = endColor,
            backdrop = surface,
            defaultContentColor = onSurface,
        )
    val angle = normalizeRotation(settings.rotation + rotationOffset)
    return LunarisQsTileBackgroundGradient(
        enabled = true,
        startColor = startColor,
        endColor = endColor,
        contentColor = contentColor,
        rotation = angle,
        brush = RotatedLinearGradientBrush(startColor, endColor, angle),
    )
}

internal fun sanitizeGradientHexInput(input: String): String =
    input
        .removePrefix("#")
        .filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        .take(8)
        .uppercase()

internal fun parseGradientHexColor(hex: String): Int? =
    when (hex.length) {
        6 -> hex.toLongOrNull(16)?.toInt()?.or(0xFF000000.toInt())
        8 -> hex.toLongOrNull(16)?.toInt()
        else -> null
    }

internal fun formatGradientHexColor(argb: Int): String {
    val alpha = (argb ushr 24) and 0xFF
    return if (alpha == 0xFF) {
        (argb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()
    } else {
        (argb.toLong() and 0xFFFFFFFFL).toString(16).padStart(8, '0').uppercase()
    }
}

private class RotatedLinearGradientBrush(
    startColor: Color,
    endColor: Color,
    private val rotation: Int,
) : ShaderBrush() {
    private val dirX: Float
    private val dirY: Float
    private val startArgb = startColor.toArgb()
    private val endArgb = endColor.toArgb()

    private val cacheLock = Any()
    private val cachedWidths = FloatArray(SHADER_CACHE_CAPACITY) { Float.NaN }
    private val cachedHeights = FloatArray(SHADER_CACHE_CAPACITY) { Float.NaN }
    private val cachedShaders = arrayOfNulls<Shader>(SHADER_CACHE_CAPACITY)
    private var nextEvictIndex = 0

    init {
        val angle = Math.toRadians(rotation.toDouble())
        dirX = if (rotation == 90 || rotation == 270) 0f else cos(angle).toFloat()
        dirY = if (rotation == 0 || rotation == 180) 0f else sin(angle).toFloat()
    }

    override fun createShader(size: Size): Shader {
        val width = if (dirX == 0f) 0f else size.width
        val height = if (dirY == 0f) 0f else size.height
        synchronized(cacheLock) {
            for (i in 0 until SHADER_CACHE_CAPACITY) {
                if (cachedWidths[i] == width && cachedHeights[i] == height) {
                    cachedShaders[i]?.let { return it }
                }
            }
        }
        val extent = (abs(width * dirX) + abs(height * dirY)).coerceAtLeast(1f)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val halfExtent = extent * 0.5f
        val shader =
            LinearGradient(
                cx - dirX * halfExtent,
                cy - dirY * halfExtent,
                cx + dirX * halfExtent,
                cy + dirY * halfExtent,
                startArgb,
                endArgb,
                Shader.TileMode.CLAMP,
            )
        synchronized(cacheLock) {
            val slot = nextEvictIndex
            cachedWidths[slot] = width
            cachedHeights[slot] = height
            cachedShaders[slot] = shader
            nextEvictIndex = (slot + 1) % SHADER_CACHE_CAPACITY
        }
        return shader
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RotatedLinearGradientBrush) return false
        return startArgb == other.startArgb &&
            endArgb == other.endArgb &&
            rotation == other.rotation
    }

    override fun hashCode(): Int {
        var result = startArgb
        result = 31 * result + endArgb
        result = 31 * result + rotation
        return result
    }

    private companion object {
        const val SHADER_CACHE_CAPACITY = 24
    }
}

private fun normalizeRotation(angle: Int): Int = ((angle % 360) + 360) % 360

private fun resolveGradientContentColor(
    startColor: Color,
    endColor: Color,
    backdrop: Color,
    defaultContentColor: Color? = null,
): Color {
    val startArgb = startColor.toArgb()
    val endArgb = endColor.toArgb()
    val opaqueBackdrop = backdrop.copy(alpha = 1f).toArgb()
    var minBlackContrast = Double.POSITIVE_INFINITY
    var minWhiteContrast = Double.POSITIVE_INFINITY
    for (i in 0..4) {
        val blended = ColorUtils.blendARGB(startArgb, endArgb, i / 4f)
        val composited =
            if (AndroidColor.alpha(blended) < 255) {
                ColorUtils.compositeColors(blended, opaqueBackdrop)
            } else {
                blended
            }
        val blackContrast = ColorUtils.calculateContrast(AndroidColor.BLACK, composited)
        if (blackContrast < minBlackContrast) minBlackContrast = blackContrast
        val whiteContrast = ColorUtils.calculateContrast(AndroidColor.WHITE, composited)
        if (whiteContrast < minWhiteContrast) minWhiteContrast = whiteContrast
    }
    if (defaultContentColor != null) {
        val defaultIsDark = defaultContentColor.luminance() < 0.5f
        val preferredContrast = if (defaultIsDark) minBlackContrast else minWhiteContrast
        val alternateContrast = if (defaultIsDark) minWhiteContrast else minBlackContrast
        if (preferredContrast >= WCAG_AA_CONTRAST || preferredContrast >= alternateContrast) {
            return defaultContentColor
        }
    }
    return if (minWhiteContrast >= minBlackContrast) Color.White else Color.Black
}

private fun lightenAndDarken(color: Color): Pair<Color, Color> {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color.toArgb(), hsl)
    val baseL = hsl[2]
    hsl[2] = (baseL + 0.18f).coerceIn(0f, 1f)
    val light = Color(ColorUtils.HSLToColor(hsl)).copy(alpha = color.alpha)
    hsl[2] = (baseL - 0.18f).coerceIn(0f, 1f)
    val dark = Color(ColorUtils.HSLToColor(hsl)).copy(alpha = color.alpha)
    return light to dark
}

private fun subtleSurfaceTone(color: Color): Pair<Color, Color> {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color.toArgb(), hsl)
    val baseL = hsl[2]
    var lightL = (baseL + 0.10f).coerceAtMost(1f)
    var darkL = (baseL - 0.10f).coerceAtLeast(0f)
    if (lightL - darkL < 0.12f) {
        if (baseL >= 0.5f) {
            darkL = (lightL - 0.14f).coerceAtLeast(0f)
        } else {
            lightL = (darkL + 0.14f).coerceAtMost(1f)
        }
    }
    hsl[2] = lightL
    val light = Color(ColorUtils.HSLToColor(hsl)).copy(alpha = color.alpha)
    hsl[2] = darkL
    val dark = Color(ColorUtils.HSLToColor(hsl)).copy(alpha = color.alpha)
    return light to dark
}

private fun surfaceToAccent(surfaceColor: Color, accentColor: Color): Pair<Color, Color> {
    val blendedRgb =
        ColorUtils.blendARGB(
            surfaceColor.copy(alpha = 1f).toArgb(),
            accentColor.copy(alpha = 1f).toArgb(),
            0.28f,
        )
    return surfaceColor to Color(blendedRgb).copy(alpha = surfaceColor.alpha)
}

private const val INSET_TILE_CHIP_ALPHA = 0.12f
private const val WCAG_AA_CONTRAST = 4.5
