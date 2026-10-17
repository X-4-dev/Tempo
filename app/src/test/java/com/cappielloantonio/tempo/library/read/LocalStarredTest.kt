package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.repository.StarredLoader
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Starred2
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.util.FavoriteRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Date

/** Stars in local lists come from the last getStarred2 answer, with the user's pending stars on top. */
class LocalStarredTest {
    private lateinit var server: FakeSubsonic

    @Before
    fun setUp() {
        server = FakeSubsonic()
        // The loader is process-wide: a request left unanswered by another test would hold this one's load
        val loader = StarredLoader.getInstance()
        fun field(name: String) = loader.javaClass.getDeclaredField(name).apply { isAccessible = true }
        synchronized(loader) {
            (field("waiting").get(loader) as MutableList<*>).clear()
            field("requestSent").setBoolean(loader, false)
            field("answer").set(loader, null)
            field("generation").setInt(loader, field("generation").getInt(loader) + 1)
        }
        LocalStarred.clear()
        FavoriteRegistry.clear()
    }

    @After
    fun tearDown() {
        // No getStarred2 left waiting for the next class
        com.cappielloantonio.tempo.testing.FreshProcess.resetStarred()
        server.close()
    }

    private fun song(id: String) = Child(id)
    private fun album(id: String) = AlbumID3().apply { this.id = id }
    private fun artist(id: String) = ArtistID3().apply { this.id = id }

    private fun answer() = Starred2().apply {
        songs = listOf(Child("s1").apply { starred = Date(1_000) })
        albums = listOf(AlbumID3().apply { id = "a1"; starred = Date(2_000) })
        artists = listOf(ArtistID3().apply { id = "r1"; starred = Date(3_000) })
    }

    @Test
    fun starsComeFromTheLastStarredAnswer() {
        LocalStarred.remember(answer())

        val songs = LocalStarred.apply(listOf(song("s1"), song("s2")), FavoriteRegistry.Kind.SONG)
        val albums = LocalStarred.apply(listOf(album("a1"), album("a2")), FavoriteRegistry.Kind.ALBUM)
        val artists = LocalStarred.apply(listOf(artist("r1"), artist("r2")), FavoriteRegistry.Kind.ARTIST)

        assertEquals(Date(1_000), songs[0].starred)
        assertNull(songs[1].starred)
        assertEquals(Date(2_000), albums[0].starred)
        assertNull(albums[1].starred)
        assertEquals(Date(3_000), artists[0].starred)
        assertNull(artists[1].starred)
    }

    @Test
    fun aPendingUnstarWinsOverTheServersStar() {
        LocalStarred.remember(answer())
        FavoriteRegistry.set(FavoriteRegistry.Kind.SONG, "s1", false)
        FavoriteRegistry.set(FavoriteRegistry.Kind.SONG, "s2", true)

        val songs = LocalStarred.apply(listOf(song("s1"), song("s2")), FavoriteRegistry.Kind.SONG)

        assertNull(songs[0].starred)
        assertNotNull(songs[1].starred)
    }

    @Test
    fun beforeAnyStarredAnswerNothingIsStarredAndOneLoadIsAsked() {
        val first = LocalStarred.apply(listOf(song("s1")), FavoriteRegistry.Kind.SONG)
        LocalStarred.apply(listOf(album("a1")), FavoriteRegistry.Kind.ALBUM)

        assertNull(first[0].starred)
        assertEquals(1, server.count("getStarred2"))
    }

    // A read that found nothing (or ran before the library was synced) has nothing to star
    @Test
    fun anEmptyListAsksForNoStars() {
        LocalStarred.apply(emptyList<Child>(), FavoriteRegistry.Kind.SONG)

        assertEquals(0, server.count("getStarred2"))
    }

    @Test
    fun starringASongKeepsTheOtherStarsInLocalLists() {
        LocalStarred.remember(answer())

        StarredLoader.getInstance().invalidate() // what a star or unstar does

        assertEquals(Date(2_000), LocalStarred.apply(listOf(album("a1")), FavoriteRegistry.Kind.ALBUM)[0].starred)
    }

    @Test
    fun anAnswerAnotherPageAskedForIsRememberedToo() {
        StarredLoader.getInstance().load { } // e.g. Home's starred sections

        server.only("getStarred2").reply { it.starred2 = answer() }

        assertEquals(Date(2_000), LocalStarred.apply(listOf(album("a1")), FavoriteRegistry.Kind.ALBUM)[0].starred)
        assertEquals("no second request", 1, server.count("getStarred2"))
    }

    @Test
    fun theStarredLoadersAnswerIsRemembered() {
        LocalStarred.apply(listOf(song("s1")), FavoriteRegistry.Kind.SONG) // asks once

        server.only("getStarred2").reply { it.starred2 = answer() }

        assertEquals(Date(1_000), LocalStarred.apply(listOf(song("s1")), FavoriteRegistry.Kind.SONG)[0].starred)
    }
}
