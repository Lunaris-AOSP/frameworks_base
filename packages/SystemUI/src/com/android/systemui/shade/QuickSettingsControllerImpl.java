/*
 * Copyright (C) 2022 The Android Open Source Project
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


package com.android.systemui.shade;

import static android.view.WindowInsets.Type.ime;

import static com.android.systemui.Flags.shadeQsvisibleLogic;
import static com.android.systemui.classifier.Classifier.QS_COLLAPSE;
import static com.android.systemui.shade.NotificationPanelViewController.COUNTER_PANEL_OPEN_QS;
import static com.android.systemui.shade.NotificationPanelViewController.FLING_COLLAPSE;
import static com.android.systemui.shade.NotificationPanelViewController.FLING_EXPAND;
import static com.android.systemui.shade.NotificationPanelViewController.FLING_HIDE;
import static com.android.systemui.shade.NotificationPanelViewController.QS_PARALLAX_AMOUNT;
import static com.android.systemui.statusbar.StatusBarState.KEYGUARD;
import static com.android.systemui.statusbar.StatusBarState.SHADE;
import static com.android.systemui.util.DumpUtilsKt.asIndenting;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Fragment;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.Region;
import android.provider.Settings;
import android.util.IndentingPrintWriter;
import android.util.Log;
import android.util.MathUtils;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import com.android.app.animation.Interpolators;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.jank.Cuj;
import com.android.internal.jank.InteractionJankMonitor;
import com.android.internal.logging.MetricsLogger;
import com.android.internal.logging.nano.MetricsProto;
import com.android.internal.policy.ScreenDecorationsUtils;
import com.android.internal.policy.SystemBarUtils;
import com.android.systemui.DejankUtils;
import com.android.systemui.Dumpable;
import com.android.systemui.classifier.Classifier;
import com.android.systemui.communal.ui.viewmodel.CommunalTransitionViewModel;
import com.android.systemui.dagger.SysUISingleton;
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryFaceAuthInteractor;
import com.android.systemui.dump.DumpManager;
import com.android.systemui.fragments.FragmentHostManager;
import com.android.systemui.media.controls.domain.pipeline.MediaDataManager;
import com.android.systemui.media.controls.ui.controller.MediaHierarchyManager;
import com.android.systemui.plugins.FalsingManager;
import com.android.systemui.plugins.qs.QS;
import com.android.systemui.qs.LunarisQsMotion;
import com.android.systemui.qs.flags.QSComposeFragment;
import com.android.systemui.qs.panels.shared.model.AxQsPanelMode;
import com.android.systemui.qs.panels.shared.model.LunarisQsAnimationStyle;
import com.android.systemui.res.R;
import com.android.systemui.scene.shared.flag.SceneContainerFlag;
import com.android.systemui.screenrecord.ScreenRecordUxController;
import com.android.systemui.shade.data.repository.ShadeRepository;
import com.android.systemui.shade.domain.interactor.ShadeInteractor;
import com.android.systemui.shade.shared.flag.ShadeWindowGoesAround;
import com.android.systemui.shared.system.QuickStepContract;
import com.android.systemui.statusbar.LockscreenShadeTransitionController;
import com.android.systemui.statusbar.NotificationRemoteInputManager;
import com.android.systemui.statusbar.NotificationShadeDepthController;
import com.android.systemui.statusbar.PulseExpansionHandler;
import com.android.systemui.statusbar.QsFrameTranslateController;
import com.android.systemui.statusbar.StatusBarState;
import com.android.systemui.statusbar.notification.domain.interactor.ActiveNotificationsInteractor;
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow;
import com.android.systemui.statusbar.notification.stack.AmbientState;
import com.android.systemui.statusbar.notification.stack.AxAmbientStateEx;
import com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout;
import com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayoutController;
import com.android.systemui.statusbar.notification.stack.StackStateAnimator;
import com.android.systemui.statusbar.NTForbiddenSwipeDownQSController;
import com.android.systemui.statusbar.phone.KeyguardBypassController;
import com.android.systemui.statusbar.phone.KeyguardStatusBarView;
import com.android.systemui.statusbar.phone.LightBarController;
import com.android.systemui.statusbar.phone.LockscreenGestureLogger;
import com.android.systemui.statusbar.phone.ScrimController;
import com.android.systemui.statusbar.phone.ShadeTouchableRegionManager;
import com.android.systemui.statusbar.phone.StatusBarKeyguardViewManager;
import com.android.systemui.statusbar.policy.CastController;
import com.android.systemui.statusbar.policy.KeyguardStateController;
import com.android.systemui.statusbar.policy.SplitShadeStateController;
import com.android.systemui.tuner.TunerService;
import com.android.systemui.util.InteractionBoost;
import com.android.systemui.util.LargeScreenUtils;
import com.android.systemui.util.ScrimUtils;
import com.android.systemui.util.kotlin.JavaAdapter;
import com.android.systemui.utils.windowmanager.WindowManagerProvider;

import com.axion.applocker.AxAppLockerHelper;
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow;
import com.android.systemui.statusbar.notification.collection.NotificationEntry;
import android.service.notification.StatusBarNotification;
import android.view.View;

import lineageos.providers.LineageSettings;

import dalvik.annotation.optimization.NeverCompile;

import dagger.Lazy;

import kotlin.Unit;

import java.io.PrintWriter;

import javax.inject.Inject;
import javax.inject.Provider;

/** Handles QuickSettings touch handling, expansion and animation state. */
@SysUISingleton
public class QuickSettingsControllerImpl implements QuickSettingsController, Dumpable {
    public static final String TAG = "QuickSettingsController";

    public static final int SHADE_BACK_ANIM_SCALE_MULTIPLIER = 100;

    private static final String STATUS_BAR_QUICK_QS_PULLDOWN =
            "lineagesystem:" + LineageSettings.System.STATUS_BAR_QUICK_QS_PULLDOWN;
    private static final String QS_SPLIT_SHADE_SETTING =
            "system:" + Settings.System.QS_SPLIT_SHADE;
    private static final String QS_BOUNCE_EFFECT_SETTING = "system:qs_bounce_effect";
    private static final String NOTIFICATION_ROW_TRANSPARENCY =
            Settings.Secure.NOTIFICATION_ROW_TRANSPARENCY;
    private static final String NOTIFICATION_ROW_TRANSPARENCY_LOCKSCREEN =
            Settings.Secure.NOTIFICATION_ROW_TRANSPARENCY_LOCKSCREEN;

    private QS mQs;
    private final Lazy<NotificationPanelViewController> mPanelViewControllerLazy;

    private final NotificationPanelView mPanelView;
    private final Lazy<LargeScreenHeaderHelper> mLargeScreenHeaderHelperLazy;
    private final KeyguardStatusBarView mKeyguardStatusBar;
    private final FrameLayout mQsFrame;

    private final QsFrameTranslateController mQsFrameTranslateController;
    private final PulseExpansionHandler mPulseExpansionHandler;
    private final StatusBarKeyguardViewManager mStatusBarKeyguardViewManager;
    private final LightBarController mLightBarController;
    private final NotificationStackScrollLayoutController mNotificationStackScrollLayoutController;
    private final LockscreenShadeTransitionController mLockscreenShadeTransitionController;
    private final NotificationShadeDepthController mDepthController;
    private final ShadeHeaderController mShadeHeaderController;
    private final ShadeTouchableRegionManager mShadeTouchableRegionManager;
    private final Provider<StatusBarLongPressGestureDetector> mStatusBarLongPressGestureDetector;
    private final KeyguardStateController mKeyguardStateController;
    private final KeyguardBypassController mKeyguardBypassController;
    private final NotificationRemoteInputManager mRemoteInputManager;
    private VelocityTracker mQsVelocityTracker;
    private final ScrimController mScrimController;
    private final MediaDataManager mMediaDataManager;
    private final MediaHierarchyManager mMediaHierarchyManager;
    private final AmbientState mAmbientState;
    private final ScreenRecordUxController mRecordingController;
    private final LockscreenGestureLogger mLockscreenGestureLogger;
    private final ShadeLogger mShadeLog;
    private final DeviceEntryFaceAuthInteractor mDeviceEntryFaceAuthInteractor;
    private final CastController mCastController;
    private final SplitShadeStateController mSplitShadeStateController;
    private final Lazy<InteractionJankMonitor> mInteractionJankMonitorLazy;
    private final ShadeRepository mShadeRepository;
    private final ShadeInteractor mShadeInteractor;
    private final ActiveNotificationsInteractor mActiveNotificationsInteractor;
    private final Lazy<CommunalTransitionViewModel> mCommunalTransitionViewModelLazy;
    private final JavaAdapter mJavaAdapter;
    private final FalsingManager mFalsingManager;
    private final AccessibilityManager mAccessibilityManager;
    private final MetricsLogger mMetricsLogger;
    private final Resources mResources;
    private final TunerService mTunerService;

    /** Whether the notifications are displayed full width (no margins on the side). */
    private boolean mIsFullWidth;
    private int mTouchSlop;
    private float mSlopMultiplier;
    /** the current {@link StatusBarState} */
    private int mBarState;
    private int mStatusBarMinHeight;
    private boolean mScrimEnabled = true;
    private int mScrimCornerRadius;
    private int mScreenCornerRadius;
    private boolean mUseLargeScreenShadeHeader;
    private int mLargeScreenShadeHeaderHeight;
    private int mDisplayRightInset = 0; // in pixels
    private int mDisplayLeftInset = 0; // in pixels
    private boolean mSplitShadeEnabled;
    /**
     * The padding between the start of notifications and the qs boundary on the lockscreen.
     * On lockscreen, notifications aren't inset this extra amount, but we still want the
     * qs boundary to be padded.
     */
    private int mLockscreenNotificationPadding;
    private int mSplitShadeNotificationsScrimMarginBottom;
    private boolean mDozing;
    private boolean mEnableClipping;
    private int mFalsingThreshold;
    /**
     * Position of the qs bottom during the full shade transition. This is needed as the toppadding
     * can change during state changes, which makes it much harder to do animations
     */
    private int mTransitionToFullShadePosition;
    private boolean mCollapsedOnDown;
    private long mSeparateShadeGestureDownTime = -1L;
    private boolean mSeparateShadeGesturePending;
    private boolean mSeparateShadeGestureOpensQs;
    private float mShadeExpandedHeight = 0;
    private boolean mLastShadeFlingWasExpanding;

    private float mInitialHeightOnTouch;
    private float mInitialTouchX;
    private float mInitialTouchY;
    /** whether current touch Y delta is above falsing threshold */
    private boolean mTouchAboveFalsingThreshold;
    /** pointerId of the pointer we're currently tracking */
    private int mTrackingPointer;

    /** Indicates QS is at its max height */
    private boolean mFullyExpanded;
    private boolean mExpandedWhenExpandingStarted;
    private boolean mAnimatingHiddenFromCollapsed;
    private boolean mVisible;
    private float mExpansionHeight;
    /**
     * QS height when QS expansion fraction is 0 so when QS is collapsed. That state doesn't really
     * exist for split shade so currently this value is always 0 then.
     */
    private int mMinExpansionHeight;
    /** QS height when QS expansion fraction is 1 so qs is fully expanded */
    private int mMaxExpansionHeight;
    /** Expansion fraction of the notification shade */
    private float mShadeExpandedFraction;
    private float mLastOverscroll;
    private boolean mExpansionFromOverscroll;
    private boolean mExpansionEnabledPolicy = true;
    private boolean mExpansionEnabledAmbient = true;
    private float mQuickQsHeaderHeight;
    private int mQsPanelPaddingTop;
    private boolean mLastMediaVisibility = false;
    /**
     * Determines if QS should be already expanded when expanding shade.
     * Used for split shade, two finger gesture as well as accessibility shortcut to QS.
     * It needs to be set when movement starts as it resets at the end of expansion/collapse.
     */
    private boolean mTwoFingerExpandPossible;
    /** Whether the ongoing gesture might both trigger the expansion in both the view and QS. */
    private boolean mConflictingExpansionGesture;
    /**
     * If we are in a panel collapsing motion, we reset scrollY of our scroll view but still
     * need to take this into account in our panel height calculation.
     */
    private boolean mAnimatorExpand;

    /**
     * The gesture inset currently in effect -- used to decide whether a back gesture should
     * receive a horizontal swipe inwards from the left/right vertical edge of the screen.
     * We cache this on ACTION_DOWN, and query it during both ACTION_DOWN and ACTION_MOVE events.
     */
    private Insets mCachedGestureInsets;

    /**
     * The window width currently in effect -- used together with
     * {@link QuickSettingsControllerImpl#mCachedGestureInsets} to decide whether a back gesture should
     * receive a horizontal swipe inwards from the left/right vertical edge of the screen.
     * We cache this on ACTION_DOWN, and query it during both ACTION_DOWN and ACTION_MOVE events.
     */
    private int mCachedWindowWidth;
    private boolean mQsExpansionFromLeft;
    private long mQsExpansionOriginDownTime = -1L;
    private final int[] mQsExpansionOriginLocation = new int[2];

    /**
     * The amount of progress we are currently in if we're transitioning to the full shade.
     * 0.0f means we're not transitioning yet, while 1 means we're all the way in the full
     * shade. This value can also go beyond 1.1 when we're overshooting!
     */
    private float mTransitioningToFullShadeProgress;
    /** Distance a full shade transition takes in order for qs to fully transition to the shade. */
    private int mDistanceForFullShadeTransition;
    private boolean mStackScrollerOverscrolling;
    /** Indicates QS is animating - set by flingQs */
    private boolean mAnimating;
    /** Whether the current animator is resetting the qs translation. */
    private boolean mIsTranslationResettingAnimator;
    /** Whether the current animator is resetting the pulse expansion after a drag down. */
    private boolean mIsPulseExpansionResettingAnimator;
    /** The translation amount for QS for the full shade transition. */
    private float mTranslationForFullShadeTransition;
    /** Should we animate the next bounds update. */
    private boolean mAnimateNextNotificationBounds;
    /** The delay for the next bounds animation. */
    private long mNotificationBoundsAnimationDelay;
    /** The duration of the notification bounds animation. */
    private long mNotificationBoundsAnimationDuration;

    private int mOneFingerQuickSettingsIntercept;
    private boolean mQsSplitShadeEnabledLegacy;
    private float mShadeOverScrollAmount;
    private float mQsOverscroll;
    /** Overscroll applied through the QS plug-in API, e.g. lockscreen split shade. */
    private float mQsOverScrollAmount;
    private boolean mSwipeInProgress = false;
    private final LunarisQsPanelSwipeController mPanelSwipeController;
    private boolean mPanelSwipeInProgress;
    private boolean mBounceEnabled = true;
    /** Coalesces QS translation while a spring frame updates height and overscroll together. */
    private boolean mBatchingQsExpansionUpdates;
    private float mLastMiuiShadeExpansion = -1f;
    private boolean mLastMiuiShadeEnabled;
    private boolean mLastMiuiShadeFromLeft;
    private boolean mLastMiuiShadeReveal;
    private float mLastTransparencyBoundaryFraction = Float.NaN;
    private final Runnable mUpdateTransparencyRunnable = this::runUpdateTransparency;

    private final Region mInterceptRegion = new Region();
    /** The end bounds of a clipping animation. */
    private final Rect mClippingAnimationEndBounds = new Rect();
    private final Rect mLastClipBounds = new Rect();

    /** The animator for the qs clipping bounds. */
    private ValueAnimator mClippingAnimator = null;
    /** The main animator for QS expansion */
    private ValueAnimator mExpansionAnimator;
    /** The animator for QS size change */
    private ValueAnimator mSizeChangeAnimator;

    private ExpansionHeightListener mExpansionHeightListener;
    private ApplyClippingImmediatelyListener mApplyClippingImmediatelyListener;
    private FlingQsWithoutClickListener mFlingQsWithoutClickListener;
    private ExpansionHeightSetToMaxListener mExpansionHeightSetToMaxListener;
    private final QS.HeightListener mQsHeightListener = this::onHeightChanged;
    private final QS.QqsHeightListener mQqsHeightListener = new QS.QqsHeightListener() {
        @Override
        public void onQqsHeightChanged() {
            updateHeightsOnShadeLayoutChange();
            mPanelViewControllerLazy.get().positionClockAndNotifications();
        }
    };
    private final Runnable mQsCollapseExpandAction = this::collapseOrExpandQs;
    private final QS.ScrollListener mQsScrollListener = this::onScroll;

    private final WindowManagerProvider mWindowManagerProvider;
    @Inject Lazy<AxQsShadePolicy> mAxQsShadePolicy;

