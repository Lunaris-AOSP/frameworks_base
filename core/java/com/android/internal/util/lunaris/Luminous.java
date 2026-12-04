/*
 * Copyright (C) 2026 The PenguinOS Project
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.internal.util.lunaris;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.AppGlobals;
import android.content.pm.ApplicationInfo;
import android.os.Looper;
import android.provider.Settings;
import android.util.AndroidRuntimeException;
import android.util.SparseArray;
import android.view.RenderNodeAnimator;
import android.view.View;
import android.view.ViewAnimationUtils;
import android.view.ViewRootImpl;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.LinearInterpolator;

import java.util.Arrays;
import java.util.WeakHashMap;

/** @hide */
public final class Luminous {
    public static final int TRANSLATION_X = RenderNodeAnimator.TRANSLATION_X;
    public static final int TRANSLATION_Y = RenderNodeAnimator.TRANSLATION_Y;
    public static final int TRANSLATION_Z = RenderNodeAnimator.TRANSLATION_Z;
    public static final int SCALE_X = RenderNodeAnimator.SCALE_X;
    public static final int SCALE_Y = RenderNodeAnimator.SCALE_Y;
    public static final int ROTATION = RenderNodeAnimator.ROTATION;
    public static final int ROTATION_X = RenderNodeAnimator.ROTATION_X;
    public static final int ROTATION_Y = RenderNodeAnimator.ROTATION_Y;
    public static final int X = RenderNodeAnimator.X;
    public static final int Y = RenderNodeAnimator.Y;
    public static final int Z = RenderNodeAnimator.Z;
    public static final int ALPHA = RenderNodeAnimator.ALPHA;

    private static final float DISTANCE_EPSILON = 1e-4f;
    private static final TimeInterpolator LINEAR_INTERPOLATOR = new LinearInterpolator();
    private static final TimeInterpolator DEFAULT_INTERPOLATOR =
            new AccelerateDecelerateInterpolator();
    private static final WeakHashMap<View, SparseArray<Run>> sRuns = new WeakHashMap<>();

    private Luminous() {}

    /** Preset or custom spring physics specification. */
    public static final class Spring {
        public static final Spring SPATIAL_FAST = new Spring(1400f, 0.9f);
        public static final Spring SPATIAL_DEFAULT = new Spring(700f, 0.9f);
        public static final Spring SPATIAL_SLOW = new Spring(300f, 0.9f);
        public static final Spring EFFECTS_FAST = new Spring(3800f, 1.0f);
        public static final Spring EFFECTS_DEFAULT = new Spring(1600f, 1.0f);
        public static final Spring EFFECTS_SLOW = new Spring(800f, 1.0f);
        public static final Spring SNAPPY = new Spring(500f, 0.85f);
        public static final Spring BOUNCY = new Spring(400f, 0.6f);

        public final float stiffness;
        public final float dampingRatio;

        private Spring(float stiffness, float dampingRatio) {
            if (!Float.isFinite(stiffness) || stiffness <= 0f
                    || !Float.isFinite(dampingRatio) || dampingRatio < 0f) {
                throw new IllegalArgumentException("Invalid spring parameters");
            }
            this.stiffness = stiffness;
            this.dampingRatio = dampingRatio;
        }

        public static Spring of(float stiffness, float dampingRatio) {
            return new Spring(stiffness, dampingRatio);
        }
    }

    public static Builder animate(@NonNull View view) {
        return new Builder(view);
    }

    public static void spring(View view, int property, float target, @NonNull Spring spec) {
        spring(view, property, target, spec.stiffness, spec.dampingRatio, Float.NaN, null);
    }

    public static void spring(View view, int property, float target, @NonNull Spring spec,
            float velocity, @Nullable Runnable endAction) {
        spring(view, property, target, spec.stiffness, spec.dampingRatio, velocity, endAction);
    }

    public static void spring(View view, int property, float target, float stiffness,
            float dampingRatio) {
        spring(view, property, target, stiffness, dampingRatio, Float.NaN, null);
    }

    public static void spring(View view, int property, float target, float stiffness,
            float dampingRatio, float velocity, @Nullable Runnable endAction) {
        if (!Float.isFinite(target)) throw new IllegalArgumentException("Invalid spring target");
        springInternal(view, property, target, stiffness, dampingRatio, velocity, 0L,
                endAction != null ? completed -> { if (completed) endAction.run(); } : null, true);
    }

