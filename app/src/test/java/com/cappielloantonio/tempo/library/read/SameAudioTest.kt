package com.cappielloantonio.tempo.library.read

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** A list without a recording's repeats (spec 2026-11-09 T8). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SameAudioTest {
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        library = InMemoryLibrary()
    }

    @After
    fun tearDown() = library.close()

    private fun songs(vararg ids: String) = ids.map { Child(id = it) }

    private fun drop(vararg ids: String, present: Set<String> = emptySet()) =
        SameAudio.dropRepeats(library.db.browseDao(), songs(*ids), present).map { it.id }

    @Test
    fun withoutGroupsNothingChanges() {
        assertEquals(listOf("s3", "s1", "s2"), drop("s3", "s1", "s2"))
    }

    @Test
    fun theFirstCopyStaysInTheListsOrder() {
        library.seed { sameAudio("s1", "s3") }
        assertEquals(listOf("s3", "s2"), drop("s3", "s2", "s1"))
    }

    @Test
    fun aLinkStoredOneWayCountsBothWays() {
        library.seed { sameAudio("s3", "s1") }
        assertEquals(listOf("s1", "s2"), drop("s1", "s2", "s3"))
    }

    @Test
    fun aGroupOfThreeKeepsOne() {
        library.seed {
            sameAudio("s1", "s2", "s3")
            sameAudio("s2", "s1", "s3")
            sameAudio("s3", "s1", "s2")
        }
        assertEquals(listOf("s2", "s4"), drop("s2", "s4", "s3", "s1"))
    }

    @Test
    fun aCopyOfAPresentSongGoes() {
        library.seed { sameAudio("seed", "s2") }
        assertEquals(listOf("s1", "s3"), drop("s1", "s2", "s3", present = setOf("seed")))
    }

    @Test
    fun theSameObjectsComeBack() {
        val list = songs("s1", "s2")
        assertSame(list[1], SameAudio.dropRepeats(library.db.browseDao(), list)[1])
    }

    @Test
    fun aPairAcrossChunksIsStillFound() {
        library.seed { sameAudio("x1199", "x0") }
        val kept = drop(*(0 until 1200).map { "x$it" }.toTypedArray())
        assertEquals(1199, kept.size)
        assertFalse("x1199" in kept)
    }

    // Code review: the answer must not depend on whether any unrelated group has synced
    @Test
    fun aPresentOrRepeatedIdGoesWithoutAnyGroups() {
        assertEquals(listOf("s2"), drop("s1", "s2", present = setOf("s1")))
        assertEquals(listOf("s1", "s2"), drop("s1", "s2", "s1"))
    }
}
