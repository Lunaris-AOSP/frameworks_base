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

@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)

package com.android.systemui.qs.panels.ui.edit

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Color as AndroidColor
import android.graphics.Matrix as AndroidMatrix
import android.graphics.Paint as AndroidPaint
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.axion.compose.dialog.AxAlertDialog
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.systemui.qs.composefragment.mist.LocalBlurEnabled
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridLayout
import com.android.systemui.qs.panels.shared.model.AxQsLayout
import com.android.systemui.qs.panels.shared.model.AxQsPanelMode
import com.android.systemui.qs.panels.shared.model.AxQsTileStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsAnimationStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsRimOption as RimOption
import com.android.systemui.qs.panels.shared.model.LunarisQsRimSettings
import com.android.systemui.qs.panels.shared.model.LunarisQsBluetoothTileStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsSliderStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsMediaStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsMediaWideStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsNotificationMediaStyle
import com.android.systemui.qs.panels.shared.model.LunarisQsSpacing
import com.android.systemui.qs.panels.shared.model.LunarisQsStrokeWidths
import com.android.systemui.qs.panels.ui.compose.AxTileDefaults
import com.android.systemui.qs.panels.ui.compose.formatGradientHexColor
import com.android.systemui.qs.panels.ui.compose.parseGradientHexColor
import com.android.systemui.qs.panels.ui.compose.rememberLunarisQsGradient
import com.android.systemui.qs.panels.ui.compose.rememberLunarisQsTileBackgroundGradient
import com.android.systemui.qs.panels.ui.compose.LunarisQsTileBackgroundGradient
import com.android.systemui.qs.panels.ui.compose.lunarisQsRim
import com.android.systemui.qs.panels.ui.compose.surfaceShape
import com.android.systemui.qs.panels.ui.compose.sanitizeGradientHexInput
import com.android.systemui.qs.panels.ui.viewmodel.AxQsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.LocalLunarisFlashlightSliderViewModel
import com.android.systemui.res.R
import kotlin.math.roundToInt

