package com.cappielloantonio.tempo.service

import androidx.media3.common.C
import com.cappielloantonio.tempo.testing.TestTimeline
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShuffleOrdersTest {
    @Test
    fun thePlayOrderFollowsTheShuffleOrder() {
        assertArrayEquals(intArrayOf(2, 0, 1), ShuffleOrders.playOrder(TestTimeline(3, intArrayOf(2, 0, 1))))
    }

    @Test
    fun withoutShuffleThePlayOrderIsTheTimeline() {
        assertArrayEquals(intArrayOf(0, 1, 2), ShuffleOrders.playOrder(TestTimeline(3)))
    }

    @Test
    fun aWalkThatMissesWindowsIsNoOrder() {
        val broken = object : TestTimeline(3, intArrayOf(1, 2, 0)) {
            override fun getNextWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean) =
                if (windowIndex == 2) C.INDEX_UNSET else super.getNextWindowIndex(windowIndex, repeatMode, shuffleModeEnabled)
        }

        assertNull(ShuffleOrders.playOrder(broken))
    }

    @Test
    fun aWalkThatLoopsIsNoOrder() {
        val looping = object : TestTimeline(3) {
            override fun getNextWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean) =
                if (windowIndex == 1) 0 else super.getNextWindowIndex(windowIndex, repeatMode, shuffleModeEnabled)
        }

        assertNull(ShuffleOrders.playOrder(looping))
    }

    @Test
    fun anOrderSurvivesEncoding() {
        assertArrayEquals(intArrayOf(3, 1, 0, 2), ShuffleOrders.decode(ShuffleOrders.encode(intArrayOf(3, 1, 0, 2)), 4))
    }

    @Test
    fun anOrderForAnotherCountIsThrownAway() {
        assertNull(ShuffleOrders.decode("1,0,2", 2))
    }

    @Test
    fun aRepeatedMissingOrGarbledIndexIsThrownAway() {
        assertNull(ShuffleOrders.decode("0,0,1", 3))
        assertNull(ShuffleOrders.decode("0,1,3", 3))
        assertNull(ShuffleOrders.decode("a,b", 2))
        assertNull(ShuffleOrders.decode(null, 2))
        assertArrayEquals(intArrayOf(), ShuffleOrders.decode("", 0))
    }

    @Test
    fun anOrderIsValidOnlyAsAPermutation() {
        assertTrue(ShuffleOrders.isValid(intArrayOf(1, 0), 2))
        assertFalse(ShuffleOrders.isValid(intArrayOf(1, 1), 2))
        assertFalse(ShuffleOrders.isValid(intArrayOf(0, -1), 2))
    }
}
