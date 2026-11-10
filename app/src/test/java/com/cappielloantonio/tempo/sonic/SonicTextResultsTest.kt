package com.cappielloantonio.tempo.sonic

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.library.read.LocalStarred
import com.cappielloantonio.tempo.search.SearchFilters
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SonicMatch
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** Search by sound's answer as the list shows it: resolved, then narrowed by the Search filters on the phone (plan 3, T4). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SonicTextResultsTest {
    private lateinit var server: FakeSubsonic
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        library = InMemoryLibrary()
        library.seed {
            library(1); library(2)
            album(AlbumRow(id = "al1", name = "First", libraryId = 1))
            album(AlbumRow(id = "al2", name = "Second", libraryId = 2))
            for (id in listOf("s1", "s2", "s3")) song(SongRow(id = id, albumId = "al1", title = "Local $id", libraryId = 1))
            song(SongRow(id = "s4", albumId = "al2", title = "Local s4", libraryId = 2))
            value("s1", SongValueRow.KIND_MOOD, "calm")
            value("s1", SongValueRow.KIND_VOCALS, "female")
            facts("s1") { bpm = 99 }
            value("s2", SongValueRow.KIND_MOOD, "energetic")
            value("s2", SongValueRow.KIND_VOCALS, "male")
            facts("s2") { bpm = 128 }
            value("s3", SongValueRow.KIND_MOOD, "calm")
            value("s3", SongValueRow.KIND_VOCALS, "instrumental")
            facts("s3") { bpm = null }
        }
    }

    @After
    fun tearDown() {
        LocalStarred.clear()
        library.close()
        server.close()
    }

    private fun matches(vararg ids: String) = ids.map { id -> SonicMatch().apply { entry = Child(id = id).apply { title = "Server $id" } } }

    private fun shown(vararg ids: String, filters: SearchFilters = SearchFilters(), lib: Int? = null, downloaded: Collection<String>? = null) =
        SonicTextResults.shown(library.db, matches(*ids), filters, lib, downloaded)

    @Test
    fun withoutFiltersEverySongInTheServersOrder() {
        val r = shown("s3", "x9", "s1")
        assertEquals(listOf("s3", "x9", "s1"), r.songs.map { it.id })
        assertEquals(0, r.notInLibrary)
    }

    @Test
    fun aMoodFilterKeepsTheOrderAndDropsTheRest() {
        assertEquals(listOf("s3", "s1"), shown("s3", "s2", "s1", filters = SearchFilters(moods = setOf("calm"))).songs.map { it.id })
    }

    @Test
    fun vocalsAndBpmFilters() {
        assertEquals(listOf("s1"), shown("s3", "s2", "s1", filters = SearchFilters(vocals = setOf("female"))).songs.map { it.id })
        assertEquals(listOf("s2"), shown("s3", "s2", "s1", filters = SearchFilters().withBpm(120, 140)).songs.map { it.id })
        // A song without a BPM never matches a range
        assertEquals(listOf("s1"), shown("s3", "s1", filters = SearchFilters().withBpm(null, 119)).songs.map { it.id })
    }

    @Test
    fun aRangeTypedTheWrongWayRoundStillApplies() {
        assertEquals(listOf("s2"), shown("s3", "s2", "s1", filters = SearchFilters().withBpmAsTyped(140, 120)).songs.map { it.id })
    }

    @Test
    fun aFilterDropsAndCountsUnsyncedSongs() {
        val r = shown("x9", "s1", "x8", filters = SearchFilters(moods = setOf("calm")))
        assertEquals(listOf("s1"), r.songs.map { it.id })
        assertEquals(2, r.notInLibrary)
    }

    @Test
    fun theDownloadedFilterUsesTheGivenIds() {
        assertEquals(listOf("s1"), shown("s3", "s1", filters = SearchFilters.downloadedOnly(), downloaded = listOf("s1")).songs.map { it.id })
    }

    @Test
    fun songsOutsideTheMusicFolderAreNeverCounted() {
        val plain = shown("s4", "s1", lib = 1)
        assertEquals(listOf("s1"), plain.songs.map { it.id })
        assertEquals(0, plain.notInLibrary)
        val filtered = shown("s4", "s3", "s1", filters = SearchFilters(moods = setOf("calm")), lib = 1)
        assertEquals(listOf("s3", "s1"), filtered.songs.map { it.id })
        assertEquals(0, filtered.notInLibrary)
    }

    @Test
    fun filtersThatLeaveNothingAreEmptyWithTheCount() {
        val r = shown("s1", "x9", filters = SearchFilters(vocals = setOf("male")))
        assertEquals(emptyList<String>(), r.songs.map { it.id })
        assertEquals(1, r.notInLibrary)
    }

    @Test
    fun withoutALibraryAFilterCanCheckNothing() {
        val r = SonicTextResults.shown(null, matches("s1", "x9"), SearchFilters(moods = setOf("calm")), null, null)
        assertEquals(emptyList<String>(), r.songs.map { it.id })
        assertEquals(2, r.notInLibrary)
        val plain = SonicTextResults.shown(null, matches("s1", "x9"), SearchFilters(), null, null)
        assertEquals(listOf("s1", "x9"), plain.songs.map { it.id })
    }
}
