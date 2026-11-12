package com.cappielloantonio.tempo.library.read

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * AudioMuse's "Sounds like" lists as the artist and album pages read them (spec 2026-11-09 T7):
 * AudioMuse's rank, synced items only, the chosen music library, and never "More like this" (O5).
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalSoundsLikeTest {
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        library = InMemoryLibrary()
    }

    @After
    fun tearDown() {
        library.close()
    }

    /**
     * Artists A (the page's), B, C, D, each with an album in library 1; names sort B < C < D, so the
     * table's own order is never the rank by accident.
     */
    private fun artists(vararg ids: String, lib: Int = 1) = library.seed {
        ids.forEach { id ->
            artist(ArtistRow(id = id, name = "Artist $id", sortName = id.lowercase()))
            album(AlbumRow(id = "al$id", name = "Album $id", albumArtistId = id, libraryId = lib))
        }
    }

    private fun artistIds(artistId: String, lib: Int? = null) = LocalSoundsLike.artists(library.db, artistId, lib).map { it.id }

    private fun albumIds(albumId: String, lib: Int? = null) = LocalSoundsLike.albums(library.db, albumId, lib).map { it.id }

    @Test
    fun artistsComeInTheServersRank() {
        artists("A", "B", "C", "D")
        library.seed { artistSoundsLike("A", listOf("C", "B", "D")) }

        assertEquals(listOf("C", "B", "D"), artistIds("A"))
    }

    @Test
    fun anArtistsCardCarriesItsName() {
        artists("A", "B")
        library.seed { artistSoundsLike("A", listOf("B")) }

        assertEquals("Artist B", LocalSoundsLike.artists(library.db, "A", null).single().name)
    }

    @Test
    fun unsyncedArtistsAreSkipped() {
        artists("A", "B")
        library.seed { artistSoundsLike("A", listOf("ghost", "B")) }

        assertEquals(listOf("B"), artistIds("A"))
    }

    @Test
    fun anArtistOutsideTheChosenLibraryIsSkipped() {
        artists("A", "B")
        artists("C", lib = 2)
        library.seed { artistSoundsLike("A", listOf("C", "B")) }

        assertEquals(listOf("B"), artistIds("A", lib = 1))
        assertEquals(listOf("C"), artistIds("A", lib = 2))
        assertEquals(listOf("C", "B"), artistIds("A", lib = null))
    }

    @Test
    fun aRepeatedArtistOrTheArtistItselfIsDroppedOnce() {
        artists("A", "B", "C")
        library.seed { artistSoundsLike("A", listOf("B", "A", "B", "C")) }

        assertEquals(listOf("B", "C"), artistIds("A"))
    }

    @Test
    fun aTombstonedArtistHasNoList() {
        artists("A", "B")
        library.seed { artistSoundsLike("A", listOf("B")) }
        library.seed { artistSoundsLike("A", emptyList()) }

        assertEquals(emptyList<String>(), artistIds("A"))
    }

    @Test
    fun aDeletedArtistsListGoesWithIt() {
        artists("A", "B")
        library.seed { artistSoundsLike("A", listOf("B")) }

        library.db.syncDao().deleteArtists(listOf("A"))

        // The trigger took A's rows; B's card would otherwise come back if A were synced again
        artists("A")
        assertEquals(emptyList<String>(), artistIds("A"))
    }

    @Test
    fun albumsComeInTheServersRank() {
        library.seed {
            artist(ArtistRow(id = "ar", name = "John Coltrane", sortName = "john coltrane"))
            listOf("x", "y", "z").forEach { album(AlbumRow(id = it, name = "Album $it", albumArtistId = "ar", albumArtist = "John Coltrane", libraryId = 1)) }
            albumSoundsLike("x", listOf("z", "y"))
        }

        val albums = LocalSoundsLike.albums(library.db, "x", null)

        assertEquals(listOf("z", "y"), albums.map { it.id })
        assertEquals("Album z", albums.first().name)
        assertEquals("John Coltrane", albums.first().artist)
    }

    @Test
    fun unsyncedOrOtherLibraryAlbumsAreSkipped() {
        library.seed {
            album(AlbumRow(id = "x", name = "X", libraryId = 1))
            album(AlbumRow(id = "y", name = "Y", libraryId = 2))
            album(AlbumRow(id = "z", name = "Z", libraryId = 1))
            albumSoundsLike("x", listOf("ghost", "y", "z", "x", "z"))
        }

        assertEquals(listOf("z"), albumIds("x", lib = 1))
        assertEquals(listOf("y", "z"), albumIds("x", lib = null))
    }

    @Test
    fun anAlbumDeletedAfterSyncIsSkippedAsAnOther() {
        library.seed {
            listOf("x", "y", "z").forEach { album(AlbumRow(id = it, name = it)) }
            albumSoundsLike("x", listOf("y", "z"))
        }

        library.db.syncDao().deleteAlbums(listOf("y"))

        assertEquals(listOf("z"), albumIds("x"))
    }

    @Test
    fun moreLikeThisIsUntouched() {
        artists("A", "B", "C")
        library.seed {
            artistData("A", similar = listOf("B"))
            artistSoundsLike("A", listOf("C"))
        }

        assertEquals(listOf("B"), LocalArtistData.artistInfo(library.db, "A")!!.similarArtists!!.map { it.id })
        assertEquals(listOf("C"), artistIds("A"))
    }

    @Test
    fun moreLikeThisFollowsTheChosenLibrary() {
        artists("A", "B", "D")
        artists("C", lib = 2)
        library.seed { artistData("A", similar = listOf("D", "C", "ghost", "B")) }

        assertEquals(listOf("D", "B"), LocalArtistData.artistInfo(library.db, "A", 1)!!.similarArtists!!.map { it.id })
        assertEquals(listOf("D", "C", "B"), LocalArtistData.artistInfo(library.db, "A", null)!!.similarArtists!!.map { it.id })
    }
}