@Composable
fun LunariQsPanelSettings(
    viewModel: AxQsViewModel,
    initialLayout: AxQsLayout,
    onBack: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    isSplitShade: Boolean = false,
) {
    var selectedLayout by rememberSaveable(initialLayout) { mutableStateOf(initialLayout) }
    val separate = viewModel.panelMode == AxQsPanelMode.SEPARATE
    val layout =
        when {
            viewModel.useSharedQsLayout && selectedLayout == AxQsLayout.QQS -> AxQsLayout.QS
            !viewModel.independentLandscapeLayout && selectedLayout == AxQsLayout.SPLIT_SHADE ->
                AxQsLayout.QS
            selectedLayout.isSplitQsExtraPage && (!separate || isSplitShade || !viewModel.splitQsPages) ->
                AxQsLayout.QS
            else -> selectedLayout
        }
    val title = stringResource(R.string.ax_qs_panel_settings)
    val defaults = remember { LunarisQsSpacing() }
    var landscapeSpacingSelected by
        rememberSaveable(viewModel.isLandscape) { mutableStateOf(viewModel.isLandscape) }
    val editLandscapeSpacing = viewModel.independentLandscapeLayout && landscapeSpacingSelected
    val spacing = viewModel.spacing(editLandscapeSpacing)
    val flashlightState by
        LocalLunarisFlashlightSliderViewModel.current.state.collectAsStateWithLifecycle()
    val gradientSettings = viewModel.gradientSettings
    val gradientEnabled = gradientSettings.enabled
    val gradientScope =
        if (gradientSettings.sliderOnly) GRADIENT_SCOPE_SLIDERS_ONLY else GRADIENT_SCOPE_ALL_ACTIVE
    val gradientMode = gradientSettings.colorMode
    val autoGradientStyle = gradientSettings.autoStyle
    val gradientRotation = gradientSettings.rotation
    val gradient = rememberLunarisQsGradient(gradientSettings)
    val gradientPreviewLabel = stringResource(R.string.ax_qs_settings_gradient_preview)
    var showStartColorPicker by rememberSaveable { mutableStateOf(false) }
    var showEndColorPicker by rememberSaveable { mutableStateOf(false) }
    val startColor =
        gradientSettings.startColor?.let(::Color) ?: MaterialTheme.colorScheme.primary
    val endColor =
        gradientSettings.endColor?.let(::Color) ?: MaterialTheme.colorScheme.secondary

    val cosOverridesTileBgGradient = viewModel.cosTileBackground
    val tileBgGradientSettings = viewModel.tileBackgroundGradientSettings
    val tileBgGradientEnabled = tileBgGradientSettings.enabled
    val tileBgGradientControlsEnabled = tileBgGradientEnabled && !cosOverridesTileBgGradient
    val tileBgGradientMode = tileBgGradientSettings.colorMode
    val tileBgAutoGradientStyle = tileBgGradientSettings.autoStyle
    val tileBgGradientRotation = tileBgGradientSettings.rotation
    val tileBgGradient =
        rememberLunarisQsTileBackgroundGradient(
            settings = tileBgGradientSettings,
            cosTileBackground = false,
        )
    val tileBgGradientPreviewLabel =
        stringResource(R.string.ax_qs_settings_tile_bg_gradient_preview)
    var showTileBgStartColorPicker by rememberSaveable { mutableStateOf(false) }
    var showTileBgEndColorPicker by rememberSaveable { mutableStateOf(false) }
    val defaultTileBgStart =
        if (LocalBlurEnabled.current) LocalAndroidColorScheme.current.surfaceEffect1
        else MaterialTheme.colorScheme.surfaceBright
    val defaultTileBgEnd =
        if (LocalBlurEnabled.current) LocalAndroidColorScheme.current.surfaceEffect2
        else MaterialTheme.colorScheme.surfaceContainerHigh
    val tileBgStartColor = tileBgGradientSettings.startColor?.let(::Color) ?: defaultTileBgStart
    val tileBgEndColor = tileBgGradientSettings.endColor?.let(::Color) ?: defaultTileBgEnd

    val controls =
        when (layout) {
            AxQsLayout.QQS -> AxQsGridLayout.PORTRAIT_QQS_CONTROLS
            AxQsLayout.QS -> AxQsGridLayout.PORTRAIT_QS_CONTROLS
            AxQsLayout.QS_NETWORK -> AxQsGridLayout.PORTRAIT_QS_NETWORK_CONTROLS
            AxQsLayout.QS_CUSTOM -> AxQsGridLayout.PORTRAIT_QS_CUSTOM_CONTROLS
            AxQsLayout.SPLIT_SHADE -> AxQsGridLayout.SPLIT_SHADE_CONTROLS
        }
    val tiles =
        when (layout) {
            AxQsLayout.QQS -> AxQsGridLayout.PORTRAIT_QQS_TILES
            AxQsLayout.QS -> AxQsGridLayout.PORTRAIT_QS_TILES
            AxQsLayout.QS_NETWORK -> AxQsGridLayout.PORTRAIT_QS_NETWORK_TILES
            AxQsLayout.QS_CUSTOM -> AxQsGridLayout.PORTRAIT_QS_CUSTOM_TILES
            AxQsLayout.SPLIT_SHADE -> AxQsGridLayout.SPLIT_SHADE_TILES
        }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                .semantics { paneTitle = title },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize().padding(horizontal = 20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = onBack,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.ax_qs_back_to_editor),
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Button(onClick = onDone, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.quick_settings_done))
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item("appearance") {
                    SettingsHeading(stringResource(R.string.ax_qs_settings_appearance))
                }
                item("compact_style") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_compact_style),
                        summary = stringResource(R.string.ax_qs_settings_compact_style_summary),
                        checked = viewModel.useCompactStyle && !isSplitShade,
                        onCheckedChange = viewModel::setCompactStyle,
                        enabled = !separate && !isSplitShade,
                        position = SettingPosition.First,
                    )
                }
                item("weather") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_weather),
                        summary = stringResource(R.string.ax_qs_settings_weather_summary),
                        checked = viewModel.showWeather,
                        onCheckedChange = viewModel::setShowWeather,
                    )
                }
                item("show_carrier_label") {
                    val settings = viewModel.carrierLabelSettings
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_show_carrier_label),
                        checked = settings?.showLabel ?: true,
                        enabled = settings != null,
                        onCheckedChange = { show ->
                            settings?.let { viewModel.setShowCarrierLabel(it.userId, show) }
                        },
                    )
                }
                item("custom_carrier_label") {
                    val settings = viewModel.carrierLabelSettings
                    key(settings?.userId) {
                        CarrierLabelSetting(
                            label = settings?.customLabel.orEmpty(),
                            enabled = settings?.showLabel == true,
                            onSave = { label ->
                                settings?.let { viewModel.setCustomCarrierLabel(it.userId, label) }
                            },
                        )
                    }
                }
                item("data_usage") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_data_usage),
                        summary = stringResource(R.string.ax_qs_settings_data_usage_summary),
                        checked = viewModel.showDataUsage,
                        onCheckedChange = viewModel::setShowDataUsage,
                    )
                }
                item("percentages") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_percentages),
                        summary = stringResource(R.string.ax_qs_settings_percentages_summary),
                        checked = viewModel.showSliderPercentage,
                        onCheckedChange = viewModel::setShowSliderPercentage,
                    )
                }
                item("step_based_volume") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_step_based_volume),
                        summary = stringResource(R.string.ax_qs_settings_step_based_volume_summary),
                        checked = !viewModel.smoothVolumeSlider,
                        onCheckedChange = { stepped -> viewModel.setSmoothVolumeSlider(!stepped) },
                    )
                }
                item("fluid_slider_animation") {
                    SettingsSwitch(
                        title = stringResource(R.string.lunaris_qs_settings_fluid_slider_animation),
                        summary =
                            stringResource(
                                R.string.lunaris_qs_settings_fluid_slider_animation_summary
                            ),
                        checked = viewModel.fluidSliderAnimation,
                        onCheckedChange = viewModel::setFluidSliderAnimation,
                    )
                }
                if (flashlightState.supportsStrength) {
                    item("arc_flashlight") {
                        SettingsSwitch(
                            title = stringResource(R.string.lunaris_qs_settings_arc_flashlight),
                            summary =
                                stringResource(
                                    R.string.lunaris_qs_settings_arc_flashlight_summary
                                ),
                            checked = viewModel.arcFlashlight,
                            onCheckedChange = viewModel::setArcFlashlight,
                        )
                    }
                }
                item("auto_hide_tile_page_indicator") {
                    SettingsSwitch(
                        title =
                            stringResource(R.string.ax_qs_settings_auto_hide_tile_page_indicator),
                        summary =
                            stringResource(
                                R.string.ax_qs_settings_auto_hide_tile_page_indicator_summary
                            ),
                        checked = viewModel.autoHideTilePageIndicator,
                        onCheckedChange = viewModel::setAutoHideTilePageIndicator,
                    )
                }
                item("shape") {
                    SettingsChoice(
                        title = stringResource(R.string.ax_qs_settings_tile_shape),
                        selected = viewModel.tileStyle.settingValue,
                        options =
                            listOf(
                                AxQsTileStyle.PILL.settingValue to
                                    stringResource(R.string.ax_qs_settings_shape_pill),
                                AxQsTileStyle.ROUNDED_SQUARE.settingValue to
                                    stringResource(R.string.ax_qs_settings_shape_rounded),
                                AxQsTileStyle.DYNAMIC.settingValue to
                                    stringResource(R.string.ax_qs_settings_shape_dynamic),
                                AxQsTileStyle.DYNAMIC_INVERTED.settingValue to
                                    stringResource(R.string.ax_qs_settings_shape_dynamic_inverted),
                            ),
                        onSelect = { viewModel.setTileStyle(AxQsTileStyle.fromSetting(it)) },
                    )
                }
                item("bluetooth_tile_style") {
                    SettingsChoice(
                        title = stringResource(R.string.lunaris_qs_settings_bluetooth_tile_style),
                        selected = viewModel.bluetoothTileStyle.settingValue,
                        options =
                            listOf(
                                LunarisQsBluetoothTileStyle.CLASSIC.settingValue to
                                    stringResource(R.string.ax_qs_settings_style_classic),
                                LunarisQsBluetoothTileStyle.CENTERED_ARTWORK.settingValue to
                                    stringResource(R.string.lunaris_qs_settings_style_centered_artwork),
                            ),
                        onSelect = {
                            viewModel.setBluetoothTileStyle(
                                LunarisQsBluetoothTileStyle.fromSetting(it)
                            )
                        },
                    )
                }
                item("media_style") {
                    SettingsChoice(
                        title = stringResource(R.string.ax_qs_settings_media_style),
                        selected = viewModel.mediaStyle.settingValue,
                        options =
                            LunarisQsMediaStyle.entries.map { style ->
                                style.settingValue to
                                    stringResource(
                                        when (style) {
                                            LunarisQsMediaStyle.ARTWORK ->
                                                R.string.ax_qs_settings_style_artwork
                                            LunarisQsMediaStyle.ALBUM_COVER ->
                                                R.string.ax_qs_settings_style_album_cover
                                            LunarisQsMediaStyle.ONE_UI ->
                                                R.string.ax_qs_settings_style_one_ui
                                        }
                                    )
                            },
                        onSelect = {
                            viewModel.setMediaStyle(LunarisQsMediaStyle.fromSetting(it))
                        },
                    )
                }
                item("media_wide_style") {
                    SettingsChoice(
                        title = stringResource(R.string.ax_qs_settings_media_wide_style),
                        selected = viewModel.mediaWideStyle.settingValue,
                        options =
                            LunarisQsMediaWideStyle.entries.map { style ->
                                style.settingValue to
                                    stringResource(
                                        when (style) {
                                            LunarisQsMediaWideStyle.ARTWORK ->
                                                R.string.ax_qs_settings_style_artwork
                                            LunarisQsMediaWideStyle.ALBUM_COVER ->
                                                R.string.ax_qs_settings_style_album_cover
                                            LunarisQsMediaWideStyle.ONE_UI ->
                                                R.string.ax_qs_settings_style_one_ui
                                            LunarisQsMediaWideStyle.COS ->
                                                R.string.ax_qs_settings_style_cos
                                        }
                                    )
                            },
                        onSelect = {
                            viewModel.setMediaWideStyle(LunarisQsMediaWideStyle.fromSetting(it))
                        },
                    )
                }
                item("media_motion_art") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_media_motion_art),
                        summary = stringResource(R.string.ax_qs_settings_media_motion_art_summary),
                        checked = viewModel.mediaMotionArt,
                        onCheckedChange = viewModel::setMediaMotionArt,
                    )
                }
                item("media_tile_status_glow") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_media_tile_status_glow),
                        summary =
                            stringResource(R.string.ax_qs_settings_media_tile_status_glow_summary),
                        checked = viewModel.mediaTileStatusGlow,
                        onCheckedChange = viewModel::setMediaTileStatusGlow,
                    )
                }
                item("notification_media_status_glow") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_notification_media_status_glow),
                        summary =
                            stringResource(
                                R.string.ax_qs_settings_notification_media_status_glow_summary
                            ),
                        checked = viewModel.notificationMediaStatusGlow,
                        onCheckedChange = viewModel::setNotificationMediaStatusGlow,
                        enabled = separate && viewModel.showNotificationMedia,
                    )
                }
                item("dual_target_tile_style") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_dual_target_tile_style),
                        summary =
                            stringResource(R.string.ax_qs_settings_dual_target_tile_style_summary),
                        checked = viewModel.fullColorDualTargetTiles,
                        onCheckedChange = viewModel::setFullColorDualTargetTiles,
                    )
                }
                item("icon_only_active_color") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_icon_only_active_color),
                        summary =
                            stringResource(R.string.ax_qs_settings_icon_only_active_color_summary),
                        checked = viewModel.iconOnlyActiveColor,
                        onCheckedChange = viewModel::setIconOnlyActiveColor,
                    )
                }
                item("tile_stroke_style") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_tile_stroke_style),
                        summary = stringResource(R.string.ax_qs_settings_tile_stroke_style_summary),
                        checked = viewModel.tileStrokeStyle,
                        onCheckedChange = viewModel::setTileStrokeStyle,
                    )
                }
                item("tile_stroke_width") {
                    SettingsSlider(
                        title = stringResource(R.string.ax_qs_settings_tile_stroke_width),
                        summary = stringResource(R.string.ax_qs_settings_tile_stroke_width_summary),
                        value = viewModel.tileStrokeWidth,
                        defaultValue = LunarisQsStrokeWidths.DEFAULT_TILE,
                        range = LunarisQsStrokeWidths.RANGE,
                        onValueChange = viewModel::setTileStrokeWidth,
                        enabled = viewModel.tileStrokeStyle,
                    )
                }
                item("slider_stroke_style") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_slider_stroke_style),
                        summary = stringResource(R.string.ax_qs_settings_slider_stroke_style_summary),
                        checked = viewModel.sliderStrokeStyle,
                        onCheckedChange = viewModel::setSliderStrokeStyle,
                    )
                }
                item("slider_stroke_width") {
                    SettingsSlider(
                        title = stringResource(R.string.ax_qs_settings_slider_stroke_width),
                        summary =
                            stringResource(R.string.ax_qs_settings_slider_stroke_width_summary),
                        value = viewModel.sliderStrokeWidth,
                        defaultValue = LunarisQsStrokeWidths.DEFAULT_SLIDER,
                        range = LunarisQsStrokeWidths.RANGE,
                        onValueChange = viewModel::setSliderStrokeWidth,
                        enabled = viewModel.sliderStrokeStyle,
                    )
                }
                item("cos_tile_background") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_cos_tile_bg),
                        summary = stringResource(R.string.ax_qs_settings_cos_tile_bg_summary),
                        checked = viewModel.cosTileBackground,
                        onCheckedChange = viewModel::setCosTileBackground,
                        position = SettingPosition.Last,
                    )
                }
                item("gradient") {
                    SettingsHeading(stringResource(R.string.ax_qs_settings_gradient))
                }
                item("gradient_enabled") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_gradient_enabled),
                        summary = stringResource(R.string.ax_qs_settings_gradient_enabled_summary),
                        checked = gradientEnabled,
                        onCheckedChange = viewModel::setGradientEnabled,
                        position = SettingPosition.First,
                    )
                }
                item("gradient_scope") {
                    SettingsChoice(
                        title = stringResource(R.string.ax_qs_settings_gradient_scope),
                        selected = gradientScope,
                        options =
                            listOf(
                                GRADIENT_SCOPE_ALL_ACTIVE to
                                    stringResource(R.string.ax_qs_settings_gradient_scope_all),
                                GRADIENT_SCOPE_SLIDERS_ONLY to
                                    stringResource(R.string.ax_qs_settings_gradient_scope_sliders),
                            ),
                        onSelect = {
                            viewModel.setGradientSliderOnly(it == GRADIENT_SCOPE_SLIDERS_ONLY)
                        },
                        enabled = gradientEnabled,
                    )
                }
                item("gradient_mode") {
                    SettingsChoice(
                        title = stringResource(R.string.ax_qs_settings_gradient_mode),
                        selected = gradientMode,
                        options =
                            listOf(
                                GRADIENT_MODE_AUTO to
                                    stringResource(R.string.ax_qs_settings_gradient_mode_auto),
                                GRADIENT_MODE_MANUAL to
                                    stringResource(R.string.ax_qs_settings_gradient_mode_manual),
                            ),
                        onSelect = viewModel::setGradientColorMode,
                        enabled = gradientEnabled,
                    )
                }
                if (gradientEnabled && gradientMode == GRADIENT_MODE_AUTO) {
                    item("gradient_auto_style") {
                        SettingsChoice(
                            title = stringResource(R.string.ax_qs_settings_gradient_auto_style),
                            selected = autoGradientStyle,
                            options =
                                listOf(
                                    GRADIENT_AUTO_STYLE_LIGHT_DEEP_PRIMARY to
                                        stringResource(
                                            R.string
                                                .ax_qs_settings_gradient_auto_style_light_deep_primary
                                        ),
                                    GRADIENT_AUTO_STYLE_PRIMARY_SECONDARY to
                                        stringResource(
                                            R.string
                                                .ax_qs_settings_gradient_auto_style_primary_secondary
                                        ),
                                ),
                            onSelect = viewModel::setGradientAutoStyle,
                            enabled = gradientEnabled,
                        )
                    }
                } else if (gradientEnabled) {
                    item("gradient_start_color") {
                        SettingsColorChoice(
                            title = stringResource(R.string.ax_qs_settings_gradient_start_color),
                            color = startColor,
                            onClick = { showStartColorPicker = true },
                        )
                    }
                    item("gradient_end_color") {
                        SettingsColorChoice(
                            title = stringResource(R.string.ax_qs_settings_gradient_end_color),
                            color = endColor,
                            onClick = { showEndColorPicker = true },
                        )
                    }
                }
                if (gradientEnabled) {
                    item("gradient_preview") {
                        Box(
                            Modifier.fillMaxWidth()
                                .height(64.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .alphaCheckerboard()
                                .background(gradient.brush)
                                .semantics { contentDescription = gradientPreviewLabel },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(gradientPreviewLabel, color = gradient.contentColor)
                        }
                    }
                }
                item("gradient_rotation") {
                    SettingsSlider(
                        title = stringResource(R.string.ax_qs_settings_gradient_rotation),
                        summary = stringResource(R.string.ax_qs_settings_gradient_rotation_summary),
                        value = gradientRotation,
                        defaultValue = 0,
                        range = 0..360,
                        onValueChange = viewModel::setGradientRotation,
                        position = SettingPosition.Last,
                        enabled = gradientEnabled,
                        valueInDegrees = true,
                    )
                }
                item("tile_bg_gradient") {
                    SettingsHeading(stringResource(R.string.ax_qs_settings_tile_bg_gradient))
                }
                item("tile_bg_gradient_enabled") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_tile_bg_gradient_enabled),
                        summary =
                            stringResource(
                                if (cosOverridesTileBgGradient) {
                                    R.string.ax_qs_settings_tile_bg_gradient_cos_override_summary
                                } else {
                                    R.string.ax_qs_settings_tile_bg_gradient_enabled_summary
                                }
                            ),
                        checked = tileBgGradientEnabled,
                        onCheckedChange = viewModel::setTileBackgroundGradientEnabled,
                        enabled = !cosOverridesTileBgGradient,
                        position = SettingPosition.First,
                    )
                }
                item("tile_bg_gradient_notifications") {
                    SettingsSwitch(
                        title =
                            stringResource(R.string.ax_qs_settings_tile_bg_gradient_notifications),
                        summary =
                            stringResource(
                                R.string.ax_qs_settings_tile_bg_gradient_notifications_summary
                            ),
                        checked = tileBgGradientSettings.applyToNotifications,
                        onCheckedChange = viewModel::setTileBackgroundGradientNotifications,
                        enabled = tileBgGradientControlsEnabled,
                    )
                }
                item("tile_bg_gradient_mode") {
                    SettingsChoice(
                        title = stringResource(R.string.ax_qs_settings_gradient_mode),
                        selected = tileBgGradientMode,
                        options =
                            listOf(
                                GRADIENT_MODE_AUTO to
                                    stringResource(R.string.ax_qs_settings_gradient_mode_auto),
                                GRADIENT_MODE_MANUAL to
                                    stringResource(R.string.ax_qs_settings_gradient_mode_manual),
                            ),
                        onSelect = viewModel::setTileBackgroundGradientColorMode,
                        enabled = tileBgGradientControlsEnabled,
                    )
                }
                if (tileBgGradientEnabled && tileBgGradientMode == GRADIENT_MODE_AUTO) {
                    item("tile_bg_gradient_auto_style") {
                        SettingsChoice(
                            title = stringResource(R.string.ax_qs_settings_gradient_auto_style),
                            selected = tileBgAutoGradientStyle,
                            options =
                                listOf(
                                    TILE_BG_GRADIENT_AUTO_STYLE_SURFACE_TONE to
                                        stringResource(
                                            R.string
                                                .ax_qs_settings_tile_bg_gradient_auto_style_surface_tone
                                        ),
                                    TILE_BG_GRADIENT_AUTO_STYLE_SURFACE_ACCENT to
                                        stringResource(
                                            R.string
                                                .ax_qs_settings_tile_bg_gradient_auto_style_surface_accent
                                        ),
                                ),
                            onSelect = viewModel::setTileBackgroundGradientAutoStyle,
                            enabled = tileBgGradientControlsEnabled,
                        )
                    }
                } else if (tileBgGradientEnabled) {
                    item("tile_bg_gradient_start_color") {
                        SettingsColorChoice(
                            title = stringResource(R.string.ax_qs_settings_gradient_start_color),
                            color = tileBgStartColor,
                            onClick = { showTileBgStartColorPicker = true },
                            enabled = tileBgGradientControlsEnabled,
                        )
                    }
                    item("tile_bg_gradient_end_color") {
                        SettingsColorChoice(
                            title = stringResource(R.string.ax_qs_settings_gradient_end_color),
                            color = tileBgEndColor,
                            onClick = { showTileBgEndColorPicker = true },
                            enabled = tileBgGradientControlsEnabled,
                        )
                    }
                }
                if (tileBgGradientEnabled) {
                    item("tile_bg_gradient_preview") {
                        Box(
                            Modifier.fillMaxWidth()
                                .height(64.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .alpha(if (tileBgGradientControlsEnabled) 1f else 0.38f)
                                .alphaCheckerboard()
                                .background(tileBgGradient.brush)
                                .semantics { contentDescription = tileBgGradientPreviewLabel },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(tileBgGradientPreviewLabel, color = tileBgGradient.contentColor)
                        }
                    }
                }
                item("tile_bg_gradient_rotation") {
                    SettingsSlider(
                        title = stringResource(R.string.ax_qs_settings_gradient_rotation),
                        summary = stringResource(R.string.ax_qs_settings_gradient_rotation_summary),
                        value = tileBgGradientRotation,
                        defaultValue = 0,
                        range = 0..360,
                        onValueChange = viewModel::setTileBackgroundGradientRotation,
                        position = SettingPosition.Last,
                        enabled = tileBgGradientControlsEnabled,
                        valueInDegrees = true,
                    )
                }
                tileRimSettings(
                    viewModel.tileRimSettings,
                    viewModel::setTileRimOption,
                    tileBgGradient,
                    available = !cosOverridesTileBgGradient,
                )
                item("behavior") {
                    SettingsHeading(stringResource(R.string.ax_qs_settings_behavior))
                }
                item("qs_animation_style") {
                    SettingsChoice(
                        title = stringResource(R.string.lunaris_qs_animation_style),
                        selected = viewModel.qsAnimationStyle.settingValue,
                        options =
                            listOf(
                                LunarisQsAnimationStyle.DEFAULT.settingValue to
                                    stringResource(R.string.lunaris_qs_animation_default),
                                LunarisQsAnimationStyle.MIUI.settingValue to
                                    stringResource(R.string.lunaris_qs_animation_miui),
                                LunarisQsAnimationStyle.REVEAL.settingValue to
                                    stringResource(R.string.lunaris_qs_animation_reveal),
                            ),
                        onSelect = {
                            viewModel.setQsAnimationStyle(LunarisQsAnimationStyle.fromSetting(it))
                        },
                        position = SettingPosition.First,
                    )
                }
                item("shared_layout") {
                    SettingsSwitch(
                        title = stringResource(R.string.lunaris_qs_shared_layout),
                        summary = stringResource(R.string.lunaris_qs_shared_layout_summary),
                        checked = viewModel.sharedQsLayout,
                        onCheckedChange = viewModel::setSharedQsLayout,
                        enabled = !separate,
                    )
                }
                if (viewModel.useSharedQsLayout) {
                    item("shared_qqs_rows") {
                        SettingsChoice(
                            title = stringResource(R.string.lunaris_qs_shared_qqs_rows),
                            selected = viewModel.sharedQqsRows,
                            options = (2..4).map { it to it.toString() },
                            onSelect = viewModel::setSharedQqsRows,
                        )
                    }
                }
                item("split") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_split),
                        summary = stringResource(R.string.ax_qs_settings_split_summary),
                        checked = separate,
                        onCheckedChange = {
                            viewModel.setPanelMode(
                                if (it) AxQsPanelMode.SEPARATE else AxQsPanelMode.TOGETHER
                            )
                        },
                    )
                }
                if (separate && !isSplitShade) {
                    item("two_row_header") {
                        SettingsSwitch(
                            title = stringResource(R.string.lunaris_qs_two_row_header),
                            summary = stringResource(R.string.lunaris_qs_two_row_header_summary),
                            checked = viewModel.twoRowHeader,
                            onCheckedChange = viewModel::setTwoRowHeader,
                        )
                    }
                    item("split_qs_pages") {
                        SettingsSwitch(
                            title = stringResource(R.string.lunaris_qs_split_pages),
                            summary = stringResource(R.string.lunaris_qs_split_pages_summary),
                            checked = viewModel.splitQsPages,
                            onCheckedChange = viewModel::setSplitQsPages,
                        )
                    }
                    if (viewModel.splitQsPages) {
                        item("split_qs_page_indicator_position") {
                            SettingsChoice(
                                title =
                                    stringResource(
                                        R.string.lunaris_qs_split_page_indicator_position
                                    ),
                                selected = if (viewModel.splitQsPageIndicatorOnLeft) 1 else 0,
                                options =
                                    listOf(
                                        0 to
                                            stringResource(
                                                R.string.lunaris_qs_split_page_indicator_right
                                            ),
                                        1 to
                                            stringResource(
                                                R.string.lunaris_qs_split_page_indicator_left
                                            ),
                                    ),
                                onSelect = { viewModel.setSplitQsPageIndicatorOnLeft(it == 1) },
                            )
                        }
                    }
                }
                item("panel_swipe") {
                    SettingsSwitch(
                        title = stringResource(R.string.lunaris_qs_panel_swipe),
                        summary = stringResource(R.string.lunaris_qs_panel_swipe_summary),
                        checked = viewModel.panelSwipeEnabled,
                        onCheckedChange = viewModel::setPanelSwipeEnabled,
                        enabled = separate,
                    )
                }
                item("notification_media") {
                    SettingsChoice(
                        title = stringResource(R.string.ax_qs_settings_notification_media),
                        selected = viewModel.notificationMediaStyle.settingValue,
                        options =
                            LunarisQsNotificationMediaStyle.entries.map { style ->
                                style.settingValue to
                                    stringResource(
                                        when (style) {
                                            LunarisQsNotificationMediaStyle.NONE ->
                                                R.string.ax_qs_settings_style_none
                                            LunarisQsNotificationMediaStyle.ONE_UI ->
                                                R.string.ax_qs_settings_style_one_ui
                                            LunarisQsNotificationMediaStyle.ALBUM_COVER ->
                                                R.string.ax_qs_settings_style_album_cover
                                            LunarisQsNotificationMediaStyle.ARTWORK ->
                                                R.string.ax_qs_settings_style_artwork
                                            LunarisQsNotificationMediaStyle.COS ->
                                                R.string.ax_qs_settings_style_cos
                                        }
                                    )
                            },
                        onSelect = {
                            viewModel.setNotificationMediaStyle(
                                LunarisQsNotificationMediaStyle.fromSetting(it)
                            )
                        },
                        enabled = separate,
                    )
                }
                item("left") {
                    SettingsSwitch(
                        title = stringResource(R.string.ax_qs_settings_left),
                        summary = stringResource(R.string.ax_qs_settings_left_summary),
                        checked = viewModel.quickPanelOnLeft,
                        onCheckedChange = viewModel::setQuickPanelOnLeft,
                        enabled = separate,
                        position = SettingPosition.Last,
                    )
                }
                item("spacing") {
                    SettingsHeading(stringResource(R.string.ax_qs_settings_spacing))
                    if (viewModel.independentLandscapeLayout) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(false, true).forEach { landscape ->
                                val selected = editLandscapeSpacing == landscape
                                FilterChip(
                                    selected = selected,
                                    onClick = { landscapeSpacingSelected = landscape },
                                    label = {
                                        Text(
                                            stringResource(
                                                if (landscape) R.string.ax_qs_settings_layout_large
                                                else R.string.lunaris_qs_settings_spacing_portrait
                                            )
                                        )
                                    },
                                    leadingIcon =
                                        if (selected) {
                                            { Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }
                                        } else null,
                                )
                            }
                        }
                    }
                }
                item("gap_$editLandscapeSpacing") {
                    SettingsSlider(
                        title = stringResource(R.string.ax_qs_settings_tile_gap),
                        summary = stringResource(R.string.ax_qs_settings_tile_gap_summary),
                        value = spacing.tileGap,
                        defaultValue = defaults.tileGap,
                        range = LunarisQsSpacing.TILE_GAP_RANGE,
                        onValueChange = { viewModel.setTileGap(it, editLandscapeSpacing) },
                        position = SettingPosition.First,
                    )
                }
                item("side_padding_$editLandscapeSpacing") {
                    SettingsSlider(
                        title = stringResource(R.string.ax_qs_settings_side_padding),
                        summary = stringResource(R.string.ax_qs_settings_side_padding_summary),
                        value = spacing.sidePadding,
                        defaultValue = defaults.sidePadding,
                        range = LunarisQsSpacing.SIDE_PADDING_RANGE,
                        onValueChange = { viewModel.setSidePadding(it, editLandscapeSpacing) },
                    )
                }
                item("header_top_offset_$editLandscapeSpacing") {
                    SettingsSlider(
                        title = stringResource(R.string.ax_qs_settings_header_top_padding),
                        summary = stringResource(R.string.ax_qs_settings_header_top_padding_summary),
                        value = spacing.headerTopOffset,
                        defaultValue = defaults.headerTopOffset,
                        range = LunarisQsSpacing.HEADER_TOP_OFFSET_RANGE,
                        onValueChange = { viewModel.setHeaderTopOffset(it, editLandscapeSpacing) },
                    )
                }
                item("top_padding_$editLandscapeSpacing") {
                    SettingsSlider(
                        title = stringResource(R.string.ax_qs_settings_top_padding),
                        summary = stringResource(R.string.ax_qs_settings_top_padding_summary),
                        value = spacing.topPadding,
                        defaultValue = defaults.topPadding,
                        range = LunarisQsSpacing.TOP_PADDING_RANGE,
                        onValueChange = { viewModel.setTopPadding(it, editLandscapeSpacing) },
                        position = SettingPosition.Last,
                    )
                }
                item("layout") {
                    SettingsHeading(stringResource(R.string.ax_qs_settings_layout))
                    SettingsSwitch(
                        title = stringResource(R.string.lunaris_qs_independent_landscape_layout),
                        summary =
                            stringResource(
                                R.string.lunaris_qs_independent_landscape_layout_summary
                            ),
                        checked = viewModel.independentLandscapeLayout,
                        onCheckedChange = viewModel::setIndependentLandscapeLayout,
                        position = SettingPosition.Single,
                    )
                    val layoutOptions =
                        AxQsLayout.entries.filter {
                            (!viewModel.useSharedQsLayout || it != AxQsLayout.QQS) &&
                                (viewModel.independentLandscapeLayout ||
                                    it != AxQsLayout.SPLIT_SHADE) &&
                                (!it.isSplitQsExtraPage || (separate && !isSplitShade && viewModel.splitQsPages))
                        }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        layoutOptions.takeIf { it.size > 1 }.orEmpty().forEach { option ->
                            FilterChip(
                                selected = layout == option,
                                onClick = { selectedLayout = option },
                                label = {
                                    Text(
                                        stringResource(
                                            when (option) {
                                                AxQsLayout.QQS -> R.string.ax_qs_settings_layout_top
                                                AxQsLayout.QS -> R.string.ax_qs_settings_layout_full
                                                AxQsLayout.QS_NETWORK ->
                                                    R.string.ax_qs_settings_layout_network
                                                AxQsLayout.QS_CUSTOM ->
                                                    R.string.ax_qs_settings_layout_custom
                                                AxQsLayout.SPLIT_SHADE ->
                                                    R.string.ax_qs_settings_layout_large
                                            }
                                        )
                                    )
                                },
                                leadingIcon =
                                    if (layout == option) {
                                        { Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }
                                    } else null,
                            )
                        }
                    }
                }
                item("control_columns_$layout") {
                    SettingsChoice(
                        title = stringResource(R.string.ax_qs_settings_control_columns),
                        selected = viewModel.configuredColumns(controls) ?: 0,
                        options =
                            gridOptions(
                                viewModel
                                    .defaultColumns(controls)
                                    .coerceIn(viewModel.columnRange(controls)),
                                viewModel.columnRange(controls),
                            ),
                        onSelect = {
                            if (it == 0) viewModel.resetColumns(controls)
                            else viewModel.setColumns(controls, it)
                        },
                        position = SettingPosition.First,
                    )
                }
                item("tile_columns_$layout") {
                    SettingsChoice(
                        title = stringResource(R.string.ax_qs_settings_tile_columns),
                        selected = viewModel.configuredColumns(tiles) ?: 0,
                        options =
                            gridOptions(
                                viewModel
                                    .defaultColumns(tiles)
                                    .coerceIn(viewModel.columnRange(tiles)),
                                viewModel.columnRange(tiles),
                            ),
                        onSelect = {
                            if (it == 0) viewModel.resetColumns(tiles)
                            else viewModel.setColumns(tiles, it)
                        },
                    )
                }
                item("tile_rows_$layout") {
                    SettingsChoice(
                        title = stringResource(R.string.ax_qs_settings_tile_rows),
                        selected = viewModel.configuredRows(tiles) ?: 0,
                        options =
                            gridOptions(viewModel.defaultRows(tiles), viewModel.rowRange(tiles)!!),
                        onSelect = {
                            if (it == 0) viewModel.resetRows(tiles)
                            else viewModel.setRows(tiles, it)
                        },
                    )
                }
                item("brightness_style_$layout") {
                    SliderStyleSetting(viewModel, layout, AxQsControl.BRIGHTNESS)
                }
                item("volume_style_$layout") {
                    SliderStyleSetting(viewModel, layout, AxQsControl.VOLUME)
                }
                item("flashlight_style_$layout") {
                    SliderStyleSetting(
                        viewModel,
                        layout,
                        AxQsControl.FLASHLIGHT,
                        position =
                            if (tiles.supportsTileLabels) SettingPosition.Middle
                            else SettingPosition.Last,
                    )
                }
                if (tiles.supportsTileLabels) {
                    item("tile_labels_$layout") {
                        SettingsSwitch(
                            title = stringResource(R.string.ax_qs_settings_tile_labels),
                            checked = viewModel.showTileLabels(tiles),
                            onCheckedChange = { viewModel.setTileLabels(tiles, it) },
                            position = SettingPosition.Last,
                        )
                    }
                }
            }
        }
    }

    if (showStartColorPicker) {
        GradientColorPickerDialog(
            title = stringResource(R.string.ax_qs_settings_gradient_start_color),
            initialColor = startColor,
            onDismiss = { showStartColorPicker = false },
            onConfirm = { color ->
                viewModel.setGradientStartColor(color)
                showStartColorPicker = false
            },
        )
    }
    if (showEndColorPicker) {
        GradientColorPickerDialog(
            title = stringResource(R.string.ax_qs_settings_gradient_end_color),
            initialColor = endColor,
            onDismiss = { showEndColorPicker = false },
            onConfirm = { color ->
                viewModel.setGradientEndColor(color)
                showEndColorPicker = false
            },
        )
    }
    if (showTileBgStartColorPicker) {
        GradientColorPickerDialog(
            title = stringResource(R.string.ax_qs_settings_gradient_start_color),
            initialColor = tileBgStartColor,
            onDismiss = { showTileBgStartColorPicker = false },
            onConfirm = { color ->
                viewModel.setTileBackgroundGradientStartColor(color)
                showTileBgStartColorPicker = false
            },
        )
    }
    if (showTileBgEndColorPicker) {
        GradientColorPickerDialog(
            title = stringResource(R.string.ax_qs_settings_gradient_end_color),
            initialColor = tileBgEndColor,
            onDismiss = { showTileBgEndColorPicker = false },
            onConfirm = { color ->
                viewModel.setTileBackgroundGradientEndColor(color)
                showTileBgEndColorPicker = false
            },
        )
    }
}