    @Inject
    public QuickSettingsControllerImpl(
            Lazy<NotificationPanelViewController> panelViewControllerLazy,
            NotificationPanelView panelView,
            QsFrameTranslateController qsFrameTranslateController,
            PulseExpansionHandler pulseExpansionHandler,
            NotificationRemoteInputManager remoteInputManager,
            StatusBarKeyguardViewManager statusBarKeyguardViewManager,
            LightBarController lightBarController,
            NotificationStackScrollLayoutController notificationStackScrollLayoutController,
            LockscreenShadeTransitionController lockscreenShadeTransitionController,
            NotificationShadeDepthController notificationShadeDepthController,
            ShadeHeaderController shadeHeaderController,
            ShadeTouchableRegionManager shadeTouchableRegionManager,
            Provider<StatusBarLongPressGestureDetector> statusBarLongPressGestureDetector,
            KeyguardStateController keyguardStateController,
            KeyguardBypassController keyguardBypassController,
            ScrimController scrimController,
            MediaDataManager mediaDataManager,
            MediaHierarchyManager mediaHierarchyManager,
            AmbientState ambientState,
            ScreenRecordUxController recordingController,
            FalsingManager falsingManager,
            AccessibilityManager accessibilityManager,
            LockscreenGestureLogger lockscreenGestureLogger,
            MetricsLogger metricsLogger,
            Lazy<InteractionJankMonitor> interactionJankMonitorLazy,
            ShadeLogger shadeLog,
            DumpManager dumpManager,
            DeviceEntryFaceAuthInteractor deviceEntryFaceAuthInteractor,
            ShadeRepository shadeRepository,
            ShadeInteractor shadeInteractor,
            ActiveNotificationsInteractor activeNotificationsInteractor,
            JavaAdapter javaAdapter,
            CastController castController,
            SplitShadeStateController splitShadeStateController,
            Lazy<CommunalTransitionViewModel> communalTransitionViewModelLazy,
            Lazy<LargeScreenHeaderHelper> largeScreenHeaderHelperLazy,
            WindowManagerProvider windowManagerProvider,
            TunerService tunerService
    ) {
        SceneContainerFlag.assertInLegacyMode();
        mPanelViewControllerLazy = panelViewControllerLazy;
        mPanelView = panelView;
        mLargeScreenHeaderHelperLazy = largeScreenHeaderHelperLazy;
        mQsFrame = mPanelView.findViewById(R.id.qs_frame);
        mKeyguardStatusBar = mPanelView.findViewById(R.id.keyguard_header);
        mResources = mPanelView.getResources();
        mSplitShadeStateController = splitShadeStateController;
        mSplitShadeEnabled = mSplitShadeStateController.shouldUseSplitNotificationShade(mResources);
        mQsFrameTranslateController = qsFrameTranslateController;
        mPulseExpansionHandler = pulseExpansionHandler;
        pulseExpansionHandler.setPulseExpandAbortListener(() -> {
            if (mQs != null) {
                mQs.animateHeaderSlidingOut();
            }
        });
        mRemoteInputManager = remoteInputManager;
        mStatusBarKeyguardViewManager = statusBarKeyguardViewManager;
        mLightBarController = lightBarController;
        mNotificationStackScrollLayoutController = notificationStackScrollLayoutController;
        mLockscreenShadeTransitionController = lockscreenShadeTransitionController;
        mDepthController = notificationShadeDepthController;
        mShadeHeaderController = shadeHeaderController;
        mShadeTouchableRegionManager = shadeTouchableRegionManager;
        mStatusBarLongPressGestureDetector = statusBarLongPressGestureDetector;
        mKeyguardStateController = keyguardStateController;
        mKeyguardBypassController = keyguardBypassController;
        mScrimController = scrimController;
        mMediaDataManager = mediaDataManager;
        mMediaHierarchyManager = mediaHierarchyManager;
        mAmbientState = ambientState;
        mRecordingController = recordingController;
        mFalsingManager = falsingManager;
        mAccessibilityManager = accessibilityManager;

        mLockscreenGestureLogger = lockscreenGestureLogger;
        mMetricsLogger = metricsLogger;
        mShadeLog = shadeLog;
        mDeviceEntryFaceAuthInteractor = deviceEntryFaceAuthInteractor;
        mCastController = castController;
        mInteractionJankMonitorLazy = interactionJankMonitorLazy;
        mShadeRepository = shadeRepository;
        mShadeInteractor = shadeInteractor;
        mActiveNotificationsInteractor = activeNotificationsInteractor;
        mCommunalTransitionViewModelLazy = communalTransitionViewModelLazy;
        mJavaAdapter = javaAdapter;
        mTunerService = tunerService;

        mLockscreenShadeTransitionController.addCallback(new LockscreenShadeTransitionCallback());

        dumpManager.registerDumpable(this);

        mWindowManagerProvider = windowManagerProvider;
        mPanelSwipeController = new LunarisQsPanelSwipeController(
                ViewConfiguration.get(mPanelView.getContext()),
                new LunarisQsPanelSwipeController.Callback() {
                    @Override
                    public boolean canStart(MotionEvent event) {
                        return canStartPanelSwipe(event);
                    }

                    @Override
                    public boolean isShowingQs() {
                        return getExpanded() || isExpandImmediate();
                    }

                    @Override
                    public int width() {
                        return mQsFrame.getWidth();
                    }

                    @Override
                    public void onStarted(float progress) {
                        mPanelSwipeInProgress = true;
                        mNotificationStackScrollLayoutController.getView()
                                .setPanelSwipeInProgress(true);
                        int width = mQsFrame.getWidth();
                        mNotificationStackScrollLayoutController.getView()
                                .setPanelSwipeProgress(progress, 0f, 0f, 0f, width);
                        mPanelViewControllerLazy.get().onPanelSwipeStarted();
                        if (mQsVelocityTracker != null) {
                            mQsVelocityTracker.recycle();
                            mQsVelocityTracker = null;
                        }
                        mNotificationStackScrollLayoutController.getView().setTranslationX(
                                -width * progress);
                        mQs.setPanelSwipeOverscroll(0f);
                        mQs.setPanelSwipeLag(0f, 0f);
                        mQs.setPanelSwipeProgress(progress);
                        mQs.setForceQsEvent(false);
                        setTracking(false);
                        mConflictingExpansionGesture = false;
                        mAnimateNextNotificationBounds = false;
                        if (mClippingAnimator != null) {
                            mClippingAnimator.removeAllListeners();
                            mClippingAnimator.removeAllUpdateListeners();
                            mClippingAnimator.cancel();
                            mClippingAnimator = null;
                            mIsTranslationResettingAnimator = false;
                            mIsPulseExpansionResettingAnimator = false;
                        }
                        setExpandImmediate(false);
                        mNotificationStackScrollLayoutController.setShouldShowShelfOnly(false);
                        setExpansionHeight(getMinExpansionHeight());
                        updateQsState();
                        updateExpansion();
                        mNotificationStackScrollLayoutController.updateTopPadding(
                                calculateNotificationsTopPadding(false, 0, mShadeExpandedFraction),
                                false);
                    }

                    @Override
                    public void onProgress(
                            float progress, float overscroll, float midLag, float tailLag) {
                        if (!isPanelSwipeEnabled()) {
                            cancelPanelSwipe();
                            return;
                        }
                        int width = mQsFrame.getWidth();
                        mQs.setPanelSwipeOverscroll(overscroll);
                        mQs.setPanelSwipeLag(midLag, tailLag);
                        mQs.setPanelSwipeProgress(progress);
                        mNotificationStackScrollLayoutController.getView().setTranslationX(
                                -width * (progress
                                        + overscroll * LunarisQsMotion.PANEL_SWIPE_OVERSCROLL_SHIFT));
                        mNotificationStackScrollLayoutController.getView()
                                .setPanelSwipeProgress(progress, overscroll, midLag, tailLag, width);
                    }

                    @Override
                    public void onFinished(boolean showQs) {
                        if (mQs != null) {
                            mQs.setForceQsEvent(showQs);
                            setExpandImmediate(showQs);
                            setExpansionHeight(showQs
                                    ? getMaxExpansionHeight() : getMinExpansionHeight());
                            mNotificationStackScrollLayoutController.setShouldShowShelfOnly(showQs);
                            updateQsState();
                            updateExpansion();
                            mQs.setPanelSwipeOverscroll(0f);
                            mQs.setPanelSwipeLag(0f, 0f);
                            mQs.setPanelSwipeProgress(-1f);
                        }
                        mNotificationStackScrollLayoutController.getView().setTranslationX(0f);
                        mNotificationStackScrollLayoutController.getView()
                                .setPanelSwipeInProgress(false);
                        mPanelSwipeInProgress = false;
                    }
                });
    }

    boolean isPanelSwipeEnabled() {
        return mQs != null && mBarState == StatusBarState.SHADE && !mDozing
                && !mSplitShadeEnabled && isMistQsEnabled()
                && mAxQsShadePolicy.get().isPanelSwipeEnabled();
    }

    private boolean canStartPanelSwipe(MotionEvent event) {
        if (!isPanelSwipeEnabled() || mShadeExpandedFraction < 1f
                || !mExpansionEnabledPolicy || isLockscreenQsDisabled()
                || mRemoteInputManager.isRemoteInputActive() || isCustomizing()
                || disallowTouches() || isTracking() || isExpansionAnimating()
                || mNotificationStackScrollLayoutController.isLongPressInProgress()
                || mPanelViewControllerLazy.get().isClosing()
                || mPanelViewControllerLazy.get().isTracking()) {
            return false;
        }
        updateGestureInsetsCache();
        if (shouldBackBypassQuickSettings(event.getX())
                || mPanelViewControllerLazy.get().isInGestureNavHomeHandleArea(event.getY())) {
            return false;
        }
        return getExpanded() || isExpandImmediate() || mPanelSwipeInProgress
                || mNotificationStackScrollLayoutController.getChildAtRawPosition(
                        event.getRawX(), event.getRawY()) == null;
    }

    boolean onInterceptPanelSwipe(MotionEvent event) {
        if (!isPanelSwipeEnabled()) {
            cancelPanelSwipe();
            return false;
        }
        return mPanelSwipeController.onInterceptTouchEvent(event);
    }

    boolean handlePanelSwipe(MotionEvent event) {
        if (!isPanelSwipeEnabled()) {
            cancelPanelSwipe();
            return false;
        }
        return mPanelSwipeController.onTouchEvent(event);
    }

    void cancelPanelSwipe() {
        mPanelSwipeController.cancel();
    }

    @VisibleForTesting
    void setQs(QS qs) {
        mQs = qs;
    }

    void setExpansionHeightListener(ExpansionHeightListener listener) {
        mExpansionHeightListener = listener;
    }

    void setApplyClippingImmediatelyListener(ApplyClippingImmediatelyListener listener) {
        mApplyClippingImmediatelyListener = listener;
    }

    void setFlingQsWithoutClickListener(FlingQsWithoutClickListener listener) {
        mFlingQsWithoutClickListener = listener;
    }

    void setExpansionHeightSetToMaxListener(ExpansionHeightSetToMaxListener callback) {
        mExpansionHeightSetToMaxListener = callback;
    }

    void loadDimens() {
        final ViewConfiguration configuration = ViewConfiguration.get(this.mPanelView.getContext());
        mTouchSlop = configuration.getScaledTouchSlop();
        mSlopMultiplier = configuration.getScaledAmbiguousGestureMultiplier();
        mStatusBarMinHeight = SystemBarUtils.getStatusBarHeight(mPanelView.getContext());
        mScrimCornerRadius = mResources.getDimensionPixelSize(
                R.dimen.notification_scrim_corner_radius);
        mScreenCornerRadius = (int) ScreenDecorationsUtils.getWindowCornerRadius(
                mPanelView.getContext());
        mFalsingThreshold = mResources.getDimensionPixelSize(R.dimen.qs_falsing_threshold);
        mLockscreenNotificationPadding = mResources.getDimensionPixelSize(
                R.dimen.notification_side_paddings);
        mDistanceForFullShadeTransition = mResources.getDimensionPixelSize(
                R.dimen.lockscreen_shade_qs_transition_distance);
    }

    void updateResources() {
        cancelPanelSwipe();
        mSplitShadeEnabled = mSplitShadeStateController.shouldUseSplitNotificationShade(mResources);
        updateQsSplitShadeState();
        mSplitShadeNotificationsScrimMarginBottom =
                mResources.getDimensionPixelSize(
                        R.dimen.split_shade_notifications_scrim_margin_bottom);

        mUseLargeScreenShadeHeader =
                LargeScreenUtils.shouldUseLargeScreenShadeHeader(mPanelView.getResources());
        mLargeScreenShadeHeaderHeight =
                mLargeScreenHeaderHelperLazy.get().getLargeScreenHeaderHeight();
        int topMargin = mUseLargeScreenShadeHeader ? mLargeScreenShadeHeaderHeight :
                mResources.getDimensionPixelSize(R.dimen.notification_panel_margin_top);
        mShadeHeaderController.setLargeScreenActive(mUseLargeScreenShadeHeader);
        mAmbientState.setStackTopMargin(topMargin);

        mQuickQsHeaderHeight = mLargeScreenShadeHeaderHeight;
        mQsPanelPaddingTop = mResources.getDimensionPixelSize(R.dimen.qs_panel_padding_top);

        mEnableClipping = mResources.getBoolean(R.bool.qs_enable_clipping);
        updateGestureInsetsCache();
    }

    // TODO (b/265054088): move this and others to a CoreStartable
    void init() {
        initNotificationStackScrollLayoutController();
        if (isMistQsEnabled()) {
            mJavaAdapter.alwaysCollectFlow(mAxQsShadePolicy.get().getPanelMode(), mode -> {
                updateQsState();
                updateMiuiShadeExpansion();
            });
            mJavaAdapter.alwaysCollectFlow(mAxQsShadePolicy.get().getPanelSwipeEnabled(), enabled -> {
                if (!enabled) cancelPanelSwipe();
            });
            mJavaAdapter.alwaysCollectFlow(mAxQsShadePolicy.get().getQsAnimationStyle(), style -> {
                updateMiuiShadeExpansion();
                if (isQsFragmentCreated()) {
                    updateQsFrameTranslation();
                }
            });
        }
        mJavaAdapter.alwaysCollectFlow(
                mShadeInteractor.isExpandToQsEnabled(), this::setExpansionEnabledPolicy);
        mJavaAdapter.alwaysCollectFlow(
                mCommunalTransitionViewModelLazy.get().isUmoOnCommunal(),
                this::setShouldUpdateSquishinessOnMedia);
    }

    private void initNotificationStackScrollLayoutController() {
        mNotificationStackScrollLayoutController.setOverscrollTopChangedListener(
                new NsslOverscrollTopChangedListener());
        mNotificationStackScrollLayoutController.setOnStackYChanged(this::onStackYChanged);
        mNotificationStackScrollLayoutController.setOnScrollListener(this::onNotificationScrolled);
    }

    private void onStackYChanged(boolean shouldAnimate) {
        if (isQsFragmentCreated()) {
            if (shouldAnimate) {
                setAnimateNextNotificationBounds(StackStateAnimator.ANIMATION_DURATION_STANDARD,
                        0 /* delay */);
            }
            setClippingBounds();
        }
    }

    private void onNotificationScrolled(int newScrollPosition) {
        updateExpansionEnabledAmbient();
    }

    @VisibleForTesting
    void setStatusBarMinHeight(int height) {
        mStatusBarMinHeight = height;
    }

    int getHeaderHeight() {
        if (isQsFragmentCreated()) {
            if (QSComposeFragment.isEnabled()) {
                return mQs.getHeaderHeight();
            } else {
                return mQs.getHeader().getHeight();
            }
        } else {
            return 0;
        }
    }

    private boolean isRemoteInputActiveWithKeyboardUp() {
        //TODO(b/227115380) remove the isVisible(ime()) check once isRemoteInputActive is fixed.
        // The check for keyboard visibility is a temporary workaround that allows QS to expand
        // even when isRemoteInputActive is mistakenly returning true.
        return mRemoteInputManager.isRemoteInputActive()
                && mPanelView.getRootWindowInsets().isVisible(ime());
    }

    boolean isExpansionEnabled() {
        return mExpansionEnabledPolicy && mExpansionEnabledAmbient
            && !isRemoteInputActiveWithKeyboardUp()
            && !isLockscreenQsDisabled();
    }

    private boolean isLockscreenQsDisabled() {
        return NTForbiddenSwipeDownQSController.get(mPanelView.getContext())
                .getForbiddenSwipeDownQS();
    }

    /** */
    @VisibleForTesting
    boolean isExpandImmediate() {
        return mShadeRepository.getLegacyExpandImmediate().getValue();
    }

    float getInitialTouchY() {
        return mInitialTouchY;
    }

    /** Returns whether split shade is enabled and an x coordinate is outside of the QS frame. */
    private boolean isSplitShadeAndTouchXOutsideQs(float touchX) {
        return mSplitShadeEnabled
                && (touchX < mQsFrame.getX() || touchX > mQsFrame.getX() + mQsFrame.getWidth());
    }

