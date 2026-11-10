package com.cappielloantonio.tempo.library.read

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.sync.RowWriter
import com.cappielloantonio.tempo.navidrome.AlbumItem
import com.cappielloantonio.tempo.navidrome.ArtistDataItem
import com.cappielloantonio.tempo.navidrome.ArtistRef
import com.cappielloantonio.tempo.navidrome.GenreRef
import com.cappielloantonio.tempo.navidrome.SongFacts
import com.cappielloantonio.tempo.navidrome.SongItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import kotlin.random.Random

/**
 * Instant mixes and artist info from the synced artist data alone (spec 6.3): top songs and similar
 * artists where there are some, the song's genre, mood, year and BPM to lean towards it, and local
 * genre and mood matches where there's no data.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalArtistDataTest {
    private lateinit var db: LibraryDatabase
    private val random = Random(7)

    private val electronic = GenreRef("g1", "Electronic")
    private val punk = GenreRef("g2", "Punk")

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        library()
    }

    @After
    fun tearDown() {
        db.close()
    }

    /**
     * Album artists A (electronic, the seed), B and C (A's similar artists), D (electronic, no data),
     * E (punk, unrelated). f1 is a track by X, who isn't an album artist, on A's album.
     */
    private fun library() {
        val dao = db.syncDao()
        val writer = RowWriter(dao)
        dao.upsertArtists(listOf("A", "B", "C", "D", "E").map { ArtistRow(id = it, name = "Artist $it", sortName = it) })
        writer.albums(
            listOf(
                album("alA", "A", 2010, electronic),
                album("alB", "B", 2011, electronic, punk),
                album("alC", "C", 1990, punk),
                album("alD", "D", 2012, electronic),
                album("alE", "E", 2000, punk),
            ), 1
        )
        writer.songs(
            listOf(
                song("a1", "alA", "A", 2010, 120, listOf(electronic), "happy"),
                song("a2", "alA", "A", 2010, 121, listOf(electronic), "happy"),
                song("a3", "alA", "A", 2010, 119, listOf(electronic)),
                song("a4", "alA", "A", 2009, 118, listOf(electronic)),
                song("a5", "alA", "A", 2011, 125, listOf(electronic)),
                song("f1", "alA", "X", 2010, 120, listOf(electronic)),
                song("b1", "alB", "B", 2011, 122, listOf(electronic), "happy"),
                song("b2", "alB", "B", 1980, 60, listOf(punk)),
                song("c1", "alC", "C", 1990, 180, listOf(punk)),
                song("c2", "alC", "C", 1991, 175, listOf(punk)),
                song("d1", "alD", "D", 2012, 124, listOf(electronic)),
                song("d2", "alD", "D", 2012, 126, listOf(electronic)),
                song("e1", "alE", "E", 2000, 190, listOf(punk), "angry"),
                song("e2", "alE", "E", 2001, 185, listOf(punk), "angry"),
            ), 1
        )
        dao.replaceArtistData(
            listOf(
                ArtistDataItem("A", "Bio A", listOf("ghost", "B", "C"), listOf("a2", "a1", "zzz-unknown"), 1, 1),
                // B's top songs put the punk track first: a song mix leans the other way
                ArtistDataItem("B", "Bio B", emptyList(), listOf("b2", "b1"), 1, 1),
                ArtistDataItem("C", null, emptyList(), emptyList(), 1, 1),
                ArtistDataItem("E", null, emptyList(), listOf("e1", "e2"), 1, 1),
            ), 1
        )
    }

    private fun album(id: String, artistId: String, year: Int, vararg genres: GenreRef) = AlbumItem(
        AlbumRow(id = id, name = "Album $id", albumArtistId = artistId, albumArtist = "Artist $artistId", minYear = year, maxYear = year, genre = genres.first().name),
        genres.toList(), listOf(ArtistRef(artistId, "Artist $artistId")),
    )

    private fun song(id: String, albumId: String, artistId: String, year: Int, bpm: Int, genres: List<GenreRef>, mood: String? = null): SongItem {
        val albumArtist = albumId.removePrefix("al")
        return SongItem(
            SongRow(id = id, albumId = albumId, title = "Song $id", artist = "Artist $artistId", artistId = artistId, albumArtistId = albumArtist, year = year, genre = genres.first().name),
            genres, SongFacts(bpm = bpm, moods = listOfNotNull(mood)),
        )
    }

    private fun ids(songs: List<com.cappielloantonio.tempo.subsonic.models.Child>) = songs.map { it.id }

    @Test
    fun artistInfoGivesTheBioAndSyncedSimilarArtistsInOrder() {
        val info = LocalArtistData.artistInfo(db, "A")!!

        assertEquals("Bio A", info.biography)
        assertEquals(listOf("B", "C"), info.similarArtists!!.map { it.id })
        assertEquals("Artist B", info.similarArtists!!.first().name)
    }

    @Test
    fun artistInfoIsNullWithoutARow() {
        assertNull(LocalArtistData.artistInfo(db, "D"))
    }

    @Test
    fun topSongsKeepTheServersOrderAndDropUnsyncedIds() {
        assertEquals(listOf("a2", "a1"), ids(LocalArtistData.topSongs(db, "A", 10)))
        assertEquals(listOf("a2"), ids(LocalArtistData.topSongs(db, "A", 1)))
        assertEquals(emptyList<String>(), ids(LocalArtistData.topSongs(db, "D", 10)))
    }
}
