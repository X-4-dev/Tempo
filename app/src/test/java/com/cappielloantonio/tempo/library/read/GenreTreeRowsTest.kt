package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.db.GenreNodeRow
import com.cappielloantonio.tempo.subsonic.models.Genre
import org.junit.Assert.assertEquals
import org.junit.Test

/** The "See all" genres page as a tree (owner 2026-11-22, board 4). */
class GenreTreeRowsTest {
    private fun node(name: String, parent: String?, level: Int) = GenreNodeRow(name, name.lowercase(), parent, level, false)

    private val tree = listOf(
        node("Jazz", null, 1),
        node("Vocal Jazz", "Jazz", 2),
        node("Bebop", "Jazz", 2),
        node("Hard Bop", "Bebop", 3),
        node("Blues", null, 1),
        node("Polka", null, 1),
        node("Swing", "Jazz", 2),
    )

    private fun genre(name: String, songs: Int) = Genre().apply { genre = name; songCount = songs; albumCount = 1 }

    // Polka and Swing have no songs
    private val genres = listOf(genre("Jazz", 9), genre("Vocal Jazz", 2), genre("bebop", 5), genre("Hard Bop", 3), genre("Blues", 4), genre("Polka", 0))

    private fun shown(open: Set<String>) = GenreTreeRows.rows(tree, genres, open).map { "  ".repeat(it.depth) + it.genre.genre + (if (it.hasChildren) (if (it.open) " -" else " +") else "") }

    @Test
    fun closedTheFamiliesShowInNameOrder() {
        assertEquals(listOf("Blues", "Jazz +"), shown(emptySet()))
    }

    @Test
    fun anOpenFamilyShowsItsSubgenresInNameOrderAndOnlyThoseWithSongs() {
        assertEquals(listOf("Blues", "Jazz -", "  bebop +", "  Vocal Jazz"), shown(setOf("jazz")))
    }

    @Test
    fun anOpenSubgenreShowsItsSpecificsUnderIt() {
        assertEquals(listOf("Blues", "Jazz -", "  bebop -", "    Hard Bop", "  Vocal Jazz"), shown(setOf("jazz", "bebop")))
    }

    @Test
    fun anOpenSubgenreUnderAClosedFamilyStaysHidden() {
        assertEquals(listOf("Blues", "Jazz +"), shown(setOf("bebop")))
    }

    @Test
    fun theRowCarriesTheLibrarysGenreForItsPage() {
        val jazz = GenreTreeRows.rows(tree, genres, emptySet()).single { it.genre.genre == "Jazz" }
        assertEquals(9, jazz.genre.songCount)
        assertEquals("jazz", jazz.key)
    }
}
