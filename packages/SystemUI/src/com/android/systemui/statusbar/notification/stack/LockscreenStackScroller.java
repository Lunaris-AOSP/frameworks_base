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

package com.android.systemui.statusbar.notification.stack;

import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;

import com.android.internal.dynamicanimation.animation.FloatValueHolder;
import com.android.internal.dynamicanimation.animation.SpringAnimation;
import com.android.internal.dynamicanimation.animation.SpringForce;

final class LockscreenStackScroller {
    private static final float SNAP_STIFFNESS = 260f;
    private static final float SNAP_DAMPING = 0.84f;
    private static final float GLIDE_STIFFNESS = 90f;
    private static final float GLIDE_DAMPING = 1f;
    private static final float GLIDE_SECONDS = 0.28f;
    private static final float RUBBER_BAND = 0.28f;
    private static final float SNAP_THRESHOLD = 0.4f;
    private static final float FLING_VELOCITY_DP = 320f;
    private static final float PILL_PULL_DP = 44f;
    private static final int DRAG_BOOST_MS = 1000;
    private static final int SETTLE_BOOST_MS = 500;

    private final NotificationStackScrollLayout mHost;
    private final LockscreenNotificationStack mStack;
    private final FloatValueHolder mValue = new FloatValueHolder();
    private final SpringAnimation mSpring = new SpringAnimation(mValue);
    private final float mTouchSlop;
    private final float mFlingVelocity;
    private final float mPillPull;

    private VelocityTracker mVelocityTracker;
    private int mPointerId = MotionEvent.INVALID_POINTER_ID;
    private boolean mTracking;
    private boolean mPillTracking;
    private boolean mDragging;
    private boolean mConsuming;
    private float mTarget;
    private float mDownX;
    private float mDownY;
    private float mDragStartY;
    private float mDragStartScroll;

    LockscreenStackScroller(NotificationStackScrollLayout host,
            LockscreenNotificationStack stack) {
        mHost = host;
        mStack = stack;
        mTouchSlop = ViewConfiguration.get(host.getContext()).getScaledTouchSlop();
        final float density = host.getResources().getDisplayMetrics().density;
        mFlingVelocity = FLING_VELOCITY_DP * density;
        mPillPull = PILL_PULL_DP * density;
        mSpring.setSpring(new SpringForce());
        mSpring.setMinimumVisibleChange(0.5f);
        mSpring.addUpdateListener((animation, value, velocity) -> {
            if (mTarget > 0f && !mStack.isExpanded()) {
                animation.cancel();
                mStack.settle();
                mHost.requestChildrenUpdate();
                return;
            }
            mStack.setScroll(value, true);
            mHost.requestChildrenUpdate();
        });
        mSpring.addEndListener((animation, canceled, value, velocity) -> {
            if (canceled) {
                return;
            }
            mStack.settle();
            mHost.requestChildrenUpdate();
        });
    }

    boolean isConsuming() {
        return mConsuming;
    }

