/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.featurepods.info.data

import android.content.Context
import android.content.IntentFilter
import android.os.UserHandle
import com.android.internal.util.lunaris.OmniJawsClient
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.settings.UserTracker
import com.android.systemui.statusbar.featurepods.info.shared.model.InfoModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext

data class WeatherInfo(
    val weather: InfoModel.Weather? = null,
    val alerts: List<InfoModel.WeatherAlert> = emptyList(),
)

class WeatherInfoSource
@Inject
constructor(
    @Application private val context: Context,
    @Background private val bgDispatcher: CoroutineDispatcher,
    private val broadcastDispatcher: BroadcastDispatcher,
    private val userTracker: UserTracker,
) {
    private class Snapshot(
        val day: LocalDate,
        val weather: InfoModel.Weather?,
        val alerts: List<OmniJawsClient.WeatherAlert>,
    )

    fun observe(): Flow<WeatherInfo> =
        flow {
                val client = OmniJawsClient()
                var snapshot: Snapshot? = null
                val updates =
                    merge(
                            userContentChanges(
                                context,
                                broadcastDispatcher,
                                userTracker,
                                OmniJawsClient.WEATHER_URI,
                                OmniJawsClient.ALERTS_URI,
                                OmniJawsClient.SETTINGS_URI,
                            ),
                            broadcastDispatcher.broadcastFlow(
                                IntentFilter(OmniJawsClient.WEATHER_UPDATE),
                                user = UserHandle.ALL,
                            ),
                        )
                        .conflate()
                        .map { true }
                merge(
                        updates,
                        minuteTicks(broadcastDispatcher).map { false },
                    )
                    .collect { changed ->
                        val current =
                            snapshot?.takeIf { !changed && it.day == LocalDate.now() }
                                ?: withContext(bgDispatcher) { query(client) }
                        snapshot = current
                        emit(WeatherInfo(current.weather, visibleAlerts(current.alerts)))
                    }
            }
            .distinctUntilChanged()

    private fun visibleAlerts(
        alerts: List<OmniJawsClient.WeatherAlert>
    ): List<InfoModel.WeatherAlert> {
        val now = System.currentTimeMillis()
        return alerts
            .filter { it.isVisible(now) }
            .sortedByDescending { it.severity }
            .take(MAX_ALERTS)
            .map {
                InfoModel.WeatherAlert(
                    alertId = it.id,
                    title = it.title,
                    description = it.description.orEmpty(),
                    isSevere = it.severity >= SEVERITY_SEVERE,
                    source = it.source?.takeIf { source -> it.official && source.isNotBlank() },
                )
            }
    }

    private fun query(client: OmniJawsClient): Snapshot {
        val userContext = userTracker.userContext
        val today = LocalDate.now()
        client.queryWeather(userContext)
        val info = client.weatherInfo
        return Snapshot(
            day = today,
            weather = info?.let { toModel(client, userContext, it, today) },
            alerts = info?.alerts.orEmpty(),
        )
    }

    private fun toModel(
        client: OmniJawsClient,
        userContext: Context,
        info: OmniJawsClient.WeatherInfo,
        today: LocalDate,
    ): InfoModel.Weather? {
        val temperature = info.temp?.takeIf { it != "-" } ?: return null
        val days =
            info.forecasts
                .orEmpty()
                .mapNotNull { day ->
                    runCatching { LocalDate.parse(day.date) }.getOrNull()?.let { it to day }
                }
                .filter { (date, _) -> !date.isBefore(today) }
        val current = days.firstOrNull { (date, _) -> date == today }?.second
        val weekday = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
        return InfoModel.Weather(
            temperature = temperature,
            condition = info.condition.orEmpty(),
            low = current?.low,
            high = current?.high,
            feelsLike = info.feelsLike.takeIf { it.isFinite() }?.roundToInt()?.toString(),
            icon = client.getWeatherConditionImage(userContext, info.conditionCode),
            forecast =
                days
                    .filter { (date, _) -> date != today }
                    .take(FORECAST_DAYS)
                    .map { (date, day) ->
                        InfoModel.Weather.Day(
                            label = weekday.format(date),
                            low = day.low.orEmpty(),
                            high = day.high.orEmpty(),
                            icon = client.getWeatherConditionImage(userContext, day.conditionCode),
                        )
                    },
        )
    }

    private companion object {
        const val MAX_ALERTS = 3
        const val FORECAST_DAYS = 4
        const val SEVERITY_SEVERE = 3
    }
}
