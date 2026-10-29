package com.cappielloantonio.tempo.search

import com.cappielloantonio.tempo.smartplaylist.CardValue
import com.cappielloantonio.tempo.smartplaylist.Match
import com.cappielloantonio.tempo.smartplaylist.Order
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The unified search's plain parts: name matching, the recent list, filters and the smart playlist rules. */
class SearchPartsTest {
    // ---- TextMatch ----

    @Test
    fun eachWordHasToStartAWordOfTheName() {
        assertTrue(TextMatch.matches("Tango clásico 10/22/26", "clas tan"))
        assertFalse(TextMatch.matches("Tango clásico", "lasico"))
        assertFalse(TextMatch.matches("Tango clásico", "tango jazz"))
        assertFalse(TextMatch.matches("Tango", "  ?! "))
    }

    @Test
    fun rankTellsTheSameNameFromAStartFromAMatchInside() {
        assertEquals(0, TextMatch.rank("Café Tacvba", "cafe  TACVBA"))
        assertEquals(1, TextMatch.rank("Love and Theft", "love"))
        assertEquals(2, TextMatch.rank("Ali Love", "love"))
        assertEquals(2, TextMatch.rank("Ali Love", ""))
    }

    // ---- RecentItems ----

    private class Store {
        var json: String? = null
        val items = RecentItems({ json }, { json = it })
    }

    @Test
    fun anItemSeenAgainMovesToTheTopOnce() {
        val store = Store()
        store.items.add(RecentItem(RecentItem.Kind.ARTIST, "ali", "Ali Love", "Artist"))
        store.items.add(RecentItem.query("heckle and koch"))
        store.items.add(RecentItem(RecentItem.Kind.ARTIST, "ali", "Ali Love", "Artist · 7 albums"))
        store.items.add(RecentItem.query("HECKLE AND KOCH "))

        assertEquals(listOf("HECKLE AND KOCH", "ali"), store.items.all().map { it.id })
        assertEquals("Artist · 7 albums", store.items.all()[1].subtitle)
    }

    @Test
    fun theListKeepsTheNewestTen() {
        val store = Store()
        repeat(12) { store.items.add(RecentItem(RecentItem.Kind.SONG, "s$it", "Song $it")) }
        assertEquals(RecentItems.MAX, store.items.all().size)
        assertEquals("s11", store.items.all().first().id)
        assertEquals("s2", store.items.all().last().id)
    }

    @Test
    fun anAlbumAndASongWithTheSameIdAreDifferentItems() {
        val store = Store()
        store.items.add(RecentItem(RecentItem.Kind.ALBUM, "x", "Album"))
        store.items.add(RecentItem(RecentItem.Kind.SONG, "x", "Song"))
        store.items.remove(RecentItem(RecentItem.Kind.ALBUM, "x", "Album"))
        assertEquals(listOf(RecentItem.Kind.SONG), store.items.all().map { it.kind })
    }

    @Test
    fun theOldSearchesComeOverOnceAsWords() {
        val store = Store()
        store.items.adopt(listOf("Syclops", "syclops", "Hello Paris", " "))
        assertEquals(listOf("Syclops", "Hello Paris"), store.items.all().map { it.title })

        store.items.clear()
        store.items.adopt(listOf("Again"))
        assertEquals(emptyList<RecentItem>(), store.items.all())
    }

    @Test
    fun aDamagedListReadsAsEmpty() {
        val store = Store()
        store.json = "{not json"
        assertEquals(emptyList<RecentItem>(), store.items.all())
        store.json = """[{"kind":"SONG","id":"a","title":"A"},{"kind":"SONG"}]"""
        assertEquals(listOf("a"), store.items.all().map { it.id })
    }

    // ---- SearchFilters and SearchSpec ----

    @Test
    fun theFiltersCountEachChoice() {
        assertEquals(5, SearchFilters(starred = true, genres = setOf("Pop", "Tango"), decades = setOf(1970), releaseTypes = setOf("ep")).count())
        assertTrue(SearchFilters().isEmpty())
    }

