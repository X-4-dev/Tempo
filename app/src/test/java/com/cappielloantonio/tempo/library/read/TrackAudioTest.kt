package com.cappielloantonio.tempo.library.read

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** What Track info shows of a song's AudioMuse values, read from the local copy (spec 2026-11-22 §5.5). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class TrackAudioTest {
    private val library = InMemoryLibrary()

    @After
    fun tearDown() = library.close()

    @Test
    fun aSongsValuesComeAsStoredAndSpelled() {
        library.seed {
            album(AlbumRow(id = "al", name = "Al"))
            song(SongRow(id = "s1", albumId = "al", title = "One"))
            soundGenres("s1", "Electronic", "Techno", "Minimal Techno")
            genreTree(Triple("Electronic", null, false), Triple("Techno", "Electronic", true), Triple("Minimal Techno", "Techno", false))
            soundSource()
            value("s1", SongValueRow.KIND_MOOD, "happy")
            value("s1", SongValueRow.KIND_MOOD, "dark")
            value("s1", SongValueRow.KIND_INSTRUMENT, "drum machine")
            value("s1", SongValueRow.KIND_INSTRUMENT, "synthesizer")
            label(SongValueRow.KIND_INSTRUMENT, "Drum Machine")
            value("s1", SongValueRow.KIND_VOCALS, "female")
            facts("s1") { bpm = 128 }
        }

        val audio = TrackAudio.read(library.db, "s1")!!

        assertEquals(listOf("Electronic", "Techno", "Minimal Techno"), audio.genres)
        assertEquals("Techno › Minimal Techno", audio.genreSong)
        assertEquals(listOf("Dark", "Happy"), audio.moods)
        // An instrument without a stored spelling shows as stored
        assertEquals(listOf("Drum Machine", "synthesizer"), audio.instruments)
        assertEquals("female", audio.vocals)
        assertEquals(128, audio.bpm)
    }

    @Test
    fun aSongWithoutValuesHasEmptyOnes() {
        library.seed {
            album(AlbumRow(id = "al", name = "Al"))
            song(SongRow(id = "s1", albumId = "al", title = "One"))
        }

        val audio = TrackAudio.read(library.db, "s1")!!

        assertEquals(emptyList<String>(), audio.genres)
        assertEquals(emptyList<String>(), audio.moods)
        assertNull(audio.vocals)
        assertNull(audio.bpm)
    }

    @Test
    fun aSongNotInTheLibraryShowsDashes() {
        assertNull(TrackAudio.read(library.db, "missing"))
    }

    @Test
    fun beforeTheSwitchTheFileGenresAreNotTheSongsGenre() {
        library.seed {
            genre("g1", "Jazz")
            album(AlbumRow(id = "al", name = "Al"))
            song(SongRow(id = "s1", albumId = "al", title = "One"), genres = listOf("g1"))
        }

        val audio = TrackAudio.read(library.db, "s1")!!

        assertEquals(emptyList<String>(), audio.genres)
        assertNull(audio.genreSong)
    }
}
