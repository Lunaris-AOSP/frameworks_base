/*
 * Copyright 2025-2026 AxionOS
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

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.android.systemui.qs.panels.ui.compose

import android.app.ActivityManager
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextClock
import androidx.annotation.ColorInt
import androidx.annotation.LayoutRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.scene.SceneKey
import com.android.settingslib.Utils
import com.android.systemui.battery.BatteryMeterView
import com.android.systemui.battery.BatteryMeterViewController
import com.android.systemui.common.ui.compose.windowinsets.CutoutLocation
import com.android.systemui.common.ui.compose.windowinsets.LocalDisplayCutout
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.kairos.ExperimentalKairosApi
import com.android.systemui.kairos.buildSpec
import com.android.systemui.kairos.util.nameTag
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.privacy.OngoingPrivacyChip
import com.android.systemui.privacy.PrivacyItem
import com.android.systemui.privacy.PrivacyType
import com.android.systemui.qs.LunarisQsMotion
import com.android.systemui.qs.panels.shared.model.AxQsLayoutPadding
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel
import com.android.systemui.res.R
import com.android.systemui.shade.ui.composable.LocalStatusIconContext
import com.android.systemui.shade.ui.composable.ShadeHeader
import com.android.systemui.shade.ui.viewmodel.ShadeHeaderViewModel
import com.android.systemui.statusbar.StatusBarIconView.STATE_ICON
import com.android.systemui.statusbar.core.NewStatusBarIcons
import com.android.systemui.statusbar.phone.StatusBarLocation
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.pipeline.battery.ui.composable.BatteryWithEstimate
import com.android.systemui.statusbar.pipeline.duo.ui.composable.DuoStatusTransition
import com.android.systemui.statusbar.pipeline.mobile.StatusBarMobileIconKairos
import com.android.systemui.statusbar.pipeline.mobile.ui.view.ModernStatusBarMobileView
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.QsMobileIconViewModelKairos
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.composeWrapper
import com.android.systemui.statusbar.policy.Clock as ClockView
import com.android.systemui.statusbar.systemstatusicons.SystemStatusIconsInCompose
import com.android.systemui.statusbar.systemstatusicons.ui.compose.SystemStatusIcons
import com.android.systemui.statusbar.systemstatusicons.ui.compose.SystemStatusIconsLegacy
import com.android.systemui.util.composable.kairos.ActivatedKairosSpec
import com.android.systemui.util.composable.kairos.toComposeState
import java.util.Calendar
import kotlin.math.max
import kotlin.math.roundToInt

private val AxQuickSettingsHeaderContent = SceneKey("AxQuickSettingsHeader")
private const val COMPACT_HEADER_EXPANDED_TEXT_START = 0.7f

@Composable
fun AxCompactQuickSettingsHeader(
    viewModel: ShadeHeaderViewModel,
    isTransitioning: Boolean,
    expansionProgress: () -> Float,
    carrierText: String,
    sidePadding: Dp,
    modifier: Modifier = Modifier,
) {
    val textColor = ShadeHeader.Colors.textColor
    val collapsedHeight = AxCompactHeaderDimensions.height(0f)
    val expandedHeight = AxCompactHeaderDimensions.height(1f)
    val collapsedClockScale = with(LocalDensity.current) { 14.sp.toPx() / 24.sp.toPx() }
    val clockTransformOrigin =
        TransformOrigin(if (LocalLayoutDirection.current == LayoutDirection.Ltr) 0f else 1f, 0f)
    Layout(
        modifier =
            modifier
                .fillMaxWidth()
                .windowInsetsPadding(axCompactQsHorizontalInsets())
                .padding(horizontal = sidePadding)
                .sysuiResTag(ShadeHeader.TestTags.Root),
        contents =
            listOf(
                {
                    AxHeaderClock(
                        onClick = viewModel::onClockClicked,
                        textColor = textColor,
                        textSize = 24f,
                        modifier =
                            Modifier.miuiQsHeaderMotion().graphicsLayer {
                                val progress = expansionProgress().coerceIn(0f, 1f)
                                val scale =
                                    collapsedClockScale + (1f - collapsedClockScale) * progress
                                scaleX = scale
                                scaleY = scale
                                transformOrigin = clockTransformOrigin
                            },
                    )
                },
                {
                    AxQuickSettingsDate(
                        viewModel = viewModel,
                        textSize = 14f,
                        modifier =
                            Modifier.graphicsLayer {
                                val progress = expansionProgress().coerceIn(0f, 1f)
                                alpha =
                                    if (progress < 0.5f) (1f - progress / 0.3f).coerceIn(0f, 1f)
                                    else compactHeaderExpandedTextAlpha(progress)
                            },
                    )
                },
                {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (viewModel.isPrivacyChipVisible) {
                            AxPrivacyChip(
                                privacyList = viewModel.privacyItems,
                                onClick = viewModel::onPrivacyChipClicked,
                            )
                        } else {
                            AxStatusIcons(
                                viewModel = viewModel,
                                isTransitioning = isTransitioning,
                                foregroundColor = textColor.toArgb(),
                                backgroundColor = Color.Transparent.toArgb(),
                                showMobileIcons = true,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            AxBatteryInfo(
                                viewModel = viewModel,
                                showIcon = true,
                                useExpandedFormat = false,
                                textColor = textColor,
                                iconTint = textColor,
                                iconBackgroundColor = Color.Transparent,
                                onClick = viewModel::onBatteryClicked,
                            )
                        }
                    }
                },
                {
                    Box {
                        if (carrierText.isNotEmpty()) {
                            Text(
                                text = carrierText,
                                modifier =
                                    Modifier.miuiQsHeaderMotion()
                                        .carrierLabelReveal(carrierText)
                                        .clickable(onClick = viewModel::onShadeCarrierGroupClicked),
                                color = textColor,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
            ),
    ) { measurables, constraints ->
        val progress = expansionProgress().coerceIn(0f, 1f)
        val clockScale = collapsedClockScale + (1f - collapsedClockScale) * progress
        val width = constraints.maxWidth
        val headerHeight =
            (collapsedHeight + (expandedHeight - collapsedHeight) * progress)
                .toPx()
                .coerceIn(constraints.minHeight.toFloat(), constraints.maxHeight.toFloat())
        val height = constraints.constrainHeight(headerHeight.roundToInt())
        val gap = 8.dp.roundToPx()
        val loose =
            constraints.copy(
                minWidth = 0,
                minHeight = 0,
                maxHeight = minOf(expandedHeight.roundToPx(), constraints.maxHeight),
            )
        val icons = measurables[2].single().measure(loose.copy(maxWidth = width / 2))
        val startWidth = (width - icons.width - gap).coerceAtLeast(0)
        val clock = measurables[0].single().measure(loose.copy(maxWidth = startWidth))
        val dateX = if (progress < 0.5f) (clock.width * clockScale).roundToInt() + gap else 0
        val date =
            measurables[1]
                .single()
                .measure(loose.copy(maxWidth = (startWidth - dateX).coerceAtLeast(0)))
        val bottomRowHeight = maxOf(date.height, icons.height)
        val bottomRowY = height - bottomRowHeight
        val carrierWidth = minOf(width / 2, width - clock.width - gap)
        val carrier =
            if (carrierWidth > 0 && carrierText.isNotEmpty() && progress > COMPACT_HEADER_EXPANDED_TEXT_START) {
                measurables[3].single().measure(loose.copy(maxWidth = carrierWidth))
            } else null
        fun rowY(childHeight: Int): Int =
            (((height - childHeight) / 2f) * (1f - progress) +
                    (bottomRowY + (bottomRowHeight - childHeight) / 2f) * progress)
                .roundToInt()
        layout(width, height) {
            clock.placeRelativeWithLayer(0, 0) {
                translationY = ((headerHeight - clock.height * clockScale) / 2f) * (1f - progress)
            }
            date.placeRelative(
                dateX,
                if (progress < 0.5f) (height - date.height) / 2
                else bottomRowY + (bottomRowHeight - date.height) / 2,
            )
            icons.placeRelative(width - icons.width, rowY(icons.height))
            if (carrier != null && carrier.height <= bottomRowY) {
                carrier.placeRelativeWithLayer(
                    width - carrier.width,
                    (bottomRowY - carrier.height) / 2,
                ) {
                    alpha = compactHeaderExpandedTextAlpha(expansionProgress())
                }
            }
        }
    }
}

private fun compactHeaderExpandedTextAlpha(progress: Float): Float =
    ((progress - COMPACT_HEADER_EXPANDED_TEXT_START) / (1f - COMPACT_HEADER_EXPANDED_TEXT_START))
        .coerceIn(0f, 1f)

object AxCompactHeaderDimensions {
    @Composable
    fun height(expansionProgress: Float): Dp = with(LocalDensity.current) {
        val collapsed = maxOf(32.dp, 20.sp.toDp() + 8.dp)
        val expanded = maxOf(56.dp, 28.sp.toDp() + 20.sp.toDp() + 8.dp)
        collapsed + (expanded - collapsed) * expansionProgress.coerceIn(0f, 1f)
    }
}

@Composable
internal fun axCompactQsHorizontalInsets(): WindowInsets =
    WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal)

@Composable
internal fun AxSeparatePanelHeader(
    viewModel: ShadeHeaderViewModel,
    showQuickSettings: () -> Boolean,
    isTransitioning: Boolean,
    carrierText: String,
    sidePadding: Dp,
    toolbarViewModel: ToolbarViewModel,
    swipeProgress: () -> Float,
    swipeOverscroll: () -> Float = { 0f },
    swipeMidLag: () -> Float = { 0f },
    openSettings: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint = ShadeHeader.Colors.textColor
    val buttonColor = AxTileDefaults.backgroundColor()
    val rootView = androidx.compose.ui.platform.LocalView.current
    fun pageOffset(progress: Float, qsPage: Boolean): Float {
        if (progress < 0f) return 0f
        val page = if (qsPage) 1f - progress else -progress
        return (page + swipeMidLag() - swipeOverscroll()) * rootView.width
    }
    Column(
        modifier
            .wrapContentHeight(align = Alignment.Top, unbounded = true)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = sidePadding, vertical = 6.dp),
    ) {
        Layout(
            content = {
                val sideClearance =
                    if (toolbarViewModel.userSwitcherViewModel != null) 96.dp else 50.dp
                Box(Modifier.fillMaxWidth()) {
                    Box(Modifier.align(Alignment.CenterStart)) {
                        AxEditButton(
                            toolbarViewModel,
                            containerColor = buttonColor,
                            buttonSize = 40.dp,
                        )
                    }
                    if (viewModel.isPrivacyChipVisible) {
                        AxSeparatePrivacyPill(
                            privacyItems = viewModel.privacyItems,
                            background = buttonColor,
                            textColor = tint,
                            onClick = { viewModel.onPrivacyChipClicked(null) },
                            modifier =
                                Modifier.align(Alignment.Center)
                                    .padding(horizontal = sideClearance),
                        )
                    }
                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        FooterIconButton(
                            model = toolbarViewModel.userSwitcherViewModel,
                            containerColor = buttonColor,
                            iconColor = Color.Unspecified,
                            iconModifier = Modifier.fillMaxSize().padding(10.dp).clip(CircleShape),
                            buttonSize = 40.dp,
                            modifier = Modifier.miuiQsHeaderMotion(),
                        )
                        FooterIconButton(
                            model = toolbarViewModel.settingsButtonViewModel,
                            containerColor = buttonColor,
                            buttonSize = 40.dp,
                            modifier = Modifier.miuiQsHeaderMotion(),
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(Modifier.weight(1f)) {
                        AxQuickSettingsDate(viewModel, textSize = 14f)
                        AxHeaderClock(
                            onClick = viewModel::onClockClicked,
                            textColor = tint,
                            modifier = Modifier.miuiQsHeaderMotion(),
                            textSize = 40f,
                            bold = true,
                        )
                    }
                    NotificationSettingsButton(tint, buttonColor) {
                        openSettings(Settings.ACTION_NOTIFICATION_SETTINGS)
                    }
                }
            },
        ) { measurables, constraints ->
            val actions = measurables[0].measure(constraints)
            val clock = measurables[1].measure(constraints)
            val height =
                constraints.constrainHeight(maxOf(62.dp.roundToPx(), actions.height, clock.height))
            layout(maxOf(actions.width, clock.width), height) {
                listOf(clock to false, actions to true).forEach { (item, qsPage) ->
                    item.placeRelativeWithLayer(0, 0) {
                        val progress = swipeProgress()
                        val hidden = progress < 0f && qsPage != showQuickSettings()
                        alpha = if (hidden) 0f else 1f
                        translationX =
                            if (hidden) rootView.width.toFloat()
                            else pageOffset(progress, qsPage)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().lunarisTwoPageSlide(swipeProgress) { progress, qsPage ->
                pageOffset(progress, qsPage)
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (carrierText.isEmpty()) {
                Spacer(Modifier.weight(1f))
            } else {
                Text(
                    text = carrierText,
                    modifier = Modifier.weight(1f)
                        .miuiQsHeaderMotion()
                        .carrierLabelReveal(carrierText)
                        .clickable(onClick = viewModel::onShadeCarrierGroupClicked),
                    color = tint,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.size(4.dp))
            AxStatusIcons(viewModel, isTransitioning, tint.toArgb(), Color.Transparent.toArgb(),
                showMobileIcons = true)
            Spacer(Modifier.size(4.dp))
            AxBatteryInfo(viewModel, showIcon = true, useExpandedFormat = false, textColor = tint,
                iconTint = tint, iconBackgroundColor = Color.Transparent, onClick = viewModel::onBatteryClicked)
            if (viewModel.isPrivacyChipVisible) {
                AxPrivacyChip(
                    privacyList = viewModel.privacyItems,
                    onClick = viewModel::onPrivacyChipClicked,
                    modifier = Modifier.clipToBounds().layout { measurable, constraints ->
                        val chip = measurable.measure(constraints)
                        val progress = swipeProgress()
                        val reveal =
                            when {
                                progress >= 0f -> 1f - LunarisQsMotion.panelSwipeAlpha(progress)
                                showQuickSettings() -> 0f
                                else -> 1f
                            }
                        val width = constraints.constrainWidth((chip.width * reveal).roundToInt())
                        layout(width, chip.height) {
                            if (width > 0) {
                                chip.placeRelativeWithLayer(0, 0) { alpha = reveal }
                            }
                        }
                    },
                )
            }
        }
    }
}

private val privacyAppLabelCache = android.util.LruCache<Pair<String, Int>, String>(64)

@Composable
private fun AxSeparatePrivacyPill(
    privacyItems: List<PrivacyItem>,
    background: Color,
    textColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (privacyItems.isEmpty()) return
    val context = LocalContext.current
    val types = remember(privacyItems) { privacyItems.map { it.privacyType }.distinct().sorted() }
    val primaryItem =
        remember(privacyItems) {
            privacyItems.firstOrNull { it.privacyType != PrivacyType.TYPE_LOCATION }
                ?: privacyItems.first()
        }
    val extraApps =
        remember(privacyItems) {
            (privacyItems.map { it.application }.distinct().size - 1).coerceAtLeast(0)
        }
    val pkg = primaryItem.application.packageName
    val userId = UserHandle.getUserId(primaryItem.application.uid)
    val cacheKey = remember(pkg, userId) { pkg to userId }
    val cachedLabel = remember(cacheKey) { privacyAppLabelCache.get(cacheKey) }
    val rawLabel by
        produceState(initialValue = cachedLabel ?: "", cacheKey, context) {
            if (cachedLabel != null) {
                value = cachedLabel
                return@produceState
            }
            val resolved =
                withContext(Dispatchers.IO) {
                    try {
                        val pm = context.packageManager
                        pm.getApplicationLabel(pm.getApplicationInfoAsUser(pkg, 0, userId))
                            .toString()
                    } catch (_: Exception) {
                        pkg
                    }
                }
            privacyAppLabelCache.put(cacheKey, resolved)
            value = resolved
        }
    val appLabel =
        if (rawLabel.isNotEmpty() && extraApps > 0) "$rawLabel +$extraApps" else rawLabel
    val locationOnly = types.size == 1 && types[0] == PrivacyType.TYPE_LOCATION
    val badgeColor = if (locationOnly) Color(0xFF2B7FFF) else Color(0xFF34C759)
    val gradient = rememberLunarisQsTileBackgroundGradient()
    val rim = lunarisQsRim()
    val shape = rim.surfaceShape(CircleShape)
    Row(
        modifier =
            modifier
                .miuiQsHeaderMotion()
                .height(32.dp)
                .clip(shape)
                .axHeaderBackground(gradient, background, shape)
                .lunarisQsRim(rim, shape)
                .clickable(onClick = onClick)
                .padding(start = 6.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier =
                Modifier.height(20.dp)
                    .background(badgeColor, CircleShape)
                    .padding(horizontal = if (types.size == 1) 3.5.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            types.forEach { type ->
                Icon(
                    painter =
                        painterResource(
                            when (type) {
                                PrivacyType.TYPE_CAMERA -> R.drawable.ic_privacy_camera
                                PrivacyType.TYPE_MICROPHONE -> R.drawable.ic_privacy_mic
                                PrivacyType.TYPE_LOCATION -> R.drawable.ic_privacy_location
                                else -> type.iconId
                            }
                        ),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
        Text(
            text = appLabel,
            color = if (gradient.enabled) gradient.contentColor else textColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun Modifier.axHeaderBackground(
    gradient: LunarisQsTileBackgroundGradient,
    fallback: Color,
    shape: RoundedCornerShape,
): Modifier =
    if (gradient.enabled) background(gradient.brush, shape)
    else background(fallback, shape)

@Composable
private fun NotificationSettingsButton(tint: Color, background: Color, onClick: () -> Unit) {
    val gradient = rememberLunarisQsTileBackgroundGradient()
    val rim = lunarisQsRim()
    val shape = rim.surfaceShape(CircleShape)
    val iconColor = if (gradient.enabled) gradient.contentColor else tint
    IconButton(onClick = onClick, modifier = Modifier.miuiQsHeaderMotion()) {
        Box(
            Modifier.size(40.dp).axHeaderBackground(gradient, background, shape).lunarisQsRim(rim, shape),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(20.dp)) {
                Icon(
                    painterResource(R.drawable.ic_notification_bell),
                    stringResource(R.string.notification_settings_button_description),
                    Modifier.size(18.dp).align(Alignment.BottomStart),
                    tint = iconColor,
                )
                Icon(
                    painterResource(R.drawable.ic_settings), null,
                    Modifier.size(10.dp).align(Alignment.TopEnd), tint = iconColor,
                )
            }
        }
    }
}

@Composable
fun AxQuickSettingsHeader(
    viewModel: ShadeHeaderViewModel,
    isTransitioning: Boolean,
    carrierText: String,
    sidePadding: Dp,
    modifier: Modifier = Modifier,
) {
    val foregroundColor = ShadeHeader.Colors.textColor
    val clockStyle = rememberClockStyle()
    val clockHasEmbeddedDate = clockStyle in 1..3
    Box(modifier.fillMaxWidth()) {
        val startContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier.padding(start = sidePadding),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                Row(
                    modifier = Modifier,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AxQuickSettingsClock(viewModel = viewModel, clockStyle = clockStyle)
                }
                if (!clockHasEmbeddedDate) {
                    Row(
                        modifier = Modifier,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AxQuickSettingsDate(viewModel = viewModel)
                    }
                }
            }
        }
        val endContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier.padding(end = sidePadding),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AxCarrierText(
                    viewModel = viewModel,
                    carrierText = carrierText,
                    textColor = foregroundColor,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AxStatusIcons(
                        viewModel = viewModel,
                        isTransitioning = isTransitioning,
                        foregroundColor = foregroundColor.toArgb(),
                        backgroundColor = Color.Transparent.toArgb(),
                    )
                    AxBatteryInfo(
                        viewModel = viewModel,
                        showIcon = true,
                        useExpandedFormat = false,
                        textColor = foregroundColor,
                        iconTint = foregroundColor,
                        iconBackgroundColor = Color.Transparent,
                        onClick = viewModel::onBatteryClicked,
                    )
                    if (viewModel.isPrivacyChipVisible) {
                        AxPrivacyChip(
                            privacyList = viewModel.privacyItems,
                            onClick = viewModel::onPrivacyChipClicked,
                        )
                    }
                }
            }
        }
        val statusBarHeight = ShadeHeader.Dimensions.StatusBarHeight
        AxCutoutAwareShadeHeader(
            statusBarHeightPx = with(LocalDensity.current) { statusBarHeight.roundToPx() },
            modifier = Modifier.fillMaxWidth(),
            startContent = startContent,
            endContent = endContent,
        )
    }
}

@Composable
private fun AxStatusIcons(
    viewModel: ShadeHeaderViewModel,
    isTransitioning: Boolean,
    @ColorInt foregroundColor: Int,
    @ColorInt backgroundColor: Int,
    modifier: Modifier = Modifier,
    showMobileIcons: Boolean = false,
) {
    val iconModifier = modifier.miuiQsHeaderMotion()
    if (SystemStatusIconsInCompose.isEnabled) {
        SystemStatusIcons(
            viewModelFactory = viewModel.systemStatusIconsViewModelFactory,
            tint = Color(foregroundColor),
            modifier = iconModifier,
            showMobileIcons = showMobileIcons,
        )
    } else {
        val statusIconContext = LocalStatusIconContext.current
        val iconContainer = statusIconContext.iconContainer(AxQuickSettingsHeaderContent)
        val iconManager = statusIconContext.iconManager(AxQuickSettingsHeaderContent)
        val movableContent =
            remember(statusIconContext, iconManager) {
                statusIconContext.movableContent(iconManager)
            }
        val configuration = LocalConfiguration.current
        LaunchedEffect(configuration) {
            viewModel.statusBarIconController.refreshIconGroup(iconManager)
        }
        SystemStatusIconsLegacy(
            iconContainer = iconContainer,
            iconManager = iconManager,
            statusBarIconController = viewModel.statusBarIconController,
            useExpandedFormat = !viewModel.isSingleCarrier,
            isTransitioning = isTransitioning,
            foregroundColor = foregroundColor,
            backgroundColor = backgroundColor,
            isSingleCarrier = viewModel.isSingleCarrier,
            isMicCameraIndicationEnabled = viewModel.isMicCameraIndicationEnabled,
            isPrivacyChipEnabled = viewModel.isPrivacyChipVisible,
            isLocationIndicationEnabled = viewModel.isLocationIndicationEnabled,
            replacedSlots = viewModel.duoReplacedSlots,
            showMobileIcons = showMobileIcons,
            modifier = iconModifier,
            content = movableContent,
        )
    }
}

@Composable
private fun AxPrivacyChip(
    privacyList: List<PrivacyItem>,
    onClick: (OngoingPrivacyChip) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnClick by rememberUpdatedState(onClick)
    AndroidView(
        factory = { context ->
            OngoingPrivacyChip(context, null).also { chip ->
                chip.layoutParams =
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                chip.useGroupedStyle = true
                chip.privacyList = privacyList
                chip.setOnClickListener { currentOnClick(chip) }
            }
        },
        update = {
            if (it.privacyList != privacyList) {
                it.privacyList = privacyList
            }
        },
        modifier = modifier.miuiQsHeaderMotion(),
    )
}

@Composable
fun AxCarrierText(
    viewModel: ShadeHeaderViewModel,
    carrierText: String,
    textColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier.miuiQsHeaderMotion().clickable { viewModel.onShadeCarrierGroupClicked() },
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AxCarrierMobileIcons(viewModel, textColor.toArgb())
        if (carrierText.isNotEmpty()) {
            Text(
                text = carrierText,
                color = textColor,
                textAlign = TextAlign.End,
                style =
                    MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
                modifier = Modifier.weight(1f, fill = false)
                    .carrierLabelReveal(carrierText)
                    .basicMarquee(iterations = 1),
            )
        }
    }
}

@Composable
private fun Modifier.carrierLabelReveal(label: String): Modifier {
    val opacity = remember(label) { Animatable(0f) }
    val animationSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    LaunchedEffect(opacity) { opacity.animateTo(1f, animationSpec) }
    return graphicsLayer { alpha = opacity.value }
}

@OptIn(ExperimentalKairosApi::class)
@Composable
private fun AxCarrierMobileIcons(viewModel: ShadeHeaderViewModel, @ColorInt tint: Int) {
    if (StatusBarMobileIconKairos.isEnabled) {
        AxCarrierMobileIconsKairos(viewModel, tint)
        return
    }
    val iconsViewModel = viewModel.mobileIconsViewModel
    val slot = stringResource(com.android.internal.R.string.status_bar_mobile)
    val contrastTint = ShadeHeader.Colors.inverseTextColor.toArgb()
    val iconHeight =
        maxOf(
            dimensionResource(R.dimen.status_bar_icon_size),
            dimensionResource(R.dimen.status_bar_mobile_container_height),
        )
    for (subId in viewModel.mobileSubIds) {
        key(iconsViewModel, subId) {
            val iconViewModel =
                remember(iconsViewModel, subId) {
                    iconsViewModel.viewModelForSub(subId, StatusBarLocation.QS)
                }
            val isVisible by iconViewModel.isVisible.collectAsStateWithLifecycle()
            if (isVisible) {
                AndroidView(
                    factory = { context ->
                        ModernStatusBarMobileView.constructAndBind(
                                context = context,
                                logger = iconsViewModel.logger,
                                slot = slot,
                                viewModel = iconViewModel,
                            )
                            .apply { setVisibleState(STATE_ICON, false) }
                    },
                    update = { it.setStaticDrawableColor(tint, contrastTint) },
                    modifier = Modifier.height(iconHeight),
                )
            }
        }
    }
}

@OptIn(ExperimentalKairosApi::class)
@Composable
private fun AxCarrierMobileIconsKairos(viewModel: ShadeHeaderViewModel, @ColorInt tint: Int) {
    val slot = stringResource(com.android.internal.R.string.status_bar_mobile)
    val contrastTint = ShadeHeader.Colors.inverseTextColor.toArgb()
    val iconHeight =
        maxOf(
            dimensionResource(R.dimen.status_bar_icon_size),
            dimensionResource(R.dimen.status_bar_mobile_container_height),
        )
    ActivatedKairosSpec(
        buildSpec = viewModel.mobileIconsViewModelKairos.get().composeWrapper(),
        kairosNetwork = viewModel.kairosNetwork,
        name = nameTag("AxCarrierMobileIcons"),
    ) { iconsViewModel ->
        for ((subId, icon) in iconsViewModel.icons) {
            key(subId, icon) {
                ActivatedKairosSpec(
                    buildSpec = buildSpec { toComposeState(icon.isVisible) },
                    kairosNetwork = viewModel.kairosNetwork,
                    name = nameTag("AxCarrierMobileIconVisibility"),
                ) { isVisible ->
                    if (isVisible.value) {
                        val scope = rememberCoroutineScope()
                        AndroidView(
                            factory = { context ->
                                ModernStatusBarMobileView.constructAndBind(
                                        context = context,
                                        logger = iconsViewModel.logger,
                                        slot = slot,
                                        viewModel = QsMobileIconViewModelKairos(icon),
                                        scope = scope,
                                        subscriptionId = subId,
                                        location = StatusBarLocation.QS,
                                        kairosNetwork = viewModel.kairosNetwork,
                                    )
                                    .first
                                    .apply { setVisibleState(STATE_ICON, false) }
                            },
                            update = { it.setStaticDrawableColor(tint, contrastTint) },
                            modifier = Modifier.height(iconHeight),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun rememberClockStyle(): Int = LocalAxHeaderClockStyle.current

@Composable
fun AxQuickSettingsClock(
    viewModel: ShadeHeaderViewModel,
    modifier: Modifier = Modifier,
    clockStyle: Int = rememberClockStyle(),
) {
    val textColor = ShadeHeader.Colors.textColor
    val clockModifier = modifier.miuiQsHeaderMotion()
    when (clockStyle) {
        0 -> AxHeaderClock(onClick = viewModel::onClockClicked, textColor = textColor, modifier = clockModifier)
        1 -> AxCustomClockView(layoutRes = R.layout.qs_header_clock_chip, onClick = viewModel::onClockClicked, modifier = clockModifier)
        2 -> AxOosClock(viewModel = viewModel, textColor = textColor, onClick = viewModel::onClockClicked, modifier = clockModifier)
        3 -> AxCustomClockView(layoutRes = R.layout.qs_header_clock_analog, onClick = viewModel::onClockClicked, modifier = clockModifier)
        else -> AxCustomClockView(layoutRes = R.layout.qs_header_clock_simple, onClick = viewModel::onClockClicked, modifier = clockModifier)
    }
}

@Composable
private fun AxOosClock(
    viewModel: ShadeHeaderViewModel,
    textColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    var formatRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    formatRevision++
                }
            }
        context.contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.TIME_12_24),
            false,
            observer,
            UserHandle.USER_ALL,
        )
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    val epochMinute = viewModel.clockEpochMinute
    val localeRevision = viewModel.clockLocaleRevision
    val (hours, minutes, dateText) =
        remember(epochMinute, formatRevision, localeRevision, configuration.locales) {
            val is24Hour = DateFormat.is24HourFormat(context, ActivityManager.getCurrentUser())
            val calendar = Calendar.getInstance().apply { timeInMillis = epochMinute * 60_000L }
            Triple(
                DateFormat.format(if (is24Hour) "HH" else "hh", calendar).toString(),
                DateFormat.format(":mm", calendar).toString(),
                DateFormat.format(if (is24Hour) "EEEE, dd MMM" else "EEEE, MMM dd", calendar)
                    .toString(),
            )
        }
    val accentColor = colorResource(android.R.color.system_accent1_300)
    val timeText =
        remember(hours, minutes, accentColor) {
            buildAnnotatedString {
                withStyle(SpanStyle(color = accentColor)) { append(hours) }
                append(minutes)
            }
        }
    Column(
        modifier = modifier.wrapContentWidth().clickable(onClick = onClick),
        horizontalAlignment = Alignment.Start,
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = timeText,
                color = textColor,
                style =
                    MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 30.sp,
                        lineHeight = TextUnit.Unspecified,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                maxLines = 1,
                softWrap = false,
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = dateText,
            color = textColor,
            style =
                MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    lineHeight = TextUnit.Unspecified,
                    fontWeight = FontWeight.Bold,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
    }
}

@Composable
private fun AxCustomClockView(
    @LayoutRes layoutRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val configuration = LocalConfiguration.current
    val textColor = ShadeHeader.Colors.textColor.toArgb()
    val accentColor = colorResource(android.R.color.system_accent1_300).toArgb()
    key(layoutRes, configuration.densityDpi, configuration.fontScale, textColor, accentColor) {
        AndroidView(
            factory = { context ->
                val themedContext =
                    ContextThemeWrapper(context, R.style.Theme_SystemUI_QuickSettings_Header)
                LayoutInflater.from(themedContext).inflate(layoutRes, null, false).apply {
                    layoutParams =
                        ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                    refreshTextClocks(this, onlyIfEmpty = false)
                }
            },
            update = { view -> refreshTextClocks(view, onlyIfEmpty = true) },
            modifier = modifier.wrapContentWidth().clickable(onClick = onClick),
        )
    }
}

private fun refreshTextClocks(view: View, onlyIfEmpty: Boolean) {
    when (view) {
        is TextClock -> {
            if (!onlyIfEmpty || view.text.isNullOrEmpty()) {
                view.refreshTime()
            }
        }
        is ViewGroup -> {
            for (i in 0 until view.childCount) {
                refreshTextClocks(view.getChildAt(i), onlyIfEmpty)
            }
        }
    }
}

@Composable
fun AxQuickSettingsDate(
    viewModel: ShadeHeaderViewModel,
    modifier: Modifier = Modifier,
    textSize: Float = AX_DATE_TEXT_SIZE,
) {
    val context = LocalContext.current
    AxHeaderDate(
        longerDateText = viewModel.longerDateText,
        shorterDateText = viewModel.shorterDateText,
        textColor = ShadeHeader.Colors.textColor,
        textSize = textSize,
        modifier =
            modifier.miuiQsHeaderMotion().clickable {
                try {
                    val intent =
                        Intent.makeMainSelectorActivity(
                            Intent.ACTION_MAIN,
                            Intent.CATEGORY_APP_CALENDAR,
                        ).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                    context.startActivity(intent)
                } catch (_: Exception) {}
            },
    )
}

@Composable
private fun AxHeaderClock(
    onClick: () -> Unit,
    textColor: Color,
    modifier: Modifier = Modifier,
    textSize: Float = AX_CLOCK_TEXT_SIZE,
    bold: Boolean = false,
) {
    val configuration = LocalConfiguration.current
    key(configuration.densityDpi, configuration.fontScale) {
        AndroidView(
            factory = { context ->
                val clockEndPadding =
                    context.resources.getDimensionPixelSize(
                        R.dimen.status_bar_clock_end_padding
                    )
                ClockView(
                        ContextThemeWrapper(context, R.style.Theme_SystemUI_QuickSettings_Header),
                        null,
                    )
                    .apply {
                        isSingleLine = true
                        setIncludeFontPadding(!bold)
                        setUseBoundsForWidth(true)
                        setShiftDrawingOffsetForStartOverhang(true)
                        textDirection = View.TEXT_DIRECTION_LOCALE
                        gravity = Gravity.START or Gravity.CENTER_VERTICAL
                        setTypeface(typeface, Typeface.NORMAL)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize)
                        setPaddingRelative(0, 0, clockEndPadding, 0)
                    }
            },
            update = { view ->
                val argb = textColor.toArgb()
                if (view.currentTextColor != argb) {
                    view.setTextColor(argb)
                }
                if (view.includeFontPadding != !bold) {
                    view.includeFontPadding = !bold
                }
                val targetStyle = if (bold) Typeface.BOLD else Typeface.NORMAL
                if (view.typeface?.style != targetStyle) {
                    view.setTypeface(view.typeface, targetStyle)
                }
                val targetSizePx =
                    TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_SP,
                        textSize,
                        view.resources.displayMetrics,
                    )
                if (kotlin.math.abs(view.textSize - targetSizePx) > 0.5f) {
                    view.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize)
                }
            },
            modifier = modifier.wrapContentWidth().clickable(onClick = onClick),
        )
    }
}

@Composable
private fun AxHeaderDate(
    longerDateText: String,
    shorterDateText: String,
    textColor: Color,
    modifier: Modifier = Modifier,
    textSize: Float = AX_DATE_TEXT_SIZE,
) {
    val textStyle =
        MaterialTheme.typography.bodyLarge.copy(
            fontSize = textSize.sp,
            platformStyle = PlatformTextStyle(includeFontPadding = true),
        )
    Layout(
        contents =
            listOf(
                {
                    Text(
                        text = longerDateText,
                        style = textStyle,
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                    )
                },
                {
                    Text(
                        text = shorterDateText,
                        style = textStyle,
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                    )
                },
            ),
        modifier = modifier,
    ) { measurables, constraints ->
        val longer = measurables[0][0]
        val shorter = measurables[1][0]
        val intrinsicHeight =
            if (constraints.hasBoundedHeight) constraints.maxHeight else Constraints.Infinity
        val longerFits = longer.maxIntrinsicWidth(intrinsicHeight) <= constraints.maxWidth
        val shorterFits = shorter.maxIntrinsicWidth(intrinsicHeight) <= constraints.maxWidth
        val selected = if (longerFits) longer else shorter
        val selectedConstraints =
            if (!longerFits && !shorterFits) {
                constraints.copy(minWidth = 0, minHeight = 0)
            } else {
                constraints.copy(
                    minWidth = 0,
                    maxWidth = Constraints.Infinity,
                    minHeight = 0,
                    maxHeight = Constraints.Infinity,
                )
            }
        val placeable = selected.measure(selectedConstraints)
        layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }
}

private const val AX_CLOCK_TEXT_SIZE = 30f
private const val AX_DATE_TEXT_SIZE = 18f

object AxQuickSettingsLayoutDefaults {
    const val PORTRAIT_SIDE_PADDING_FRACTION = AxQsLayoutPadding.PORTRAIT_SIDE_FRACTION
    const val LANDSCAPE_SIDE_PADDING_FRACTION = AxQsLayoutPadding.LANDSCAPE_SIDE_FRACTION
    val LandscapeGridSpacing = 16.dp
    val LandscapeSplitGridSpacing = AxQsLayoutPadding.LANDSCAPE_SPLIT_GRID_SPACING_DP.dp
    val LandscapeHeaderContentSpacing = 8.dp
    val LandscapeHeaderHeight: Dp
        @Composable get() = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
}

@Composable
private fun AxCutoutAwareShadeHeader(
    statusBarHeightPx: Int,
    modifier: Modifier = Modifier,
    startContent: @Composable () -> Unit,
    endContent: @Composable () -> Unit,
) {
    val cutoutProvider = LocalDisplayCutout.current
    Layout(
        modifier = modifier.sysuiResTag(ShadeHeader.TestTags.Root),
        contents = listOf(startContent, endContent),
    ) { measurables, constraints ->
        val cutout = cutoutProvider()

        val cutoutWidth = cutout.width
        val cutoutHeight = cutout.height
        val cutoutTop = cutout.top
        val cutoutLocation = when {
            layoutDirection == LayoutDirection.Rtl && cutout.location == CutoutLocation.LEFT ->
                CutoutLocation.RIGHT
            layoutDirection == LayoutDirection.Rtl && cutout.location == CutoutLocation.RIGHT ->
                CutoutLocation.LEFT
            else -> cutout.location
        }

        check(constraints.hasBoundedWidth)
        check(measurables.size == 2)
        check(measurables[0].size == 1)
        check(measurables[1].size == 1)

        val screenWidth = constraints.maxWidth
        val height = max(cutoutHeight + (cutoutTop * 2), statusBarHeightPx)
        val sideWidth = (screenWidth - cutoutWidth) / 2
        val contentMaxWidth =
            when (cutoutLocation) {
                CutoutLocation.CENTER -> sideWidth
                CutoutLocation.NONE,
                CutoutLocation.LEFT,
                CutoutLocation.RIGHT -> (screenWidth - cutoutWidth) / 2
            }
        val childConstraints =
            Constraints(
                minWidth = 0,
                maxWidth = contentMaxWidth.coerceAtLeast(0),
                minHeight = height,
                maxHeight = Constraints.Infinity,
            )

        val startMeasurable = measurables[0][0]
        val endMeasurable = measurables[1][0]

        val startPlaceable = startMeasurable.measure(childConstraints)
        val endPlaceable = endMeasurable.measure(childConstraints)

        val layoutHeight = max(height, max(startPlaceable.height, endPlaceable.height))

        layout(screenWidth, layoutHeight) {
            when (cutoutLocation) {
                CutoutLocation.NONE,
                CutoutLocation.RIGHT -> {
                    startPlaceable.placeRelative(x = 0, y = 0)
                    endPlaceable.placeRelative(
                        x = screenWidth - cutoutWidth - endPlaceable.width,
                        y = 0,
                    )
                }
                CutoutLocation.CENTER -> {
                    startPlaceable.placeRelative(x = 0, y = 0)
                    endPlaceable.placeRelative(
                        x = sideWidth + cutoutWidth + sideWidth - endPlaceable.width,
                        y = 0,
                    )
                }
                CutoutLocation.LEFT -> {
                    startPlaceable.placeRelative(x = cutoutWidth, y = 0)
                    endPlaceable.placeRelative(x = screenWidth - endPlaceable.width, y = 0)
                }
            }
        }
    }
}

@Composable
private fun AxBatteryInfo(
    viewModel: ShadeHeaderViewModel,
    showIcon: Boolean,
    useExpandedFormat: Boolean,
    modifier: Modifier = Modifier,
    isHighlighted: Boolean = false,
    textColor: Color = ShadeHeader.Colors.textColor,
    iconTint: Color? = null,
    iconBackgroundColor: Color? = null,
    onClick: (() -> Unit)? = null,
) {
    val batteryModifier =
        if (onClick != null) {
            modifier.miuiQsHeaderMotion().clickable(onClick = onClick)
        } else {
            modifier.miuiQsHeaderMotion()
        }
    val batteryViewModel =
        rememberViewModel(traceName = "AxBatteryInfo") {
            viewModel.batteryViewModelFactory.create()
        }

    DuoStatusTransition(
        duo = if (NewStatusBarIcons.isEnabled) null else viewModel.duoStatus,
        modifier = batteryModifier,
    ) { duo ->
        if (NewStatusBarIcons.isEnabled || duo != null) {
            val useDarkTheme = iconTint?.let { it.luminance() > 0.5f }
            val staticAreaDark =
                remember(useDarkTheme) {
                    useDarkTheme?.let { isDarkTheme -> IsAreaDark { isDarkTheme } }
                }
            BatteryWithEstimate(
                viewModel = batteryViewModel,
                isDarkProvider = { staticAreaDark ?: viewModel.isShadeAreaDark },
                showIcon = showIcon,
                showEstimate = useExpandedFormat,
                textColor = textColor,
                modifier = Modifier.sysuiResTag(ShadeHeader.TestTags.BatteryTestTag),
                pinnedDuo = duo,
            )
        } else {
            AxBatteryIconLegacy(
                createBatteryMeterViewController = viewModel.createBatteryMeterViewController,
                useExpandedFormat = useExpandedFormat,
                modifier = Modifier.sysuiResTag(ShadeHeader.TestTags.BatteryTestTag),
                isHighlighted = isHighlighted,
                foregroundColor = iconTint,
                backgroundColor = iconBackgroundColor,
            )
        }
    }
}

@Composable
private fun AxBatteryIconLegacy(
    createBatteryMeterViewController: (ViewGroup, StatusBarLocation) -> BatteryMeterViewController,
    useExpandedFormat: Boolean,
    modifier: Modifier = Modifier,
    isHighlighted: Boolean = false,
    foregroundColor: Color? = null,
    backgroundColor: Color? = null,
) {
    NewStatusBarIcons.assertInLegacyMode()

    val localContext = LocalContext.current
    val configuration = LocalConfiguration.current
    val (primaryColor, inverseColor) =
        remember(localContext, configuration) {
            val themedContext =
                ContextThemeWrapper(localContext, R.style.Theme_SystemUI_QuickSettings_Header)
            Utils.getColorAttrDefaultColor(themedContext, android.R.attr.textColorPrimary) to
                Utils.getColorAttrDefaultColor(
                    themedContext,
                    android.R.attr.textColorPrimaryInverse,
                )
        }
    val foregroundColorArgb = foregroundColor?.toArgb() ?: primaryColor
    val backgroundColorArgb = backgroundColor?.toArgb() ?: inverseColor
    val singleToneColorArgb =
        foregroundColor?.toArgb() ?: if (isHighlighted) inverseColor else primaryColor

    AndroidView(
        factory = { context ->
            val batteryIcon = BatteryMeterView(context, null)
            batteryIcon.setPercentShowMode(BatteryMeterView.MODE_ON)
            batteryIcon.updateColors(foregroundColorArgb, backgroundColorArgb, singleToneColorArgb)

            val batteryMaterViewController =
                createBatteryMeterViewController(batteryIcon, StatusBarLocation.QS)
            batteryMaterViewController.init()
            batteryMaterViewController.ignoreTunerUpdates()

            batteryIcon
        },
        update = { batteryIcon ->
            batteryIcon.updateColors(
                foregroundColorArgb,
                backgroundColorArgb,
                singleToneColorArgb,
            )
        },
        modifier = modifier,
    )
}
