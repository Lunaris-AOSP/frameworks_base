/*
 * SPDX-FileCopyrightText: 2026 kenway214
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.powerinsight;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.BatteryStatsManager;
import android.os.BatteryUsageStats;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UidBatteryConsumer;
import android.os.UserHandle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.AtomicFile;
import android.util.Slog;
import android.util.Xml;

import com.android.internal.os.IPowerInsightService;
import com.android.internal.os.PowerInsightAppUsage;
import com.android.internal.os.PowerInsightFlowSample;
import com.android.internal.os.PowerInsightHistoryBucket;
import com.android.internal.os.PowerInsightStats;
import com.android.internal.os.PowerProfile;
import com.android.internal.util.DumpUtils;
import com.android.server.SystemService;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlSerializer;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class PowerInsightService extends SystemService {
    private static final String TAG = "PowerInsightService";
    private static final boolean DEBUG = false;

    private static final String STATS_FILE = "/data/system/power_insight_stats.xml";
    private static final String NOTIF_CHANNEL_ID = "power_insight";
    private static final String ALARM_CHANNEL_ID = "power_insight_alarm";
    private static final int NOTIF_ID = 1001;
    private static final int ALARM_NOTIF_ID = 1002;

    private static final int MAX_FLOW_SAMPLES = 1440;
    private static final int MAX_HISTORY_BUCKETS = 24;
    private static final long FLOW_SAMPLE_INTERVAL_MS = 2000L;
    private static final long DISK_SAVE_INTERVAL_MS = 5 * 60 * 1000L;
    private static final long ALARM_REPEAT_INTERVAL_MS = 5 * 60 * 1000L;
    private static final long ALARM_RINGTONE_MAX_DURATION_MS = 5000L;
    private static final int MIN_MONITOR_INTERVAL_MS = 1000;
    private static final int MAX_MONITOR_INTERVAL_MS = 300000;
    private static final int DEFAULT_MONITOR_INTERVAL = 10000;
    private static final int DEFAULT_CAPACITY_MAH = 5000;
    private static final int MIN_PROFILE_CAPACITY_MAH = 1000;

    private static final String KEY_ENABLED = "power_insight_enabled";
    private static final String KEY_NOTIF_ENABLED = "power_insight_notif_enabled";
    private static final String KEY_AUTO_RESET_LEVEL_ENABLED = "power_insight_auto_reset_level_enabled";
    private static final String KEY_AUTO_RESET_LEVEL = "power_insight_auto_reset_level";
    private static final String KEY_RESET_ON_PLUGGED = "power_insight_reset_on_plugged";
    private static final String KEY_RESET_ON_REBOOT = "power_insight_reset_on_reboot";
    private static final String KEY_MONITOR_INTERVAL = "power_insight_monitor_interval";
    private static final String KEY_BATTERY_ALARM_ENABLED = "power_insight_battery_alarm_enabled";
    private static final String KEY_BATTERY_LOW_THRESHOLD = "power_insight_battery_low_threshold";
    private static final String KEY_BATTERY_HIGH_THRESHOLD = "power_insight_battery_high_threshold";
    private static final String KEY_ALARM_FREQUENCY = "power_insight_alarm_frequency";
    private static final String KEY_FULL_CHARGE_ALARM_ENABLED = "power_insight_full_charge_alarm_enabled";
    private static final String KEY_BATTERY_ALARM_SOUND = "power_insight_battery_alarm_sound";
    private static final String KEY_BATTERY_ALARM_VIBRATE = "power_insight_battery_alarm_vibrate";

    private static final String[] POWER_SUPPLY_DIRS = {
        "/sys/class/power_supply/battery/",
        "/sys/class/power_supply/bms/",
        "/sys/class/power_supply/BAT0/"
    };

    private static final int MSG_MONITOR = 1;
    private static final int MSG_INIT = 2;
    private static final int MSG_RESET = 3;
    private static final int MSG_ALARM_REPEAT = 4;
    private static final int MSG_STOP_RINGTONE = 5;
    private static final int MSG_SETTINGS_CHANGED = 6;

    private final Context mContext;
    private final PowerManager mPowerManager;
    private final AtomicFile mAtomicFile;
    private final BatteryCurrentReader mBatteryCurrentReader;
    private final Handler mHandler;
    private final BinderService mBinderService = new BinderService();
    private final Object mLock = new Object();
    private final Map<String, String> mSysfsPathCache = new HashMap<>();

    private final Deque<PowerInsightFlowSample> mFlowSamples = new ArrayDeque<>(MAX_FLOW_SAMPLES + 1);
    private final List<PowerInsightHistoryBucket> mHistoryBuckets = new ArrayList<>();

    private boolean mNotifChannelCreated;
    private boolean mInitialized;
    private boolean mWasEnabled;
    private int mCachedChargeFullDesign;
    private volatile int mCachedProfileCapacityMah = -1;
    private volatile int mCachedTotalCapacityMah = DEFAULT_CAPACITY_MAH;

    private long mLastFlowSampleTime;
    private long mLastDiskSaveTime;
    private long mLastHistoryUpdate;
    private long mLastHistoryEpochHour = -1;

    private int mLastBatteryLevel = -1;
    private int mLastLevel;
    private int mLastStatus = -1;
    private int mLastPlugged;
    private String mLastHealth = "Unknown";
    private int mLastIntentVoltageMv;
    private int mLastIntentTempTenths;
    private int mLastIntentCycleCount;

    private long mScreenOnTime;
    private long mScreenOffTime;
    private long mDeepSleepTime;
    private int mBatteryDrainOn;
    private int mBatteryDrainOff;
    private long mLastScreenToggleTime;
    private long mBootDeepSleepAtLastCheck;

    private long mChargingStartTime;
    private long mChargingEndTime;
    private int mChargingStartLevel = -1;
    private int mChargingEndLevel = -1;
    private int mChargingPeakLevel = -1;
    private long mChargingScreenOnTime;
    private int mChargingScreenOnLevelCharged;
    private int mChargingScreenOnMahCharged;
    private long mChargingScreenOffTime;
    private int mChargingScreenOffLevelCharged;
    private int mChargingScreenOffMahCharged;
    private long mLastChargingScreenToggleTime;

    private boolean mIsScreenOn;
    private boolean mIsCharging;
    private boolean mIsBatteryFull;
    private boolean mIsPlugged;

    private int mMinCurrent = Integer.MAX_VALUE;
    private int mMaxCurrent = Integer.MIN_VALUE;
    private long mTotalCurrent;
    private int mSampleCount;

    private int mLastAlarmNotifiedLevel = -1;
    private long mLastAlarmNotifiedTime;
    private boolean mFullChargeAlarmTriggered;
    private Ringtone mActiveRingtone;

    public PowerInsightService(Context context) {
        super(context);
        mContext = context;
        mPowerManager = context.getSystemService(PowerManager.class);
        mAtomicFile = new AtomicFile(new File(STATS_FILE));
        mBatteryCurrentReader = new BatteryCurrentReader(
                this::readFrameworkCurrentMicroamps,
                context.getResources().getInteger(
                        com.android.internal.R.integer.config_powerInsightCurrentDivisor));

        HandlerThread thread = new HandlerThread(TAG);
        thread.start();
        mHandler = new PowerInsightHandler(thread.getLooper());
    }

    @Override
    public void onStart() {
        publishBinderService(Context.POWER_INSIGHT_SERVICE, mBinderService);
    }

    @Override
    public void onBootPhase(int phase) {
        if (phase == PHASE_BOOT_COMPLETED) {
            mHandler.sendEmptyMessage(MSG_INIT);
        }
    }

    private void initOnHandler() {
        if (mInitialized) return;
        mInitialized = true;

        long now = SystemClock.elapsedRealtime();
        long wallNow = System.currentTimeMillis();

        synchronized (mLock) {
            mIsScreenOn = mPowerManager != null && mPowerManager.isInteractive();
            mLastScreenToggleTime = now;
            mLastChargingScreenToggleTime = now;
            mLastHistoryUpdate = now;
            mBootDeepSleepAtLastCheck = getSystemDeepSleepTimeSafe();
            mLastDiskSaveTime = wallNow;
        }

        loadStats();

        if (getResetOnReboot()) {
            resetStatsInternal("Reboot reset", false);
        }

        Intent stickyBattery = mContext.registerReceiver(
                null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (stickyBattery != null) {
            seedInitialBatteryState(stickyBattery, now);
        }

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_REBOOT);
        filter.addAction(Intent.ACTION_SHUTDOWN);

        mContext.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                handleBroadcast(intent);
            }
        }, filter, null, mHandler);

        SettingsObserver observer = new SettingsObserver(mHandler);
        mContext.getContentResolver().registerContentObserver(
                Settings.System.getUriFor(KEY_ENABLED), false, observer, UserHandle.USER_ALL);
        mContext.getContentResolver().registerContentObserver(
                Settings.System.getUriFor(KEY_NOTIF_ENABLED), false, observer, UserHandle.USER_ALL);
        mContext.getContentResolver().registerContentObserver(
                Settings.System.getUriFor(KEY_MONITOR_INTERVAL), false, observer, UserHandle.USER_ALL);

        boolean enabled = isEnabled();
        mWasEnabled = enabled;
        boolean screenOn;
        synchronized (mLock) {
            screenOn = mIsScreenOn;
        }
        if (enabled) {
            if (screenOn) {
                scheduleMonitor(0);
            }
            if (isNotificationEnabled()) {
                updateNotification(buildStatsSnapshot(false));
            }
        }
        Slog.i(TAG, "PowerInsight init done. enabled=" + enabled
                + " notif=" + isNotificationEnabled());
    }

    private void seedInitialBatteryState(Intent intent, long now) {
        int level = extractBatteryLevel(intent);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        boolean isPlugged = plugged != 0;
        boolean isBatteryFull = status == BatteryManager.BATTERY_STATUS_FULL;
        boolean isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || isBatteryFull;

        synchronized (mLock) {
            mIsPlugged = isPlugged;
            mIsCharging = isCharging;
            mIsBatteryFull = isBatteryFull;
            if (level >= 0) {
                mLastBatteryLevel = level;
                mLastLevel = level;
                if (isCharging && mChargingStartTime == 0) {
                    mChargingStartTime = System.currentTimeMillis();
                    mChargingStartLevel = level;
                    mChargingEndLevel = level;
                    mChargingPeakLevel = level;
                    mChargingEndTime = isBatteryFull ? mChargingStartTime : 0;
                } else if (isCharging && mChargingPeakLevel < level) {
                    mChargingPeakLevel = level;
                }
            }
            mLastStatus = status;
            mLastPlugged = plugged;
            mLastHealth = readBatteryHealth(intent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1));
            mLastIntentVoltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            mLastIntentTempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
            mLastIntentCycleCount = intent.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, 0);
            mLastScreenToggleTime = now;
            mLastChargingScreenToggleTime = now;
            mBootDeepSleepAtLastCheck = getSystemDeepSleepTimeSafe();
        }
    }

    private int extractBatteryLevel(Intent intent) {
        int rawLevel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (rawLevel < 0 || scale <= 0) return -1;
        int pct = (scale == 100) ? rawLevel : Math.round(rawLevel * 100f / scale);
        return clampInt(pct, 0, 100);
    }

    private void flushDischargeTimeLocked(long now) {
        long delta = now - mLastScreenToggleTime;
        if (delta > 0 && !mIsCharging && !mIsPlugged) {
            if (mIsScreenOn) {
                mScreenOnTime += delta;
            } else {
                mScreenOffTime += delta;
            }
        }
        mLastScreenToggleTime = now;
    }

    private void flushChargingTimeLocked(long now) {
        long delta = now - mLastChargingScreenToggleTime;
        if (delta > 0 && mIsCharging && !mIsBatteryFull) {
            if (mIsScreenOn) {
                mChargingScreenOnTime += delta;
            } else {
                mChargingScreenOffTime += delta;
            }
        }
        mLastChargingScreenToggleTime = now;
    }

    private void updateDeepSleepDeltaLocked() {
        long currentBootDeepSleep = getSystemDeepSleepTimeSafe();
        long deltaDeepSleep = currentBootDeepSleep - mBootDeepSleepAtLastCheck;
        if (deltaDeepSleep > 0 && !mIsCharging && !mIsPlugged) {
            mDeepSleepTime += deltaDeepSleep;
        }
        mBootDeepSleepAtLastCheck = currentBootDeepSleep;
    }

    private void handleBroadcast(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        long now = SystemClock.elapsedRealtime();
        long wallNow = System.currentTimeMillis();
        boolean enabled = isEnabled();

        if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
            int level = extractBatteryLevel(intent);
            int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            int healthExtra = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1);
            int voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            int tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
            int cycleCountExtra = intent.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, 0);

            boolean isPlugged = plugged != 0;
            boolean isBatteryFull = status == BatteryManager.BATTERY_STATUS_FULL;
            boolean isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || isBatteryFull;

            if (!enabled) {
                synchronized (mLock) {
                    mIsPlugged = isPlugged;
                    mIsCharging = isCharging;
                    mIsBatteryFull = isBatteryFull;
                    if (level >= 0) {
                        mLastBatteryLevel = level;
                        mLastLevel = level;
                    }
                    mLastStatus = status;
                    mLastPlugged = plugged;
                    mLastHealth = readBatteryHealth(healthExtra);
                    mLastIntentVoltageMv = voltageMv;
                    mLastIntentTempTenths = tempTenths;
                    mLastIntentCycleCount = cycleCountExtra;
                    mLastScreenToggleTime = now;
                    mLastChargingScreenToggleTime = now;
                    mBootDeepSleepAtLastCheck = getSystemDeepSleepTimeSafe();
                }
                return;
            }

            boolean shouldResetPlugged = false;
            boolean shouldResetAutoLevel = false;
            int autoResetTarget = getAutoResetLevel();
            boolean resetOnPluggedEnabled = getResetOnPlugged();
            boolean autoResetLevelEnabled = getAutoResetLevelEnabled();
            int totalCap = isCharging && level >= 0 ? getTotalCapacityMah() : mCachedTotalCapacityMah;

            synchronized (mLock) {
                boolean wasPlugged = mIsPlugged;
                boolean wasCharging = mIsCharging;
                boolean wasFull = mIsBatteryFull;

                flushDischargeTimeLocked(now);
                flushChargingTimeLocked(now);
                updateDeepSleepDeltaLocked();

                if (isCharging != wasCharging) {
                    if (isCharging) {
                        mChargingStartTime = wallNow;
                        mChargingEndTime = isBatteryFull ? wallNow : 0;
                        mChargingStartLevel = level;
                        mChargingEndLevel = level;
                        mChargingPeakLevel = level;
                        mChargingScreenOnTime = 0;
                        mChargingScreenOffTime = 0;
                        mChargingScreenOnLevelCharged = 0;
                        mChargingScreenOnMahCharged = 0;
                        mChargingScreenOffLevelCharged = 0;
                        mChargingScreenOffMahCharged = 0;
                        mLastChargingScreenToggleTime = now;
                    } else {
                        if (mChargingEndTime == 0) {
                            mChargingEndTime = wallNow;
                        }
                        if (level >= 0) {
                            mChargingEndLevel = level;
                        }
                    }
                } else if (isCharging && isBatteryFull && !wasFull) {
                    mChargingEndTime = wallNow;
                } else if (isCharging && !isBatteryFull && wasFull) {
                    mChargingEndTime = 0;
                    mLastChargingScreenToggleTime = now;
                }

                mIsPlugged = isPlugged;
                mIsCharging = isCharging;
                mIsBatteryFull = isBatteryFull;

                if (level >= 0) {
                    if (mIsCharging) {
                        mChargingEndLevel = level;
                        int baseLevel = mChargingPeakLevel != -1 ? mChargingPeakLevel : mLastBatteryLevel;
                        if (baseLevel != -1 && level > baseLevel) {
                            int levelDiff = level - baseLevel;
                            int mahDiff = Math.round(levelDiff * totalCap / 100f);
                            if (mIsScreenOn) {
                                mChargingScreenOnLevelCharged += levelDiff;
                                mChargingScreenOnMahCharged += mahDiff;
                            } else {
                                mChargingScreenOffLevelCharged += levelDiff;
                                mChargingScreenOffMahCharged += mahDiff;
                            }
                            mChargingPeakLevel = level;
                        }
                    } else if (!mIsPlugged && mLastBatteryLevel != -1 && level < mLastBatteryLevel) {
                        int drain = mLastBatteryLevel - level;
                        if (mIsScreenOn) {
                            mBatteryDrainOn += drain;
                        } else {
                            mBatteryDrainOff += drain;
                        }
                        updateHistoryDrainLocked(wallNow, drain);
                    }

                    if (!wasPlugged && isPlugged && resetOnPluggedEnabled) {
                        shouldResetPlugged = true;
                    }
                    if (autoResetLevelEnabled && mLastBatteryLevel != -1
                            && level >= autoResetTarget && mLastBatteryLevel < autoResetTarget) {
                        shouldResetAutoLevel = true;
                    }

                    mLastBatteryLevel = level;
                    mLastLevel = level;
                }

                mLastStatus = status;
                mLastPlugged = plugged;
                mLastHealth = readBatteryHealth(healthExtra);
                mLastIntentVoltageMv = voltageMv;
                mLastIntentTempTenths = tempTenths;
                mLastIntentCycleCount = cycleCountExtra;
            }

            if (shouldResetPlugged) {
                resetStatsInternal("Plugged in reset", true);
            } else if (shouldResetAutoLevel) {
                resetStatsInternal("Battery level reset (" + autoResetTarget + "%)", true);
            }

            if (level >= 0) {
                checkBatteryAlarms(level, isCharging, isPlugged);
            }

            PowerInsightStats snapshot = buildStatsSnapshot(true);
            if (isNotificationEnabled()) {
                updateNotification(snapshot);
            }
        } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
            synchronized (mLock) {
                if (enabled) {
                    flushDischargeTimeLocked(now);
                    flushChargingTimeLocked(now);
                    updateDeepSleepDeltaLocked();
                } else {
                    mLastScreenToggleTime = now;
                    mLastChargingScreenToggleTime = now;
                    mBootDeepSleepAtLastCheck = getSystemDeepSleepTimeSafe();
                }
                mIsScreenOn = true;
                mLastHistoryUpdate = now;
            }
            if (enabled) {
                scheduleMonitor(0);
            }
        } else if (Intent.ACTION_SCREEN_OFF.equals(action)) {
            synchronized (mLock) {
                if (enabled) {
                    flushDischargeTimeLocked(now);
                    flushChargingTimeLocked(now);
                    updateHistorySotLocked(wallNow, now);
                    updateDeepSleepDeltaLocked();
                } else {
                    mLastScreenToggleTime = now;
                    mLastChargingScreenToggleTime = now;
                    mBootDeepSleepAtLastCheck = getSystemDeepSleepTimeSafe();
                }
                mIsScreenOn = false;
                mLastHistoryUpdate = now;
            }
            mHandler.removeMessages(MSG_MONITOR);
            if (enabled) {
                saveStats();
            }
        } else if (Intent.ACTION_REBOOT.equals(action) || Intent.ACTION_SHUTDOWN.equals(action)) {
            if (!enabled) return;
            synchronized (mLock) {
                flushDischargeTimeLocked(now);
                flushChargingTimeLocked(now);
                if (mIsScreenOn) {
                    updateHistorySotLocked(wallNow, now);
                }
                updateDeepSleepDeltaLocked();
                if (mIsCharging) {
                    mChargingEndTime = wallNow;
                }
            }
            saveStats();
        }
    }

    private PowerInsightStats buildStatsSnapshot(boolean recordCurrentSample) {
        int currentNow = mBatteryCurrentReader.readCurrentMa();
        int voltage = readBatteryVoltageMv();
        int temp = readBatteryTempTenths();
        int cycleCount = readBatteryCycleCount();
        int chargeFull = readBatteryInt("charge_full");
        int chargeDesign = readChargeFullDesign();
        int chargeCounter = readBatteryInt("charge_counter");
        if (chargeCounter <= 0) {
            chargeCounter = readBatteryInt("charge_now");
        }

        boolean isMicroAh = chargeDesign > 20000 || chargeFull > 20000 || chargeCounter > 20000;
        if (isMicroAh) {
            if (chargeFull > 0) chargeFull /= 1000;
            if (chargeDesign > 0) chargeDesign /= 1000;
            if (chargeCounter > 0) chargeCounter /= 1000;
        }
        if (chargeDesign <= 0 && chargeFull <= 0) chargeDesign = getProfileCapacityMah();
        if (chargeCounter <= 0) chargeCounter = readFrameworkChargeCounterMah();

        boolean enabled = isEnabled();
        boolean notifEnabled = isNotificationEnabled();
        int monitorInterval = getMonitorInterval();
        boolean autoResetLevelEnabled = getAutoResetLevelEnabled();
        int autoResetLevel = getAutoResetLevel();
        boolean resetOnPlugged = getResetOnPlugged();
        boolean resetOnReboot = getResetOnReboot();
        boolean batteryAlarmEnabled = isBatteryAlarmEnabled();
        int batteryLowThreshold = getBatteryLowThreshold();
        int batteryHighThreshold = getBatteryHighThreshold();
        int alarmFrequency = getAlarmFrequency();
        boolean fullChargeAlarmEnabled = isFullChargeAlarmEnabled();
        String batteryAlarmSound = getBatteryAlarmSound();
        boolean batteryAlarmVibrate = isBatteryAlarmVibrate();

        long now = SystemClock.elapsedRealtime();
        long wallNow = System.currentTimeMillis();

        PowerInsightStats stats = new PowerInsightStats();
        synchronized (mLock) {
            stats.level = mLastLevel;
            stats.isCharging = mIsCharging;
            stats.status = mLastStatus;
            stats.plugged = mLastPlugged;
            stats.health = mLastHealth;

            if (voltage <= 0) voltage = mLastIntentVoltageMv;
            if (temp == 0) temp = mLastIntentTempTenths;
            if (cycleCount <= 0) cycleCount = mLastIntentCycleCount;

            long screenDelta = enabled ? Math.max(0, now - mLastScreenToggleTime) : 0;
            boolean discharging = !mIsCharging && !mIsPlugged;
            stats.screenOnTime = mScreenOnTime + (mIsScreenOn && discharging ? screenDelta : 0);
            stats.screenOffTime = mScreenOffTime + (!mIsScreenOn && discharging ? screenDelta : 0);

            if (enabled) {
                updateDeepSleepDeltaLocked();
            }
            stats.deepSleepTime = Math.min(mDeepSleepTime, stats.screenOffTime);
            stats.awakeTime = Math.max(0, stats.screenOffTime - stats.deepSleepTime);

            stats.batteryDrainScreenOn = mBatteryDrainOn;
            stats.batteryDrainScreenOff = mBatteryDrainOff;

            float hoursOn = stats.screenOnTime / 3600000f;
            float hoursOff = stats.screenOffTime / 3600000f;
            stats.activeDrainRate = hoursOn > 0.01f ? mBatteryDrainOn / hoursOn : 0f;
            stats.idleDrainRate = hoursOff > 0.01f ? mBatteryDrainOff / hoursOff : 0f;

            stats.currentNow = currentNow;
            stats.voltage = voltage;
            stats.temp = temp;
            stats.cycleCount = cycleCount;

            float cycleHealth = clampFloat(100f - ((stats.cycleCount / 800f) * 20f), 0f, 100f);
            stats.cycleHealth = cycleHealth;

            if (chargeDesign > 0 && chargeFull > 0) {
                stats.totalCapacity = chargeDesign;
                stats.currentCapacity = chargeFull;
                stats.capacityHealth = clampFloat((float) chargeFull * 100f / chargeDesign, 0f, 100f);
                stats.healthPercent = clampFloat((stats.capacityHealth * 0.7f) + (cycleHealth * 0.3f), 0f, 100f);
            } else {
                stats.totalCapacity = chargeFull > 0 ? chargeFull
                        : (chargeDesign > 0 ? chargeDesign : DEFAULT_CAPACITY_MAH);
                stats.currentCapacity = chargeCounter > 0 && stats.level >= 20
                        ? Math.min(stats.totalCapacity, Math.round(chargeCounter * 100f / stats.level))
                        : stats.totalCapacity;
                stats.capacityHealth = 100f;
                stats.healthPercent = stats.cycleCount > 0 ? cycleHealth : 100f;
            }

            if (stats.totalCapacity <= 0) stats.totalCapacity = DEFAULT_CAPACITY_MAH;
            if (stats.currentCapacity <= 0) stats.currentCapacity = stats.totalCapacity;
            if (stats.healthPercent <= 0f || Float.isNaN(stats.healthPercent)) {
                stats.healthPercent = 100f;
            }

            stats.isNotificationEnabled = notifEnabled;
            stats.monitorInterval = monitorInterval;
            stats.isAutoResetLevelEnabled = autoResetLevelEnabled;
            stats.autoResetLevel = autoResetLevel;
            stats.isResetOnPlugged = resetOnPlugged;
            stats.isResetOnReboot = resetOnReboot;
            stats.isBatteryAlarmEnabled = batteryAlarmEnabled;
            stats.batteryLowThreshold = batteryLowThreshold;
            stats.batteryHighThreshold = batteryHighThreshold;
            stats.alarmFrequency = alarmFrequency;
            stats.isFullChargeAlarmEnabled = fullChargeAlarmEnabled;
            stats.batteryAlarmSound = batteryAlarmSound;
            stats.isBatteryAlarmVibrate = batteryAlarmVibrate;

            long chargingDelta = enabled ? Math.max(0, now - mLastChargingScreenToggleTime) : 0;
            boolean activelyCharging = mIsCharging && !mIsBatteryFull;
            long curChargingScreenOn = mChargingScreenOnTime
                    + (activelyCharging && mIsScreenOn ? chargingDelta : 0);
            long curChargingScreenOff = mChargingScreenOffTime
                    + (activelyCharging && !mIsScreenOn ? chargingDelta : 0);

            stats.chargingStartTime = mChargingStartTime;
            stats.chargingEndTime = (mIsCharging && mChargingEndTime == 0) ? wallNow : mChargingEndTime;
            stats.chargingScreenOnTime = curChargingScreenOn;
            stats.chargingScreenOffTime = curChargingScreenOff;
            stats.chargingDurationTime = curChargingScreenOn + curChargingScreenOff;

            stats.chargingScreenOnLevelCharged = mChargingScreenOnLevelCharged;
            stats.chargingScreenOnMahCharged = mChargingScreenOnMahCharged;
            stats.chargingScreenOffLevelCharged = mChargingScreenOffLevelCharged;
            stats.chargingScreenOffMahCharged = mChargingScreenOffMahCharged;

            stats.chargingLevelCharged = mChargingScreenOnLevelCharged + mChargingScreenOffLevelCharged;
            stats.chargingMahCharged = mChargingScreenOnMahCharged + mChargingScreenOffMahCharged;

            float chargingHours = stats.chargingDurationTime / 3600000f;
            float chargingOnHours = stats.chargingScreenOnTime / 3600000f;
            float chargingOffHours = stats.chargingScreenOffTime / 3600000f;

            stats.chargingRatePercentPerHour = chargingHours > 0.01f
                    ? stats.chargingLevelCharged / chargingHours : 0f;
            stats.chargingScreenOnRatePercentPerHour = chargingOnHours > 0.01f
                    ? stats.chargingScreenOnLevelCharged / chargingOnHours : 0f;
            stats.chargingScreenOffRatePercentPerHour = chargingOffHours > 0.01f
                    ? stats.chargingScreenOffLevelCharged / chargingOffHours : 0f;

            if (recordCurrentSample && currentNow != 0) {
                if (currentNow < mMinCurrent) mMinCurrent = currentNow;
                if (currentNow > mMaxCurrent) mMaxCurrent = currentNow;
                mTotalCurrent += currentNow;
                mSampleCount++;
            }

            stats.minCurrent = mMinCurrent == Integer.MAX_VALUE ? 0 : mMinCurrent;
            stats.maxCurrent = mMaxCurrent == Integer.MIN_VALUE ? 0 : mMaxCurrent;
            stats.avgCurrent = mSampleCount > 0 ? (int) (mTotalCurrent / mSampleCount) : 0;
            stats.powerWatts = (Math.abs((long) stats.currentNow) * (long) Math.max(0, stats.voltage)) / 1000000f;
        }
        return stats;
    }

    private void monitor() {
        if (!isEnabled()) return;
        boolean interactive;
        synchronized (mLock) {
            interactive = mIsScreenOn;
        }
        if (!interactive) return;

        long wallNow = System.currentTimeMillis();
        long elapsedNow = SystemClock.elapsedRealtime();
        boolean shouldSample = (wallNow - mLastFlowSampleTime >= FLOW_SAMPLE_INTERVAL_MS);
        PowerInsightStats snapshot = buildStatsSnapshot(shouldSample);

        if (shouldSample) {
            synchronized (mLock) {
                addFlowSampleLocked(new PowerInsightFlowSample(
                        wallNow, snapshot.currentNow, snapshot.isCharging));
                updateHistorySotLocked(wallNow, elapsedNow);
            }
            mLastFlowSampleTime = wallNow;

            if (wallNow - mLastDiskSaveTime >= DISK_SAVE_INTERVAL_MS) {
                saveStats();
                mLastDiskSaveTime = wallNow;
            }
        }

        if (isNotificationEnabled()) {
            updateNotification(snapshot);
        }
        scheduleMonitor(getMonitorInterval());
    }

    private void scheduleMonitor(long delayMs) {
        mHandler.removeMessages(MSG_MONITOR);
        if (delayMs <= 0) {
            mHandler.sendEmptyMessage(MSG_MONITOR);
        } else {
            mHandler.sendEmptyMessageDelayed(MSG_MONITOR, delayMs);
        }
    }

    private void addFlowSampleLocked(PowerInsightFlowSample sample) {
        mFlowSamples.addLast(sample);
        while (mFlowSamples.size() > MAX_FLOW_SAMPLES) {
            mFlowSamples.pollFirst();
        }
    }

    private PowerInsightHistoryBucket ensureHistoryBucketLocked(long wallNow) {
        long epochHour = wallNow / 3600000L;
        if (!mHistoryBuckets.isEmpty() && mLastHistoryEpochHour == epochHour) {
            return mHistoryBuckets.get(mHistoryBuckets.size() - 1);
        }
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(wallNow);
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        PowerInsightHistoryBucket bucket = new PowerInsightHistoryBucket(hour);
        mHistoryBuckets.add(bucket);
        while (mHistoryBuckets.size() > MAX_HISTORY_BUCKETS) {
            mHistoryBuckets.remove(0);
        }
        mLastHistoryEpochHour = epochHour;
        return bucket;
    }

    private void updateHistorySotLocked(long wallNow, long elapsedNow) {
        if (mLastHistoryUpdate == 0) {
            mLastHistoryUpdate = elapsedNow;
            return;
        }
        if (!mIsScreenOn) {
            mLastHistoryUpdate = elapsedNow;
            return;
        }
        long delta = elapsedNow - mLastHistoryUpdate;
        if (delta > 0) {
            PowerInsightHistoryBucket bucket;
            if (!mHistoryBuckets.isEmpty() && mLastHistoryEpochHour == wallNow / 3600000L) {
                bucket = mHistoryBuckets.get(mHistoryBuckets.size() - 1);
            } else if (!mHistoryBuckets.isEmpty()) {
                bucket = mHistoryBuckets.get(mHistoryBuckets.size() - 1);
                bucket.screenOnMs += delta;
                ensureHistoryBucketLocked(wallNow);
                mLastHistoryUpdate = elapsedNow;
                return;
            } else {
                bucket = ensureHistoryBucketLocked(wallNow);
            }
            bucket.screenOnMs += delta;
            mLastHistoryUpdate = elapsedNow;
        }
    }

    private void updateHistoryDrainLocked(long wallNow, int drain) {
        if (drain <= 0) return;
        PowerInsightHistoryBucket bucket = ensureHistoryBucketLocked(wallNow);
        bucket.drainPercent += drain;
    }

    private PendingIntent createSettingsPendingIntent(int requestCode) {
        Intent settingsIntent = new Intent(Intent.ACTION_MAIN)
                .setClassName("com.android.settings", "com.android.settings.SubSettings")
                .putExtra(":settings:show_fragment",
                        "com.android.settings.fuelgauge.powerinsight.PowerInsightSettings")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivityAsUser(
                mContext, requestCode, settingsIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE,
                null, UserHandle.CURRENT);
    }

    private void updateNotification(PowerInsightStats s) {
        if (!isEnabled() || !isNotificationEnabled()) return;
        NotificationManager notifManager = getNotificationManager();
        if (notifManager == null || !ensureNotificationReady(notifManager)) return;

        String currentStr = (s.currentNow > 0 ? "+" : s.currentNow < 0 ? "-" : "")
                + Math.abs(s.currentNow) + " mA";
        String statusStr = s.isCharging
                ? mContext.getString(com.android.internal.R.string.power_insight_notif_charging)
                : mContext.getString(com.android.internal.R.string.power_insight_notif_discharging);

        String title = s.level + "% • " + statusStr + " • " + currentStr + " • "
                + String.format(Locale.getDefault(), "%.1f", s.temp / 10f) + "°C";

        StringBuilder content = new StringBuilder();
        content.append(mContext.getString(
                com.android.internal.R.string.power_insight_notif_active,
                String.format(Locale.getDefault(), "%.1f", s.activeDrainRate))).append(" • ");
        content.append(mContext.getString(
                com.android.internal.R.string.power_insight_notif_idle,
                String.format(Locale.getDefault(), "%.1f", s.idleDrainRate))).append("\n");

        content.append(mContext.getString(
                com.android.internal.R.string.power_insight_notif_screen_on,
                formatDuration(s.screenOnTime), String.valueOf(s.batteryDrainScreenOn))).append("\n");
        content.append(mContext.getString(
                com.android.internal.R.string.power_insight_notif_screen_off,
                formatDuration(s.screenOffTime), String.valueOf(s.batteryDrainScreenOff))).append("\n");

        float totalOff = Math.max(1f, s.screenOffTime);
        float awakePct = clampFloat(s.awakeTime * 100f / totalOff, 0f, 100f);
        float deepSleepPct = clampFloat(s.deepSleepTime * 100f / totalOff, 0f, 100f);
        content.append(mContext.getString(
                com.android.internal.R.string.power_insight_notif_awake,
                formatDuration(s.awakeTime),
                String.format(Locale.getDefault(), "%.1f", awakePct))).append("\n");
        content.append(mContext.getString(
                com.android.internal.R.string.power_insight_notif_deep_sleep,
                formatDuration(s.deepSleepTime),
                String.format(Locale.getDefault(), "%.1f", deepSleepPct)));

        Notification.Builder builder = new Notification.Builder(mContext, NOTIF_CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(s.level + "% • " + currentStr)
                .setContentIntent(createSettingsPendingIntent(NOTIF_ID))
                .setStyle(new Notification.BigTextStyle().bigText(content.toString()))
                .setSmallIcon(generateNotificationIcon(s.isCharging))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC);

        notifManager.notifyAsUser(null, NOTIF_ID, builder.build(), UserHandle.ALL);
    }

    private void cancelStatsNotification() {
        NotificationManager nm = getNotificationManager();
        if (nm != null) {
            nm.cancelAsUser(null, NOTIF_ID, UserHandle.ALL);
        }
    }

    private boolean ensureNotificationReady(NotificationManager notifManager) {
        if (mNotifChannelCreated) return true;
        try {
            NotificationChannel channel = new NotificationChannel(
                    NOTIF_CHANNEL_ID,
                    mContext.getString(com.android.internal.R.string.power_insight_notif_channel),
                    NotificationManager.IMPORTANCE_MIN);
            channel.setShowBadge(false);
            channel.setBlockable(true);
            notifManager.createNotificationChannel(channel);

            NotificationChannel alarmChannel = new NotificationChannel(
                    ALARM_CHANNEL_ID,
                    mContext.getString(com.android.internal.R.string.power_insight_alarm_channel),
                    NotificationManager.IMPORTANCE_HIGH);
            alarmChannel.setBlockable(true);
            alarmChannel.setSound(null, Notification.AUDIO_ATTRIBUTES_DEFAULT);
            alarmChannel.enableVibration(false);
            notifManager.createNotificationChannel(alarmChannel);

            mNotifChannelCreated = true;
            return true;
        } catch (Throwable t) {
            Slog.w(TAG, "Failed to create notification channel", t);
            return false;
        }
    }

    private NotificationManager getNotificationManager() {
        try {
            return mContext.getSystemService(NotificationManager.class);
        } catch (Throwable t) {
            if (DEBUG) Slog.w(TAG, "NotificationManager unavailable", t);
            return null;
        }
    }

    private String formatDuration(long ms) {
        long clamped = Math.max(0L, ms);
        long s = clamped / 1000;
        long m = s / 60;
        long h = m / 60;
        return h > 0
                ? String.format(Locale.getDefault(), "%dh %dm", h, m % 60)
                : String.format(Locale.getDefault(), "%dm %ds", m, s % 60);
    }

    private Integer readFrameworkCurrentMicroamps() {
        try {
            BatteryManager batteryManager = mContext.getSystemService(BatteryManager.class);
            if (batteryManager == null) return null;
            long current = batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
            return current <= Integer.MIN_VALUE || current > Integer.MAX_VALUE ? null : (int) current;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private Integer readIntFromFileNullable(String path) {
        if (path == null) return null;
        try (FileInputStream fis = new FileInputStream(path)) {
            byte[] buffer = new byte[64];
            int len = fis.read(buffer);
            if (len <= 0) return null;
            String content = new String(buffer, 0, len, StandardCharsets.UTF_8).trim();
            return Integer.valueOf(content);
        } catch (Exception e) {
            if (DEBUG) Slog.w(TAG, "Failed to read " + path + ": " + e.getMessage());
            return null;
        }
    }

    private int readBatteryInt(String filename) {
        String cachedPath;
        synchronized (mSysfsPathCache) {
            cachedPath = mSysfsPathCache.get(filename);
        }
        if (cachedPath != null) {
            Integer cachedVal = readIntFromFileNullable(cachedPath);
            if (cachedVal != null) return cachedVal;
            synchronized (mSysfsPathCache) {
                mSysfsPathCache.remove(filename);
            }
        }

        for (String dir : POWER_SUPPLY_DIRS) {
            String path = dir + filename;
            Integer val = readIntFromFileNullable(path);
            if (val != null && val != 0) {
                synchronized (mSysfsPathCache) {
                    mSysfsPathCache.put(filename, path);
                }
                return val;
            }
        }
        return 0;
    }

    private int readBatteryVoltageMv() {
        int voltage = readBatteryInt("voltage_now");
        if (voltage <= 0) voltage = readBatteryInt("voltage_avg");
        if (voltage > 20000) voltage /= 1000;
        return Math.max(0, voltage);
    }

    private int readBatteryTempTenths() {
        return readBatteryInt("temp");
    }

    private int readBatteryCycleCount() {
        int cycles = readBatteryInt("cycle_count");
        if (cycles <= 0) cycles = readBatteryInt("battery_cycle_count");
        return Math.max(0, cycles);
    }

    private int readChargeFullDesign() {
        int cached = mCachedChargeFullDesign;
        if (cached > 0) return cached;
        int design = readBatteryInt("charge_full_design");
        if (design > 0) {
            mCachedChargeFullDesign = design;
        }
        return design;
    }

    private int getTotalCapacityMah() {
        int chargeFull = readBatteryInt("charge_full");
        if (chargeFull > 20000) chargeFull /= 1000;
        if (chargeFull > 0) {
            mCachedTotalCapacityMah = chargeFull;
            return chargeFull;
        }

        int chargeDesign = readChargeFullDesign();
        if (chargeDesign > 20000) chargeDesign /= 1000;
        if (chargeDesign > 0) {
            mCachedTotalCapacityMah = chargeDesign;
            return chargeDesign;
        }

        int profileCapacity = getProfileCapacityMah();
        if (profileCapacity > 0) {
            mCachedTotalCapacityMah = profileCapacity;
            return profileCapacity;
        }

        return DEFAULT_CAPACITY_MAH;
    }

    private int getProfileCapacityMah() {
        int cached = mCachedProfileCapacityMah;
        if (cached >= 0) return cached;
        int capacity = 0;
        try {
            capacity = (int) Math.round(new PowerProfile(mContext).getBatteryCapacity());
        } catch (RuntimeException e) {
            Slog.w(TAG, "Failed to read power profile battery capacity", e);
        }
        if (capacity <= MIN_PROFILE_CAPACITY_MAH) capacity = 0;
        mCachedProfileCapacityMah = capacity;
        return capacity;
    }

    private int readFrameworkChargeCounterMah() {
        try {
            BatteryManager batteryManager = mContext.getSystemService(BatteryManager.class);
            if (batteryManager == null) return 0;
            int counter = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
            if (counter <= 0) return 0;
            return counter > 20000 ? counter / 1000 : counter;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private String readBatteryHealth(int health) {
        switch (health) {
            case BatteryManager.BATTERY_HEALTH_GOOD: return "Good";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: return "Overheat";
            case BatteryManager.BATTERY_HEALTH_DEAD: return "Dead";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: return "Over voltage";
            case BatteryManager.BATTERY_HEALTH_COLD: return "Cold";
            default: return "Unknown";
        }
    }

    private long getSystemDeepSleepTimeSafe() {
        return Math.max(0L, SystemClock.elapsedRealtime() - SystemClock.uptimeMillis());
    }

    private void checkBatteryAlarms(int level, boolean isCharging, boolean isPlugged) {
        boolean onPower = isCharging || isPlugged;

        if (level == 100 && onPower && isFullChargeAlarmEnabled() && !mFullChargeAlarmTriggered) {
            sendAlarmNotification(
                    mContext.getString(com.android.internal.R.string.power_insight_alarm_full_title),
                    mContext.getString(com.android.internal.R.string.power_insight_alarm_full_text));
            mFullChargeAlarmTriggered = true;
            mHandler.removeMessages(MSG_ALARM_REPEAT);
            return;
        } else if (level < 100 || !onPower) {
            mFullChargeAlarmTriggered = false;
        }

        if (!isBatteryAlarmEnabled()) {
            mLastAlarmNotifiedLevel = -1;
            mHandler.removeMessages(MSG_ALARM_REPEAT);
            return;
        }

        int low = getBatteryLowThreshold();
        int high = getBatteryHighThreshold();
        boolean isLowHit = !onPower && level <= low;
        boolean isHighHit = onPower && level >= high;

        if (!isLowHit && !isHighHit) {
            mLastAlarmNotifiedLevel = -1;
            mHandler.removeMessages(MSG_ALARM_REPEAT);
            return;
        }

        int freq = getAlarmFrequency();
        long now = SystemClock.elapsedRealtime();

        boolean shouldNotify = false;
        switch (freq) {
            case 0:
                if (mLastAlarmNotifiedLevel == -1) shouldNotify = true;
                break;
            case 1:
                if (level != mLastAlarmNotifiedLevel) shouldNotify = true;
                break;
            case 2:
                if (mLastAlarmNotifiedLevel == -1
                        || Math.abs(level - mLastAlarmNotifiedLevel) >= 5) {
                    shouldNotify = true;
                }
                break;
            case 3:
                if (mLastAlarmNotifiedLevel == -1
                        || Math.abs(level - mLastAlarmNotifiedLevel) >= 10) {
                    shouldNotify = true;
                }
                break;
            case 4:
                if (mLastAlarmNotifiedLevel == -1
                        || (now - mLastAlarmNotifiedTime >= ALARM_REPEAT_INTERVAL_MS)) {
                    shouldNotify = true;
                }
                break;
            default:
                break;
        }

        if (shouldNotify) {
            String title = isLowHit
                    ? mContext.getString(com.android.internal.R.string.power_insight_alarm_low_title)
                    : mContext.getString(com.android.internal.R.string.power_insight_alarm_high_title);
            String text = mContext.getString(
                    com.android.internal.R.string.power_insight_alarm_level_text, level);
            sendAlarmNotification(title, text);
            mLastAlarmNotifiedLevel = level;
            mLastAlarmNotifiedTime = now;
        }

        if (freq == 4) {
            mHandler.removeMessages(MSG_ALARM_REPEAT);
            mHandler.sendEmptyMessageDelayed(MSG_ALARM_REPEAT, ALARM_REPEAT_INTERVAL_MS);
        } else {
            mHandler.removeMessages(MSG_ALARM_REPEAT);
        }
    }

    private void sendAlarmNotification(String title, String text) {
        NotificationManager nm = getNotificationManager();
        if (nm == null || !ensureNotificationReady(nm)) return;

        NotificationChannel alarmChannel = nm.getNotificationChannel(ALARM_CHANNEL_ID);
        if (!nm.areNotificationsEnabled() || alarmChannel == null
                || alarmChannel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
            return;
        }

        Notification.Builder builder = new Notification.Builder(mContext, ALARM_CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(createSettingsPendingIntent(ALARM_NOTIF_ID))
                .setSmallIcon(com.android.internal.R.drawable.ic_lock_idle_low_battery)
                .setAutoCancel(true);

        nm.notifyAsUser(null, ALARM_NOTIF_ID, builder.build(), UserHandle.ALL);

        if (alarmChannel.getImportance() < NotificationManager.IMPORTANCE_DEFAULT) return;

        int interruptionFilter = nm.getCurrentInterruptionFilter();
        if (interruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) {
            return;
        }

        AudioManager am = mContext.getSystemService(AudioManager.class);
        int ringerMode = am != null ? am.getRingerMode() : AudioManager.RINGER_MODE_NORMAL;

        if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            String soundUri = getBatteryAlarmSound();
            if (soundUri != null && !soundUri.isEmpty()) {
                try {
                    stopActiveRingtone();
                    Uri uri = Uri.parse(soundUri);
                    Ringtone r = RingtoneManager.getRingtone(mContext, uri);
                    if (r != null) {
                        r.setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build());
                        r.play();
                        mActiveRingtone = r;
                        mHandler.removeMessages(MSG_STOP_RINGTONE);
                        mHandler.sendEmptyMessageDelayed(
                                MSG_STOP_RINGTONE, ALARM_RINGTONE_MAX_DURATION_MS);
                    }
                } catch (Exception e) {
                    Slog.e(TAG, "Failed to play alarm sound", e);
                }
            }
        }

        if (isBatteryAlarmVibrate() && ringerMode != AudioManager.RINGER_MODE_SILENT) {
            Vibrator v = mContext.getSystemService(Vibrator.class);
            if (v != null && v.hasVibrator()) {
                long[] pattern = {0, 500, 200, 500, 200, 500};
                v.vibrate(VibrationEffect.createWaveform(pattern, -1));
            }
        }
    }

    private void stopActiveRingtone() {
        Ringtone r = mActiveRingtone;
        mActiveRingtone = null;
        if (r != null) {
            try {
                if (r.isPlaying()) r.stop();
            } catch (Exception ignored) {
            }
        }
    }

    private void resetStatsInternal(String reason, boolean preserveActiveCharging) {
        Slog.i(TAG, "Resetting stats: " + reason);
        long now = SystemClock.elapsedRealtime();
        long wallNow = System.currentTimeMillis();

        synchronized (mLock) {
            mScreenOnTime = 0;
            mScreenOffTime = 0;
            mDeepSleepTime = 0;
            mBatteryDrainOn = 0;
            mBatteryDrainOff = 0;
            mLastScreenToggleTime = now;
            mBootDeepSleepAtLastCheck = getSystemDeepSleepTimeSafe();
            mLastHistoryUpdate = now;
            mLastHistoryEpochHour = -1;

            if (!preserveActiveCharging || !mIsCharging) {
                mChargingStartTime = 0;
                mChargingEndTime = 0;
                mChargingStartLevel = -1;
                mChargingEndLevel = -1;
                mChargingPeakLevel = -1;
                mChargingScreenOnTime = 0;
                mChargingScreenOnLevelCharged = 0;
                mChargingScreenOnMahCharged = 0;
                mChargingScreenOffTime = 0;
                mChargingScreenOffLevelCharged = 0;
                mChargingScreenOffMahCharged = 0;
                mLastChargingScreenToggleTime = now;
            }

            mFlowSamples.clear();
            mHistoryBuckets.clear();
            mMinCurrent = Integer.MAX_VALUE;
            mMaxCurrent = Integer.MIN_VALUE;
            mTotalCurrent = 0;
            mSampleCount = 0;
            mLastDiskSaveTime = wallNow;
        }

        saveStats();
        if (isEnabled() && isNotificationEnabled()) {
            updateNotification(buildStatsSnapshot(false));
        }
    }

    private void loadStats() {
        long wallNow = System.currentTimeMillis();
        File file = mAtomicFile.getBaseFile();
        if (!file.exists()) {
            synchronized (mLock) {
                mLastDiskSaveTime = wallNow;
            }
            return;
        }

        long screenOnTime = 0;
        long screenOffTime = 0;
        int batteryDrainOn = 0;
        int batteryDrainOff = 0;
        long deepSleepTime = 0;
        int minCurrent = Integer.MAX_VALUE;
        int maxCurrent = Integer.MIN_VALUE;
        long totalCurrent = 0;
        int sampleCount = 0;
        long lastHistoryEpochHour = -1;

        long chargingStartTime = 0;
        long chargingEndTime = 0;
        int chargingStartLevel = -1;
        int chargingEndLevel = -1;
        long chargingScreenOnTime = 0;
        int chargingScreenOnLevelCharged = 0;
        int chargingScreenOnMahCharged = 0;
        long chargingScreenOffTime = 0;
        int chargingScreenOffLevelCharged = 0;
        int chargingScreenOffMahCharged = 0;

        Deque<PowerInsightFlowSample> loadedSamples = new ArrayDeque<>(MAX_FLOW_SAMPLES + 1);
        List<PowerInsightHistoryBucket> loadedBuckets = new ArrayList<>();

        try (FileInputStream fis = mAtomicFile.openRead()) {
            XmlPullParser parser = Xml.newPullParser();
            parser.setInput(fis, StandardCharsets.UTF_8.name());
            int type;
            while ((type = parser.next()) != XmlPullParser.END_DOCUMENT) {
                if (type == XmlPullParser.START_TAG) {
                    String tag = parser.getName();
                    if ("current-stats".equals(tag)) {
                        screenOnTime = parseLongAttr(parser, "sot", 0L);
                        screenOffTime = parseLongAttr(parser, "soft", 0L);
                        batteryDrainOn = parseIntAttr(parser, "don", 0);
                        batteryDrainOff = parseIntAttr(parser, "doff", 0);
                        deepSleepTime = parseLongAttr(parser, "deep_sleep", 0L);
                        minCurrent = parseIntAttr(parser, "min_curr", Integer.MAX_VALUE);
                        maxCurrent = parseIntAttr(parser, "max_curr", Integer.MIN_VALUE);
                        totalCurrent = parseLongAttr(parser, "total_curr", 0L);
                        sampleCount = parseIntAttr(parser, "sample_cnt", 0);
                        lastHistoryEpochHour = parseLongAttr(parser, "last_hist_eh", -1L);
                    } else if ("charging-stats".equals(tag)) {
                        chargingStartTime = parseLongAttr(parser, "start_time", 0L);
                        chargingEndTime = parseLongAttr(parser, "end_time", 0L);
                        chargingStartLevel = parseIntAttr(parser, "start_level", -1);
                        chargingEndLevel = parseIntAttr(parser, "end_level", -1);
                        chargingScreenOnTime = parseLongAttr(parser, "sot", 0L);
                        chargingScreenOnLevelCharged = parseIntAttr(parser, "son_lvl", 0);
                        chargingScreenOnMahCharged = parseIntAttr(parser, "son_mah", 0);
                        chargingScreenOffTime = parseLongAttr(parser, "soft", 0L);
                        chargingScreenOffLevelCharged = parseIntAttr(parser, "soff_lvl", 0);
                        chargingScreenOffMahCharged = parseIntAttr(parser, "soff_mah", 0);
                    } else if ("flow-sample".equals(tag)) {
                        loadedSamples.addLast(new PowerInsightFlowSample(
                                parseLongAttr(parser, "t", 0L),
                                parseIntAttr(parser, "c", 0),
                                "1".equals(parser.getAttributeValue(null, "ch"))));
                        while (loadedSamples.size() > MAX_FLOW_SAMPLES) {
                            loadedSamples.pollFirst();
                        }
                    } else if ("history-bucket".equals(tag)) {
                        PowerInsightHistoryBucket b = new PowerInsightHistoryBucket(
                                parseIntAttr(parser, "h", 0));
                        b.screenOnMs = parseLongAttr(parser, "s", 0L);
                        b.drainPercent = parseIntAttr(parser, "d", 0);
                        loadedBuckets.add(b);
                        while (loadedBuckets.size() > MAX_HISTORY_BUCKETS) {
                            loadedBuckets.remove(0);
                        }
                    }
                }
            }

            synchronized (mLock) {
                mScreenOnTime = Math.max(0L, screenOnTime);
                mScreenOffTime = Math.max(0L, screenOffTime);
                mBatteryDrainOn = Math.max(0, batteryDrainOn);
                mBatteryDrainOff = Math.max(0, batteryDrainOff);
                mDeepSleepTime = Math.max(0L, deepSleepTime);
                mMinCurrent = minCurrent;
                mMaxCurrent = maxCurrent;
                mTotalCurrent = totalCurrent;
                mSampleCount = Math.max(0, sampleCount);

                mChargingStartTime = chargingStartTime;
                mChargingEndTime = chargingEndTime;
                mChargingStartLevel = chargingStartLevel;
                mChargingEndLevel = chargingEndLevel;
                mChargingPeakLevel = chargingEndLevel;
                mChargingScreenOnTime = Math.max(0L, chargingScreenOnTime);
                mChargingScreenOnLevelCharged = Math.max(0, chargingScreenOnLevelCharged);
                mChargingScreenOnMahCharged = Math.max(0, chargingScreenOnMahCharged);
                mChargingScreenOffTime = Math.max(0L, chargingScreenOffTime);
                mChargingScreenOffLevelCharged = Math.max(0, chargingScreenOffLevelCharged);
                mChargingScreenOffMahCharged = Math.max(0, chargingScreenOffMahCharged);

                mFlowSamples.clear();
                mFlowSamples.addAll(loadedSamples);
                mHistoryBuckets.clear();
                mHistoryBuckets.addAll(loadedBuckets);
                if (lastHistoryEpochHour >= 0) {
                    mLastHistoryEpochHour = lastHistoryEpochHour;
                } else if (!loadedBuckets.isEmpty()) {
                    Calendar cal = Calendar.getInstance();
                    cal.setTimeInMillis(wallNow);
                    int currentHour = cal.get(Calendar.HOUR_OF_DAY);
                    PowerInsightHistoryBucket last = loadedBuckets.get(loadedBuckets.size() - 1);
                    mLastHistoryEpochHour = (last.hour == currentHour) ? (wallNow / 3600000L) : -1;
                } else {
                    mLastHistoryEpochHour = -1;
                }
                mLastDiskSaveTime = wallNow;
            }
        } catch (Exception e) {
            Slog.e(TAG, "Load failed, resetting persisted stats", e);
            resetStatsInternal("Corrupt persisted stats", false);
        }
    }

    private int parseIntAttr(XmlPullParser parser, String key, int def) {
        String value = parser.getAttributeValue(null, key);
        if (value == null) return def;
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            if (DEBUG) Slog.w(TAG, "Invalid int attr " + key + "=" + value);
            return def;
        }
    }

    private long parseLongAttr(XmlPullParser parser, String key, long def) {
        String value = parser.getAttributeValue(null, key);
        if (value == null) return def;
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            if (DEBUG) Slog.w(TAG, "Invalid long attr " + key + "=" + value);
            return def;
        }
    }

    private void saveStats() {
        long screenOnTime;
        long screenOffTime;
        int batteryDrainOn;
        int batteryDrainOff;
        long deepSleepTime;
        int minCurrent;
        int maxCurrent;
        long totalCurrent;
        int sampleCount;
        long lastHistoryEpochHour;

        long chargingStartTime;
        long chargingEndTime;
        int chargingStartLevel;
        int chargingEndLevel;
        long chargingScreenOnTime;
        int chargingScreenOnLevelCharged;
        int chargingScreenOnMahCharged;
        long chargingScreenOffTime;
        int chargingScreenOffLevelCharged;
        int chargingScreenOffMahCharged;

        List<PowerInsightFlowSample> flowCopy;
        List<PowerInsightHistoryBucket> historyCopy;

        synchronized (mLock) {
            screenOnTime = mScreenOnTime;
            screenOffTime = mScreenOffTime;
            batteryDrainOn = mBatteryDrainOn;
            batteryDrainOff = mBatteryDrainOff;
            deepSleepTime = mDeepSleepTime;
            minCurrent = mMinCurrent;
            maxCurrent = mMaxCurrent;
            totalCurrent = mTotalCurrent;
            sampleCount = mSampleCount;
            lastHistoryEpochHour = mLastHistoryEpochHour;

            chargingStartTime = mChargingStartTime;
            chargingEndTime = mChargingEndTime;
            chargingStartLevel = mChargingStartLevel;
            chargingEndLevel = mChargingEndLevel;
            chargingScreenOnTime = mChargingScreenOnTime;
            chargingScreenOnLevelCharged = mChargingScreenOnLevelCharged;
            chargingScreenOnMahCharged = mChargingScreenOnMahCharged;
            chargingScreenOffTime = mChargingScreenOffTime;
            chargingScreenOffLevelCharged = mChargingScreenOffLevelCharged;
            chargingScreenOffMahCharged = mChargingScreenOffMahCharged;

            flowCopy = new ArrayList<>(mFlowSamples);
            historyCopy = new ArrayList<>(mHistoryBuckets.size());
            for (PowerInsightHistoryBucket b : mHistoryBuckets) {
                PowerInsightHistoryBucket copy = new PowerInsightHistoryBucket(b.hour);
                copy.screenOnMs = b.screenOnMs;
                copy.drainPercent = b.drainPercent;
                historyCopy.add(copy);
            }
        }

        FileOutputStream fos = null;
        try {
            fos = mAtomicFile.startWrite();
            XmlSerializer s = Xml.newSerializer();
            s.setOutput(fos, StandardCharsets.UTF_8.name());
            s.startDocument(null, true);
            s.startTag(null, "power-insight-stats");

            s.startTag(null, "current-stats");
            s.attribute(null, "sot", String.valueOf(screenOnTime));
            s.attribute(null, "soft", String.valueOf(screenOffTime));
            s.attribute(null, "don", String.valueOf(batteryDrainOn));
            s.attribute(null, "doff", String.valueOf(batteryDrainOff));
            s.attribute(null, "deep_sleep", String.valueOf(deepSleepTime));
            s.attribute(null, "min_curr", String.valueOf(minCurrent));
            s.attribute(null, "max_curr", String.valueOf(maxCurrent));
            s.attribute(null, "total_curr", String.valueOf(totalCurrent));
            s.attribute(null, "sample_cnt", String.valueOf(sampleCount));
            s.attribute(null, "last_hist_eh", String.valueOf(lastHistoryEpochHour));
            s.endTag(null, "current-stats");

            s.startTag(null, "charging-stats");
            s.attribute(null, "start_time", String.valueOf(chargingStartTime));
            s.attribute(null, "end_time", String.valueOf(chargingEndTime));
            s.attribute(null, "start_level", String.valueOf(chargingStartLevel));
            s.attribute(null, "end_level", String.valueOf(chargingEndLevel));
            s.attribute(null, "sot", String.valueOf(chargingScreenOnTime));
            s.attribute(null, "son_lvl", String.valueOf(chargingScreenOnLevelCharged));
            s.attribute(null, "son_mah", String.valueOf(chargingScreenOnMahCharged));
            s.attribute(null, "soft", String.valueOf(chargingScreenOffTime));
            s.attribute(null, "soff_lvl", String.valueOf(chargingScreenOffLevelCharged));
            s.attribute(null, "soff_mah", String.valueOf(chargingScreenOffMahCharged));
            s.endTag(null, "charging-stats");

            for (PowerInsightFlowSample f : flowCopy) {
                s.startTag(null, "flow-sample");
                s.attribute(null, "t", String.valueOf(f.timestamp));
                s.attribute(null, "c", String.valueOf(f.current));
                s.attribute(null, "ch", f.isCharging ? "1" : "0");
                s.endTag(null, "flow-sample");
            }

            for (PowerInsightHistoryBucket b : historyCopy) {
                s.startTag(null, "history-bucket");
                s.attribute(null, "h", String.valueOf(b.hour));
                s.attribute(null, "s", String.valueOf(b.screenOnMs));
                s.attribute(null, "d", String.valueOf(b.drainPercent));
                s.endTag(null, "history-bucket");
            }

            s.endTag(null, "power-insight-stats");
            s.endDocument();
            mAtomicFile.finishWrite(fos);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to save stats", e);
            if (fos != null) mAtomicFile.failWrite(fos);
        }
    }

    private void handleSettingsChanged() {
        boolean enabled = isEnabled();
        long now = SystemClock.elapsedRealtime();
        long wallNow = System.currentTimeMillis();

        if (enabled) {
            boolean screenOn;
            synchronized (mLock) {
                if (!mWasEnabled) {
                    mIsScreenOn = mPowerManager != null && mPowerManager.isInteractive();
                    mLastScreenToggleTime = now;
                    mLastChargingScreenToggleTime = now;
                    mLastHistoryUpdate = now;
                    mBootDeepSleepAtLastCheck = getSystemDeepSleepTimeSafe();
                }
                screenOn = mIsScreenOn;
            }
            mWasEnabled = true;
            if (screenOn) {
                scheduleMonitor(0);
            }
            if (isNotificationEnabled()) {
                updateNotification(buildStatsSnapshot(false));
            } else {
                cancelStatsNotification();
            }
        } else {
            if (mWasEnabled) {
                synchronized (mLock) {
                    flushDischargeTimeLocked(now);
                    flushChargingTimeLocked(now);
                    if (mIsScreenOn) {
                        updateHistorySotLocked(wallNow, now);
                    }
                    updateDeepSleepDeltaLocked();
                }
                saveStats();
            }
            mWasEnabled = false;
            mHandler.removeMessages(MSG_MONITOR);
            mHandler.removeMessages(MSG_ALARM_REPEAT);
            stopActiveRingtone();
            cancelStatsNotification();
        }
    }

    private boolean isEnabled() {
        return getIntSetting(KEY_ENABLED, 0) != 0;
    }

    private boolean isNotificationEnabled() {
        return getIntSetting(KEY_NOTIF_ENABLED, 0) != 0;
    }

    private int getMonitorInterval() {
        int val = getIntSetting(KEY_MONITOR_INTERVAL, DEFAULT_MONITOR_INTERVAL);
        return clampInt(val, MIN_MONITOR_INTERVAL_MS, MAX_MONITOR_INTERVAL_MS);
    }

    private int getAutoResetLevel() {
        return clampInt(getIntSetting(KEY_AUTO_RESET_LEVEL, 100), 1, 100);
    }

    private boolean getAutoResetLevelEnabled() {
        return getIntSetting(KEY_AUTO_RESET_LEVEL_ENABLED, 0) != 0;
    }

    private boolean getResetOnPlugged() {
        return getIntSetting(KEY_RESET_ON_PLUGGED, 0) != 0;
    }

    private boolean getResetOnReboot() {
        return getIntSetting(KEY_RESET_ON_REBOOT, 0) != 0;
    }

    private boolean isBatteryAlarmEnabled() {
        return getIntSetting(KEY_BATTERY_ALARM_ENABLED, 0) != 0;
    }

    private int getBatteryLowThreshold() {
        return clampInt(getIntSetting(KEY_BATTERY_LOW_THRESHOLD, 20), 1, 99);
    }

    private int getBatteryHighThreshold() {
        return clampInt(getIntSetting(KEY_BATTERY_HIGH_THRESHOLD, 80), 2, 100);
    }

    private int getAlarmFrequency() {
        return clampInt(getIntSetting(KEY_ALARM_FREQUENCY, 0), 0, 4);
    }

    private boolean isFullChargeAlarmEnabled() {
        return getIntSetting(KEY_FULL_CHARGE_ALARM_ENABLED, 0) != 0;
    }

    private String getBatteryAlarmSound() {
        return getStringSetting(KEY_BATTERY_ALARM_SOUND);
    }

    private boolean isBatteryAlarmVibrate() {
        return getIntSetting(KEY_BATTERY_ALARM_VIBRATE, 0) != 0;
    }

    private int getIntSetting(String key, int def) {
        return Settings.System.getIntForUser(
                mContext.getContentResolver(), key, def, UserHandle.USER_CURRENT);
    }

    private void putIntSetting(String key, int val) {
        Settings.System.putIntForUser(
                mContext.getContentResolver(), key, val, UserHandle.USER_CURRENT);
    }

    private String getStringSetting(String key) {
        return Settings.System.getStringForUser(
                mContext.getContentResolver(), key, UserHandle.USER_CURRENT);
    }

    private void putStringSetting(String key, String val) {
        Settings.System.putStringForUser(
                mContext.getContentResolver(), key, val, UserHandle.USER_CURRENT);
    }

    private void enforceModifyPermission() {
        mContext.enforceCallingOrSelfPermission(
                Manifest.permission.WRITE_SECURE_SETTINGS, TAG);
    }

    private void enforceBatteryStatsPermission() {
        mContext.enforceCallingOrSelfPermission(
                Manifest.permission.BATTERY_STATS, TAG);
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float clampFloat(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private Icon generateNotificationIcon(boolean charging) {
        return Icon.createWithResource(mContext, charging
                ? com.android.internal.R.drawable.ic_power_insight_notify_charging
                : com.android.internal.R.drawable.ic_power_insight_notify);
    }

    private final class BinderService extends IPowerInsightService.Stub {
        @Override
        public PowerInsightStats getBatteryState() {
            final long token = Binder.clearCallingIdentity();
            try {
                return buildStatsSnapshot(false);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public boolean isEnabled() {
            final long token = Binder.clearCallingIdentity();
            try {
                return PowerInsightService.this.isEnabled();
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void setEnabled(boolean enabled) {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                Slog.i(TAG, "setEnabled: " + enabled);
                putIntSetting(KEY_ENABLED, enabled ? 1 : 0);
                mHandler.sendEmptyMessage(MSG_SETTINGS_CHANGED);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public boolean isNotificationEnabled() {
            final long token = Binder.clearCallingIdentity();
            try {
                return PowerInsightService.this.isNotificationEnabled();
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void setNotificationEnabled(boolean enabled) {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                putIntSetting(KEY_NOTIF_ENABLED, enabled ? 1 : 0);
                mHandler.sendEmptyMessage(MSG_SETTINGS_CHANGED);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void resetStats() {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                mHandler.sendEmptyMessage(MSG_RESET);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void setAutoResetLevel(int level) {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                putIntSetting(KEY_AUTO_RESET_LEVEL, clampInt(level, 1, 100));
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void setAutoResetLevelEnabled(boolean enabled) {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                putIntSetting(KEY_AUTO_RESET_LEVEL_ENABLED, enabled ? 1 : 0);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void setResetOnPlugged(boolean enabled) {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                putIntSetting(KEY_RESET_ON_PLUGGED, enabled ? 1 : 0);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void setResetOnReboot(boolean enabled) {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                putIntSetting(KEY_RESET_ON_REBOOT, enabled ? 1 : 0);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public int getMonitorInterval() {
            final long token = Binder.clearCallingIdentity();
            try {
                return PowerInsightService.this.getMonitorInterval();
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void setMonitorInterval(int intervalMs) {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                int clamped = clampInt(intervalMs, MIN_MONITOR_INTERVAL_MS, MAX_MONITOR_INTERVAL_MS);
                putIntSetting(KEY_MONITOR_INTERVAL, clamped);
                mHandler.sendEmptyMessage(MSG_SETTINGS_CHANGED);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void setBatteryAlarmEnabled(boolean enabled) {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                putIntSetting(KEY_BATTERY_ALARM_ENABLED, enabled ? 1 : 0);
                if (!enabled) {
                    mHandler.removeMessages(MSG_ALARM_REPEAT);
                }
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void setBatteryLowThreshold(int threshold) {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                putIntSetting(KEY_BATTERY_LOW_THRESHOLD, clampInt(threshold, 1, 99));
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void setBatteryHighThreshold(int threshold) {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                putIntSetting(KEY_BATTERY_HIGH_THRESHOLD, clampInt(threshold, 2, 100));
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void setAlarmFrequency(int frequency) {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                int clamped = clampInt(frequency, 0, 4);
                putIntSetting(KEY_ALARM_FREQUENCY, clamped);
                if (clamped != 4) {
                    mHandler.removeMessages(MSG_ALARM_REPEAT);
                }
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void setFullChargeAlarmEnabled(boolean enabled) {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                putIntSetting(KEY_FULL_CHARGE_ALARM_ENABLED, enabled ? 1 : 0);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void setBatteryAlarmSound(String uri) {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                putStringSetting(KEY_BATTERY_ALARM_SOUND, uri);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void setBatteryAlarmVibrate(boolean enabled) {
            enforceModifyPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                putIntSetting(KEY_BATTERY_ALARM_VIBRATE, enabled ? 1 : 0);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public PowerInsightFlowSample[] getCurrentFlow(int minutes) {
            synchronized (mLock) {
                if (minutes <= 0) {
                    return mFlowSamples.toArray(new PowerInsightFlowSample[0]);
                }
                long cutoff = System.currentTimeMillis() - (minutes * 60000L);
                List<PowerInsightFlowSample> result = new ArrayList<>();
                for (PowerInsightFlowSample s : mFlowSamples) {
                    if (s.timestamp >= cutoff) result.add(s);
                }
                return result.toArray(new PowerInsightFlowSample[0]);
            }
        }

        @Override
        public PowerInsightHistoryBucket[] getHistory() {
            synchronized (mLock) {
                PowerInsightHistoryBucket[] result = new PowerInsightHistoryBucket[mHistoryBuckets.size()];
                for (int i = 0; i < mHistoryBuckets.size(); i++) {
                    PowerInsightHistoryBucket b = mHistoryBuckets.get(i);
                    PowerInsightHistoryBucket copy = new PowerInsightHistoryBucket(b.hour);
                    copy.screenOnMs = b.screenOnMs;
                    copy.drainPercent = b.drainPercent;
                    result[i] = copy;
                }
                return result;
            }
        }

        @Override
        public PowerInsightAppUsage[] getAppUsageSinceLastCharge(int maxEntries) {
            enforceBatteryStatsPermission();
            final long token = Binder.clearCallingIdentity();
            try {
                List<PowerInsightAppUsage> result = new ArrayList<>();
                BatteryStatsManager usageManager = mContext.getSystemService(BatteryStatsManager.class);
                if (usageManager == null) return new PowerInsightAppUsage[0];
                try (BatteryUsageStats stats = usageManager.getBatteryUsageStats()) {
                    if (stats == null) return new PowerInsightAppUsage[0];
                    PackageManager pm = mContext.getPackageManager();
                    for (UidBatteryConsumer c : stats.getUidBatteryConsumers()) {
                        int uid = c.getUid();
                        String packageName = c.getPackageWithHighestDrain();
                        if (packageName == null || packageName.isEmpty()) {
                            String[] packages = pm.getPackagesForUid(uid);
                            if (packages == null || packages.length == 0) continue;
                            packageName = packages[0];
                        }
                        if (packageName == null || packageName.startsWith("android.")
                                || "android".equals(packageName)) {
                            continue;
                        }

                        double powerMah = c.getConsumedPower();
                        long fgTime = c.getTimeInProcessStateMs(UidBatteryConsumer.PROCESS_STATE_FOREGROUND)
                                + c.getTimeInProcessStateMs(UidBatteryConsumer.PROCESS_STATE_FOREGROUND_SERVICE);
                        long bgTime = c.getTimeInProcessStateMs(UidBatteryConsumer.PROCESS_STATE_BACKGROUND)
                                + c.getTimeInProcessStateMs(UidBatteryConsumer.PROCESS_STATE_CACHED);

                        if (powerMah < 0.01 && fgTime <= 0 && bgTime <= 0) {
                            continue;
                        }

                        PowerInsightAppUsage app = new PowerInsightAppUsage();
                        app.uid = uid;
                        app.packageName = packageName;
                        app.consumedPowerMah = powerMah;
                        app.foregroundTimeMs = fgTime;
                        app.backgroundTimeMs = bgTime;

                        try {
                            ApplicationInfo info = pm.getApplicationInfoAsUser(
                                    packageName, 0, UserHandle.getUserId(uid));
                            CharSequence label = pm.getApplicationLabel(info);
                            app.appLabel = label != null ? label.toString() : packageName;
                        } catch (Exception ignored) {
                            app.appLabel = packageName;
                        }
                        result.add(app);
                    }
                    result.sort(Comparator.comparingDouble(
                            (PowerInsightAppUsage a) -> a.consumedPowerMah).reversed());
                    if (maxEntries > 0 && result.size() > maxEntries) {
                        result = new ArrayList<>(result.subList(0, maxEntries));
                    }
                } catch (Throwable t) {
                    Slog.w(TAG, "Failed to collect app usage stats", t);
                }
                return result.toArray(new PowerInsightAppUsage[0]);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        protected void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
            if (!DumpUtils.checkDumpPermission(mContext, TAG, pw)) return;
            final long token = Binder.clearCallingIdentity();
            try {
                PowerInsightStats s = buildStatsSnapshot(false);
                pw.println("PowerInsightService:");
                pw.println("  enabled=" + PowerInsightService.this.isEnabled()
                        + " notifEnabled=" + s.isNotificationEnabled
                        + " intervalMs=" + s.monitorInterval);
                pw.println("  level=" + s.level + "% charging=" + s.isCharging
                        + " plugged=" + s.plugged + " current=" + s.currentNow + "mA"
                        + " voltage=" + s.voltage + "mV temp=" + (s.temp / 10f) + "C");
                pw.println("  screenOn=" + formatDuration(s.screenOnTime)
                        + " (" + s.batteryDrainScreenOn + "%)"
                        + " screenOff=" + formatDuration(s.screenOffTime)
                        + " (" + s.batteryDrainScreenOff + "%)");
                pw.println("  awake=" + formatDuration(s.awakeTime)
                        + " deepSleep=" + formatDuration(s.deepSleepTime));
                pw.println("  health=" + s.healthPercent + "% (cap=" + s.capacityHealth
                        + "% cycle=" + s.cycleHealth + "% cycles=" + s.cycleCount + ")"
                        + " capacity=" + s.currentCapacity + "/" + s.totalCapacity + "mAh");
                synchronized (mLock) {
                    pw.println("  flowSamples=" + mFlowSamples.size()
                            + " historyBuckets=" + mHistoryBuckets.size());
                }
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }
    }

    private final class PowerInsightHandler extends Handler {
        PowerInsightHandler(Looper looper) {
            super(looper);
        }

        @Override
        public void handleMessage(Message msg) {
            switch (msg.what) {
                case MSG_MONITOR:
                    monitor();
                    break;
                case MSG_INIT:
                    initOnHandler();
                    break;
                case MSG_RESET:
                    resetStatsInternal("Manual reset", false);
                    break;
                case MSG_ALARM_REPEAT:
                    if (isEnabled()) {
                        int level;
                        boolean charging;
                        boolean plugged;
                        synchronized (mLock) {
                            level = mLastBatteryLevel;
                            charging = mIsCharging;
                            plugged = mIsPlugged;
                        }
                        if (level >= 0) {
                            checkBatteryAlarms(level, charging, plugged);
                        }
                    }
                    break;
                case MSG_STOP_RINGTONE:
                    stopActiveRingtone();
                    break;
                case MSG_SETTINGS_CHANGED:
                    handleSettingsChanged();
                    break;
                default:
                    break;
            }
        }
    }

    private final class SettingsObserver extends ContentObserver {
        SettingsObserver(Handler h) {
            super(h);
        }

        @Override
        public void onChange(boolean selfChange) {
            handleSettingsChanged();
        }
    }
}