    private static void springInternal(View view, int property, float target, float stiffness,
            float dampingRatio, float velocity, long startDelayMs,
            @Nullable EndCallback endCallback, boolean boostCpu) {
        checkThread();
        if (Float.isInfinite(target) || !Float.isFinite(stiffness) || stiffness <= 0f
                || !Float.isFinite(dampingRatio) || dampingRatio < 0f
                || (!Float.isNaN(velocity) && !Float.isFinite(velocity))) {
            throw new IllegalArgumentException("Invalid spring parameters");
        }
        float speed = takeVelocityAndCancelConflict(view, property, velocity);
        float from = get(view, property);
        if (Float.isNaN(target)) target = from;
        float distance = target - from;
        if (!Float.isFinite(from) || !Float.isFinite(distance)) {
            throw new IllegalArgumentException("Invalid spring start value or distance");
        }
        float durationScale = ValueAnimator.getDurationScale();
        if (durationScale <= 0f || !view.isAttachedToWindow()) {
            set(view, property, target);
            if (endCallback != null) endCallback.onDone(true);
            return;
        }
        if (Math.abs(distance) < DISTANCE_EPSILON) {
            if (Math.abs(speed) >= minVelocityThreshold(property)) {
                startImpulseSpring(view, property, target, stiffness, dampingRatio, speed,
                        durationScale, startDelayMs, endCallback, boostCpu);
                return;
            }
            finishAt(view, property, from, target, startDelayMs, durationScale, endCallback);
            return;
        }

        SpringInterpolator spring = new SpringInterpolator(stiffness, dampingRatio,
                (float) ((double) speed * durationScale / distance));
        startRun(view, property, from, target, spring.getDurationMillis(), startDelayMs,
                durationScale, spring, new SpringCurve(spring, from, target), endCallback, boostCpu);
    }

    private static void startImpulseSpring(View view, int property, float restValue,
            float stiffness, float dampingRatio, float velocity, float durationScale,
            long startDelayMs, @Nullable EndCallback endCallback, boolean boostCpu) {
        double omega = Math.sqrt(Math.max(stiffness, 0.0001f));
        double scaledVelocity = (double) velocity * durationScale;
        double durationSec = SpringInterpolator.impulseSettleSeconds(omega, dampingRatio,
                scaledVelocity, settlePositionThreshold(property),
                minVelocityThreshold(property));
        long durationMillis = Math.max(1L, Math.round(durationSec * 1000.0));
        ImpulseCurve curve = new ImpulseCurve(restValue, omega, dampingRatio, scaledVelocity,
                durationSec, property == ALPHA);

        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(durationMillis);
        animator.setInterpolator(LINEAR_INTERPOLATOR);
        animator.addUpdateListener(anim -> set(view, property, curve.valueAtFraction(
                (float) anim.getAnimatedValue())));
        attachAndStart(view, property, animator, durationMillis, startDelayMs, durationScale, curve,
                endCallback, boostCpu);
    }

    public static void fling(View view, int property, float velocity) {
        fling(view, property, velocity, DecayInterpolator.DEFAULT_FRICTION,
                Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, null);
    }

    public static void fling(View view, int property, float velocity, float friction,
            float minValue, float maxValue, @Nullable Runnable endAction) {
        flingInternal(view, property, velocity, friction, minValue, maxValue, null, 0L,
                endAction != null ? completed -> { if (completed) endAction.run(); } : null, true);
    }

    public static void flingWithBounce(View view, int property, float velocity, float friction,
            float minValue, float maxValue, @NonNull Spring bounceSpring,
            @Nullable Runnable endAction) {
        flingInternal(view, property, velocity, friction, minValue, maxValue, bounceSpring, 0L,
                endAction != null ? completed -> { if (completed) endAction.run(); } : null, true);
    }

