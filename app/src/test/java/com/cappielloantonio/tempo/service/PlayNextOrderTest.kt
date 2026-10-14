package com.cappielloantonio.tempo.service

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayNextOrderTest {

    @Test
    fun insertedItemsFollowTheCurrentOneInPlayOrder() {
        // Timeline 0..4 played as 3,0,4,1,2; current is 0. Two items went in at timeline 1 and 2,
        // shifting the old 1..4 to 3..6, and media3 scattered them in the shuffle order.
        val playOrder = listOf(5, 1, 0, 6, 3, 2, 4)

        val result = PlayNextOrder.splice(playOrder, current = 0, insertPos = 1, count = 2)

        assertArrayEquals(intArrayOf(5, 0, 1, 2, 6, 3, 4), result)
    }

    @Test
    fun currentLastInPlayOrderGetsTheItemsAtTheEnd() {
        val playOrder = listOf(2, 3, 0, 1)

        val result = PlayNextOrder.splice(playOrder, current = 1, insertPos = 2, count = 1)

        assertArrayEquals(intArrayOf(3, 0, 1, 2), result)
    }

    @Test
    fun aSingleItemQueueTakesTheNewOnesInOrder() {
        val result = PlayNextOrder.splice(listOf(2, 0, 1), current = 0, insertPos = 1, count = 2)

        assertArrayEquals(intArrayOf(0, 1, 2), result)
    }

    @Test
    fun aCurrentItemThatIsMissingGivesNoOrder() {
        assertNull(PlayNextOrder.splice(listOf(0, 1, 2), current = 7, insertPos = 1, count = 1))
    }

    @Test
    fun aRequestWaitsForItsInsertUntilTheTimeout() {
        assertFalse(PlayNextOrder.isExpired(receivedAtMs = 1_000, nowMs = 1_000 + PlayNextOrder.REQUEST_TIMEOUT_MS))
        assertTrue(PlayNextOrder.isExpired(receivedAtMs = 1_000, nowMs = 1_001 + PlayNextOrder.REQUEST_TIMEOUT_MS))
    }

    @Test
    fun aCurrentItemAmongTheInsertedOnesGivesNoOrder() {
        assertNull(PlayNextOrder.splice(listOf(0, 1, 2), current = 1, insertPos = 1, count = 1))
    }
}
