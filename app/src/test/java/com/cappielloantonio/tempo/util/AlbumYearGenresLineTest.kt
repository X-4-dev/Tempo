package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ItemGenre
import org.junit.Assert.assertEquals
import org.junit.Test

/** The album's year and genres on one line, on the album page and the player. */
class AlbumYearGenresLineTest {
    private fun album(year: Int = 0, genre: String? = null, vararg genres: String) = AlbumID3().apply {
        this.year = year
        this.genre = genre
        this.genres = genres.map { name -> ItemGenre().apply { this.name = name } }
    }

    @Test
    fun yearAndGenres() = assertEquals("1959 · Jazz, Blues", AlbumYearGenresLine.text(album(1959, "Jazz", "Jazz", "Blues")))

    @Test
    fun yearAlone() = assertEquals("1959", AlbumYearGenresLine.text(album(1959)))

    @Test
    fun genresAloneWithoutAYear() = assertEquals("Jazz", AlbumYearGenresLine.text(album(0, null, "Jazz")))

    @Test
    fun noRepeatsInAnotherCaseOrEmptyNames() =
            assertEquals("1970 · Funk, Soul, Jazz", AlbumYearGenresLine.text(album(1970, "Funk", "funk", "Soul", "", "Jazz")))

    // Tags carry up to five genres; the line shows them all and stops there
    @Test
    fun atMostFiveGenres() =
            assertEquals("1959 · Jazz, Latin, Pop, Salsa, Tango",
                    AlbumYearGenresLine.text(album(1959, "Jazz", "Jazz", "Latin", "Pop", "Salsa", "Tango", "Bolero")))

    @Test
    fun nothingKnownIsEmpty() = assertEquals("", AlbumYearGenresLine.text(album()))
}
