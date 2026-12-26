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

package com.android.systemui.statusbar.notification.stack;

import android.content.res.Resources;
import android.util.ArrayMap;
import android.util.MathUtils;

import com.android.systemui.res.R;
import com.android.systemui.scene.shared.flag.SceneContainerFlag;
import com.android.systemui.statusbar.NotificationShelf;
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow;
import com.android.systemui.statusbar.notification.row.ExpandableView;

import java.util.ArrayList;

class LockscreenNotificationStack implements NotificationStackOccluders {
    static final int DEFAULT_ANCHOR_POSITION = 88;
    private static final int MIN_ANCHOR_POSITION = 10;
    private static final int MAX_ANCHOR_POSITION = 100;
    private static final int VISIBLE_CARDS = 3;
    private static final int MAX_PEEK_CARDS = VISIBLE_CARDS - 1;
    private static final float SCALE_STEP = 0.07f;
    private static final float BEHIND_DEPTH = 0.5f;
    private static final float CONTROLS_FADE_FRACTION = 0.6f;

    private final ArrayList<ExpandableNotificationRow> mRows = new ArrayList<>();
    private ExpandableNotificationRow mFrontRow;
    private final ArrayMap<ExpandableNotificationRow, ExpandableNotificationRow> mOccluders =
            new ArrayMap<>();
    private float[] mOffsets = new float[8];
    private float mFirstPeek;
    private float mNextPeek;
    private float mElevation;
    private float mBottomPadding;
    private float mListGap;
    private float mEdgeFade;
    private float mClockFadeDistance;
    private float mTopMargin;
    private float mTopInset;
    private int mAnchorPosition = DEFAULT_ANCHOR_POSITION;
    private float mAnchorBottom = -1f;
    private float mListBottom = -1f;
    private float mBottom;
    private float mScroll;
    private float mMaxScroll;
    private float mRestScroll;
    private float mClockEdge;
    private float mMediaBlock;
    private float mAmount;
    private float mControlsFade;
    private boolean mEnabled;
    private boolean mBottomAnchored;
    private boolean mHideNotificationsOnly;
    private boolean mExpanded;
    private boolean mPinnedToRest;
    private boolean mScrollActive;
    private boolean mApplied;

    LockscreenNotificationStack(Resources resources) {
        updateResources(resources);
    }

    void updateResources(Resources resources) {
        mFirstPeek = resources.getDimension(R.dimen.lockscreen_notification_stack_peek);
        mNextPeek = resources.getDimension(R.dimen.lockscreen_notification_stack_next_peek);
        mElevation = resources.getDimension(R.dimen.lockscreen_notification_stack_elevation);
        mBottomPadding = resources.getDimension(R.dimen.lockscreen_notification_bottom_padding);
        mListGap = resources.getDimension(R.dimen.notification_divider_height)
                + resources.getDimension(R.dimen.lockscreen_notification_stack_list_gap);
        mEdgeFade = Math.max(1f,
                resources.getDimension(R.dimen.lockscreen_notification_stack_edge_fade));
        mClockFadeDistance = Math.max(1f,
                resources.getDimension(R.dimen.lockscreen_notification_stack_clock_fade));
        mTopMargin = resources.getDimension(R.dimen.lockscreen_notification_stack_top_margin);
    }

    void setTopInset(float topInset) {
        mTopInset = topInset;
    }

    boolean setEnabled(boolean enabled) {
        if (mEnabled == enabled) {
            return false;
        }
        mEnabled = enabled;
        reset();
        return true;
    }

    boolean setAnchorPosition(int position) {
        position = Math.max(MIN_ANCHOR_POSITION, Math.min(MAX_ANCHOR_POSITION, position));
        if (mAnchorPosition == position) {
            return false;
        }
        mAnchorPosition = position;
        return true;
    }

    boolean setBottomAnchored(boolean bottomAnchored) {
        if (mBottomAnchored == bottomAnchored) {
            return false;
        }
        mBottomAnchored = bottomAnchored;
        return true;
    }

    boolean isBottomAnchored() {
        return mBottomAnchored;
    }

    boolean setHideNotificationsOnly(boolean hideNotificationsOnly) {
        if (mHideNotificationsOnly == hideNotificationsOnly) {
            return false;
        }
        mHideNotificationsOnly = hideNotificationsOnly;
        return true;
    }

