package com.cappielloantonio.tempo.search

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** A scope larger than SQL literals could carry (code health LIB-P7). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SearchScopeSizeTest {
    private val library = InMemoryLibrary()

    @After
    fun tearDown() {
        SearchSql.jsonIds = true
        library.close()
    }

    private fun found(): List<String> {
        library.db.syncDao().upsertAlbums(listOf(AlbumRow(id = "a", name = "A")))
        library.db.syncDao().upsertSongs(listOf(SongRow(id = "last", albumId = "a", title = "Last")))
        // 25,000 songs in the scope, the stored one last: past the 20,000 literals stopped at
        val ids = List(25_000) { "s$it" } + "last"
        val spec = SearchSpec(scope = SearchScope(SearchScope.Kind.SONGS, "Big playlist", ids))
        return SearchSql.songParts(spec, null, null).flatMap { part ->
            library.db.browseDao().searchSongsRaw(part.select(10, 0)).map { it.id }
        }
    }

    @Test
    fun aScopeOfMoreThanTwentyThousandSongsFindsTheLastOne() {
        assertEquals(listOf("last"), found())
    }

    @Test
    fun withoutJsonTheLiteralsStillStopAtTheirCap() {
        // A SQLite without JSON: as before, the first MAX_IDS only
        SearchSql.jsonIds = false
        assertEquals(emptyList<String>(), found())
    }
}
