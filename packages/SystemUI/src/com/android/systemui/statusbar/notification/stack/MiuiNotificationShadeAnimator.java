/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.stack;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.util.ArrayMap;
import android.view.View;

import com.android.internal.dynamicanimation.animation.FloatValueHolder;
import com.android.internal.dynamicanimation.animation.SpringAnimation;
import com.android.internal.dynamicanimation.animation.SpringForce;
import com.android.systemui.qs.MiuiQsMotion;
import com.android.systemui.statusbar.NotificationShelf;
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow;
import com.android.systemui.statusbar.notification.row.ExpandableView;

final class MiuiNotificationShadeAnimator {
    private final NotificationStackScrollLayout mHost;
    private final ArrayMap<View, ItemMotion> mItems = new ArrayMap<>();
    private final MiuiQsMotion.Appearance mAppearance = new MiuiQsMotion.Appearance();
    private final RectF mViewport = new RectF();
    private final RectF mChildBounds = new RectF();
    private float mExpansion;
    private float mOriginX;
    private float mOriginY;
    private boolean mEnabled;
    private boolean mReveal;
    private boolean mShowing;
    private boolean mSwiping;
    private boolean mLaunching;
    private boolean mFinishedForInteraction;
    private boolean mFromLeft;
    private boolean mRunning;
    private boolean mInvalidatePending;

    MiuiNotificationShadeAnimator(NotificationStackScrollLayout host) {
        mHost = host;
    }

    private void invalidateHost() {
        if (mHost.getVisibility() != View.VISIBLE) return;
        if (!mInvalidatePending) {
            mInvalidatePending = true;
            mHost.invalidate();
        }
    }

    void setExpansion(float expansion, boolean enabled, boolean fromLeft, boolean reveal) {
        float clamped = MiuiQsMotion.clamp(expansion);
        if (!enabled && !mEnabled) {
            mExpansion = clamped;
            return;
        }
        if (enabled && mReveal != reveal) {
            cancel();
            mReveal = reveal;
        }
        if (mExpansion == clamped && mEnabled == enabled && mFromLeft == fromLeft
                && !mRunning && mExpansion <= 0f) {
            return;
        }
        mExpansion = clamped;
        mEnabled = enabled;
        updateAppearance(fromLeft);
    }

    void setSwiping(boolean swiping) {
        if (mSwiping == swiping) return;
        mSwiping = swiping;
        updateAppearance(mFromLeft);
    }

    void setLaunching(boolean launching) {
        if (mLaunching == launching) return;
        mLaunching = launching;
        if (launching) cancel();
    }

    void refreshVisibility() {
        updateAppearance(mFromLeft);
    }

    boolean finishForInteraction() {
        if (!mShowing || !mRunning) return false;
        mFinishedForInteraction = true;
        for (int i = 0; i < mItems.size(); i++) {
            View child = mItems.keyAt(i);
            ItemMotion item = mItems.valueAt(i);
            item.snap(1f);
            item.target = 1f;
            item.applyAlpha(child, 1f);
        }
        mRunning = false;
        invalidateHost();
        return true;
    }

    private void resetAllAlpha() {
        for (int i = 0; i < mItems.size(); i++) {
            mItems.valueAt(i).applyAlpha(mItems.keyAt(i), 1f);
        }
    }

    private void updateAppearance(boolean fromLeft) {
        boolean visible = mHost.getVisibility() == View.VISIBLE;
        boolean prevShowing = mShowing;
        boolean prevRunning = mRunning;
        boolean showing = mAppearance.update(mExpansion,
                mEnabled && visible, mSwiping, mReveal);
        if (!showing || mSwiping) mFinishedForInteraction = false;
        if (mExpansion <= 0f || (showing && !mShowing)) mFromLeft = fromLeft;
        mShowing = showing;
        boolean inactive = !mEnabled || mExpansion <= 0f || mSwiping || !visible;
        boolean updatedAny = false;
        for (int i = 0; i < mItems.size(); i++) {
            View child = mItems.keyAt(i);
            ItemMotion item = mItems.valueAt(i);
            if (inactive || !showing) {
                if (item.update(visible && item.active, false, 0f, 0f)) {
                    updatedAny = true;
                }
            }
            if (inactive || mFinishedForInteraction) {
                item.applyAlpha(child, 1f);
            }
        }
        if (inactive || mFinishedForInteraction) {
            mRunning = false;
        }
        if (prevShowing != mShowing || prevRunning != mRunning || updatedAny
                || (mEnabled && visible && mExpansion > 0f && !mSwiping && !mFinishedForInteraction)) {
            invalidateHost();
        }
    }

