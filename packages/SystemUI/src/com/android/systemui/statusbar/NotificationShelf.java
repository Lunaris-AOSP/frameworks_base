/*
 * Copyright (C) 2016 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.systemui.statusbar;

import static com.android.keyguard.BouncerPanelExpansionCalculator.aboutToShowBouncerProgress;
import static com.android.systemui.Flags.physicalNotificationMovement;
import static com.android.systemui.util.ColorUtilKt.hexColorString;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.AttributeSet;
import android.util.IndentingPrintWriter;
import android.util.MathUtils;
import android.view.View;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

import androidx.annotation.NonNull;

import com.android.app.animation.Interpolators;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.policy.SystemBarUtils;
import com.android.systemui.animation.ShadeInterpolation;
import com.android.systemui.res.R;
import com.android.systemui.scene.shared.flag.SceneContainerFlag;
import com.android.systemui.shade.transition.LargeScreenShadeInterpolator;
import com.android.systemui.statusbar.notification.ColorUpdateLogger;
import com.android.systemui.statusbar.notification.NotificationUtils;
import com.android.systemui.statusbar.notification.SourceType;
import com.android.systemui.statusbar.notification.row.ActivatableNotificationView;
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow;
import com.android.systemui.statusbar.notification.row.ExpandableView;
import com.android.systemui.statusbar.notification.shared.NotificationBundleUi;
import com.android.systemui.statusbar.notification.shared.NotificationMinimalism;
import com.android.systemui.statusbar.notification.shelf.NotificationShelfBackgroundView;
import com.android.systemui.statusbar.notification.shelf.NotificationShelfIconContainer;
import com.android.systemui.statusbar.notification.stack.AmbientState;
import com.android.systemui.statusbar.notification.stack.AmbientState;
import com.android.systemui.statusbar.notification.stack.AnimationProperties;
import com.android.systemui.statusbar.notification.stack.ExpandableViewState;
import com.android.systemui.statusbar.notification.stack.NotificationRoundnessManager;
import com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout;
import com.android.systemui.statusbar.notification.stack.StackScrollAlgorithm;
import com.android.systemui.statusbar.notification.stack.ViewState;
import com.android.systemui.statusbar.phone.NotificationIconContainer;
import com.android.systemui.util.DumpUtilsKt;

import java.io.PrintWriter;
import java.util.HashSet;
import java.util.HashMap;
import java.util.function.Consumer;

/**
 * A notification shelf view that is placed inside the notification scroller. It manages the
 * overflow icons that don't fit into the regular list anymore.
 */
public class NotificationShelf extends ActivatableNotificationView {

    private static final int TAG_CONTINUOUS_CLIPPING = R.id.continuous_clipping_tag;
    private static final String TAG = "NotificationShelf";
    private static final int MOTO_COMPACT_MAX_ICONS = 7;

    // More extreme version of SLOW_OUT_LINEAR_IN which keeps the icon nearly invisible until after
    // the next icon has translated out of the way, to avoid overlapping.
    private static final Interpolator ICON_ALPHA_INTERPOLATOR =
            new PathInterpolator(0.6f, 0f, 0.6f, 0f);
    private static final SourceType BASE_VALUE = SourceType.from("BaseValue");
    private static final SourceType SHELF_SCROLL = SourceType.from("ShelfScroll");

    @VisibleForTesting
    public NotificationShelfIconContainer mShelfIcons;
    // This field hides mBackgroundNormal from super class for short-shelf alignment
    @VisibleForTesting
    public NotificationShelfBackgroundView mBackgroundNormal;
    private boolean mHideBackground;
    private int mStatusBarHeight;
    private boolean mEnableNotificationClipping;
    private AmbientState mAmbientState;
    private int mPaddingBetweenElements;
    private int mNotGoneIndex;
    private boolean mHasItemsInStableShelf;
    private boolean mAlignedToEnd;
    private int mScrollFastThreshold;
    private boolean mInteractive;
    private boolean mAnimationsEnabled = true;
    private boolean mShowNotificationShelf;
    private final Rect mClipRect = new Rect();
    private int mIndexOfFirstViewInShelf = -1;
    private float mCornerAnimationDistance;
    private float mActualWidth = -1;
    private ObjectAnimator mFadeInAnimator;
    private int mMaxIconsOnLockscreen;
    private boolean mCanModifyColorOfNotifications;
    private boolean mCanInteract;
    private NotificationStackScrollLayout mHostLayout;
    private NotificationRoundnessManager mRoundnessManager;
    private ContentObserver mNotificationDesignObserver;
    private boolean mAlignToCenter = false;
    private boolean mMotoCompactNotificationsEnabled;
    private boolean mMotoCompactDesign;
    private int mMotoCompactIconSpacing;
    private final HashSet<String> mMotoCompactApps = new HashSet<>();
    private Consumer<StatusBarIconView> mMotoIconClickListener;
    private final HashMap<String, CharSequence> mMotoAppLabels = new HashMap<>();
    private float mMotoTouchX = Float.NaN;
    private float mMotoTouchY = Float.NaN;

    public NotificationShelf(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @VisibleForTesting
    public NotificationShelf(Context context, AttributeSet attrs, boolean showNotificationShelf) {
        super(context, attrs);
        mShowNotificationShelf = showNotificationShelf;
    }

    @Override
    @VisibleForTesting
    public void onFinishInflate() {
        super.onFinishInflate();
        mShelfIcons = findViewById(R.id.content);
        mShelfIcons.setClipChildren(false);
        mShelfIcons.setClipToPadding(false);

        mBackgroundNormal = (NotificationShelfBackgroundView) super.mBackgroundNormal;

        setClipToActualHeight(false);
        setClipChildren(false);
        setClipToPadding(false);
        mShelfIcons.setIsStaticLayout(false);
        requestRoundness(/* top = */ 1f, /* bottom = */ 1f, BASE_VALUE, /* animate = */ false);
        updateResources();
        registerNotificationDesignObserver();
    }

    public void bind(AmbientState ambientState, NotificationStackScrollLayout hostLayout,
            NotificationRoundnessManager roundnessManager) {
        mAmbientState = ambientState;
        mHostLayout = hostLayout;
        mRoundnessManager = roundnessManager;
    }

    private void updateResources() {
        Resources res = getResources();
        mStatusBarHeight = SystemBarUtils.getStatusBarHeight(mContext);
        mPaddingBetweenElements = res.getDimensionPixelSize(R.dimen.notification_divider_height);
        mMaxIconsOnLockscreen = res.getInteger(R.integer.max_notif_icons_on_lockscreen);
        mMotoCompactIconSpacing = res.getDimensionPixelSize(
                R.dimen.moto_compact_notification_icon_spacing);

        ViewGroup.LayoutParams layoutParams = getLayoutParams();
        final int newShelfHeight = res.getDimensionPixelOffset(R.dimen.notification_shelf_height);
        if (newShelfHeight != layoutParams.height) {
            layoutParams.height = newShelfHeight;
            setLayoutParams(layoutParams);
        }

        final int padding = res.getDimensionPixelOffset(R.dimen.shelf_icon_container_padding);
        mShelfIcons.setPadding(padding, 0, padding, 0);
        mScrollFastThreshold = res.getDimensionPixelOffset(R.dimen.scroll_fast_threshold);
        mShowNotificationShelf = res.getBoolean(R.bool.config_showNotificationShelf);
        mCornerAnimationDistance = res.getDimensionPixelSize(
                R.dimen.notification_corner_animation_distance);
        mEnableNotificationClipping = res.getBoolean(R.bool.notification_enable_clipping);

        mShelfIcons.setOverrideIconColor(true);
        if (!mShowNotificationShelf) {
            setVisibility(GONE);
        }
        updateNotificationDesignSettings();
        mShelfIcons.setIconSpacing(mMotoCompactDesign ? mMotoCompactIconSpacing : 0);
        updateIfNeeded();
    }

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        mMotoAppLabels.clear();
        updateResources();
    }

