package com.cappielloantonio.tempo.viewmodel

import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.util.Constants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Downloads page's rows, worked out once per list and level (code health UI-D). */
class DownloadRowsTest {
    private fun song(id: String, album: String, artist: String, disc: Int? = 1, year: Int? = 1959, genre: String? = "Jazz") = Child(id).apply {
        title = "Song $id"
        this.album = album
        albumId = "al-$album"
        this.artist = artist
        artistId = "ar-$artist"
        discNumber = disc
        this.year = year
        this.genre = genre
    }

    private val library = listOf(
        song("k1", "Kind of Blue", "Miles Davis"),
        song("a1", "A Love Supreme", "John Coltrane", year = 1965),
        song("k2", "Kind of Blue", "Miles Davis", disc = 2),
        song("a2", "A Love Supreme", "John Coltrane", year = 1965, genre = null),
    )

    @Test
    fun aGroupsRowHoldsItsSongsInTheDownloadsOrderAndCountsThem() {
        val rows = DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null, library)

        assertEquals(Constants.DOWNLOAD_TYPE_ALBUM, rows.view)
        assertEquals(listOf("al-Kind of Blue", "al-A Love Supreme"), rows.rows.map { it.key })
        assertEquals(listOf(listOf("k1", "k2"), listOf("a1", "a2")), rows.rows.map { row -> row.songs.map { it.id } })
    }

    @Test
    fun songsWithoutTheGroupsValueAreLeftOutOfItsRows() {
        val rows = DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, null, library)

        assertEquals(listOf("Jazz"), rows.rows.map { it.key })
        assertEquals(3, rows.get(0).songs.size)
    }

    @Test
    fun insideAGroupTheShuffleIsItsSongsAndOnTheFirstLevelAll() {
        assertEquals(listOf("a1", "a2"), DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_YEAR, "1965", library).shuffling.map { it.id })
        assertEquals(4, DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null, library).shuffling.size)
    }

    @Test
    fun songsMarkTheirAlbumGroupsStartAndWhetherItHasSeveralDiscs() {
        val sorted = listOf(library[0], library[2], library[1], library[3])
        val rows = DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null, sorted)

        assertEquals(listOf(true, false, true, false), rows.rows.map { it.startsGroup })
        assertEquals(listOf(true, true, false, false), rows.rows.map { it.severalDiscs })
    }

    @Test
    fun theSamePageIsTheSameGroupingAndGroupOpened() {
        val albums = DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null, library)
        assertTrue(albums.samePage(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null, library.take(1))))
        assertFalse(albums.samePage(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, "al-Kind of Blue", library)))
    }

    @Test
    fun noDownloadsYetIsNoRows() {
        assertEquals(0, DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null, null).size())
    }

    // ---- Sound genres (spec 2026-11-22 §5.4) ----

    @Test
    fun groupsByMainGenre() {
        val main = mapOf("k1" to "Bebop", "k2" to "Bebop", "a1" to "Free Jazz")

        val rows = DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, null, library, main)

        assertEquals(listOf("Bebop", "Free Jazz"), rows.rows.map { it.key })
        assertEquals(listOf(listOf("k1", "k2"), listOf("a1")), rows.rows.map { row -> row.songs.map { it.id } })
        // A group opened lists its songs
        val bebop = DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, "Bebop", library, main)
        assertEquals(listOf("k1", "k2"), bebop.rows.map { it.key })
    }

    @Test
    fun aDownloadNotInTheLibraryKeepsItsFileGenre() {
        val main = mapOf("k1" to "Bebop")

        val rows = DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, null, library, main)

        // k2 and a1 aren't in the library's copy: their file genre, Jazz; a2 has none
        assertEquals(listOf("Bebop", "Jazz"), rows.rows.map { it.key })
        assertEquals(listOf(listOf("k1"), listOf("a1", "k2")), rows.rows.map { row -> row.songs.map { it.id } })
    }
}
