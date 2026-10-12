package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistSongsTest {

    private fun song(id: String, artistId: String?, artist: String?) =
        Child(id, artist = artist, artistId = artistId)

    @Test
    fun aCompilationKeepsOnlyTheArtistsTracks() {
        val songs = listOf(
            song("1", "a1", "Rob Dougan"),
            song("2", "a2", "Someone Else"),
            song("3", "a1", "Rob Dougan"),
        )

        assertEquals(listOf("1", "3"), ArtistSongs.ownTracks(songs, "a1", "Rob Dougan").map { it.id })
    }

    @Test
    fun aTrackWithoutAnArtistIdMatchesByName() {
        val songs = listOf(song("1", null, "rob dougan"), song("2", null, "Other"))

        assertEquals(listOf("1"), ArtistSongs.ownTracks(songs, "a1", "Rob Dougan").map { it.id })
    }

    @Test
    fun orderIsKept() {
        val songs = listOf(song("3", "a1", null), song("1", "a1", null), song("2", "a1", null))

        assertEquals(listOf("3", "1", "2"), ArtistSongs.ownTracks(songs, "a1", null).map { it.id })
    }
}