    float getAvailableHeight(float defaultHeight, float screenHeight, float viewTop,
            float stackTop, float bottomInset) {
        mListBottom = stackTop + defaultHeight;
        if (!mBottomAnchored || screenHeight <= 0f) {
            mAnchorBottom = -1f;
            return defaultHeight;
        }
        // Like Now Playing, measure from the top of the full screen, independently of UDFPS.
        // At the lowest positions, leave room for the navigation area and screen edge.
        final float screenBottom = Math.min(screenHeight * mAnchorPosition / 100f,
                screenHeight - bottomInset - mBottomPadding);
        mAnchorBottom = Math.max(stackTop, screenBottom - viewTop);
        return mAnchorBottom - stackTop;
    }

    float getBottom() {
        return mBottom;
    }

    boolean isEnabled() {
        return mEnabled;
    }

    boolean isExpanded() {
        return mExpanded;
    }

    boolean isApplied() {
        return mApplied;
    }

    float getScroll() {
        return mScroll;
    }

    float getMaxScroll() {
        return mMaxScroll;
    }

    float getRestScroll() {
        return mRestScroll;
    }

    ExpandableNotificationRow getFrontRow() {
        return mFrontRow;
    }

    float getClockFade(float frontRowTop) {
        return mFrontRow == null ? 0f : mAmount * MathUtils.saturate(
                (mClockEdge - frontRowTop + mMediaBlock - 1f) / mClockFadeDistance);
    }

    float getControlsFade() {
        return mControlsFade;
    }

    boolean setExpanded(boolean expanded) {
        if (mExpanded == expanded || (expanded && !mApplied)) {
            return false;
        }
        mExpanded = expanded;
        mPinnedToRest = false;
        return true;
    }

    void setScroll(float scroll, boolean active) {
        mScroll = scroll;
        mScrollActive = active;
        if (active) {
            mPinnedToRest = false;
        }
    }

    void settle() {
        mScrollActive = false;
        mPinnedToRest = mExpanded && Math.abs(mScroll - mRestScroll) < 1f;
        if (!mExpanded) {
            mScroll = 0f;
        }
    }

    void reset() {
        collapseImmediately();
        mApplied = false;
        mBottom = 0f;
        mMaxScroll = 0f;
        mRestScroll = 0f;
        mFrontRow = null;
        mControlsFade = 0f;
        mRows.clear();
        mOccluders.clear();
    }

    private void collapseImmediately() {
        mExpanded = false;
        mPinnedToRest = false;
        mScrollActive = false;
        mScroll = 0f;
    }

    @Override
    public int getOccluderCount() {
        return mOccluders.size();
    }

    @Override
    public ExpandableNotificationRow getOccludedRowAt(int index) {
        return mOccluders.keyAt(index);
    }

    @Override
    public ExpandableNotificationRow getOccluderAt(int index) {
        return mOccluders.valueAt(index);
    }

    @Override
    public ExpandableNotificationRow getOccluder(ExpandableNotificationRow row) {
        return mOccluders.get(row);
    }

    private boolean isOnLockscreen(AmbientState ambientState) {
        return SceneContainerFlag.isEnabled()
                ? ambientState.isShowingStackOnLockscreen() : ambientState.isOnKeyguard();
    }

