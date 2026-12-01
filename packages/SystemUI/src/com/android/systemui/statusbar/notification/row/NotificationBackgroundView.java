/*
 * Copyright (C) 2014 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.row;

import static com.android.systemui.util.ColorUtilKt.hexColorString;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.axion.blur.AxBlurBackgroundRenderer;
import com.android.axion.blur.AxBlurColors;
import com.android.axion.blur.model.AxBackdropBlurSettingsSpec;
import com.android.internal.util.ContrastColorUtil;
import com.android.systemui.Dumpable;
import com.android.systemui.common.shared.colors.SurfaceEffectColors;
import com.android.systemui.common.ui.drawable.CosTileBorderDrawable;
import com.android.systemui.qs.panels.ui.compose.LunarisQsRimPainter;
import com.android.systemui.qs.panels.ui.compose.LunarisQsTileBackgroundGradient;
import com.android.systemui.res.R;
import com.android.systemui.statusbar.notification.shared.NotificationAddXOnHoverToDismiss;
import com.android.systemui.util.DrawableDumpKt;

import java.io.PrintWriter;
import java.util.Arrays;
import java.util.Objects;

/**
 * A view that can be used for both the dimmed and normal background of an notification.
 */
public class NotificationBackgroundView extends View implements Dumpable,
        ExpandableNotificationRow.DismissButtonTargetVisibilityListener {

    private final AxBlurBackgroundRenderer mAxBlurRenderer;
    private final Object mAxBlurKey = new Object();
    private final Rect mBackgroundBounds = new Rect();
    @Nullable private Rect mDismissCutoutBounds;
    @Nullable private Path mDismissCutoutPath;
    private final CosTileBorderDrawable mCosTileBorder;
    private boolean mCosTileBackgroundEnabled;
    private final boolean mDontModifyCorners;
    private Drawable mBackground;
    private GradientDrawable mSolidFill;
    @Nullable private LunarisQsTileBackgroundGradient mTileGradient;
    @Nullable private NotificationTileGradientDrawable mGradientFill;
    @Nullable private LunarisQsRimPainter mTileRim;
    @Nullable private float[] mTileRimOutlineRadii;
    private int mClipTopAmount;
    private int mTopOverlap;
    private int mBottomOverlap;
    private int mClipBottomAmount;
    private int mTintColor;
    @Nullable private Integer mRippleColor;
    private final float[] mCornerRadii = new float[8];
    private final float[] mFocusOverlayCornerRadii = new float[8];
    private float mFocusOverlayStroke = 0;
    private boolean mBottomIsRounded;
    private boolean mBottomAmountClips = true;
    private int mActualHeight = -1;
    private int mActualWidth = -1;
    private boolean mExpandAnimationRunning;
    private int mExpandAnimationWidth = -1;
    private int mExpandAnimationHeight = -1;
    private int mDrawableAlpha = 255;
    private final ColorStateList mLightColoredStatefulColors;
    private final ColorStateList mDarkColoredStatefulColors;
    private int mNormalColor;
    private final int convexR = 9;
    private final int concaveR = 22;
    private boolean mAxBlurEnabled;
    private int mAxBlurOverlayColor;
    private float mTransientBlurFraction = 1f;

    // True only if the dismiss button is visible.
    private boolean mDrawDismissButtonCutout = false;

    private boolean mIsBlurSupported = false;

    public NotificationBackgroundView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mCosTileBorder = new CosTileBorderDrawable(getResources().getDisplayMetrics().density);
        mAxBlurRenderer = new AxBlurBackgroundRenderer(this, AxBackdropBlurSettingsSpec.system(),
                false);
        mAxBlurOverlayColor = AxBlurColors.surfaceBrightTint(getContext());
        mDontModifyCorners = getResources().getBoolean(R.bool.config_clipNotificationsToOutline);
        mLightColoredStatefulColors = getResources().getColorStateList(
                R.color.notification_state_color_light);
        mDarkColoredStatefulColors = getResources().getColorStateList(
                R.color.notification_state_color_dark);

        boolean useAltColor = NotificationRowSettingsCache.get(context).isAlternateColorEnabled();

        if (mIsBlurSupported) {
            mNormalColor = useAltColor
                    ? SurfaceEffectColors.surfaceEffect2(getContext())
                    : SurfaceEffectColors.surfaceEffect1(getContext());
        } else {
            mNormalColor = mContext.getColor(
                    com.android.internal.R.color.materialColorSurfaceBright);
        }

        mFocusOverlayStroke = getResources().getDimension(R.dimen.notification_focus_stroke_width);
    }

    /** Sets whether blur/translucency is supported for notification rows. */
    public void setIsBlurSupported(boolean isBlurSupported) {
        if (mIsBlurSupported != isBlurSupported) {
            mIsBlurSupported = isBlurSupported;
            setStatefulColors();
            invalidate();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateAxBlurOverlayColor();
        mAxBlurRenderer.onAttachedToWindow();
    }

    @Override
    protected void onDetachedFromWindow() {
        mAxBlurRenderer.onDetachedFromWindow();
        super.onDetachedFromWindow();
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        mAxBlurRenderer.onVisibilityAggregated(isVisible);
    }

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        mCosTileBorder.setDensity(getResources().getDisplayMetrics().density);
        updateAxBlurOverlayColor();
    }

    @Override
    public void onTargetVisibilityChanged(boolean targetVisible) {
        if (NotificationAddXOnHoverToDismiss.isUnexpectedlyInLegacyMode()) {
            return;
        }

        if (mDrawDismissButtonCutout != targetVisible) {
            mDrawDismissButtonCutout = targetVisible;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float clipTop = Math.max(mClipTopAmount, mTopOverlap);
        int clipBottomAmount = Math.max(mClipBottomAmount, mBottomOverlap);
        if (clipTop + clipBottomAmount < getActualHeight() || mExpandAnimationRunning) {
            canvas.save();
            if (!mExpandAnimationRunning) {
                canvas.clipRect(0, clipTop, getWidth(),
                        getActualHeight() - clipBottomAmount);
            }

            if (!NotificationAddXOnHoverToDismiss.isEnabled()) {
                draw(canvas, mBackground);
                canvas.restore();
                return;
            }

            Rect backgroundBounds = null;
            if (mBackground != null || mDrawDismissButtonCutout) {
                backgroundBounds = calculateBackgroundBounds();
            }

            Path cutout = mDrawDismissButtonCutout
                    ? calculateDismissButtonCutoutPath(backgroundBounds) : null;
            if (cutout != null) {
                canvas.clipPath(cutout);
            }

            if (mBackground != null) {
                boolean drewAxBlur = drawAxBlurBackground(canvas, backgroundBounds);
                if (shouldDrawFallbackBackground(drewAxBlur)) {
                    mBackground.setBounds(backgroundBounds);
                    mBackground.draw(canvas);
                }
                drawCosTileBorder(canvas, backgroundBounds);
                drawTileRim(canvas, backgroundBounds, cutout);
            }

            canvas.restore();
        }
    }

    private Path calculateDismissButtonCutoutPath(Rect backgroundBounds) {
        // TODO(b/365585705): Adapt to RTL after the UX design is finalized.

        NotificationAddXOnHoverToDismiss.isUnexpectedlyInLegacyMode();

        if (mDismissCutoutPath == null) {
            mDismissCutoutPath = new Path();
            mDismissCutoutBounds = new Rect();
        } else if (mDismissCutoutBounds.equals(backgroundBounds)) {
            return mDismissCutoutPath;
        }
        mDismissCutoutBounds.set(backgroundBounds);
        Path path = mDismissCutoutPath;
        path.rewind();

        final int left = backgroundBounds.left;
        final int right = backgroundBounds.right;
        final int top = backgroundBounds.top;
        final int bottom = backgroundBounds.bottom;

        // Generate the path clockwise from the left-top corner.
        path.moveTo(left, top);
        path.lineTo(right - 2 * convexR - concaveR, top);
        path.quadTo(right - convexR - concaveR, top, right - convexR - concaveR,
                top + convexR);
        path.quadTo(right - convexR - concaveR, top + convexR + concaveR, right - convexR,
                top + convexR + concaveR);
        path.quadTo(right, top + convexR + concaveR, right, top + 2 * convexR + concaveR);
        path.lineTo(right, bottom);
        path.lineTo(left, bottom);
        path.close();

        return path;
    }

    private Rect calculateBackgroundBounds() {
        NotificationAddXOnHoverToDismiss.isUnexpectedlyInLegacyMode();

        int top = 0;
        int bottom = getActualHeight();
        if (mBottomIsRounded
                && mBottomAmountClips
                && !mExpandAnimationRunning) {
            bottom -= Math.max(mClipBottomAmount, mBottomOverlap);
        }
        final boolean alignedToRight = isAlignedToRight();
        final int width = getWidth();
        final int actualWidth = getActualWidth();

        int left = alignedToRight ? width - actualWidth : 0;
        int right = alignedToRight ? width : actualWidth;

        if (mExpandAnimationRunning) {
            // Horizontally center this background view inside of the container
            left = (int) ((width - actualWidth) / 2.0f);
            right = (int) (left + actualWidth);
        }

        return new Rect(left, top, right, bottom);
    }

    /**
     * @return Whether the background view should be right-aligned. This only matters if the
     * actualWidth is different than the full (measured) width. In other words, this is used to
     * define the short-shelf alignment.
     */
    protected boolean isAlignedToRight() {
        return isLayoutRtl();
    }

    private void draw(Canvas canvas, Drawable drawable) {
        NotificationAddXOnHoverToDismiss.assertInLegacyMode();

        if (drawable != null) {
            int top = 0;
            int bottom = getActualHeight();
            if (mBottomIsRounded
                    && mBottomAmountClips
                    && !mExpandAnimationRunning) {
                bottom -= Math.max(mClipBottomAmount, mBottomOverlap);
            }

            final boolean alignedToRight = isAlignedToRight();
            final int width = getWidth();
            final int actualWidth = getActualWidth();

            int left = alignedToRight ? width - actualWidth : 0;
            int right = alignedToRight ? width : actualWidth;

            if (mExpandAnimationRunning) {
                // Horizontally center this background view inside of the container
                left = (int) ((width - actualWidth) / 2.0f);
                right = (int) (left + actualWidth);
            }
            mBackgroundBounds.set(left, top, right, bottom);
            boolean drewAxBlur = drawAxBlurBackground(canvas, mBackgroundBounds);
            if (shouldDrawFallbackBackground(drewAxBlur)) {
                drawable.setBounds(left, top, right, bottom);
                drawable.draw(canvas);
            } else if (mTransientBlurFraction < 1f && mAxBlurEnabled) {
                int savedAlpha = drawable.getAlpha();
                int fallbackAlpha = Math.round(savedAlpha * (1f - mTransientBlurFraction) * 0.72f);
                if (fallbackAlpha > 0) {
                    drawable.setBounds(left, top, right, bottom);
                    drawable.setAlpha(fallbackAlpha);
                    drawable.draw(canvas);
                    drawable.setAlpha(savedAlpha);
                }
            }
            drawCosTileBorder(canvas, mBackgroundBounds);
            drawTileRim(canvas, mBackgroundBounds, null);
        }
    }

    private void drawTileRim(Canvas canvas, Rect bounds, @Nullable Path cutout) {
        if (mTileRim == null || mCosTileBackgroundEnabled || bounds.isEmpty()) return;
        float[] radii = mTileRimOutlineRadii != null && !mExpandAnimationRunning
                ? mTileRimOutlineRadii : mCornerRadii;
        mTileRim.draw(canvas, bounds.left, bounds.top, bounds.width(), bounds.height(), radii,
                getResources().getDisplayMetrics().density, mBackground.getAlpha() / 255f, cutout);
    }

    void setTileRimOutlineRadius(float radius) {
        if (!mDontModifyCorners || mTileRim == null) return;
        if (mTileRimOutlineRadii == null) {
            mTileRimOutlineRadii = new float[8];
        } else if (mTileRimOutlineRadii[0] == radius) {
            return;
        }
        Arrays.fill(mTileRimOutlineRadii, radius);
        invalidate();
    }

    private void drawCosTileBorder(Canvas canvas, Rect bounds) {
        if (!mCosTileBackgroundEnabled || bounds.isEmpty()) {
            return;
        }
        mCosTileBorder.setBounds(bounds);
        mCosTileBorder.setAlpha(mBackground.getAlpha());
        mCosTileBorder.draw(canvas);
    }

    public void setCosTileBackgroundEnabled(boolean enabled) {
        if (mCosTileBackgroundEnabled != enabled) {
            mCosTileBackgroundEnabled = enabled;
            if (mTileGradient != null) updateBaseFill();
            invalidate();
        }
    }

    void setTileBackgroundGradient(@Nullable LunarisQsTileBackgroundGradient gradient,
            boolean useTileAppearance) {
        LunarisQsTileBackgroundGradient applied = useTileAppearance ? gradient : null;
        if (mTileGradient == applied) return;
        if (mGradientFill != null && applied != null && applied.getEnabled()
                && !mGradientFill.getGradient().getBrush().equals(applied.getBrush())) {
            mGradientFill = null;
        }
        var previousRim = mTileGradient != null ? mTileGradient.getRim() : null;
        var nextRim = applied != null ? applied.getRim() : null;
        mTileGradient = applied;
        if (!Objects.equals(previousRim, nextRim)) {
            mTileRim = nextRim != null ? new LunarisQsRimPainter(nextRim) : null;
            if (mTileRim == null) mTileRimOutlineRadii = null;
        }
        updateBaseFill();
        invalidate();
    }

    private void updateBaseFill() {
        if (!(mBackground instanceof LayerDrawable layers)) return;
        Drawable next = mSolidFill;
        if (mTileGradient != null && mTileGradient.getEnabled() && !mCosTileBackgroundEnabled) {
            if (mGradientFill == null) {
                mGradientFill = new NotificationTileGradientDrawable(mTileGradient, mSolidFill);
                mGradientFill.getPaint().setAntiAlias(!mExpandAnimationRunning);
            }
            next = mGradientFill;
        }
        Drawable previous = layers.getDrawable(0);
        if (previous != next) {
            next.setAlpha(previous.getAlpha());
            layers.setDrawable(0, next);
            invalidate();
        }
    }

    protected boolean drawAxBlurBackground(Canvas canvas, Rect bounds) {
        return drawAxBlurBackground(canvas, bounds, mAxBlurKey, mCornerRadii);
    }

    /** Draw a separately bounded blur surface, such as an individual compact shelf icon. */
    protected boolean drawAxBlurBackground(Canvas canvas, Rect bounds, Object key,
            float[] cornerRadii) {
        if (!mAxBlurEnabled
                || !(mBackground instanceof LayerDrawable)
                || bounds == null
                || bounds.isEmpty()) {
            return false;
        }

        final int baseAlpha = mBackground.getAlpha();
        final int effectiveAlpha = mTransientBlurFraction < 1f
                ? Math.round(baseAlpha * mTransientBlurFraction)
                : baseAlpha;
        if (mTransientBlurFraction < 1f) {
            mAxBlurRenderer.setSurfaceAlpha(effectiveAlpha);
            if (effectiveAlpha <= 1) {
                mAxBlurRenderer.clear();
                return false;
            }
        }
        mBackground.setBounds(bounds);
        return mAxBlurRenderer.draw(
                canvas,
                key,
                bounds.left,
                bounds.top,
                bounds.right,
                bounds.bottom,
                cornerRadii,
                mAxBlurOverlayColor,
                effectiveAlpha);
    }

    private boolean shouldDrawFallbackBackground(boolean drewAxBlur) {
        return !drewAxBlur && (!mAxBlurEnabled || !mAxBlurRenderer.isCrossWindowBlurActive());
    }

    @Override
    protected boolean verifyDrawable(Drawable who) {
        return super.verifyDrawable(who)
                || who == mBackground
                || mAxBlurRenderer.verifyDrawable(who);
    }

    @Override
    protected void drawableStateChanged() {
        setState(getDrawableState());
    }

    @Override
    public void drawableHotspotChanged(float x, float y) {
        if (mBackground != null) {
            mBackground.setHotspot(x, y);
        }
    }

    /**
     * Stateful colors are colors that will overlay on the notification original color when one of
     * hover states, pressed states or other similar states is activated.
     */
    private void setStatefulColors() {
        if (mTintColor != mNormalColor) {
            ColorStateList newColor = ContrastColorUtil.isColorDark(mTintColor)
                    ? mDarkColoredStatefulColors : mLightColoredStatefulColors;
            ((GradientDrawable) getStatefulBackgroundLayer().mutate()).setColor(newColor);
        }
    }

    /**
     * Sets a background drawable. As we need to change our bounds independently of layout, we need
     * the notion of a background independently of the regular View background..
     */
    public void setCustomBackground(Drawable background) {
        int alpha = mTileGradient != null && mTileGradient.getEnabled() && mBackground != null
                ? mBackground.getAlpha() : 255;
        if (mBackground != null) {
            mBackground.setCallback(null);
            unscheduleDrawable(mBackground);
        }
        mBackground = background;
        mRippleColor = null;
        mBackground.mutate();
        if (mBackground != null) {
            mBackground.setCallback(this);
            mSolidFill = (GradientDrawable) getBaseBackgroundLayer();
            mGradientFill = null;
            if (mTileGradient != null) updateBaseFill();
            if (alpha != 255) mBackground.setAlpha(alpha);
            setTint(mTintColor);
        }
        if (mBackground instanceof RippleDrawable) {
            ((RippleDrawable) mBackground).setForceSoftware(true);
        }
        updateBackgroundRadii();
        invalidate();
    }

    public void setCustomBackground(int drawableResId) {
        final Drawable d = mContext.getDrawable(drawableResId);
        setCustomBackground(d);
    }

    public void setAxBlurEnabled(boolean enabled) {
        if (mAxBlurEnabled == enabled) {
            return;
        }
        mAxBlurEnabled = enabled;
        mAxBlurRenderer.setEnabled(enabled);
        if (!enabled) {
            mAxBlurRenderer.clear();
        } else {
            final int baseAlpha = mBackground != null ? mBackground.getAlpha() : mDrawableAlpha;
            final int effectiveAlpha = mTransientBlurFraction < 1f
                    ? Math.round(baseAlpha * mTransientBlurFraction)
                    : 255;
            mAxBlurRenderer.setSurfaceAlpha(effectiveAlpha);
            if (mTransientBlurFraction < 1f && effectiveAlpha <= 1) {
                mAxBlurRenderer.clear();
            }
        }
        invalidate();
    }

    public void setTransientBlurFraction(float fraction) {
        final float clamped = Math.max(0f, Math.min(1f, fraction));
        if (Math.abs(mTransientBlurFraction - clamped) < 0.005f
                && !((clamped == 0f || clamped == 1f) && mTransientBlurFraction != clamped)) {
            return;
        }
        mTransientBlurFraction = clamped;
        final int baseAlpha = mBackground != null ? mBackground.getAlpha() : mDrawableAlpha;
        final int effectiveAlpha = clamped < 1f ? Math.round(baseAlpha * clamped) : 255;
        mAxBlurRenderer.setSurfaceAlpha(effectiveAlpha);
        if (clamped < 1f && effectiveAlpha <= 1) {
            mAxBlurRenderer.clear();
        }
        if (mAxBlurEnabled) {
            invalidate();
        }
    }

    private void updateAxBlurOverlayColor() {
        mAxBlurOverlayColor = AxBlurColors.surfaceBrightTint(getContext());
        invalidate();
    }

    public Drawable getBaseBackgroundLayer() {
        return ((LayerDrawable) mBackground).getDrawable(0);
    }

    private Drawable getStatefulBackgroundLayer() {
        return ((LayerDrawable) mBackground).getDrawable(1);
    }

    public void setTint(int tintColor) {
        if (mIsBlurSupported || mCosTileBackgroundEnabled) {
            mSolidFill.setColor(tintColor);
        } else {
            mSolidFill.setTintMode(PorterDuff.Mode.SRC_ATOP);
            mSolidFill.setTint(tintColor);
        }
        mTintColor = tintColor;
        setStatefulColors();
        invalidate();
    }

    public void setActualHeight(int actualHeight) {
        if (mExpandAnimationRunning) {
            return;
        }
        mActualHeight = actualHeight;
        invalidate();
    }

    private int getActualHeight() {
        if (mExpandAnimationRunning && mExpandAnimationHeight > -1) {
            return mExpandAnimationHeight;
        } else if (mActualHeight > -1) {
            return mActualHeight;
        }
        return getHeight();
    }

    public void setActualWidth(int actualWidth) {
        mActualWidth = actualWidth;
    }

    private int getActualWidth() {
        if (mExpandAnimationRunning && mExpandAnimationWidth > -1) {
            return mExpandAnimationWidth;
        } else if (mActualWidth > -1) {
            return mActualWidth;
        }
        return getWidth();
    }

    public void setClipTopAmount(int clipTopAmount) {
        mClipTopAmount = clipTopAmount;
        invalidate();
    }

    /**
     * Sets the overlap on the top of the view with other views. As a result we should clip the
     * background and content such that no overlap is visible anymore.
     * This is related to setClipTopAmount, however it is a separate way to clip which is usually
     * then combined with the clipTopAmount to take the maximum.
     */
    public void setTopOverlap(int topOverlap) {
        mTopOverlap = topOverlap;
        invalidate();
    }

    /**
     * Sets the overlap on the bottom of the view with other views. As a result we should clip the
     * background and content such that no overlap is visible anymore.
     * This is related to setClipBottomAmount, however it is a separate way to clip which is usually
     * then combined with the clipBottomAmount to take the maximum.
     */
    public void setBottomOverlap(int bottomOverlap) {
        mBottomOverlap = bottomOverlap;
        invalidate();
    }

    public void setClipBottomAmount(int clipBottomAmount) {
        mClipBottomAmount = clipBottomAmount;
        invalidate();
    }

    @Override
    public boolean hasOverlappingRendering() {

        // Prevents this view from creating a layer when alpha is animating.
        return false;
    }

    public void setState(int[] drawableState) {
        if (mBackground != null && mBackground.isStateful()) {
            mBackground.setState(drawableState);
        }
    }

    public void setRippleColor(int color) {
        if (mBackground instanceof RippleDrawable) {
            RippleDrawable ripple = (RippleDrawable) mBackground;
            ripple.setColor(ColorStateList.valueOf(color));
            mRippleColor = color;
        } else {
            mRippleColor = null;
        }
    }

    public void setDrawableAlpha(int drawableAlpha) {
        mDrawableAlpha = drawableAlpha;
        if (mExpandAnimationRunning) {
            return;
        }
        mBackground.setAlpha(drawableAlpha);
    }

    /**
     * Sets the current top and bottom radius for this background.
     */
    public void setRadius(float topRoundness, float bottomRoundness) {
        if (topRoundness == mCornerRadii[0] && bottomRoundness == mCornerRadii[4]) {
            return;
        }
        mBottomIsRounded = bottomRoundness != 0.0f;
        mCornerRadii[0] = topRoundness;
        mCornerRadii[1] = topRoundness;
        mCornerRadii[2] = topRoundness;
        mCornerRadii[3] = topRoundness;
        mCornerRadii[4] = bottomRoundness;
        mCornerRadii[5] = bottomRoundness;
        mCornerRadii[6] = bottomRoundness;
        mCornerRadii[7] = bottomRoundness;
        updateBackgroundRadii();
    }

    public void setBottomAmountClips(boolean clips) {
        if (clips != mBottomAmountClips) {
            mBottomAmountClips = clips;
            invalidate();
        }
    }

    private void updateBackgroundRadii() {
        if (mDontModifyCorners) {
            mCosTileBorder.setCornerRadius(
                    getResources().getDimension(R.dimen.notification_shadow_radius));
            return;
        }
        mCosTileBorder.setCornerRadii(mCornerRadii);
        if (mBackground instanceof LayerDrawable layerDrawable) {
            mSolidFill.setCornerRadii(mCornerRadii);
            if (mGradientFill != null) mGradientFill.setCornerRadii(mCornerRadii);
            int numberOfLayers = layerDrawable.getNumberOfLayers();
            for (int i = 1; i < numberOfLayers; i++) {
                GradientDrawable gradientDrawable = (GradientDrawable) layerDrawable.getDrawable(i);
                gradientDrawable.setCornerRadii(mCornerRadii);
            }
            updateFocusOverlayRadii(layerDrawable);
        }
    }

    private void updateFocusOverlayRadii(LayerDrawable background) {
        GradientDrawable overlay =
                (GradientDrawable) background.findDrawableByLayerId(
                        R.id.notification_focus_overlay);
        if (overlay == null) {
            Log.w("NotificationBackgroundView", "Focus overlay not found in LayerDrawable");
            return;
        }
        for (int i = 0; i < mCornerRadii.length; i++) {
            // in theory subtracting mFocusOverlayStroke/2 should be enough but notification
            // background is still peeking a bit from below - probably due to antialiasing or
            // overlay uneven scaling. So let's subtract full mFocusOverlayStroke to make sure the
            // radius is a bit smaller and covers background corners fully
            mFocusOverlayCornerRadii[i] = Math.max(0, mCornerRadii[i] - mFocusOverlayStroke);
        }
        overlay.setCornerRadii(mFocusOverlayCornerRadii);
    }

    /** Set the current expand animation size. */
    public void setExpandAnimationSize(int width, int height) {
        mExpandAnimationHeight = height;
        mExpandAnimationWidth = width;
        invalidate();
    }

    public void setExpandAnimationRunning(boolean running) {
        mExpandAnimationRunning = running;
        if (mSolidFill != null) {
            // Speed optimization: disable AA if transfer mode is not SRC_OVER. AA is not easy to
            // spot during animation anyways.
            mSolidFill.setAntiAlias(!running);
            if (mGradientFill != null) mGradientFill.getPaint().setAntiAlias(!running);
        }
        if (!mExpandAnimationRunning) {
            setDrawableAlpha(mDrawableAlpha);
        }
        invalidate();
    }

    @Override
    public void dump(PrintWriter pw, @NonNull String[] args) {
        pw.println("mDontModifyCorners: " + mDontModifyCorners);
        pw.println("mClipTopAmount: " + mClipTopAmount);
        pw.println("mClipBottomAmount: " + mClipBottomAmount);
        pw.println("mTopOverlap: " + mTopOverlap);
        pw.println("mBottomOverlap: " + mBottomOverlap);
        pw.println("mCornerRadii: " + Arrays.toString(mCornerRadii));
        pw.println("mBottomIsRounded: " + mBottomIsRounded);
        pw.println("mBottomAmountClips: " + mBottomAmountClips);
        pw.println("mActualWidth: " + mActualWidth);
        pw.println("mActualHeight: " + mActualHeight);
        pw.println("mTintColor: " + hexColorString(mTintColor));
        pw.println("mCosTileBackgroundEnabled: " + mCosTileBackgroundEnabled);
        pw.println("mRippleColor: " + hexColorString(mRippleColor));
        pw.println("mBackground: " + DrawableDumpKt.dumpToString(mBackground));
    }

    /** create a concise dump of this view's colors */
    public String toDumpString() {
        return "<NotificationBackgroundView"
                + " tintColor=" + hexColorString(mTintColor)
                + " rippleColor=" + hexColorString(mRippleColor)
                + " bgColor=" + DrawableDumpKt.getSolidColor(mBackground)
                + ">";

    }
}