    private void registerNotificationDesignObserver() {
        if (!NotificationMinimalism.isEnabled()) {
            return;
        }
        mNotificationDesignObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange) {
                updateNotificationDesignSettings();
                if (mAmbientState != null && mHostLayout != null) {
                    updateAppearance();
                }
            }
        };
        mContext.getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.NOTIFICATION_ICONS_CENTER_ALIGNED),
                false,
                mNotificationDesignObserver,
                UserHandle.USER_ALL);
        mContext.getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.LOCK_SCREEN_MOTO_COMPACT_NOTIFICATIONS),
                false, mNotificationDesignObserver, UserHandle.USER_ALL);
        mContext.getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.LOCK_SCREEN_NOTIFICATION_MINIMALISM),
                false, mNotificationDesignObserver, UserHandle.USER_ALL);
        mContext.getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(
                        com.android.systemui.axdynamicbar.domain.AxDynamicBarSettings
                                .KEY_KEYGUARD_ENABLED),
                false, mNotificationDesignObserver, UserHandle.USER_ALL);
        mContext.getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(
                        com.android.systemui.axdynamicbar.domain.AxDynamicBarSettings
                                .KEY_KEYGUARD_COLOROS_STYLE),
                false, mNotificationDesignObserver, UserHandle.USER_ALL);
    }

    public void destroy() {
        if (mNotificationDesignObserver != null) {
            mContext.getContentResolver().unregisterContentObserver(mNotificationDesignObserver);
            mNotificationDesignObserver = null;
        }
    }

    private void updateNotificationDesignSettings() {
        mAlignToCenter = isCenterAlignmentEnabled();
        applyAlignToCenterToChildren();
        final boolean wasEnabled = mMotoCompactNotificationsEnabled;
        final boolean forceFullSize = Settings.Secure.getIntForUser(mContext.getContentResolver(),
                        com.android.systemui.axdynamicbar.domain.AxDynamicBarSettings
                                .KEY_KEYGUARD_ENABLED,
                        0, UserHandle.USER_CURRENT) == 1
                && Settings.Secure.getIntForUser(mContext.getContentResolver(),
                        com.android.systemui.axdynamicbar.domain.AxDynamicBarSettings
                                .KEY_KEYGUARD_COLOROS_STYLE,
                        0, UserHandle.USER_CURRENT) == 1;
        mMotoCompactNotificationsEnabled = NotificationMinimalism.isEnabled()
                && !forceFullSize
                && Settings.Secure.getIntForUser(mContext.getContentResolver(),
                        Settings.Secure.LOCK_SCREEN_NOTIFICATION_MINIMALISM, 1,
                        UserHandle.USER_CURRENT) == 1
                && Settings.Secure.getIntForUser(mContext.getContentResolver(),
                        Settings.Secure.LOCK_SCREEN_MOTO_COMPACT_NOTIFICATIONS, 0,
                        UserHandle.USER_CURRENT) == 1;
        if (wasEnabled != mMotoCompactNotificationsEnabled && mHostLayout != null) {
            mHostLayout.onMotoCompactDesignChanged();
        }
    }

    public boolean isMotoCompactDesignEnabled() {
        return mMotoCompactNotificationsEnabled;
    }

    public void onUserChanged() {
        mMotoAppLabels.clear();
        updateNotificationDesignSettings();
    }

    private void updateMotoCompactDesign() {
        final boolean enabled = mHostLayout.isMotoCompactDesignActive();
        if (mMotoCompactDesign != enabled) {
            mMotoCompactDesign = enabled;
            mShelfIcons.setIconSpacing(enabled ? mMotoCompactIconSpacing : 0);
            mShelfIcons.setUseVisibleIconCount(enabled);
            mBackgroundNormal.setMotoIconContainer(enabled ? mShelfIcons : null);
            applyAlignToCenterToChildren();
            if (!enabled) {
                mHostLayout.clearMotoCompactSelection();
                for (int i = 0; i < mShelfIcons.getChildCount(); i++) {
                    View icon = mShelfIcons.getChildAt(i);
                    icon.setOnClickListener(null);
                    icon.setClickable(false);
                    icon.setFocusable(false);
                    icon.setSelected(false);
                    if (icon instanceof StatusBarIconView statusIcon) {
                        statusIcon.setIncreasedSize(false);
                    }
                }
            }
            updateOutline();
        }
    }

    public void setMotoIconClickListener(Consumer<StatusBarIconView> listener) {
        mMotoIconClickListener = listener;
    }

    public void onMotoIconClicked(StatusBarIconView icon) {
        if (mMotoCompactDesign && mInteractive
                && icon.getVisibleState() == StatusBarIconView.STATE_ICON) {
            mHostLayout.toggleMotoCompactApp(icon);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            mMotoTouchX = event.getX();
            mMotoTouchY = event.getY();
        }
        return super.onTouchEvent(event);
    }

    /** Include the circular background in each icon's touch target. */
    public StatusBarIconView getTouchedMotoIcon() {
        final float x = mMotoTouchX;
        final float y = mMotoTouchY;
        mMotoTouchX = Float.NaN;
        mMotoTouchY = Float.NaN;
        return getMotoIconAtPosition(x, y);
    }

    public StatusBarIconView getMotoIconAtPosition(float x, float y) {
        if (!mMotoCompactDesign) return null;
        final float radius = getResources().getDimension(
                R.dimen.moto_compact_notification_background_size) / 2f;
        for (int i = 0; i < mShelfIcons.getChildCount(); i++) {
            if (mShelfIcons.getChildAt(i) instanceof StatusBarIconView icon
                    && icon.getVisibleState() != StatusBarIconView.STATE_HIDDEN) {
                float dx = x - (mShelfIcons.getX() + icon.getX() + icon.getWidth() / 2f);
                float dy = y - (mShelfIcons.getY() + icon.getY() + icon.getHeight() / 2f);
                if (dx * dx + dy * dy <= radius * radius) return icon;
            }
        }
        return null;
    }

    private int updateMotoCompactIcons() {
        mMotoCompactApps.clear();
        boolean hasSelectedApp = false;
        for (int i = 0; i < mShelfIcons.getChildCount(); i++) {
            if (mShelfIcons.getChildAt(i) instanceof StatusBarIconView icon) {
                NotificationIconContainer.IconState state = getIconState(icon);
                state.hidden = true;
                state.iconAppearAmount = 0f;
                state.setAlpha(0f);
                icon.setSelected(false);
            }
        }
        for (int i = 0; i < getHostLayoutChildCount(); i++) {
            if (!(getHostLayoutChildAt(i) instanceof ExpandableNotificationRow row)
                    || row.getVisibility() == GONE) continue;
            final StatusBarIconView icon = row.getShelfIcon();
            if (icon == null || getIconState(icon) == null) continue;
            final StatusBarNotification notification = icon.getNotification();
            if (notification == null || !mMotoCompactApps.add(
                    notification.getUserId() + ":" + notification.getPackageName())) continue;
            NotificationIconContainer.IconState state = getIconState(icon);
            state.hidden = false;
            state.iconAppearAmount = 1f;
            state.setAlpha(1f);
            state.setYTranslation(0f);
            state.setScaleX(1f);
            state.setScaleY(1f);
            icon.setIncreasedSize(true);
            icon.setSelected(mHostLayout.isMotoCompactAppSelected(notification));
            hasSelectedApp |= icon.isSelected();
            // Expose the app name, not potentially redacted notification text, to accessibility.
            final String packageName = notification.getPackageName();
            CharSequence label = mMotoAppLabels.get(packageName);
            if (label == null) {
                try {
                    PackageManager pm = mContext.getPackageManager();
                    label = pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0));
                } catch (PackageManager.NameNotFoundException e) {
                    label = packageName;
                }
                mMotoAppLabels.put(packageName, label);
            }
            icon.setContentDescription(label);
            if (!icon.hasOnClickListeners()) {
                icon.setOnClickListener(view -> {
                    if (mMotoIconClickListener != null) mMotoIconClickListener.accept(icon);
                });
            }
        }
        if (!hasSelectedApp) {
            mHostLayout.clearMotoCompactSelection();
        }
        return mMotoCompactApps.size();
    }

    private boolean isCenterAlignmentEnabled() {
        if (!NotificationMinimalism.isEnabled()) {
            return false;
        }
        return Settings.System.getIntForUser(
                mContext.getContentResolver(),
                Settings.System.NOTIFICATION_ICONS_CENTER_ALIGNED,
                0,
                UserHandle.USER_CURRENT) == 1;
    }

    private void applyAlignToCenterToChildren() {
        if (mShelfIcons instanceof NotificationShelfIconContainer) {
            ((NotificationShelfIconContainer) mShelfIcons).setAlignToCenter(isShelfCentered());
        }
    }

    private boolean isShelfCentered() {
        return mAlignToCenter || mMotoCompactDesign;
    }

    public void setAlignToCenter(boolean alignToCenter) {
        if (mAlignToCenter == alignToCenter) return;
        mAlignToCenter = alignToCenter;
        applyAlignToCenterToChildren();
        updateIfNeeded();
    }

    @Override
    protected View getContentView() {
        return mShelfIcons;
    }

    public NotificationIconContainer getShelfIcons() {
        return mShelfIcons;
    }

    public void setShelfIconsVisible(boolean visible) {
        boolean currentlyVisible = mShelfIcons.getVisibility() == VISIBLE
                && Float.compare(mShelfIcons.getAlpha(), 1.0f) == 0;

        if (!visible && (currentlyVisible || mFadeInAnimator != null)) {
            mShelfIcons.setVisibility(GONE);
            if (mFadeInAnimator != null) {
                mFadeInAnimator.cancel();
                mFadeInAnimator = null;
            }
            mShelfIcons.setAlpha(1.0f);
            return;
        }

        if (visible && !currentlyVisible && mFadeInAnimator == null) {
            mFadeInAnimator = ObjectAnimator.ofFloat(mShelfIcons, View.ALPHA, 0.0f, 1.0f);
            mFadeInAnimator.setDuration(200L);
            mFadeInAnimator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationStart(Animator animation) {
                    mShelfIcons.setAlpha(0.0f);
                    mShelfIcons.setVisibility(VISIBLE);
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    mShelfIcons.setAlpha(1.0f);
                    mFadeInAnimator = null;
                }

                @Override
                public void onAnimationCancel(Animator animation) {
                    mShelfIcons.setAlpha(1.0f);
                    mFadeInAnimator = null;
                }
            });
            mFadeInAnimator.start();
        }
    }

    @Override
    @NonNull
    public ExpandableViewState createExpandableViewState() {
        return new ShelfState();
    }

    @Override
    public String toString() {
        return super.toString()
                + " (hideBackground=" + mHideBackground
                + " notGoneIndex=" + mNotGoneIndex
                + " hasItemsInStableShelf=" + mHasItemsInStableShelf
                + " interactive=" + mInteractive
                + " animationsEnabled=" + mAnimationsEnabled
                + " showNotificationShelf=" + mShowNotificationShelf
                + " indexOfFirstViewInShelf=" + mIndexOfFirstViewInShelf
                + ')';
    }

    /**
     * Update the state of the shelf.
     */
    public void updateState(StackScrollAlgorithm.StackScrollAlgorithmState algorithmState,
                            AmbientState ambientState) {
        ExpandableView lastView = ambientState.getLastVisibleBackgroundChild();
        ShelfState viewState = (ShelfState) getViewState();
        if (mShowNotificationShelf && lastView != null) {
            ExpandableViewState lastViewState = lastView.getViewState();
            viewState.copyFrom(lastViewState);

            viewState.height = getIntrinsicHeight();
            viewState.setZTranslation(ambientState.getBaseZHeight());
            viewState.clipTopAmount = 0;

            if (ambientState.isExpansionChanging() && !ambientState.isOnKeyguard()) {
                float expansion = ambientState.getExpansionFraction();
                if (ambientState.isBouncerInTransit()) {
                    viewState.setAlpha(aboutToShowBouncerProgress(expansion));
                } else {
                    if (ambientState.isSmallScreen()) {
                        viewState.setAlpha(ShadeInterpolation.getContentAlpha(expansion));
                    } else {
                        LargeScreenShadeInterpolator interpolator =
                                ambientState.getLargeScreenShadeInterpolator();
                        viewState.setAlpha(interpolator.getNotificationContentAlpha(expansion));
                    }
                }
            } else {
                viewState.setAlpha(1f - ambientState.getHideAmount());
            }
            viewState.hideSensitive = false;
            viewState.setXTranslation(getTranslationX());
            final boolean motoCompact = mHostLayout.isMotoCompactDesignActive();
            viewState.hasItemsInStableShelf = lastViewState.inShelf || motoCompact;
            viewState.firstViewInShelf = algorithmState.firstViewInShelf;
            if (mNotGoneIndex != -1) {
                viewState.notGoneIndex = Math.min(viewState.notGoneIndex, mNotGoneIndex);
            }

            viewState.hidden = !mAmbientState.isShadeExpanded()
                    || mAmbientState.isPulsing()
                    || (!motoCompact && algorithmState.firstViewInShelf == null);

            final int indexOfFirstViewInShelf = algorithmState.visibleChildren.indexOf(
                    algorithmState.firstViewInShelf);

            if (mAmbientState.isExpansionChanging()
                    && algorithmState.firstViewInShelf != null
                    && indexOfFirstViewInShelf > 0) {

                // Show shelf if section before it is showing.
                final ExpandableView viewBeforeShelf = algorithmState.visibleChildren.get(
                        indexOfFirstViewInShelf - 1);
                if (viewBeforeShelf.getViewState().hidden) {
                    viewState.hidden = true;
                }
            }
        } else {
            viewState.hidden = true;
            viewState.location = ExpandableViewState.LOCATION_GONE;
            viewState.hasItemsInStableShelf = false;
        }

        final float stackBottom = (SceneContainerFlag.isEnabled()
                ? ambientState.getStackTop() + ambientState.getInterpolatedStackHeight()
                : ambientState.getStackY() + ambientState.getInterpolatedStackHeight())
                - mHostLayout.getMotoCompactPreviewTopOffset();

        if (viewState.hidden) {
            // if the shelf is hidden, position it at the end of the stack (plus the clip
            // padding), such that when it appears animated, it will smoothly move in from the
            // bottom, without jump cutting any notifications
            viewState.setYTranslation(stackBottom + mPaddingBetweenElements);
        } else {
            viewState.setYTranslation(stackBottom - viewState.height);
        }
        updateIfNeeded();
    }

    /**
     * Set the actual width of the shelf, this will only differ from width for short shelves.
     */
    @VisibleForTesting
    public void setActualWidth(float actualWidth) {
        if (mShelfIcons != null) {
            mShelfIcons.setAlignToEnd(isAlignedToEnd());
            mShelfIcons.setActualLayoutWidth((int) actualWidth);
        }
        if (isShelfCentered() && NotificationMinimalism.isEnabled()) {
            setCenteredBackground(actualWidth);
        } else {
            setBackgroundWidth((int) actualWidth);
            if (mBackgroundNormal != null) {
                mBackgroundNormal.setTranslationX(0f);
            }
        }
        mActualWidth = actualWidth;
    }

    private void setCenteredBackground(float actualWidth) {
        final int pillWidth = (int) actualWidth;
        setBackgroundWidth(pillWidth);

        if (mBackgroundNormal != null) {
            final float screenWidth = getWidth();
            final float leftOffset = (screenWidth - pillWidth) / 2f;
            mBackgroundNormal.setTranslationX(leftOffset);
        }
    }

    @Override
    public void setBackgroundWidth(int width) {
        super.setBackgroundWidth(width);
        if (!NotificationMinimalism.isEnabled()) {
            return;
        }
        if (mBackgroundNormal != null) {
            mBackgroundNormal.setAlignToEnd(isAlignedToEnd());
            mBackgroundNormal.setAlignToCenter(isShelfCentered());
        }
    }

    @Override
    public void getBoundsOnScreen(Rect outRect, boolean clipToParent) {
        super.getBoundsOnScreen(outRect, clipToParent);
        final int actualWidth = getActualWidth();
        if (NotificationMinimalism.isEnabled() && isShelfCentered()) {
            final int fullWidth = outRect.width();
            final int left = outRect.left + (fullWidth - actualWidth) / 2;
            outRect.left = left;
            outRect.right = left + actualWidth;
        } else {
            final boolean alignedToRight = NotificationMinimalism.isEnabled()
                    ? isAlignedToRight()
                    : isLayoutRtl();
            if (alignedToRight) {
                outRect.left = outRect.right - actualWidth;
            } else {
                outRect.right = outRect.left + actualWidth;
            }
        }
    }

    /**
     * @return Actual width of shelf, accounting for possible ongoing width animation
     */
    public int getActualWidth() {
        return mActualWidth > -1 ? (int) mActualWidth : getWidth();
    }

    /**
     * @param localX Click x from left of screen
     * @param slop   Margin of error within which we count x for valid click
     * @param left   Left of shelf, from left of screen
     * @param right  Right of shelf, from left of screen
     * @return Whether click x was in view
     */
    @VisibleForTesting
    public boolean isXInView(float localX, float slop, float left, float right) {
        return (left - slop) <= localX && localX < (right + slop);
    }

    /**
     * @param localY Click y from top of shelf
     * @param slop   Margin of error within which we count y for valid click
     * @param top    Top of shelf
     * @param bottom Height of shelf
     * @return Whether click y was in view
     */
    @VisibleForTesting
    public boolean isYInView(float localY, float slop, float top, float bottom) {
        return (top - slop) <= localY && localY < (bottom + slop);
    }

    /**
     * @param localX Click x
     * @param localY Click y
     * @param slop   Margin of error for valid click
     * @return Whether this click was on the visible (non-clipped) part of the shelf
     */
    @Override
    public boolean pointInView(float localX, float localY, float slop) {
        final float left, right;

        if (NotificationMinimalism.isEnabled()) {
            if (isShelfCentered()) {
                final float screenWidth = getWidth();
                final float actualWidth = getActualWidth();
                left = (screenWidth - actualWidth) / 2f;
                right = left + actualWidth;
            } else {
                left = getShelfLeftBound();
                right = getShelfRightBound();
            }
        } else {
            final float containerWidth = getWidth();
            final float shelfWidth = getActualWidth();
            left = isLayoutRtl() ? containerWidth - shelfWidth : 0;
            right = isLayoutRtl() ? containerWidth : shelfWidth;
        }

        final float top = Math.max(mClipTopAmount, mTopOverlap);
        final float bottom = getActualHeight();

        return isXInView(localX, slop, left, right)
                && isYInView(localY, slop, top, bottom);
    }

    /**
     * @return The left boundary of the shelf.
     */
    @VisibleForTesting
    public float getShelfLeftBound() {
        if (isAlignedToRight()) {
            return getWidth() - getActualWidth();
        } else {
            return 0;
        }
    }

    /**
     * @return The right boundary of the shelf.
     */
    @VisibleForTesting
    public float getShelfRightBound() {
        if (isAlignedToRight()) {
            return getWidth();
        } else {
            return getActualWidth();
        }
    }

    @VisibleForTesting
    public boolean isAlignedToRight() {
        return isAlignedToEnd() ^ isLayoutRtl();
    }

    /**
     * When notification minimalism is on, on split shade, we want the notification shelf to align
     * to the layout end (right for LTR; left for RTL).
     * @return whether to align with the minimalism split shade style
     */
    @VisibleForTesting
    public boolean isAlignedToEnd() {
        if (!NotificationMinimalism.isEnabled()) {
            return false;
        } else if (SceneContainerFlag.isEnabled()) {
            return mAlignedToEnd;
        } else {
            return mAmbientState.getUseSplitShade();
        }
    }

    /** @see #isAlignedToEnd() */
    public void setAlignedToEnd(boolean alignedToEnd) {
        if (SceneContainerFlag.isUnexpectedlyInLegacyMode()) {
            return;
        }
        if (mAlignedToEnd != alignedToEnd) {
            mAlignedToEnd = alignedToEnd;
            requestLayout();
        }
    }

    @Override
    public void updateBackgroundColors() {
        super.updateBackgroundColors();
        ColorUpdateLogger colorUpdateLogger = ColorUpdateLogger.getInstance();

        if (colorUpdateLogger != null) {
            colorUpdateLogger.logEvent("Shelf.updateBackgroundColors()",
                    "normalBgColor=" + hexColorString(getNormalBgColor())
                            + " background=" + mBackgroundNormal.toDumpString());
        }
    }

    /**
     * Update the shelf appearance based on the other notifications around it. This transforms
     * the icons from the notification area into the shelf.
     */
    public void updateAppearance() {
        // If the shelf should not be shown, then there is no need to update anything.
        if (!mShowNotificationShelf) {
            return;
        }
        updateMotoCompactDesign();
        mShelfIcons.resetViewStates();
        float shelfStart = getTranslationY();
        float numViewsInShelf = 0.0f;
        View lastChild = mAmbientState.getLastVisibleBackgroundChild();
        mNotGoneIndex = -1;
        //  find the first view that doesn't overlap with the shelf
        int notGoneIndex = 0;
        int colorOfViewBeforeLast = NO_COLOR;
        int colorTwoBefore = NO_COLOR;
        int previousColor = NO_COLOR;
        float transitionAmount = 0.0f;
        float currentScrollVelocity = mAmbientState.getCurrentScrollVelocity();
        boolean scrollingFast = currentScrollVelocity > mScrollFastThreshold
                || (mAmbientState.isExpansionChanging()
                && Math.abs(mAmbientState.getExpandingVelocity()) > mScrollFastThreshold);
        boolean expandingAnimated = mAmbientState.isExpansionChanging()
                && !mAmbientState.isPanelTracking();
        int baseZHeight = mAmbientState.getBaseZHeight();
        int clipTopAmount = 0;

        boolean needsToResetOverrideTint = true;

        for (int i = 0; i < getHostLayoutChildCount(); i++) {
            ExpandableView child = getHostLayoutChildAt(i);
            if (!child.needsClippingToShelf() || child.getVisibility() == GONE) {
                continue;
            }
            float notificationClipEnd;
            boolean aboveShelf = ViewState.getFinalTranslationZ(child) > baseZHeight
                    || child.isPinned();
            boolean isLastChild = child == lastChild;
            final float viewStart = child.getTranslationY();
            final float shelfClipStart = getTranslationY() - mPaddingBetweenElements;
            final float inShelfAmount = getAmountInShelf(i, child, scrollingFast,
                    expandingAnimated, isLastChild, shelfClipStart);

            // TODO(b/172289889) scale mPaddingBetweenElements with expansion amount
            if (aboveShelf) {
                notificationClipEnd = shelfStart + getIntrinsicHeight();
            } else {
                notificationClipEnd = shelfStart - mPaddingBetweenElements;
            }
            int clipTop = updateNotificationClipHeight(child, notificationClipEnd, notGoneIndex);
            clipTopAmount = Math.max(clipTop, clipTopAmount);

            // If the current row is an ExpandableNotificationRow, update its color, roundedness,
            // and icon state.
            if (child instanceof ExpandableNotificationRow expandableRow) {
                numViewsInShelf += inShelfAmount;
                int ownColorUntinted = expandableRow.getBackgroundColorWithoutTint();
                if (viewStart >= shelfStart && mNotGoneIndex == -1) {
                    mNotGoneIndex = notGoneIndex;
                    setTintColor(previousColor);
                    setOverrideTintColor(colorTwoBefore, transitionAmount);
                    needsToResetOverrideTint = false;

                } else if (mNotGoneIndex == -1) {
                    colorTwoBefore = previousColor;
                    transitionAmount = inShelfAmount;
                }
                // We don't want to modify the color if the notification is hun'd
                if (isLastChild && canModifyColorOfNotifications()) {
                    if (colorOfViewBeforeLast == NO_COLOR) {
                        colorOfViewBeforeLast = ownColorUntinted;
                    }
                    expandableRow.setOverrideTintColor(colorOfViewBeforeLast, inShelfAmount);
                } else {
                    colorOfViewBeforeLast = ownColorUntinted;
                    expandableRow.setOverrideTintColor(NO_COLOR, 0 /* overrideAmount */);
                }
                if (notGoneIndex != 0 || !aboveShelf) {
                    expandableRow.setAboveShelf(false);
                }

                previousColor = ownColorUntinted;
                notGoneIndex++;
            }

            if (child instanceof ActivatableNotificationView anv) {
                updateCornerRoundnessOnScroll(anv, viewStart, shelfStart);
            }
        }

        if (mIsBlurSupported && needsToResetOverrideTint) {
            setTintColor(NO_COLOR);
            setOverrideTintColor(NO_COLOR, 0 /* overrideAmount */);
        }

        clipTransientViews();

        if (mMotoCompactDesign) {
            numViewsInShelf = updateMotoCompactIcons();
        }

        setClipTopAmount(clipTopAmount);

        boolean isHidden = getViewState().hidden
                || clipTopAmount >= getIntrinsicHeight()
                || !mShowNotificationShelf
                || numViewsInShelf < 1f;

        final float fractionToShade = Interpolators.STANDARD.getInterpolation(
                SceneContainerFlag.isEnabled() ? mAmbientState.getLStoShadeProgress()
                        : mAmbientState.getFractionToShade());
        final boolean isOnLockscreen = SceneContainerFlag.isEnabled()
                ? mAmbientState.isCurrentSceneLockscreen() : mAmbientState.isOnKeyguard();

        if (isOnLockscreen) {
            // Reserve the final slot for the overflow dot when more notifications are present.
            final int maxSlots = mMotoCompactDesign
                    ? MOTO_COMPACT_MAX_ICONS : mMaxIconsOnLockscreen + 1;
            float numViews = MathUtils.min(numViewsInShelf, maxSlots);
            float shortestWidth = mShelfIcons.calculateWidthFor(numViews);
            if (mMotoCompactDesign) {
                shortestWidth = Math.min(shortestWidth, getWidth());
            }
            float actualWidth = MathUtils.lerp(shortestWidth, getWidth(), fractionToShade);
            setActualWidth(actualWidth);
        } else {
            setActualWidth(getWidth());
        }

        // TODO(b/172289889) transition last icon in shelf to notification icon and vice versa.
        setVisibility(isHidden ? View.INVISIBLE : View.VISIBLE);
        mShelfIcons.calculateIconXTranslations();
        mShelfIcons.applyIconStates();
        if (mMotoCompactDesign) {
            for (int i = 0; i < mShelfIcons.getChildCount(); i++) {
                if (mShelfIcons.getChildAt(i) instanceof StatusBarIconView icon) {
                    final boolean visible = icon.getVisibleState() != StatusBarIconView.STATE_HIDDEN;
                    icon.setClickable(visible && mInteractive);
                    icon.setFocusable(visible && mInteractive);
                    if (icon.isSelected()) {
                        icon.setStaticDrawableColor(mContext.getColor(
                                com.android.internal.R.color.materialColorOnPrimary));
                    }
                }
            }
        }
        for (int i = 0; i < getHostLayoutChildCount(); i++) {
            View child = getHostLayoutChildAt(i);
            if (!(child instanceof ExpandableNotificationRow row)
                    || child.getVisibility() == GONE) {
                continue;
            }
            updateContinuousClipping(row);
        }
        boolean hideBackground = isHidden;
        setHideBackground(hideBackground);
        if (mNotGoneIndex == -1) {
            mNotGoneIndex = notGoneIndex;
        }
        updateIfNeeded();
    }

    private ExpandableView getHostLayoutChildAt(int index) {
        return (ExpandableView) mHostLayout.getChildAt(index);
    }

    private int getHostLayoutChildCount() {
        return mHostLayout.getChildCount();
    }

    private boolean canModifyColorOfNotifications() {
        return mCanModifyColorOfNotifications && mAmbientState.isShadeExpanded();
    }

    private void updateCornerRoundnessOnScroll(
            ActivatableNotificationView anv,
            float viewStart,
            float shelfStart) {

        final boolean isUnlockedHeadsUp = !mAmbientState.isOnKeyguard()
                && !mAmbientState.isShadeExpanded()
                && anv instanceof ExpandableNotificationRow
                && anv.isHeadsUp();

        final boolean isHunGoingToShade = mAmbientState.isShadeExpanded()
                && anv == mAmbientState.getTrackedHeadsUpRow();

        final boolean shouldUpdateCornerRoundness = viewStart < shelfStart
                && !isViewAffectedBySwipe(anv)
                && !isUnlockedHeadsUp
                && !isHunGoingToShade
                && !anv.isAboveShelf()
                && !mAmbientState.isPulsing()
                && !mAmbientState.isDozing();

        if (!shouldUpdateCornerRoundness) {
            return;
        }

        final float viewEnd = viewStart + anv.getActualHeight();
        final float cornerAnimationDistance = mCornerAnimationDistance
                * mAmbientState.getExpansionFraction();
        final float cornerAnimationTop = shelfStart - cornerAnimationDistance;

        final float topValue;
        if (viewStart >= cornerAnimationTop) {
            // Round top corners within animation bounds
            topValue = MathUtils.saturate(
                    (viewStart - cornerAnimationTop) / cornerAnimationDistance);
        } else {
            // Fast scroll skips frames and leaves corners with unfinished rounding.
            // Reset top and bottom corners outside of animation bounds.
            topValue = 0f;
        }
        anv.requestTopRoundness(topValue, SHELF_SCROLL, /* animate = */ false);

        final float bottomValue;
        if (viewEnd >= cornerAnimationTop) {
            // Round bottom corners within animation bounds
            bottomValue = MathUtils.saturate(
                    (viewEnd - cornerAnimationTop) / cornerAnimationDistance);
        } else {
            // Fast scroll skips frames and leaves corners with unfinished rounding.
            // Reset top and bottom corners outside of animation bounds.
            bottomValue = 0f;
        }
        anv.requestBottomRoundness(bottomValue, SHELF_SCROLL, /* animate = */ false);
    }

    private boolean isViewAffectedBySwipe(ExpandableView expandableView) {
        return mRoundnessManager.isViewAffectedBySwipe(expandableView);
    }

    /**
     * Clips transient views to the top of the shelf - Transient views are only used for
     * disappearing views/animations and need to be clipped correctly by the shelf to ensure they
     * don't show underneath the notification stack when something is animating and the user
     * swipes quickly.
     */
    private void clipTransientViews() {
        for (int i = 0; i < getHostLayoutTransientViewCount(); i++) {
            View transientView = getHostLayoutTransientView(i);
            if (transientView instanceof ExpandableView transientExpandableView) {
                updateNotificationClipHeight(transientExpandableView, getTranslationY(), -1);
            }
        }
    }

    private View getHostLayoutTransientView(int index) {
        return mHostLayout.getTransientView(index);
    }

    private int getHostLayoutTransientViewCount() {
        return mHostLayout.getTransientViewCount();
    }

    private void updateIconClipAmount(ExpandableNotificationRow row) {
        float maxTop = row.getTranslationY();
        int clipTopAmount = Math.max(getClipTopAmount(), mTopOverlap);
        if (clipTopAmount != 0) {
            // if the shelf is clipped, lets make sure we also clip the icon
            maxTop = Math.max(maxTop, getTranslationY() + clipTopAmount);
        }
        StatusBarIconView icon = NotificationBundleUi.isEnabled()
                ? row.getEntryAdapter().getIcons().getShelfIcon()
                : row.getEntryLegacy().getIcons().getShelfIcon();
        float shelfIconPosition = getTranslationY() + icon.getTop() + icon.getTranslationY();
        if (shelfIconPosition < maxTop && !mAmbientState.isFullyHidden()) {
            int top = (int) (maxTop - shelfIconPosition);
            Rect clipRect = new Rect(0, top, icon.getWidth(), Math.max(top, icon.getHeight()));
            icon.setClipBounds(clipRect);
        } else {
            icon.setClipBounds(null);
        }
    }

    private void updateContinuousClipping(final ExpandableNotificationRow row) {
        StatusBarIconView icon = NotificationBundleUi.isEnabled()
                ? row.getEntryAdapter().getIcons().getShelfIcon()
                : row.getEntryLegacy().getIcons().getShelfIcon();
        if (icon == null) {
            // TODO(b/399736937) remove this when adding bundle icon implementation
            return;
        }
        boolean needsContinuousClipping = ViewState.isAnimatingY(icon) && !mAmbientState.isDozing();
        boolean isContinuousClipping = icon.getTag(TAG_CONTINUOUS_CLIPPING) != null;
        if (needsContinuousClipping && !isContinuousClipping) {
            final ViewTreeObserver observer = icon.getViewTreeObserver();
            ViewTreeObserver.OnPreDrawListener predrawListener =
                    new ViewTreeObserver.OnPreDrawListener() {
                        @Override
                        public boolean onPreDraw() {
                            boolean animatingY = ViewState.isAnimatingY(icon);
                            if (!animatingY) {
                                if (observer.isAlive()) {
                                    observer.removeOnPreDrawListener(this);
                                }
                                icon.setTag(TAG_CONTINUOUS_CLIPPING, null);
                                return true;
                            }
                            updateIconClipAmount(row);
                            return true;
                        }
                    };
            observer.addOnPreDrawListener(predrawListener);
            icon.addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    if (v == icon) {
                        if (observer.isAlive()) {
                            observer.removeOnPreDrawListener(predrawListener);
                        }
                        icon.setTag(TAG_CONTINUOUS_CLIPPING, null);
                    }
                }
            });
            icon.setTag(TAG_CONTINUOUS_CLIPPING, predrawListener);
        }
    }

    /**
     * Update the clipping of this view.
     *
     * @return the amount that our own top should be clipped
     */
    private int updateNotificationClipHeight(ExpandableView view,
                                             float notificationClipEnd, int childIndex) {
        float viewEnd = view.getTranslationY() + view.getActualHeight();
        boolean isPinned = (view.isPinned() || view.isHeadsUpAnimatingAway())
                && !mAmbientState.isDozingAndNotPulsing(view);
        boolean shouldClipOwnTop;
        if (mAmbientState.isPulseExpanding()) {
            shouldClipOwnTop = childIndex == 0;
        } else {
            shouldClipOwnTop = view.showingPulsing();
        }
        if (!isPinned) {
            if (viewEnd > notificationClipEnd && !shouldClipOwnTop) {
                int clipBottomAmount =
                        mEnableNotificationClipping ? (int) (viewEnd - notificationClipEnd) : 0;
                view.setClipBottomAmount(clipBottomAmount);
            } else {
                view.setClipBottomAmount(0);
            }
        }
        if (shouldClipOwnTop) {
            return (int) (viewEnd - getTranslationY());
        } else {
            return 0;
        }
    }

    @Override
    public void setFakeShadowIntensity(float shadowIntensity, float outlineAlpha, int shadowYEnd,
                                       int outlineTranslation) {
        if (!mHasItemsInStableShelf) {
            shadowIntensity = 0.0f;
        }
        super.setFakeShadowIntensity(shadowIntensity, outlineAlpha, shadowYEnd, outlineTranslation);
    }

    /**
     * @param i                 Index of the view in the host layout.
     * @param view              The current ExpandableView.
     * @param scrollingFast     Whether we are scrolling fast.
     * @param expandingAnimated Whether we are expanding a notification.
     * @param isLastChild       Whether this is the last view.
     * @param shelfClipStart    The point at which notifications start getting clipped by the shelf.
     * @return The amount how much this notification is in the shelf.
     * 0f is not in shelf. 1f is completely in shelf.
     */
    @VisibleForTesting
    public float getAmountInShelf(
            int i,
            ExpandableView view,
            boolean scrollingFast,
            boolean expandingAnimated,
            boolean isLastChild,
            float shelfClipStart
    ) {

        // Let's calculate how much the view is in the shelf
        float viewStart = view.getTranslationY();
        int fullHeight = Math.max(view.getActualHeight(), 0) + mPaddingBetweenElements;
        float iconTransformStart = calculateIconTransformationStart(view);

        // Let's make sure the transform distance is
        // at most to the icon (relevant for conversations)
        float transformDistance = Math.min(
                viewStart + fullHeight - iconTransformStart,
                getIntrinsicHeight());

        if (isLastChild) {
            fullHeight = Math.min(fullHeight, view.getMinHeight() - getIntrinsicHeight());
            transformDistance = Math.min(
                    transformDistance,
                    view.getMinHeight() - getIntrinsicHeight());
        }

        float viewEnd = viewStart + fullHeight;
        float fullTransitionAmount = 0.0f;
        float iconTransitionAmount = 0.0f;

        // Don't animate shelf icons during shade expansion.
        if (mAmbientState.isExpansionChanging() && !mAmbientState.isOnKeyguard()) {
            // TODO(b/172289889) handle icon placement for notification that is clipped by the shelf
            if (mIndexOfFirstViewInShelf != -1 && i >= mIndexOfFirstViewInShelf) {
                fullTransitionAmount = 1f;
                iconTransitionAmount = 1f;
            }

        } else if (viewEnd >= shelfClipStart
                && (mAmbientState.isShadeExpanded()
                || (!view.isPinned() && !view.isHeadsUpAnimatingAway()))) {

            if (viewStart < shelfClipStart && Math.abs(viewStart - shelfClipStart) > 0.001f) {
                // Partially clipped by shelf.
                float fullAmount = (shelfClipStart - viewStart) / fullHeight;
                fullAmount = Math.min(1.0f, fullAmount);
                fullTransitionAmount = 1.0f - fullAmount;
                if (isLastChild) {
                    // Reduce icon transform distance to completely fade in shelf icon
                    // by the time the notification icon fades out, and vice versa
                    iconTransitionAmount = (shelfClipStart - viewStart)
                            / (iconTransformStart - viewStart);
                } else {
                    iconTransitionAmount = (shelfClipStart - iconTransformStart)
                            / transformDistance;
                }
                iconTransitionAmount = MathUtils.constrain(iconTransitionAmount, 0.0f, 1.0f);
                iconTransitionAmount = 1.0f - iconTransitionAmount;
            } else {
                // Fully in shelf.
                fullTransitionAmount = 1.0f;
                iconTransitionAmount = 1.0f;
            }
        }
        updateIconPositioning(view, iconTransitionAmount,
                scrollingFast, expandingAnimated, isLastChild);
        return fullTransitionAmount;
    }

    /**
     * @return the location where the transformation into the shelf should start.
     */
    private float calculateIconTransformationStart(ExpandableView view) {
        View target = view.getShelfTransformationTarget();
        if (target == null) {
            return view.getTranslationY();
        }
        float start = view.getTranslationY() + view.getRelativeTopPadding(target);

        // Let's not start the transformation right at the icon but by the padding before it.
        start -= view.getShelfIcon().getTop();
        return start;
    }

    private void updateIconPositioning(
            ExpandableView view,
            float iconTransitionAmount,
            boolean scrollingFast,
            boolean expandingAnimated,
            boolean isLastChild
    ) {
        StatusBarIconView icon = view.getShelfIcon();
        NotificationIconContainer.IconState iconState = getIconState(icon);
        if (iconState == null) {
            return;
        }
        boolean clampInShelf = iconTransitionAmount > 0.5f || isTargetClipped(view);
        float clampedAmount = clampInShelf ? 1.0f : 0.0f;
        if (iconTransitionAmount == clampedAmount) {
            iconState.noAnimations = (scrollingFast || expandingAnimated) && !isLastChild;
        }
        if (!isLastChild
                && (scrollingFast || (expandingAnimated && !ViewState.isAnimatingY(icon)))) {
            iconState.cancelAnimations(icon);
            iconState.noAnimations = true;
        }
        float transitionAmount;
        if (mAmbientState.isHiddenAtAll() && !view.isInShelf()) {
            transitionAmount = mAmbientState.isFullyHidden() ? 1 : 0;
        } else {
            transitionAmount = iconTransitionAmount;
            iconState.needsCannedAnimation = iconState.clampedAppearAmount != clampedAmount;
        }
        iconState.clampedAppearAmount = clampedAmount;
        setIconTransformationAmount(view, transitionAmount);
    }

    private boolean isTargetClipped(ExpandableView view) {
        View target = view.getShelfTransformationTarget();
        if (target == null) {
            return false;
        }
        // We should never clip the target, let's instead put it into the shelf!
        float endOfTarget = view.getTranslationY()
                + view.getContentTranslation()
                + view.getRelativeTopPadding(target)
                + target.getHeight();
        return endOfTarget >= getTranslationY() - mPaddingBetweenElements;
    }

    private void setIconTransformationAmount(ExpandableView view, float transitionAmount) {
        if (!(view instanceof ExpandableNotificationRow row)) {
            return;
        }
        StatusBarIconView icon = row.getShelfIcon();
        NotificationIconContainer.IconState iconState = getIconState(icon);
        if (iconState == null) {
            return;
        }
        iconState.setAlpha(ICON_ALPHA_INTERPOLATOR.getInterpolation(transitionAmount));
        boolean isAppearing = row.isDrawingAppearAnimation() && !row.isInShelf();
        iconState.hidden = isAppearing
                || (!physicalNotificationMovement() && view instanceof ExpandableNotificationRow
                && ((ExpandableNotificationRow) view).isMinimized()
                && mShelfIcons.areIconsOverflowing())
                || (transitionAmount == 0.0f && !iconState.isAnimating(icon))
                || row.isAboveShelf()
                || row.showingPulsing()
                || row.getTranslationZ() > mAmbientState.getBaseZHeight();

        iconState.iconAppearAmount = iconState.hidden ? 0f : transitionAmount;

        // Fade in icons at shelf start
        // This is important for conversation icons, which are badged and need x reset
        iconState.setXTranslation(mShelfIcons.getLeftBound());

        final boolean stayingInShelf = row.isInShelf() && !row.isTransformingIntoShelf();
        if (stayingInShelf) {
            iconState.iconAppearAmount = 1.0f;
            iconState.setAlpha(1.0f);
            iconState.hidden = false;
        }
        int backgroundColor = getBackgroundColorWithoutTint();
        int shelfColor = icon.getContrastedStaticDrawableColor(backgroundColor);
        if (row.isShowingIcon() && shelfColor != StatusBarIconView.NO_COLOR) {
            int iconColor = row.getOriginalIconColor();
            shelfColor = NotificationUtils.interpolateColors(iconColor, shelfColor,
                    iconState.iconAppearAmount);
        }
        iconState.iconColor = shelfColor;
    }

    private NotificationIconContainer.IconState getIconState(StatusBarIconView icon) {
        if (mShelfIcons == null) {
            return null;
        }
        return mShelfIcons.getIconState(icon);
    }

    @Override
    public boolean hasNoContentHeight() {
        return true;
    }

    private void setHideBackground(boolean hideBackground) {
        if (mHideBackground != hideBackground) {
            mHideBackground = hideBackground;
            updateBackgroundEffects();
            updateOutline();
        }
    }

    @Override
    protected boolean shouldUseAxBlurBackground() {
        return super.shouldUseAxBlurBackground() && !mHideBackground;
    }

    @Override
    protected boolean needsOutline() {
        return !mHideBackground && !mMotoCompactDesign && super.needsOutline();
    }


    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);

        // we always want to clip to our sides, such that nothing can draw outside of these bounds
        int height = getResources().getDisplayMetrics().heightPixels;
        mClipRect.set(0, -height, getWidth(), height);
        if (mShelfIcons != null) {
            mShelfIcons.setClipBounds(mClipRect);
        }
    }

    /**
     * @return the index of the notification at which the shelf visually resides
     */
    public int getNotGoneIndex() {
        return mNotGoneIndex;
    }

    private void setHasItemsInStableShelf(boolean hasItemsInStableShelf) {
        if (mHasItemsInStableShelf != hasItemsInStableShelf) {
            mHasItemsInStableShelf = hasItemsInStableShelf;
            updateInteractiveness();
        }
    }

    public boolean hasItemsInStableShelf() {
        return mHasItemsInStableShelf;
    }

    private void updateInteractiveness() {
        mInteractive = mCanInteract && mHasItemsInStableShelf;
        setClickable(mInteractive);
        setFocusable(mInteractive);
        setImportantForAccessibility(mInteractive ? View.IMPORTANT_FOR_ACCESSIBILITY_YES
                : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (mMotoCompactDesign) {
            for (int i = 0; i < mShelfIcons.getChildCount(); i++) {
                if (mShelfIcons.getChildAt(i) instanceof StatusBarIconView icon) {
                    boolean visible = icon.getVisibleState() != StatusBarIconView.STATE_HIDDEN;
                    icon.setClickable(visible && mInteractive);
                    icon.setFocusable(visible && mInteractive);
                }
            }
        }
    }

    @Override
    protected boolean isInteractive() {
        return mInteractive;
    }

    public void setAnimationsEnabled(boolean enabled) {
        mAnimationsEnabled = enabled;
        if (!enabled) {
            // we need to wait with enabling the animations until the first frame has passed
            mShelfIcons.setAnimationsEnabled(false);
        }
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;  // Shelf only uses alpha for transitions where the difference can't be seen.
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (mInteractive) {
            // Add two accessibility actions that both performs expanding the notification shade
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND);

            AccessibilityAction seeAll = new AccessibilityAction(
                    AccessibilityNodeInfo.ACTION_CLICK,
                    getContext().getString(R.string.accessibility_overflow_action)
            );
            info.addAction(seeAll);
        }
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle args) {
        // override ACTION_EXPAND with ACTION_CLICK
        if (action == AccessibilityNodeInfo.ACTION_EXPAND) {
            return super.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, args);
        } else {
            return super.performAccessibilityAction(action, args);
        }
    }

    @Override
    public boolean needsClippingToShelf() {
        return false;
    }

    public void setCanModifyColorOfNotifications(boolean canModifyColorOfNotifications) {
        mCanModifyColorOfNotifications = canModifyColorOfNotifications;
    }

    public void setCanInteract(boolean canInteract) {
        mCanInteract = canInteract;
        updateInteractiveness();
    }

    public void setIndexOfFirstViewInShelf(ExpandableView firstViewInShelf) {
        mIndexOfFirstViewInShelf = getIndexOfViewInHostLayout(firstViewInShelf);
    }

    private int getIndexOfViewInHostLayout(ExpandableView child) {
        return mHostLayout.indexOfChild(child);
    }

    public void requestRoundnessResetFor(ExpandableView child) {
        child.requestRoundnessReset(SHELF_SCROLL);
    }

    @Override
    public void dump(PrintWriter pwOriginal, String[] args) {
        IndentingPrintWriter pw = DumpUtilsKt.asIndenting(pwOriginal);
        super.dump(pw, args);
        if (DUMP_VERBOSE) {
            DumpUtilsKt.withIncreasedIndent(pw, () -> {
                pw.println("mActualWidth: " + mActualWidth);
                pw.println("mStatusBarHeight: " + mStatusBarHeight);
                pw.println("isOnKeyguard: " + isOnKeyguard());
            });
        }
    }

    public class ShelfState extends ExpandableViewState {
        private boolean hasItemsInStableShelf;
        private ExpandableView firstViewInShelf;

        @Override
        public void applyToView(View view) {
            if (!mShowNotificationShelf) {
                return;
            }
            super.applyToView(view);
            setIndexOfFirstViewInShelf(firstViewInShelf);
            updateAppearance();
            setHasItemsInStableShelf(hasItemsInStableShelf);
            mShelfIcons.setAnimationsEnabled(mAnimationsEnabled);
        }

        @Override
        public void animateTo(View view, AnimationProperties properties) {
            if (!mShowNotificationShelf) {
                return;
            }
            super.animateTo(view, properties);
            setIndexOfFirstViewInShelf(firstViewInShelf);
            updateAppearance();
            setHasItemsInStableShelf(hasItemsInStableShelf);
            mShelfIcons.setAnimationsEnabled(mAnimationsEnabled);
        }
    }

    @Override
    protected boolean usesTransparentBackground() {
        return super.usesTransparentBackground()
                && mAmbientState != null
                && !mAmbientState.isOnKeyguard();
    }
}