    private static void flingInternal(View view, int property, float velocity, float friction,
            float minValue, float maxValue, @Nullable Spring bounceSpring, long startDelayMs,
            @Nullable EndCallback endCallback, boolean boostCpu) {
        checkThread();
        if ((!Float.isNaN(velocity) && !Float.isFinite(velocity))
                || !Float.isFinite(friction) || friction <= 0f
                || Float.isNaN(minValue) || Float.isNaN(maxValue) || minValue > maxValue) {
            throw new IllegalArgumentException("Invalid fling parameters");
        }
        float speed = takeVelocityAndCancelConflict(view, property, velocity);
        float from = get(view, property);
        if (!Float.isFinite(from)) {
            throw new IllegalArgumentException("Invalid fling start value");
        }
        if (from < minValue || from > maxValue) {
            float bound = Math.max(minValue, Math.min(maxValue, from));
            if (bounceSpring != null) {
                springInternal(view, property, bound, bounceSpring.stiffness,
                        bounceSpring.dampingRatio, speed, startDelayMs, endCallback, boostCpu);
            } else {
                set(view, property, bound);
                if (endCallback != null) endCallback.onDone(true);
            }
            return;
        }
        float minVel = minVelocityThreshold(property);
        float durationScale = ValueAnimator.getDurationScale();
        if (durationScale <= 0f || !view.isAttachedToWindow()) {
            if (endCallback != null) endCallback.onDone(true);
            return;
        }
        if (Math.abs(speed) <= minVel) {
            finishAt(view, property, from, from, startDelayMs, durationScale, endCallback);
            return;
        }

        float maxDisplacement;
        if (speed > 0f && Float.isFinite(maxValue)) {
            maxDisplacement = Math.max(0f, maxValue - from);
        } else if (speed < 0f && Float.isFinite(minValue)) {
            maxDisplacement = Math.max(0f, from - minValue);
        } else {
            maxDisplacement = Float.POSITIVE_INFINITY;
        }

        if (maxDisplacement < DISTANCE_EPSILON) {
            if (bounceSpring != null) {
                springInternal(view, property, from, bounceSpring.stiffness,
                        bounceSpring.dampingRatio, speed, startDelayMs, endCallback, boostCpu);
            } else {
                finishAt(view, property, from, from, startDelayMs, durationScale, endCallback);
            }
            return;
        }

        DecayInterpolator decay = new DecayInterpolator(speed, friction, minVel, maxDisplacement,
                durationScale);
        float displacement = decay.getDisplacement();
        if (Math.abs(displacement) < DISTANCE_EPSILON || decay.getDurationSeconds() <= 0.0) {
            finishAt(view, property, from, from, startDelayMs, durationScale, endCallback);
            return;
        }
        float target = Math.max(minValue, Math.min(maxValue, from + displacement));
        EndCallback completion = endCallback;
        if (bounceSpring != null && decay.isClamped()
                && Math.abs(decay.getEndVelocity()) >= minVel) {
            float residualVelocity = decay.getEndVelocity();
            completion = completed -> {
                if (completed) {
                    springInternal(view, property, target, bounceSpring.stiffness,
                            bounceSpring.dampingRatio, residualVelocity, 0L, endCallback, false);
                } else if (endCallback != null) {
                    endCallback.onDone(false);
                }
            };
        }

        startRun(view, property, from, target, decay.getDurationMillis(), startDelayMs,
                durationScale, decay, new DecayCurve(decay, from, target), completion, boostCpu);
    }

    public static void tween(View view, int property, float target, long durationMs,
            @Nullable TimeInterpolator interpolator) {
        tween(view, property, target, durationMs, 0L, interpolator, null);
    }

    public static void tween(View view, int property, float target, long durationMs,
            long startDelayMs, @Nullable TimeInterpolator interpolator,
            @Nullable Runnable endAction) {
        if (!Float.isFinite(target)) throw new IllegalArgumentException("Invalid tween target");
        tweenInternal(view, property, target, durationMs, startDelayMs, interpolator,
                endAction != null ? completed -> { if (completed) endAction.run(); } : null, true);
    }

    private static void tweenInternal(View view, int property, float target, long durationMs,
            long startDelayMs, @Nullable TimeInterpolator interpolator,
            @Nullable EndCallback endCallback, boolean boostCpu) {
        checkThread();
        if (durationMs < 0L || startDelayMs < 0L) {
            throw new IllegalArgumentException("Invalid tween parameters");
        }
        takeVelocityAndCancelConflict(view, property, 0f);
        float from = get(view, property);
        if (Float.isNaN(target)) target = from;
        float distance = target - from;
        if (!Float.isFinite(from) || !Float.isFinite(distance)) {
            throw new IllegalArgumentException("Invalid tween start value or distance");
        }
        float durationScale = ValueAnimator.getDurationScale();
        boolean delayed = (long) (startDelayMs * durationScale) > 0L;
        if (durationScale <= 0f || !view.isAttachedToWindow()
                || (!delayed && (Math.abs(distance) < DISTANCE_EPSILON || durationMs == 0L))) {
            set(view, property, target);
            if (endCallback != null) endCallback.onDone(true);
            return;
        }
        TimeInterpolator resolved = interpolator != null ? interpolator : DEFAULT_INTERPOLATOR;
        startRun(view, property, from, target, durationMs, startDelayMs, durationScale,
                resolved, new InterpolatorCurve(resolved, from, target, durationMs / 1000.0),
                endCallback, boostCpu);
    }

