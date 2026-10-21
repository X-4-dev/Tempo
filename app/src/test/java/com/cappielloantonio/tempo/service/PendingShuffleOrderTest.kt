package com.cappielloantonio.tempo.service

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingShuffleOrderTest {
    private val pending = PendingShuffleOrder(timeoutMs = 1_000)

    @Test
    fun anOrderIsAppliedOnceItsSongsAreOnThePlayer() {
        pending.offer(listOf("a", "b"), intArrayOf(1, 0), 0)

        assertNull(pending.take(listOf("x"), 10))
        assertArrayEquals(intArrayOf(1, 0), pending.take(listOf("a", "b"), 20))
        assertFalse(pending.hasPending())
    }

    @Test
    fun anOrderWaitsWhileTheOldQueueIsStillThereEvenWithTheSameLength() {
        pending.offer(listOf("a", "b"), intArrayOf(1, 0), 0)

        assertNull(pending.take(listOf("x", "y"), 1))
        assertTrue(pending.hasPending())
    }

    @Test
    fun aNewerOrderReplacesAnOlderOne() {
        pending.offer(listOf("a", "b"), intArrayOf(1, 0), 0)
        pending.offer(listOf("c", "d", "e"), intArrayOf(2, 0, 1), 5)

        assertNull(pending.take(listOf("a", "b"), 6))
        assertArrayEquals(intArrayOf(2, 0, 1), pending.take(listOf("c", "d", "e"), 7))
    }

    @Test
    fun anOrderThatNeverMatchesExpires() {
        pending.offer(listOf("a", "b"), intArrayOf(1, 0), 0)

        assertNull(pending.take(listOf("x"), 1_001))
        assertFalse(pending.hasPending())
    }

    @Test
    fun anOrderMatchingJustBeforeItsTimeoutIsApplied() {
        pending.offer(listOf("a", "b"), intArrayOf(1, 0), 0)

        assertArrayEquals(intArrayOf(1, 0), pending.take(listOf("a", "b"), 1_000))
    }

    @Test
    fun anInvalidOrderForMatchingSongsIsDropped() {
        pending.offer(listOf("a", "b"), intArrayOf(0, 0), 0)

        assertNull(pending.take(listOf("a", "b"), 1))
        assertFalse(pending.hasPending())
    }
}
