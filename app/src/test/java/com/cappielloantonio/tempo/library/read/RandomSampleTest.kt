package com.cappielloantonio.tempo.library.read

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.GenreRow
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SongGenreRow
import com.cappielloantonio.tempo.library.db.SongRow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import java.util.Random

/** Random albums and songs from the local copy, uniform, without sorting whole tables (spec §9.5). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class RandomSampleTest {
    private lateinit var db: LibraryDatabase
    private lateinit var sample: RandomSample

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sample = RandomSample(db.browseDao(), Random(42))
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun songs(count: Int, library: Int? = 1, album: (Int) -> String = { "a${it % 10}" }) =
        db.syncDao().upsertSongs((1..count).map { SongRow(id = "s$it", albumId = album(it), title = "T$it", libraryId = library) })

    private fun albums(count: Int, year: (Int) -> Int = { 2000 }, library: (Int) -> Int? = { 1 }) =
        db.syncDao().upsertAlbums((1..count).map { AlbumRow(id = "a$it", name = "A$it", maxYear = year(it), libraryId = library(it)) })

    @Test
    fun aSampleHasTheSizeAskedFor() {
        songs(500)
        albums(300)

        assertEquals(20, sample.songs(20, null).size)
        assertEquals(20, sample.albums(20, null).size)
    }

    @Test
    fun aSampleHasNoDuplicates() {
        songs(60)

        repeat(20) {
            val ids = sample.songs(50, null).map { it.id }
            assertEquals(ids.size, ids.toSet().size)
        }
    }

    @Test
    fun gapsInTheRowidsAreToppedUp() {
        songs(1_000)
        db.syncDao().deleteSongs((1..1_000).filter { it % 10 < 7 }.map { "s$it" }) // 70 % gone

        val picked = sample.songs(250, null)

        assertEquals(250, picked.size)
        assertEquals(250, picked.map { it.id }.toSet().size)
        assertTrue(picked.all { it.id.removePrefix("s").toInt() % 10 >= 7 })
    }

    @Test
    fun aMostlyEmptyTableIsStillSampledInFull() {
        // 30 songs left of 10,000 rowids: random rowids rarely hit one, the pass over the ids fills the rest
        songs(10_000)
        db.syncDao().deleteSongs((1..9_970).map { "s$it" })
        albums(10_000)
        db.syncDao().deleteAlbums((1..9_970).map { "a$it" })

        assertEquals((9_971..10_000).map { "s$it" }.toSet(), sample.songs(30, null).map { it.id }.toSet())
        assertEquals((9_971..10_000).map { "a$it" }.toSet(), sample.albums(30, null).map { it.id }.toSet())
    }

    @Test
    fun aSmallLibraryGivesWhatItHas() {
        songs(3)

        assertEquals(setOf("s1", "s2", "s3"), sample.songs(10, null).map { it.id }.toSet())
    }

    @Test
    fun anEmptyLibraryGivesNothing() {
        assertTrue(sample.songs(10, null).isEmpty())
        assertTrue(sample.albums(10, null).isEmpty())
    }

    private fun genreOf(songIds: List<String>, id: String = "g1", name: String = "Rock") {
        db.syncDao().upsertGenres(listOf(GenreRow(id = id, name = name)))
        db.syncDao().insertIgnoreSongGenres(songIds.map { SongGenreRow(it, id) })
    }

    @Test
    fun aGenreSampleHoldsOnlyThatGenre() {
        songs(200)
        genreOf((1..200).filter { it % 4 == 0 }.map { "s$it" })

        val picked = sample.songsOfGenre("rock", 20, null) // the name in any case

        assertEquals(20, picked.size)
        assertTrue(picked.all { it.id.removePrefix("s").toInt() % 4 == 0 })
        assertTrue(sample.songsOfGenre("Unknown", 20, null).isEmpty())
    }

    @Test
    fun aGenreSampleIsNotJustTheFirstSongOfEachAlbum() {
        // 10 albums of 10 songs, all one genre
        songs(100) { "a${(it - 1) / 10}" }
        genreOf((1..100).map { "s$it" })
        val seen = mutableSetOf<String>()

        repeat(1_000) { seen += sample.songsOfGenre("Rock", 10, null).map { it.id } }

        assertEquals(100, seen.size)
    }

    @Test
    fun aDecadeSampleHoldsOnlyThoseYears() {
        albums(200, year = { 1960 + it % 50 })

        val picked = sample.albums(15, null, fromYear = 1980, toYear = 1989)

        assertEquals(15, picked.size)
        assertTrue(picked.all { it.maxYear in 1980..1989 })
    }

    @Test
    fun excludedAlbumsAreNeverPicked() {
        albums(30)
        val excluded = (1..25).map { "a$it" }.toSet()

        val picked = sample.albums(10, null, exclude = excluded)

        assertEquals(setOf("a26", "a27", "a28", "a29", "a30"), picked.map { it.id }.toSet())
    }

    @Test
    fun samplesRespectTheActiveLibrary() {
        albums(100, library = { if (it % 2 == 0) 2 else 1 })
        db.syncDao().upsertSongs((1..100).map { SongRow(id = "s$it", albumId = "a$it", title = "T", libraryId = if (it % 2 == 0) 2 else 1) })
        genreOf((1..100).map { "s$it" })

        assertTrue(sample.albums(30, 2).all { it.libraryId == 2 })
        assertEquals(30, sample.albums(30, 2).size)
        assertTrue(sample.songs(30, 1).all { it.libraryId == 1 })
        assertTrue(sample.songsOfGenre("Rock", 30, 2).all { it.libraryId == 2 })
        assertTrue(sample.albums(10, 2, fromYear = 2000, toYear = 2009).all { it.libraryId == 2 })
    }

    @Test
    fun oneSongEachTakesOneFromEveryAlbum() {
        songs(100) { "a${(it - 1) / 10 + 1}" }
        albums(12) // a11 and a12 have no songs

        val picked = sample.oneSongEach(db.browseDao().albumsByIds((1..12).map { "a$it" }))

        assertEquals(10, picked.size)
        assertEquals((1..10).map { "a$it" }.toSet(), picked.map { it.albumId }.toSet())
    }
}
