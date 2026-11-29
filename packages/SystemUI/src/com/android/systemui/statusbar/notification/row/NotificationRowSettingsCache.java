/*
 * Copyright (C) 2026 Lunaris AOSP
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

package com.android.systemui.statusbar.notification.row;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.ArraySet;

import com.android.systemui.qs.flags.MistQsMode;
import com.android.systemui.qs.flags.QsCosTileBackground;

final class NotificationRowSettingsCache {
    interface Listener {
        void onColorSettingsChanged();
        void onTransparencySettingsChanged();
    }

    private static NotificationRowSettingsCache sInstance;

    private final Context mContext;
    private final ContentResolver mResolver;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final ArraySet<Listener> mListeners = new ArraySet<>();
    private final Runnable mRefreshAndNotify = this::refreshAndNotify;
    private final ContentObserver mObserver = new ContentObserver(mHandler) {
        @Override
        public void onChange(boolean selfChange) {
            mHandler.removeCallbacks(mRefreshAndNotify);
            mHandler.post(mRefreshAndNotify);
        }
    };

    private boolean mObserving;
    private volatile boolean mUseAlternateColor;
    private volatile boolean mCosTileBackgroundEnabled;
    private volatile boolean mRowTransparencyEnabled = true;
    private volatile boolean mRowTransparencyLockscreenEnabled = true;

    private NotificationRowSettingsCache(Context context) {
        mContext = context;
        mResolver = context.getContentResolver();
        refreshValues();
    }

    static synchronized NotificationRowSettingsCache get(Context context) {
        Context appContext = context.getApplicationContext();
        if (appContext == null) {
            appContext = context;
        }
        if (sInstance == null || sInstance.mContext != appContext) {
            if (sInstance != null) {
                sInstance.stopObserving();
            }
            sInstance = new NotificationRowSettingsCache(appContext);
        }
        return sInstance;
    }

    boolean isAlternateColorEnabled() {
        return mUseAlternateColor;
    }

    boolean isCosTileBackgroundEnabled() {
        return mCosTileBackgroundEnabled;
    }

    boolean isRowTransparencyEnabled() {
        return mRowTransparencyEnabled;
    }

    boolean isRowTransparencyLockscreenEnabled() {
        return mRowTransparencyLockscreenEnabled;
    }

    void addListener(Listener listener) {
        if (!mListeners.add(listener)) {
            return;
        }
        if (!mObserving) {
            startObserving();
        }
    }

    void removeListener(Listener listener) {
        if (!mListeners.remove(listener) || !mListeners.isEmpty()) {
            return;
        }
        stopObserving();
    }

    private void startObserving() {
        if (mObserving || mResolver == null) {
            return;
        }
        registerObserver(Settings.System.getUriFor(Settings.System.NOTIFICATION_BG_ALTERNATE_COLOR));
        if (MistQsMode.isEnabled()) {
            registerObserver(Settings.Secure.getUriFor(QsCosTileBackground.SETTING));
        }
        registerObserver(Settings.Secure.getUriFor(Settings.Secure.NOTIFICATION_ROW_TRANSPARENCY));
        registerObserver(Settings.Secure.getUriFor(
                Settings.Secure.NOTIFICATION_ROW_TRANSPARENCY_LOCKSCREEN));
        mObserving = true;
        refreshValues();
    }

    private void stopObserving() {
        if (!mObserving) {
            return;
        }
        mObserving = false;
        mHandler.removeCallbacks(mRefreshAndNotify);
        if (mResolver != null) {
            mResolver.unregisterContentObserver(mObserver);
        }
    }

    private void registerObserver(Uri uri) {
        if (uri == null) {
            return;
        }
        try {
            mResolver.registerContentObserver(uri, false, mObserver, UserHandle.USER_ALL);
        } catch (SecurityException e) {
            mResolver.registerContentObserver(uri, false, mObserver);
        }
    }

    private boolean readAlternateColor() {
        if (mResolver == null) {
            return false;
        }
        try {
            return Settings.System.getIntForUser(
                    mResolver,
                    Settings.System.NOTIFICATION_BG_ALTERNATE_COLOR,
                    0,
                    UserHandle.USER_CURRENT) != 0;
        } catch (SecurityException e) {
            return Settings.System.getInt(
                    mResolver,
                    Settings.System.NOTIFICATION_BG_ALTERNATE_COLOR,
                    0) != 0;
        }
    }

    private boolean readCosTileBackground() {
        if (mResolver == null || !MistQsMode.isEnabled()) {
            return false;
        }
        try {
            return QsCosTileBackground.isEnabled(mContext);
        } catch (SecurityException e) {
            return Settings.Secure.getInt(mResolver, QsCosTileBackground.SETTING, 0) != 0;
        }
    }

    private boolean readRowTransparency(String key) {
        if (mResolver == null) {
            return true;
        }
        try {
            return Settings.Secure.getIntForUser(
                    mResolver, key, 1, UserHandle.USER_CURRENT) != 0;
        } catch (SecurityException e) {
            return Settings.Secure.getInt(mResolver, key, 1) != 0;
        }
    }

    private void refreshValues() {
        mUseAlternateColor = readAlternateColor();
        mCosTileBackgroundEnabled = readCosTileBackground();
        mRowTransparencyEnabled = readRowTransparency(
                Settings.Secure.NOTIFICATION_ROW_TRANSPARENCY);
        mRowTransparencyLockscreenEnabled = readRowTransparency(
                Settings.Secure.NOTIFICATION_ROW_TRANSPARENCY_LOCKSCREEN);
    }

    private void refreshAndNotify() {
        final boolean oldAltColor = mUseAlternateColor;
        final boolean oldCosBg = mCosTileBackgroundEnabled;
        final boolean oldRowTrans = mRowTransparencyEnabled;
        final boolean oldLockTrans = mRowTransparencyLockscreenEnabled;

        refreshValues();

        final boolean colorChanged = oldAltColor != mUseAlternateColor
                || oldCosBg != mCosTileBackgroundEnabled;
        final boolean transparencyChanged = oldRowTrans != mRowTransparencyEnabled
                || oldLockTrans != mRowTransparencyLockscreenEnabled;

        if ((!colorChanged && !transparencyChanged) || mListeners.isEmpty()) {
            return;
        }

        final Listener[] snapshot = mListeners.toArray(new Listener[0]);
        for (Listener listener : snapshot) {
            if (colorChanged) {
                listener.onColorSettingsChanged();
            }
            if (transparencyChanged) {
                listener.onTransparencySettingsChanged();
            }
        }
    }
}
