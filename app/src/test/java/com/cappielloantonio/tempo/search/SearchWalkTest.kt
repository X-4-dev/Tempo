package com.cappielloantonio.tempo.search

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * PERF-1: the songs a search lists are the same, in the same order, whichever way the query reads
 * them: driven by the word matches and sorted, or walking an order index and testing the words and
 * filters as rowid sets; with a genre read by the song ids or by the genre rows' song rowids.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SearchWalkTest {
    private lateinit var library: InMemoryLibrary

    private val titles = listOf(
        "Love", "Love Me Do", "Lovers' Lies", "Endless Love", "Love Will Tear Us Apart", "Crazy Little Thing Called Love",
        "Tango del amor", "Lovely Day", "Glove Box", "Love Love Love", "Milonga", "Slave to Love", "#Loveme2", "Love Shack",
    )

    @Before
    fun setUp() {
        library = InMemoryLibrary()
        library.seed {
            library(1)
            library(2)
            genre("g-tango", "Tango")
            genre("g-pop", "Pop")
            genre("g-rock", "Rock")
            album(AlbumRow(id = "al1", name = "Lovesongs", sortName = "lovesongs", libraryId = 1))
            album(AlbumRow(id = "al2", name = "Hits", sortName = "hits", libraryId = 2))
            var n = 0
            for (round in 0 until 3) {
                for (title in titles) {
                    n++
                    val id = "s%03d".format(n)
                    val genres = when (n % 4) {
                        0 -> listOf("g-tango")
                        1 -> listOf("g-pop", "g-rock")
                        2 -> listOf("g-pop")
                        else -> emptyList()
                    }
                    song(
                        SongRow(
                            id = id, albumId = if (n % 3 == 0) "al2" else "al1", title = title, sortTitle = title.lowercase(),
                            artist = if (n % 5 == 0) "Love Unlimited" else "Band $round", album = if (n % 3 == 0) "Hits" else "Lovesongs",
                            year = 1960 + (n * 7) % 50, createdAt = (n * 13 % 41).toLong(), libraryId = if (n % 3 == 0) 2 else 1,
                        ),
                        genres = genres,
                    )
                    if (n % 6 == 0) facts(id) { starred = true; rating = 5; playCount = n.toLong() }
                    if (n % 7 == 0) facts(id) { playCount = 3 }
                    if (n % 5 == 0) value(id, SongValueRow.KIND_ALBUM_TYPE, "live")
                }
            }
        }
    }

    @After
    fun tearDown() {
        SearchSql.genreRowids = false
        library.close()
    }

    private fun ids(spec: SearchSpec, lib: Int?, walk: Boolean): List<String> =
        SearchSql.songParts(spec, lib, null, false, walk).flatMap { part -> library.db.browseDao().searchSongsRaw(part.select(1_000, 0)).map { it.id } }

    private val specs: List<SearchSpec> by lazy {
        val filters = listOf(
            SearchFilters(),
            SearchFilters(genres = setOf("Pop")),
            SearchFilters(genres = setOf("Pop", "Tango")),
            SearchFilters(yearFrom = 1970, yearTo = 1989),
            SearchFilters(yearFrom = 1990),
            SearchFilters(yearTo = 1975),
            SearchFilters(starred = true),
            SearchFilters(ratedFourPlus = true),
            SearchFilters(neverPlayed = true),
            SearchFilters(releaseTypes = setOf("live")),
            SearchFilters(genres = setOf("Pop"), yearFrom = 1965, yearTo = 1995, neverPlayed = true),
        )
        val sorts = listOf(SearchSort.BEST_MATCH, SearchSort.NAME, SearchSort.YEAR, SearchSort.RECENTLY_ADDED)
        buildList {
            for (text in listOf("love", "lov", "love love", "tango")) for (f in filters) for (s in sorts) add(SearchSpec(text, SearchType.SONGS, f, s))
        }
    }

    @Test
    fun walkingAnIndexListsTheSameSongsInTheSameOrder() {
        SearchSql.genreRowids = true
        var compared = 0
        for (lib in listOf(null, 1)) {
            for (spec in specs) {
                assertTrue(SearchSql.mayWalkWords(spec))
                val sorted = ids(spec, lib, walk = false)
                val walked = ids(spec, lib, walk = true)
                assertEquals("$spec in library $lib", sorted, walked)
                if (sorted.isNotEmpty()) compared++
            }
        }
        assertTrue("only $compared lists had songs", compared > specs.size)
    }

    @Test
    fun aGenreReadByItsRowsRowidsListsTheSameSongs() {
        for (spec in specs.filter { it.filters.genres.isNotEmpty() } + SearchSpec("", SearchType.SONGS, SearchFilters(genres = setOf("Pop")), SearchSort.NAME)) {
            SearchSql.genreRowids = false
            val byIds = ids(spec, null, walk = false)
            SearchSql.genreRowids = true
            assertEquals(spec.toString(), byIds, ids(spec, null, walk = false))
        }
    }

    @Test
    fun aSearchDecidesItsWalkOnceNotOnEveryPage() {
        // Code review 2026-11-03: each page counted again, and a sync crossing the walk's threshold
        // mid-scroll switched how the next page was read
        val love = SearchSpec("love", SearchType.SONGS)
        assertEquals(false, LocalSearch.walks(library.db, love, null).words)
        library.seed {
            for (n in 1..SearchSql.WALK_WORDS) song(SongRow(id = "more$n", albumId = "al1", title = "Love $n", sortTitle = "love $n", libraryId = 1))
        }

        assertEquals("the same search keeps its decision", false, LocalSearch.walks(library.db, love, null).words)
        LocalSearch.walks(library.db, SearchSpec("tango", SearchType.SONGS), null)
        assertEquals("a new search decides again", true, LocalSearch.walks(library.db, love, null).words)
    }

    @Test
    fun theCountReadsNoRowYetCountsWhatTheListShows() {
        SearchSql.genreRowids = true
        for (spec in specs.filter { it.sort == SearchSort.NAME }) {
            val shown = ids(spec, null, walk = false).size
            assertEquals(spec.toString(), shown, library.db.browseDao().countRaw(SearchSql.songCount(spec, null, null)))
            // The walk's count leaves the years aside (LocalSearch weighs them by their share)
            if (!spec.filters.hasYears()) assertEquals(spec.toString(), shown, library.db.browseDao().countRaw(SearchSql.wordWalkCount(spec)))
        }
    }
}
