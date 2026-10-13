package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Test

class CoverSwipeTest {

    private val width = 1000
    private val fling = 600f

    private fun settle(dx: Float, velocityX: Float = 0f, hasNext: Boolean = true, hasPrevious: Boolean = true) =
        CoverSwipe.settle(dx, velocityX, width, fling, hasNext, hasPrevious)

    @Test
    fun leftwardsIsTheNextTrackAndRightwardsThePrevious() {
        assertEquals(CoverSwipe.NEXT, CoverSwipe.directionOf(-1f))
        assertEquals(CoverSwipe.PREVIOUS, CoverSwipe.directionOf(1f))
        assertEquals(CoverSwipe.NONE, CoverSwipe.directionOf(0f))
    }

    @Test
    fun aLongEnoughDragChangesTheTrackEvenWhenItEndsSlowly() {
        assertEquals(CoverSwipe.NEXT, settle(-300f))
        assertEquals(CoverSwipe.PREVIOUS, settle(300f))
    }

    @Test
    fun aShortSlowDragGoesBack() {
        assertEquals(CoverSwipe.NONE, settle(-299f))
        assertEquals(CoverSwipe.NONE, settle(299f, velocityX = 599f))
    }

    @Test
    fun aShortFlingThatWayChangesTheTrack() {
        assertEquals(CoverSwipe.NEXT, settle(-50f, velocityX = -600f))
        assertEquals(CoverSwipe.PREVIOUS, settle(50f, velocityX = 600f))
    }

    @Test
    fun aFlingBackAgainstTheDragCancelsIt() {
        assertEquals(CoverSwipe.NONE, settle(-800f, velocityX = 600f))
        assertEquals(CoverSwipe.NONE, settle(800f, velocityX = -600f))
    }

    @Test
    fun thereIsNoLandingOnATrackThatIsNotThere() {
        assertEquals(CoverSwipe.NONE, settle(-800f, velocityX = -2000f, hasNext = false))
        assertEquals(CoverSwipe.NONE, settle(800f, velocityX = 2000f, hasPrevious = false))
        // The other way is unaffected
        assertEquals(CoverSwipe.PREVIOUS, settle(800f, hasNext = false))
    }

    @Test
    fun noDragOrNoWidthGoesNowhere() {
        assertEquals(CoverSwipe.NONE, settle(0f, velocityX = -2000f))
        assertEquals(CoverSwipe.NONE, CoverSwipe.settle(-800f, 0f, 0, fling, true, true))
    }
}
