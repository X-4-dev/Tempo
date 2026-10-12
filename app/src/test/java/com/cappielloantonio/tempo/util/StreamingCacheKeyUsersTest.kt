package com.cappielloantonio.tempo.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingCacheKeyUsersTest {

    @Test
    fun aSoleUserMayCleanUp() {
        assertTrue(StreamingCacheKeyUsers.acquire("solo"))
        assertTrue(StreamingCacheKeyUsers.release("solo"))
    }

    @Test
    fun onlyTheLastOfTwoUsersMayCleanUp() {
        // The pre-cache writes the next song while the player starts reading it
        assertTrue(StreamingCacheKeyUsers.acquire("shared"))
        assertFalse(StreamingCacheKeyUsers.acquire("shared"))

        // The player stops (a skip): the pre-cache is still writing, so the part stays
        assertFalse(StreamingCacheKeyUsers.release("shared"))
        assertTrue(StreamingCacheKeyUsers.release("shared"))
    }

    @Test
    fun keysAreCountedApart() {
        assertTrue(StreamingCacheKeyUsers.acquire("a"))
        assertTrue(StreamingCacheKeyUsers.acquire("b"))
        assertTrue(StreamingCacheKeyUsers.release("a"))
        assertTrue(StreamingCacheKeyUsers.release("b"))
    }

    @Test
    fun anUnknownReleaseDoesNotGoNegative() {
        assertTrue(StreamingCacheKeyUsers.release("never"))
        assertTrue(StreamingCacheKeyUsers.acquire("never"))
        assertTrue(StreamingCacheKeyUsers.release("never"))
    }
}
