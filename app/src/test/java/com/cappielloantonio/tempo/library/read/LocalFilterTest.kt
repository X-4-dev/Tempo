package com.cappielloantonio.tempo.library.read

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** Server-ranked lists show only what the local copy has (plan deviation 22). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalFilterTest {
    private var library: InMemoryLibrary? = null

    @After
    fun tearDown() {
        library?.close()
    }

    private fun album(id: String) = AlbumID3().apply { this.id = id }

    @Test
    fun onlyStoredItemsSurviveInTheirOrder() {
        val library = InMemoryLibrary().also { library = it }
        library.db.syncDao().upsertAlbums(listOf(AlbumRow(id = "a1", name = "A"), AlbumRow(id = "a2", name = "B")))
        library.db.syncDao().upsertArtists(listOf(ArtistRow(id = "r1", name = "R")))
        library.db.syncDao().upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "T")))

        assertEquals(listOf("a2", "a1"), LocalFilter.albums(listOf(album("a9"), album("a2"), album("a1"))).map { it.id })
        assertEquals(listOf("r1"), LocalFilter.artists(listOf(ArtistID3().apply { id = "r2" }, ArtistID3().apply { id = "r1" })).map { it.id })
        assertEquals(listOf("s1"), LocalFilter.songs(listOf(Child("s0"), Child("s1"))).map { it.id })
    }

    @Test
    fun beforeTheStageIsSyncedNothingSurvives() {
        val library = InMemoryLibrary(ready = setOf(Stage.GENRES)).also { library = it }
        library.db.syncDao().upsertAlbums(listOf(AlbumRow(id = "a1", name = "A")))

        assertEquals(emptyList<AlbumID3>(), LocalFilter.albums(listOf(album("a1"))))
    }

    @Test
    fun aThousandIdsAreCheckedInChunks() {
        val library = InMemoryLibrary().also { library = it }
        library.db.syncDao().upsertAlbums((1..950).map { AlbumRow(id = "a$it", name = "A") })

        assertEquals(950, LocalFilter.albums((1..1_000).map { album("a$it") }).size)
    }

    @Test
    fun withoutAnOpenLibraryNothingSurvives() {
        assertEquals(emptyList<AlbumID3>(), LocalFilter.albums(listOf(album("a1"))))
    }
}
