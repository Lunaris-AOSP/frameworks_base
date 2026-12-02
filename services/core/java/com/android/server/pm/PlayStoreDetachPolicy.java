/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.pm;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.UserHandle;
import android.provider.Settings.Global;
import android.text.TextUtils;
import android.util.ArraySet;

final class PlayStoreDetachPolicy {
    private static final String VENDING_PACKAGE = "com.android.vending";
    private static final ArraySet<String> EMPTY = new ArraySet<>(0);

    private static volatile ArraySet<String> sDetachedApps = EMPTY;

    private PlayStoreDetachPolicy() {}

    static void init(Context context, Handler handler) {
        final ContentResolver resolver = context.getContentResolver();
        final ContentObserver observer = new ContentObserver(handler) {
            @Override
            public void onChange(boolean selfChange) {
                reload(resolver);
            }
        };
        resolver.registerContentObserver(
                Global.getUriFor(Global.PLAY_STORE_DETACH_ENABLED),
                false, observer, UserHandle.USER_ALL);
        resolver.registerContentObserver(
                Global.getUriFor(Global.PLAY_STORE_DETACH_APPS),
                false, observer, UserHandle.USER_ALL);
        reload(resolver);
    }

    private static void reload(ContentResolver resolver) {
        if (Global.getInt(resolver, Global.PLAY_STORE_DETACH_ENABLED, 0) == 0) {
            sDetachedApps = EMPTY;
            return;
        }
        final String raw = Global.getString(resolver, Global.PLAY_STORE_DETACH_APPS);
        if (TextUtils.isEmpty(raw)) {
            sDetachedApps = EMPTY;
            return;
        }
        final String[] parts = TextUtils.split(raw, ":");
        final ArraySet<String> apps = new ArraySet<>(parts.length);
        for (String pkg : parts) {
            if (!TextUtils.isEmpty(pkg) && !VENDING_PACKAGE.equals(pkg) && !"android".equals(pkg)) {
                apps.add(pkg);
            }
        }
        sDetachedApps = apps.isEmpty() ? EMPTY : apps;
    }

    static boolean isPackageDetached(String packageName) {
        final ArraySet<String> apps = sDetachedApps;
        return !apps.isEmpty() && packageName != null && apps.contains(packageName);
    }
}