    void apply(StackScrollAlgorithm.StackScrollAlgorithmState algorithmState,
            AmbientState ambientState) {
        mApplied = false;
        mBottom = 0f;
        mFrontRow = null;
        mControlsFade = 0f;
        mRows.clear();
        mOccluders.clear();
        if (!isOnLockscreen(ambientState)
                || ambientState.isPulsing() || ambientState.isPulseExpanding()) {
            collapseImmediately();
            return;
        }
        if (ambientState.getDozeAmount() == 1f) {
            collapseImmediately();
        }

        final float amount = (1f - MathUtils.saturate(ambientState.getFractionToShade()))
                * (1f - MathUtils.saturate(ambientState.getDozeAmount()));
        if (amount == 0f) {
            return;
        }
        if (!mEnabled && !mBottomAnchored) {
            clearList();
            offsetByScroll(algorithmState, ambientState, amount);
            return;
        }

        NotificationShelf shelf = ambientState.getShelf();
        ExpandableViewState shelfState = shelf != null ? shelf.getViewState() : null;
        final boolean wasShowingShelf = shelfState != null && !shelfState.hidden;
        boolean hasExpandedGroup = false;
        ExpandableViewState mediaState = null;
        for (ExpandableView child : algorithmState.visibleChildren) {
            ExpandableViewState state = child.getViewState();
            final boolean includeShelfRow = !mHideNotificationsOnly && mEnabled && state.inShelf
                    && child instanceof ExpandableNotificationRow;
            if (!includeShelfRow && wasShowingShelf
                    && state.getYTranslation() >= shelfState.getYTranslation()) {
                state.setAlpha(0f);
            }
            if (state.gone || ((state.hidden || state.inShelf) && !includeShelfRow)
                    || state.getAlpha() == 0f) {
                continue;
            }
            if (child instanceof MediaContainerView) {
                if (!mRows.isEmpty()) {
                    return;
                }
                if (state.height > 0) {
                    mediaState = state;
                }
                continue;
            }
            if (mHideNotificationsOnly) {
                continue;
            }
            if (!(child instanceof ExpandableNotificationRow row)) {
                if (!mRows.isEmpty()) {
                    return;
                }
                continue;
            }
            if (row.isHeadsUpState() || row.isHeadsUpAnimatingAway() || row.showingPulsing()) {
                return;
            }
            if (!mExpanded && (row.isExpandAnimationRunning() || row.hasExpandingChild()
                    || row.areGutsExposed() || row.isUserLocked())) {
                return;
            }
            hasExpandedGroup |= row.areChildrenExpanded();
            mRows.add(row);
        }

        if (mRows.isEmpty()) {
            clearList();
            anchorWithoutRows(algorithmState, shelfState, mediaState,
                    !mHideNotificationsOnly && wasShowingShelf, amount);
            offsetByScroll(algorithmState, ambientState, amount);
            return;
        }
        if (mEnabled) {
            if (mRows.size() < 2) {
                clearList();
            } else if (hasExpandedGroup && !mExpanded && !mScrollActive) {
                mExpanded = true;
                mPinnedToRest = true;
            }
            applyDeck(ambientState, shelfState, wasShowingShelf, mediaState, amount);
        } else {
            clearList();
            applyAnchoredList(algorithmState, shelfState, wasShowingShelf, mediaState, amount);
            offsetByScroll(algorithmState, ambientState, amount);
        }
    }

    private void clearList() {
        mExpanded = false;
        mPinnedToRest = false;
        mMaxScroll = 0f;
        mRestScroll = 0f;
        if (!mScrollActive) {
            mScroll = 0f;
        }
    }

    private void offsetByScroll(StackScrollAlgorithm.StackScrollAlgorithmState algorithmState,
            AmbientState ambientState, float amount) {
        if (mScroll == 0f) {
            return;
        }
        final float offset = mScroll * amount;
        for (ExpandableView child : algorithmState.visibleChildren) {
            ExpandableViewState state = child.getViewState();
            state.setYTranslation(state.getYTranslation() - offset);
        }
        NotificationShelf shelf = ambientState.getShelf();
        if (shelf != null) {
            ExpandableViewState shelfState = shelf.getViewState();
            shelfState.setYTranslation(shelfState.getYTranslation() - offset);
        }
    }

    private void anchorWithoutRows(StackScrollAlgorithm.StackScrollAlgorithmState algorithmState,
            ExpandableViewState shelfState, ExpandableViewState mediaState, boolean showShelf,
            float amount) {
        if (!mBottomAnchored || (!showShelf && mediaState == null)) {
            return;
        }
        final float shelfBottom = showShelf
                ? shelfState.getYTranslation() + shelfState.height : 0f;
        final float mediaBottom = mediaState != null
                ? mediaState.getYTranslation() + mediaState.height : 0f;
        final float naturalBottom = Math.max(shelfBottom, mediaBottom);
        final float bottom = calculateBottom(naturalBottom);
        mBottom = MathUtils.lerp(naturalBottom, bottom, amount);
        if (mediaState != null) {
            final float mediaY = mediaState.getYTranslation();
            final float targetMediaY = mediaY + Math.max(0f, bottom - naturalBottom);
            mediaState.setYTranslation(MathUtils.lerp(mediaY, targetMediaY, amount));
        }
        updateShelf(algorithmState, shelfState, showShelf, naturalBottom, bottom, amount);
    }

