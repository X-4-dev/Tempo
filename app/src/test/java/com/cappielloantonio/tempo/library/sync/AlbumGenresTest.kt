package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.db.GenreNodeRow
import com.cappielloantonio.tempo.library.read.GenreTreeText
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** An album's sound genres from its tracks' (spec 2026-11-22 §5.2): a third of its tracks, and its main genre first. */
class AlbumGenresTest {
    private fun node(name: String, parent: String?, level: Int, promoted: Boolean = false) =
        GenreNodeRow(name, name.lowercase(Locale.ROOT), parent, level, promoted)

    private val tree = GenreTreeText.byKey(listOf(
        node("Electronic", null, 1),
        node("Techno", "Electronic", 2, promoted = true),
        node("Minimal Techno", "Techno", 3),
        node("Jazz", null, 1),
        node("Bebop", "Jazz", 2),
    ))

    private val minimal = listOf("Electronic", "Techno", "Minimal Techno")
    private val bebop = listOf("Jazz", "Bebop")

    @Test
    fun theMainGenreComesFirstThenTheOthersByShare() {
        assertEquals(
            listOf("Minimal Techno", "Electronic", "Techno", "Jazz", "Bebop"),
            AlbumGenres.of(listOf(minimal, minimal, bebop), tree),
        )
    }

    @Test
    fun aGenreUnderAThirdIsLeftOut() {
        assertEquals(
            listOf("Minimal Techno", "Electronic", "Techno"),
            AlbumGenres.of(listOf(minimal, minimal, minimal, bebop), tree),
        )
    }

    @Test
    fun twelveDifferentGenresKeepOnlyTheFirstTracksMainGenre() {
        val tracks = (1..12).map { listOf("G$it") }

        assertEquals(listOf("G1"), AlbumGenres.of(tracks, tree))
    }

    @Test
    fun aTieGoesToTheFirstTracksMainGenre() {
        assertEquals(listOf("Bebop", "Jazz", "Electronic", "Techno", "Minimal Techno"), AlbumGenres.of(listOf(bebop, minimal), tree))
    }

    @Test
    fun tracksWithoutGenresDoNotCount() {
        // A track AudioMuse hasn't analysed yet doesn't dilute the analysed ones
        assertEquals(listOf("Bebop", "Jazz"), AlbumGenres.of(listOf(bebop, emptyList(), emptyList(), emptyList()), tree))
    }

    @Test
    fun noGenresAtAll() {
        assertEquals(emptyList<String>(), AlbumGenres.of(listOf(emptyList(), emptyList()), tree))
    }
}
