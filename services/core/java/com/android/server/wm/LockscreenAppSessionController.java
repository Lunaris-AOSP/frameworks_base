/*
 * SPDX-FileCopyrightText: 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.wm;

import static android.app.Activity.RESULT_CANCELED;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.os.Process.INVALID_UID;
import static android.view.Display.DEFAULT_DISPLAY;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.AppOpsManager;
import android.app.AppOpsManagerInternal;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManagerInternal;
import android.os.Binder;
import android.os.IBinder;
import android.os.Process;
import android.os.UserHandle;
import android.util.ArraySet;
import android.util.Slog;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.policy.IKeyguardDismissCallback;
import com.android.server.LocalServices;

import java.util.ArrayList;

final class LockscreenAppSessionController {

    private static final String TAG = "LockscreenAppSession";
    private static final String REASON_RESUME = "lockscreenAppUnlocked";
    private static final String REASON_KILL = "lockscreen app session";
    private static final long LAUNCH_TIMEOUT_MS = 5000L;
    private static final long RESUME_FALLBACK_MS = 800L;

    private static final int[] RESTRICTED_OPS = {
            AppOpsManager.OP_READ_EXTERNAL_STORAGE,
            AppOpsManager.OP_WRITE_EXTERNAL_STORAGE,
            AppOpsManager.OP_MANAGE_EXTERNAL_STORAGE,
            AppOpsManager.OP_READ_MEDIA_IMAGES,
            AppOpsManager.OP_WRITE_MEDIA_IMAGES,
            AppOpsManager.OP_READ_MEDIA_VIDEO,
            AppOpsManager.OP_WRITE_MEDIA_VIDEO,
            AppOpsManager.OP_READ_MEDIA_AUDIO,
            AppOpsManager.OP_WRITE_MEDIA_AUDIO,
            AppOpsManager.OP_READ_MEDIA_VISUAL_USER_SELECTED,
            AppOpsManager.OP_MANAGE_MEDIA,
            AppOpsManager.OP_ACCESS_MEDIA_LOCATION,
    };

    private static final String[] PRIVILEGED_PERMISSIONS = {
            Manifest.permission.WRITE_SECURE_SETTINGS,
            Manifest.permission.MANAGE_USERS,
            Manifest.permission.INTERACT_ACROSS_USERS_FULL,
            Manifest.permission.INSTALL_PACKAGES,
            Manifest.permission.DELETE_PACKAGES,
            Manifest.permission.GRANT_RUNTIME_PERMISSIONS,
            Manifest.permission.MANAGE_DOCUMENTS,
            Manifest.permission.MASTER_CLEAR,
            Manifest.permission.MANAGE_DEVICE_ADMINS,
            Manifest.permission.CONTROL_KEYGUARD,
    };

    private final ActivityTaskManagerService mService;
    private final Runnable mLaunchTimeout = this::onLaunchTimeout;
    private final Runnable mRefreshVisibility = this::refreshVisibility;

    @GuardedBy("mService.mGlobalLock")
    private Session mSession;

    @GuardedBy("mService.mGlobalLock")
    private PendingStart mPendingStart;

    private volatile int mRestrictedUid = INVALID_UID;

    LockscreenAppSessionController(ActivityTaskManagerService service) {
        mService = service;
    }

    boolean start(@NonNull String packageName, int userId) {
        final int uid = resolveEligibleUid(packageName, userId);
        if (uid == INVALID_UID) {
            return false;
        }
        final Session session;
        final Session previous;
        final ArrayList<String> processes = new ArrayList<>();
        synchronized (mService.mGlobalLock) {
            if (userId != mService.getCurrentUserId()
                    || !mService.mKeyguardController.isKeyguardLocked(DEFAULT_DISPLAY)
                    || !mService.mWindowManager.isKeyguardSecure(userId)) {
                return false;
            }
            previous = mSession;
            cancelPendingStartLocked();
            session = new Session(packageName, userId, uid, System.currentTimeMillis());
            mSession = session;
            mRestrictedUid = uid;
            collectProcessesLocked(session, processes);
            mService.mH.removeCallbacks(mLaunchTimeout);
            mService.mH.postDelayed(mLaunchTimeout, LAUNCH_TIMEOUT_MS);
        }
        final AppOpsManagerInternal appOps = LocalServices.getService(AppOpsManagerInternal.class);
        appOps.setUidOpsRestriction(uid, RESTRICTED_OPS, session.token);
        if (previous != null) {
            appOps.setUidOpsRestriction(previous.uid, null, previous.token);
        }
        for (int i = processes.size() - 1; i >= 0; i--) {
            mService.mAmInternal.killProcess(processes.get(i), uid, REASON_KILL);
        }
        Slog.i(TAG, "Started for " + packageName + " u" + userId);
        return true;
    }

    boolean isRestrictedUid(int uid) {
        return uid != INVALID_UID && uid == mRestrictedUid;
    }

    @GuardedBy("mService.mGlobalLock")
    boolean canShowWhenLocked(@NonNull ActivityRecord r, long createTime) {
        final Session session = mSession;
        return session != null
                && createTime >= session.startTime
                && r.mUserId == session.userId
                && r.getUid() == session.uid
                && session.packageName.equals(r.packageName);
    }

    @GuardedBy("mService.mGlobalLock")
    void onKeyguardStateChangedLocked(boolean keyguardLocked, @Nullable ActivityRecord top) {
        final Session session = mSession;
        if (session == null) {
            return;
        }
        if (!keyguardLocked) {
            endLocked(true);
            return;
        }
        if (session.userId != mService.getCurrentUserId()) {
            endLocked(false);
            return;
        }
        if (top != null && top.mUserId == session.userId
                && session.packageName.equals(top.packageName) && top.canShowWhenLocked()) {
            if (!session.launched) {
                session.launched = true;
                mService.mH.removeCallbacks(mLaunchTimeout);
            }
            return;
        }
        if (session.launched) {
            endLocked(false);
        }
    }

    @GuardedBy("mService.mGlobalLock")
    void onSleepLocked() {
        endLocked(false);
    }

    @GuardedBy("mService.mGlobalLock")
    boolean deferStartLocked(@NonNull String reason, @NonNull Intent intent,
            @Nullable String resolvedType, @Nullable ActivityInfo aInfo, int callingUid,
            @Nullable String callingPackage, @Nullable String callingFeatureId,
            int realCallingPid, int realCallingUid, @Nullable IBinder resultTo,
            @Nullable String resultWho, int requestCode, int userId) {
        final Session session = mSession;
        if (session == null || aInfo == null || REASON_RESUME.equals(reason)) {
            return false;
        }
        if (callingUid != session.uid && realCallingUid != session.uid) {
            return false;
        }
        if (session.packageName.equals(aInfo.packageName)
                && UserHandle.getUserId(aInfo.applicationInfo.uid) == session.userId) {
            return false;
        }
        cancelPendingStartLocked();
        final Intent replay = new Intent(intent);
        replay.removeFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT);
        final PendingStart pending = new PendingStart(replay, resolvedType, aInfo,
                callingUid, callingPackage, callingFeatureId, realCallingPid, realCallingUid,
                resultTo, resultWho, requestCode, userId);
        mPendingStart = pending;
        mService.mH.post(() -> requestUnlock(pending));
        Slog.i(TAG, "Deferred " + aInfo.getComponentName().flattenToShortString()
                + " until unlocked");
        return true;
    }

    @GuardedBy("mService.mGlobalLock")
    private void endLocked(boolean unlocked) {
        final Session session = mSession;
        if (session == null) {
            return;
        }
        mSession = null;
        mRestrictedUid = INVALID_UID;
        mService.mH.removeCallbacks(mLaunchTimeout);
        final PendingStart pending = mPendingStart;
        if (pending != null) {
            if (unlocked) {
                mService.mH.removeCallbacks(pending.mResumeFallback);
                mService.mH.postDelayed(pending.mResumeFallback, RESUME_FALLBACK_MS);
            } else {
                cancelPendingStartLocked();
            }
        }
        mService.mH.post(() -> LocalServices.getService(AppOpsManagerInternal.class)
                .setUidOpsRestriction(session.uid, null, session.token));
        if (!unlocked) {
            mService.mH.removeCallbacks(mRefreshVisibility);
            mService.mH.post(mRefreshVisibility);
        }
        Slog.i(TAG, "Ended for " + session.packageName + (unlocked ? " (unlocked)" : ""));
    }

    @GuardedBy("mService.mGlobalLock")
    private void cancelPendingStartLocked() {
        final PendingStart pending = mPendingStart;
        if (pending == null) {
            return;
        }
        mPendingStart = null;
        mService.mH.removeCallbacks(pending.mResumeFallback);
        if (pending.requestCode < 0) {
            return;
        }
        final ActivityRecord resultRecord = ActivityRecord.isInAnyTask(pending.resultTo);
        if (resultRecord != null) {
            resultRecord.sendResult(INVALID_UID, pending.resultWho, pending.requestCode,
                    RESULT_CANCELED, null, null, null);
        }
    }

    @GuardedBy("mService.mGlobalLock")
    private void collectProcessesLocked(@NonNull Session session,
            @NonNull ArrayList<String> out) {
        final ArraySet<WindowProcessController> processes =
                mService.mProcessMap.getProcesses(session.uid);
        if (processes == null) {
            return;
        }
        for (int i = processes.size() - 1; i >= 0; i--) {
            final WindowProcessController process = processes.valueAt(i);
            if (process.containsPackage(session.packageName)
                    && !process.hasForegroundServices()) {
                out.add(process.mName);
            }
        }
    }

    private int resolveEligibleUid(@NonNull String packageName, int userId) {
        final PackageManagerInternal pm = LocalServices.getService(PackageManagerInternal.class);
        final int uid = pm.getPackageUid(packageName, 0, userId);
        if (uid < 0 || UserHandle.getAppId(uid) < Process.FIRST_APPLICATION_UID) {
            return INVALID_UID;
        }
        if (pm.isPackageSuspended(packageName, userId)) {
            return INVALID_UID;
        }
        final ComponentName home = pm.getDefaultHomeActivity(userId);
        if (home != null && packageName.equals(home.getPackageName())) {
            return INVALID_UID;
        }
        final ComponentName systemUi = pm.getSystemUiServiceComponent();
        if (systemUi != null && packageName.equals(systemUi.getPackageName())) {
            return INVALID_UID;
        }
        for (String permission : PRIVILEGED_PERMISSIONS) {
            if (mService.mContext.checkPermission(permission, -1, uid) == PERMISSION_GRANTED) {
                return INVALID_UID;
            }
        }
        if (isGuardedBySandbox(packageName, userId)) {
            return INVALID_UID;
        }
        return uid;
    }

    private static boolean isGuardedBySandbox(@NonNull String packageName, int userId) {
        try {
            final AxSandboxService sandbox = AxSandboxService.getInstance();
            return sandbox.hasAppLock(packageName, userId)
                    || sandbox.isPackageHidden(packageName, userId)
                    || sandbox.isPackageHiddenFromLauncher(packageName, userId);
        } catch (RuntimeException e) {
            Slog.w(TAG, "Sandbox state unavailable for " + packageName, e);
            return true;
        }
    }

    private void requestUnlock(@NonNull PendingStart pending) {
        CharSequence label;
        try {
            label = pending.activityInfo.loadLabel(mService.mContext.getPackageManager());
        } catch (RuntimeException e) {
            label = pending.activityInfo.packageName;
        }
        final CharSequence message = mService.mContext.getString(
                R.string.lockscreen_app_unlock_to_open, label);
        synchronized (mService.mGlobalLock) {
            if (mPendingStart != pending) {
                return;
            }
            mService.mWindowManager.mPolicy.dismissKeyguardLw(pending, message);
        }
    }

    private void resume(@NonNull PendingStart pending) {
        synchronized (mService.mGlobalLock) {
            if (mPendingStart != pending) {
                return;
            }
            mPendingStart = null;
            mService.mH.removeCallbacks(pending.mResumeFallback);
        }
        final long ident = Binder.clearCallingIdentity();
        try {
            mService.getActivityStartController().startActivityInPackage(pending.callingUid,
                    pending.realCallingPid, pending.realCallingUid, pending.callingPackage,
                    pending.callingFeatureId, pending.intent, pending.resolvedType,
                    pending.resultTo, pending.resultWho, pending.requestCode, 0, null,
                    pending.userId, null, REASON_RESUME, false, null, false);
        } catch (RuntimeException e) {
            Slog.w(TAG, "Unable to resume deferred start", e);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private void cancel(@NonNull PendingStart pending) {
        synchronized (mService.mGlobalLock) {
            if (mPendingStart == pending) {
                cancelPendingStartLocked();
            }
        }
    }

    private void onLaunchTimeout() {
        synchronized (mService.mGlobalLock) {
            final Session session = mSession;
            if (session != null && !session.launched) {
                endLocked(false);
            }
        }
    }

    private void refreshVisibility() {
        synchronized (mService.mGlobalLock) {
            mService.mRootWindowContainer.ensureActivitiesVisible();
        }
    }

    private static final class Session {
        final String packageName;
        final int userId;
        final int uid;
        final long startTime;
        final IBinder token = new Binder();
        boolean launched;

        Session(String packageName, int userId, int uid, long startTime) {
            this.packageName = packageName;
            this.userId = userId;
            this.uid = uid;
            this.startTime = startTime;
        }
    }

    private final class PendingStart extends IKeyguardDismissCallback.Stub {
        final Intent intent;
        final String resolvedType;
        final ActivityInfo activityInfo;
        final int callingUid;
        final String callingPackage;
        final String callingFeatureId;
        final int realCallingPid;
        final int realCallingUid;
        final IBinder resultTo;
        final String resultWho;
        final int requestCode;
        final int userId;
        final Runnable mResumeFallback = () -> resume(this);

        PendingStart(Intent intent, String resolvedType, ActivityInfo activityInfo,
                int callingUid, String callingPackage, String callingFeatureId,
                int realCallingPid, int realCallingUid, IBinder resultTo, String resultWho,
                int requestCode, int userId) {
            this.intent = intent;
            this.resolvedType = resolvedType;
            this.activityInfo = activityInfo;
            this.callingUid = callingUid;
            this.callingPackage = callingPackage;
            this.callingFeatureId = callingFeatureId;
            this.realCallingPid = realCallingPid;
            this.realCallingUid = realCallingUid;
            this.resultTo = resultTo;
            this.resultWho = resultWho;
            this.requestCode = requestCode;
            this.userId = userId;
        }

        @Override
        public void onDismissError() {
            mService.mH.post(() -> cancel(this));
        }

        @Override
        public void onDismissSucceeded() {
            mService.mH.post(() -> resume(this));
        }

        @Override
        public void onDismissCancelled() {
            mService.mH.post(() -> cancel(this));
        }
    }
}
