package com.cappielloantonio.tempo.util;

// What a sideways swipe on the player's cover does: leftwards is the next track, rightwards the
// previous one, like turning pages
public final class CoverSwipe {
    public static final int PREVIOUS = -1;
    public static final int NONE = 0;
    public static final int NEXT = 1;

    // A drag past this share of the cover's width changes the track, however slowly it ends
    static final float DISTANCE_FRACTION = 0.3f;

    // How far the cover follows a drag towards a track that isn't there
    public static final float EDGE_RESISTANCE = 0.2f;

    private CoverSwipe() {
    }

    // The direction a movement of dx pixels (negative: leftwards) points to
    public static int directionOf(float dx) {
        if (dx < 0) return NEXT;
        if (dx > 0) return PREVIOUS;
        return NONE;
    }

    // Where a drag of dx pixels lands when the finger lifts at velocityX: on the track it moved
    // towards if it went far enough or was flung that way, otherwise back where it started. A
    // fling back against the drag cancels it, and there is no landing on a track that isn't there.
    public static int settle(float dx, float velocityX, int width, float flingVelocity, boolean hasNext, boolean hasPrevious) {
        int direction = directionOf(dx);
        if (direction == NONE || width <= 0) return NONE;
        if (direction == NEXT ? !hasNext : !hasPrevious) return NONE;

        boolean flung = Math.abs(velocityX) >= flingVelocity;
        if (flung && directionOf(velocityX) == -direction) return NONE;
        if (flung && directionOf(velocityX) == direction) return direction;

        return Math.abs(dx) >= width * DISTANCE_FRACTION ? direction : NONE;
    }
}
