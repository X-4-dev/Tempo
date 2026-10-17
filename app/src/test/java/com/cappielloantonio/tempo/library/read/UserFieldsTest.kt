package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.Date

/** A page's background refresh takes stars, ratings and play counts from the server, nothing else (plan deviation 23). */
class UserFieldsTest {
    private val starredAt = Date(1_700_000_000_000)
    private val playedAt = Date(1_710_000_000_000)

    private fun local() = AlbumWithSongsID3().apply {
        id = "a1"; name = "Local title"; year = 1999; songCount = 2
        songs = listOf(Child(id = "s1", title = "One", track = 1), Child(id = "s2", title = "Two", track = 2))
    }

    @Test
    fun onlyUserFieldsAreTakenFromTheServer() {
        val local = local()
        val server = AlbumWithSongsID3().apply {
            id = "a1"; name = "Server title"; year = 2001; songCount = 9
            starred = starredAt; userRating = 4; playCount = 9; played = playedAt
        }

        val merged = UserFields.mergeAlbum(local, server)

        assertEquals("Local title", merged.name)
        assertEquals(1999, merged.year)
        assertEquals(2, merged.songCount)
        assertEquals(starredAt, merged.starred)
        assertEquals(4, merged.userRating)
        assertEquals(9L, merged.playCount)
        assertEquals(playedAt, merged.played)
        // A copy: the local album the page already shows is left as it was
        assertNotSame(local, merged)
        assertNull(local.starred)
        assertEquals(0, local.userRating)
    }

    @Test
    fun songsAreMatchedById() {
        val local = local()
        val server = AlbumWithSongsID3().apply {
            id = "a1"
            songs = listOf(
                Child(id = "s2", title = "Renamed", starred = starredAt, userRating = 5, playCount = 3),
                Child(id = "extra", title = "Only on the server", starred = starredAt),
            )
        }

        val merged = UserFields.mergeAlbum(local, server)

        assertEquals(listOf("s1", "s2"), merged.songs!!.map { it.id })
        assertEquals(listOf("One", "Two"), merged.songs!!.map { it.title })
        assertNull(merged.songs!![0].starred)
        assertEquals(starredAt, merged.songs!![1].starred)
        assertEquals(5, merged.songs!![1].userRating)
        assertEquals(3L, merged.songs!![1].playCount)
        assertEquals(2, merged.songs!![1].track)
        assertNotSame(local.songs!![1], merged.songs!![1])
        assertNull(local.songs!![1].starred)
    }

    @Test
    fun noServerAnswerLeavesTheLocalCopy() {
        val local = local()
        assertSame(local, UserFields.mergeAlbum(local, null))
        val artist = ArtistID3().apply { id = "ar1"; name = "Local" }
        assertSame(artist, UserFields.mergeArtist(artist, null))
    }

    @Test
    fun anArtistTakesOnlyItsStarFromTheServer() {
        val local = ArtistID3().apply { id = "ar1"; name = "Local"; albumCount = 3 }
        val server = ArtistID3().apply { id = "ar1"; name = "Server"; albumCount = 7; starred = starredAt }

        val merged = UserFields.mergeArtist(local, server)

        assertEquals("Local", merged.name)
        assertEquals(3, merged.albumCount)
        assertEquals(starredAt, merged.starred)
        assertNull(local.starred)
    }
}
