package com.cappielloantonio.tempo.service

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When continuous play tops the queue up: only when nothing would play after the current track. */
class ContinuousPlayTest {

    // A queue of plain tracks, one period per window, as the player's timeline holds them
    private class QueueTimeline(private val count: Int) : Timeline() {
        override fun getWindowCount() = count

        override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window =
            window.set(windowIndex, null, null, C.TIME_UNSET, C.TIME_UNSET, C.TIME_UNSET,
                true, false, null, 0, C.TIME_UNSET, windowIndex, windowIndex, 0)

        override fun getPeriodCount() = count

        override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period =
            period.set(periodIndex, periodIndex, periodIndex, C.TIME_UNSET, 0)

        override fun getIndexOfPeriod(uid: Any) = (uid as? Int)?.takeIf { it in 0 until count } ?: C.INDEX_UNSET

        override fun getUidOfPeriod(periodIndex: Int): Any = periodIndex
    }

    private val queue = QueueTimeline(3)

    @Test
    fun theLastTrackWithRepeatOffTopsTheQueueUp() {
        assertTrue(MediaManager.needsContinuousPlay(queue, 2, Player.REPEAT_MODE_OFF, false))
    }

    @Test
    fun repeatAllNeverTopsTheQueueUp() {
        assertFalse(MediaManager.needsContinuousPlay(queue, 2, Player.REPEAT_MODE_ALL, false))
    }

    @Test
    fun repeatOneCountsAsOffBecauseTheButtonsStillMoveThroughTheQueue() {
        assertTrue(MediaManager.needsContinuousPlay(queue, 2, Player.REPEAT_MODE_ONE, false))
        assertFalse(MediaManager.needsContinuousPlay(queue, 1, Player.REPEAT_MODE_ONE, false))
    }

    @Test
    fun aTrackWithAnotherAfterItLeavesTheQueueAlone() {
        assertFalse(MediaManager.needsContinuousPlay(queue, 0, Player.REPEAT_MODE_OFF, false))
        assertFalse(MediaManager.needsContinuousPlay(queue, 1, Player.REPEAT_MODE_OFF, false))
    }

    @Test
    fun anEmptyQueueOrNoCurrentTrackLeavesItAlone() {
        assertFalse(MediaManager.needsContinuousPlay(Timeline.EMPTY, 0, Player.REPEAT_MODE_OFF, false))
        assertFalse(MediaManager.needsContinuousPlay(queue, C.INDEX_UNSET, Player.REPEAT_MODE_OFF, false))
        assertFalse(MediaManager.needsContinuousPlay(queue, 3, Player.REPEAT_MODE_OFF, false))
    }
}
