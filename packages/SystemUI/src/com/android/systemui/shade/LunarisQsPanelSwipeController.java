/*
 * Copyright (C) 2024-2026 Lunaris AOSP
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

import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;

import com.android.systemui.qs.LunarisQsMotion;
import com.android.systemui.util.InteractionBoost;

final class LunarisQsPanelSwipeController {
    private static final int DRAG_BOOST_DURATION_MS = 350;
    private static final long DRAG_BOOST_INTERVAL_NANOS = 220_000_000L;
    private static final int SETTLE_BOOST_DURATION_MS = 750;
    private static final float MIN_VISIBLE_CHANGE = 0.0012f;
    private static final float MAX_OVERSCROLL = 0.5f;
    private static final float MAX_FRAME_DT = 0.032f;
    private static final float DEFAULT_FRAME_DT = 1f / 120f;
    private static final float MAX_SETTLE_SEC = 1.20f;

    private static final float DRAG_MID_STIFFNESS = 986.96f;
    private static final float DRAG_MID_DAMPING = 0.75f;
    private static final float DRAG_TAIL_STIFFNESS = 246.74f;
    private static final float DRAG_TAIL_DAMPING = 0.75f;

    interface Callback {
        boolean canStart(MotionEvent event);
        boolean isShowingQs();
        int width();
        void onStarted(float progress);
        void onProgress(float progress, float overscroll, float midLag, float tailLag);
        void onFinished(boolean showQs);
    }

    private final Callback mCallback;
    private final int mTouchSlop;
    private final int mMinFlingVelocity;
    private final int mMaxFlingVelocity;
    private final Choreographer mChoreographer = Choreographer.getInstance();
    private VelocityTracker mVelocityTracker;
    private boolean mAnimating;
    private boolean mSettling;
    private float mSettleTarget;
    private float mSettleStiffness;
    private float mSettleDamping;
    private float mReleaseResponse;
    private float mSettleElapsedSec;
    private long mLastFrameTimeNanos;
    private long mLastBoostTimeNanos;
    private float mLastDispatchedProgress = -1f;
    private float mLastDispatchedOverscroll;
    private float mLastDispatchedMidLag;
    private float mLastDispatchedTailLag;
    private float mLeadVel;
    private float mMidProgress;
    private float mMidVel;
    private float mTailProgress;
    private float mTailVel;

    private final Choreographer.FrameCallback mFrameCallback = this::onFrame;
    private boolean mCandidate;
    private boolean mDragging;
    private boolean mActive;
    private boolean mConsumeUntilUp;
    private boolean mDraggedPastTouchSlop;
    private boolean mOriginalQs;
    private boolean mSettlingToQs;
    private long mDownTime = -1;
    private long mSlopEventTime = -1;
    private float mDownX;
    private float mDownY;
    private float mTouchDownX;
    private float mStartProgress;
    private float mProgress;
    private int mWidth;

    LunarisQsPanelSwipeController(ViewConfiguration configuration, Callback callback) {
        mCallback = callback;
        mTouchSlop = configuration.getScaledPagingTouchSlop();
        mMinFlingVelocity = Math.max(configuration.getScaledMinimumFlingVelocity(), mTouchSlop * 10);
        mMaxFlingVelocity = configuration.getScaledMaximumFlingVelocity();
    }

    boolean onInterceptTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (mDownTime == event.getDownTime()) return mDragging;
                mDownTime = event.getDownTime();
                mConsumeUntilUp = false;
                mDraggedPastTouchSlop = false;
                mCandidate = mCallback.canStart(event) && mCallback.width() > 0;
                if (!mCandidate) {
                    resetTouch();
                    return false;
                }
                boolean catchingAnimation = mActive;
                mSettling = false;
                if (catchingAnimation) {
                    InteractionBoost.request(DRAG_BOOST_DURATION_MS);
                    startFrameLoop();
                } else {
                    stopAnimator();
                }
                if (!mActive) {
                    mOriginalQs = mCallback.isShowingQs();
                    mSettlingToQs = mOriginalQs;
                    mProgress = mOriginalQs ? 1f : 0f;
                }
                mWidth = mCallback.width();
                mDownX = event.getRawX();
                mDownY = event.getRawY();
                mTouchDownX = mDownX;
                mStartProgress = mProgress;
                mSlopEventTime = -1;
                recycleVelocityTracker();
                mVelocityTracker = VelocityTracker.obtain();
                mVelocityTracker.addMovement(event);
                mDragging = catchingAnimation;
                break;
            case MotionEvent.ACTION_MOVE:
                if (mDragging || mConsumeUntilUp) return true;
                if (!mCandidate) return false;
                float dx = event.getRawX() - mDownX;
                float dy = event.getRawY() - mDownY;
                mVelocityTracker.addMovement(event);
                if (Math.abs(dy) > mTouchSlop && Math.abs(dy) >= Math.abs(dx)) {
                    resetTouch();
                    return false;
                }
                if (Math.abs(dx) > mTouchSlop && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                    if (!mActive && mOriginalQs && dx < 0f) {
                        resetTouch();
                        return false;
                    }
                    if (mSlopEventTime < 0) mSlopEventTime = event.getEventTime();
                    if (event.getEventTime() > mSlopEventTime) {
                        stopAnimator();
                        mDownX += Math.copySign(mTouchSlop, dx);
                        mActive = true;
                        mDragging = true;
                        InteractionBoost.request(DRAG_BOOST_DURATION_MS);
                        resetLagSprings(mProgress);
                        LunarisQsMotion.sPanelSwipeTouchDepth = event.getRawY()
                                / android.content.res.Resources.getSystem()
                                        .getDisplayMetrics().heightPixels;
                        mCallback.onStarted(mProgress);
                        if (mActive) {
                            startFrameLoop();
                            updateProgress(event);
                        }
                    }
                }
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (mDragging) {
                    mConsumeUntilUp = true;
                    settle(mOriginalQs);
                } else {
                    resetTouch();
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!mDragging) resetTouch();
                break;
        }
        return mDragging || mConsumeUntilUp;
    }

    boolean onTouchEvent(MotionEvent event) {
        if (mConsumeUntilUp) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                mConsumeUntilUp = false;
            }
            return true;
        }
        boolean wasDragging = mDragging;
        if (!wasDragging && !onInterceptTouchEvent(event)) return false;
        if (wasDragging && mVelocityTracker != null) mVelocityTracker.addMovement(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                updateProgress(event);
                break;
            case MotionEvent.ACTION_UP:
                updateProgress(event);
                if (!mActive) return true;
                mVelocityTracker.computeCurrentVelocity(1000, mMaxFlingVelocity);
                float velocity = mVelocityTracker.getXVelocity();
                boolean showQs = !mDraggedPastTouchSlop ? mSettlingToQs
                        : mProgress < 0f ? velocity <= -mMinFlingVelocity
                        : mProgress > 1f ? velocity < mMinFlingVelocity
                        : Math.abs(velocity) >= mMinFlingVelocity
                                ? velocity < 0f : mProgress >= 0.5f;
                settle(showQs, mDraggedPastTouchSlop ? -velocity / mWidth : 0f);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                mConsumeUntilUp = true;
                settle(mOriginalQs);
                break;
            case MotionEvent.ACTION_CANCEL:
                settle(mOriginalQs);
                break;
        }
        return true;
    }

    void cancel() {
        stopAnimator();
        resetTouch();
        mConsumeUntilUp = false;
        if (mActive) {
            mActive = false;
            mCallback.onFinished(mOriginalQs);
        }
    }

    private void updateProgress(MotionEvent event) {
        mDraggedPastTouchSlop |= Math.abs(event.getRawX() - mTouchDownX) > mTouchSlop;
        float raw = LunarisQsMotion.panelSwipeUnresisted(mStartProgress)
                - (event.getRawX() - mDownX) / mWidth;
        float clamped = Math.max(0f, Math.min(1f, raw));
        float elastic = LunarisQsMotion.panelSwipeOverscrollDrag(raw - clamped);
        mProgress = clamped + elastic;
        startFrameLoop();
    }

    private void dispatchState() {
        dispatchState(false);
    }

    private void dispatchState(boolean force) {
        float clamped = Math.max(0f, Math.min(1f, mProgress));
        float overscroll = Math.max(-MAX_OVERSCROLL,
                Math.min(MAX_OVERSCROLL, mProgress - clamped));
        float midLag = Math.max(-0.35f, Math.min(0.35f, mProgress - mMidProgress));
        float tailLag = Math.max(-0.45f, Math.min(0.45f, mProgress - mTailProgress));
        if (!force
                && clamped == mLastDispatchedProgress
                && overscroll == mLastDispatchedOverscroll
                && midLag == mLastDispatchedMidLag
                && tailLag == mLastDispatchedTailLag) {
            return;
        }
        mLastDispatchedProgress = clamped;
        mLastDispatchedOverscroll = overscroll;
        mLastDispatchedMidLag = midLag;
        mLastDispatchedTailLag = tailLag;
        mCallback.onProgress(clamped, overscroll, midLag, tailLag);
    }

    private void resetLagSprings(float progress) {
        mLeadVel = 0f;
        mMidProgress = progress;
        mMidVel = 0f;
        mTailProgress = progress;
        mTailVel = 0f;
    }

    private void startFrameLoop() {
        if (mAnimating) return;
        mAnimating = true;
        mLastFrameTimeNanos = 0L;
        mChoreographer.postFrameCallback(mFrameCallback);
    }

    private void onFrame(long frameTimeNanos) {
        mAnimating = false;
        if (!mActive) return;
        float dt = mLastFrameTimeNanos == 0L
                ? DEFAULT_FRAME_DT
                : (frameTimeNanos - mLastFrameTimeNanos) * 1e-9f;
        mLastFrameTimeNanos = frameTimeNanos;
        dt = Math.max(0.001f, Math.min(MAX_FRAME_DT, dt));

        if (mSettling) {
            mSettleElapsedSec += dt;
            float blend = Math.min(1f, mSettleElapsedSec / 0.12f);
            mSettleStiffness = stiffness(0.20f + (mReleaseResponse - 0.20f) * blend);
            float tailStiffness =
                    stiffness(0.40f + (mReleaseResponse + 0.15f - 0.40f) * blend);
            stepLeadSpring(dt);
            stepTailToTarget(dt, tailStiffness);
            stepMidSpring(dt, DRAG_MID_STIFFNESS, DRAG_MID_DAMPING);
            dispatchState();
            if (!mActive) return;
            if (isSettled() || mSettleElapsedSec >= MAX_SETTLE_SEC) {
                finish(mSettlingToQs);
                return;
            }
            mAnimating = true;
            mChoreographer.postFrameCallback(mFrameCallback);
        } else {
            if (mDragging && frameTimeNanos - mLastBoostTimeNanos >= DRAG_BOOST_INTERVAL_NANOS) {
                mLastBoostTimeNanos = frameTimeNanos;
                InteractionBoost.request(DRAG_BOOST_DURATION_MS);
            }
            stepLagSprings(dt, DRAG_MID_STIFFNESS, DRAG_MID_DAMPING,
                    DRAG_TAIL_STIFFNESS, DRAG_TAIL_DAMPING);
            dispatchState();
            if (!mActive) return;
            boolean lagActive = Math.abs(mProgress - mMidProgress) > MIN_VISIBLE_CHANGE
                    || Math.abs(mMidVel) > 0.015f
                    || Math.abs(mProgress - mTailProgress) > MIN_VISIBLE_CHANGE
                    || Math.abs(mTailVel) > 0.02f;
            if (mDragging || lagActive) {
                mAnimating = true;
                mChoreographer.postFrameCallback(mFrameCallback);
            }
        }
    }

    private static float stiffness(float response) {
        float omega = (float) (2.0 * Math.PI) / response;
        return omega * omega;
    }

    private void stepTailToTarget(float dt, float k) {
        float c = 2f * mSettleDamping * (float) Math.sqrt(k);
        float h = dt * 0.5f;
        for (int i = 0; i < 2; i++) {
            float accel = -k * (mTailProgress - mSettleTarget) - c * mTailVel;
            mTailVel += accel * h;
            mTailProgress += mTailVel * h;
        }
    }

    private void stepLeadSpring(float dt) {
        float c = 2f * mSettleDamping * (float) Math.sqrt(mSettleStiffness);
        float h = dt * 0.5f;
        for (int i = 0; i < 2; i++) {
            float accel = -mSettleStiffness * (mProgress - mSettleTarget) - c * mLeadVel;
            mLeadVel += accel * h;
            mProgress += mLeadVel * h;
        }
    }

    private void stepMidSpring(float dt, float k, float z) {
        float c = 2f * z * (float) Math.sqrt(k);
        float h = dt * 0.5f;
        for (int i = 0; i < 2; i++) {
            float accel = -k * (mMidProgress - mProgress) - c * mMidVel;
            mMidVel += accel * h;
            mMidProgress += mMidVel * h;
        }
    }

    private void stepLagSprings(
            float dt, float midK, float midZ, float tailK, float tailZ) {
        float midC = 2f * midZ * (float) Math.sqrt(midK);
        float tailC = 2f * tailZ * (float) Math.sqrt(tailK);
        float h = dt * 0.5f;
        for (int i = 0; i < 2; i++) {
            float midAccel = -midK * (mMidProgress - mProgress) - midC * mMidVel;
            mMidVel += midAccel * h;
            mMidProgress += mMidVel * h;

            float tailAccel = -tailK * (mTailProgress - mProgress) - tailC * mTailVel;
            mTailVel += tailAccel * h;
            mTailProgress += mTailVel * h;
        }
    }

    private boolean isSettled() {
        return Math.abs(mProgress - mSettleTarget) < MIN_VISIBLE_CHANGE
                && Math.abs(mLeadVel) < 0.015f
                && Math.abs(mMidProgress - mSettleTarget) < 0.0015f
                && Math.abs(mMidVel) < 0.02f
                && Math.abs(mTailProgress - mSettleTarget) < 0.002f
                && Math.abs(mTailVel) < 0.025f;
    }

    private void settle(boolean showQs) {
        settle(showQs, 0f);
    }

    private void settle(boolean showQs, float velocity) {
        resetTouch();
        mSettlingToQs = showQs;
        mSettleTarget = showQs ? 1f : 0f;
        float maxVelocity = 12000f / Math.max(1, mWidth);
        float clampedVelocity = Math.max(-maxVelocity, Math.min(maxVelocity, velocity));
        mLeadVel = clampedVelocity;
        if (isSettled() && Math.abs(mLeadVel) < 0.05f) {
            stopAnimator();
            finish(showQs);
            return;
        }
        float v = Math.abs(clampedVelocity) / maxVelocity;
        mReleaseResponse = 0.5f - 0.2f * v;
        mSettleDamping = 0.9f - 0.2f * v;
        mSettleElapsedSec = 0f;
        mSettling = true;
        InteractionBoost.request(SETTLE_BOOST_DURATION_MS);
        startFrameLoop();
    }

    private void finish(boolean showQs) {
        stopAnimator();
        if (!mActive) return;
        mActive = false;
        float target = showQs ? 1f : 0f;
        mProgress = target;
        resetLagSprings(target);
        dispatchState(true);
        mLastDispatchedProgress = -1f;
        mLastBoostTimeNanos = 0L;
        mCallback.onFinished(showQs);
    }

    private void stopAnimator() {
        mSettling = false;
        mAnimating = false;
        mLastFrameTimeNanos = 0L;
        mChoreographer.removeFrameCallback(mFrameCallback);
    }

    private void resetTouch() {
        mCandidate = false;
        mDragging = false;
        recycleVelocityTracker();
    }

    private void recycleVelocityTracker() {
        if (mVelocityTracker != null) {
            mVelocityTracker.recycle();
            mVelocityTracker = null;
        }
    }
}
