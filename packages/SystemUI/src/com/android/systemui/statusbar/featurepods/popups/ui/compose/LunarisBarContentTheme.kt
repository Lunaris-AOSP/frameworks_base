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

package com.android.systemui.statusbar.featurepods.popups.ui.compose

import android.app.WallpaperColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.statusbar.featurepods.info.shared.model.InfoModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipId
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupContentModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.SystemEventKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class ResolvedContentTheme(
    val state: LunarisBarState,
    val colors: LunarisBarColors,
    val colorScheme: ColorScheme,
)

@Composable
internal fun LunarisBarContentTheme(
    model: PopupContentModel,
    chipId: PopupChipId? = null,
    isExpandedCard: Boolean = false,
    content: @Composable () -> Unit,
) {
    val state = LocalLunarisBarState.current
    val inherited = LocalLunarisBarColors.current
    val card = (model as? PopupContentModel.Utility)?.card
    val media = (model as? PopupContentModel.Media)?.model
    val hasMedia = media != null
    val feature = model.lunarisBarFeature(chipId)?.let { "feature_$it" }
    val needsArtworkColor =
        hasMedia &&
            (state.settings.enabled("media_artwork_colors", false) ||
                state.settings.enabled("media_mini_artwork_colors", false))
    val artwork = if (needsArtworkColor) (media?.artworkIcon as? Icon.Loaded)?.drawable else null
    val artworkColor by
        produceState<Color?>(null, artwork) {
            value =
                artwork?.let {
                    withContext(Dispatchers.Default) {
                        runCatching {
                                val copy =
                                    it.constantState?.newDrawable()?.mutate()
                                        ?: return@runCatching null
                                Color(WallpaperColors.fromDrawable(copy).primaryColor.toArgb())
                            }
                            .getOrNull()
                    }
                }
        }
    val baseColorScheme = MaterialTheme.colorScheme
    val dynamicSchemes =
        LocalLunarisBarDynamicSchemes.current
            ?: run {
                val context = LocalContext.current
                val configuration = LocalConfiguration.current
                remember(context, configuration) {
                    LunarisBarDynamicSchemes(
                        light = dynamicLightColorScheme(context),
                        dark = dynamicDarkColorScheme(context),
                    )
                }
            }
    val resolved =
        remember(
            state,
            inherited,
            card,
            hasMedia,
            feature,
            artworkColor,
            baseColorScheme,
            dynamicSchemes,
            isExpandedCard,
        ) {
            val baseSettings = state.settings
            val glass = isExpandedCard && baseSettings.isDepthGlass
            val darkSurface = glass || inherited.dark
            val suffix = if (inherited.dark) "night" else "day"
            val overrides = HashMap<String, Any>()
            if (hasMedia) {
                for (key in
                    listOf("media_palette", "media_mini_left_palette", "media_mini_right_palette")) {
                    overrides[key] =
                        baseSettings.integer(
                            "${key}_$suffix",
                            baseSettings.integer(key, if (key == "media_palette") 4 else 0, 0, 20),
                            0,
                            20,
                        )
                }
                for (key in
                    listOf(
                        "media_background_color",
                        "media_foreground_color",
                        "media_accent_color",
                        "media_mini_left_background",
                        "media_mini_left_foreground",
                        "media_mini_right_background",
                        "media_mini_right_foreground",
                    )) {
                    val fallback =
                        if (key.endsWith("background") || key == "media_background_color")
                            inherited.surface
                        else inherited.content
                    overrides[key] =
                        baseSettings.integer(
                            "${key}_$suffix",
                            baseSettings.integer(
                                key,
                                fallback.toArgb(),
                                Int.MIN_VALUE,
                                Int.MAX_VALUE,
                            ),
                            Int.MIN_VALUE,
                            Int.MAX_VALUE,
                        )
                }
            }
            if (feature != null) {
                var miniShapeValue = baseSettings.integer("mini_shape", 2, 0, 31)
                for (key in
                    listOf(
                        "mini_shape",
                        "right_shape",
                        "card_icon_shape",
                        "card_button_shape",
                        "left_content",
                        "right_content",
                        "left_palette",
                        "right_palette",
                        "progress_palette",
                        "track_palette",
                    )) {
                    val fallback =
                        when (key) {
                            "mini_shape",
                            "right_shape" -> miniShapeValue
                            "card_icon_shape" -> baseSettings.integer(key, 2, 0, 31)
                            "card_button_shape" -> baseSettings.integer(key, 20, 0, 31)
                            "left_palette",
                            "right_palette" -> -1
                            "progress_palette" -> 5
                            "track_palette" -> 2
                            else -> 0
                        }
                    val value =
                        if (key == "left_palette" || key == "right_palette")
                            baseSettings.integer(
                                "${feature}_${key}_$suffix",
                                baseSettings.integer("${feature}_$key", 0, 0, 21),
                                0,
                                21,
                            ) - 1
                        else if (
                            key == "mini_shape" ||
                                key == "right_shape" ||
                                key == "card_icon_shape" ||
                                key == "card_button_shape"
                        )
                            baseSettings.integer("${feature}_$key", 0, 0, 32).let {
                                if (it == 0) fallback else it - 1
                            }
                        else if (key.endsWith("palette"))
                            baseSettings.integer(
                                "${feature}_${key}_$suffix",
                                baseSettings.integer("${feature}_$key", fallback, 0, 20),
                                0,
                                20,
                            )
                        else baseSettings.integer("${feature}_$key", fallback, 0, 31)
                    if (key == "mini_shape") miniShapeValue = value
                    overrides[key] = value
                }
                for (part in listOf("left", "right", "progress", "track")) {
                    for (role in listOf("background", "foreground")) {
                        val key = "${part}_$role"
                        val fallback =
                            if (role == "background") inherited.miniSurface
                            else inherited.miniContent
                        overrides[key] =
                            baseSettings.integer(
                                "${feature}_${key}_$suffix",
                                fallback.toArgb(),
                                Int.MIN_VALUE,
                                Int.MAX_VALUE,
                            )
                    }
                }
                overrides["haptics"] =
                    baseSettings.isHapticsEnabled &&
                        baseSettings.enabled("${feature}_haptics", true)
            }
            if (card != null) {
                val baseIconShape =
                    (overrides["card_icon_shape"] as? Int)
                        ?: baseSettings.integer("card_icon_shape", 2, 0, 31)
                val baseButtonShape =
                    (overrides["card_button_shape"] as? Int)
                        ?: baseSettings.integer("card_button_shape", 20, 0, 31)
                val baseMiniShape =
                    (overrides["mini_shape"] as? Int)
                        ?: baseSettings.integer("mini_shape", 2, 0, 31)
                val baseHaptics =
                    (overrides["haptics"] as? Boolean) ?: baseSettings.isHapticsEnabled
                overrides["card_icon_shape"] = card.integer("icon_shape", baseIconShape, 0, 31)
                overrides["card_button_shape"] =
                    card.integer("toggle_shape", baseButtonShape, 0, 31)
                overrides["mini_shape"] = card.integer("icon_shape", baseMiniShape, 0, 31)
                overrides["haptics"] = baseHaptics && card.enabled("card_haptics", true)
            }
            if (hasMedia) {
                val baseHaptics =
                    (overrides["haptics"] as? Boolean) ?: baseSettings.isHapticsEnabled
                overrides["haptics"] = baseHaptics && baseSettings.enabled("media_haptics", true)
            }
            val settings =
                if (overrides.isEmpty()) baseSettings else baseSettings.withAll(overrides)
            val custom =
                if (card != null) {
                    Color(
                        card.integer(
                            "background_$suffix",
                            card.integer(
                                "background",
                                inherited.surface.toArgb(),
                                Int.MIN_VALUE,
                                Int.MAX_VALUE,
                            ),
                            Int.MIN_VALUE,
                            Int.MAX_VALUE,
                        )
                    ) to
                        Color(
                            card.integer(
                                "foreground_$suffix",
                                card.integer(
                                    "foreground",
                                    inherited.content.toArgb(),
                                    Int.MIN_VALUE,
                                    Int.MAX_VALUE,
                                ),
                                Int.MIN_VALUE,
                                Int.MAX_VALUE,
                            )
                        )
                } else {
                    Color(
                        settings.integer(
                            "media_background_color",
                            inherited.surface.toArgb(),
                            Int.MIN_VALUE,
                            Int.MAX_VALUE,
                        )
                    ) to
                        Color(
                            settings.integer(
                                "media_foreground_color",
                                inherited.content.toArgb(),
                                Int.MIN_VALUE,
                                Int.MAX_VALUE,
                            )
                        )
                }
            val palette =
                when {
                    card?.enabled(
                        "custom_colors_$suffix",
                        card.enabled("custom_colors", false),
                    ) == true -> 6
                    card != null ->
                        card.integer("palette_$suffix", card.integer("palette", 0, 0, 21), 0, 21) -
                            1
                    hasMedia -> settings.integer("media_palette", 4, 0, 20)
                    feature != null ->
                        settings.integer(
                            "${feature}_palette_$suffix",
                            settings.integer("${feature}_palette", 0, 0, 21),
                            0,
                            21,
                        ) - 1
                    else -> -1
                }
            val featureCustom =
                if (feature != null) {
                    Color(
                        settings.integer(
                            "${feature}_background_$suffix",
                            settings.integer(
                                "${feature}_background",
                                inherited.surface.toArgb(),
                                Int.MIN_VALUE,
                                Int.MAX_VALUE,
                            ),
                            Int.MIN_VALUE,
                            Int.MAX_VALUE,
                        )
                    ) to
                        Color(
                            settings.integer(
                                "${feature}_foreground_$suffix",
                                settings.integer(
                                    "${feature}_foreground",
                                    inherited.content.toArgb(),
                                    Int.MIN_VALUE,
                                    Int.MAX_VALUE,
                                ),
                                Int.MIN_VALUE,
                                Int.MAX_VALUE,
                            )
                        )
                } else custom
            val selected =
                lunarisBarPalette(
                    palette.coerceAtLeast(0),
                    baseColorScheme,
                    dynamicSchemes.light,
                    dynamicSchemes.dark,
                    featureCustom,
                )
            val cover =
                artworkColor?.let {
                    val surface =
                        lerp(
                            it,
                            if (inherited.dark) Color.Black else Color.White,
                            if (inherited.dark) 0.68f else 0.82f,
                        )
                    surface to
                        if (surface.luminance() > 0.45f) Color(0xFF191919) else Color(0xFFF5F5F5)
                }
            val expanded =
                if (glass) Color.Black to Color.White
                else if (
                    hasMedia && settings.enabled("media_artwork_colors", false) && cover != null
                )
                    cover
                else if (palette >= 0) selected else inherited.surface to inherited.content
            val mini =
                if (
                    hasMedia &&
                        settings.enabled("media_mini_artwork_colors", false) &&
                        cover != null
                )
                    cover
                else if ((card != null || feature != null) && palette >= 0) selected
                else inherited.miniSurface to inherited.miniContent
            val colors =
                inherited.copy(
                    surface =
                        expanded.first.copy(alpha = if (glass) 1f else inherited.surface.alpha),
                    content = expanded.second,
                    miniSurface = mini.first.copy(alpha = inherited.miniSurface.alpha),
                    miniContent = mini.second,
                    accent =
                        if (
                            cover != null &&
                                hasMedia &&
                                settings.enabled("media_artwork_colors", false)
                        )
                            lerp(
                                artworkColor!!,
                                if (darkSurface) Color.White else Color.Black,
                                0.35f,
                            )
                        else if (hasMedia && settings.integer("media_palette", 4, 0, 20) == 6)
                            Color(
                                settings.integer(
                                    "media_accent_color",
                                    inherited.accent.toArgb(),
                                    Int.MIN_VALUE,
                                    Int.MAX_VALUE,
                                )
                            )
                        else if (
                            palette >= 0 && (!glass || selected.second.luminance() > 0.45f)
                        )
                            selected.second
                        else if (glass) dynamicSchemes.dark.primary
                        else inherited.accent,
                    outline = expanded.second.copy(alpha = if (darkSurface) 0.22f else 0.14f),
                    glass = glass,
                )
            val scheme =
                baseColorScheme.copy(
                    surface = colors.surface,
                    surfaceContainerHigh = colors.surface,
                    onSurface = colors.content,
                    onSurfaceVariant = colors.content.copy(alpha = 0.72f),
                    primary = colors.accent,
                    onPrimary = if (colors.accent.luminance() > 0.45f) Color.Black else Color.White,
                    secondaryContainer = lerp(colors.surface, colors.accent, 0.15f),
                    onSecondaryContainer = colors.content,
                )
            val resolvedState = if (settings === state.settings) state else state.copy(settings = settings)
            ResolvedContentTheme(resolvedState, colors, scheme)
        }
    CompositionLocalProvider(
        LocalLunarisBarState provides resolved.state,
        LocalLunarisBarColors provides resolved.colors,
    ) {
        MaterialTheme(colorScheme = resolved.colorScheme, content = content)
    }
}

