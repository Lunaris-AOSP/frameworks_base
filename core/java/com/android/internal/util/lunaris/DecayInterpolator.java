/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.internal.util.lunaris;

import android.graphics.animation.HasNativeInterpolator;
import android.graphics.animation.NativeInterpolator;
import android.graphics.animation.NativeInterpolatorFactory;
import android.view.animation.Interpolator;

/** @hide */
@HasNativeInterpolator
public final class DecayInterpolator implements Interpolator, NativeInterpolator {

    public static final float DEFAULT_FRICTION = 1.0f;
    private static final double FRICTION_MULTIPLIER = -4.2;
    private static final double MAX_SECONDS = 5.0;

    private final double mFriction;
    private final double mDuration;
    private final double mDisplacement;
    private final double mEndVelocity;
    private final double mDecayRate;
    private final double mDenom;
    private final boolean mClamped;

    public DecayInterpolator(float velocity, float friction, float minVelocity,
            float maxDisplacement) {
        this(velocity, friction, minVelocity, maxDisplacement, 1f);
    }

    DecayInterpolator(float velocity, float friction, float minVelocity, float maxDisplacement,
            float durationScale) {
        if (!Float.isFinite(durationScale) || durationScale <= 0f || !Float.isFinite(velocity)
                || !Float.isFinite(friction) || friction <= 0f
                || !Float.isFinite(minVelocity) || minVelocity <= 0f
                || Float.isNaN(maxDisplacement) || maxDisplacement < 0f) {
            throw new IllegalArgumentException("Invalid decay parameters");
        }
        mFriction = FRICTION_MULTIPLIER * friction;
        double absVelocity = Math.abs(velocity);
        if (absVelocity <= minVelocity || maxDisplacement == 0f) {
            mDuration = 0.0;
            mDisplacement = 0.0;
            mEndVelocity = maxDisplacement == 0f && absVelocity > minVelocity ? velocity : 0.0;
            mDecayRate = 0.0;
            mDenom = 0.0;
            mClamped = maxDisplacement == 0f && absVelocity > minVelocity;
            return;
        }

        double naturalDuration = Math.min(MAX_SECONDS, Math.log(minVelocity / absVelocity) / mFriction);
        double scaledVelocity = (double) velocity * durationScale;
        double naturalDisplacement = (scaledVelocity / mFriction)
                * Math.expm1(mFriction * naturalDuration);

        if (Double.isFinite(maxDisplacement) && maxDisplacement < Math.abs(naturalDisplacement)) {
            double boundDisp = Math.copySign(maxDisplacement, velocity);
            double change = Math.max(-1.0, mFriction * boundDisp / scaledVelocity);
            mDuration = Math.min(naturalDuration, Math.log1p(change) / mFriction);
            mDisplacement = boundDisp;
            mEndVelocity = velocity * Math.exp(mFriction * mDuration);
            mClamped = true;
        } else {
            mDuration = naturalDuration;
            mDisplacement = naturalDisplacement;
            mEndVelocity = 0.0;
            mClamped = false;
        }
        mDecayRate = mFriction * mDuration;
        mDenom = Math.expm1(mDecayRate);
    }

    public long getDurationMillis() {
        return Math.max(1L, Math.round(mDuration * 1000.0));
    }

    public double getDurationSeconds() {
        return mDuration;
    }

    public float getDisplacement() {
        return (float) mDisplacement;
    }

    public float getEndVelocity() {
        return (float) mEndVelocity;
    }

    public boolean isClamped() {
        return mClamped;
    }

    public float positionAt(double seconds) {
        if (mDuration <= 0.0 || seconds >= mDuration) return 1f;
        if (seconds <= 0.0) return 0f;
        return getInterpolation((float) (seconds / mDuration));
    }

    public float velocityAt(double seconds) {
        if (mDuration <= 0.0 || seconds >= mDuration) return 0f;
        double t = Math.max(seconds, 0.0);
        if (Math.abs(mDecayRate) < 1e-5 || mDenom == 0.0) {
            return (float) (1.0 / mDuration);
        }
        return (float) ((mFriction * Math.exp(mFriction * t)) / mDenom);
    }

    @Override
    public float getInterpolation(float input) {
        if (input <= 0f) return 0f;
        if (input >= 1f) return 1f;
        if (Math.abs(mDecayRate) < 1e-5 || mDenom == 0.0) return input;
        return (float) (Math.expm1(mDecayRate * input) / mDenom);
    }

    @Override
    public long createNativeInterpolator() {
        return NativeInterpolatorFactory.createDecayInterpolator((float) mDecayRate);
    }
}