    /**
     *  Computes (and caches) the gesture insets for the current window. Intended to be called
     *  on ACTION_DOWN, and safely queried repeatedly thereafter during ACTION_MOVE events.
     */
    void updateGestureInsetsCache() {
        WindowManager wm = mWindowManagerProvider.getWindowManager(this.mPanelView.getContext());
        WindowMetrics windowMetrics = wm.getCurrentWindowMetrics();
        mCachedGestureInsets = windowMetrics.getWindowInsets().getInsets(
                WindowInsets.Type.systemGestures());
        mCachedWindowWidth = windowMetrics.getBounds().width();
    }

    /**
     *  Returns whether x coordinate lies in the vertical edges of the screen
     *  (the only place where a back gesture can be initiated).
     */
    boolean shouldBackBypassQuickSettings(float touchX) {
        return (touchX < mCachedGestureInsets.left)
                || (touchX > mCachedWindowWidth - mCachedGestureInsets.right);
    }

    /** Returns whether touch is within QS area */
    private boolean isTouchInQsArea(float x, float y) {
        if (isSplitShadeAndTouchXOutsideQs(x)) {
            return false;
        }
        // TODO (b/265193930): remove dependency on NPVC
        // Let's reject anything at the very bottom around the home handle in gesture nav
        if (mPanelViewControllerLazy.get().isInGestureNavHomeHandleArea(y)) {
            return false;
        }
        return y <= mNotificationStackScrollLayoutController.getBottomMostNotificationBottom()
                || y <= mQsFrame.getTranslationY()
                        + mQs.getView().getY() + mQs.getView().getHeight();
    }

    /** Returns whether or not event should open QS */
    @VisibleForTesting
    boolean isOpenQsEvent(MotionEvent event) {
        final int pointerCount = event.getPointerCount();
        final int action = event.getActionMasked();

        final boolean
                twoFingerDrag =
                action == MotionEvent.ACTION_POINTER_DOWN && pointerCount == 2;

        final boolean
                stylusButtonClickDrag =
                action == MotionEvent.ACTION_DOWN && (event.isButtonPressed(
                        MotionEvent.BUTTON_STYLUS_PRIMARY) || event.isButtonPressed(
                        MotionEvent.BUTTON_STYLUS_SECONDARY));

        final boolean
                mouseButtonClickDrag =
                action == MotionEvent.ACTION_DOWN && (event.isButtonPressed(
                        MotionEvent.BUTTON_SECONDARY) || event.isButtonPressed(
                        MotionEvent.BUTTON_TERTIARY));

        final int measuredWidth = mPanelView != null ? mPanelView.getMeasuredWidth()
                : (mQs != null && mQs.getView() != null ? mQs.getView().getMeasuredWidth() : 0);
        // The launcher's first gesture can arrive before the shade has been measured.
        final float w = measuredWidth > 0 ? measuredWidth : mCachedWindowWidth;
        final float x = event.getX();
        float region = w * 1.f / 4.f; // TODO overlay region fraction?
        boolean showQsOverride = false;

        final boolean isRtl = mPanelView != null && mPanelView.isLayoutRtl();

        if (isMistSeparateShade() && mBarState == StatusBarState.SHADE) {
            showQsOverride = action == MotionEvent.ACTION_DOWN
                    && mAxQsShadePolicy.get().isSeparateQuickPanelGesture(x, w);
        } else if (isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE) {
            float halfRegion = w * 1.f / 2.f;
            showQsOverride = isRtl ? x < halfRegion : w - halfRegion < x;
        } else {
            switch (mOneFingerQuickSettingsIntercept) {
                case 1: // Right side pulldown
                    showQsOverride = isRtl ? x < region : w - region < x;
                    break;
                case 2: // Left side pulldown
                    showQsOverride = isRtl ? w - region < x : x < region;
                    break;
                case 3: // pull down anywhere
                    showQsOverride = true;
                    break;
            }
            showQsOverride &= mBarState == StatusBarState.SHADE;
        }

        return twoFingerDrag || showQsOverride || stylusButtonClickDrag || mouseButtonClickDrag;
    }

    @Override
    public boolean getSplitShadeEnabledLegacy() {
        return isLegacySplitShadeEligible();
    }

    private boolean isMistQsEnabled() {
        return com.android.systemui.qs.flags.MistQsMode.isEnabled();
    }

    boolean isMistSeparateShade() {
        return isMistQsEnabled() && mAxQsShadePolicy.get().isSeparateShade();
    }

    private boolean isMistSeparateNotificationShade() {
        return isMistSeparateShade() && mBarState == StatusBarState.SHADE
                && !getExpanded() && !isExpandImmediate();
    }

    private boolean isLegacySplitShadeEligible() {
        return !isMistQsEnabled() && mQsSplitShadeEnabledLegacy
                && mResources.getConfiguration().orientation
                        == Configuration.ORIENTATION_PORTRAIT;
    }

    @Override
    public boolean getExpanded() {
        return mShadeRepository.getLegacyIsQsExpanded().getValue();
    }

    @Override
    public void setPanelExpanded(boolean panelExpanded) {
        if (mQs != null) {
            mQs.setPanelExpanded(panelExpanded);
        }
    }

    @VisibleForTesting
    boolean isTracking() {
        return mShadeRepository.getLegacyQsTracking().getValue();
    }

    boolean getFullyExpanded() {
        return mFullyExpanded;
    }

    boolean isGoingBetweenClosedShadeAndExpandedQs() {
        // Below is true when QS are expanded and we swipe up from the same bottom of panel to
        // close the whole shade with one motion. Also this will be always true when closing
        // split shade as there QS are always expanded so every collapsing motion is motion from
        // expanded QS to closed panel
        return isExpandImmediate() || (getExpanded()
                && !isTracking() && !isExpansionAnimating()
                && !mExpansionFromOverscroll);
    }

    private void setTracking(boolean tracking) {
        mShadeRepository.setLegacyQsTracking(tracking);
    }

    private boolean isQsFragmentCreated() {
        return mQs != null;
    }

    @Override
    public boolean isCustomizing() {
        return isQsFragmentCreated() && mQs.isCustomizing();
    }

    float getExpansionHeight() {
        return mExpansionHeight;
    }

    boolean getExpandedWhenExpandingStarted() {
        return mExpandedWhenExpandingStarted;
    }

    int getMinExpansionHeight() {
        return mMinExpansionHeight;
    }

    boolean isFullyExpandedAndTouchesDisallowed() {
        return isQsFragmentCreated() && getFullyExpanded() && disallowTouches();
    }

    int getMaxExpansionHeight() {
        return mMaxExpansionHeight;
    }

    private boolean isQsFalseTouch() {
        if (mFalsingManager.isClassifierEnabled()) {
            return mFalsingManager.isFalseTouch(Classifier.QUICK_SETTINGS);
        }
        return !mTouchAboveFalsingThreshold;
    }

    int getFalsingThreshold() {
        return mFalsingThreshold;
    }

    /**
     * Returns Whether we should intercept a gesture to open Quick Settings.
     */
    @Override
    public boolean shouldQuickSettingsIntercept(float x, float y, float yDiff) {
        boolean keyguardShowing = mBarState == KEYGUARD;
        if (!isExpansionEnabled() || mCollapsedOnDown || (keyguardShowing
                && mKeyguardBypassController.getBypassEnabled()) || mSplitShadeEnabled
                || (isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE)
                || isMistSeparateNotificationShade()) {
            return false;
        }
        if (getExpanded() && yDiff < 0 && isMistSeparateShade()
                && mBarState == StatusBarState.SHADE) {
            return false;
        }
        int headerTop, headerBottom;
        if (keyguardShowing || mQs == null) {
            headerTop = mKeyguardStatusBar.getTop();
            headerBottom = mKeyguardStatusBar.getBottom();
        } else {
            if (QSComposeFragment.isEnabled()) {
                headerTop = mQs.getHeaderTop();
                headerBottom = mQs.getHeaderBottom();
            } else {
                headerTop = mQs.getHeader().getTop();
                headerBottom = mQs.getHeader().getBottom();
            }
        }
        int frameTop = keyguardShowing
                || mQs == null ? 0 : (int) mQsFrame.getY();
        mInterceptRegion.set(
                /* left= */ (int) mQsFrame.getX(),
                /* top= */ headerTop + frameTop,
                /* right= */ (int) mQsFrame.getX() + mQsFrame.getWidth(),
                /* bottom= */ headerBottom + frameTop);
        // Also allow QS to intercept if the touch is near the notch.
        mShadeTouchableRegionManager.updateRegionForNotch(mInterceptRegion);
        final boolean onHeader = mInterceptRegion.contains((int) x, (int) y);

        if (getExpanded()) {
            return onHeader || (yDiff < 0 && isTouchInQsArea(x, y));
        } else {
            return onHeader;
        }
    }

    /** Returns amount header should be translated */
    private float getHeaderTranslation() {
        if (mSplitShadeEnabled
                || ((isLegacySplitShadeEligible() || isMistSeparateShade())
                        && mBarState == StatusBarState.SHADE)) {
            // in split shade QS don't translate, just (un)squish and overshoot
            return 0;
        }
        if (mBarState == KEYGUARD && !mKeyguardBypassController.getBypassEnabled()) {
            return -mQs.getQsMinExpansionHeight();
        }
        float appearAmount = mNotificationStackScrollLayoutController
                .calculateAppearFraction(mShadeExpandedHeight);
        float startHeight = -getExpansionHeight();
        if (mBarState == SHADE) {
            // Small parallax as we pull down and clip QS
            startHeight = -getExpansionHeight() * QS_PARALLAX_AMOUNT;
        }
        if (mKeyguardBypassController.getBypassEnabled() && mBarState == KEYGUARD) {
            appearAmount = mNotificationStackScrollLayoutController.calculateAppearFractionBypass();
            startHeight = -mQs.getQsMinExpansionHeight();
        }
        float translation = MathUtils.lerp(startHeight, 0, Math.min(1.0f, appearAmount));
        return Math.min(0, translation);
    }

    /**
     * Can the panel collapse in this motion because it was started on QQS?
     *
     * @param downX the x location where the touch started
     * @param downY the y location where the touch started
     * Returns true if the panel could be collapsed because it stared on QQS
     */
    boolean canPanelCollapseOnQQS(float downX, float downY) {
        if (mCollapsedOnDown || mBarState == KEYGUARD || getExpanded()) {
            return false;
        }
        int headerBottom;
        if (mQs == null) {
            headerBottom = mKeyguardStatusBar.getBottom();
        } else {
            if (QSComposeFragment.isEnabled()) {
                headerBottom = mQs.getHeaderBottom();
            } else {
                headerBottom = mQs.getHeader().getBottom();
            }
        }
        return downX >= mQsFrame.getX() && downX <= mQsFrame.getX() + mQsFrame.getWidth()
                && downY <= headerBottom + mQsFrame.getTranslationY();
    }

    /** Closes the Qs customizer. */
    @Override
    public void closeQsCustomizer() {
        if (mQs != null) {
            mQs.closeCustomizer();
        }
    }

    /** Returns whether touches from the notification panel should be disallowed */
    boolean disallowTouches() {
        if (mQs != null) {
            return mQs.disallowPanelTouches();
        } else {
            return false;
        }
    }

    void setListening(boolean listening) {
        if (mQs != null) {
            mQs.setListening(listening);
        }
    }

    void hideQsImmediately() {
        cancelShadeOverscroll();
        if (mQs != null) {
            mQs.hideImmediately();
        }
    }

    void setDozing(boolean dozing) {
        if (dozing) {
            cancelShadeOverscroll();
        }
        mDozing = dozing;
        updateQsFrameTranslation();
    }

    @Override
    public void closeQs() {
        cancelPanelSwipe();
        if (mSplitShadeEnabled) {
            mShadeLog.d("Closing QS while in split shade");
        }
        cancelExpansionAnimation();
        setQsOverscroll(0f);
        setExpansionHeight(getMinExpansionHeight());
        // qsExpandImmediate is a safety latch in case we're calling closeQS while we're in the
        // middle of animation - we need to make sure that value is always false when shade if
        // fully collapsed or expanded
        setExpandImmediate(false);
    }

    @VisibleForTesting
    void setExpanded(boolean expanded) {
        expanded = expanded && !isLockscreenQsDisabled();
        boolean changed = getExpanded() != expanded;
        if (changed) {
            mShadeRepository.setLegacyIsQsExpanded(expanded);
            updateQsState();
            mPanelViewControllerLazy.get().onQsExpansionChanged();
            mShadeLog.logQsExpansionChanged("QS Expansion Changed.", expanded,
                    getMinExpansionHeight(), getMaxExpansionHeight(),
                    mStackScrollerOverscrolling, mAnimatorExpand, mAnimating);
        }
    }

    void setLastShadeFlingWasExpanding(boolean expanding) {
        mLastShadeFlingWasExpanding = expanding;
        mShadeLog.logLastFlingWasExpanding(expanding);
    }

    /** update Qs height state */
    void setExpansionHeight(float height) {
        boolean qsAllowed = !isLockscreenQsDisabled();
        int maxHeight = getMaxExpansionHeight();
        height = qsAllowed
                ? Math.min(Math.max(height, getMinExpansionHeight()), maxHeight)
                : getMinExpansionHeight();
        boolean fullyExpanded = qsAllowed && height == maxHeight && maxHeight != 0;
        if (mExpansionHeight == height && mFullyExpanded == fullyExpanded) {
            return;
        }
        mFullyExpanded = fullyExpanded;
        boolean qsAnimatingAway = !mAnimatorExpand && mAnimating;
        if (height > getMinExpansionHeight() && !getExpanded()
                && !mStackScrollerOverscrolling
                && !mDozing && !qsAnimatingAway) {
            setExpanded(true);
        } else if (height <= getMinExpansionHeight()
                && getExpanded()) {
            setExpanded(false);
        }
        mExpansionHeight = height;
        updateExpansion();

        if (mExpansionHeightListener != null) {
            mExpansionHeightListener.onQsSetExpansionHeightCalled(getFullyExpanded());
        }
    }

    /** */
    void setHeightOverrideToDesiredHeight() {
        if (isSizeChangeAnimationRunning() && isQsFragmentCreated()) {
            mQs.setHeightOverride(mQs.getDesiredHeight());
        }
    }

    /** Updates quick setting heights and returns old max height. */
    int updateHeightsOnShadeLayoutChange() {
        int oldMaxHeight = getMaxExpansionHeight();
        if (isQsFragmentCreated()) {
            updateMinHeight();
            mMaxExpansionHeight = mQs.getDesiredHeight();
            mNotificationStackScrollLayoutController.setMaxTopPadding(
                    getMaxExpansionHeight());
            mMediaHierarchyManager.onQsHeightUpdated();
        }
        return oldMaxHeight;
    }

    /** Called when Shade view layout changed. Updates QS expansion or
     * starts size change animation if height has changed. */
    void handleShadeLayoutChanged(int oldMaxHeight) {
        if (getExpanded() && mFullyExpanded) {
            mExpansionHeight = mMaxExpansionHeight;
            if (mExpansionHeightSetToMaxListener != null) {
                mExpansionHeightSetToMaxListener.onExpansionHeightSetToMax(true);
            }

            // Size has changed, start an animation.
            if (getMaxExpansionHeight() != oldMaxHeight) {
                startSizeChangeAnimation(oldMaxHeight,
                        getMaxExpansionHeight());
            }
        } else if (!getExpanded()
                && !isExpansionAnimating()) {
            setExpansionHeight(getMinExpansionHeight() + mLastOverscroll);
        } else {
            mShadeLog.v("onLayoutChange: qs expansion not set");
        }
    }

    private boolean isSizeChangeAnimationRunning() {
        return mSizeChangeAnimator != null;
    }

