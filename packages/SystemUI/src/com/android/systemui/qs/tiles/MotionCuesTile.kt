/*
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.tiles

import android.content.Intent
import android.hardware.Sensor
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.Tile
import android.widget.Switch
import com.android.internal.logging.MetricsLogger
import com.android.systemui.animation.Expandable
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.plugins.qs.QSTile.BooleanState
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.qs.QSHost
import com.android.systemui.qs.QsEventLogger
import com.android.systemui.qs.UserSettingObserver
import com.android.systemui.qs.logging.QSLogger
import com.android.systemui.qs.tileimpl.QSTileImpl
import com.android.systemui.res.R
import com.android.systemui.settings.UserTracker
import com.android.systemui.util.sensors.AsyncSensorManager
import com.android.systemui.util.settings.SystemSettings
import javax.inject.Inject

class MotionCuesTile
@Inject
constructor(
    host: QSHost,
    uiEventLogger: QsEventLogger,
    @Background backgroundLooper: Looper,
    @Main mainHandler: Handler,
    falsingManager: FalsingManager,
    metricsLogger: MetricsLogger,
    statusBarStateController: StatusBarStateController,
    activityStarter: ActivityStarter,
    qsLogger: QSLogger,
    systemSettings: SystemSettings,
    userTracker: UserTracker,
    private val sensorManager: AsyncSensorManager,
) :
    QSTileImpl<BooleanState>(
        host,
        uiEventLogger,
        backgroundLooper,
        mainHandler,
        falsingManager,
        metricsLogger,
        statusBarStateController,
        activityStarter,
        qsLogger,
    ) {

    private val setting =
        object :
            UserSettingObserver(
                systemSettings,
                mHandler,
                Settings.System.MOTION_CUES_ENABLED,
                userTracker.userId,
            ) {
            override fun handleValueChanged(value: Int, observedChange: Boolean) {
                handleRefreshState(value)
            }
        }

    override fun isAvailable(): Boolean =
        sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY) != null &&
            sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) != null

    override fun newTileState(): BooleanState = BooleanState()

    override fun handleSetListening(listening: Boolean) {
        super.handleSetListening(listening)
        setting.setListening(listening)
    }

    override fun handleDestroy() {
        super.handleDestroy()
        setting.setListening(false)
    }

    override fun handleUserSwitch(newUserId: Int) {
        setting.setUserId(newUserId)
        handleRefreshState(setting.value)
    }

    override fun handleClick(expandable: Expandable?) {
        setting.value = if (setting.value == 0) 1 else 0
    }

    override fun getLongClickIntent(): Intent = Intent("android.settings.MOTION_CUES_SETTINGS")

    override fun getTileLabel(): CharSequence =
        mContext.getString(R.string.quick_settings_motion_cues_label)

    override fun handleUpdateState(state: BooleanState, arg: Any?) {
        val enabled = (arg as? Int ?: setting.value) != 0
        state.value = enabled
        state.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        state.icon = maybeLoadResourceIcon(R.drawable.ic_qs_motion_cues)
        state.label = tileLabel
        state.contentDescription = state.label
        state.expandedAccessibilityClassName = Switch::class.java.name
    }

    override fun getMetricsCategory(): Int = MetricsLogger.VIEW_UNKNOWN

    companion object {
        const val TILE_SPEC = "motion_cues"
    }
}