private fun LazyListScope.tileRimSettings(
    settings: LunarisQsRimSettings,
    onChange: (RimOption, Int) -> Unit,
    gradient: LunarisQsTileBackgroundGradient,
    available: Boolean,
) {
    item("tile_rim") {
        SettingsHeading(stringResource(R.string.ax_qs_settings_rim))
    }
    item(RimOption.ENABLED.key) {
        SettingsSwitch(
            title = stringResource(R.string.ax_qs_settings_rim_enabled),
            summary = if (available) null else
                stringResource(R.string.ax_qs_settings_tile_bg_gradient_cos_override_summary),
            checked = settings.enabled,
            onCheckedChange = { onChange(RimOption.ENABLED, if (it) 1 else 0) },
            enabled = available,
            position = if (settings.enabled && available) SettingPosition.First else SettingPosition.Single,
        )
    }
    if (!settings.enabled || !available) return

    item("tile_rim_preview") {
        val shape = settings.surfaceShape(RoundedCornerShape(20.dp))
        val label = stringResource(R.string.ax_qs_settings_rim_preview)
        Box(
            Modifier.fillMaxWidth()
                .height(64.dp)
                .clip(shape)
                .alphaCheckerboard()
                .then(
                    if (gradient.enabled) Modifier.background(gradient.brush)
                    else Modifier.background(AxTileDefaults.backgroundColor())
                )
                .lunarisQsRim(settings, shape)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Text(label, color = if (gradient.enabled) gradient.contentColor
                else MaterialTheme.colorScheme.onSurface)
        }
    }
    item(RimOption.NOTIFICATIONS.key) {
        SettingsSwitch(
            title = stringResource(R.string.ax_qs_settings_rim_notifications),
            summary = stringResource(R.string.ax_qs_settings_rim_notifications_summary),
            checked = settings[RimOption.NOTIFICATIONS] != 0,
            onCheckedChange = { onChange(RimOption.NOTIFICATIONS, if (it) 1 else 0) },
        )
    }
    rimSlider(settings, RimOption.THICKNESS, R.string.ax_qs_settings_rim_thickness, onChange) {
        stringResource(R.string.ax_qs_settings_rim_fractional_dp, it / 10f)
    }
    rimSlider(settings, RimOption.GLOW_DEPTH, R.string.ax_qs_settings_rim_glow_depth, onChange) {
        stringResource(R.string.ax_qs_settings_rim_fractional_dp, it / 10f)
    }
    for ((option, title) in listOf(
        RimOption.GLOW_OPACITY to R.string.ax_qs_settings_rim_glow_opacity,
        RimOption.TOP_OPACITY to R.string.ax_qs_settings_rim_top_opacity,
        RimOption.BOTTOM_OPACITY to R.string.ax_qs_settings_rim_bottom_opacity,
        RimOption.SIDE_OPACITY to R.string.ax_qs_settings_rim_side_opacity,
        RimOption.CORNER_WIDTH to R.string.ax_qs_settings_rim_corner_width,
        RimOption.CORNER_OPACITY to R.string.ax_qs_settings_rim_corner_opacity,
    )) {
        rimSlider(settings, option, title, onChange) {
            stringResource(R.string.ax_qs_settings_rim_percent, it)
        }
    }
    rimSlider(settings, RimOption.CORNER_TAPER, R.string.ax_qs_settings_rim_corner_taper, onChange) {
        stringResource(R.string.ax_qs_settings_rim_decimal, it / 10f)
    }
    rimSlider(settings, RimOption.INSET, R.string.ax_qs_settings_rim_inset, onChange) {
        stringResource(R.string.ax_qs_settings_rim_fractional_dp, it / 10f)
    }
    rimSlider(settings, RimOption.RADIUS, R.string.ax_qs_settings_rim_radius, onChange) {
        if (it < 0) stringResource(R.string.ax_qs_settings_rim_match_surface)
        else stringResource(R.string.ax_qs_settings_dp, it)
    }
    rimSlider(settings, RimOption.INTENSITY, R.string.ax_qs_settings_rim_intensity, onChange) {
        stringResource(R.string.ax_qs_settings_rim_percent, it)
    }
    rimSlider(settings, RimOption.SPREAD, R.string.ax_qs_settings_rim_spread, onChange) {
        stringResource(R.string.ax_qs_settings_degrees, it)
    }
    if (settings[RimOption.SPREAD] < 360) {
        rimSlider(settings, RimOption.DIRECTION, R.string.ax_qs_settings_rim_direction, onChange) {
            stringResource(R.string.ax_qs_settings_degrees, it)
        }
    }
    val mode = settings[RimOption.COLOR_MODE]
    item(RimOption.COLOR_MODE.key) {
        SettingsChoice(
            title = stringResource(R.string.ax_qs_settings_rim_color_mode),
            selected = mode,
            options = listOf(
                RimOption.SOLID to stringResource(R.string.ax_qs_settings_rim_solid),
                RimOption.LINEAR to stringResource(R.string.ax_qs_settings_rim_linear),
                RimOption.SWEEP to stringResource(R.string.ax_qs_settings_rim_sweep),
            ),
            onSelect = { onChange(RimOption.COLOR_MODE, it) },
        )
    }
    rimColor(
        settings, RimOption.START_COLOR,
        if (mode == RimOption.SOLID) R.string.ax_qs_settings_rim_color
        else R.string.ax_qs_settings_gradient_start_color,
        onChange,
        position = if (mode == RimOption.SOLID) SettingPosition.Last else SettingPosition.Middle,
    )
    if (mode != RimOption.SOLID) {
        rimColor(settings, RimOption.END_COLOR, R.string.ax_qs_settings_gradient_end_color, onChange)
        rimSlider(
            settings, RimOption.GRADIENT_DIRECTION, R.string.ax_qs_settings_gradient_rotation, onChange,
        ) { stringResource(R.string.ax_qs_settings_degrees, it) }
        rimSlider(
            settings, RimOption.GRADIENT_MIDPOINT,
            if (mode == RimOption.SWEEP) R.string.ax_qs_settings_rim_end_position
            else R.string.ax_qs_settings_rim_midpoint,
            onChange,
            position = SettingPosition.Last,
        ) { stringResource(R.string.ax_qs_settings_rim_percent, it) }
    }
}

