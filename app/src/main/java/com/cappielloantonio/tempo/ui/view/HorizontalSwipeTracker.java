package com.cappielloantonio.tempo.ui.view;

import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * Tells a sideways swipe from an upright drag and a tap, for the player's cover and lyrics pages
 * (CoverSwipeLayout, TrackSwipeLayout: code health UI-B7). A move past the touch slop that goes
 * sideways first makes the gesture a swipe, and the parent is asked to leave it alone; one that goes
 * upright first leaves it to whatever is around or inside (the player sheet, the lyrics' scrolling).
 *
 * <p>One velocity tracker per gesture, recycled when the gesture ends or a new one starts: the cover
 * used to obtain a new one on every touch without recycling the last one.
 */
final class HorizontalSwipeTracker {
    private final View view;
    private final int touchSlop;

    private float downX;
    private float downY;
    private boolean swiping;
    private boolean leftToOthers;
    private VelocityTracker velocityTracker;

    HorizontalSwipeTracker(View view) {
        this.view = view;
        this.touchSlop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
    }

    /** A finger went down: a new gesture. */
    void start(MotionEvent event) {
        downX = event.getX();
        downY = event.getY();
        swiping = false;
        leftToOthers = false;
        if (velocityTracker != null) velocityTracker.recycle();
        velocityTracker = VelocityTracker.obtain();
        velocityTracker.addMovement(event);
    }

    /** A move (or the lift): decides the gesture once it passes the slop. True while it is a swipe. */
    boolean follow(MotionEvent event) {
        if (velocityTracker != null) velocityTracker.addMovement(event);
        float dx = event.getX() - downX;
        float dy = event.getY() - downY;

        if (!swiping && !leftToOthers) {
            if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy)) {
                swiping = true;
                // Measured from where the swipe began, so the view doesn't jump by the slop
                downX += Math.signum(dx) * touchSlop;
                if (view.getParent() != null) view.getParent().requestDisallowInterceptTouchEvent(true);
            } else if (Math.abs(dy) > touchSlop) {
                leftToOthers = true;
            }
        }
        return swiping;
    }

    boolean isSwiping() {
        return swiping;
    }

    /** The gesture went upright first: it isn't this view's. */
    boolean isLeftToOthers() {
        return leftToOthers;
    }

    /** How far the swipe has gone sideways, from where it began. */
    float dx(MotionEvent event) {
        return event.getX() - downX;
    }

    /** Whether the finger stayed within the slop of where it went down: a tap. */
    boolean isTap(MotionEvent event) {
        return !swiping && !leftToOthers
                && Math.abs(event.getX() - downX) <= touchSlop
                && Math.abs(event.getY() - downY) <= touchSlop;
    }

    /** Sideways speed in pixels per second, 0 without a gesture. */
    float velocityX() {
        if (velocityTracker == null) return 0;
        velocityTracker.computeCurrentVelocity(1000);
        return velocityTracker.getXVelocity();
    }

    /** The gesture is over (lift, cancel, detach): the tracker goes back to the pool. */
    void end() {
        swiping = false;
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }
}
