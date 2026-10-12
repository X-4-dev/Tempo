package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.function.Predicate

class StarredSyncTest {

    private fun group(name: String, vararg ids: String) =
        StarredSync.Group(name, ids.map { Child(it) })

    private fun downloaded(vararg ids: String) = Predicate<String> { it in ids }

    @Test
    fun missingSkipsDownloadedSongs() {
        val groups = listOf(group("A", "1", "2", "3"))

        assertEquals(listOf("1", "3"), StarredSync.missing(groups, downloaded("2")).map { it.id })
    }

    @Test
    fun aSongSharedByTwoGroupsIsDownloadedOnce() {
        val groups = listOf(group("Album", "1", "2"), group("Artist", "2", "3"))

        assertEquals(listOf("1", "2", "3"), StarredSync.missing(groups, downloaded()).map { it.id })
    }

    @Test
    fun onlyGroupsWithSomethingToDownloadAreNamed() {
        val groups = listOf(group("Done", "1"), group("Half", "1", "2"), group("Empty"), group("New", "3"))

        assertEquals(listOf("Half", "New"), StarredSync.namesNeedingSync(groups, downloaded("1")))
    }

    @Test
    fun aGroupWithoutANameIsNamedEmpty() {
        val groups = listOf(StarredSync.Group(null, listOf(Child("1"))))

        assertEquals(listOf(""), StarredSync.namesNeedingSync(groups, downloaded()))
    }

    @Test
    fun sampleShowsAtMostThreeNames() {
        assertEquals("A, B", StarredSync.sample(listOf("A", "B"), 3))
        assertEquals("A, B, C", StarredSync.sample(listOf("A", "B", "C"), 3))
        assertEquals("A, B, C…", StarredSync.sample(listOf("A", "B", "C", "D"), 3))
        assertEquals("", StarredSync.sample(emptyList(), 3))
    }
}
