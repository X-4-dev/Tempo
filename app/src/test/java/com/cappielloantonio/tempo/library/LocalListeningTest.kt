package com.cappielloantonio.tempo.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** Plays, ratings and loves made in Tempo reach the local copy at once (spec §12.2 step 4). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalListeningTest {
    private var library: InMemoryLibrary? = InMemoryLibrary()
    private val db get() = library!!.db

    @After
    fun tearDown() {
        library?.close()
    }

    private fun seeded(withFacts: Boolean = true) = library!!.seed {
        album(AlbumRow(id = "al", name = "Al"))
        song(SongRow(id = "s", albumId = "al", title = "S"))
        if (withFacts) facts("s") { playCount = 1; playDate = 5 }
    }

    private fun facts(column: String): String? =
        db.query("SELECT $column FROM song_facts f JOIN song s ON s.rowid = f.song_rowid WHERE s.id = 's'", null).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    @Test
    fun aPlayCountsAndDatesTheSong() {
        seeded()

        LocalListening.played("s", 100)
        LocalListening.played("s", 200)

        assertEquals("3", facts("play_count"))
        assertEquals("200", facts("play_date"))
    }

    @Test
    fun aRatingIsStored() {
        seeded()

        LocalListening.songRated("s", 4)

        assertEquals("4", facts("rating"))
    }

    @Test
    fun aLoveAndAnUnloveAreStored() {
        seeded()

        LocalListening.songLoved("s", true, 300)
        assertEquals("1", facts("starred"))
        assertEquals("300", facts("starred_at"))

        LocalListening.songLoved("s", false, 400)
        assertEquals("0", facts("starred"))
        assertEquals("the date it was loved on stays", "300", facts("starred_at"))
    }

    @Test
    fun anAlbumRatingIsStored() {
        seeded()

        LocalListening.albumRated("al", 3)

        assertEquals(3, db.query("SELECT rating FROM album WHERE id = 'al'", null).use { it.moveToFirst(); it.getInt(0) })
    }

    @Test
    fun aLovedArtistIsAddedAndRemoved() {
        seeded()
        fun loved() = db.query("SELECT artist_id, starred_at FROM loved_artist", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getLong(1)) } }

        LocalListening.artistLoved("ar", true, 70)
        assertEquals(listOf("ar" to 70L), loved())

        LocalListening.artistLoved("ar", false, 80)
        assertEquals(emptyList<String>(), loved())
    }

    @Test
    fun aSongWithoutFactsGetsThem() {
        seeded(withFacts = false)

        LocalListening.played("s", 100)

        assertEquals("1", facts("play_count"))
        assertEquals("100", facts("play_date"))
    }

    @Test
    fun aSongNotStoredIsIgnored() {
        seeded()

        LocalListening.played("unknown", 100)

        assertEquals(1, db.query("SELECT COUNT(*) FROM song_facts", null).use { it.moveToFirst(); it.getInt(0) })
    }

    @Test
    fun withNoLibraryNothingHappens() {
        library!!.close()
        library = null

        LocalListening.played("s", 100)
        LocalListening.songRated("s", 4)
        LocalListening.albumRated("al", 3)
        LocalListening.songLoved("s", true, 1)
        LocalListening.artistLoved("ar", true, 1)
        LocalListening.albumLoved("al", true, 1)
    }

    // Home's Starred albums read them from the local copy (FOLLOWUPS 1.13, 2)
    @Test
    fun aLovedAlbumIsAddedWithItsDateAndRemoved() {
        seeded()
        fun loved() = db.query("SELECT album_id, starred_at FROM loved_album", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getLong(1)) } }

        LocalListening.albumLoved("al", true, 90)
        assertEquals(listOf("al" to 90L), loved())

        LocalListening.albumLoved("al", false, 95)
        assertEquals(emptyList<Pair<String, Long>>(), loved())
    }

    @Test
    fun eachKindOfChangeIsAnnouncedApart() {
        val loves = LocalListening.lovesChanges().value!!
        val plays = LocalListening.playsChanges().value!!

        LocalListening.checkChanged(loves = false, plays = true)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertEquals(loves, LocalListening.lovesChanges().value)
        assertEquals(plays + 1, LocalListening.playsChanges().value)

        LocalListening.checkChanged(loves = true, plays = false)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertEquals(loves + 1, LocalListening.lovesChanges().value)
        assertEquals(plays + 1, LocalListening.playsChanges().value)
    }
}