    private void applyAnchoredList(StackScrollAlgorithm.StackScrollAlgorithmState algorithmState,
            ExpandableViewState shelfState, boolean showShelf, ExpandableViewState mediaState,
            float amount) {
        ExpandableViewState firstState = mRows.get(0).getViewState();
        ExpandableViewState lastState = mRows.get(mRows.size() - 1).getViewState();
        final float listTop = firstState.getYTranslation();
        final float listBottom = lastState.getYTranslation() + lastState.height;
        final float naturalBottom = showShelf
                ? shelfState.getYTranslation() + shelfState.height : listBottom;
        final float bottom = calculateBottom(naturalBottom);
        final float preferredShelfGap = showShelf
                ? Math.max(0f, shelfState.getYTranslation() - listBottom) : 0f;
        final float shelfHeight = showShelf ? shelfState.height + Math.min(preferredShelfGap,
                Math.max(0f, bottom - shelfState.height - listBottom)) : 0f;
        final float cardsBottom = bottom - shelfHeight;
        if (firstState.height <= 0 || cardsBottom < listTop + firstState.height) {
            return;
        }
        final float listOffset = Math.max(0f, cardsBottom - listBottom);
        mBottom = MathUtils.lerp(naturalBottom, bottom, amount);
        if (mediaState != null) {
            mediaState.setYTranslation(mediaState.getYTranslation() + listOffset * amount);
        }
        for (int i = 0; i < mRows.size(); i++) {
            ExpandableViewState state = mRows.get(i).getViewState();
            state.setYTranslation(state.getYTranslation() + listOffset * amount);
        }
        updateShelf(algorithmState, shelfState, showShelf, naturalBottom, bottom, amount);
    }

    private void applyDeck(AmbientState ambientState, ExpandableViewState shelfState,
            boolean wasShowingShelf, ExpandableViewState mediaState, float amount) {
        final int count = mRows.size();
        ExpandableViewState firstState = mRows.get(0).getViewState();
        final float listTop = firstState.getYTranslation();
        final int firstHeight = firstState.height;
        final boolean anchored = mBottomAnchored && mAnchorBottom >= 0f;
        if (firstHeight <= 0 || (!anchored && firstState.inShelf)) {
            return;
        }

        if (mOffsets.length < count) {
            mOffsets = new float[count * 2];
        }
        mOffsets[0] = 0f;
        for (int i = 1; i < count; i++) {
            mOffsets[i] = mOffsets[i - 1] + mListGap + mRows.get(i).getViewState().height;
        }

        final float naturalMediaY = mediaState != null ? mediaState.getYTranslation() : listTop;
        final float mediaBlock = mediaState != null
                ? Math.max(listTop - naturalMediaY, mediaState.height + mListGap) : 0f;
        final float fullPeek = peekAt(count - 1);
        final float deckTop;
        final float room;
        if (anchored) {
            deckTop = Math.max(listTop - firstHeight,
                    mAnchorBottom - firstHeight - fullPeek);
            room = 0f;
        } else {
            deckTop = listTop;
            room = Math.max(0f, mListBottom - fullPeek - listTop - firstHeight);
        }

        mMaxScroll = mOffsets[count - 1];
        final float firstStep = count > 1 ? mOffsets[1] : 0f;
        final float space = anchored
                ? deckTop - mediaBlock - mTopInset - mTopMargin : room;
        mRestScroll = Math.min(mMaxScroll, Math.max(firstStep, space));
        if (mPinnedToRest) {
            mScroll = mRestScroll;
        } else if (!mScrollActive) {
            mScroll = MathUtils.constrain(mScroll, 0f, mMaxScroll);
        }

        final float listScroll = Math.max(0f, mScroll);
        final float position = positionAt(listScroll, count);
        final float floor = deckTop + firstHeight - Math.min(0f, mScroll)
                + Math.min(listScroll, Math.min(room, mMaxScroll));
        final boolean collapsed = !mExpanded && mScroll <= 0.5f;
        final float topLimit = mTopInset + mTopMargin;
        final float baseZ = ambientState.getBaseZHeight();
        int previousHeight = 0;
        float firstTop = deckTop;
        for (int i = 0; i < count; i++) {
            ExpandableNotificationRow row = mRows.get(i);
            ExpandableViewState state = row.getViewState();
            final float depth = Math.max(0f, i - position);
            final float scale = 1f - Math.min(depth, MAX_PEEK_CARDS) * SCALE_STEP;
            final int height = depth > 0f && previousHeight > 0
                    ? Math.round(MathUtils.lerp(state.height,
                            Math.min(state.height, previousHeight), MathUtils.saturate(depth)))
                    : state.height;
            previousHeight = height;
            final float rowBottom = depth > 0f ? floor + peekAt(depth)
                    : floor + mOffsets[i] - listScroll;
            final float rowTop = rowBottom - height * scale;
            if (i == 0) {
                firstTop = rowTop;
            }
            final float targetY = rowTop - (height / 2) * (1f - scale);
            final float deckAlpha = MathUtils.saturate(VISIBLE_CARDS - depth)
                    * edgeAlpha(rowTop, topLimit);

            if (state.inShelf) {
                state.setAlpha(state.getAlpha() * amount);
            }
            state.inShelf = false;
            state.hidden = amount == 1f && deckAlpha <= 0f;
            state.setAlpha(state.getAlpha() * MathUtils.lerp(1f, deckAlpha, amount));
            state.setYTranslation(MathUtils.lerp(state.getYTranslation(), targetY, amount));
            state.height = Math.round(MathUtils.lerp(state.height, height, amount));
            state.setScaleX(MathUtils.lerp(1f, scale, amount));
            state.setScaleY(MathUtils.lerp(1f, scale, amount));
            state.lockscreenStackScaleApplied = true;
            state.lockscreenStackRoundness = amount;
            state.setZTranslation(MathUtils.lerp(state.getZTranslation(),
                    baseZ + (VISIBLE_CARDS - Math.min(depth, VISIBLE_CARDS)) * mElevation,
                    amount));
            if (amount == 1f && count > 1) {
                state.lockscreenStackIndex = collapsed || depth > BEHIND_DEPTH ? i : -1;
                if (depth > BEHIND_DEPTH) {
                    state.location = state.hidden
                            ? ExpandableViewState.LOCATION_BOTTOM_STACK_HIDDEN
                            : ExpandableViewState.LOCATION_BOTTOM_STACK_PEEKING;
                }
            }
            if (i > 0 && !state.hidden) {
                mOccluders.put(row, mRows.get(i - 1));
            }
        }

        if (mediaState != null) {
            final float mediaTop = firstTop - mediaBlock;
            mediaState.setYTranslation(MathUtils.lerp(naturalMediaY, mediaTop, amount));
            mediaState.setAlpha(mediaState.getAlpha()
                    * MathUtils.lerp(1f, edgeAlpha(mediaTop, topLimit), amount));
        }
        final float bottom = floor + fullPeek;
        float naturalBottom = bottom;
        if (shelfState != null) {
            final float shelfY = shelfState.getYTranslation();
            shelfState.setYTranslation(MathUtils.lerp(shelfY,
                    Math.max(shelfY, bottom + firstHeight), amount));
            if (wasShowingShelf) {
                naturalBottom = shelfY + shelfState.height;
                shelfState.setAlpha(shelfState.getAlpha() * (1f - amount));
                shelfState.hidden = amount == 1f;
            }
        }
        mBottom = MathUtils.lerp(naturalBottom, bottom, amount);
        mApplied = count > 1;
        final float restingTop = deckTop + firstHeight
                - Math.min(firstHeight, mRows.get(0).getCollapsedHeight());
        mFrontRow = mRows.get(0);
        mMediaBlock = mediaBlock;
        mClockEdge = Math.min(naturalMediaY, restingTop - mediaBlock);
        mAmount = amount;
        if (count > 1) {
            mControlsFade = amount * MathUtils.saturate(
                    mScroll / Math.max(1f, firstStep * CONTROLS_FADE_FRACTION));
        }
    }

