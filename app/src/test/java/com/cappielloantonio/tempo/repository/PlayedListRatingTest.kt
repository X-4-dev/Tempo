package com.cappielloantonio.tempo.repository

import android.content.SharedPreferences
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * A list played from a tapped song goes through "Skip low-rated songs" (owner, 2026-11-11): the
 * songs under the minimum go, the tapped one stays, and the queue still starts at it.
 */
class PlayedListRatingTest {
    private lateinit var server: FakeSubsonic
    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        server = FakeSubsonic()
        prefs = FakePreferences.installOn(server.app)
    }

    @After
    fun tearDown() = server.close()

    private fun rated(id: String, rating: Int?) = Child(id = id).apply { userRating = rating }

    private val songs = listOf(rated("low1", 1), rated("ok", 4), rated("low2", 2), rated("unrated", null), rated("low3", 1))

    private fun tapped(position: Int) = RatingRepository.aroundTapped(songs, position).let { it.songs.map { s -> s.id } to it.position }

    @Test
    fun theSongsUnderTheMinimumAreLeftOutAndTheQueueStartsAtTheTappedSong() {
        prefs.edit().putInt("min_star_rating", 3).apply()
        assertEquals(listOf("ok", "unrated") to 1, tapped(3))
    }

    @Test
    fun aTappedSongUnderTheMinimumStillPlays() {
        prefs.edit().putInt("min_star_rating", 3).apply()
        assertEquals(listOf("ok", "low2", "unrated") to 1, tapped(2))
        assertEquals(listOf("low1", "ok", "unrated") to 0, tapped(0))
    }

    // A list read before a song was rated still holds the old rating: the filter judges the song by
    // the rating given since (a song rated 1 from its sheet, then Play on the page still open)
    @Test
    fun aRatingGivenSinceTheListWasReadCounts() {
        prefs.edit().putInt("min_star_rating", 3).apply()
        com.cappielloantonio.tempo.util.RatingRegistry.set("ok", 1)
        com.cappielloantonio.tempo.util.RatingRegistry.set("low1", 5)
        try {
            assertEquals(listOf("low1", "unrated"), RatingRepository.withMinimum(songs).map { it.id })
        } finally {
            com.cappielloantonio.tempo.util.RatingRegistry.clear()
        }
    }

    @Test
    fun withTheSettingOffTheListIsPlayedWhole() {
        assertEquals(songs.map { it.id } to 4, tapped(4))
    }
}
