package com.cappielloantonio.tempo.sonic

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.read.LocalStarred
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SonicMatch
import com.cappielloantonio.tempo.subsonic.models.Starred2
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** AudioMuse's songs, turned into the phone's own (spec 2026-11-09 §5.4). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SonicResolveTest {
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
        }
    }

    @After
    fun tearDown() {
        LocalStarred.clear()
        library.close()
        server.close()
    }

    private fun match(id: String, title: String = "Server title") = SonicMatch().apply { entry = Child(id = id).apply { this.title = title } }

    // As Gson builds it from an entry without an id: Child.id is declared non-null, Gson sets it null anyway
    private fun withoutId(): SonicMatch = com.google.gson.Gson().fromJson("""{"entry":{"title":"No id"}}""", SonicMatch::class.java)

    private fun resolve(vararg ids: String, lib: Int? = null, keepUnsynced: Boolean = true, dropRepeats: Boolean = true, present: Set<String> = emptySet()) =
        SonicResolve.resolve(library.db, ids.map { match(it) }, lib, keepUnsynced, dropRepeats, present)

    @Test
    fun keepsTheServersOrder() {
        assertEquals(listOf("s3", "s1", "s2"), resolve("s3", "s1", "s2").songs.map { it.id })
    }

    @Test
    fun syncedSongsCarryLocalTagsRatingAndStar() {
        library.seed { facts("s1") { rating = 4 } }
        LocalStarred.remember(Starred2().apply { songs = listOf(Child(id = "s1")) })
        val song = resolve("s1").songs.single()
        assertEquals("Local s1", song.title)
        assertEquals(4, song.userRating)
        assertNotNull(song.starred)
    }

    @Test
    fun songsOutsideTheMusicFolderAreDropped() {
        val r = resolve("s4", "s1", lib = 1)
        assertEquals(listOf("s1"), r.songs.map { it.id })
        assertEquals(0, r.notInLibrary)
    }

    @Test
    fun unsyncedSongsFallBackToTheServersChild() {
        val r = SonicResolve.resolve(library.db, listOf(match("x9", "New")), 1)
        assertEquals(listOf("x9"), r.songs.map { it.id })
        assertEquals("New", r.songs.single().title)
        assertEquals(0, r.notInLibrary)
    }

    @Test
    fun unsyncedSongsAreDroppedAndCountedWhenAsked() {
        val r = resolve("x9", "s1", "x8", keepUnsynced = false)
        assertEquals(listOf("s1"), r.songs.map { it.id })
        assertEquals(2, r.notInLibrary)
    }

    @Test
    fun malformedItemsAndRepeatsAreSkipped() {
        val matches = listOf(SonicMatch(), withoutId(), match("s1"), match("s1"))
        assertEquals(listOf("s1"), SonicResolve.resolve(library.db, matches, null).songs.map { it.id })
    }

    @Test
    fun withoutALibraryEveryEntryIsKept() {
        val r = SonicResolve.resolve(null, listOf(match("x9"), match("s1")), null)
        assertEquals(listOf("x9", "s1"), r.songs.map { it.id })
        assertEquals("Server title", r.songs[1].title)
    }

    @Test
    fun sameAudioRepeatsAreDropped() {
        library.seed { sameAudio("s1", "s3") }
        assertEquals(listOf("s1", "s2"), resolve("s1", "s2", "s3").songs.map { it.id })
    }

    @Test
    fun aRepeatOutsideTheMusicFolderDoesNotHideTheCopyInIt() {
        library.seed { sameAudio("s4", "s1") }
        assertEquals(listOf("s1"), resolve("s4", "s1", lib = 1).songs.map { it.id })
    }

    @Test
    fun anUnsyncedEntryCountsToo() {
        library.seed { sameAudio("s1", "u9") }
        assertEquals(listOf("u9", "s2"), resolve("u9", "s2", "s1").songs.map { it.id })
    }

    @Test
    fun presentIdsHideTheirCopies() {
        library.seed { sameAudio("s1", "s2") }
        assertEquals(listOf("s3"), resolve("s2", "s3", present = setOf("s1")).songs.map { it.id })
    }

    @Test
    fun repeatsStayWhenAskedTo() {
        library.seed { sameAudio("s1", "s3") }
        assertEquals(listOf("s1", "s2", "s3"), resolve("s1", "s2", "s3", dropRepeats = false).songs.map { it.id })
    }

    @Test
    fun withoutTheLocalCopyNothingIsDropped() {
        library.seed { sameAudio("s1", "s3") }
        assertEquals(listOf("s1", "s3"), SonicResolve.resolve(null, listOf(match("s1"), match("s3")), null).songs.map { it.id })
    }
}