    @Test
    fun artistsPlaylistsAndGenresAreLeftOutWhenTheFiltersCantJudgeThem() {
        assertTrue(SearchFilters(starred = true, genres = setOf("Pop")).appliesTo(SearchType.ARTISTS))
        assertFalse(SearchFilters(ratedFourPlus = true).appliesTo(SearchType.ARTISTS))
        assertFalse(SearchFilters(decades = setOf(1990)).appliesTo(SearchType.ARTISTS))
        assertFalse(SearchFilters(starred = true).appliesTo(SearchType.PLAYLISTS))
        assertTrue(SearchFilters().appliesTo(SearchType.GENRES))
    }

    @Test
    fun aScopeOffersOnlyTheKindsItHolds() {
        assertEquals(listOf(SearchType.SONGS), SearchSpec(scope = SearchScope.album("Concierto", "a")).types())
        assertEquals(listOf(SearchType.ALL, SearchType.SONGS, SearchType.ALBUMS, SearchType.ARTISTS), SearchSpec(scope = SearchScope.downloads("Downloads")).types())
        assertEquals(SearchType.values().toList(), SearchSpec().types())
    }

    @Test
    fun bestMatchWithoutWordsIsByName() {
        assertEquals(SearchSort.NAME, SearchSpec(filters = SearchFilters(starred = true)).effectiveSort())
        assertEquals(SearchSort.BEST_MATCH, SearchSpec("love").effectiveSort())
        assertEquals(SearchSort.YEAR, SearchSpec(sort = SearchSort.YEAR).effectiveSort())
    }

    @Test
    fun literalsDoubleQuotesAndMatchNothingWhenEmpty() {
        assertEquals("'a','it''s'", SearchSql.literals(listOf("a", "it's")))
        assertEquals("NULL", SearchSql.literals(emptyList()))
        assertEquals(SearchSql.MAX_IDS, SearchSql.literals(List(SearchSql.MAX_IDS + 5) { "x$it" }).split(",").size)
    }

    // ---- SearchRules ----

    @Test
    fun theWordsAndFiltersBecomeRules() {
        val spec = SearchSpec(
            "diablo",
            filters = SearchFilters(starred = true, ratedFourPlus = true, neverPlayed = true, genres = setOf("Tango", "Pop"), decades = setOf(1980, 1970), releaseTypes = setOf("live")),
            sort = SearchSort.YEAR,
        )
        val result = SearchRules.from(spec, 100)
        val cards = result.form.cards.associate { it.field.key to (it.match to it.value) }

        assertEquals(Match.CONTAINS to CardValue.Text("diablo"), cards["title"])
        assertEquals(Match.IS_ANY_OF to CardValue.Texts(listOf("Pop", "Tango")), cards["genre"])
        assertEquals(Match.BETWEEN to CardValue.Range(1970, 1989), cards["year"])
        assertEquals(Match.IS_ANY_OF to CardValue.Texts(listOf("live")), cards["releasetype"])
        assertEquals(Match.IS to CardValue.Bool(true), cards["loved"])
        assertEquals(Match.AT_LEAST to CardValue.Number(4), cards["rating"])
        assertEquals(Match.IS to CardValue.Number(0), cards["playcount"])
        assertEquals(Order.YEAR_NEWEST, result.form.order)
        assertEquals(100, result.form.limit)
        assertEquals(emptyList<SearchRules.LeftOut>(), result.leftOut)
    }

    @Test
    fun whatTheRulesCantSayIsLeftOutAndNamed() {
        val result = SearchRules.from(SearchSpec(filters = SearchFilters(downloaded = true, genres = setOf("Tango"), decades = setOf(1960, 1990))), null)
        assertEquals(listOf("genre"), result.form.cards.map { it.field.key })
        assertEquals(listOf(SearchRules.LeftOut.DECADES, SearchRules.LeftOut.DOWNLOADED), result.leftOut)
        assertEquals(null, result.form.limit)

        val scoped = SearchRules.from(SearchSpec("angel", scope = SearchScope.songs("Tango clasico", listOf("a"))), 50)
        assertEquals(listOf(SearchRules.LeftOut.SCOPE), scoped.leftOut)
    }

    @Test
    fun aSearchWithoutRulesCantBeKept() {
        assertFalse(SearchRules.from(SearchSpec(filters = SearchFilters(downloaded = true)), 100).canSave())
        assertTrue(SearchRules.from(SearchSpec("x"), 100).canSave())
        assertEquals(Order.MOST_PLAYED, SearchRules.order(SearchSort.BEST_MATCH))
    }
}
