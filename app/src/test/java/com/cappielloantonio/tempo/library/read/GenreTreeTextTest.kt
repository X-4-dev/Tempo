package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.db.GenreNodeRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/** Track info's Genre song row and a song's main genre (spec 2026-11-22 §5.4, §5.5). */
class GenreTreeTextTest {
    private fun node(name: String, parent: String?, level: Int, promoted: Boolean = false) =
        GenreNodeRow(name, name.lowercase(Locale.ROOT), parent, level, promoted)

    private val tree = GenreTreeText.byKey(listOf(
        node("Electronic", null, 1),
        node("Techno", "Electronic", 2, promoted = true),
        node("Minimal Techno", "Techno", 3),
        node("Rock", null, 1),
        node("Punk", "Rock", 2, promoted = true),
        node("Jazz", null, 1),
        node("Bebop", "Jazz", 2),
    ))

    @Test
    fun aBranchDropsItsAncestorsAndAHiddenTop() {
        assertEquals("Techno › Minimal Techno", GenreTreeText.collapse(listOf("Electronic", "Techno", "Minimal Techno"), tree))
    }

    @Test
    fun aTopGenreAloneStays() {
        assertEquals("Electronic", GenreTreeText.collapse(listOf("Electronic"), tree))
    }

    @Test
    fun aPromotedGenreShowsAlone() {
        assertEquals("Punk", GenreTreeText.collapse(listOf("Rock", "Punk"), tree))
    }

    @Test
    fun branchesJoinInRankOrder() {
        assertEquals("Jazz › Bebop · Techno", GenreTreeText.collapse(listOf("Jazz", "Bebop", "Electronic", "Techno"), tree))
    }

    @Test
    fun aGenreNotInTheTreeShowsAsItIs() {
        assertEquals("Vaporwave", GenreTreeText.collapse(listOf("Vaporwave"), tree))
    }

    @Test
    fun withoutATreeTheGenresAreListed() {
        assertEquals("Electronic, Techno", GenreTreeText.collapse(listOf("Electronic", "Techno"), null))
        assertEquals("Electronic, Techno", GenreTreeText.collapse(listOf("Electronic", "Techno"), emptyMap()))
    }

    @Test
    fun noGenresIsNull() {
        assertNull(GenreTreeText.collapse(emptyList(), tree))
        assertNull(GenreTreeText.mainGenre(emptyList(), tree))
    }

    @Test
    fun theMainGenreIsTheMostSpecific() {
        assertEquals("Minimal Techno", GenreTreeText.mainGenre(listOf("Electronic", "Techno", "Minimal Techno"), tree))
        assertEquals("Bebop", GenreTreeText.mainGenre(listOf("Jazz", "Bebop", "Electronic", "Techno"), tree))
        assertEquals("Electronic", GenreTreeText.mainGenre(listOf("Electronic"), tree))
    }

    @Test
    fun namesMatchTheTreeWithoutCase() {
        assertEquals("Techno › Minimal Techno", GenreTreeText.collapse(listOf("electronic", "techno", "minimal techno"), tree))
    }
}
