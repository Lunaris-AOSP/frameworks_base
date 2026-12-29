/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.duo.ui.composable

import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import com.android.systemui.common.ui.compose.load
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.pipeline.battery.shared.ui.BatteryColors
import com.android.systemui.statusbar.pipeline.battery.shared.ui.BatteryGlyph
import com.android.systemui.statusbar.pipeline.battery.ui.viewmodel.BatteryViewModel
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoBatteryState
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoConnection
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoStatusModel
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoStyle
import com.android.systemui.statusbar.pipeline.duo.ui.viewmodel.DuoStatusViewModel
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

@Composable
fun DuoStatusIcon(
    viewModel: BatteryViewModel,
    duo: DuoStatusModel,
    isDarkProvider: () -> IsAreaDark,
    modifier: Modifier = Modifier,
) {
    var bounds by remember { mutableStateOf(Rect()) }
    val context = LocalContext.current
    val height =
        with(LocalDensity.current) { BatteryViewModel.getDuoStatusHeight(context).toDp() }
    val viewportWidth =
        when (duo.style) {
            DuoStyle.Ring -> VIEWPORT_HEIGHT
            DuoStyle.Pill -> Pill.WIDTH
        }

    val textMeasurer = rememberTextMeasurer()
    val fontFamily = MaterialTheme.typography.labelMedium.fontFamily
    val textStyle =
        remember(fontFamily) { TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Bold) }
    val connectionPainter =
        when (duo.connection) {
            DuoConnection.Ethernet -> painterResource(R.drawable.stat_sys_ethernet_fully)
            DuoConnection.Airplane ->
                painterResource(com.android.internal.R.drawable.ic_qs_airplane)
            else -> null
        }
    val batteryDescription = viewModel.contentDescription.load()

    Canvas(
        modifier =
            modifier
                .size(width = height * (viewportWidth / VIEWPORT_HEIGHT), height = height)
                .sysuiResTag(BatteryViewModel.TEST_TAG)
                .onLayoutRectChanged { relativeLayoutBounds ->
                    bounds =
                        with(relativeLayoutBounds.boundsInScreen) { Rect(left, top, right, bottom) }
                },
        contentDescription =
            listOfNotNull(batteryDescription, duo.networkDescription).joinToString(),
    ) {
        val isDark = isDarkProvider().isDarkTheme(bounds)
        val foreground =
            with(viewModel.colorProfile) { if (isDark) dark.attribution else light.attribution }
        val painter =
            DuoPainter(
                scope = this,
                unit = size.height / VIEWPORT_HEIGHT,
                foreground = foreground,
                textMeasurer = textMeasurer,
                textStyle = textStyle,
                connectionPainter = connectionPainter,
            )
        when (duo.style) {
            DuoStyle.Ring -> painter.drawRing(duo)
            DuoStyle.Pill -> painter.drawPill(duo, isDark)
        }
    }
}

private const val VIEWPORT_HEIGHT = 24f

private const val UNLIT_ALPHA = 0.28f

private const val CAP_HEIGHT_RATIO = 0.71f

private object Ring {
    const val STROKE = 2.1f
    const val RADIUS = 10.8f
    const val START_ANGLE = 140f
    const val SWEEP_ANGLE = 260f
    const val DOT_RADIUS = 1.15f
    const val FIRST_DOT_ANGLE = 118.5f
    const val DOT_ANGLE_STEP = 19f
    const val LABEL_WIDTH = 14f
    const val LABEL_HEIGHT = 6.4f
    const val GLYPH_SIZE = 11.5f
}

private object Pill {
    const val WIDTH = 68f
    const val BACKGROUND_ALPHA = 0.5f
    const val CONNECTION_X = 14f
    const val LABEL_WIDTH = 15f
    const val LABEL_HEIGHT = 7f
    const val GLYPH_SIZE = 12f
    const val FIRST_DOT_X = 27.5f
    const val DOT_STEP = 4.6f
    const val DOT_RADIUS = 1.45f
    const val RING_X = 55.5f
    const val RING_RADIUS = 7.4f
    const val RING_STROKE = 2f
    const val LEVEL_WIDTH = 9.6f
    const val LEVEL_HEIGHT = 5f
    const val BOLT_SIZE = 8f

    val DarkBackground = Color(0xFF3A4152)
    val LightBackground = Color(0xFFC3C9D6)
    val Accent = Color(0xFF22B4E6)
}