    void prepareFrame(float left, float top, float right, float bottom) {
        mInvalidatePending = false;
        if (!mEnabled || mExpansion <= 0f || mSwiping || mLaunching
                || mFinishedForInteraction || mHost.getVisibility() != View.VISIBLE) {
            if (mRunning) mRunning = false;
            resetAllAlpha();
            return;
        }
        mViewport.set(left, top, right, bottom);
        View root = mHost.getRootView();
        if (mReveal) {
            mOriginX = mHost.getWidth() / 2f;
            mOriginY = 0f;
        } else {
            mOriginX = mFromLeft ? 0f : mHost.getWidth();
            mOriginY = Math.max(0f, top);
        }
        float width = Math.max(root.getWidth(), mHost.getResources().getDisplayMetrics().widthPixels);
        float height = Math.max(root.getHeight(), mHost.getResources().getDisplayMetrics().heightPixels);
        for (int i = 0; i < mHost.getChildCount(); i++) {
            View child = mHost.getChildAt(i);
            if (!(child instanceof ExpandableView expandable)
                    || (child instanceof NotificationShelf && !mReveal)
                    || (child instanceof ExpandableNotificationRow row && row.isPinned())) {
                remove(child);
                continue;
            }
            float childLeft = child.getX() + child.getPivotX() * (1f - child.getScaleX());
            float childTop = child.getY() + child.getPivotY() * (1f - child.getScaleY());
            mChildBounds.set(childLeft, childTop, childLeft + child.getWidth() * child.getScaleX(),
                    childTop + expandable.getActualHeight() * child.getScaleY());
            ItemMotion item = mItems.get(child);
            boolean active = child.getVisibility() == View.VISIBLE
                    && !expandable.getViewState().hidden
                    && expandable.getViewState().getAlpha() > 0f
                    && mChildBounds.width() > 0f && mChildBounds.height() > 0f
                    && (RectF.intersects(mChildBounds, mViewport)
                            || (!mShowing && item != null && item.active));
            if (item == null) {
                if (!active) continue;
                item = new ItemMotion(mExpansion >= 1f ? 1f : 0f);
                mItems.put(child, item);
            }
            item.bounds.set(mChildBounds);
            item.update(active, true, width, height);
            float alpha = (!item.active || item.isAt(1f))
                    ? 1f : MiuiQsMotion.clamp(item.appearance.value.getValue());
            item.applyAlpha(child, alpha);
        }
        mRunning = false;
        for (int i = 0; i < mItems.size(); i++) {
            if (mItems.valueAt(i).isRunning()) {
                mRunning = true;
                break;
            }
        }
    }

    boolean isRunning() {
        return mRunning;
    }

    boolean shouldDraw(View child) {
        if (!mEnabled || mExpansion <= 0f || mSwiping || mLaunching
                || mFinishedForInteraction) return true;
        ItemMotion item = mItems.get(child);
        return item == null || ((!mRunning || item.active)
                && (!item.active || Math.round(255f * MiuiQsMotion.clamp(
                        item.appearance.value.getValue())) > 0));
    }

    int prepareCanvas(Canvas canvas, View child) {
        if (!mEnabled || mExpansion <= 0f || mSwiping || mLaunching
                || mFinishedForInteraction) return -1;
        ItemMotion item = mItems.get(child);
        if (item == null || !item.active || item.isAt(1f)) return -1;
        float centerX = item.bounds.centerX();
        float centerY = item.bounds.centerY();
        float scale = item.scale();
        int saveCount = canvas.save();
        canvas.translate(item.translationX(), item.translationY());
        canvas.scale(scale, scale, centerX, centerY);
        return saveCount;
    }

    void getTouchPosition(View child, float x, float y, float[] out) {
        out[0] = x;
        out[1] = y;
        if (!mEnabled || mExpansion <= 0f || mSwiping || mLaunching
                || mFinishedForInteraction) return;
        ItemMotion item = mItems.get(child);
        if (item == null || !item.active || item.isAt(1f)) return;
        float scale = item.scale();
        out[0] = MiuiQsMotion.inversePosition(
                x, item.bounds.centerX(), item.translationX(), scale);
        out[1] = MiuiQsMotion.inversePosition(
                y, item.bounds.centerY(), item.translationY(), scale);
    }

    void remove(View child) {
        ItemMotion item = mItems.remove(child);
        if (item != null) {
            item.snap(1f);
            item.applyAlpha(child, 1f);
        }
    }

    void cancel() {
        for (int i = 0; i < mItems.size(); i++) {
            View child = mItems.keyAt(i);
            ItemMotion item = mItems.valueAt(i);
            item.snap(1f);
            item.applyAlpha(child, 1f);
        }
        mItems.clear();
        mRunning = false;
        invalidateHost();
    }

    private final class ItemMotion {
        final RectF bounds = new RectF();
        final Progress appearance;
        final Progress horizontal;
        final Progress vertical;
        final Runnable reveal = this::animate;
        boolean active;
        boolean delaying;
        boolean awaitingPull;
        float distance;
        float target = Float.NaN;
        float appliedAlpha = 1f;

