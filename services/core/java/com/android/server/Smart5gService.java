/*
 * Copyright (C) 2023 ArrowOS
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

package com.android.server;

import static android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED;
import static android.provider.Settings.Global.MOBILE_DATA;
import static android.provider.Settings.System.SMART_5G;
import static android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID;
import static android.telephony.TelephonyManager.ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED;
import static android.telephony.TelephonyManager.ALLOWED_NETWORK_TYPES_REASON_POWER;
import static android.telephony.TelephonyManager.NETWORK_TYPE_BITMASK_NR;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.BatteryManager;
import android.os.Build;
import android.os.DeadSystemRuntimeException;
import android.os.Handler;
import android.os.HandlerExecutor;
import android.os.Looper;
import android.os.PowerManager;
import android.os.UserHandle;
import android.provider.Settings;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Log;
import android.util.Slog;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;

public class Smart5gService extends SystemService {

    private static final String TAG = "Smart5gService";
    private static final boolean DEBUG = Build.IS_DEBUGGABLE && Log.isLoggable(TAG, Log.DEBUG);
    private static final int LOW_BATTERY_PERCENT = 10;

    private static final int NETWORK_TYPE_NR_SA = 21;
    private static final long NETWORK_TYPE_BITMASK_NR_SA = 1L << (NETWORK_TYPE_NR_SA - 1);

    private static final NetworkRequest INTERNET_NETWORK_REQUEST =
            new NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_FOREGROUND)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .build();

    private final Context mContext;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Executor mExecutor = new HandlerExecutor(mHandler);
    private final Runnable mUpdatePolicy = this::update;

    private TelephonyManager mTelephonyManager;
    private SubscriptionManager mSubManager;
    private ConnectivityManager mConnectivityManager;
    private PowerManager mPowerManager;

    private boolean mIsOnMobileData = true;
    private boolean mIsPowerSaveMode;
    private boolean mIsScreenOff;
    private boolean mIsBatteryLow;
    private boolean mIsDefaultNetworkWifi;
    private int[] mActiveSubIds = new int[0];
    private int mDefaultDataSubId = INVALID_SUBSCRIPTION_ID;

    private final ContentObserver mSettingObserver = new ContentObserver(mHandler) {
        @Override
        public void onChange(boolean selfChange) {
            scheduleUpdate();
        }
    };

    private final BroadcastReceiver mIntentReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            final String action = intent.getAction();
            switch (action) {
                case ACTION_POWER_SAVE_MODE_CHANGED:
                    final boolean on = mPowerManager.isPowerSaveMode();
                    if (on != mIsPowerSaveMode) {
                        mIsPowerSaveMode = on;
                        scheduleUpdate();
                    }
                    break;
                case ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED:
                    final int subId = SubscriptionManager.getDefaultDataSubscriptionId();
                    if (subId != mDefaultDataSubId) {
                        mDefaultDataSubId = subId;
                        scheduleUpdate();
                    }
                    break;
                case Intent.ACTION_SCREEN_OFF:
                case Intent.ACTION_SCREEN_ON:
                    final boolean screenOff = Intent.ACTION_SCREEN_OFF.equals(action);
                    if (screenOff != mIsScreenOff) {
                        mIsScreenOff = screenOff;
                        scheduleUpdate();
                    }
                    break;
                case Intent.ACTION_BATTERY_CHANGED:
                    final boolean batteryLow = isBatteryLow(intent);
                    if (batteryLow != mIsBatteryLow) {
                        mIsBatteryLow = batteryLow;
                        scheduleUpdate();
                    }
                    break;
                case Intent.ACTION_USER_SWITCHED:
                    scheduleUpdate();
                    break;
                default:
                    Slog.e(TAG, "Unhandled intent: " + action);
            }
        }
    };

    private boolean isBatteryLow(Intent batteryIntent) {
        final int level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        final int scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 0);
        if (level < 0 || scale <= 0) {
            return mIsBatteryLow;
        }
        return level * 100L < (long) scale * LOW_BATTERY_PERCENT;
    }

    private final ConnectivityManager.NetworkCallback mNetworkCallback =
            new ConnectivityManager.NetworkCallback() {
        private final Map<Network, Boolean> mCellularByNetwork = new HashMap<>();

        @Override
        public void onLost(Network network) {
            if (mCellularByNetwork.remove(network) != null) {
                refresh();
            }
        }

        @Override
        public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            final boolean cellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
            final Boolean wasCellular = mCellularByNetwork.put(network, cellular);
            if (wasCellular == null || wasCellular != cellular) {
                refresh();
            }
        }

        private void refresh() {
            final boolean isOnMobileData = mCellularByNetwork.isEmpty()
                    || mCellularByNetwork.containsValue(Boolean.TRUE);
            if (isOnMobileData != mIsOnMobileData) {
                mIsOnMobileData = isOnMobileData;
                scheduleUpdate();
            }
        }
    };

    private final ConnectivityManager.NetworkCallback mDefaultNetworkCallback =
            new ConnectivityManager.NetworkCallback() {
        @Override
        public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            setDefaultNetworkWifi(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI));
        }

        @Override
        public void onLost(Network network) {
            setDefaultNetworkWifi(false);
        }
    };

    private void setDefaultNetworkWifi(boolean isWifi) {
        if (mIsDefaultNetworkWifi != isWifi) {
            mIsDefaultNetworkWifi = isWifi;
            scheduleUpdate();
        }
    }

    private final SubscriptionManager.OnSubscriptionsChangedListener mSubListener =
            new SubscriptionManager.OnSubscriptionsChangedListener() {
        @Override
        public void onSubscriptionsChanged() {
            final int[] subs = mSubManager.getActiveSubscriptionIdList();
            if (!Arrays.equals(subs, mActiveSubIds)) {
                final ContentResolver resolver = mContext.getContentResolver();
                resolver.unregisterContentObserver(mSettingObserver);
                resolver.registerContentObserver(
                        Settings.Global.getUriFor(MOBILE_DATA), false, mSettingObserver);
                for (int subId : subs) {
                    resolver.registerContentObserver(Settings.System.getUriFor(SMART_5G + subId),
                            false, mSettingObserver, UserHandle.USER_ALL);
                    resolver.registerContentObserver(
                            Settings.Global.getUriFor(MOBILE_DATA + subId), false, mSettingObserver);
                }
                mActiveSubIds = subs;
                scheduleUpdate();
            }
        }
    };

    public Smart5gService(Context context) {
        super(context);
        mContext = context;
    }

    @Override
    public void onStart() {
        publishLocalService(Smart5gService.class, this);
    }

    @Override
    public void onBootPhase(int phase) {
        if (phase == SystemService.PHASE_SYSTEM_SERVICES_READY) {
            mTelephonyManager = mContext.getSystemService(TelephonyManager.class);
            mSubManager = mContext.getSystemService(SubscriptionManager.class);
            mConnectivityManager = mContext.getSystemService(ConnectivityManager.class);
            mPowerManager = mContext.getSystemService(PowerManager.class);
        } else if (phase == SystemService.PHASE_BOOT_COMPLETED) {
            mHandler.post(this::startMonitoring);
        }
    }

    private void startMonitoring() {
        if (!mContext.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            return;
        }

        final IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(ACTION_POWER_SAVE_MODE_CHANGED);
        filter.addAction(ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_SWITCHED);
        final Intent sticky = mContext.registerReceiver(mIntentReceiver, filter, null, mHandler);
        if (sticky != null && Intent.ACTION_BATTERY_CHANGED.equals(sticky.getAction())) {
            mIsBatteryLow = isBatteryLow(sticky);
        }
        mIsPowerSaveMode = mPowerManager.isPowerSaveMode();
        mIsScreenOff = !mPowerManager.isInteractive();
        mDefaultDataSubId = SubscriptionManager.getDefaultDataSubscriptionId();
        mConnectivityManager.registerNetworkCallback(
                INTERNET_NETWORK_REQUEST, mNetworkCallback, mHandler);
        mConnectivityManager.registerDefaultNetworkCallback(mDefaultNetworkCallback, mHandler);
        final NetworkCapabilities activeCapabilities = mConnectivityManager
                .getNetworkCapabilities(mConnectivityManager.getActiveNetwork());
        mIsDefaultNetworkWifi = activeCapabilities != null
                && activeCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        mSubManager.addOnSubscriptionsChangedListener(mExecutor, mSubListener);
    }

    private boolean isEnabled(int subId) {
        return Settings.System.getIntForUser(mContext.getContentResolver(), SMART_5G + subId, 0,
                UserHandle.USER_CURRENT) == 1;
    }

    private void scheduleUpdate() {
        if (!mHandler.hasCallbacks(mUpdatePolicy)) {
            mHandler.post(mUpdatePolicy);
        }
    }

    private void update() {
        for (int subId : mActiveSubIds) {
            try {
                updateSubscription(subId);
            } catch (IllegalStateException | DeadSystemRuntimeException
                    | UnsupportedOperationException e) {
                if (DEBUG) {
                    Slog.w(TAG, "Unable to update 5G power policy for subId " + subId, e);
                }
            }
        }
    }

    private void updateSubscription(int subId) {
        final TelephonyManager tm = mTelephonyManager.createForSubscriptionId(subId);
        final long supportedNrBitmask = tm.getSupportedRadioAccessFamily()
                & (NETWORK_TYPE_BITMASK_NR | NETWORK_TYPE_BITMASK_NR_SA);
        if (supportedNrBitmask == 0) {
            return;
        }
        final long allowedNetworkTypes = tm.getAllowedNetworkTypesForReason(
                ALLOWED_NETWORK_TYPES_REASON_POWER);
        if (allowedNetworkTypes == -1) {
            return;
        }
        final boolean allowNr = !shouldDisable5g(subId, tm);
        final boolean nrAllowed = (allowedNetworkTypes & supportedNrBitmask) != 0;
        if (nrAllowed == allowNr) {
            return;
        }

        final long newNetworkTypes = allowNr
                ? allowedNetworkTypes | supportedNrBitmask
                : allowedNetworkTypes & ~supportedNrBitmask;
        tm.setAllowedNetworkTypesForReason(ALLOWED_NETWORK_TYPES_REASON_POWER, newNetworkTypes);
        if (DEBUG) {
            Slog.d(TAG, "Updated 5G power policy for subId " + subId
                    + ", restricted=" + !allowNr);
        }
    }

    private boolean shouldDisable5g(int subId, TelephonyManager tm) {
        if (!isEnabled(subId)) {
            return false;
        }
        return mIsScreenOff
                || mIsDefaultNetworkWifi
                || mIsBatteryLow
                || mIsPowerSaveMode
                || !mIsOnMobileData
                || (mDefaultDataSubId != INVALID_SUBSCRIPTION_ID && subId != mDefaultDataSubId)
                || !tm.isDataEnabled();
    }
}
