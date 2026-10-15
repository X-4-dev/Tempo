package com.cappielloantonio.tempo.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.util.CoverSwipe;

/**
 * A page of the player (the lyrics) that a sideways swipe turns to the next or previous track,
 * as the cover does: leftwards is the next track, rightwards the previous one. The page only
 * leans a little after the finger, as there is no other track's page to slide in.
 *
 * <p>Only a drag that goes sideways first is taken; an upright one is left to the scrolling
 * inside and taps to the views under the finger.
 */
public class TrackSwipeLayout extends FrameLayout {
    public interface Callback {
        // Whether there is a track that way (CoverSwipe.NEXT or CoverSwipe.PREVIOUS)
        boolean hasTrack(int direction);

        // A swipe landed on the track that way
        void onSwiped(int direction);
    }

    private static final long SETTLE_DURATION_MS = 180;
    private static final float FLING_VELOCITY_DP = 600; // per second
    private static final float LEAN = 0.25f;

    private final int touchSlop;
    private final float flingVelocity;

    private Callback callback;

    private float downX;
    private float downY;
    private boolean dragging;
    private boolean leftToContent;
    private VelocityTracker velocityTracker;
    private ValueAnimator settleAnimator;

    public TrackSwipeLayout(@NonNull Context context) {
        this(context, null);
    }

    public TrackSwipeLayout(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        flingVelocity = FLING_VELOCITY_DP * context.getResources().getDisplayMetrics().density;
    }

    public void setCallback(@Nullable Callback callback) {
        this.callback = callback;
        if (callback == null) {
            cancelSettle();
            endGesture();
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (callback == null) return false;

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelSettle();
                downX = event.getX();
                downY = event.getY();
                dragging = false;
                leftToContent = false;
                if (velocityTracker != null) velocityTracker.recycle();
                velocityTracker = VelocityTracker.obtain();
                velocityTracker.addMovement(event);
                return false;

            case MotionEvent.ACTION_MOVE:
                follow(event);
                return dragging;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                endGesture();
                return false;

            default:
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (callback == null) return super.onTouchEvent(event);

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // Nothing under the finger took the touch: onInterceptTouchEvent has already
                // started watching it, so the rest comes here
                return true;

            case MotionEvent.ACTION_MOVE:
                follow(event);
                return true;

            case MotionEvent.ACTION_UP: {
                follow(event);
                if (dragging) {
                    float velocityX = 0;
                    if (velocityTracker != null) {
                        velocityTracker.computeCurrentVelocity(1000);
                        velocityX = velocityTracker.getXVelocity();
                    }
                    int landing = CoverSwipe.settle(event.getX() - downX, velocityX, getWidth(), flingVelocity,
                            callback.hasTrack(CoverSwipe.NEXT), callback.hasTrack(CoverSwipe.PREVIOUS));
                    if (landing != CoverSwipe.NONE) callback.onSwiped(landing);
                }
                settleBack();
                endGesture();
                return true;
            }

            case MotionEvent.ACTION_CANCEL:
                settleBack();
                endGesture();
                return true;

            default:
                return true;
        }
    }

    // The page itself has nothing to click; taps go to the views inside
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

    // A sideways move past the slop makes the gesture a swipe; an upright one first leaves it to
    // the content (the lyrics' scrolling)
    private void follow(MotionEvent event) {
        if (velocityTracker != null) velocityTracker.addMovement(event);
        float dx = event.getX() - downX;
        float dy = event.getY() - downY;

        if (!dragging && !leftToContent) {
            if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy)) {
                dragging = true;
                // Measured from where the swipe began, so the page doesn't jump by the slop
                downX += Math.signum(dx) * touchSlop;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            } else if (Math.abs(dy) > touchSlop) {
                leftToContent = true;
            }
        }

        if (dragging) lean(event.getX() - downX);
    }

    // The page leans after the finger, less towards a track that isn't there
    private void lean(float dx) {
        int direction = CoverSwipe.directionOf(dx);
        float lean = dx * LEAN;
        if (direction != CoverSwipe.NONE && !callback.hasTrack(direction)) lean *= CoverSwipe.EDGE_RESISTANCE;
        setContentTranslation(lean);
    }

    private void settleBack() {
        View content = getChildAt(0);
        if (content == null || content.getTranslationX() == 0f) return;

        settleAnimator = ValueAnimator.ofFloat(content.getTranslationX(), 0f);
        settleAnimator.setDuration(SETTLE_DURATION_MS);
        settleAnimator.setInterpolator(new DecelerateInterpolator());
        settleAnimator.addUpdateListener(animation -> setContentTranslation((float) animation.getAnimatedValue()));
        settleAnimator.start();
    }

    private void cancelSettle() {
        if (settleAnimator == null) return;
        settleAnimator.removeAllUpdateListeners();
        settleAnimator.cancel();
        settleAnimator = null;
        setContentTranslation(0f);
    }

    private void setContentTranslation(float translation) {
        View content = getChildAt(0);
        if (content != null) content.setTranslationX(translation);
    }

    private void endGesture() {
        dragging = false;
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }
}
