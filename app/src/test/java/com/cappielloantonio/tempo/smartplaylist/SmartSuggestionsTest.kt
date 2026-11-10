package com.cappielloantonio.tempo.smartplaylist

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

/** Values the builder offers while a chip is typed (spec §4). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SmartSuggestionsTest {
    private lateinit var library: InMemoryLibrary
    private val offered = mutableListOf<List<String>>()

    @Before
    fun setUp() {
        library = InMemoryLibrary()
        library.seed {
            artist(ArtistRow(id = "gp", name = "Gotan Project", sortName = "gotan project"))
            artist(ArtistRow(id = "gr", name = "Germ", sortName = "germ"))
            album(AlbumRow(id = "lr", name = "La Revancha del Tango", sortName = "la revancha del tango", albumArtistId = "gp"))
            album(AlbumRow(id = "gm", name = "Germ Album", sortName = "germ album", albumArtistId = "gr"))
        }
    }

    @After
    fun tearDown() = library.close()

    @Test
    fun artistsMatchTheText() {
        SmartSuggestions.artists("gotan", offered::add)
        library.idle()

        assertEquals(listOf(listOf("Gotan Project")), offered)
    }

    // Emulator pass 2026-10-21: typing "Gotan Proj" offered the artists for "G", whose broad read
    // finished last on the readers' pool
    @Test
    fun anOlderArtistsReadThatFinishesLastIsDropped() {
        library.holdReads()
        SmartSuggestions.artists("g", offered::add)
        SmartSuggestions.artists("gotan", offered::add)

        library.runNewestHeldRead()
        library.runHeldRead()

        assertEquals(listOf(listOf("Gotan Project")), offered)
    }

    @Test
    fun anOlderAlbumsReadThatFinishesLastIsDropped() {
        library.holdReads()
        SmartSuggestions.albums("g", offered::add)
        SmartSuggestions.albums("la rev", offered::add)

        library.runNewestHeldRead()
        library.runHeldRead()

        assertEquals(listOf(listOf("La Revancha del Tango")), offered)
    }

    @Test
    fun moodSuggestionsComeFromTheLocalCopy() {
        library.seed {
            album(AlbumRow(id = "al", name = "Al"))
            for (id in listOf("s1", "s2", "s3")) song(com.cappielloantonio.tempo.library.db.SongRow(id = id, albumId = "al", title = id))
            value("s1", com.cappielloantonio.tempo.library.db.SongValueRow.KIND_MOOD, "happy")
            value("s2", com.cappielloantonio.tempo.library.db.SongValueRow.KIND_MOOD, "calm")
            value("s3", com.cappielloantonio.tempo.library.db.SongValueRow.KIND_MOOD, "happy")
            value("s3", com.cappielloantonio.tempo.library.db.SongValueRow.KIND_VOCALS, "female") // another kind: not a mood
        }

        SmartSuggestions.moods(offered::add)
        library.idle()

        assertEquals(listOf(listOf("Calm", "Happy")), offered)
    }

    @Test
    fun distinctValuesSkipScansOneKind() {
        library.seed {
            album(AlbumRow(id = "al", name = "Al"))
            for (id in listOf("s1", "s2")) song(com.cappielloantonio.tempo.library.db.SongRow(id = id, albumId = "al", title = id))
            value("s1", 0, "b"); value("s2", 0, "a"); value("s2", 0, "b"); value("s1", 1, "live")
        }

        assertEquals(listOf("a", "b"), library.db.browseDao().distinctValues(0))
        assertEquals(listOf("live"), library.db.browseDao().distinctValues(1))
        assertEquals(emptyList<String>(), library.db.browseDao().distinctValues(2))
    }
}
