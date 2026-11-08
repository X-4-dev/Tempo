package com.cappielloantonio.tempo.library.db

import org.junit.Assert.assertEquals
import org.junit.Test

class ChunksTest {
    @Test
    fun listsAreBoundInChunksOfAtMost900() {
        // Android 11's SQLite allows 999 bound values per statement
        assertEquals(listOf(900, 900, 200), Chunks.of((1..2000).toList(), Chunks.MAX).map { it.size })
        assertEquals(listOf(900), Chunks.of((1..900).toList(), Chunks.MAX).map { it.size })
        assertEquals(emptyList<Int>(), Chunks.of(emptyList<Int>(), Chunks.MAX).map { it.size })
    }

    @Test
    fun chunksKeepTheOrderAndEveryItem() {
        assertEquals(listOf(listOf(1, 2), listOf(3, 4), listOf(5)), Chunks.of(listOf(1, 2, 3, 4, 5), 2))
    }

    @Test(expected = IllegalArgumentException::class)
    fun aChunkSizeOfNothingIsRefusedRatherThanLoopingForEver() {
        // LIB-7: start += 0 never reached the end
        Chunks.of(listOf(1, 2), 0)
    }
}