    private void startSizeChangeAnimation(int oldHeight, final int newHeight) {
        if (mSizeChangeAnimator != null) {
            oldHeight = (int) mSizeChangeAnimator.getAnimatedValue();
            mSizeChangeAnimator.cancel();
        }
        mSizeChangeAnimator = ValueAnimator.ofInt(oldHeight, newHeight);
        mSizeChangeAnimator.setDuration(300);
        mSizeChangeAnimator.setInterpolator(Interpolators.FAST_OUT_SLOW_IN);
        mSizeChangeAnimator.addUpdateListener(animation -> {
            if (mExpansionHeightSetToMaxListener != null) {
                mExpansionHeightSetToMaxListener.onExpansionHeightSetToMax(true);
            }

            int height = (int) mSizeChangeAnimator.getAnimatedValue();
            mQs.setHeightOverride(height);
        });
        mSizeChangeAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                mSizeChangeAnimator = null;
            }
        });
        mSizeChangeAnimator.start();
    }

    void setNotificationPanelFullWidth(boolean isFullWidth) {
        mIsFullWidth = isFullWidth;
        if (mQs != null) {
            mQs.setIsNotificationPanelFullWidth(isFullWidth);
        }
    }

    private void updateQsSplitShadeState() {
        if (mQs != null) {
            mQs.setInSplitShade(mSplitShadeEnabled || (isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE));
            updateMinHeight();
            updateMiuiShadeExpansion();
        }
        updateNotificationStackVisibility();
    }

    public android.view.ViewGroup getQsFrame() {
        return mQsFrame;
    }

    public void setSwipeInProgress(boolean inProgress) {
        mSwipeInProgress = inProgress;
        updateQsState();
    }

    void setBarState(int barState) {
        if (mBarState == StatusBarState.SHADE && barState != StatusBarState.SHADE) {
            cancelShadeOverscroll();
        }
        mBarState = barState;
        updateQsSplitShadeState();
        updateQsFrameTranslation();
    }

    boolean isBounceEnabled() {
        return mBounceEnabled;
    }

    /** */
    private void setExpansionEnabledPolicy(boolean expansionEnabledPolicy) {
        if (!expansionEnabledPolicy) cancelPanelSwipe();
        mExpansionEnabledPolicy = expansionEnabledPolicy;
        if (mQs != null) {
            mQs.setHeaderClickable(isExpansionEnabled());
        }
    }

    private void setShouldUpdateSquishinessOnMedia(boolean shouldUpdate) {
        if (mQs != null) {
            mQs.setShouldUpdateSquishinessOnMedia(shouldUpdate);
        }
    }

    void setOverScrollAmount(int overExpansion) {
        mQsOverScrollAmount = overExpansion;
        updateQsFrameTranslation();
        if (mQs != null) {
            mQs.setOverScrollAmount(overExpansion);
        }
    }

    void setShadeOverScrollAmount(float amount) {
        if (!mBounceEnabled) {
            amount = 0f;
        }
        if (mShadeOverScrollAmount == amount) return;
        mShadeOverScrollAmount = amount;
        updateQsFrameTranslation();
    }

    private void setQsOverscroll(float amount) {
        if (mQsOverscroll == amount) return;
        mQsOverscroll = amount;
        updateQsFrameTranslation();
    }

    void cancelShadeOverscroll() {
        cancelPanelSwipe();
        cancelExpansionAnimation();
        setQsOverscroll(0f);
        setShadeOverScrollAmount(0f);
    }

    private float getExpansionHeightForTouch() {
        return mExpansionHeight + Math.max(0f, mQsOverscroll);
    }

    private void setExpansionHeightFromGesture(float height) {
        if (mBarState == StatusBarState.SHADE && !mDozing && !mSplitShadeEnabled
                && !isLegacySplitShadeEligible()) {
            setQsOverscroll(Math.max(0f, height - getMaxExpansionHeight()));
        }
        setExpansionHeight(height);
    }

    private void setOverScrolling(boolean overscrolling) {
        mStackScrollerOverscrolling = overscrolling;
        if (mQs != null) {
            mQs.setOverscrolling(overscrolling);
        }
    }

    /** Sets Qs ScrimEnabled and updates QS state. */
    void setScrimEnabled(boolean scrimEnabled) {
        boolean changed = mScrimEnabled != scrimEnabled;
        mScrimEnabled = scrimEnabled;
        if (changed) {
            updateQsState();
        }
    }

    void initDownStates(MotionEvent event, boolean collapsedOnDown, boolean isSynthesizedDown) {
        if (!isSynthesizedDown) updateQsExpansionOrigin(event);
        mCollapsedOnDown = collapsedOnDown;
        if (mSeparateShadeGestureDownTime == event.getDownTime()) {
            return;
        }
        mSeparateShadeGestureDownTime = event.getDownTime();
        mSeparateShadeGesturePending = !isSynthesizedDown && !mDozing
                && mBarState == StatusBarState.SHADE && isMistSeparateShade()
                && (collapsedOnDown || (event.getY() < mStatusBarMinHeight
                        && mPanelViewControllerLazy.get().isClosing()));
        mSeparateShadeGestureOpensQs = mSeparateShadeGesturePending && isOpenQsEvent(event);
    }

    void setShadeExpansion(float expandedHeight, float expandedFraction) {
        if (expandedFraction < 1f) {
            cancelPanelSwipe();
        }
        mShadeExpandedHeight = expandedHeight;
        mShadeExpandedFraction = expandedFraction;
        updateMiuiShadeExpansion();
        mMediaHierarchyManager.setShadeExpandedFraction(expandedFraction);
    }

    private void updateMiuiShadeExpansion() {
        boolean enabled = useMiuiShadeAnimation();
        boolean reveal = enabled && mAxQsShadePolicy.get().getQsAnimationStyle().getValue()
                == LunarisQsAnimationStyle.REVEAL;
        if (mLastMiuiShadeExpansion == mShadeExpandedFraction
                && mLastMiuiShadeEnabled == enabled
                && mLastMiuiShadeReveal == reveal
                && mLastMiuiShadeFromLeft == mQsExpansionFromLeft) {
            return;
        }
        mLastMiuiShadeExpansion = mShadeExpandedFraction;
        mLastMiuiShadeEnabled = enabled;
        mLastMiuiShadeFromLeft = mQsExpansionFromLeft;
        mLastMiuiShadeReveal = reveal;
        mNotificationStackScrollLayoutController.setMiuiShadeExpansion(
                mShadeExpandedFraction, enabled, mQsExpansionFromLeft, reveal);
    }

    boolean isQsRevealAnimation() {
        return isMistQsEnabled() && mBarState == StatusBarState.SHADE && !mDozing
                && !isCustomizing()
                && mTransitioningToFullShadeProgress == 0f
                && mAxQsShadePolicy.get().getQsAnimationStyle().getValue()
                        == LunarisQsAnimationStyle.REVEAL;
    }

    private boolean useMiuiShadeAnimation() {
        return isMistQsEnabled() && mBarState == StatusBarState.SHADE && !mDozing
                && !isCustomizing()
                && mTransitioningToFullShadeProgress == 0f
                && mAxQsShadePolicy.get().getQsAnimationStyle().getValue().getAnimatesElements();
    }

    boolean isMiuiQsContentTouch(MotionEvent event) {
        return event.getActionMasked() == MotionEvent.ACTION_DOWN && useMiuiShadeAnimation()
                && !isMistSeparateNotificationShade() && isQsFragmentCreated()
                && mQs.getView() != null && (getExpanded() || isExpandImmediate()
                        || shouldQuickSettingsIntercept(event.getX(), event.getY(), 0))
                && isTouchInQsArea(event.getX(), event.getY());
    }

    @VisibleForTesting
    float getShadeExpandedHeight() {
        return mShadeExpandedHeight;
    }

    void setExpandImmediate(boolean expandImmediate) {
        if (expandImmediate != isExpandImmediate()) {
            mShadeLog.logQsExpandImmediateChanged(expandImmediate);
            mShadeRepository.setLegacyExpandImmediate(expandImmediate);
            updateQsFrameTranslation();
        }
        updateNotificationStackVisibility();
    }

    private void updateNotificationStackVisibility() {
        if (isMistQsEnabled()) {
            boolean qsPanelOpen = (mBarState == StatusBarState.SHADE && getFullyExpanded())
                    || (getExpanded() && isMistSeparateShade());
            mNotificationStackScrollLayoutController.setQuickQsHidden(
                    !mSplitShadeEnabled && (isExpandImmediate() || qsPanelOpen));
        }
    }

    void setTwoFingerExpandPossible(boolean expandPossible) {
        mTwoFingerExpandPossible = expandPossible;
    }

    @VisibleForTesting
    boolean isTwoFingerExpandPossible() {
        return mTwoFingerExpandPossible;
    }

    /** Called when Qs starts expanding */
    private void onExpansionStarted() {
        float overscroll = mQsOverscroll;
        cancelExpansionAnimation();
        setQsOverscroll(overscroll);
        // TODO (b/265193930): remove dependency on NPVC
        mPanelViewControllerLazy.get().cancelHeightAnimator();
        // end
        DejankUtils.notifyRendererOfExpensiveFrame(mPanelView, "onExpansionStarted");
        boostInteraction(300);

        // Reset scroll position and apply that position to the expanded height.
        float height = mExpansionHeight;
        setExpansionHeight(height);
        if (!SceneContainerFlag.isEnabled()) {
            mNotificationStackScrollLayoutController.checkSnoozeLeavebehind();
        }

        // When expanding QS, let's authenticate the user if possible,
        // this will speed up notification actions.
        if (height == 0 && !mKeyguardStateController.canDismissLockScreen()) {
            mDeviceEntryFaceAuthInteractor.onShadeExpansionStarted();
        }
    }

    private void setQsFullScreen(boolean qsFullScreen) {
        mShadeRepository.setLegacyQsFullscreen(qsFullScreen);
        mNotificationStackScrollLayoutController.setQsFullScreen(qsFullScreen);
        if (!SceneContainerFlag.isEnabled()) {
            mNotificationStackScrollLayoutController.setScrollingEnabled(
                    mBarState != KEYGUARD && (!qsFullScreen || mExpansionFromOverscroll));
        }
    }

    void updateQsState() {
        updateNotificationStackVisibility();
        mNotificationStackScrollLayoutController.getView()
                .setSeparateNotificationShade(isMistQsEnabled()
                        && mAxQsShadePolicy.get().getPanelMode().getValue() == AxQsPanelMode.SEPARATE);
        if (mQs == null) return;
        boolean qsAllowed = !isLockscreenQsDisabled();
        mQs.setExpanded(qsAllowed && getExpanded());

        if (isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE) {
            boolean isQsVisible = qsAllowed && (isExpandImmediate() || getExpanded());
            int qsVisibility = qsAllowed && (isQsVisible || mSwipeInProgress)
                    ? View.VISIBLE : View.INVISIBLE;
            int nsslVisibility = (!isQsVisible || mSwipeInProgress) ? View.VISIBLE : View.INVISIBLE;

            if (mQsFrame != null && mQsFrame.getVisibility() != qsVisibility) {
                mQsFrame.setVisibility(qsVisibility);
            }
            if (mQs.getView() != null && mQs.getView().getVisibility() != qsVisibility) {
                mQs.getView().setVisibility(qsVisibility);
            }
            if (mQs.getHeader() != null && mQs.getHeader().getVisibility() != qsVisibility) {
                mQs.getHeader().setVisibility(qsVisibility);
            }
            if (mNotificationStackScrollLayoutController.getView() != null
                    && mNotificationStackScrollLayoutController.getView().getVisibility() != nsslVisibility) {
                mNotificationStackScrollLayoutController.getView().setVisibility(nsslVisibility);
            }
        } else {
            int qsVisibility = qsAllowed ? View.VISIBLE : View.INVISIBLE;
            if (mQsFrame != null && mQsFrame.getVisibility() != qsVisibility) {
                mQsFrame.setVisibility(qsVisibility);
            }
            if (mQs.getView() != null && mQs.getView().getVisibility() != qsVisibility) {
                mQs.getView().setVisibility(qsVisibility);
            }
            if (mQs.getHeader() != null && mQs.getHeader().getVisibility() != qsVisibility) {
                mQs.getHeader().setVisibility(qsVisibility);
            }
            if (isMistQsEnabled()) {
                mNotificationStackScrollLayoutController.updateVisibility(true);
            } else if (mNotificationStackScrollLayoutController.getView() != null
                    && mNotificationStackScrollLayoutController.getView().getVisibility() != View.VISIBLE) {
                mNotificationStackScrollLayoutController.getView().setVisibility(View.VISIBLE);
            }
        }
    }

    /** update expanded state of QS */
    void updateExpansion() {
        updateNotificationStackVisibility();
        if (mQs == null) return;
        updateMiuiShadeExpansion();
        final float squishiness;
        if ((isExpandImmediate() || getExpanded()) && !mSplitShadeEnabled) {
            squishiness = 1;
        } else if (mTransitioningToFullShadeProgress > 0.0f) {
            squishiness = mLockscreenShadeTransitionController.getQsSquishTransitionFraction();
        } else if (getFullyExpanded() || mPanelViewControllerLazy.get().isFullyExpanded()) {
            squishiness = 1;
        } else {
            squishiness = mNotificationStackScrollLayoutController
                    .getNotificationSquishinessFraction();
        }
        final float qsExpansionFraction = computeExpansionFraction();
        final float adjustedExpansionFraction = (mSplitShadeEnabled || (isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE))
                ? 1f : qsExpansionFraction;
        mQs.setQsExpansionFromLeft(mQsExpansionFromLeft);
        mQs.setQsExpansion(
                adjustedExpansionFraction,
                mShadeExpandedFraction,
                getHeaderTranslation(),
                squishiness
        );
        if (isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE) {
            if (mQsFrame != null) {
                float speedFraction = Math.min(mShadeExpandedFraction / 0.90f, 1.0f);
                mQsFrame.setAlpha(com.android.systemui.animation.ShadeInterpolation.getContentAlpha(speedFraction));
            }
        } else {
            if (mQsFrame != null) {
                mQsFrame.setAlpha(1.0f);
            }
        }
        updateQsFrameTranslation();
        if (QuickStepContract.ALLOW_BACK_GESTURE_IN_SHADE
                && mPanelViewControllerLazy.get().mAnimateBack) {
            mPanelViewControllerLazy.get().adjustBackAnimationScale(adjustedExpansionFraction);
        }
        mMediaHierarchyManager.setQsExpansion(qsExpansionFraction);
        int qsPanelBottomY = calculateBottomPosition(qsExpansionFraction);
        mScrimController.setQsPosition(qsExpansionFraction, qsPanelBottomY);
        setClippingBounds();

        if (!SceneContainerFlag.isEnabled()) {
            if (mSplitShadeEnabled) {
                // In split shade we want to pretend that QS are always collapsed so their
                // behaviour and interactions don't influence notifications as they do in portrait.
                // But we want to set 0 explicitly in case we're rotating from non-split shade with
                // QS expansion of 1.
                mNotificationStackScrollLayoutController.setQsExpansionFraction(0);
            } else {
                mNotificationStackScrollLayoutController.setQsExpansionFraction(
                        qsExpansionFraction);
            }
        }

        mDepthController.setQsPanelExpansion(qsExpansionFraction);
        mStatusBarKeyguardViewManager.setQsExpansion(qsExpansionFraction);
        mShadeRepository.setQsExpansion(qsExpansionFraction);
        com.android.systemui.util.ScrimUtils.get().setQsExpansion(qsExpansionFraction);

        boolean qsExpanding = adjustedExpansionFraction != 0.0f
                && adjustedExpansionFraction != 1.0f;
        mNotificationStackScrollLayoutController.getView()
                .updateProgressBarIndeterminateRunning(
                        AxAmbientStateEx.getHideShelfForNotificationPanelExpandingNotComplete(),
                        qsExpanding);

        // TODO (b/265193930): remove dependency on NPVC
        float shadeExpandedFraction = mBarState == KEYGUARD
                ? getLockscreenShadeDragProgress()
                : mShadeExpandedFraction;
        mShadeHeaderController.setQsExpandedFraction(
                isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE
                        ? 1f : qsExpansionFraction);
        mShadeHeaderController.setQsVisible(mVisible);
        mShadeHeaderController.setShadeExpandedFraction(shadeExpandedFraction);

        // Update the light bar
        mLightBarController.setQsExpanded(mFullyExpanded);

        if (adjustedExpansionFraction != mLastTransparencyBoundaryFraction) {
            mLastTransparencyBoundaryFraction = adjustedExpansionFraction;
            if (adjustedExpansionFraction == 1.0f || adjustedExpansionFraction == 0.0f) {
                updateTransparencyIfNeeded();
            }
        }

        // Update full screen state
        setQsFullScreen(/* qsFullScreen = */ mFullyExpanded && !mSplitShadeEnabled);
    }

    float getLockscreenShadeDragProgress() {
        // mTransitioningToFullShadeProgress > 0 means we're doing regular lockscreen to shade
        // transition. If that's not the case we should follow QS expansion fraction for when
        // user is pulling from the same top to go directly to expanded QS
        return mTransitioningToFullShadeProgress > 0
                ? mLockscreenShadeTransitionController.getQSDragProgress()
                : computeExpansionFraction();
    }

    /** */
    void updateExpansionEnabledAmbient() {
        final float scrollRangeToTop = mAmbientState.getTopPadding() - mQuickQsHeaderHeight;
        mExpansionEnabledAmbient = mSplitShadeEnabled
                || (mAmbientState.getScrollY() <= scrollRangeToTop);
        if (mQs != null) {
            mQs.setHeaderClickable(isExpansionEnabled());
        }
    }

    /** Calculate y value of bottom of QS */
    private int calculateBottomPosition(float qsExpansionFraction) {
        if (mTransitioningToFullShadeProgress > 0.0f) {
            return mTransitionToFullShadePosition;
        } else {
            int qsBottomYFrom = (int) getHeaderTranslation() + mQs.getQsMinExpansionHeight();
            int expandedTopMargin = mUseLargeScreenShadeHeader ? mLargeScreenShadeHeaderHeight : 0;
            int qsBottomYTo = mQs.getDesiredHeight() + expandedTopMargin;
            return (int) MathUtils.lerp(qsBottomYFrom, qsBottomYTo, qsExpansionFraction);
        }
    }

    /** Calculate fraction of current QS expansion state */
    float computeExpansionFraction() {
        if (isLockscreenQsDisabled()) {
            return 0.0f;
        }
        if (mAnimatingHiddenFromCollapsed) {
            // When hiding QS from collapsed state, the expansion can sometimes temporarily
            // be larger than 0 because of the timing, leading to flickers.
            return 0.0f;
        }
        if (isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE) {
            return (getExpanded() || isExpandImmediate()) ? mShadeExpandedFraction : 0.0f;
        }
        if (isMistQsEnabled() && mMaxExpansionHeight - mMinExpansionHeight <= 0.001f) {
            return 0.0f;
        }
        return Math.min(
                1f, (mExpansionHeight - mMinExpansionHeight) / (mMaxExpansionHeight
                        - mMinExpansionHeight));
    }

    void updateMinHeight() {
        float previousMin = mMinExpansionHeight;
        if (mBarState == KEYGUARD || mSplitShadeEnabled
                || (isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE)) {
            mMinExpansionHeight = 0;
        } else {
            mMinExpansionHeight = mQs.getQsMinExpansionHeight();
        }
        if (mExpansionHeight == previousMin) {
            mExpansionHeight = mMinExpansionHeight;
        }
    }

    void updateQsFrameTranslation() {
        if (mBatchingQsExpansionUpdates) {
            return;
        }
        float bounceTranslation = mBounceEnabled ? mShadeOverScrollAmount : 0f;
        if (mBounceEnabled && mBarState == StatusBarState.SHADE && !mDozing
                && isMistSeparateShade() && (getExpanded() || isExpandImmediate())
                && !isQsRevealAnimation()) {
            float targetHeight = mPanelViewControllerLazy.get().getMaxPanelTransitionDistance();
            bounceTranslation += ShadeExpansionSpring.offset(
                    Math.min(0f, mShadeExpandedFraction - 1f) * targetHeight,
                    mPanelView.getContext().getResources().getDisplayMetrics().density);
        }
        if (mBounceEnabled && mQsOverscroll != 0f) {
            bounceTranslation += ShadeExpansionSpring.offset(mQsOverscroll,
                    mPanelView.getContext().getResources().getDisplayMetrics().density);
        }

        mShadeHeaderController.setShadeOverscrollAmount(bounceTranslation + mQsOverScrollAmount);

        if (mQsFrame == null) return;
        float translation = bounceTranslation;
        if (isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE) {
            float speedFraction = Math.min(mShadeExpandedFraction, 1.0f);
            translation += (1.0f - speedFraction)
                    * mNotificationStackScrollLayoutController.getView().getExpandTranslationStart();
        }
        mQsFrame.setTranslationY(translation);
        // TODO (b/265193930): remove dependency on NPVC
        mQsFrameTranslateController.translateQsFrame(mQsFrame, mQs,
                mPanelViewControllerLazy.get().getNavigationBarBottomHeight()
                        + mAmbientState.getStackTopMargin());
    }

    /** Called when shade starts expanding. */
    void onExpandingStarted(boolean qsFullyExpanded) {
        if (!SceneContainerFlag.isEnabled()) {
            mNotificationStackScrollLayoutController.onExpansionStarted();
        }
        mExpandedWhenExpandingStarted = qsFullyExpanded;
        mMediaHierarchyManager.setCollapsingShadeFromQS(mExpandedWhenExpandingStarted
                /* We also start expanding when flinging closed Qs. Let's exclude that */
                && !mAnimating);
        if (getExpanded()) {
            onExpansionStarted();
        }
        // Since there are QS tiles in the header now, we need to make sure we start listening
        // immediately so they can be up to date.
        if (mQs == null) return;
        mQs.setHeaderListening(true);
    }

    /** Set animate next notification bounds. */
    private void setAnimateNextNotificationBounds(long duration, long delay) {
        if (mPanelSwipeInProgress) return;
        mAnimateNextNotificationBounds = true;
        mNotificationBoundsAnimationDuration = duration;
        mNotificationBoundsAnimationDelay = delay;
    }

    /**
     * Updates scrim bounds, QS clipping, notifications clipping and keyguard status view clipping
     * as well based on the bounds of the shade and QS state.
     */
    void setClippingBounds() {
        float qsExpansionFraction = computeExpansionFraction();
        final int qsPanelBottomY = calculateBottomPosition(qsExpansionFraction);
        int top = calculateTopClippingBound(qsPanelBottomY);
        // Split shade has no QQS
        final boolean qqsVisible;
        if (shadeQsvisibleLogic()) {
            qqsVisible = !mSplitShadeEnabled && qsExpansionFraction == 0 && top > 0;
        } else {
            qqsVisible = !mSplitShadeEnabled && qsExpansionFraction == 0 && qsPanelBottomY > 0;
        }

        final boolean qsVisible = qsExpansionFraction > 0;
        final boolean qsOrQqsVisible = qqsVisible || qsVisible;

        int bottom = calculateBottomClippingBound(top);
        int left = calculateLeftClippingBound();
        int right = calculateRightClippingBound();
        // top should never be lower than bottom, otherwise it will be invisible.
        top = Math.min(top, bottom);
        applyClippingBounds(left, top, right, bottom, qsOrQqsVisible);
    }

    /**
     * Applies clipping to quick settings, notifications layout and
     * updates bounds of the notifications background (notifications scrim).
     * <p>
     * The parameters are bounds of the notifications area rectangle, this function
     * calculates bounds for the QS clipping based on the notifications bounds.
     */
    private void applyClippingBounds(int left, int top, int right, int bottom,
            boolean qsVisible) {
        if (!mAnimateNextNotificationBounds || mLastClipBounds.isEmpty()) {
            if (mClippingAnimator != null) {
                // update the end position of the animator
                mClippingAnimationEndBounds.set(left, top, right, bottom);
            } else {
                applyClippingImmediately(left, top, right, bottom, qsVisible);
            }
        } else {
            mClippingAnimationEndBounds.set(left, top, right, bottom);
            final int startLeft = mLastClipBounds.left;
            final int startTop = mLastClipBounds.top;
            final int startRight = mLastClipBounds.right;
            final int startBottom = mLastClipBounds.bottom;
            if (mClippingAnimator != null) {
                mClippingAnimator.cancel();
            }
            mClippingAnimator = ValueAnimator.ofFloat(0.0f, 1.0f);
            mClippingAnimator.setInterpolator(Interpolators.FAST_OUT_SLOW_IN);
            mClippingAnimator.setDuration(mNotificationBoundsAnimationDuration);
            mClippingAnimator.setStartDelay(mNotificationBoundsAnimationDelay);
            mClippingAnimator.addUpdateListener(animation -> {
                float fraction = animation.getAnimatedFraction();
                int animLeft = (int) MathUtils.lerp(startLeft,
                        mClippingAnimationEndBounds.left, fraction);
                int animTop = (int) MathUtils.lerp(startTop,
                        mClippingAnimationEndBounds.top, fraction);
                int animRight = (int) MathUtils.lerp(startRight,
                        mClippingAnimationEndBounds.right, fraction);
                int animBottom = (int) MathUtils.lerp(startBottom,
                        mClippingAnimationEndBounds.bottom, fraction);
                applyClippingImmediately(animLeft, animTop, animRight, animBottom,
                        qsVisible /* qsVisible */);
            });
            mClippingAnimator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    mClippingAnimator = null;
                    mIsTranslationResettingAnimator = false;
                    mIsPulseExpansionResettingAnimator = false;
                }
            });
            DejankUtils.notifyRendererOfExpensiveFrame(mPanelView, "applyClippingBounds");
            mClippingAnimator.start();
        }
        mAnimateNextNotificationBounds = false;
        mNotificationBoundsAnimationDelay = 0;
    }

    private void applyClippingImmediately(int left, int top, int right, int bottom,
            boolean qsVisible) {
        // Notification taps and their animations can update QS without a swipe gesture.
        if (isLockscreenQsDisabled()) {
            qsVisible = false;
            if (mQsFrame != null) {
                mQsFrame.setVisibility(View.INVISIBLE);
            }
        }
        int radius = mScrimCornerRadius;
        boolean clipStatusView = false;
        mLastClipBounds.set(left, top, right, bottom);
        if (mIsFullWidth) {
            clipStatusView = qsVisible;
            float screenCornerRadius =
                    mRecordingController.isRecording() || mCastController.hasConnectedCastDevice()
                            ? 0 : mScreenCornerRadius;
            radius = (int) MathUtils.lerp(screenCornerRadius, mScrimCornerRadius,
                    Math.min(top / (float) mScrimCornerRadius, 1f));

            float bottomRadius = mSplitShadeEnabled ? screenCornerRadius : 0;
            if (!getExpanded()) {
                bottomRadius = calculateBottomCornerRadius(bottomRadius);
            }
            mScrimController.setNotificationBottomRadius(bottomRadius);
        }
        if (isQsFragmentCreated()) {
            float qsTranslation = 0;
            boolean pulseExpanding = mPulseExpansionHandler.isExpanding();
            if (mTransitioningToFullShadeProgress > 0.0f
                    || pulseExpanding || (mClippingAnimator != null
                    && (mIsTranslationResettingAnimator || mIsPulseExpansionResettingAnimator))) {
                if (pulseExpanding || mIsPulseExpansionResettingAnimator) {
                    // qsTranslation should only be positive during pulse expansion because it's
                    // already translating in from the top
                    qsTranslation = Math.max(0, (top - getHeaderHeight()) / 2.0f);
                } else if (!mSplitShadeEnabled) {
                    qsTranslation = (top - getHeaderHeight()) * QS_PARALLAX_AMOUNT;
                }
            }
            mTranslationForFullShadeTransition = qsTranslation;
            updateQsFrameTranslation();
            float currentTranslation = mQsFrame.getTranslationY();
            int clipTop = (int) (top - currentTranslation - mQsFrame.getTop());
            int clipBottom = (int) (bottom - currentTranslation - mQsFrame.getTop());
            mVisible = qsVisible;
            ScrimUtils.get().setQsVisible(mVisible);
            mQs.setQsVisible(qsVisible);
            if (mEnableClipping) {
                mQs.setFancyClipping(
                        mDisplayLeftInset,
                        clipTop,
                        mDisplayRightInset,
                        clipBottom,
                        radius,
                        qsVisible && !mSplitShadeEnabled
                                && !(isLegacySplitShadeEligible()
                                        && mBarState == StatusBarState.SHADE)
                                && !isMistSeparateNotificationShade(),
                        mIsFullWidth);
            }

        }

        // Increase the height of the notifications scrim when not in split shade
        // (e.g. portrait tablet) so the rounded corners are not visible at the bottom,
        // in this case they are rendered off-screen
        final int notificationsScrimBottom = mSplitShadeEnabled ? bottom : bottom + radius;
        mScrimController.setNotificationsBounds(left, top, right, notificationsScrimBottom);

        if (mApplyClippingImmediatelyListener != null) {
            mApplyClippingImmediatelyListener.onQsClippingImmediatelyApplied(clipStatusView,
                    mLastClipBounds, top, isQsFragmentCreated(), mVisible);
        }

        mScrimController.setScrimCornerRadius(radius);

        if (!SceneContainerFlag.isEnabled()) {
            // Convert global clipping coordinates to local ones,
            // relative to NotificationStackScrollLayout
            int nsslLeft = calculateNsslLeft(left);
            int nsslRight = calculateNsslRight(right);
            int nsslTop = getNotificationsClippingTopBounds(top);
            int nsslBottom = bottom - mNotificationStackScrollLayoutController.getTop();
            int bottomRadius = mSplitShadeEnabled ? radius : 0;
            // TODO (b/265193930): remove dependency on NPVC
            int topRadius = mSplitShadeEnabled
                    && mPanelViewControllerLazy.get().isExpandingFromHeadsUp() ? 0 : radius;
            mNotificationStackScrollLayoutController.setRoundedClippingBounds(
                    nsslLeft, nsslTop, nsslRight, nsslBottom, topRadius, bottomRadius);
        }
    }

    /**
     * Bottom corner radius should follow screen corner radius unless
     * predictive back is running. We want a smooth transition from screen
     * corner radius to scrim corner radius as the notification scrim is scaled down,
     * but the transition should be brief enough to accommodate very short back gestures.
     */
    @VisibleForTesting
    int calculateBottomCornerRadius(float screenCornerRadius) {
        return (int) MathUtils.lerp(screenCornerRadius, mScrimCornerRadius,
                Math.min(calculateBottomRadiusProgress(), 1f));
    }

    @VisibleForTesting
    float calculateBottomRadiusProgress() {
        return (1 - mScrimController.getBackScaling()) * SHADE_BACK_ANIM_SCALE_MULTIPLIER;
    }

    @VisibleForTesting
    int getScrimCornerRadius() {
        return mScrimCornerRadius;
    }

    void setDisplayInsets(int leftInset, int rightInset) {
        mDisplayLeftInset = leftInset;
        mDisplayRightInset = rightInset;
    }

    private int calculateNsslLeft(int nsslLeftAbsolute) {
        int left = nsslLeftAbsolute - mNotificationStackScrollLayoutController.getLeft();
        if (mIsFullWidth) {
            return left;
        }
        return left - mDisplayLeftInset;
    }

    private int calculateNsslRight(int nsslRightAbsolute) {
        int right = nsslRightAbsolute - mNotificationStackScrollLayoutController.getLeft();
        if (mIsFullWidth) {
            return right;
        }
        return right - mDisplayLeftInset;
    }

    private int getNotificationsClippingTopBounds(int qsTop) {
        // TODO (b/265193930): remove dependency on NPVC
        if (mSplitShadeEnabled && mPanelViewControllerLazy.get().isExpandingFromHeadsUp()) {
            // in split shade nssl has extra top margin so clipping at top 0 is not enough, we need
            // to set top clipping bound to negative value to allow HUN to go up to the top edge of
            // the screen without clipping.
            return -mAmbientState.getStackTopMargin();
        } else {
            return qsTop - mNotificationStackScrollLayoutController.getTop();
        }
    }

    @Override
    public float calculateNotificationsTopPadding(boolean isShadeExpanding,
            int keyguardNotificationStaticPadding, float expandedFraction) {
        SceneContainerFlag.assertInLegacyMode();
        float topPadding;
        boolean keyguardShowing = mBarState == KEYGUARD;
        if (isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE) {
            return mQuickQsHeaderHeight + mQsPanelPaddingTop;
        }
        if (mSplitShadeEnabled) {
            return keyguardShowing
                    ? keyguardNotificationStaticPadding : 0;
        }
        if (keyguardShowing && (isExpandImmediate()
                || isShadeExpanding && getExpandedWhenExpandingStarted())) {

            // Either QS pushes the notifications down when fully expanded, or QS is fully above the
            // notifications (mostly on tablets). maxNotificationPadding denotes the normal top
            // padding on Keyguard, maxQsPadding denotes the top padding from the quick settings
            // panel. We need to take the maximum and linearly interpolate with the panel expansion
            // for a nice motion.
            int maxQsPadding = getMaxExpansionHeight();
            int max = keyguardShowing ? Math.max(
                    keyguardNotificationStaticPadding, maxQsPadding) : maxQsPadding;
            topPadding = (int) MathUtils.lerp((float) getMinExpansionHeight(),
                    (float) max, expandedFraction);
            return topPadding;
        } else if (isSizeChangeAnimationRunning()) {
            topPadding = Math.max((int) mSizeChangeAnimator.getAnimatedValue(),
                    keyguardNotificationStaticPadding);
            return topPadding;
        } else if (keyguardShowing) {
            // We can only do the smoother transition on Keyguard when we also are not collapsing
            // from a scrolled quick settings.
            topPadding = MathUtils.lerp((float) keyguardNotificationStaticPadding,
                    (float) (getMaxExpansionHeight()), computeExpansionFraction());
            return topPadding;
        } else {
            topPadding = Math.max(mQsFrameTranslateController.getNotificationsTopPadding(
                    mExpansionHeight, mNotificationStackScrollLayoutController),
                    mQuickQsHeaderHeight);
            return topPadding;
        }
    }

    @Override
    public int calculatePanelHeightExpanded(int stackScrollerPadding) {
        float
                notificationHeight =
                mNotificationStackScrollLayoutController.getHeight()
                        - mNotificationStackScrollLayoutController.getEmptyBottomMargin()
                        - mNotificationStackScrollLayoutController.getTopPadding();

        // When only empty shade view is visible in QS collapsed state, simulate that we would have
        // it in expanded QS state as well so we don't run into troubles when fading the view in/out
        // and expanding/collapsing the whole panel from/to quick settings.
        if (mNotificationStackScrollLayoutController.getNotGoneChildCount() == 0
                && mNotificationStackScrollLayoutController.isShowingEmptyShadeView()) {
            notificationHeight = mNotificationStackScrollLayoutController.getEmptyShadeViewHeight();
        }
        int maxQsHeight = mMaxExpansionHeight;

        // If an animation is changing the size of the QS panel, take the animated value.
        if (mSizeChangeAnimator != null) {
            maxQsHeight = (int) mSizeChangeAnimator.getAnimatedValue();
        }
        float totalHeight = Math.max(maxQsHeight, mBarState == KEYGUARD ? stackScrollerPadding : 0)
                + notificationHeight
                + mNotificationStackScrollLayoutController.getTopPaddingOverflow();
        if (totalHeight > mNotificationStackScrollLayoutController.getHeight()) {
            float
                    fullyCollapsedHeight =
                    maxQsHeight + mNotificationStackScrollLayoutController.getLayoutMinHeight();
            totalHeight = Math.max(fullyCollapsedHeight,
                    mNotificationStackScrollLayoutController.getHeight());
        }
        return (int) totalHeight;
    }

    private float getEdgePosition() {
        // TODO: replace StackY with unified calculation
        if (isMistSeparateNotificationShade()) {
            final float expansion = mAmbientState.getExpansionFraction();
            final float minTop = mAmbientState.isMiuiShadeAnimationEnabled()
                    ? mMinExpansionHeight : mMinExpansionHeight * expansion;
            return Math.max(minTop,
                    mAmbientState.getStackY() + mAmbientState.getStackTopMargin() * expansion);
        }
        return Math.max(mQuickQsHeaderHeight * mAmbientState.getExpansionFraction(),
                mAmbientState.getStackY()
                        // need to adjust for extra margin introduced by large screen shade header
                        + mAmbientState.getStackTopMargin() * mAmbientState.getExpansionFraction()
                        - mAmbientState.getScrollY());
    }

    private int calculateTopClippingBound(int qsPanelBottomY) {
        int top;
        if (mSplitShadeEnabled || (isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE)) {
            top = Math.min(qsPanelBottomY, mLargeScreenShadeHeaderHeight);
        } else {
            if (mTransitioningToFullShadeProgress > 0.0f) {
                // If we're transitioning, let's use the actual value. The else case
                // can be wrong during transitions when waiting for the keyguard to unlock
                top = mTransitionToFullShadePosition;
            } else {
                final float notificationTop = getEdgePosition();
                if (mBarState == KEYGUARD) {
                    if (mKeyguardBypassController.getBypassEnabled()) {
                        // When bypassing on the keyguard, let's use the panel bottom.
                        // this should go away once we unify the stackY position and don't have
                        // to do this min anymore below.
                        top = qsPanelBottomY;
                    } else {
                        top = (int) Math.min(qsPanelBottomY, notificationTop);
                    }
                } else {
                    top = (int) notificationTop;
                }
            }
            // TODO (b/265193930): remove dependency on NPVC
            top += mPanelViewControllerLazy.get().getOverStretchAmount();
            // Correction for instant expansion caused by HUN pull down/
            float minFraction = mPanelViewControllerLazy.get().getMinFraction();
            if (minFraction > 0f && minFraction < 1f) {
                float realFraction = (mShadeExpandedFraction
                        - minFraction) / (1f - minFraction);
                top *= MathUtils.saturate(realFraction / minFraction);
            }
        }
        return top;
    }

    private int calculateBottomClippingBound(int top) {
        if (mSplitShadeEnabled) {
            return top + mNotificationStackScrollLayoutController.getHeight()
                    + mSplitShadeNotificationsScrimMarginBottom;
        } else {
            return mPanelView.getBottom();
        }
    }

    private int calculateLeftClippingBound() {
        if (mIsFullWidth) {
            // left bounds can ignore insets, it should always reach the edge of the screen
            return 0;
        } else {
            return mNotificationStackScrollLayoutController.getLeft()
                    + mDisplayLeftInset;
        }
    }

    private int calculateRightClippingBound() {
        if (mIsFullWidth) {
            return mPanelView.getRight()
                    + mDisplayRightInset;
        } else {
            return mNotificationStackScrollLayoutController.getRight()
                    + mDisplayLeftInset;
        }
    }

    private void trackMovement(MotionEvent event) {
        if (mQsVelocityTracker != null) mQsVelocityTracker.addMovement(event);
    }

    private void initVelocityTracker() {
        if (mQsVelocityTracker != null) {
            mQsVelocityTracker.recycle();
        }
        mQsVelocityTracker = VelocityTracker.obtain();
    }

    private float getCurrentVelocity() {
        if (mQsVelocityTracker == null) {
            return 0;
        }
        mQsVelocityTracker.computeCurrentVelocity(1000);
        return mQsVelocityTracker.getYVelocity();
    }

    boolean updateAndGetTouchAboveFalsingThreshold() {
        mTouchAboveFalsingThreshold = mFullyExpanded;
        return mTouchAboveFalsingThreshold;
    }

    @VisibleForTesting
    void onHeightChanged() {
        mMaxExpansionHeight = isQsFragmentCreated() ? mQs.getDesiredHeight() : 0;
        if (getExpanded() && mFullyExpanded) {
            mExpansionHeight = mMaxExpansionHeight;
            if (mExpansionHeightSetToMaxListener != null) {
                mExpansionHeightSetToMaxListener.onExpansionHeightSetToMax(true);
            }
        }
        if (mAccessibilityManager.isEnabled()) {
            // TODO (b/265193930): remove dependency on NPVC
            mPanelView.getRootView().setAccessibilityPaneTitle(
                    mPanelViewControllerLazy.get().determineAccessibilityPaneTitle());
        }
        mNotificationStackScrollLayoutController.setMaxTopPadding(mMaxExpansionHeight);
    }

    private void collapseOrExpandQs() {
        if (mSplitShadeEnabled) {
            return; // QS is always expanded in split shade
        }
        if (getExpanded() && isMistSeparateShade()
                && mAxQsShadePolicy.get().collapseSeparateShade()) {
            return;
        }
        onExpansionStarted();
        if (getExpanded()) {
            flingQs(0, FLING_COLLAPSE, null, true);
        } else if (isExpansionEnabled()) {
            mLockscreenGestureLogger.write(MetricsProto.MetricsEvent.ACTION_SHADE_QS_TAP, 0, 0);
            if (isMistQsEnabled() && mQs != null) {
                mQs.setForceQsEvent(true);
            }
            flingQs(0, FLING_EXPAND, null, true);
        }
    }

    private void onScroll(int scrollY) {
        mShadeHeaderController.setQsScrollY(scrollY);
        if (scrollY > 0 && !mFullyExpanded) {
            // TODO (b/265193930): remove dependency on NPVC
            // If we are scrolling QS, we should be fully expanded.
            mPanelViewControllerLazy.get().expandToQs();
        }
    }

    boolean isTrackingBlocked() {
        return mConflictingExpansionGesture && getExpanded();
    }

    boolean isExpansionAnimating() {
        return mExpansionAnimator != null;
    }

    @VisibleForTesting
    boolean isConflictingExpansionGesture() {
        return mConflictingExpansionGesture;
    }

    /** handles touches in Qs panel area */
    boolean handleTouch(MotionEvent event, boolean isFullyCollapsed,
            boolean isShadeOrQsHeightAnimationRunning) {
        return handleTouch(event, isFullyCollapsed, isShadeOrQsHeightAnimationRunning,
                false /* isSynthesizedDown */);
    }

    boolean handleTouch(MotionEvent event, boolean isFullyCollapsed,
            boolean isShadeOrQsHeightAnimationRunning, boolean isSynthesizedDown) {
        if (!isSynthesizedDown) updateQsExpansionOrigin(event);
        boolean separateShadeGesturePrepared = false;
        if (mSeparateShadeGesturePending) {
            mSeparateShadeGesturePending = false;
            if (event.getDownTime() == mSeparateShadeGestureDownTime
                    && !mDozing && mBarState == StatusBarState.SHADE && isMistSeparateShade()
                    && (event.getActionMasked() == MotionEvent.ACTION_DOWN
                            || event.getActionMasked() == MotionEvent.ACTION_MOVE
                            || event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN)) {
                prepareSplitShade(mSeparateShadeGestureOpensQs);
                mTwoFingerExpandPossible = isExpansionEnabled();
                separateShadeGesturePrepared = true;
                if (isExpandImmediate()) {
                    mMetricsLogger.count(COUNTER_PANEL_OPEN_QS, 1);
                }
            }
        }
        boolean legacySplitShade = isLegacySplitShadeEligible()
                && mBarState == StatusBarState.SHADE;
        if (!isFullyCollapsed
                && (legacySplitShade || isMistSeparateNotificationShade())) {
            return false;
        }
        boolean isSwipeDisabled = isLockscreenQsDisabled();
        if (isSplitShadeAndTouchXOutsideQs(event.getX())) {
            mShadeLog.logMotionEvent(event, "handleQsTouch: touch outside QS");
            return false;
        }
        float statusBarThreshold = legacySplitShade
                ? mStatusBarMinHeight * 2.0f : mStatusBarMinHeight;
        boolean isInStatusBar = event.getY(event.getActionIndex()) < statusBarThreshold;
        if (ShadeExpandsOnStatusBarLongPress.isEnabled() && isInStatusBar 
                && !isSwipeDisabled) {
            mStatusBarLongPressGestureDetector.get().handleTouch(event);
        }
        if (separateShadeGesturePrepared
                && event.getActionMasked() != MotionEvent.ACTION_POINTER_DOWN) {
            return false;
        }
        if (legacySplitShade) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN && !isSynthesizedDown) {
                prepareSplitShade(event);
            }
            return false;
        }
        final int action = event.getActionMasked();
        boolean collapsedQs = !getExpanded() && !mSplitShadeEnabled;
        boolean expansionEnabled = isExpansionEnabled();
        if (!expansionEnabled) {
            mShadeLog.logQsExpansionNotEnabled(mExpansionEnabledPolicy, mExpansionEnabledAmbient,
                    mRemoteInputManager.isRemoteInputActive());
        }
        boolean expandedShadeCollapsedQs = mShadeExpandedFraction == 1f
                && mBarState != KEYGUARD && collapsedQs && expansionEnabled;
        if (action == MotionEvent.ACTION_DOWN && expandedShadeCollapsedQs) {
            // Down in the empty area while fully expanded - go to QS.
            mShadeLog.logMotionEvent(event, "handleQsTouch: down action, QS tracking enabled");
            setTracking(true);
            traceQsJank(true, false);
            mConflictingExpansionGesture = true;
            onExpansionStarted();
            mInitialHeightOnTouch = getExpansionHeightForTouch();
            mInitialTouchY = event.getY();
            mInitialTouchX = event.getX();
        }
        if (!isFullyCollapsed && !isShadeOrQsHeightAnimationRunning) {
            handleDown(event);
        }
        // defer touches on QQS to shade while shade is collapsing. Added margin for error
        // as sometimes the qsExpansionFraction can be a tiny value instead of 0 when in QQS.
        if (!mSplitShadeEnabled && !mLastShadeFlingWasExpanding
                && computeExpansionFraction() <= 0.01 && mShadeExpandedFraction < 1.0) {
            setTracking(false);
        }
        if (isSwipeDisabled) {
            setTracking(false);
        }
        if (!isExpandImmediate() && isTracking()) {
            onTouch(event);
            if (!mConflictingExpansionGesture && !mSplitShadeEnabled) {
                return true;
            }
        }
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            mConflictingExpansionGesture = false;
            maybeResetEarlyExpansion();
        }
        if (action == MotionEvent.ACTION_DOWN && isFullyCollapsed && isExpansionEnabled()) {
            mTwoFingerExpandPossible = !isSynthesizedDown
                    || mBarState != StatusBarState.SHADE || !isMistSeparateShade();
        }
        if (mTwoFingerExpandPossible && isOpenQsEvent(event) && isInStatusBar) {
            mMetricsLogger.count(COUNTER_PANEL_OPEN_QS, 1);
            if (isMistQsEnabled() && mQs != null) {
                mQs.setForceQsEvent(true);
            }
            setExpandImmediate(true);
            mNotificationStackScrollLayoutController.setShouldShowShelfOnly(!mSplitShadeEnabled);
            if (mExpansionHeightSetToMaxListener != null) {
                mExpansionHeightSetToMaxListener.onExpansionHeightSetToMax(false);
            }

            // Normally, we start listening when the panel is expanded, but here we need to start
            // earlier so the state is already up to date when dragging down.
            setListening(true);
        }
        return false;
    }

    void prepareSplitShade(MotionEvent event) {
        updateQsExpansionOrigin(event);
        mSeparateShadeGesturePending = false;
        prepareSplitShade(isOpenQsEvent(event));
    }

    private void updateQsExpansionOrigin(MotionEvent event) {
        if (!isMistQsEnabled() || event.getActionMasked() != MotionEvent.ACTION_DOWN
                || event.getDownTime() == mQsExpansionOriginDownTime) {
            return;
        }
        if (mShadeExpandedFraction > 0f
                && (mShadeExpandedFraction < 1f || getExpanded())) {
            return;
        }
        mQsExpansionOriginDownTime = event.getDownTime();
        mPanelView.getLocationOnScreen(mQsExpansionOriginLocation);
        int width = mPanelView.getWidth();
        if (width <= 0) width = mResources.getDisplayMetrics().widthPixels;
        mQsExpansionFromLeft =
                event.getRawX() - mQsExpansionOriginLocation[0] < width * 0.5f;
        updateMiuiShadeExpansion();
        if (mQs != null) mQs.setQsExpansionFromLeft(mQsExpansionFromLeft);
    }

    private void prepareSplitShade(boolean openQs) {
        boolean mistSeparateShade = isMistSeparateShade();
        if ((!isLegacySplitShadeEligible() && !mistSeparateShade)
                || mBarState != StatusBarState.SHADE) {
            return;
        }
        closeQs();
        setTracking(false);
        mConflictingExpansionGesture = false;
        mTwoFingerExpandPossible = false;
        openQs &= isExpansionEnabled() && !isLockscreenQsDisabled();
        if (mistSeparateShade && mQs != null) {
            mQs.setForceQsEvent(openQs);
        }
        setExpandImmediate(openQs);
        mNotificationStackScrollLayoutController.setShouldShowShelfOnly(openQs);
        if (openQs) {
            setListening(true);
        }
        updateQsSplitShadeState();
        updateExpansion();
        updateQsState();
    }

    private void handleDown(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            // When the shade is fully-expanded, an inward swipe from the L/R edge should first
            // allow the back gesture's animation to preview the shade animation (if enabled).
            // (swipes starting closer to the center of the screen will not be affected)
            if (QuickStepContract.ALLOW_BACK_GESTURE_IN_SHADE
                    && mPanelViewControllerLazy.get().mAnimateBack) {
                updateGestureInsetsCache();
                if (shouldBackBypassQuickSettings(event.getX())) {
                    return;
                }
            }
            if (shouldQuickSettingsIntercept(event.getX(), event.getY(), -1)) {
                mShadeLog.logMotionEvent(event,
                        "handleQsDown: down action, QS tracking enabled");
                setTracking(true);
                onExpansionStarted();
                mInitialHeightOnTouch = getExpansionHeightForTouch();
                mInitialTouchY = event.getY();
                mInitialTouchX = event.getX();
                // TODO (b/265193930): remove dependency on NPVC
                // If we interrupt an expansion gesture here, make sure to update the state
                // correctly.
                mPanelViewControllerLazy.get().notifyExpandingFinished();
            }
        }
    }

    private void onTouch(MotionEvent event) {
        int pointerIndex = event.findPointerIndex(mTrackingPointer);
        if (pointerIndex < 0) {
            pointerIndex = 0;
            mTrackingPointer = event.getPointerId(pointerIndex);
        }
        final float y = event.getY(pointerIndex);
        final float x = event.getX(pointerIndex);
        final float h = y - mInitialTouchY;

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mShadeLog.logMotionEvent(event, "onQsTouch: down action, QS tracking enabled");
                setTracking(true);
                traceQsJank(true, false);
                mInitialTouchY = y;
                mInitialTouchX = x;
                onExpansionStarted();
                mInitialHeightOnTouch = getExpansionHeightForTouch();
                initVelocityTracker();
                trackMovement(event);
                setEarlyExpansion();
                break;

            case MotionEvent.ACTION_POINTER_UP:
                final int upPointer = event.getPointerId(event.getActionIndex());
                if (mTrackingPointer == upPointer) {
                    // gesture is ongoing, find a new pointer to track
                    final int newIndex = event.getPointerId(0) != upPointer ? 0 : 1;
                    final float newY = event.getY(newIndex);
                    final float newX = event.getX(newIndex);
                    mTrackingPointer = event.getPointerId(newIndex);
                    mInitialHeightOnTouch = getExpansionHeightForTouch();
                    mInitialTouchY = newY;
                    mInitialTouchX = newX;
                }
                break;

            case MotionEvent.ACTION_MOVE:
                setExpansionHeightFromGesture(h + mInitialHeightOnTouch);
                // TODO (b/265193930): remove dependency on NPVC
                if (h >= mPanelViewControllerLazy.get().getFalsingThreshold()) {
                    mTouchAboveFalsingThreshold = true;
                }
                trackMovement(event);
                break;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mShadeLog.logMotionEvent(event,
                        "onQsTouch: up/cancel action, QS tracking disabled");
                setTracking(false);
                mTrackingPointer = -1;
                trackMovement(event);
                float fraction = computeExpansionFraction();
                if (fraction != 0f || y >= mInitialTouchY) {
                    flingQsWithCurrentVelocity(y,
                            event.getActionMasked() == MotionEvent.ACTION_CANCEL);
                } else {
                    maybeResetEarlyExpansion();
                    traceQsJank(false,
                            event.getActionMasked() == MotionEvent.ACTION_CANCEL);
                }
                if (mQsVelocityTracker != null) {
                    mQsVelocityTracker.recycle();
                    mQsVelocityTracker = null;
                }
                break;
        }
    }

    /** intercepts touches on Qs panel area. */
    boolean onIntercept(MotionEvent event) {
        if ((isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE)
                || isMistSeparateNotificationShade()) {
            return false;
        }
        if (mExpansionAnimator != null && mAnimatorExpand && !isTracking()
                && isMiuiQsContentTouch(event)) {
            mExpansionAnimator.end();
            setExpansionHeight(getMaxExpansionHeight());
        }
        int pointerIndex = event.findPointerIndex(mTrackingPointer);
        if (pointerIndex < 0) {
            pointerIndex = 0;
            mTrackingPointer = event.getPointerId(pointerIndex);
        }
        final float x = event.getX(pointerIndex);
        final float y = event.getY(pointerIndex);

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mInitialTouchY = y;
                mInitialTouchX = x;
                initVelocityTracker();
                trackMovement(event);
                float qsExpansionFraction = computeExpansionFraction();
                // Intercept the touch if QS is between fully collapsed and fully expanded state
                if (!mSplitShadeEnabled
                        && qsExpansionFraction > 0.0 && qsExpansionFraction < 1.0) {
                    mShadeLog.logMotionEvent(event,
                            "onQsIntercept: down action, QS partially expanded/collapsed");
                    return true;
                }
                if (mExpansionAnimator != null) {
                    mInitialHeightOnTouch = getExpansionHeightForTouch();
                    mShadeLog.logMotionEvent(event,
                            "onQsIntercept: down action, QS tracking enabled");
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                final int upPointer = event.getPointerId(event.getActionIndex());
                if (mTrackingPointer == upPointer) {
                    // gesture is ongoing, find a new pointer to track
                    final int newIndex = event.getPointerId(0) != upPointer ? 0 : 1;
                    mTrackingPointer = event.getPointerId(newIndex);
                    mInitialHeightOnTouch = getExpansionHeightForTouch();
                    mInitialTouchX = event.getX(newIndex);
                    mInitialTouchY = event.getY(newIndex);
                }
                break;

            case MotionEvent.ACTION_MOVE:
                final float h = y - mInitialTouchY;
                trackMovement(event);
                if (isTracking()) {
                    // Already tracking because onOverscrolled was called. We need to update here
                    // so we don't stop for a frame until the next touch event gets handled in
                    // onTouchEvent.
                    setExpansionHeightFromGesture(h + mInitialHeightOnTouch);
                    return true;
                }

                // TODO (b/265193930): remove dependency on NPVC
                float touchSlop = event.getClassification()
                        == MotionEvent.CLASSIFICATION_AMBIGUOUS_GESTURE
                        ? mTouchSlop * mSlopMultiplier
                        : mTouchSlop;
                if ((h > touchSlop || (h < -touchSlop && getExpanded()))
                        && Math.abs(h) > Math.abs(x - mInitialTouchX)
                        && shouldQuickSettingsIntercept(
                        mInitialTouchX, mInitialTouchY, h)) {
                    mShadeLog.onQsInterceptMoveQsTrackingEnabled(h);
                    setTracking(true);
                    traceQsJank(true, false);
                    onExpansionStarted();
                    mPanelViewControllerLazy.get().notifyExpandingFinished();
                    mInitialHeightOnTouch = getExpansionHeightForTouch();
                    mInitialTouchY = y;
                    mInitialTouchX = x;
                    mNotificationStackScrollLayoutController.cancelLongPress();
                    setEarlyExpansion();
                    return true;
                } else {
                    mShadeLog.logQsTrackingNotStarted(mInitialTouchY, y, h, touchSlop,
                            getExpanded(), mPanelViewControllerLazy.get().isKeyguardShowing(),
                            isExpansionEnabled(), event.getDownTime());
                }
                break;

            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP:
                trackMovement(event);
                mShadeLog.logMotionEvent(event, "onQsIntercept: up action, QS tracking disabled");
                setTracking(false);
                break;
        }
        return false;
    }

    /**
     * Animate QS closing by flinging it.
     * If QS is expanded, it will collapse into QQS and stop.
     * If in split shade, it will collapse the whole shade.
     *
     * @param animateAway Do not stop when QS becomes QQS. Fling until QS isn't visible anymore.
     */
    void animateCloseQs(boolean animateAway) {
        if (mExpansionAnimator != null) {
            if (!mAnimatorExpand) {
                return;
            }
            float height = mExpansionHeight;
            mExpansionAnimator.cancel();
            setExpansionHeight(height);
        }
        flingQs(0 /* vel */, animateAway ? FLING_HIDE : FLING_COLLAPSE);
    }

    private void cancelExpansionAnimation() {
        if (mExpansionAnimator != null) {
            mExpansionAnimator.cancel();
        } else {
            setQsOverscroll(0f);
        }
    }

    /** @see #flingQs(float, int, Runnable, boolean) */
    void flingQs(float vel, int type) {
        flingQs(vel, type, null /* onFinishRunnable */, false /* isClick */);
    }

    /**
     * Animates QS or QQS as if the user had swiped up or down.
     *
     * @param vel              Finger velocity or 0 when not initiated by touch events.
     * @param type             Either FLING_EXPAND, FLING_COLLAPSE or FLING_HIDE.
     * @param onFinishRunnable Runnable to be executed at the end of animation.
     * @param isClick          If originated by click (different interpolator and duration.)
     */
    private void flingQs(float vel, int type, final Runnable onFinishRunnable,
            boolean isClick) {
        if (type == FLING_EXPAND && isLockscreenQsDisabled()) {
            Log.i(TAG, " can't expand qs since forbidden wipe down QS:" + isExpansionEnabled());
            setQsOverscroll(0f);
            traceQsJank(false, false);
            return;
        }
        mShadeLog.flingQs(type, isClick);
        float overscroll = mQsOverscroll;
        cancelExpansionAnimation();
        setQsOverscroll(overscroll);
        float target;
        switch (type) {
            case FLING_EXPAND:
                target = getMaxExpansionHeight();
                break;
            case FLING_COLLAPSE:
                if (mSplitShadeEnabled) {
                    Log.wtfStack(TAG, "FLING_COLLAPSE called in split shade");
                }
                setExpandImmediate(false);
                target = getMinExpansionHeight();
                break;
            case FLING_HIDE:
            default:
                if (isQsFragmentCreated()) {
                    mQs.closeDetail();
                }
                target = 0;
        }
        boolean expanding = type == FLING_EXPAND;
        boolean useSpring = mBounceEnabled && expanding && !isClick
                && mBarState == StatusBarState.SHADE
                && !mDozing && !mSplitShadeEnabled && !isLegacySplitShadeEligible();
        if (target == mExpansionHeight && (!useSpring || (mQsOverscroll == 0f && vel <= 0))) {
            setQsOverscroll(0f);
            if (onFinishRunnable != null) {
                onFinishRunnable.run();
            }
            traceQsJank(false, type != FLING_EXPAND);
            return;
        }

        // If we move in the opposite direction, reset velocity and use a different duration.
        boolean oppositeDirection = false;
        if (vel > 0 && !expanding || vel < 0 && expanding) {
            if (!useSpring) {
                vel = 0;
            }
            oppositeDirection = true;
        }
        ValueAnimator animator = useSpring
                ? ShadeExpansionSpring.createAnimator(mExpansionHeight, target, mQsOverscroll,
                        vel, mPanelView.getContext().getResources().getDisplayMetrics().density,
                        (height, amount) -> {
                            mBatchingQsExpansionUpdates = true;
                            try {
                                setQsOverscroll(amount);
                                setExpansionHeight(
                                        height == target ? getMaxExpansionHeight() : height);
                            } finally {
                                mBatchingQsExpansionUpdates = false;
                                updateQsFrameTranslation();
                            }
                        })
                : ValueAnimator.ofFloat(mExpansionHeight, target);
        if (isClick) {
            animator.setInterpolator(Interpolators.TOUCH_RESPONSE);
            animator.setDuration(368);
        } else if (!useSpring) {
            if (mFlingQsWithoutClickListener != null) {
                mFlingQsWithoutClickListener.onFlingQsWithoutClick(animator, mExpansionHeight,
                        target, vel);
            }
        }
        if (oppositeDirection && !useSpring) {
            animator.setDuration(350);
        }
        if (!useSpring) {
            animator.addUpdateListener(animation -> {
                setQsOverscroll(overscroll * (1f - animation.getAnimatedFraction()));
                setExpansionHeight((Float) animation.getAnimatedValue());
            });
        }
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean mIsCanceled;

            @Override
            public void onAnimationCancel(Animator animation) {
                mIsCanceled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (mExpansionAnimator != animation) {
                    return;
                }
                setQsOverscroll(0f);
                mAnimatingHiddenFromCollapsed = false;
                mAnimating = false;
                mPanelViewControllerLazy.get().notifyExpandingFinished();
                mNotificationStackScrollLayoutController.resetCheckSnoozeLeavebehind();
                mExpansionAnimator = null;
                if (onFinishRunnable != null) {
                    onFinishRunnable.run();
                }
                traceQsJank(false, mIsCanceled);
            }
        });
        // This can call onExpansionStarted(), so finish it before installing the animator.
        // Install all state before start(): disabled animations finish synchronously.
        mPanelViewControllerLazy.get().notifyExpandingStarted();
        mAnimating = true;
        mExpansionAnimator = animator;
        mAnimatorExpand = expanding;
        mAnimatingHiddenFromCollapsed =
                computeExpansionFraction() == 0.0f && target == 0;
        boostInteraction((int) animator.getDuration());
        animator.start();
    }

    private void flingQsWithCurrentVelocity(float y, boolean isCancelMotionEvent) {
        float vel = getCurrentVelocity();
        // TODO (b/265193930): remove dependency on NPVC
        boolean expandsQs = mPanelViewControllerLazy.get().flingExpandsQs(vel);
        int maxHeight = getMaxExpansionHeight();
        boolean wasFullyExpandedOnDown = maxHeight > 0 && mInitialHeightOnTouch >= maxHeight;
        if (expandsQs) {
            if (mFalsingManager.isUnlockingDisabled()
                    || (!wasFullyExpandedOnDown && isQsFalseTouch())) {
                expandsQs = false;
            } else if (!wasFullyExpandedOnDown) {
                logQsSwipeDown(y);
            }
        } else if (vel < 0) {
            mFalsingManager.isFalseTouch(QS_COLLAPSE);
        }

        int flingType;
        if (expandsQs && !isCancelMotionEvent) {
            flingType = FLING_EXPAND;
        } else if (mSplitShadeEnabled) {
            flingType = FLING_HIDE;
        } else {
            flingType = FLING_COLLAPSE;
        }
        flingQs(vel, flingType);
    }

    private void logQsSwipeDown(float y) {
        float vel = getCurrentVelocity();
        final int gesture = mBarState == KEYGUARD ? MetricsProto.MetricsEvent.ACTION_LS_QS
                : MetricsProto.MetricsEvent.ACTION_SHADE_QS_PULL;
        // TODO (b/265193930): remove dependency on NPVC
        float displayDensity = mPanelViewControllerLazy.get().getDisplayDensity();
        mLockscreenGestureLogger.write(gesture,
                (int) ((y - getInitialTouchY()) / displayDensity), (int) (vel / displayDensity));
    }

    private void setEarlyExpansion() {
        if (QSComposeFragment.isEnabled() && mQs != null) {
            mQs.setExpanded(true);
            mMediaHierarchyManager.setQsExpanded(true);
        }
    }

    private void maybeResetEarlyExpansion() {
        if (isMistQsEnabled()) {
            updateQsState();
        } else {
            resetEarlyExpansion();
        }
    }

    private void resetEarlyExpansion() {
        if (QSComposeFragment.isEnabled()) {
            updateQsState();
            mMediaHierarchyManager.setQsExpanded(getExpanded());
        }
    }

    @NeverCompile
    @Override
    public void dump(@NonNull PrintWriter pw, @NonNull String[] args) {
        pw.println(TAG + ":");
        IndentingPrintWriter ipw = asIndenting(pw);
        ipw.increaseIndent();
        ipw.print("getExpanded()=");
        ipw.println(getExpanded());
        ipw.print("isExpandImmediate()=");
        ipw.println(isExpandImmediate());
        ipw.print("mAnimateNextNotificationBounds=");
        ipw.println(mAnimateNextNotificationBounds);
        ipw.print("mAnimating=");
        ipw.println(mAnimating);
        ipw.print("mAnimatingHiddenFromCollapsed=");
        ipw.println(mAnimatingHiddenFromCollapsed);
        ipw.print("mAnimatorExpand=");
        ipw.println(mAnimatorExpand);
        ipw.print("mBarState=");
        ipw.println(mBarState);
        ipw.print("mCachedGestureInsets=");
        ipw.println(mCachedGestureInsets);
        ipw.print("mCachedWindowWidth=");
        ipw.println(mCachedWindowWidth);
        ipw.print("mClippingAnimationEndBounds=");
        ipw.println(mClippingAnimationEndBounds);
        ipw.print("mCollapsedOnDown=");
        ipw.println(mCollapsedOnDown);
        ipw.print("mConflictingExpansionGesture=");
        ipw.println(mConflictingExpansionGesture);
        ipw.print("mDistanceForFullShadeTransition=");
        ipw.println(mDistanceForFullShadeTransition);
        ipw.print("mDisplayLeftInset=");
        ipw.println(mDisplayLeftInset);
        ipw.print("mDisplayRightInset=");
        ipw.println(mDisplayRightInset);
        ipw.print("mDozing=");
        ipw.println(mDozing);
        ipw.print("mEnableClipping=");
        ipw.println(mEnableClipping);
        ipw.print("mExpandedWhenExpandingStarted=");
        ipw.println(mExpandedWhenExpandingStarted);
        ipw.print("mExpansionEnabledAmbient=");
        ipw.println(mExpansionEnabledAmbient);
        ipw.print("mExpansionEnabledPolicy=");
        ipw.println(mExpansionEnabledPolicy);
        ipw.print("mExpansionFromOverscroll=");
        ipw.println(mExpansionFromOverscroll);
        ipw.print("mExpansionHeight=");
        ipw.println(mExpansionHeight);
        ipw.print("mShadeOverScrollAmount=");
        ipw.println(mShadeOverScrollAmount);
        ipw.print("mQsOverscroll=");
        ipw.println(mQsOverscroll);
        ipw.print("mFalsingThreshold=");
        ipw.println(mFalsingThreshold);
        ipw.print("mFullyExpanded=");
        ipw.println(mFullyExpanded);
        ipw.print("mInitialHeightOnTouch=");
        ipw.println(mInitialHeightOnTouch);
        ipw.print("mInitialTouchX=");
        ipw.println(mInitialTouchX);
        ipw.print("mInitialTouchY=");
        ipw.println(mInitialTouchY);
        ipw.print("mInterceptRegion=");
        ipw.println(mInterceptRegion);
        ipw.print("mIsFullWidth=");
        ipw.println(mIsFullWidth);
        ipw.print("mIsPulseExpansionResettingAnimator=");
        ipw.println(mIsPulseExpansionResettingAnimator);
        ipw.print("mIsTranslationResettingAnimator=");
        ipw.println(mIsTranslationResettingAnimator);
        ipw.print("mLargeScreenShadeHeaderHeight=");
        ipw.println(mLargeScreenShadeHeaderHeight);
        ipw.print("mLastClipBounds=");
        ipw.println(mLastClipBounds);
        ipw.print("mLastOverscroll=");
        ipw.println(mLastOverscroll);
        ipw.print("mLastShadeFlingWasExpanding=");
        ipw.println(mLastShadeFlingWasExpanding);
        ipw.print("mLockscreenNotificationPadding=");
        ipw.println(mLockscreenNotificationPadding);
        ipw.print("mMaxExpansionHeight=");
        ipw.println(mMaxExpansionHeight);
        ipw.print("mMinExpansionHeight=");
        ipw.println(mMinExpansionHeight);
        ipw.print("mNotificationBoundsAnimationDelay=");
        ipw.println(mNotificationBoundsAnimationDelay);
        ipw.print("mNotificationBoundsAnimationDuration=");
        ipw.println(mNotificationBoundsAnimationDuration);
        ipw.print("mQuickQsHeaderHeight=");
        ipw.println(mQuickQsHeaderHeight);
        ipw.print("mScrimCornerRadius=");
        ipw.println(mScrimCornerRadius);
        ipw.print("mScrimEnabled=");
        ipw.println(mScrimEnabled);
        ipw.print("mScreenCornerRadius=");
        ipw.println(mScreenCornerRadius);
        ipw.print("mShadeExpandedFraction=");
        ipw.println(mShadeExpandedFraction);
        ipw.print("mShadeExpandedHeight=");
        ipw.println(mShadeExpandedHeight);
        ipw.print("mSlopMultiplier=");
        ipw.println(mSlopMultiplier);
        ipw.print("mSplitShadeEnabled=");
        ipw.println(mSplitShadeEnabled);
        ipw.print("mSplitShadeNotificationsScrimMarginBottom=");
        ipw.println(mSplitShadeNotificationsScrimMarginBottom);
        ipw.print("mStackScrollerOverscrolling=");
        ipw.println(mStackScrollerOverscrolling);
        ipw.print("mStatusBarMinHeight=");
        ipw.println(mStatusBarMinHeight);
        ipw.print("mTouchAboveFalsingThreshold=");
        ipw.println(mTouchAboveFalsingThreshold);
        ipw.print("mTouchSlop=");
        ipw.println(mTouchSlop);
        ipw.print("mTracking=");
        ipw.println(isTracking());
        ipw.print("mTrackingPointer=");
        ipw.println(mTrackingPointer);
        ipw.print("mTransitionToFullShadePosition=");
        ipw.println(mTransitionToFullShadePosition);
        ipw.print("mTransitioningToFullShadeProgress=");
        ipw.println(mTransitioningToFullShadeProgress);
        ipw.print("mTranslationForFullShadeTransition=");
        ipw.println(mTranslationForFullShadeTransition);
        ipw.print("mTwoFingerExpandPossible=");
        ipw.println(mTwoFingerExpandPossible);
        ipw.print("mUseLargeScreenShadeHeader=");
        ipw.println(mUseLargeScreenShadeHeader);
        ipw.print("mVisible=");
        ipw.println(mVisible);
    }

    /** */
    FragmentHostManager.FragmentListener getQsFragmentListener() {
        return new QsFragmentListener();
    }

    /** */
    public final class QsFragmentListener implements FragmentHostManager.FragmentListener,
            TunerService.Tunable {

        private int mLastDisplayIdWithMediaVisibilityChange = Display.DEFAULT_DISPLAY;

        /** */
        @Override
        public void onFragmentViewCreated(String tag, Fragment fragment) {
            mQs = (QS) fragment;
            mQs.setPanelView(mQsHeightListener);
            mQs.setCollapseExpandAction(mQsCollapseExpandAction);
            mQs.setHeaderClickable(isExpansionEnabled());
            mQs.setOverscrolling(mStackScrollerOverscrolling);
            updateQsSplitShadeState();
            mQs.setIsNotificationPanelFullWidth(mIsFullWidth);
            if (QSComposeFragment.isEnabled()) {
                mQs.setQqsHeightListener(mQqsHeightListener);
            }

            // recompute internal state when qspanel height changes
            mQs.getView().addOnLayoutChangeListener(
                    (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                        final int height = bottom - top;
                        final int oldHeight = oldBottom - oldTop;
                        if (height != oldHeight) {
                            onHeightChanged();
                        }
                    });
            mQs.setCollapsedMediaVisibilityChangedListener((visible) -> {
                if (visible != mLastMediaVisibility) {
                    mLastMediaVisibility = visible;
                    mPanelViewControllerLazy.get().positionClockAndNotifications();
                }
                boolean shouldSkipAnimation = false;

                if (ShadeWindowGoesAround.isEnabled() && mLastDisplayIdWithMediaVisibilityChange
                        != getDisplayId()) {
                    // Let's not animate the bounds if the visibility change is due to the
                    // display being changed, otherwise we'll see some animation after the
                    // shade changes display.
                    shouldSkipAnimation = true;
                    mLastDisplayIdWithMediaVisibilityChange = getDisplayId();
                }
                if (mQs.isHeaderShown() && !shouldSkipAnimation && !mPanelSwipeInProgress) {
                    setAnimateNextNotificationBounds(
                            StackStateAnimator.ANIMATION_DURATION_STANDARD, 0);
                    mNotificationStackScrollLayoutController.animateNextTopPaddingChange();

                }
            });
            mLockscreenShadeTransitionController.setQS(mQs);
            if (QSComposeFragment.isEnabled()) {
                QSHeaderBoundsProvider provider = new QSHeaderBoundsProvider(
                        mQs::getHeaderLeft,
                        mQs::getHeaderHeight,
                        rect -> {
                            mQs.getHeaderBoundsOnScreen(rect);
                            return Unit.INSTANCE;
                        }
                );

                mNotificationStackScrollLayoutController.setQsHeaderBoundsProvider(provider);
            } else {
                mNotificationStackScrollLayoutController.setQsHeader((ViewGroup) mQs.getHeader());
            }
            mQs.setScrollListener(mQsScrollListener);
            mTunerService.addTunable(this, STATUS_BAR_QUICK_QS_PULLDOWN);
            mTunerService.addTunable(this, QS_SPLIT_SHADE_SETTING);
            mTunerService.addTunable(this, QS_BOUNCE_EFFECT_SETTING);
            mTunerService.addTunable(this, NOTIFICATION_ROW_TRANSPARENCY);
            mTunerService.addTunable(this, NOTIFICATION_ROW_TRANSPARENCY_LOCKSCREEN);
            updateExpansion();
        }

        private int getDisplayId() {
            return mPanelView.getContext().getDisplayId();
        }

        /** */
        @Override
        public void onFragmentViewDestroyed(String tag, Fragment fragment) {
            mTunerService.removeTunable(this);
            // Manual handling of fragment lifecycle is only required because this bridges
            // non-fragment and fragment code. Once we are using a fragment for the notification
            // panel, mQs will not need to be null cause it will be tied to the same lifecycle.
            if (fragment == mQs) {
                cancelShadeOverscroll();
                mLastTransparencyBoundaryFraction = Float.NaN;
                if (mNotificationStackScrollLayoutController != null
                        && mNotificationStackScrollLayoutController.getView() != null) {
                    mNotificationStackScrollLayoutController.getView()
                            .removeCallbacks(mUpdateTransparencyRunnable);
                }
                // Clear it to remove bindings to mQs from the provider.
                if (QSComposeFragment.isEnabled()) {
                    mNotificationStackScrollLayoutController.setQsHeaderBoundsProvider(null);
                } else {
                    mNotificationStackScrollLayoutController.setQsHeader(null);
                }
                mQs = null;
            }
        }

        @Override
        public void onTuningChanged(String key, String newValue) {
            if (STATUS_BAR_QUICK_QS_PULLDOWN.equals(key)) {
                mOneFingerQuickSettingsIntercept = TunerService.parseInteger(newValue, 0);
            } else if (QS_SPLIT_SHADE_SETTING.equals(key)) {
                boolean enabled = TunerService.parseInteger(newValue, 0) != 0;
                if (mQsSplitShadeEnabledLegacy != enabled) {
                    mPanelViewControllerLazy.get().cancelHeightAnimator();
                    cancelShadeOverscroll();
                }
                mQsSplitShadeEnabledLegacy = enabled;
                updateQsSplitShadeState();
                updateQsState();
                updateQsFrameTranslation();
            } else if (QS_BOUNCE_EFFECT_SETTING.equals(key)) {
                boolean enabled = TunerService.parseInteger(newValue, 1) != 0;
                if (mBounceEnabled != enabled) {
                    mBounceEnabled = enabled;
                    if (!enabled) {
                        mPanelViewControllerLazy.get().cancelHeightAnimator();
                        cancelShadeOverscroll();
                    }
                    updateQsFrameTranslation();
                }
            } else if (NOTIFICATION_ROW_TRANSPARENCY.equals(key) ||
                    NOTIFICATION_ROW_TRANSPARENCY_LOCKSCREEN.equals(key)) {
                updateTransparencyIfNeeded();
            }
        }
    }

    private void runUpdateTransparency() {
        NotificationStackScrollLayoutController controller =
                mNotificationStackScrollLayoutController;
        if (controller != null && controller.getView() != null) {
            controller.getView().updateIfNeeded();
        }
    }

    private void updateTransparencyIfNeeded() {
        NotificationStackScrollLayoutController controller = mNotificationStackScrollLayoutController;
        if (controller == null || controller.getView() == null) {
            return;
        }
        NotificationStackScrollLayout view = controller.getView();
        view.removeCallbacks(mUpdateTransparencyRunnable);
        view.post(mUpdateTransparencyRunnable);
    }

    private final class LockscreenShadeTransitionCallback
            implements LockscreenShadeTransitionController.Callback {
        /** Called when pulse expansion has finished and this is going to the full shade. */
        @Override
        public void onPulseExpansionFinished() {
            setAnimateNextNotificationBounds(
                    StackStateAnimator.ANIMATION_DURATION_GO_TO_FULL_SHADE, 0);
            mIsPulseExpansionResettingAnimator = true;
        }

        @Override
        public void setTransitionToFullShadeAmount(float pxAmount, boolean animate, long delay) {
            if (animate && mIsFullWidth) {
                setAnimateNextNotificationBounds(
                        StackStateAnimator.ANIMATION_DURATION_GO_TO_FULL_SHADE, delay);
                mIsTranslationResettingAnimator = mTranslationForFullShadeTransition > 0.0f;
            }
            float endPosition = 0;
            if (pxAmount > 0.0f) {
                if (mSplitShadeEnabled) {
                    float qsHeight = MathUtils.lerp(getMinExpansionHeight(),
                            getMaxExpansionHeight(),
                            mLockscreenShadeTransitionController.getQSDragProgress());
                    setExpansionHeight(qsHeight);
                }

                boolean hasNotifications =
                        mActiveNotificationsInteractor.getAreAnyNotificationsPresentValue();
                if (!hasNotifications && !mMediaDataManager.hasActiveMedia()) {
                    // No notifications are visible, let's animate to the height of qs instead
                    if (isQsFragmentCreated()) {
                        // Let's interpolate to the header height instead of the top padding,
                        // because the toppadding is way too low because of the large clock.
                        // we still want to take into account the edgePosition though as that nicely
                        // overshoots in the stackscroller
                        endPosition = getEdgePosition()
                                - mNotificationStackScrollLayoutController.getTopPadding()
                                + getHeaderHeight();
                    }
                } else {
                    // Interpolating to the new bottom edge position!
                    endPosition = getEdgePosition() + mNotificationStackScrollLayoutController
                            .getFullShadeTransitionInset();
                    if (mBarState == KEYGUARD) {
                        endPosition -= mLockscreenNotificationPadding;
                    }
                }
            }

            // Calculate the overshoot amount such that we're reaching the target after our desired
            // distance, but only reach it fully once we drag a full shade length.
            mTransitioningToFullShadeProgress = Interpolators.FAST_OUT_SLOW_IN.getInterpolation(
                    MathUtils.saturate(pxAmount / mDistanceForFullShadeTransition));

            int position = (int) MathUtils.lerp((float) 0, endPosition,
                    mTransitioningToFullShadeProgress);
            if (mTransitioningToFullShadeProgress > 0.0f) {
                // we want at least 1 pixel otherwise the panel won't be clipped
                position = Math.max(1, position);
            }
            mTransitionToFullShadePosition = position;
            updateExpansion();
        }
    }

    private final class NsslOverscrollTopChangedListener implements
            NotificationStackScrollLayout.OnOverscrollTopChangedListener {
        @Override
        public void onOverscrollTopChanged(float amount, boolean isRubberbanded) {
            // When in split shade, overscroll shouldn't carry through to QS
            if (mSplitShadeEnabled
                    || (isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE)
                    || isMistSeparateNotificationShade()) {
                return;
            }
            cancelExpansionAnimation();
            if (!isExpansionEnabled()) {
                amount = 0f;
            }
            float rounded = amount >= 1f ? amount : 0f;
            setOverScrolling(rounded != 0f && isRubberbanded);
            mExpansionFromOverscroll = rounded != 0f;
            mLastOverscroll = rounded;
            updateQsState();
            setExpansionHeight(getMinExpansionHeight() + rounded);
        }

        @Override
        public void flingTopOverscroll(float velocity, boolean open) {
            // in split shade mode we want to expand/collapse QS only when touch happens within QS
            if (mSplitShadeEnabled
                    || (isLegacySplitShadeEligible() && mBarState == StatusBarState.SHADE)
                    || isMistSeparateNotificationShade()) {
                return;
            }
            mLastOverscroll = 0f;
            mExpansionFromOverscroll = false;
            if (open) {
                // During overscrolling, qsExpansion doesn't actually change that the qs is
                // becoming expanded. Any layout could therefore reset the position again. Let's
                // make sure we can expand
                setOverScrolling(false);
            }
            setExpansionHeight(getExpansionHeight());
            boolean canExpand = isExpansionEnabled();
            flingQs(!canExpand && open ? 0f : velocity,
                    open && canExpand ? FLING_EXPAND : FLING_COLLAPSE, () -> {
                        setOverScrolling(false);
                        updateQsState();
                    }, false);
        }
    }

    void beginJankMonitoring(boolean isFullyCollapsed) {
        InteractionJankMonitor monitor = mInteractionJankMonitorLazy.get();
        if (monitor == null) {
            return;
        }
        // TODO (b/265193930): remove dependency on NPVC
        InteractionJankMonitor.Configuration.Builder builder =
                InteractionJankMonitor.Configuration.Builder.withView(
                        Cuj.CUJ_NOTIFICATION_SHADE_EXPAND_COLLAPSE,
                        mPanelView).setTag(isFullyCollapsed ? "Expand" : "Collapse");
        monitor.begin(builder);
    }

    void endJankMonitoring() {
        InteractionJankMonitor monitor = mInteractionJankMonitorLazy.get();
        if (monitor == null) {
            return;
        }
        monitor.end(Cuj.CUJ_NOTIFICATION_SHADE_EXPAND_COLLAPSE);
    }

    void cancelJankMonitoring() {
        InteractionJankMonitor monitor = mInteractionJankMonitorLazy.get();
        if (monitor == null) {
            return;
        }
        monitor.cancel(Cuj.CUJ_NOTIFICATION_SHADE_EXPAND_COLLAPSE);
    }

    void traceQsJank(boolean startTracing, boolean wasCancelled) {
        InteractionJankMonitor monitor = mInteractionJankMonitorLazy.get();
        if (monitor == null) {
            return;
        }
        if (startTracing) {
            monitor.begin(mPanelView, Cuj.CUJ_NOTIFICATION_SHADE_QS_EXPAND_COLLAPSE);
        } else {
            if (wasCancelled) {
                monitor.cancel(Cuj.CUJ_NOTIFICATION_SHADE_QS_EXPAND_COLLAPSE);
            } else {
                monitor.end(Cuj.CUJ_NOTIFICATION_SHADE_QS_EXPAND_COLLAPSE);
            }
        }
    }

    private void boostInteraction(int durationMs) {
        InteractionBoost.request(durationMs);
    }

    interface ExpansionHeightSetToMaxListener {
        void onExpansionHeightSetToMax(boolean requestPaddingUpdate);
    }

    interface ExpansionHeightListener {
        void onQsSetExpansionHeightCalled(boolean qsFullyExpanded);
    }

    interface ApplyClippingImmediatelyListener {
        void onQsClippingImmediatelyApplied(boolean clipStatusView, Rect lastQsClipBounds,
                int top, boolean qsFragmentCreated, boolean qsVisible);
    }

    interface FlingQsWithoutClickListener {
        void onFlingQsWithoutClick(ValueAnimator animator, float qsExpansionHeight,
                float target, float vel);
    }

    public final void onAppLockerUpdated(String packageName) {
        NotificationStackScrollLayoutController controller = mNotificationStackScrollLayoutController;
        if (controller == null || controller.getView() == null) {
            return;
        }

        NotificationStackScrollLayout view = controller.getView();
        view.post(() -> view.onAppLockerUpdate(packageName));
    }
}
