package com.cappielloantonio.tempo.service

import androidx.core.os.bundleOf
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.cappielloantonio.tempo.testing.TestTimeline
import com.cappielloantonio.tempo.util.Constants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.lang.ref.WeakReference
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
class QueueStateTest {
    // A plain proxy, not a mock: Mockito keeps what a stub returns, which would hold the timeline
    private fun shuffledPlayer(timeline: Timeline): Player {
        val song = MediaMetadata.Builder().setExtras(bundleOf("type" to Constants.MEDIA_TYPE_MUSIC)).build()
        return Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            when (method.name) {
                "getMediaItemCount" -> timeline.windowCount
                "getMediaMetadata" -> song
                "getShuffleModeEnabled" -> true
                "getCurrentTimeline" -> timeline
                "getCurrentPosition" -> 0L
                "getRepeatMode" -> Player.REPEAT_MODE_OFF
                else -> null
            }
        } as Player
    }

    @Test
    fun theShuffleOrderIsReadFromEachNewTimeline() {
        assertEquals("2,0,1", QueueState.of(shuffledPlayer(TestTimeline(3, intArrayOf(2, 0, 1))), 1)?.shuffleOrder)
        assertEquals("1,0", QueueState.of(shuffledPlayer(TestTimeline(2, intArrayOf(1, 0))), 1)?.shuffleOrder)
    }

    @Test
    fun theLastTimelineIsNotKeptAlive() {
        // v1 review PB-13: the cache held the last timeline, with every item on it, for the life
        // of the process
        val gone = readOnce()

        repeat(50) {
            if (gone.get() == null) return
            System.gc()
            Thread.sleep(20)
        }
        assertNull("the cached timeline is still reachable", gone.get())
    }

    // In its own frame, so no local variable keeps the timeline or the player
    private fun readOnce(): WeakReference<Timeline> {
        val timeline = TestTimeline(3, intArrayOf(2, 0, 1))
        QueueState.of(shuffledPlayer(timeline), 1)
        return WeakReference(timeline)
    }
}