private class DuoPainter(
    private val scope: DrawScope,
    private val unit: Float,
    private val foreground: Color,
    private val textMeasurer: TextMeasurer,
    private val textStyle: TextStyle,
    private val connectionPainter: Painter?,
) {
    private val unlit = foreground.copy(alpha = foreground.alpha * UNLIT_ALPHA)

    fun drawRing(duo: DuoStatusModel) {
        val center = Offset(VIEWPORT_HEIGHT / 2f, VIEWPORT_HEIGHT / 2f)
        drawBatteryArc(
            center = center,
            radius = Ring.RADIUS,
            stroke = Ring.STROKE,
            startAngle = Ring.START_ANGLE,
            sweepAngle = Ring.SWEEP_ANGLE,
            level = duo.batteryLevel,
            color = duo.batteryState.color(normal = foreground),
        )

        repeat(DuoStatusModel.MAX_SIGNAL_DOTS) { index ->
            val angle =
                Math.toRadians((Ring.FIRST_DOT_ANGLE - index * Ring.DOT_ANGLE_STEP).toDouble())
            val dotCenter =
                Offset(
                    center.x + Ring.RADIUS * cos(angle).toFloat(),
                    center.y + Ring.RADIUS * sin(angle).toFloat(),
                )
            if (duo.signalDots == null) {
                drawCircle(
                    foreground.copy(alpha = foreground.alpha * 0.55f),
                    dotCenter,
                    Ring.DOT_RADIUS - 0.2f,
                    stroke = 0.4f,
                )
            } else {
                drawCircle(
                    if (index < duo.signalDots) foreground else unlit,
                    dotCenter,
                    Ring.DOT_RADIUS,
                )
            }
        }

        if (duo.isConnectionVisible) {
            drawConnection(
                connection = duo.connection,
                center = center,
                glyphSize = Ring.GLYPH_SIZE,
                labelWidth = Ring.LABEL_WIDTH,
                labelHeight = Ring.LABEL_HEIGHT,
            )
        } else {
            drawBolt(center, Ring.GLYPH_SIZE)
        }
    }

    fun drawPill(duo: DuoStatusModel, isDark: Boolean) {
        scope.drawRoundRect(
            color = if (isDark) Pill.DarkBackground else Pill.LightBackground,
            alpha = Pill.BACKGROUND_ALPHA,
            cornerRadius = CornerRadius(scope.size.height / 2f),
        )

        val centerY = VIEWPORT_HEIGHT / 2f
        drawConnection(
            connection = duo.connection,
            center = Offset(Pill.CONNECTION_X.mirrored(), centerY),
            glyphSize = Pill.GLYPH_SIZE,
            labelWidth = Pill.LABEL_WIDTH,
            labelHeight = Pill.LABEL_HEIGHT,
        )

        repeat(DuoStatusModel.MAX_SIGNAL_DOTS) { index ->
            drawCircle(
                if (index < (duo.signalDots ?: 0)) foreground else unlit,
                Offset((Pill.FIRST_DOT_X + index * Pill.DOT_STEP).mirrored(), centerY),
                Pill.DOT_RADIUS,
            )
        }

        val ringCenter = Offset(Pill.RING_X.mirrored(), centerY)
        val isTinted = foreground != Color.White && foreground != Color.Black
        drawBatteryArc(
            center = ringCenter,
            radius = Pill.RING_RADIUS,
            stroke = Pill.RING_STROKE,
            startAngle = -90f,
            sweepAngle = 360f,
            level = duo.batteryLevel,
            color = duo.batteryState.color(normal = if (isTinted) foreground else Pill.Accent),
        )
        when (duo.batteryState) {
            DuoBatteryState.Charging -> drawBolt(ringCenter, Pill.BOLT_SIZE)
            DuoBatteryState.Normal ->
                duo.batteryLevel?.let {
                    drawLabel(it.toString(), ringCenter, Pill.LEVEL_WIDTH, Pill.LEVEL_HEIGHT)
                }
            DuoBatteryState.Low,
            DuoBatteryState.PowerSave -> {}
        }
    }

    private fun drawBatteryArc(
        center: Offset,
        radius: Float,
        stroke: Float,
        startAngle: Float,
        sweepAngle: Float,
        level: Int?,
        color: Color,
    ) {
        drawArc(unlit, center, radius, stroke, startAngle, sweepAngle)
        if (level != null && level > 0) {
            drawArc(color, center, radius, stroke, startAngle, sweepAngle * level / 100f)
        }
    }

    private fun drawConnection(
        connection: DuoConnection,
        center: Offset,
        glyphSize: Float,
        labelWidth: Float,
        labelHeight: Float,
    ) {
        when (connection) {
            is DuoConnection.Wifi ->
                drawWifi(connection.level, isValidated = connection.isValidated, center, glyphSize)
            is DuoConnection.Mobile -> drawLabel(connection.label, center, labelWidth, labelHeight)
            DuoConnection.Sos ->
                drawLabel(DuoStatusViewModel.SOS_LABEL, center, labelWidth, labelHeight)
            DuoConnection.Ethernet,
            DuoConnection.Airplane -> drawConnectionPainter(center, glyphSize)
            DuoConnection.Disconnected -> drawDisconnected(center, glyphSize)
        }
    }

    private fun drawWifi(level: Int, isValidated: Boolean, center: Offset, width: Float) {
        val litSegments = (level * 3 + 3) / 4
        drawWifiFan(litSegments, center, width)
        if (!isValidated) {
            val s = width / WIFI_WIDTH
            val x = center.x + 5f * s
            drawLine(
                foreground,
                Offset(x, center.y + 0.6f * s),
                Offset(x, center.y + 2.4f * s),
                stroke = 1.4f * s,
            )
            drawCircle(foreground, Offset(x, center.y + 4.6f * s), radius = 0.8f * s)
        }
    }

    private fun drawWifiFan(litSegments: Int, center: Offset, width: Float) {
        val s = width / WIFI_WIDTH
        val origin = Offset(center.x, center.y + 3.2f * s)
        fun color(segment: Int) = if (litSegments >= segment) foreground else unlit

        drawCircle(color(1), origin, radius = 1.4f * s)
        drawArc(color(2), origin, radius = 3.7f * s, stroke = 1.7f * s, -135f, 90f)
        drawArc(color(3), origin, radius = 7f * s, stroke = 1.7f * s, -135f, 90f)
    }

    private fun drawDisconnected(center: Offset, width: Float) {
        drawWifiFan(litSegments = 0, center, width)
        val s = width / WIFI_WIDTH
        drawLine(
            foreground,
            Offset(center.x - 4.2f * s, center.y - 4.2f * s),
            Offset(center.x + 4.2f * s, center.y + 4.2f * s),
            stroke = 1.5f * s,
        )
    }

    private fun drawBolt(center: Offset, size: Float) {
        val bolt = BatteryGlyph.Bolt
        val glyphScale = size * unit / bolt.height
        scope.withTransform({
            translate(
                center.x * unit - bolt.width * glyphScale / 2f,
                center.y * unit - bolt.height * glyphScale / 2f,
            )
            scale(glyphScale, glyphScale, pivot = Offset.Zero)
        }) {
            drawPath(bolt.path, foreground)
        }
    }

    private fun drawConnectionPainter(center: Offset, size: Float) {
        val painter = connectionPainter ?: return
        val intrinsic = painter.intrinsicSize
        val fit = size * unit / maxOf(intrinsic.width, intrinsic.height)
        val fitted = Size(intrinsic.width * fit, intrinsic.height * fit)
        scope.translate(
            center.x * unit - fitted.width / 2f,
            center.y * unit - fitted.height / 2f,
        ) {
            with(painter) { draw(fitted, colorFilter = ColorFilter.tint(foreground)) }
        }
    }

    private fun drawLabel(text: String, center: Offset, width: Float, height: Float) {
        val capHeight = height * unit
        val layout =
            textMeasurer.measure(
                text = text,
                style =
                    textStyle.copy(fontSize = with(scope) { (capHeight / CAP_HEIGHT_RATIO).toSp() }),
                softWrap = false,
                maxLines = 1,
            )
        val pivot = Offset(center.x * unit, center.y * unit)
        scope.scale(min(1f, width * unit / layout.size.width), pivot) {
            drawText(
                layout,
                color = foreground,
                topLeft =
                    Offset(
                        pivot.x - layout.size.width / 2f,
                        pivot.y + capHeight / 2f - layout.firstBaseline,
                    ),
            )
        }
    }

    private fun drawArc(
        color: Color,
        center: Offset,
        radius: Float,
        stroke: Float,
        startAngle: Float,
        sweepAngle: Float,
    ) {
        scope.drawArc(
            color = color,
            startAngle = startAngle,
            sweepAngle = sweepAngle,
            useCenter = false,
            topLeft = Offset((center.x - radius) * unit, (center.y - radius) * unit),
            size = Size(2 * radius * unit, 2 * radius * unit),
            style = Stroke(width = stroke * unit, cap = StrokeCap.Round),
        )
    }

    private fun drawCircle(color: Color, center: Offset, radius: Float, stroke: Float? = null) {
        scope.drawCircle(
            color = color,
            radius = radius * unit,
            center = center * unit,
            style =
                if (stroke == null) {
                    Fill
                } else {
                    Stroke(stroke * unit)
                },
        )
    }

    private fun drawLine(color: Color, start: Offset, end: Offset, stroke: Float) {
        scope.drawLine(
            color = color,
            start = start * unit,
            end = end * unit,
            strokeWidth = stroke * unit,
            cap = StrokeCap.Round,
        )
    }

    private fun Float.mirrored(): Float =
        if (scope.layoutDirection == LayoutDirection.Rtl) Pill.WIDTH - this else this

    private fun DuoBatteryState.color(normal: Color): Color =
        when (this) {
            DuoBatteryState.Normal -> normal
            DuoBatteryState.Low -> BatteryColors.DarkTheme.Error.fill
            DuoBatteryState.PowerSave -> BatteryColors.DarkTheme.PowerSave.fill
            DuoBatteryState.Charging -> BatteryColors.DarkTheme.Charging.fill
        }

    private companion object {
        const val WIFI_WIDTH = 11.6f
    }
}