        ItemMotion(float initial) {
            Runnable invalidate = MiuiNotificationShadeAnimator.this::invalidateHost;
            appearance = new Progress(invalidate, initial);
            horizontal = new Progress(invalidate, initial);
            vertical = new Progress(invalidate, initial);
        }

        float scale() {
            return MiuiQsMotion.scale((mReveal ? horizontal : appearance).value.getValue(),
                    distance, mReveal);
        }

        float translationX() {
            return MiuiQsMotion.translationX(bounds.centerX(), mOriginX,
                    horizontal.value.getValue(), distance, mReveal);
        }

        float translationY() {
            return MiuiQsMotion.translationY(bounds.centerY(), mOriginY,
                    vertical.value.getValue(), mReveal);
        }

        void applyAlpha(View child, float alpha) {
            if (appliedAlpha != alpha) {
                appliedAlpha = alpha;
                child.setTransitionAlpha(alpha);
            }
        }

        boolean update(boolean visible, boolean computeDistance, float panelWidth,
                float panelHeight) {
            active = visible;
            float next = mFinishedForInteraction ? 1f : mEnabled
                    ? MiuiQsMotion.itemTarget(mExpansion <= 0f, mExpansion >= 1f, mShowing,
                            active, true, mSwiping) : 1f;
            if (!mEnabled || mExpansion <= 0f || mSwiping || !active || mFinishedForInteraction
                    || !ValueAnimator.areAnimatorsEnabled()) {
                boolean changed = target != next || !isAt(next);
                snap(next);
                target = next;
                return changed;
            }
            if (target == next) {
                if (awaitingPull) {
                    revealWhenReached();
                } else if (mReveal && computeDistance && isAt(1f)) {
                    distance = MiuiQsMotion.revealDepth(bounds.centerY(), mOriginY, panelHeight);
                }
                return false;
            }
            mHost.removeCallbacks(reveal);
            delaying = false;
            awaitingPull = false;
            if (computeDistance) {
                distance = mReveal
                        ? MiuiQsMotion.revealDepth(bounds.centerY(), mOriginY, panelHeight)
                        : MiuiQsMotion.distance(bounds.centerX(), bounds.centerY(),
                                mOriginX, mOriginY, panelWidth, panelHeight);
            }
            target = next;
            if (isAt(next)) return true;
            if (mReveal && next == 1f && appearance.value.getValue() == 0f) {
                animateGeometry();
                revealWhenReached();
            } else if (next == 1f && isAt(0f)) {
                delaying = true;
                mHost.postDelayed(reveal, MiuiQsMotion.showDelayMillis(distance));
            } else {
                animate();
            }
            return true;
        }

        void revealWhenReached() {
            awaitingPull = mExpansion < MiuiQsMotion.revealThreshold(distance);
            if (!awaitingPull) animate();
        }

        void animate() {
            delaying = false;
            appearance.animate(target,
                    MiuiQsMotion.appearanceSpring(distance, target == 1f, mReveal));
            animateGeometry();
        }

        void animateGeometry() {
            boolean showing = target == 1f;
            horizontal.animate(target, MiuiQsMotion.horizontalSpring(distance, showing, mReveal));
            vertical.animate(target, MiuiQsMotion.verticalSpring(distance, showing, mReveal));
        }

        void snap(float value) {
            mHost.removeCallbacks(reveal);
            delaying = false;
            awaitingPull = false;
            appearance.snap(value);
            horizontal.snap(value);
            vertical.snap(value);
        }

        boolean isAt(float value) {
            return appearance.value.getValue() == value && horizontal.value.getValue() == value
                    && vertical.value.getValue() == value;
        }

        boolean isRunning() {
            if (!active) return false;
            if (mReveal) {
                return horizontal.animation.isRunning() || vertical.animation.isRunning()
                        || horizontal.value.getValue() != target
                        || vertical.value.getValue() != target;
            }
            return delaying || appearance.animation.isRunning()
                    || horizontal.animation.isRunning() || vertical.animation.isRunning()
                    || !isAt(target);
        }
    }

    private static final class Progress {
        final FloatValueHolder value;
        final SpringAnimation animation;

        Progress(Runnable invalidate, float initial) {
            value = new FloatValueHolder(initial);
            animation = new SpringAnimation(value);
            animation.setSpring(new SpringForce(initial));
            animation.setMinimumVisibleChange(MiuiQsMotion.VISIBILITY_THRESHOLD);
            animation.addUpdateListener((spring, current, velocity) -> invalidate.run());
        }

        void animate(float target, MiuiQsMotion.SpringParameters parameters) {
            animation.getSpring().setDampingRatio(parameters.dampingRatio)
                    .setStiffness(parameters.stiffness);
            animation.animateToFinalPosition(target);
        }

        void snap(float target) {
            if (!animation.isRunning() && value.getValue() == target) return;
            animation.cancel();
            value.setValue(target);
            animation.setStartValue(target);
            animation.setStartVelocity(0f);
            animation.getSpring().setFinalPosition(target);
        }
    }
}
