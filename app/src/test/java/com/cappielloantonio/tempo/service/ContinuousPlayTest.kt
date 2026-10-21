package com.cappielloantonio.tempo.service

import com.cappielloantonio.tempo.testing.TestTimeline
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When continuous play tops the queue up: only when nothing would play after the current track. */
class ContinuousPlayTest {

    // A queue of plain tracks, one period per window, as the player's timeline holds them
    private val queue = TestTimeline(3)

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
