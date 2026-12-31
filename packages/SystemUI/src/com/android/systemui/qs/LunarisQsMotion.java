/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs;

public final class LunarisQsMotion {
    private LunarisQsMotion() {}

    public static float entranceAlpha(float expansion, float depth) {
        float delay = 0.04f + 0.14f * clamp(depth);
        return smoothStep((expansion - delay) / 0.62f);
    }

    public static float entranceTranslation(float expansion, float depth) {
        float remaining = 1f - clamp(expansion);
        return -(56f + 32f * clamp(depth)) * remaining * remaining;
    }

    public static float entranceScale(float expansion) {
        float remaining = 1f - clamp(expansion);
        return 1f - 0.06f * remaining * remaining;
    }

    public static final float PANEL_SWIPE_MAX_OVERSCROLL = 0.5f;
    public static final float PANEL_SWIPE_OVERSCROLL_SHIFT = 0f;

    /** Touch height as a fraction of the screen, set when a panel swipe starts. */
    public static volatile float sPanelSwipeTouchDepth = 0.5f;

    public static float panelSwipeAlpha(float progress) {
        return smoothStep(progress / 0.25f);
    }

    public static float panelRowOffset(float progress, boolean fromQs, float depth, float width) {
        float p = clamp(progress);
        float direction = fromQs ? 1f : -1f;
        return direction * Math.max(0f, width) * 0.22f * clamp(depth) * 4f * p * (1f - p);
    }

    public static float panelTileSwipeDepth(
            int row, int totalRows) {
        return clamp((row + 1f) / (Math.max(1, totalRows) + 1f));
    }

    public static float panelLagAtDepth(float midLag, float tailLag, float depth) {
        float distance = clamp(Math.abs(depth - sPanelSwipeTouchDepth));
        return midLag + (tailLag - midLag) * distance;
    }

    public static float panelTileLagOffset(
            float midLag, float tailLag, float overscroll,
            float depth, float width) {
        float safeWidth = Math.max(0f, width);
        return (panelLagAtDepth(midLag, tailLag, depth) - overscroll) * safeWidth;
    }

    /** 0 at rest, eases towards 1 as a row lags or overshoots. Smooth through zero. */
    public static float panelJellyStretch(
            float midLag, float tailLag, float overscroll, float depth) {
        if (midLag == 0f && tailLag == 0f && overscroll == 0f) return 0f;
        float d = panelLagAtDepth(midLag, tailLag, depth) - overscroll;
        return d * d / (d * d + 0.008f);
    }

    public static float panelJellyScaleX(float stretch) {
        return 1f + 0.05f * stretch;
    }

    public static float panelJellyScaleY(float stretch) {
        return 1f - 0.035f * stretch;
    }

    public static float panelSwipeOverscrollDrag(float rawOverscroll) {
        float x = Math.abs(rawOverscroll) * 0.55f / PANEL_SWIPE_MAX_OVERSCROLL;
        return Math.copySign(PANEL_SWIPE_MAX_OVERSCROLL * (1f - 1f / (x + 1f)), rawOverscroll);
    }

    public static float panelSwipeUnresisted(float progress) {
        float c = clamp(progress);
        float over = Math.min(Math.abs(progress - c), PANEL_SWIPE_MAX_OVERSCROLL * 0.95f);
        float raw = over * PANEL_SWIPE_MAX_OVERSCROLL
                / (0.55f * (PANEL_SWIPE_MAX_OVERSCROLL - over));
        return c + Math.copySign(raw, progress - c);
    }

    public static long settleDuration(float distance, float velocity) {
        float duration = Math.abs(velocity) > 0.01f
                ? 2500f * Math.abs(distance / velocity)
                : 360f * (float) Math.sqrt(Math.abs(distance));
        return Math.round(Math.max(180f, Math.min(420f, duration)));
    }

    public static float settleInterpolation(float fraction, float initialSlope) {
        float t = clamp(fraction);
        float slope = Math.max(0f, Math.min(3f, initialSlope));
        return t * t * (3f - 2f * t) + slope * t * (1f - t) * (1f - t);
    }

    private static float smoothStep(float fraction) {
        float t = clamp(fraction);
        return t * t * (3f - 2f * t);
    }

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