    @Nullable
    public static Animator reveal(View view, int centerX, int centerY, float startRadius,
            float endRadius, @NonNull Spring spring, @Nullable Runnable endAction) {
        SpringInterpolator interp = new SpringInterpolator(spring.stiffness, spring.dampingRatio,
                0f);
        return reveal(view, centerX, centerY, startRadius, endRadius, interp.getDurationMillis(),
                interp, endAction);
    }

    @Nullable
    public static Animator reveal(View view, int centerX, int centerY, float startRadius,
            float endRadius, long durationMs, @Nullable TimeInterpolator interpolator,
            @Nullable Runnable endAction) {
        checkThread();
        if (!Float.isFinite(startRadius) || !Float.isFinite(endRadius) || durationMs < 0L) {
            throw new IllegalArgumentException("Invalid reveal parameters");
        }
        if (durationMs == 0L || ValueAnimator.getDurationScale() <= 0f
                || !view.isAttachedToWindow() || !view.isHardwareAccelerated()) {
            if (endAction != null) endAction.run();
            return null;
        }
        Animator reveal = ViewAnimationUtils.createCircularReveal(
                view, centerX, centerY, startRadius, endRadius);
        reveal.setDuration(durationMs);
        if (interpolator != null) {
            reveal.setInterpolator(interpolator);
        }
        if (endAction != null) {
            reveal.addListener(new AnimatorListenerAdapter() {
                private boolean mCancelled;

                @Override
                public void onAnimationCancel(Animator animation) {
                    mCancelled = true;
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    if (!mCancelled) endAction.run();
                }
            });
        }
        reveal.start();
        return reveal;
    }

    private static void finishAt(View view, int property, float from, float target,
            long startDelayMs, float durationScale, @Nullable EndCallback endCallback) {
        if (from == target && endCallback == null) return;
        if ((long) (startDelayMs * durationScale) > 0L) {
            startRun(view, property, from, target, 0L, startDelayMs, durationScale,
                    LINEAR_INTERPOLATOR, (fraction, duration) -> 0f, endCallback, false);
        } else {
            if (from != target) set(view, property, target);
            if (endCallback != null) endCallback.onDone(true);
        }
    }

    private static void startRun(View view, int property, float from, float target,
            long durationMillis, long startDelayMillis, float durationScale,
            TimeInterpolator interpolator, Curve curve, @Nullable EndCallback endCallback,
            boolean boostCpu) {
        Animator animator;
        if (canOffloadProperty(view, property)) {
            RenderNodeAnimator nativeAnimator = new RenderNodeAnimator(property, target);
            nativeAnimator.setTarget(view);
            nativeAnimator.setStartValue(from);
            animator = nativeAnimator;
        } else {
            ValueAnimator uiAnimator = ValueAnimator.ofFloat(from, target);
            uiAnimator.addUpdateListener(
                    value -> set(view, property, (float) value.getAnimatedValue()));
            animator = uiAnimator;
        }
        animator.setDuration(durationMillis);
        animator.setInterpolator(interpolator);
        attachAndStart(view, property, animator, durationMillis, startDelayMillis, durationScale,
                curve, endCallback, boostCpu);
    }