internal fun PopupContentModel.lunarisBarFeature(chipId: PopupChipId? = null): String? =
    when (this) {
        is PopupContentModel.SystemEvent ->
            if (kind == SystemEventKind.Dnd) "ringer" else kind.name.lowercase()
        is PopupContentModel.Info ->
            when (model) {
                is InfoModel.Weather -> "weather"
                is InfoModel.WeatherAlert -> "weatheralert"
                is InfoModel.Calendar -> "calendar"
                is InfoModel.Steps -> "steps"
            }
        is PopupContentModel.Alarm -> "alarm"
        is PopupContentModel.Stopwatch -> "stopwatch"
        is PopupContentModel.ScreenRecord -> "screenrecord"
        is PopupContentModel.Flashlight -> "flashlight"
        is PopupContentModel.LiveScore -> "livescore"
        PopupContentModel.None ->
            if (chipId == PopupChipId.ShareScreenPrivacyIndicator) "screenshare" else "privacy"
        else -> null
    }

@Composable
internal fun lunarisBarPartColors(part: String, fallback: Pair<Color, Color>): Pair<Color, Color> {
    val settings = LocalLunarisBarState.current.settings
    return Color(
        settings.integer(
            "${part}_background",
            fallback.first.toArgb(),
            Int.MIN_VALUE,
            Int.MAX_VALUE,
        )
    ) to
        Color(
            settings.integer(
                "${part}_foreground",
                fallback.second.toArgb(),
                Int.MIN_VALUE,
                Int.MAX_VALUE,
            )
        )
}