    boolean onTouchEvent(MotionEvent event) {
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mConsuming = false;
        }
        handleTouch(event);
        final boolean consumed = mConsuming;
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (action == MotionEvent.ACTION_UP && consumed) {
                mHost.recordLockscreenStackDrag();
            }
            mConsuming = false;
        }
        return consumed;
    }

    private void handleTouch(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                endTracking();
                mPillTracking = mHost.isOnLockscreenPill(event.getRawX(), event.getRawY());
                if (!mPillTracking && !mHost.canStartLockscreenStackDrag(
                        event.getRawX(), event.getRawY())) {
                    return;
                }
                mTracking = true;
                mPointerId = event.getPointerId(0);
                mDownX = event.getX();
                mDownY = event.getY();
                mVelocityTracker = VelocityTracker.obtain();
                mVelocityTracker.addMovement(event);
                if (!mPillTracking && mSpring.isRunning()
                        && Math.abs(mTarget - mStack.getScroll()) > mTouchSlop) {
                    startDrag(mDownY);
                }
                break;
            case MotionEvent.ACTION_MOVE:
                onMove(event);
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (mTracking
                        && event.getPointerId(event.getActionIndex()) == mPointerId) {
                    finishDrag(event, true);
                }
                break;
            case MotionEvent.ACTION_UP:
                finishDrag(event, true);
                break;
            case MotionEvent.ACTION_CANCEL:
                finishDrag(event, false);
                break;
            default:
                break;
        }
    }

    private void onMove(MotionEvent event) {
        final int index = mTracking ? event.findPointerIndex(mPointerId) : -1;
        if (index < 0) {
            return;
        }
        if (!mPillTracking && !mHost.isLockscreenStackDragAllowed()) {
            finishDrag(event, false);
            return;
        }
        mVelocityTracker.addMovement(event);
        final float y = event.getY(index);
        if (!mDragging) {
            final float dx = event.getX(index) - mDownX;
            final float dy = y - mDownY;
            if (Math.abs(dx) > mTouchSlop && Math.abs(dx) >= Math.abs(dy)) {
                endTracking();
                return;
            }
            if (Math.abs(dy) <= mTouchSlop) {
                return;
            }
            if (mPillTracking) {
                endTracking();
                mConsuming = dy < 0f && mHost.revealLockscreenStack();
                return;
            }
            startDrag(y);
        }
        final float max = mStack.getMaxScroll();
        float scroll = mDragStartScroll + mDragStartY - y;
        if (scroll < 0f) {
            scroll *= RUBBER_BAND;
        } else if (scroll > max) {
            scroll = max + (scroll - max) * RUBBER_BAND;
        }
        if (scroll > 0f) {
            mStack.setExpanded(true);
        }
        mStack.setScroll(scroll, true);
        mHost.requestChildrenUpdate();
    }

    private void startDrag(float y) {
        mSpring.cancel();
        mHost.boostInteraction(DRAG_BOOST_MS);
        mDragging = true;
        mConsuming = true;
        mDragStartY = y;
        mDragStartScroll = mStack.getScroll();
    }

    private void finishDrag(MotionEvent event, boolean allowFling) {
        if (!mDragging) {
            endTracking();
            return;
        }
        float velocity = 0f;
        final int index = event.findPointerIndex(mPointerId);
        final float pull = index >= 0 && mDragStartScroll <= 1f
                ? event.getY(index) - mDragStartY : 0f;
        if (allowFling && mVelocityTracker != null) {
            mVelocityTracker.addMovement(event);
            mVelocityTracker.computeCurrentVelocity(1000);
            velocity = -mVelocityTracker.getYVelocity(mPointerId);
        }
        endTracking();
        if (allowFling && pull > 0f && velocity < mFlingVelocity && (pull > mPillPull || velocity < -mFlingVelocity)) {
            mHost.collapseLockscreenStackToPill();
        }
        release(velocity);
    }

    private void endTracking() {
        mTracking = false;
        mPillTracking = false;
        mDragging = false;
        mPointerId = MotionEvent.INVALID_POINTER_ID;
        if (mVelocityTracker != null) {
            mVelocityTracker.recycle();
            mVelocityTracker = null;
        }
    }

    private void release(float velocity) {
        final float scroll = mStack.getScroll();
        final float rest = mStack.getRestScroll();
        final float max = mStack.getMaxScroll();
        if (max <= 0f || scroll <= 0f) {
            animateTo(0f, 0f, SNAP_STIFFNESS, SNAP_DAMPING);
            return;
        }
        final float projected = scroll + velocity * GLIDE_SECONDS;
        if (scroll > rest && projected > rest) {
            animateTo(Math.min(max, projected), velocity, GLIDE_STIFFNESS, GLIDE_DAMPING);
            return;
        }
        final boolean expand = Math.abs(velocity) > mFlingVelocity
                ? velocity > 0f : scroll > rest * SNAP_THRESHOLD;
        animateTo(expand ? rest : 0f, velocity, SNAP_STIFFNESS, SNAP_DAMPING);
    }

    void animateTo(float target) {
        animateTo(target, 0f, SNAP_STIFFNESS, SNAP_DAMPING);
    }

    private void animateTo(float target, float velocity, float stiffness, float damping) {
        final boolean running = mSpring.isRunning();
        mTarget = target;
        if (target <= 0f && mStack.isExpanded()) {
            mHost.onLockscreenStackCollapsing();
        }
        mStack.setExpanded(target > 0f);
        if (!mHost.isLockscreenStackAnimationAllowed()) {
            mSpring.cancel();
            mStack.setScroll(target, false);
            mStack.settle();
            mHost.requestChildrenUpdate();
            return;
        }
        mHost.boostInteraction(SETTLE_BOOST_MS);
        if (!running) {
            mValue.setValue(mStack.getScroll());
            mSpring.setStartValue(mStack.getScroll());
            mSpring.setStartVelocity(velocity);
        }
        mSpring.getSpring().setStiffness(stiffness).setDampingRatio(damping);
        mSpring.animateToFinalPosition(target);
        mStack.setScroll(mStack.getScroll(), true);
        mHost.requestChildrenUpdate();
    }

    void cancel() {
        endTracking();
        mSpring.cancel();
    }
}