    private static void attachAndStart(View view, int property, Animator animator,
            long durationMillis, long startDelayMillis, float durationScale,
            Curve curve, @Nullable EndCallback endCallback, boolean boostCpu) {
        boolean delayed = (long) (startDelayMillis * durationScale) > 0L;
        if (delayed) animator.setStartDelay(startDelayMillis);
        Run run = new Run(animator, curve, durationMillis, durationScale, property,
                !delayed);
        SparseArray<Run> runs = sRuns.get(view);
        if (runs == null) {
            runs = new SparseArray<>();
            sRuns.put(view, runs);
        }
        runs.put(property, run);
        view.addOnAttachStateChangeListener(run);
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean mCancelled;

            @Override
            public void onAnimationStart(Animator animation) {
                if (run.replaced) return;
                run.started = true;
                if (delayed && boostCpu) {
                    notifyAnimationStart(view);
                }
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                mCancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                removeRun(view, property, run);
                if (endCallback != null) {
                    endCallback.onDone(!mCancelled && !run.replaced);
                }
            }
        });
        if (!delayed && boostCpu) {
            notifyAnimationStart(view);
        }
        animator.start();
    }

    public static boolean isRunning(View view, int property) {
        checkThread();
        return findActiveRun(view, property) != null;
    }

    public static float getCurrentValue(View view, int property) {
        checkThread();
        Run run = findActiveRun(view, property);
        if (run != null) {
            float live = run.value(view);
            if (run.property == property) return live;
            if (run.property == TRANSLATION_X && property == X) return view.getLeft() + live;
            if (run.property == X && property == TRANSLATION_X) return live - view.getLeft();
            if (run.property == TRANSLATION_Y && property == Y) return view.getTop() + live;
            if (run.property == Y && property == TRANSLATION_Y) return live - view.getTop();
            if (run.property == TRANSLATION_Z && property == Z) return view.getElevation() + live;
            if (run.property == Z && property == TRANSLATION_Z) return live - view.getElevation();
        }
        return get(view, property);
    }

    public static float getVelocity(View view, int property) {
        checkThread();
        Run run = findActiveRun(view, property);
        return run != null ? run.velocity() : 0f;
    }

    public static void cancel(View view, int property) {
        checkThread();
        Run run = findActiveRun(view, property);
        if (run == null) return;
        cancelRun(view, run);
    }

    public static void cancelIfRunning(View view, int property) {
        if (Looper.myLooper() != Looper.getMainLooper() || sRuns.isEmpty()) return;
        Run run = findActiveRun(view, property);
        if (run != null) cancelRun(view, run);
    }

    public static void cancelAll(View view) {
        checkThread();
        SparseArray<Run> runs = sRuns.get(view);
        if (runs == null) return;
        for (int i = runs.size() - 1; i >= 0; i--) {
            cancelRun(view, runs.valueAt(i));
        }
    }

    public static boolean offloadsViewAnimations(View view) {
        if (AppGlobals.getIntCoreSetting(Settings.Global.LUNARIS_LUMINOUS_ANIMATIONS, 1) == 0) {
            return false;
        }
        ApplicationInfo info = view.getContext().getApplicationInfo();
        return info != null && (info.isSystemApp() || info.isUpdatedSystemApp());
    }

    public static void notifyAnimationStart(@Nullable View view) {
        if (Looper.myLooper() != Looper.getMainLooper() || view == null
                || !view.isAttachedToWindow() || !view.isHardwareAccelerated()
                || !ValueAnimator.areAnimatorsEnabled() || !offloadsViewAnimations(view)) {
            return;
        }
        ViewRootImpl root = view.getViewRootImpl();
        if (root != null) {
            root.notifyRendererOfExpensiveFrame("Luminous animation start");
        }
    }

    private static boolean canOffloadProperty(View view, int property) {
        return view.isHardwareAccelerated() && offloadsViewAnimations(view)
                && (property != ALPHA || view.canOffloadAlphaAnimation());
    }

    private static float takeVelocityAndCancelConflict(View view, int property, float velocity) {
        if (property < TRANSLATION_X || property > ALPHA) {
            throw new IllegalArgumentException("Unsupported property " + property);
        }
        view.cancelViewPropertyAnimatorForRetarget(property);
        float speed = Float.isNaN(velocity) ? 0f : velocity;
        Run old = findActiveRun(view, property);
        if (old != null) {
            if (Float.isNaN(velocity)) {
                speed = old.velocity();
            }
            cancelRun(view, old);
        }
        return speed;
    }

    @Nullable
    private static Run findActiveRun(View view, int property) {
        SparseArray<Run> runs = sRuns.get(view);
        if (runs == null) return null;
        Run exact = runs.get(property);
        if (exact != null) return exact;
        int alias = aliasProperty(property);
        return alias >= 0 ? runs.get(alias) : null;
    }

    private static int aliasProperty(int property) {
        switch (property) {
            case TRANSLATION_X: return X;
            case X: return TRANSLATION_X;
            case TRANSLATION_Y: return Y;
            case Y: return TRANSLATION_Y;
            case TRANSLATION_Z: return Z;
            case Z: return TRANSLATION_Z;
            default: return -1;
        }
    }

    private static void cancelRun(View view, Run run) {
        float value = run.value(view);
        run.replaced = true;
        removeRun(view, run.property, run);
        if (run.animator instanceof RenderNodeAnimator) {
            ((RenderNodeAnimator) run.animator).cancelForRetarget();
        } else {
            run.animator.cancel();
        }
        set(view, run.property, value);
    }

    private static void checkThread() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            throw new AndroidRuntimeException("Luminous animations must run on the main thread");
        }
    }

    private static void removeRun(View view, int property, Run run) {
        view.removeOnAttachStateChangeListener(run);
        SparseArray<Run> runs = sRuns.get(view);
        if (runs != null && runs.get(property) == run) {
            runs.remove(property);
            if (runs.size() == 0) sRuns.remove(view);
        }
    }

    private static float minVelocityThreshold(int property) {
        switch (property) {
            case ALPHA:
            case SCALE_X:
            case SCALE_Y:
                return 0.002f;
            case ROTATION:
            case ROTATION_X:
            case ROTATION_Y:
                return 0.5f;
            default:
                return 10f;
        }
    }

    private static double settlePositionThreshold(int property) {
        switch (property) {
            case ALPHA:
            case SCALE_X:
            case SCALE_Y:
                return 0.001;
            case ROTATION:
            case ROTATION_X:
            case ROTATION_Y:
                return 0.05;
            default:
                return 0.5;
        }
    }

    private static float get(View view, int property) {
        switch (property) {
            case TRANSLATION_X: return view.getTranslationX();
            case TRANSLATION_Y: return view.getTranslationY();
            case TRANSLATION_Z: return view.getTranslationZ();
            case SCALE_X: return view.getScaleX();
            case SCALE_Y: return view.getScaleY();
            case ROTATION: return view.getRotation();
            case ROTATION_X: return view.getRotationX();
            case ROTATION_Y: return view.getRotationY();
            case X: return view.getX();
            case Y: return view.getY();
            case Z: return view.getZ();
            case ALPHA: return view.getAlpha();
            default: throw new IllegalArgumentException("Unsupported property " + property);
        }
    }

    private static void set(View view, int property, float value) {
        switch (property) {
            case TRANSLATION_X: view.setTranslationX(value); break;
            case TRANSLATION_Y: view.setTranslationY(value); break;
            case TRANSLATION_Z: view.setTranslationZ(value); break;
            case SCALE_X: view.setScaleX(value); break;
            case SCALE_Y: view.setScaleY(value); break;
            case ROTATION: view.setRotation(value); break;
            case ROTATION_X: view.setRotationX(value); break;
            case ROTATION_Y: view.setRotationY(value); break;
            case X: view.setX(value); break;
            case Y: view.setY(value); break;
            case Z: view.setZ(value); break;
            case ALPHA: view.setAlpha(value); break;
            default: throw new IllegalArgumentException("Unsupported property " + property);
        }
    }

    /** Fluent multi-property builder for synchronized RenderThread animations. */
    public static final class Builder {
        private static final int MAX_PROPS = 12;

        private final View mView;
        private final int[] mProps = new int[MAX_PROPS];
        private final float[] mTargets = new float[MAX_PROPS];
        private final float[] mVelocities = new float[MAX_PROPS];
        private int mCount;
        private long mStartDelayMs;
        @Nullable private Runnable mEndAction;

        private Builder(View view) {
            if (view == null) throw new IllegalArgumentException("View must not be null");
            mView = view;
            Arrays.fill(mVelocities, Float.NaN);
        }

        public Builder translationX(float value) { return put(TRANSLATION_X, value); }
        public Builder translationY(float value) { return put(TRANSLATION_Y, value); }
        public Builder translationZ(float value) { return put(TRANSLATION_Z, value); }
        public Builder scaleX(float value) { return put(SCALE_X, value); }
        public Builder scaleY(float value) { return put(SCALE_Y, value); }
        public Builder scale(float value) { return put(SCALE_X, value).put(SCALE_Y, value); }
        public Builder rotation(float value) { return put(ROTATION, value); }
        public Builder rotationX(float value) { return put(ROTATION_X, value); }
        public Builder rotationY(float value) { return put(ROTATION_Y, value); }
        public Builder x(float value) { return put(X, value); }
        public Builder y(float value) { return put(Y, value); }
        public Builder z(float value) { return put(Z, value); }
        public Builder alpha(float value) { return put(ALPHA, value); }

        public Builder velocity(int property, float velocity) {
            if (!Float.isNaN(velocity) && !Float.isFinite(velocity)) {
                throw new IllegalArgumentException("Invalid velocity: " + velocity);
            }
            int idx = findOrAdd(property, Float.NaN);
            mVelocities[idx] = velocity;
            return this;
        }

        public Builder startDelay(long startDelayMs) {
            if (startDelayMs < 0L) {
                throw new IllegalArgumentException("Negative start delay: " + startDelayMs);
            }
            mStartDelayMs = startDelayMs;
            return this;
        }

        public Builder withEndAction(@Nullable Runnable endAction) {
            mEndAction = endAction;
            return this;
        }

        public void spring(@NonNull Spring spec) {
            spring(spec.stiffness, spec.dampingRatio);
        }

        public void spring(float stiffness, float dampingRatio) {
            checkThread();
            if (mCount == 0) {
                if (mEndAction != null) mEndAction.run();
                return;
            }
            GroupEndTracker tracker = mEndAction != null
                    ? new GroupEndTracker(mCount, mEndAction) : null;
            boolean delayed = (long) (mStartDelayMs * ValueAnimator.getDurationScale()) > 0L;
            if (!delayed) notifyAnimationStart(mView);
            for (int i = 0; i < mCount; i++) {
                springInternal(mView, mProps[i], mTargets[i], stiffness, dampingRatio,
                        mVelocities[i], mStartDelayMs, tracker, delayed);
            }
        }

        public void tween(long durationMs, @Nullable TimeInterpolator interpolator) {
            checkThread();
            if (mCount == 0) {
                if (mEndAction != null) mEndAction.run();
                return;
            }
            GroupEndTracker tracker = mEndAction != null
                    ? new GroupEndTracker(mCount, mEndAction) : null;
            boolean delayed = (long) (mStartDelayMs * ValueAnimator.getDurationScale()) > 0L;
            if (!delayed) notifyAnimationStart(mView);
            for (int i = 0; i < mCount; i++) {
                tweenInternal(mView, mProps[i], mTargets[i], durationMs, mStartDelayMs,
                        interpolator, tracker, delayed);
            }
        }

        public void fling() {
            fling(DecayInterpolator.DEFAULT_FRICTION);
        }

        public void fling(float friction) {
            checkThread();
            if (mCount == 0) {
                if (mEndAction != null) mEndAction.run();
                return;
            }
            GroupEndTracker tracker = mEndAction != null
                    ? new GroupEndTracker(mCount, mEndAction) : null;
            boolean delayed = (long) (mStartDelayMs * ValueAnimator.getDurationScale()) > 0L;
            if (!delayed) notifyAnimationStart(mView);
            for (int i = 0; i < mCount; i++) {
                flingInternal(mView, mProps[i], mVelocities[i], friction,
                        Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, null, mStartDelayMs,
                        tracker, delayed);
            }
        }

        private Builder put(int property, float target) {
            if (!Float.isFinite(target)) {
                throw new IllegalArgumentException("Invalid target value: " + target);
            }
            int idx = findOrAdd(property, target);
            mProps[idx] = property;
            mTargets[idx] = target;
            return this;
        }

        private int findOrAdd(int property, float target) {
            if (property < TRANSLATION_X || property > ALPHA) {
                throw new IllegalArgumentException("Unsupported property " + property);
            }
            int alias = aliasProperty(property);
            for (int i = 0; i < mCount; i++) {
                if (mProps[i] == property || mProps[i] == alias) {
                    return i;
                }
            }
            int idx = mCount++;
            mProps[idx] = property;
            mTargets[idx] = target;
            mVelocities[idx] = Float.NaN;
            return idx;
        }
    }

    private interface EndCallback {
        void onDone(boolean completed);
    }

    private static final class GroupEndTracker implements EndCallback {
        private final Runnable mEndAction;
        private int mRemaining;
        private boolean mCancelled;

        GroupEndTracker(int count, Runnable endAction) {
            mRemaining = count;
            mEndAction = endAction;
        }

        @Override
        public void onDone(boolean completed) {
            if (!completed) mCancelled = true;
            if (--mRemaining == 0 && !mCancelled) {
                mEndAction.run();
            }
        }
    }

    private interface Curve {
        float velocityAtFraction(float fraction, long scaledDurationMillis);
    }

    private static final class SpringCurve implements Curve {
        private final SpringInterpolator mSpring;
        private final float mStart;
        private final float mTarget;

        SpringCurve(SpringInterpolator spring, float start, float target) {
            mSpring = spring;
            mStart = start;
            mTarget = target;
        }

        @Override
        public float velocityAtFraction(float fraction, long scaledDurationMillis) {
            if (scaledDurationMillis <= 0L) return 0f;
            double timeScale = mSpring.getDurationSeconds() * 1000.0 / scaledDurationMillis;
            return (float) ((mTarget - mStart)
                    * mSpring.velocityAt(fraction * mSpring.getDurationSeconds()) * timeScale);
        }
    }

    private static final class DecayCurve implements Curve {
        private final DecayInterpolator mDecay;
        private final float mStart;
        private final float mTarget;

        DecayCurve(DecayInterpolator decay, float start, float target) {
            mDecay = decay;
            mStart = start;
            mTarget = target;
        }

        @Override
        public float velocityAtFraction(float fraction, long scaledDurationMillis) {
            if (scaledDurationMillis <= 0L) return 0f;
            double timeScale = mDecay.getDurationSeconds() * 1000.0 / scaledDurationMillis;
            return (float) ((mTarget - mStart)
                    * mDecay.velocityAt(fraction * mDecay.getDurationSeconds()) * timeScale);
        }
    }

    private static final class InterpolatorCurve implements Curve {
        private final TimeInterpolator mInterpolator;
        private final float mStart;
        private final float mTarget;
        private final double mDurationSeconds;

        InterpolatorCurve(TimeInterpolator interpolator, float start, float target,
                double durationSeconds) {
            mInterpolator = interpolator;
            mStart = start;
            mTarget = target;
            mDurationSeconds = durationSeconds;
        }

        @Override
        public float velocityAtFraction(float fraction, long scaledDurationMillis) {
            if (scaledDurationMillis <= 0L || mDurationSeconds <= 0.0 || fraction >= 1f) {
                return 0f;
            }
            float eps = 1e-3f;
            float f0 = Math.max(0f, fraction - eps);
            float f1 = Math.min(1f, fraction + eps);
            if (f1 <= f0) return 0f;
            float dy = mInterpolator.getInterpolation(f1) - mInterpolator.getInterpolation(f0);
            double wallDurationSec = scaledDurationMillis / 1000.0;
            return (float) ((mTarget - mStart) * (dy / (f1 - f0)) / wallDurationSec);
        }
    }

    private static final class ImpulseCurve implements Curve {
        private final float mRest;
        private final double mOmega;
        private final double mDampingRatio;
        private final double mScaledVelocity;
        private final double mDurationSeconds;
        private final boolean mClampAlpha;

        ImpulseCurve(float rest, double omega, double dampingRatio, double scaledVelocity,
                double durationSeconds, boolean clampAlpha) {
            mRest = rest;
            mOmega = omega;
            mDampingRatio = dampingRatio;
            mScaledVelocity = scaledVelocity;
            mDurationSeconds = durationSeconds;
            mClampAlpha = clampAlpha;
        }

        float valueAtFraction(float fraction) {
            if (fraction <= 0f || fraction >= 1f) return mRest;
            double t = fraction * mDurationSeconds;
            float value = (float) (mRest + SpringInterpolator.impulseDisplacement(
                    mOmega, mDampingRatio, mScaledVelocity, t));
            return mClampAlpha ? Math.max(0f, Math.min(1f, value)) : value;
        }

        @Override
        public float velocityAtFraction(float fraction, long scaledDurationMillis) {
            if (scaledDurationMillis <= 0L || fraction >= 1f) return 0f;
            double t = Math.max(0.0, fraction) * mDurationSeconds;
            double timeScale = mDurationSeconds * 1000.0 / scaledDurationMillis;
            return (float) (SpringInterpolator.impulseVelocity(
                    mOmega, mDampingRatio, mScaledVelocity, t) * timeScale);
        }
    }

    private static final class Run implements View.OnAttachStateChangeListener {
        final Animator animator;
        final Curve curve;
        final long unscaledDurationMillis;
        final long scaledDurationMillis;
        final int property;
        boolean started;
        boolean replaced;

        Run(Animator animator, Curve curve, long unscaledDurationMillis, float durationScale,
                int property, boolean started) {
            this.animator = animator;
            this.curve = curve;
            this.unscaledDurationMillis = Math.max(1L, unscaledDurationMillis);
            this.scaledDurationMillis = Math.max(1L, (long) (this.unscaledDurationMillis
                    * durationScale));
            this.property = property;
            this.started = started;
        }

        float fraction() {
            if (!started) return 0f;
            if (animator instanceof ValueAnimator) {
                return Math.max(0f, Math.min(1f,
                        (float) ((ValueAnimator) animator).getCurrentPlayTime()
                                / unscaledDurationMillis));
            }
            float playTime = ((RenderNodeAnimator) animator).getLastRenderedPlayTime();
            return Math.max(0f, Math.min(1f, playTime / scaledDurationMillis));
        }

        float value(View view) {
            if (animator instanceof RenderNodeAnimator) {
                return ((RenderNodeAnimator) animator).getLastRenderedValue();
            }
            return get(view, property);
        }

        float velocity() {
            if (!started) return 0f;
            long duration = animator instanceof ValueAnimator
                    ? Math.max(1L, (long) (unscaledDurationMillis * ValueAnimator.getDurationScale()))
                    : scaledDurationMillis;
            return curve.velocityAtFraction(fraction(), duration);
        }

        @Override
        public void onViewAttachedToWindow(View view) {}

        @Override
        public void onViewDetachedFromWindow(View view) {
            if (!replaced) cancelRun(view, this);
        }
    }
}
