/*
 * Copyright (C) 2026 The PenguinOS Project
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
public final class SpringInterpolator implements Interpolator, NativeInterpolator {

    private static final double SETTLE_POSITION = 0.002;
    private static final double SETTLE_VELOCITY = 0.02;
    private static final double MAX_SECONDS = 3.0;
    private static final double STEP_SECONDS = 1.0 / 240.0;

    private final double mOmega;
    private final double mDampingRatio;
    private final double mVelocity;
    private final double mDuration;
    private final double mScale;

    public SpringInterpolator(float stiffness, float dampingRatio, float velocity) {
        if (!Float.isFinite(stiffness) || stiffness <= 0 || !Float.isFinite(dampingRatio)
                || dampingRatio < 0 || !Float.isFinite(velocity)) {
            throw new IllegalArgumentException("Invalid spring parameters");
        }
        mOmega = Math.sqrt(Math.max(stiffness, 0.0001f));
        mDampingRatio = Math.max(dampingRatio, 0f);
        mVelocity = velocity;
        mDuration = settleSeconds();
        mScale = 1.0;
    }

    private SpringInterpolator(float stiffness, float dampingRatio, float velocity,
            long durationMillis) {
        if (!Float.isFinite(stiffness) || stiffness <= 0 || !Float.isFinite(dampingRatio)
                || dampingRatio < 0 || !Float.isFinite(velocity) || durationMillis <= 0L) {
            throw new IllegalArgumentException("Invalid spring parameters");
        }
        mOmega = Math.sqrt(Math.max(stiffness, 0.0001f));
        mDampingRatio = Math.max(dampingRatio, 0f);
        mVelocity = velocity;
        mDuration = durationMillis / 1000.0;
        double end = 1.0 + displacement(mDuration);
        mScale = Double.isFinite(end) && end > 1e-6 ? 1.0 / end : 1.0;
    }

    public static SpringInterpolator forDuration(float stiffness, float dampingRatio,
            long durationMillis) {
        return new SpringInterpolator(stiffness, dampingRatio, 0f, durationMillis);
    }

    public static SpringInterpolator forDuration(float stiffness, float dampingRatio,
            float velocity, long durationMillis) {
        return new SpringInterpolator(stiffness, dampingRatio, velocity, durationMillis);
    }

    public long getDurationMillis() {
        return Math.max(1, Math.round(mDuration * 1000));
    }

    double getDurationSeconds() {
        return mDuration;
    }

    public float positionAt(double seconds) {
        if (seconds >= mDuration) return 1f;
        return (float) ((1 + displacement(Math.max(seconds, 0))) * mScale);
    }

    public float velocityAt(double seconds) {
        if (seconds >= mDuration) return 0f;
        return (float) (velocity(Math.max(seconds, 0)) * mScale);
    }

    @Override
    public float getInterpolation(float input) {
        if (input <= 0f) return 0f;
        if (input >= 1f) return 1f;
        return positionAt(input * mDuration);
    }

    @Override
    public long createNativeInterpolator() {
        if (mScale == 1.0) {
            return NativeInterpolatorFactory.createSpringInterpolator((float) (mOmega * mOmega),
                    (float) mDampingRatio, (float) mVelocity, (float) mDuration);
        }
        return NativeInterpolatorFactory.createNormalizedSpringInterpolator(
                (float) (mOmega * mOmega), (float) mDampingRatio, (float) mVelocity,
                (float) mDuration, (float) mScale);
    }

    private double displacement(double t) {
        double w = mOmega;
        double z = mDampingRatio;
        double d0 = -1;
        double v0 = mVelocity;
        if (Math.abs(z - 1.0) < 1e-6) {
            return Math.exp(-w * t) * (d0 + (v0 + w * d0) * t);
        }
        if (z < 1) {
            double wd = w * Math.sqrt(1 - z * z);
            return Math.exp(-z * w * t)
                    * (d0 * Math.cos(wd * t) + (v0 + z * w * d0) / wd * Math.sin(wd * t));
        }
        double root = Math.sqrt(z * z - 1);
        double r1 = -w / (z + root);
        double r2 = -w * (z + root);
        double c2 = (v0 - r1 * d0) / (r2 - r1);
        double c1 = d0 - c2;
        return c1 * Math.exp(r1 * t) + c2 * Math.exp(r2 * t);
    }

    private double velocity(double t) {
        double w = mOmega;
        double z = mDampingRatio;
        double d0 = -1;
        double v0 = mVelocity;
        if (t == 0) return v0;
        if (Math.abs(z - 1.0) < 1e-6) {
            return Math.exp(-w * t) * (v0 - w * (v0 + w * d0) * t);
        }
        if (z < 1) {
            double wd = w * Math.sqrt(1 - z * z);
            double b = (v0 + z * w * d0) / wd;
            double sin = Math.sin(wd * t);
            double cos = Math.cos(wd * t);
            return Math.exp(-z * w * t)
                    * (wd * (b * cos - d0 * sin) - z * w * (d0 * cos + b * sin));
        }
        double root = Math.sqrt(z * z - 1);
        double r1 = -w / (z + root);
        double r2 = -w * (z + root);
        double c2 = (v0 - r1 * d0) / (r2 - r1);
        double c1 = d0 - c2;
        return c1 * r1 * Math.exp(r1 * t) + c2 * r2 * Math.exp(r2 * t);
    }

    static double impulseDisplacement(double omega, double dampingRatio, double velocity,
            double t) {
        if (t <= 0) return 0;
        if (Math.abs(dampingRatio - 1.0) < 1e-6) {
            return Math.exp(-omega * t) * velocity * t;
        }
        if (dampingRatio < 1) {
            double wd = omega * Math.sqrt(1 - dampingRatio * dampingRatio);
            return Math.exp(-dampingRatio * omega * t) * (velocity / wd) * Math.sin(wd * t);
        }
        double root = Math.sqrt(dampingRatio * dampingRatio - 1);
        double r1 = -omega / (dampingRatio + root);
        double r2 = -omega * (dampingRatio + root);
        double c2 = velocity / (r2 - r1);
        return c2 * (Math.exp(r2 * t) - Math.exp(r1 * t));
    }

    static double impulseVelocity(double omega, double dampingRatio, double velocity, double t) {
        if (t <= 0) return velocity;
        if (Math.abs(dampingRatio - 1.0) < 1e-6) {
            return Math.exp(-omega * t) * velocity * (1 - omega * t);
        }
        if (dampingRatio < 1) {
            double wd = omega * Math.sqrt(1 - dampingRatio * dampingRatio);
            double sin = Math.sin(wd * t);
            double cos = Math.cos(wd * t);
            return Math.exp(-dampingRatio * omega * t) * velocity
                    * (cos - (dampingRatio * omega / wd) * sin);
        }
        double root = Math.sqrt(dampingRatio * dampingRatio - 1);
        double r1 = -omega / (dampingRatio + root);
        double r2 = -omega * (dampingRatio + root);
        double c2 = velocity / (r2 - r1);
        return c2 * (r2 * Math.exp(r2 * t) - r1 * Math.exp(r1 * t));
    }

    static double impulseSettleSeconds(double omega, double dampingRatio, double velocity,
            double settlePosition, double settleVelocity) {
        double settledFor = 0;
        for (double t = STEP_SECONDS; t < MAX_SECONDS; t += STEP_SECONDS) {
            double d = impulseDisplacement(omega, dampingRatio, velocity, t);
            double v = impulseVelocity(omega, dampingRatio, velocity, t);
            if (Math.abs(d) < settlePosition && Math.abs(v) < settleVelocity) {
                settledFor += STEP_SECONDS;
                if (settledFor >= 2 * STEP_SECONDS) return t;
            } else {
                settledFor = 0;
            }
        }
        return MAX_SECONDS;
    }

    private double settleSeconds() {
        double settledFor = 0;
        for (double t = STEP_SECONDS; t < MAX_SECONDS; t += STEP_SECONDS) {
            double d = displacement(t);
            double v = velocity(t);
            if (Math.abs(d) < SETTLE_POSITION && Math.abs(v) < SETTLE_VELOCITY) {
                settledFor += STEP_SECONDS;
                if (settledFor >= 2 * STEP_SECONDS) return t;
            } else {
                settledFor = 0;
            }
        }
        return MAX_SECONDS;
    }
}
