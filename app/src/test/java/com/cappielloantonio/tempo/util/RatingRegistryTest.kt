package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.model.Queue
import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RatingRegistryTest {
    @After
    fun tearDown() = RatingRegistry.clear()

    private fun read(rating: Int?) = Child("s").apply { userRating = rating }

    @Test
    fun aSongNotRatedKeepsWhatItWasReadWith() {
        assertEquals(3, RatingRegistry.resolve("s", 3))
        assertNull(RatingRegistry.resolve("s", null))
    }

    @Test
    fun anAcceptedRatingBeatsAnOlderRead() {
        RatingRegistry.set("s", 4)

        assertEquals(4, RatingRegistry.resolve("s", 2))
    }

    @Test
    fun aClearedRatingLeavesNone() {
        RatingRegistry.set("s", 0)

        assertNull(RatingRegistry.resolve("s", 2))
    }

    @Test
    fun loggingOutForgetsTheRatings() {
        RatingRegistry.set("s", 4)
        RatingRegistry.clear()

        assertEquals(2, RatingRegistry.resolve("s", 2))
    }

    @Test
    fun aListenerHearsEachAcceptedRatingUntilItStops() {
        val heard = mutableListOf<String>()
        val listener = RatingRegistry.Listener { heard += it }
        RatingRegistry.listen(listener)

        RatingRegistry.set("s", 4)
        RatingRegistry.unlisten(listener)
        RatingRegistry.set("t", 4)

        assertEquals(listOf("s"), heard)
    }

    @Test
    fun aSongQueuedFromAnOlderListKeepsItsRating() {
        RatingRegistry.set("s", 4)

        assertEquals(4, Queue(read(null)).userRating)
    }

    @Test
    fun aSongDownloadedFromAnOlderListKeepsItsRating() {
        RatingRegistry.set("s", 4)

        assertEquals(4, Download(read(null)).userRating)
    }

    @Test
    fun switchingAccountForgetsTheRatings() {
        RatingRegistry.set("s", 4)

        AccountScope.switched()

        assertEquals(2, RatingRegistry.resolve("s", 2))
    }
}
