/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.featurepods.info.ui.viewmodel

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.runtime.getValue
import com.android.internal.util.lunaris.OmniJawsClient
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.lifecycle.Hydrator
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.settings.UserTracker
import com.android.systemui.statusbar.featurepods.info.data.DailyInfoSource
import com.android.systemui.statusbar.featurepods.info.data.WeatherInfo
import com.android.systemui.statusbar.featurepods.info.data.WeatherInfoSource
import com.android.systemui.statusbar.featurepods.info.shared.model.InfoModel
import com.android.systemui.statusbar.featurepods.popups.shared.DynamicIslandFeatureSettings
import com.android.systemui.statusbar.featurepods.popups.ui.model.ColorsModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipId
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupChipModel
import com.android.systemui.statusbar.featurepods.popups.ui.model.PopupContentModel
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class InfoPopupChipsViewModel
@AssistedInject
constructor(
    @Application private val context: Context,
    private val weatherSource: WeatherInfoSource,
    private val dailySource: DailyInfoSource,
    private val activityStarter: ActivityStarter,
    private val userTracker: UserTracker,
) : ExclusiveActivatable() {
    private val hydrator = Hydrator("InfoPopupChipsViewModel")

    private val dismissedAlerts = MutableStateFlow(emptySet<String>())

    private val users: Flow<Int> = conflatedCallbackFlow {
        val callback =
            object : UserTracker.Callback {
                override fun onUserChanged(newUser: Int, userContext: Context) {
                    dismissedAlerts.value = emptySet()
                    trySend(newUser)
                }
            }
        userTracker.addCallback(callback, context.mainExecutor)
        trySend(userTracker.userId)
        awaitClose { userTracker.removeCallback(callback) }
    }

    val chips: List<PopupChipModel.Shown> by
        hydrator.hydratedStateOf(
            traceName = "infoChips",
            initialValue = emptyList(),
            source =
                users.flatMapLatest {
                    DynamicIslandFeatureSettings.observeDynamicIslandEnabled(context)
                        .flatMapLatest { enabled -> if (enabled) infos() else flowOf(emptyList()) }
                        .distinctUntilChanged()
                        .map { infos -> infos.map(::toChip) }
                },
        )

    private fun enabled(key: String): Flow<Boolean> =
        DynamicIslandFeatureSettings.observeDynamicIslandFeatureEnabled(
                context,
                key,
                defaultValue = false,
            )
            .distinctUntilChanged()

    private fun <T : InfoModel> whenEnabled(key: String, source: () -> Flow<T>): Flow<T?> =
        enabled(key).flatMapLatest { enabled ->
            if (enabled) source().map<T, T?> { it }.onStart { emit(null) } else flowOf(null)
        }

    private fun weather(): Flow<WeatherInfo> =
        combine(
                enabled(DynamicIslandFeatureSettings.WEATHER),
                enabled(DynamicIslandFeatureSettings.WEATHER_ALERTS),
            ) { weather, alerts ->
                weather to alerts
            }
            .flatMapLatest { (weather, alerts) ->
                if (!weather && !alerts) flowOf(WeatherInfo())
                else
                    weatherSource
                        .observe()
                        .map { info ->
                            WeatherInfo(
                                info.weather.takeIf { weather },
                                if (alerts) info.alerts else emptyList(),
                            )
                        }
                        .onStart { emit(WeatherInfo()) }
            }

    private fun infos(): Flow<List<InfoModel>> =
        combine(
            weather(),
            whenEnabled(DynamicIslandFeatureSettings.CALENDAR, dailySource::calendar),
            whenEnabled(DynamicIslandFeatureSettings.STEPS, dailySource::steps),
            dismissedAlerts,
        ) { weather, calendar, steps, dismissed ->
            weather.alerts.filterNot { it.alertId in dismissed } +
                listOfNotNull(weather.weather, calendar, steps)
        }

    private fun toChip(info: InfoModel): PopupChipModel.Shown {
        val text =
            when (info) {
                is InfoModel.Weather -> "${info.temperature}°"
                is InfoModel.WeatherAlert -> info.title
                is InfoModel.Calendar ->
                    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(info.today)
                is InfoModel.Steps -> NumberFormat.getIntegerInstance().format(info.count)
            }
        val description =
            when (info) {
                is InfoModel.Weather -> listOf(text, info.condition).joinToString(" ")
                is InfoModel.Steps ->
                    context.getString(
                        R.string.dynamic_island_steps_count,
                        text,
                    )
                else -> text
            }
        val isAlert = info is InfoModel.WeatherAlert
        return PopupChipModel.Shown(
            chipId = PopupChipId.Info(info.id),
            icons = emptyList(),
            chipText = text,
            colors = ColorsModel.DynamicIsland,
            contentDescription = description,
            autoPopupRequest = 1L.takeIf { isAlert },
            autoPopupDurationMs = 0L,
            popupContent =
                PopupContentModel.Info(
                    model = info,
                    onOpen =
                        when (info) {
                            is InfoModel.Weather,
                            is InfoModel.WeatherAlert -> ::openWeather
                            is InfoModel.Calendar -> ::openCalendar
                            is InfoModel.Steps -> null
                        },
                    onDismissAlert =
                        (info as? InfoModel.WeatherAlert)?.let { alert ->
                            { dismissedAlerts.update { it + alert.alertId } }
                        },
                ),
        )
    }

    private fun openWeather() =
        launch(
            Intent(Intent.ACTION_MAIN)
                .setClassName(
                    OmniJawsClient.SERVICE_PACKAGE,
                    "${OmniJawsClient.SERVICE_PACKAGE}.WeatherActivity",
                )
        )

    private fun openCalendar() =
        launch(
            Intent(
                Intent.ACTION_VIEW,
                CalendarContract.CONTENT_URI.buildUpon()
                    .appendPath("time")
                    .also { ContentUris.appendId(it, System.currentTimeMillis()) }
                    .build(),
            )
        )

    private fun launch(intent: Intent) =
        activityStarter.postStartActivityDismissingKeyguard(
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            0,
        )

    override suspend fun onActivated(): Nothing = hydrator.activate()

    @AssistedFactory
    interface Factory {
        fun create(): InfoPopupChipsViewModel
    }
}