private fun LazyListScope.rimSlider(
    settings: LunarisQsRimSettings,
    option: RimOption,
    title: Int,
    onChange: (RimOption, Int) -> Unit,
    position: SettingPosition = SettingPosition.Middle,
    formatValue: (@Composable (Int) -> String)? = null,
) {
    item(option.key) {
        SettingsSlider(
            title = stringResource(title),
            summary = null,
            value = settings[option],
            defaultValue = option.default,
            range = option.range,
            onValueChange = { onChange(option, it) },
            position = position,
            formatValue = formatValue,
        )
    }
}

private fun LazyListScope.rimColor(
    settings: LunarisQsRimSettings,
    option: RimOption,
    title: Int,
    onChange: (RimOption, Int) -> Unit,
    position: SettingPosition = SettingPosition.Middle,
) {
    item(option.key) {
        var showPicker by rememberSaveable { mutableStateOf(false) }
        val label = stringResource(title)
        val color = Color(settings[option])
        SettingsColorChoice(label, color, { showPicker = true }, position = position)
        if (showPicker) {
            GradientColorPickerDialog(label, color, { showPicker = false }) {
                onChange(option, it)
                showPicker = false
            }
        }
    }
}

private const val GRADIENT_SCOPE_ALL_ACTIVE = 0
private const val GRADIENT_SCOPE_SLIDERS_ONLY = 1
private const val GRADIENT_MODE_AUTO = 0
private const val GRADIENT_MODE_MANUAL = 1
private const val GRADIENT_AUTO_STYLE_LIGHT_DEEP_PRIMARY = 0
private const val GRADIENT_AUTO_STYLE_PRIMARY_SECONDARY = 1
private const val TILE_BG_GRADIENT_AUTO_STYLE_SURFACE_TONE = 0
private const val TILE_BG_GRADIENT_AUTO_STYLE_SURFACE_ACCENT = 1

