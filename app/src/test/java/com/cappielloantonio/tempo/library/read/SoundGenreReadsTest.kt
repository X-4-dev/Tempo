package com.cappielloantonio.tempo.library.read

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumGenreRow
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.AlbumYearGenresLine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * Where a song's or album's main genre shows (spec 2026-11-22 §5.4): the album line, the Search start
 * page's genres and Downloads' groups use the most specific genre; upper genres stay searchable.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SoundGenreReadsTest {
    private val library = InMemoryLibrary()
    private val db get() = library.db

    @Before
    fun setUp() = library.seed {
        genreTree(
            Triple("Electronic", null, false), Triple("Techno", "Electronic", true), Triple("Minimal Techno", "Techno", false),
            Triple("House", "Electronic", true), Triple("Jazz", null, false), Triple("Bebop", "Jazz", false),
        )
        album(AlbumRow(id = "al", name = "Al", genre = "Tango", maxYear = 1999))
        song(SongRow(id = "minimal", albumId = "al", title = "Minimal"))
        song(SongRow(id = "minimal2", albumId = "al", title = "Minimal 2"))
        song(SongRow(id = "bebop", albumId = "al", title = "Bebop"))
        soundGenres("minimal", "Electronic", "Techno", "Minimal Techno")
        soundGenres("minimal2", "Electronic", "Techno", "Minimal Techno")
        soundGenres("bebop", "Jazz", "Bebop")
    }

    @After
    fun tearDown() = library.close()

    private fun albumGenres(vararg names: String) {
        db.syncDao().insertIgnoreAlbumGenres(names.map { AlbumGenreRow("al", "am:" + it.lowercase()) })
    }

    @Test
    fun theAlbumLineShowsTheMostSpecificGenresMainFirstAndNoFileGenre() {
        library.seed { soundSource() }
        albumGenres("Minimal Techno", "Electronic", "Techno", "Jazz", "Bebop")
        val row = db.browseDao().album("al")

        val names = SoundGenres.albumGenres(db, row)

        assertEquals(listOf("Minimal Techno", "Bebop"), names)
        assertEquals("1999 · Minimal Techno, Bebop", AlbumYearGenresLine.text(LocalMapping.album(row, names)))
    }

    @Test
    fun beforeTheSwitchTheAlbumLineIsTheFilesAsBefore() {
        library.seed { genre("g1", "Jazz") }
        db.syncDao().insertIgnoreAlbumGenres(listOf(AlbumGenreRow("al", "g1")))
        val row = db.browseDao().album("al")

        val names = SoundGenres.albumGenres(db, row)

        assertEquals(listOf("Jazz"), names)
        assertEquals("1999 · Tango, Jazz", AlbumYearGenresLine.text(LocalMapping.album(row, names)))
    }

    @Test
    fun eachSongsMainGenreIsItsMostSpecific() {
        assertEquals(
            mapOf("minimal" to "Minimal Techno", "bebop" to "Bebop"),
            SoundGenres.mainGenres(db, listOf("minimal", "bebop", "not-stored")),
        )
    }

    @Test
    fun theStartPagesGenresCountMainGenresOnly() {
        library.seed {
            soundSource()
            facts("minimal") { playCount = 2 }
            facts("minimal2") { playCount = 2 }
            facts("bebop") { playCount = 3 }
        }
        db.syncDao().recountGenres()

        // Minimal Techno's 4 plays, then Bebop's 3; never Electronic or Techno, which every Minimal Techno song also is
        assertEquals(listOf("Minimal Techno", "Bebop"), db.browseDao().topGenreNames(2, null))
    }

    @Test
    fun withFewPlaysTheLargestMostSpecificGenresFillTheStartPage() {
        library.seed { soundSource() }
        db.syncDao().recountGenres()

        // The largest genres with no subgenre in the tree: Electronic (3 songs) and Techno are parents
        assertEquals(listOf("Minimal Techno", "Bebop"), db.browseDao().topGenreNames(4, null))
    }
}
