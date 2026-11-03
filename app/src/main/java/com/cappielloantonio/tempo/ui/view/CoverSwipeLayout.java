package com.cappielloantonio.tempo.ui.view;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.util.CoverSwipe;

/**
 * The player's cover, which a sideways swipe turns to the next or previous track in the queue:
 * the cover follows the finger, the other track's cover slides in beside it, and the track
 * changes when the finger lets go far enough (or fast enough) that way (as in Tempus #454).
 *
 * <p>It holds two covers, its first two children: the one showing and the one that slides in.
 * After a swipe they swap roles, so the cover that slid in stays as it is. Vertical drags are left
 * to the player sheet and taps to this view's click listener.
 */
public class CoverSwipeLayout extends FrameLayout {
    public interface Callback {
        // Whether there is a track that way (CoverSwipe.NEXT or CoverSwipe.PREVIOUS)
        boolean hasTrack(int direction);

        // Loads the cover of the track that way into the cover that slides in
        void loadCover(int direction, @NonNull ImageView cover);

        // A swipe landed on the track that way
        void onSwiped(int direction);
    }

    private static final long SETTLE_DURATION_MS = 220;
    private static final float GAP_DP = 16;
    private static final float FLING_VELOCITY_DP = 600; // per second
    private static final float MIN_SCALE = 0.92f;

    private final HorizontalSwipeTracker swipe;
    private final float gap;
    private final float flingVelocity;

    private ImageView current;
    private ImageView incoming;
    private Callback callback;

    private float offset;
    private int incomingDirection = CoverSwipe.NONE;
    private ValueAnimator settleAnimator;

    public CoverSwipeLayout(@NonNull Context context) {
        this(context, null);
    }

    public CoverSwipeLayout(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        float density = context.getResources().getDisplayMetrics().density;
        swipe = new HorizontalSwipeTracker(this);
        gap = GAP_DP * density;
        flingVelocity = FLING_VELOCITY_DP * density;
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        current = (ImageView) getChildAt(0);
        incoming = (ImageView) getChildAt(1);
        incoming.setVisibility(View.INVISIBLE);
    }

    public void setCallback(@Nullable Callback callback) {
        this.callback = callback;
        if (callback == null) cancelSettle();
    }

    // The cover showing now, which the track's cover is loaded into
    @NonNull
    public ImageView getCurrentCover() {
        return current;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (callback == null) return super.onTouchEvent(event);

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // A new touch finishes a swipe still settling, so a quick second one starts afresh
                if (settleAnimator != null) settleAnimator.end();
                // The last gesture's tracker, if it never ended, is recycled first (UI-B7)
                swipe.start(event);
                return true;

            case MotionEvent.ACTION_MOVE:
                follow(event);
                return true;

            case MotionEvent.ACTION_UP: {
                // The lift counts as the last move: a quick flick can arrive with no move in
                // between (a busy phone), and it is still a swipe, not a tap
                follow(event);
                if (swipe.isSwiping()) {
                    settle(CoverSwipe.settle(offset, swipe.velocityX(), getWidth(), flingVelocity,
                            callback.hasTrack(CoverSwipe.NEXT), callback.hasTrack(CoverSwipe.PREVIOUS)));
                } else if (swipe.isTap(event)) {
                    performClick();
                }
                endGesture();
                return true;
            }

            case MotionEvent.ACTION_CANCEL:
                if (swipe.isSwiping()) settle(CoverSwipe.NONE);
                endGesture();
                return true;

            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelSettle();
        endGesture();
        super.onDetachedFromWindow();
    }

    // A sideways drag moves the cover after the finger; an upright one is left to the player sheet
    private void follow(MotionEvent event) {
        if (swipe.follow(event)) applyOffset(dragOffset(swipe.dx(event)));
    }

    // Towards a track that isn't there the cover only gives a little, to show it can't go
    private float dragOffset(float dx) {
        int direction = CoverSwipe.directionOf(dx);
        if (direction != CoverSwipe.NONE && !callback.hasTrack(direction)) {
            return dx * CoverSwipe.EDGE_RESISTANCE;
        }
        return dx;
    }

    private void applyOffset(float newOffset) {
        offset = newOffset;
        float distance = getWidth() + gap;
        float progress = distance > 0 ? Math.min(1f, Math.abs(offset) / distance) : 0f;

        current.setTranslationX(offset);
        setScale(current, 1f - (1f - MIN_SCALE) * progress);

        int direction = CoverSwipe.directionOf(offset);
        if (direction == CoverSwipe.NONE || callback == null || !callback.hasTrack(direction)) {
            incoming.setVisibility(View.INVISIBLE);
            return;
        }

        if (incomingDirection != direction) {
            incomingDirection = direction;
            callback.loadCover(direction, incoming);
        }
        incoming.setVisibility(View.VISIBLE);
        incoming.setTranslationX(offset - Math.signum(offset) * distance);
        setScale(incoming, MIN_SCALE + (1f - MIN_SCALE) * progress);
    }

    // Leftwards is the next track, so landing on it moves the cover off to the left
    private void settle(int landing) {
        float target = landing == CoverSwipe.NONE ? 0f : -landing * (getWidth() + gap);

        settleAnimator = ValueAnimator.ofFloat(offset, target);
        settleAnimator.setDuration(SETTLE_DURATION_MS);
        settleAnimator.setInterpolator(new DecelerateInterpolator());
        settleAnimator.addUpdateListener(animation -> applyOffset((float) animation.getAnimatedValue()));
        settleAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                settleAnimator = null;
                if (landing != CoverSwipe.NONE) {
                    ImageView landed = incoming;
                    incoming = current;
                    current = landed;
                }
                resetCovers();
                if (landing != CoverSwipe.NONE && callback != null) callback.onSwiped(landing);
            }
        });
        settleAnimator.start();
    }

    // Puts the covers back without changing the track, for a swipe that can't finish
    private void cancelSettle() {
        if (settleAnimator == null) return;
        settleAnimator.removeAllListeners();
        settleAnimator.removeAllUpdateListeners();
        settleAnimator.cancel();
        settleAnimator = null;
        resetCovers();
    }

    private void resetCovers() {
        offset = 0f;
        incomingDirection = CoverSwipe.NONE;
        current.setTranslationX(0f);
        setScale(current, 1f);
        current.setVisibility(View.VISIBLE);
        incoming.setTranslationX(0f);
        setScale(incoming, 1f);
        incoming.setVisibility(View.INVISIBLE);
    }

    private void endGesture() {
        swipe.end();
    }

    private static void setScale(View view, float scale) {
        view.setScaleX(scale);
        view.setScaleY(scale);
    }
}