@Composable
private fun gridOptions(default: Int, range: IntRange): List<Pair<Int, String>> =
    listOf(0 to stringResource(R.string.ax_qs_settings_automatic, default)) +
        range.map { it to it.toString() }

@Composable
private fun SliderStyleSetting(
    viewModel: AxQsViewModel,
    layout: AxQsLayout,
    control: AxQsControl,
    position: SettingPosition = SettingPosition.Middle,
) {
    SettingsChoice(
        title =
            stringResource(
                when (control) {
                    AxQsControl.BRIGHTNESS -> R.string.ax_qs_settings_brightness_style
                    AxQsControl.VOLUME -> R.string.ax_qs_settings_volume_style
                    else -> R.string.ax_qs_settings_flashlight_style
                }
            ),
        selected = viewModel.sliderStyle(layout, control).settingValue,
        options =
            LunarisQsSliderStyle.entries.map { style ->
                style.settingValue to
                    stringResource(
                        when (style) {
                            LunarisQsSliderStyle.M3_EXPRESSIVE ->
                                R.string.ax_qs_settings_style_expressive
                            LunarisQsSliderStyle.PLATFORM -> R.string.ax_qs_settings_style_classic
                            LunarisQsSliderStyle.ROUNDED_SQUARE ->
                                R.string.ax_qs_settings_shape_rounded
                            LunarisQsSliderStyle.PILL_FLAT ->
                                R.string.ax_qs_settings_style_pill_flat
                            LunarisQsSliderStyle.ROUNDED_SQUARE_FLAT ->
                                R.string.ax_qs_settings_style_rounded_flat
                        }
                    )
            },
        onSelect = {
            viewModel.setSliderStyle(layout, control, LunarisQsSliderStyle.fromSetting(it))
        },
        position = position,
    )
}

