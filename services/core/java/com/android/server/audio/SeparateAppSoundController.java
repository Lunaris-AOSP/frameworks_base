/*
 * Copyright (C) 2026 Lunaris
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

package com.android.server.audio;

import android.annotation.NonNull;
import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioSystem;
import android.os.Handler;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Slog;

import java.io.PrintWriter;
import java.util.Arrays;

/**
 * Keeps the media of selected apps on the speaker while everything else, typically a game, plays
 * to Bluetooth.
 *
 * This class decides when that applies and for which UIDs. The routing itself is done by the
 * native audio policy, and {@link MediaFocusControl} lets the two sides play at the same time.
 */
class SeparateAppSoundController {
    private static final String TAG = "AS.SeparateAppSound";

    /** Written by the game space service while a game is in the foreground. */
    private static final String KEY_GAMING_MODE_ACTIVE = "ax_gaming_mode_active";

    private static final int[] NO_UIDS = new int[0];

    private final Context mContext;
    private final Handler mHandler;
    private final MediaFocusControl mMediaFocusControl;

    // Written on mHandler only.
    private volatile int[] mActiveUids = NO_UIDS;

    SeparateAppSoundController(@NonNull Context context, @NonNull Handler handler,
            @NonNull MediaFocusControl mediaFocusControl) {
        mContext = context;
        mHandler = handler;
        mMediaFocusControl = mediaFocusControl;
    }

    void onSystemReady() {
        final ContentObserver observer = new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange) {
                update();
            }
        };
        final ContentResolver resolver = mContext.getContentResolver();
        for (String key : new String[] {
                Settings.Secure.SEPARATE_APP_SOUND_ENABLED,
                Settings.Secure.SEPARATE_APP_SOUND_APPS,
                Settings.Secure.SEPARATE_APP_SOUND_GAMES_ONLY,
                KEY_GAMING_MODE_ACTIVE }) {
            resolver.registerContentObserver(Settings.Secure.getUriFor(key),
                    false /*notifyForDescendants*/, observer, UserHandle.USER_ALL);
        }

        final BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                update();
            }
        };
        mContext.registerReceiverAsUser(receiver, UserHandle.ALL,
                new IntentFilter(Intent.ACTION_USER_SWITCHED), null /*broadcastPermission*/,
                mHandler);
        // A reinstalled app has a new UID.
        final IntentFilter packageFilter = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        packageFilter.addDataScheme("package");
        mContext.registerReceiverAsUser(receiver, UserHandle.ALL, packageFilter,
                null /*broadcastPermission*/, mHandler);

        // Also reports the devices that are already connected.
        mContext.getSystemService(AudioManager.class).registerAudioDeviceCallback(
                new AudioDeviceCallback() {
                    @Override
                    public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
                        update();
                    }

                    @Override
                    public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
                        update();
                    }
                }, mHandler);
    }

    /** The restarted native audio policy has no pinned UIDs, so send them again. */
    void onAudioServerDied() {
        mHandler.post(() -> {
            if (mActiveUids.length > 0) {
                applyActiveUids();
            }
        });
    }

    private void update() {
        final int[] uids = computeUids();
        if (Arrays.equals(uids, mActiveUids)) {
            return;
        }
        Slog.i(TAG, "speaker uids: " + Arrays.toString(uids));
        mActiveUids = uids;
        applyActiveUids();
    }

    private void applyActiveUids() {
        final int[] uids = mActiveUids;
        final int status = AudioSystem.setSpeakerPinnedUids(uids);
        if (status != AudioSystem.SUCCESS) {
            Slog.e(TAG, "setSpeakerPinnedUids failed: " + status);
        }
        // Without the routing both apps would be heard on the same device, so keep normal focus.
        mMediaFocusControl.setSeparateSoundUids(status == AudioSystem.SUCCESS ? uids : NO_UIDS);
    }

    private int[] computeUids() {
        final ContentResolver resolver = mContext.getContentResolver();
        final int userId = ActivityManager.getCurrentUser();
        if (Settings.Secure.getIntForUser(resolver,
                Settings.Secure.SEPARATE_APP_SOUND_ENABLED, 0, userId) == 0) {
            return NO_UIDS;
        }
        if (Settings.Secure.getIntForUser(resolver,
                        Settings.Secure.SEPARATE_APP_SOUND_GAMES_ONLY, 1, userId) != 0
                && Settings.Secure.getIntForUser(resolver,
                        KEY_GAMING_MODE_ACTIVE, 0, userId) == 0) {
            return NO_UIDS;
        }
        final String packages = Settings.Secure.getStringForUser(resolver,
                Settings.Secure.SEPARATE_APP_SOUND_APPS, userId);
        if (TextUtils.isEmpty(packages) || !isExternalMediaOutputConnected()) {
            return NO_UIDS;
        }
        final PackageManager pm = mContext.getPackageManager();
        return Arrays.stream(packages.split(":"))
                .filter(pkg -> !pkg.isEmpty())
                .mapToInt(pkg -> {
                    try {
                        return pm.getPackageUidAsUser(pkg, userId);
                    } catch (PackageManager.NameNotFoundException e) {
                        return -1;
                    }
                })
                .filter(UserHandle::isApp)
                .sorted()
                .distinct()
                .toArray();
    }

    private boolean isExternalMediaOutputConnected() {
        for (AudioDeviceInfo device :
                AudioManager.getDevicesStatic(AudioManager.GET_DEVICES_OUTPUTS)) {
            switch (device.getType()) {
                case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                case AudioDeviceInfo.TYPE_BLE_HEADSET:
                case AudioDeviceInfo.TYPE_BLE_SPEAKER:
                case AudioDeviceInfo.TYPE_WIRED_HEADSET:
                case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
                case AudioDeviceInfo.TYPE_LINE_ANALOG:
                case AudioDeviceInfo.TYPE_USB_HEADSET:
                case AudioDeviceInfo.TYPE_USB_DEVICE:
                    return true;
                default:
                    break;
            }
        }
        return false;
    }

    void dump(PrintWriter pw) {
        pw.println("\nSeparate app sound, speaker uids: " + Arrays.toString(mActiveUids));
    }
}
