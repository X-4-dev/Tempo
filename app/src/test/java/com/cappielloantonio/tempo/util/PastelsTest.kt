package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A name always gets the same pastel (UI refresh §2), whatever its case. */
class PastelsTest {
    @Test
    fun theSameNameAlwaysGetsTheSamePastel() {
        assertEquals(Pastels.index("Indie Rock"), Pastels.index("indie rock"))
        assertEquals(Pastels.index("Indie Rock"), Pastels.index("Indie Rock"))
    }

    @Test
    fun everyIndexIsOneOfSix() {
        (1..50).map { "Name number $it" }.forEach { assertTrue(it, Pastels.index(it) in 0..5) }
    }

    @Test
    fun namesSpreadOverThePastels() {
        val genres = listOf("Indie Rock", "NWOBHM", "Medieval", "Noise Pop", "Electroclash", "Eurodance")

        assertTrue(genres.map(Pastels::index).toSet().size >= 3)
    }

    @Test
    fun noNameIsTheFirstPastel() {
        assertEquals(0, Pastels.index(null))
    }
}