private enum class SettingPosition {
    First,
    Middle,
    Last,
    Single,
}

private fun settingShape(position: SettingPosition) =
    if (position == SettingPosition.Single) {
        RoundedCornerShape(28.dp)
    } else {
        RoundedCornerShape(
            topStart = if (position == SettingPosition.First) 28.dp else 4.dp,
            topEnd = if (position == SettingPosition.First) 28.dp else 4.dp,
            bottomStart = if (position == SettingPosition.Last) 28.dp else 4.dp,
            bottomEnd = if (position == SettingPosition.Last) 28.dp else 4.dp,
        )
    }

@Composable
private fun SettingsHeading(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier =
            Modifier.padding(start = 20.dp, top = 24.dp, bottom = 10.dp).semantics { heading() },
    )
}

@Composable
private fun SettingsLabel(title: String, summary: String?, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (summary != null) {
            Text(
                summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsSwitch(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    summary: String? = null,
    enabled: Boolean = true,
    position: SettingPosition = SettingPosition.Middle,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clip(settingShape(position))
                .background(AxTileDefaults.backgroundColor())
                .toggleable(
                    value = checked,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                )
                .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsLabel(title, summary, Modifier.weight(1f).alpha(if (enabled) 1f else 0.38f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            thumbContent = {
                Icon(
                    if (checked) Icons.Default.Check else Icons.Default.Close,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
        )
    }
}

@Composable
private fun CarrierLabelSetting(
    label: String,
    enabled: Boolean,
    onSave: (String) -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    val title = stringResource(R.string.ax_qs_settings_custom_carrier_label)
    val summary = label.ifEmpty { stringResource(R.string.ax_qs_settings_default_carrier_label) }
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .clip(settingShape(SettingPosition.Middle))
                .background(AxTileDefaults.backgroundColor())
                .clickable(enabled = enabled, role = Role.Button) { draft = label }
                .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        SettingsLabel(title, summary, Modifier.alpha(if (enabled) 1f else 0.38f))
    }

    val input = draft ?: return
    AxAlertDialog(
        onDismissRequest = { draft = null },
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { draft = it },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = title },
                singleLine = true,
                supportingText = {
                    Text(stringResource(R.string.ax_qs_settings_custom_carrier_label_hint))
                },
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(input)
                    draft = null
                }
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = { draft = null }) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

@Composable
private fun SettingsChoice(
    title: String,
    selected: Int,
    options: List<Pair<Int, String>>,
    onSelect: (Int) -> Unit,
    enabled: Boolean = true,
    position: SettingPosition = SettingPosition.Middle,
) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clip(settingShape(position))
                .background(AxTileDefaults.backgroundColor())
                .clickable(enabled = enabled, role = Role.Button) { showDialog = true }
                .padding(horizontal = 20.dp, vertical = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsLabel(
            title,
            options.firstOrNull { it.first == selected }?.second,
            Modifier.weight(1f).alpha(if (enabled) 1f else 0.38f),
        )
        Icon(
            Icons.Default.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.alpha(if (enabled) 1f else 0.38f),
        )
    }
    if (showDialog && enabled) {
        AxAlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(title) },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp).selectableGroup()) {
                    options.forEach { (value, label) ->
                        item(value) {
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .selectable(
                                            selected = selected == value,
                                            role = Role.RadioButton,
                                        ) {
                                            onSelect(value)
                                            showDialog = false
                                        }
                                        .padding(horizontal = 8.dp, vertical = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = selected == value, onClick = null)
                                Text(label, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun SettingsColorChoice(
    title: String,
    color: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
    position: SettingPosition = SettingPosition.Middle,
) {
    val hexSummary = remember(color) { "#${formatGradientHexColor(color.toArgb())}" }
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clip(settingShape(position))
                .background(AxTileDefaults.backgroundColor())
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsLabel(title, hexSummary, Modifier.weight(1f).alpha(if (enabled) 1f else 0.38f))
        Box(
            modifier =
                Modifier.size(48.dp)
                    .alpha(if (enabled) 1f else 0.38f)
                    .clip(RoundedCornerShape(16.dp))
                    .alphaCheckerboard()
                    .background(color)
                    .semantics { contentDescription = title }
        )
    }
}

@Composable
private fun GradientColorPickerDialog(
    title: String,
    initialColor: Color,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val initialArgb = initialColor.toArgb()
    val initialHsv =
        remember(initialArgb) {
            FloatArray(3).also { hsv -> AndroidColor.colorToHSV(initialArgb, hsv) }
        }
    var hue by rememberSaveable(initialArgb) { mutableFloatStateOf(initialHsv[0]) }
    var saturation by rememberSaveable(initialArgb) { mutableFloatStateOf(initialHsv[1]) }
    var value by rememberSaveable(initialArgb) { mutableFloatStateOf(initialHsv[2]) }
    var alpha by
        rememberSaveable(initialArgb) {
            mutableFloatStateOf(AndroidColor.alpha(initialArgb) / 255f)
        }
    var hexInput by
        rememberSaveable(initialArgb) { mutableStateOf(formatGradientHexColor(initialArgb)) }
    val parsedHex = parseGradientHexColor(hexInput)
    val validHex = parsedHex != null
    val opaqueColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, saturation, value)))
    val selectedColor = parsedHex?.let(::Color) ?: opaqueColor.copy(alpha = alpha)
    val hueColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, 1f)))
    val hueBrush =
        remember(hueColor) { Brush.horizontalGradient(listOf(Color.White, hueColor)) }
    val colorAreaLabel = stringResource(R.string.ax_qs_settings_gradient_color_area)

    fun updateColor(
        nextHue: Float = hue,
        nextSaturation: Float = saturation,
        nextValue: Float = value,
        nextAlpha: Float = alpha,
    ) {
        hue = nextHue
        saturation = nextSaturation
        value = nextValue
        alpha = nextAlpha.coerceIn(0f, 1f)
        val alphaInt = (alpha * 255f).roundToInt().coerceIn(0, 255)
        hexInput =
            formatGradientHexColor(
                AndroidColor.HSVToColor(alphaInt, floatArrayOf(hue, saturation, value))
            )
    }

    AxAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Canvas(
                    Modifier.fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .semantics { contentDescription = colorAreaLabel }
                        .pointerInput(initialArgb) {
                            fun select(position: Offset) {
                                updateColor(
                                    nextSaturation =
                                        (position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                    nextValue =
                                        1f -
                                            (position.y / size.height.coerceAtLeast(1)).coerceIn(
                                                0f,
                                                1f,
                                            ),
                                )
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                down.consume()
                                select(down.position)
                                drag(down.id) { change ->
                                    change.consume()
                                    select(change.position)
                                }
                            }
                        }
                ) {
                    drawRect(hueBrush)
                    drawRect(SaturationValueOverlayBrush)
                    val center = Offset(saturation * size.width, (1f - value) * size.height)
                    drawCircle(Color.Black, 8.dp.toPx(), center, style = Stroke(3.dp.toPx()))
                    drawCircle(Color.White, 8.dp.toPx(), center, style = Stroke(1.5.dp.toPx()))
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .alphaCheckerboard()
                            .background(selectedColor)
                    )
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = { input ->
                            hexInput = sanitizeGradientHexInput(input)
                            parseGradientHexColor(hexInput)?.let { parsed ->
                                val hsv = FloatArray(3)
                                AndroidColor.colorToHSV(parsed, hsv)
                                hue = hsv[0]
                                saturation = hsv[1]
                                value = hsv[2]
                                alpha = AndroidColor.alpha(parsed) / 255f
                            }
                        },
                        label = { Text(stringResource(R.string.ax_qs_settings_gradient_hex)) },
                        prefix = { Text("#") },
                        isError = !validHex,
                        supportingText =
                            if (!validHex) {
                                { Text(stringResource(R.string.ax_qs_settings_gradient_hex_error)) }
                            } else null,
                        keyboardOptions =
                            KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                keyboardType = KeyboardType.Ascii,
                            ),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                val saturationBrush =
                    remember(hueColor) { Brush.horizontalGradient(listOf(Color.White, hueColor)) }
                val brightnessBrush =
                    remember(hue, saturation) {
                        Brush.horizontalGradient(
                            listOf(
                                Color.Black,
                                Color(AndroidColor.HSVToColor(floatArrayOf(hue, saturation, 1f))),
                            )
                        )
                    }
                val alphaBrush =
                    remember(opaqueColor) {
                        Brush.horizontalGradient(
                            listOf(opaqueColor.copy(alpha = 0f), opaqueColor)
                        )
                    }
                ColorPickerSlider(
                    title = stringResource(R.string.ax_qs_settings_gradient_hue),
                    value = hue,
                    valueRange = 0f..360f,
                    steps = 359,
                    valueLabel = stringResource(R.string.ax_qs_settings_degrees, hue.roundToInt()),
                    brush = HueSpectrumBrush,
                    onValueChange = { updateColor(nextHue = it) },
                )
                ColorPickerSlider(
                    title = stringResource(R.string.ax_qs_settings_gradient_saturation),
                    value = saturation,
                    valueRange = 0f..1f,
                    steps = 99,
                    valueLabel = "${(saturation * 100).roundToInt()}%",
                    brush = saturationBrush,
                    onValueChange = { updateColor(nextSaturation = it) },
                )
                ColorPickerSlider(
                    title = stringResource(R.string.ax_qs_settings_gradient_brightness),
                    value = value,
                    valueRange = 0f..1f,
                    steps = 99,
                    valueLabel = "${(value * 100).roundToInt()}%",
                    brush = brightnessBrush,
                    onValueChange = { updateColor(nextValue = it) },
                )
                ColorPickerSlider(
                    title = stringResource(R.string.ax_qs_settings_gradient_alpha),
                    value = alpha,
                    valueRange = 0f..1f,
                    steps = 99,
                    valueLabel = "${(alpha * 100).roundToInt()}%",
                    brush = alphaBrush,
                    onValueChange = { updateColor(nextAlpha = it) },
                    checkerboard = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = validHex,
                onClick = { parsedHex?.let(onConfirm) },
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

private val HueSpectrumBrush: Brush by lazy {
    Brush.horizontalGradient(
        (0..6).map { Color(AndroidColor.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) }
    )
}

private val DefaultCheckerboardBitmap: Bitmap by lazy {
    Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
        val light = 0xFFE0E0E0.toInt()
        val dark = 0xFFB0B0B0.toInt()
        setPixel(0, 0, light)
        setPixel(1, 0, dark)
        setPixel(0, 1, dark)
        setPixel(1, 1, light)
    }
}

