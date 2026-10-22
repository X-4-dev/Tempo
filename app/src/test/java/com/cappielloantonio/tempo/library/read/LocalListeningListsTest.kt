package com.cappielloantonio.tempo.library.read

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import java.util.Date

/** Home's Starred and Recently played sections from the local copy, once a listening check has run (FOLLOWUPS 1.13, 2). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalListeningListsTest {
    private val library = InMemoryLibrary()
    private val db get() = library.db

    @After
    fun tearDown() = library.close()

    @Before
    fun seedTheLibrary() = library.seed {
        artist(ArtistRow(id = "ar1", name = "Piazzolla", sortName = "piazzolla"))
        artist(ArtistRow(id = "ar2", name = "Pugliese", sortName = "pugliese"))
        album(AlbumRow(id = "a1", name = "Libertango", libraryId = 1))
        album(AlbumRow(id = "a2", name = "Adiós Nonino", libraryId = 1))
        album(AlbumRow(id = "a3", name = "Elsewhere", libraryId = 2))
        song(SongRow(id = "s1", albumId = "a1", title = "One", libraryId = 1))
        song(SongRow(id = "s2", albumId = "a1", title = "Two", libraryId = 1))
        song(SongRow(id = "s3", albumId = "a2", title = "Three", libraryId = 1))
        song(SongRow(id = "s4", albumId = "a3", title = "Four", libraryId = 2))
        song(SongRow(id = "s5", albumId = "a2", title = "Never played", libraryId = 1))
    }

    private fun checked() = library.seed { listeningChecked() }

    @Test
    fun nothingIsAnsweredBeforeAListeningCheckHasRun() {
        db.syncDao().saveState(SyncStateRow(fullScanDone = true))

        assertNull(LocalListeningLists.starred(db))
        assertNull(LocalListeningLists.recentlyPlayedAlbums(db, 20, null))
    }

    @Test
    fun theLovesComeNewestFirstWithTheirDates() {
        library.seed {
            facts("s1") { starred = true; starredAt = 100 }
            facts("s3") { starred = true; starredAt = 300 }
            facts("s2") { starred = false; starredAt = 500 }
            lovedAlbum("a1", 10)
            lovedAlbum("a2", 20)
            lovedArtist("ar1", 7)
            lovedArtist("ar2", 9)
            // Loved, but not an album artist: not in the local copy's artists
            lovedArtist("track-only", 11)
        }
        checked()

        val starred = LocalListeningLists.starred(db)!!

        assertEquals(listOf("s3", "s1"), starred.songs!!.map { it.id })
        assertEquals(listOf(Date(300), Date(100)), starred.songs!!.map { it.starred })
        assertEquals(listOf("a2", "a1"), starred.albums!!.map { it.id })
        assertEquals(Date(20), starred.albums!![0].starred)
        assertEquals(listOf("ar2", "ar1"), starred.artists!!.map { it.id })
        assertEquals(Date(9), starred.artists!![0].starred)
    }

    @Test
    fun noLovesAreEmptyLists() {
        checked()

        val starred = LocalListeningLists.starred(db)!!

        assertEquals(emptyList<Any>(), starred.songs)
        assertEquals(emptyList<Any>(), starred.albums)
        assertEquals(emptyList<Any>(), starred.artists)
    }

    @Test
    fun recentlyPlayedAlbumsComeByTheirLastPlayedSongOnceEach() {
        library.seed {
            facts("s1") { playCount = 1; playDate = 100 }
            facts("s3") { playCount = 2; playDate = 200 }
            facts("s2") { playCount = 1; playDate = 300 }
            facts("s4") { playCount = 1; playDate = 250 }
            facts("s5") { playCount = 0; playDate = 0 }
        }
        checked()

        assertEquals(listOf("a1", "a3", "a2"), LocalListeningLists.recentlyPlayedAlbums(db, 20, null)!!.map { it.id })
        assertEquals(listOf("a1", "a3"), LocalListeningLists.recentlyPlayedAlbums(db, 2, null)!!.map { it.id })
        assertEquals(listOf("a1", "a2"), LocalListeningLists.recentlyPlayedAlbums(db, 20, 1)!!.map { it.id })
    }
}
