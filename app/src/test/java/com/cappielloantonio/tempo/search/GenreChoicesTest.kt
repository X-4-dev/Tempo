package com.cappielloantonio.tempo.search

import com.cappielloantonio.tempo.library.db.GenreNodeRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The filter sheet's Genre chips, layout A (owner 2026-11-22, spec §5.6). */
class GenreChoicesTest {
    private val tree = listOf(
        node("Jazz", null, 1),
        node("Bebop", "Jazz", 2),
        node("Hard Bop", "Bebop", 3),
        node("Post-Bop", "Bebop", 3),
        node("Free Jazz", "Jazz", 2),
        node("Electronic", null, 1),
        node("Techno", "Electronic", 2, promoted = true),
        node("Minimal Techno", "Techno", 3),
        node("Blues", null, 1),
        node("Polka", null, 1), // no song: never offered
    )

    // Song counts of the genres the library has
    private val present = mapOf(
        "Jazz" to 50, "Bebop" to 10, "Hard Bop" to 4, "Post-Bop" to 6, "Free Jazz" to 30,
        "Electronic" to 80, "Techno" to 40, "Minimal Techno" to 12, "Blues" to 5,
    )

    private fun node(name: String, parent: String?, level: Int, promoted: Boolean = false) =
        GenreNodeRow(name, name.lowercase(), parent, level, promoted)

    @Test
    fun theFamiliesAreTheTopLevelGenresTheLibraryHasInNameOrder() {
        val layout = GenreChoices.layout(tree, present, emptySet(), null)

        assertEquals(listOf("Blues", "Electronic", "Jazz"), layout.families.map { it.name })
        assertTrue(layout.families.none { it.marked })
        assertNull(layout.open)
    }

    @Test
    fun anOpenFamilyShowsItsSubgenresMostSongsFirst() {
        val layout = GenreChoices.layout(tree, present, emptySet(), "Jazz")

        assertEquals("Jazz", layout.open!!.name)
        assertFalse(layout.open!!.on)
        assertEquals(listOf("Free Jazz", "Bebop"), layout.open!!.subgenres.map { it.name })
        assertTrue(layout.within.isEmpty())
    }

    @Test
    fun aChosenSubgenreShowsItsSpecificsAndMarksItsFamily() {
        val layout = GenreChoices.layout(tree, present, setOf("Bebop"), "Jazz")

        assertTrue(layout.families.single { it.name == "Jazz" }.marked)
        assertTrue(layout.open!!.subgenres.single { it.name == "Bebop" }.on)
        assertEquals(listOf("Bebop"), layout.within.map { it.parent })
        assertEquals(listOf("Post-Bop", "Hard Bop"), layout.within.single().chips.map { it.name })
    }

    @Test
    fun aChosenSpecificKeepsItsSubgenreOpenUnderneath() {
        val layout = GenreChoices.layout(tree, present, setOf("Minimal Techno"), "Electronic")

        assertTrue(layout.families.single { it.name == "Electronic" }.marked)
        assertEquals(listOf("Techno"), layout.within.map { it.parent })
        assertTrue(layout.within.single().chips.single().on)
    }

    @Test
    fun theFamilyItselfCanBeChosenAndCaseDoesNotMatter() {
        val layout = GenreChoices.layout(tree, present, setOf("jazz"), "Jazz")

        assertTrue(layout.open!!.on)
        assertTrue(layout.families.single { it.name == "Jazz" }.marked)
    }

    @Test
    fun aChosenGenreOutsideTheTreeStaysOfferedToUnchoose() {
        val layout = GenreChoices.layout(tree, present, setOf("Tango", "Bebop"), null)

        assertEquals(listOf("Tango"), layout.others.map { it.name })
        assertTrue(layout.others.single().on)
    }

    @Test
    fun anOpenFamilyTheLibraryLacksIsClosed() {
        assertNull(GenreChoices.layout(tree, present, emptySet(), "Polka").open)
    }

    @Test
    fun theChosenSummaryIsInNameOrder() {
        assertEquals("Bebop · Techno", GenreChoices.summary(setOf("Techno", "Bebop")))
        assertEquals("", GenreChoices.summary(emptySet()))
    }

    @Test
    fun withoutATreeThereIsNoFamilyLayout() {
        assertFalse(GenreChoices.usesTree(emptyList(), sound = true))
        assertFalse(GenreChoices.usesTree(tree, sound = false))
        assertTrue(GenreChoices.usesTree(tree, sound = true))
    }

    @Test
    fun aFamilyWithoutSubgenresHereHasNothingToOpen() {
        // Children's and Comedy had an arrow that opened only their All chip (device check 2026-11-23)
        val layout = GenreChoices.layout(tree, present, emptySet(), null)

        assertTrue(layout.families.single { it.name == "Jazz" }.hasChildren)
        assertFalse(layout.families.single { it.name == "Blues" }.hasChildren)
    }
}
