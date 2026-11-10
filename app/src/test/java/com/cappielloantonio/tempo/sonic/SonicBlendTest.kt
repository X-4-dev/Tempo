package com.cappielloantonio.tempo.sonic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The blend's rules: one side per item, ten a side, a name for its queue (spec 2026-11-09 T5, plan 4). */
class SonicBlendTest {
    private fun song(id: String, title: String = id) = BlendItem(BlendItem.Kind.SONG, id, title)
    private fun artist(id: String, title: String = id) = BlendItem(BlendItem.Kind.ARTIST, id, title)

    @Test
    fun addingAppendsInOrder() {
        val b = SonicBlend().with(song("a"), BlendSide.ADD)!!.with(song("b"), BlendSide.ADD)!!
        assertEquals(listOf("a", "b"), b.add.map { it.id })
    }

    @Test
    fun addingToTheOtherSideMovesTheItem() {
        val b = SonicBlend().with(song("a"), BlendSide.ADD)!!.with(song("a"), BlendSide.SUBTRACT)!!
        assertEquals(emptyList<BlendItem>(), b.add)
        assertEquals(listOf("a"), b.subtract.map { it.id })
    }

    @Test
    fun addingTwiceKeepsOneAtTheEnd() {
        val b = SonicBlend().with(song("a"), BlendSide.ADD)!!.with(song("b"), BlendSide.ADD)!!.with(song("a"), BlendSide.ADD)!!
        assertEquals(listOf("b", "a"), b.add.map { it.id })
    }

    @Test
    fun aSongAndAnArtistWithTheSameIdAreDifferent() {
        val b = SonicBlend().with(song("x"), BlendSide.ADD)!!.with(artist("x"), BlendSide.ADD)!!
        assertEquals(listOf(BlendItem.Kind.SONG, BlendItem.Kind.ARTIST), b.add.map { it.kind })
    }

    @Test
    fun aFullSideRefuses() {
        var b = SonicBlend()
        for (i in 1..SonicBlend.MAX_PER_SIDE) b = b.with(song("s$i"), BlendSide.ADD)!!
        assertEquals(10, SonicBlend.MAX_PER_SIDE)
        assertNull(b.with(song("new"), BlendSide.ADD))
        assertNotNull(b.with(song("s3"), BlendSide.ADD))
        assertNotNull(b.with(song("new"), BlendSide.SUBTRACT))
    }

    @Test
    fun canMakeNeedsAnAdd() {
        assertFalse(SonicBlend().canMake())
        assertFalse(SonicBlend().with(song("a"), BlendSide.SUBTRACT)!!.canMake())
        assertTrue(SonicBlend().with(artist("a"), BlendSide.ADD)!!.canMake())
    }

    @Test
    fun queueNameJoinsAndCuts() {
        val b = SonicBlend().with(song("1", "A"), BlendSide.ADD)!!.with(artist("2", "B"), BlendSide.ADD)!!
            .with(song("3", "C"), BlendSide.SUBTRACT)!!
        assertEquals("A + B − C", b.queueName())
        val long = SonicBlend().with(song("1", "x".repeat(50)), BlendSide.ADD)!!.with(song("2", "y".repeat(50)), BlendSide.ADD)!!
        val name = long.queueName()
        assertEquals(60, name.length)
        assertTrue(name.endsWith("…"))
    }

    @Test
    fun temperatureIsClamped() {
        assertEquals(5.0, SonicBlend().withTemperature(7.0).temperature, 1e-9)
        assertEquals(0.0, SonicBlend().withTemperature(-1.0).temperature, 1e-9)
        assertEquals(1.0, SonicBlend().temperature, 1e-9)
    }

    @Test
    fun withoutRemovesFromEitherSide() {
        val b = SonicBlend().with(song("a"), BlendSide.ADD)!!.with(song("b"), BlendSide.SUBTRACT)!!
        assertTrue(b.without(song("a")).without(song("b")).isEmpty())
    }
}
