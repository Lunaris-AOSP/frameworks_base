/* SPDX-License-Identifier: GPL-3.0-only */
package org.lunaris.extrainfowidgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.text.format.DateFormat
import android.text.format.Formatter
import java.text.NumberFormat

data class InfoWeather(
    val temperature: String? = null,
    val condition: String? = null,
    val conditionCode: Int = -1,
    val icon: Drawable? = null,
)

data class InfoBluetooth(
    val name: String? = null,
    val enabled: Boolean = true,
    val connected: Boolean = false,
    val battery: Int? = null,
    val charging: Boolean = false,
    val image: Bitmap? = null,
)

enum class InfoDuoBatteryState {
    NORMAL,
    LOW,
    POWER_SAVE,
    CHARGING,
}

sealed interface InfoDuoConnection {
    data class Wifi(val level: Int, val isValidated: Boolean = true) : InfoDuoConnection

    data class Mobile(val label: String) : InfoDuoConnection

    data object Ethernet : InfoDuoConnection

    data object Airplane : InfoDuoConnection

    data object Sos : InfoDuoConnection

    data object Disconnected : InfoDuoConnection
}

data class InfoDuoStatus(
    val batteryLevel: Int? = null,
    val batteryState: InfoDuoBatteryState = InfoDuoBatteryState.NORMAL,
    val connection: InfoDuoConnection = InfoDuoConnection.Disconnected,
    val signalDots: Int? = null,
    val bluetoothEnabled: Boolean = false,
    val bluetoothConnected: Boolean = false,
    val description: String = "",
)

