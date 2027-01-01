/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs;

public final class MiuiQsMotion {
    public static final float START_SCALE = 0.65f;
    public static final float VISIBILITY_THRESHOLD = 0.001f;
    private static final float REVEAL_TOP_START_SCALE = 0.842f;
    private static final float REVEAL_BOTTOM_START_SCALE = 0.39f;
    private static final float REVEAL_VERTICAL_TRAVEL = 0.29f;
    private static final float REVEAL_EXPANSION_SPAN = 0.75f;
    private static final float REVEAL_REVERSAL_THRESHOLD = 0.02f;
    private static final float SPEED_MULTIPLIER = 1.2f;
    private static final float PROGRESS_EPSILON = 0.0001f;

    private static final SpringParameters REVEAL_EXPANSION_SPRING =
            new SpringParameters(1f, 0.24f);
    private static final SpringParameters REVEAL_SHOW_ALPHA_SPRING =
            new SpringParameters(1f, 0.468f);
    private static final SpringParameters REVEAL_HIDE_ALPHA_SPRING =
            new SpringParameters(1f, 0.218f);

    private MiuiQsMotion() {}

    public static float distance(float centerX, float centerY, float cornerX, float headerY,
            float panelWidth, float panelHeight) {
        float size = Math.min(panelWidth, panelHeight);
        if (size <= 0f) return 0f;
        float x = (cornerX - centerX) / size;
        float y = (centerY - headerY) / size;
        return (float) Math.hypot(x, y);
    }

    public static float revealDepth(float centerY, float top, float screenHeight) {
        return screenHeight <= 0f ? 0f : clamp((centerY - top) / screenHeight);
    }

    public static float revealThreshold(float depth) {
        return clamp(depth) * REVEAL_EXPANSION_SPAN;
    }

    private static float startScale(float depth, boolean reveal) {
        return reveal
                ? lerp(clamp(depth), REVEAL_TOP_START_SCALE, REVEAL_BOTTOM_START_SCALE)
                : START_SCALE;
    }

    public static float translationX(float center, float origin, float progress, float depth,
            boolean reveal) {
        return (origin - center) * (1f - startScale(depth, reveal)) * (1f - progress);
    }

    public static float translationY(float center, float origin, float progress, boolean reveal) {
        return (origin - center) * (reveal ? REVEAL_VERTICAL_TRAVEL : 1f - START_SCALE)
                * (1f - progress);
    }

    public static float scale(float progress, float depth, boolean reveal) {
        return lerp(reveal ? progress : clamp(progress), startScale(depth, reveal), 1f);
    }

    public static float inversePosition(float position, float center, float translation,
            float scale) {
        return center + (position - translation - center) / scale;
    }

    public static long showDelayMillis(float distance) {
        return (long) (Math.max(0f, distance) * 100f / SPEED_MULTIPLIER);
    }

    public static SpringParameters revealExpansionSpring() {
        return REVEAL_EXPANSION_SPRING;
    }

    public static SpringParameters horizontalSpring(float distance, boolean showing,
            boolean reveal) {
        if (reveal) {
            return showing
                    ? new SpringParameters(0.85f, lerp(distance, 0.244f, 0.665f))
                    : new SpringParameters(1f, lerp(distance, 0.223f, 0.613f));
        }
        return new SpringParameters(lerp(distance, 0.8f, 0.95f),
                lerp(distance, 0.3f, 0.55f));
    }

    public static SpringParameters verticalSpring(float distance, boolean showing,
            boolean reveal) {
        if (reveal) {
            return showing
                    ? new SpringParameters(0.91f, lerp(distance, 0.214f, 0.546f))
                    : new SpringParameters(1f, lerp(distance, 0.094f, 0.393f));
        }
        return new SpringParameters(lerp(distance, 0.6f, 0.95f),
                lerp(distance, 0.35f, 0.45f));
    }

    public static SpringParameters appearanceSpring(float distance, boolean showing,
            boolean reveal) {
        if (reveal) return showing ? REVEAL_SHOW_ALPHA_SPRING : REVEAL_HIDE_ALPHA_SPRING;
        return showing
                ? new SpringParameters(lerp(distance, 0.8f, 0.95f),
                        lerp(distance, 0.4f, 0.6f))
                : new SpringParameters(lerp(distance, 0.8f, 0.9f),
                        lerp(distance, 0.25f, 0.2f));
    }

    public static float itemTarget(boolean closed, boolean fullyExpanded, boolean showing,
            boolean active, boolean selectedPage, boolean swiping) {
        if (closed) return 0f;
        if (swiping || !selectedPage) return 1f;
        if (!active) return fullyExpanded ? 1f : 0f;
        return showing ? 1f : 0f;
    }

    public static float clamp(float progress) {
        return Math.max(0f, Math.min(1f, progress));
    }

    private static float lerp(float progress, float start, float end) {
        return start + (end - start) * progress;
    }

    public static final class SpringParameters {
        public final float dampingRatio;
        public final float stiffness;

        private SpringParameters(float dampingRatio, float response) {
            this.dampingRatio = dampingRatio;
            double omega = 2d * Math.PI / Math.max(0.01f, response / SPEED_MULTIPLIER);
            stiffness = (float) (omega * omega);
        }
    }

    public static final class Appearance {
        private float mLastProgress;
        private boolean mShowing;
        private boolean mWasVisible;

        public boolean update(float progress, boolean visible, boolean swiping, boolean reveal) {
            float expansion = clamp(progress);
            float threshold = reveal ? REVEAL_REVERSAL_THRESHOLD : PROGRESS_EPSILON;
            boolean wasShowing = mShowing;
            if (!visible || expansion <= 0f) {
                mShowing = false;
            } else if (swiping || !mWasVisible || expansion >= 1f
                    || expansion > mLastProgress + threshold) {
                mShowing = true;
            } else if (expansion < mLastProgress - threshold) {
                mShowing = false;
            }
            if (!reveal || mShowing != wasShowing) {
                mLastProgress = expansion;
            } else {
                mLastProgress = mShowing ? Math.max(mLastProgress, expansion)
                        : Math.min(mLastProgress, expansion);
            }
            mWasVisible = visible;
            return mShowing;
        }
    }
}