    private float peekAt(float depth) {
        final float clamped = MathUtils.constrain(depth, 0f, MAX_PEEK_CARDS);
        return Math.min(clamped, 1f) * mFirstPeek + Math.max(0f, clamped - 1f) * mNextPeek;
    }

    private float edgeAlpha(float top, float limit) {
        return MathUtils.saturate(1f - (limit - top) / mEdgeFade);
    }

    private float positionAt(float scroll, int count) {
        if (count < 2) {
            return 0f;
        }
        for (int i = 1; i < count; i++) {
            if (scroll < mOffsets[i]) {
                return i - 1 + (scroll - mOffsets[i - 1]) / (mOffsets[i] - mOffsets[i - 1]);
            }
        }
        return count - 1;
    }

    private float calculateBottom(float naturalBottom) {
        if (!mBottomAnchored || mAnchorBottom < 0f) {
            return naturalBottom;
        }
        return Math.max(naturalBottom, mAnchorBottom);
    }

    private void updateShelf(StackScrollAlgorithm.StackScrollAlgorithmState algorithmState,
            ExpandableViewState shelfState, boolean showShelf, float naturalBottom,
            float bottom, float amount) {
        if (shelfState != null) {
            final float shelfY = shelfState.getYTranslation();
            final float targetShelfY = showShelf
                    ? bottom - shelfState.height : shelfY + bottom - naturalBottom;
            final float newShelfY = MathUtils.lerp(shelfY, targetShelfY, amount);
            shelfState.setYTranslation(newShelfY);
            for (ExpandableView child : algorithmState.visibleChildren) {
                ExpandableViewState state = child.getViewState();
                if (state.inShelf) {
                    state.setYTranslation(state.getYTranslation() + newShelfY - shelfY);
                }
            }
        }
    }
}