private fun Modifier.alphaCheckerboard(cellSize: Dp = 6.dp): Modifier = drawWithCache {
    val cellPx = cellSize.toPx().coerceAtLeast(2f)
    val matrix = AndroidMatrix().apply { setScale(cellPx, cellPx) }
    val shader =
        BitmapShader(DefaultCheckerboardBitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            .apply { setLocalMatrix(matrix) }
    val paint =
        AndroidPaint().apply {
            this.shader = shader
            isFilterBitmap = false
            isAntiAlias = false
        }
    onDrawBehind {
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColorPickerSlider(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueLabel: String,
    brush: Brush,
    onValueChange: (Float) -> Unit,
    checkerboard: Boolean = false,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(valueLabel, style = MaterialTheme.typography.labelLarge)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            track = {
                val trackShape = RoundedCornerShape(6.dp)
                Box(
                    Modifier.fillMaxWidth()
                        .height(12.dp)
                        .clip(trackShape)
                        .then(if (checkerboard) Modifier.alphaCheckerboard(4.dp) else Modifier)
                        .background(brush)
                )
            },
            modifier =
                Modifier.fillMaxWidth().semantics {
                    contentDescription = title
                    stateDescription = valueLabel
                },
        )
    }
}

@Composable
private fun SettingsSlider(
    title: String,
    summary: String?,
    value: Int,
    defaultValue: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    enabled: Boolean = true,
    position: SettingPosition = SettingPosition.Middle,
    valueInDegrees: Boolean = false,
    formatValue: (@Composable (Int) -> String)? = null,
) {
    var sliderValue by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val currentValue = sliderValue.roundToInt().coerceIn(range)
    val valueLabel =
        formatValue?.invoke(currentValue) ?: stringResource(
            if (valueInDegrees) R.string.ax_qs_settings_degrees else R.string.ax_qs_settings_dp,
            currentValue,
        )
    val spacingIconButtonColors =
        IconButtonDefaults.iconButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
        )
    val commitValue: (Int) -> Unit = {
        val next = it.coerceIn(range)
        sliderValue = next.toFloat()
        if (next != value) onValueChange(next)
    }
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clip(settingShape(position))
                .background(AxTileDefaults.backgroundColor())
                .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        SettingsLabel(title, summary, Modifier.alpha(if (enabled) 1f else 0.38f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                valueLabel,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            IconButton(
                onClick = { commitValue(defaultValue) },
                enabled = enabled && currentValue != defaultValue,
                colors = spacingIconButtonColors,
            ) {
                Icon(
                    Icons.Default.RestartAlt,
                    contentDescription = stringResource(R.string.ax_qs_settings_reset_value, title),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { commitValue(currentValue - 1) },
                enabled = enabled && currentValue > range.first,
                colors = spacingIconButtonColors,
            ) {
                Icon(
                    Icons.Default.Remove,
                    contentDescription =
                        stringResource(R.string.ax_qs_settings_decrease_value, title),
                )
            }
            Slider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                onValueChangeFinished = { commitValue(sliderValue.roundToInt()) },
                enabled = enabled,
                valueRange = range.first.toFloat()..range.last.toFloat(),
                steps = (range.last - range.first - 1).takeIf { it in 1..20 } ?: 0,
                modifier =
                    Modifier.weight(1f).semantics {
                        contentDescription = title
                        stateDescription = valueLabel
                    },
            )
            IconButton(
                onClick = { commitValue(currentValue + 1) },
                enabled = enabled && currentValue < range.last,
                colors = spacingIconButtonColors,
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription =
                        stringResource(R.string.ax_qs_settings_increase_value, title),
                )
            }
        }
    }
}

private val SaturationValueOverlayBrush =
    Brush.verticalGradient(listOf(Color.Transparent, Color.Black))