data class InfoData(
    val battery: Int? = null,
    val charging: Boolean = false,
    val steps: Int? = null,
    val usage: Long? = null,
    val alarm: Long? = null,
    val alarmText: String? = null,
    val mediaTitle: String? = null,
    val mediaArtist: String? = null,
    val playing: Boolean = false,
    val art: Bitmap? = null,
    val notifications: Int? = null,
    val eventTitle: String? = null,
    val eventTime: String? = null,
    val tiles: Map<String, Int> = emptyMap(),
    val weather: InfoWeather? = null,
    val bluetooth: InfoBluetooth? = null,
    val lyrics: Boolean = false,
    val lyricLine: String? = null,
    val lyricNext: String? = null,
    val cpu: Int? = null,
    val ram: Int? = null,
    val temperature: Int? = null,
    val duo: InfoDuoStatus? = null,
) {
    fun tile(name: String) =
        if (name == "MEDIA") {
            if (playing) 1 else 0
        } else tiles[name] ?: 0

    fun text(context: Context, type: String, format: String): String =
        when (type) {
            "TEXT" -> format
            "BATTERY_LEVEL" -> battery?.let { "$it%" } ?: "—"
            "CPU_USAGE" -> cpu?.let { "$it%" } ?: "—"
            "RAM_USAGE" -> ram?.let { "$it%" } ?: "—"
            "DEVICE_TEMPERATURE" -> temperature?.let { "$it°C" } ?: "—"
            "STEPS" -> steps?.let { NumberFormat.getIntegerInstance().format(it) } ?: "—"
            "DATA_USAGE" -> usage?.let { Formatter.formatShortFileSize(context, it) } ?: "—"
            "ALARM_TIME" ->
                alarmText
                    ?: alarm?.let { DateFormat.getTimeFormat(context).format(it) }
                    ?: context.getString(R.string.extra_info_no_alarm)
            "CHARGE_STATUS" ->
                context.getString(
                    when {
                        charging && battery == 100 -> R.string.extra_info_charged
                        charging -> R.string.extra_info_charging
                        else -> R.string.extra_info_not_charging
                    }
                )
            "MEDIA_TITLE" -> mediaTitle ?: context.getString(R.string.extra_info_no_media)
            "MEDIA_ARTIST" -> mediaArtist.orEmpty()
            "NOTIFICATION_COUNT" -> notifications?.toString() ?: "—"
            "EVENT_TITLE" -> eventTitle ?: context.getString(R.string.extra_info_no_events)
            "EVENT_TIME" -> eventTime.orEmpty()
            "LYRIC_LINE" ->
                if (!lyrics) context.getString(R.string.extra_info_no_lyrics)
                else lyricLine?.takeIf(String::isNotBlank) ?: "\u266A"
            "LYRIC_NEXT" -> if (lyrics) lyricNext.orEmpty() else ""
            "WEATHER_TEMPERATURE" -> weather?.temperature ?: "—"
            "WEATHER_ICON" ->
                if (weather == null) context.getString(R.string.extra_info_weather_unavailable)
                else weather.condition.orEmpty()
            "BT_DEVICE_NAME" ->
                bluetooth?.name?.takeIf(String::isNotBlank)
                    ?: context.getString(R.string.extra_info_bt_no_device)
            "BT_DEVICE_STATUS" -> {
                val device = bluetooth ?: InfoBluetooth()
                val level = device.battery?.let { "$it%" }
                when {
                    !device.enabled -> context.getString(R.string.extra_info_bt_off)
                    !device.connected -> context.getString(R.string.extra_info_bt_not_connected)
                    device.charging && level != null ->
                        context.getString(R.string.extra_info_bt_charging_level, level)
                    device.charging -> context.getString(R.string.extra_info_charging)
                    level != null ->
                        context.getString(R.string.extra_info_bt_connected_level, level)
                    else -> context.getString(R.string.extra_info_bt_connected)
                }
            }
            "BATTERY_ICON" -> {
                val index = (((battery ?: 100).coerceIn(0, 100) * 7 + 50) / 100)
                (if (charging) CHARGING else BATTERY)[index].toString()
            }
            "ALARM_ICON" -> "\uE855"
            "CHARGE_ICON" -> "\uEA0B"
            "MEDIA_ICON" -> if (playing) "\uE1B8" else "\uE405"
            "NOTIFICATION_ICON" -> "\uE7F7"
            "EVENT_ICON" -> "\uE878"
            else -> ""
        }

    fun idle(type: String): Boolean =
        when (type) {
            "ALARM_TIME", "ALARM_ICON" -> alarm == null && alarmText == null
            "CHARGE_STATUS", "CHARGE_ICON" -> !charging
            "MEDIA_TITLE", "MEDIA_ARTIST", "MEDIA_ICON", "MEDIA_ART" -> mediaTitle == null
            "NOTIFICATION_COUNT", "NOTIFICATION_ICON" -> (notifications ?: 0) == 0
            "EVENT_TITLE", "EVENT_TIME", "EVENT_ICON" -> eventTitle == null
            "LYRIC_LINE", "LYRIC_NEXT" -> !lyrics
            else -> false
        }

    fun glyph(tile: String): String {
        val on = tile(tile) != 0
        return when (tile) {
            "WIFI" -> if (on) "\uE63E" else "\uE648"
            "BLUETOOTH" -> if (on) "\uE1A7" else "\uE1A9"
            "FLASHLIGHT" -> if (on) "\uF00B" else "\uF00A"
            "MOBILE_DATA" -> if (on) "\uE202" else "\uF034"
            "HOTSPOT" -> if (on) "\uE1E2" else "\uF087"
            "RINGER" ->
                when (tile(tile)) {
                    2 -> "\uF2CB"
                    1 -> "\uE7F7"
                    else -> "\uE7F6"
                }
            "DND" -> if (on) "\uF08F" else "\uF08E"
            "MEDIA" -> if (playing) "\uE034" else "\uE037"
            "MEDIA_PREVIOUS" -> "\uE045"
            "MEDIA_NEXT" -> "\uE044"
            else -> ""
        }
    }

    companion object {
        private val BATTERY =
            charArrayOf(
                '\uEBDC',
                '\uF09C',
                '\uF09D',
                '\uF09E',
                '\uF09F',
                '\uF0A0',
                '\uF0A1',
                '\uE1A5',
            )
        private val CHARGING =
            charArrayOf(
                '\uF0A2',
                '\uF0A2',
                '\uF0A3',
                '\uF0A4',
                '\uF0A5',
                '\uF0A6',
                '\uF0A7',
                '\uE1A3',
            )
        val SAMPLE =
            InfoData(
                battery = 76,
                charging = true,
                steps = 6240,
                usage = 2_684_354_560,
                alarm = 1_799_456_400_000,
                mediaTitle = "Morning light",
                mediaArtist = "Your music",
                playing = true,
                notifications = 3,
                eventTitle = "Next event",
                eventTime = "10:30",
                tiles = mapOf("WIFI" to 1, "BLUETOOTH" to 1, "MOBILE_DATA" to 1, "RINGER" to 1),
                weather = InfoWeather(temperature = "23°C", condition = "Clear", conditionCode = 32),
                bluetooth =
                    InfoBluetooth(
                        name = "Wireless earbuds",
                        connected = true,
                        battery = 80,
                        charging = true,
                    ),
                lyrics = true,
                lyricLine = "Here comes the morning light",
                lyricNext = "Waking up the city lights",
                cpu = 42,
                ram = 64,
                temperature = 32,
                duo =
                    InfoDuoStatus(
                        batteryLevel = 76,
                        batteryState = InfoDuoBatteryState.CHARGING,
                        connection = InfoDuoConnection.Wifi(level = 4, isValidated = true),
                        signalDots = 3,
                        bluetoothEnabled = true,
                        bluetoothConnected = true,
                    ),
            )
    }
}
