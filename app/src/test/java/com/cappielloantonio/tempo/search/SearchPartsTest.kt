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
        assertEquals(5, SearchFilters(starred = true, genres = setOf("Pop", "Tango"), yearFrom = 1970, yearTo = 1979, releaseTypes = setOf("ep")).count())
        assertTrue(SearchFilters().isEmpty())
    }

    @Test
    fun artistsPlaylistsAndGenresAreLeftOutWhenTheFiltersCantJudgeThem() {
        assertTrue(SearchFilters(starred = true, genres = setOf("Pop")).appliesTo(SearchType.ARTISTS))
        assertFalse(SearchFilters(ratedFourPlus = true).appliesTo(SearchType.ARTISTS))
        assertFalse(SearchFilters(yearTo = 1990).appliesTo(SearchType.ARTISTS))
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
            filters = SearchFilters(starred = true, ratedFourPlus = true, neverPlayed = true, genres = setOf("Tango", "Pop"), yearFrom = 1970, yearTo = 1989, releaseTypes = setOf("live")),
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
        val result = SearchRules.from(SearchSpec(filters = SearchFilters(downloaded = true, genres = setOf("Tango"))), null)
        assertEquals(listOf("genre"), result.form.cards.map { it.field.key })
        assertEquals(listOf(SearchRules.LeftOut.DOWNLOADED), result.leftOut)
        assertEquals(null, result.form.limit)

        val scoped = SearchRules.from(SearchSpec("angel", scope = SearchScope.songs("Tango clasico", listOf("a"))), 50)
        assertEquals(listOf(SearchRules.LeftOut.SCOPE), scoped.leftOut)
    }

    @Test
    fun eachWordBecomesItsOwnTitleRuleAsTheSearchMatchesThem() {
        // "you love" finds "Love You": one "contains you love" rule would leave it out of the playlist
        val cards = SearchRules.from(SearchSpec("you, love!"), 100).form.cards
        assertEquals(listOf(CardValue.Text("you"), CardValue.Text("love")), cards.map { it.value })
        assertTrue(cards.all { it.field.key == "title" && it.match == Match.CONTAINS })
        // Punctuation alone is no word, and no rule
        assertFalse(SearchRules.from(SearchSpec("?!"), 100).canSave())
    }

    @Test
    fun artistsKeepTheNameForOrdersTheyHaveNoValueFor() {
        assertEquals(SearchSort.NAME, SearchSpec(type = SearchType.ARTISTS, sort = SearchSort.MOST_PLAYED).effectiveSort())
        assertEquals(SearchSort.MOST_PLAYED, SearchSpec(type = SearchType.SONGS, sort = SearchSort.MOST_PLAYED).effectiveSort())
    }

    @Test
    fun aSearchWithoutRulesCantBeKept() {
        assertFalse(SearchRules.from(SearchSpec(filters = SearchFilters(downloaded = true)), 100).canSave())
        assertTrue(SearchRules.from(SearchSpec("x"), 100).canSave())
        assertEquals(Order.MOST_PLAYED, SearchRules.order(SearchSort.BEST_MATCH))
    }

    @Test
    fun anOpenYearRangeBecomesAStrictlyAfterOrBeforeRule() {
        // Navidrome's year rules are "greater than" and "less than": from 1970 is after 1969
        val from = SearchRules.from(SearchSpec(filters = SearchFilters(yearFrom = 1970)), 100).form.cards.single()
        assertEquals("year", from.field.key)
        assertEquals(Match.AFTER to CardValue.Number(1969), from.match to from.value)

        val to = SearchRules.from(SearchSpec(filters = SearchFilters(yearTo = 1989)), 100).form.cards.single()
        assertEquals(Match.BEFORE to CardValue.Number(1990), to.match to to.value)
    }

    @Test
    fun aRangeTypedTheWrongWayRoundIsTurnedRound() {
        assertEquals(SearchFilters(yearFrom = 1970, yearTo = 1989), SearchFilters().withYears(1989, 1970))
        assertEquals(SearchFilters(yearTo = 1989), SearchFilters().withYears(null, 1989))
        assertEquals(1, SearchFilters(yearFrom = 1970, yearTo = 1989).count())
    }

    @Test
    fun aYearIsFourDigitsAndAnythingShorterIsNoneYet() {
        assertEquals(1975, com.cappielloantonio.tempo.ui.dialog.SearchFilterSheet.year(" 1975 "))
        // "19" on the way to "1975" would otherwise list every song from the year 19
        assertEquals(null, com.cappielloantonio.tempo.ui.dialog.SearchFilterSheet.year("19"))
        assertEquals(null, com.cappielloantonio.tempo.ui.dialog.SearchFilterSheet.year(""))
        assertEquals(null, com.cappielloantonio.tempo.ui.dialog.SearchFilterSheet.year("0000"))
    }

    @Test
    fun theOrdersOfferedFitTheSearch() {
        assertEquals(listOf(SearchSort.NAME, SearchSort.YEAR, SearchSort.MOST_PLAYED, SearchSort.RECENTLY_ADDED), SearchSpec(type = SearchType.SONGS).sorts())
        assertEquals(listOf(SearchSort.BEST_MATCH, SearchSort.NAME), SearchSpec("x", type = SearchType.ARTISTS).sorts())
        assertTrue(SearchSort.ALBUM_ORDER in SearchSpec(type = SearchType.SONGS, scope = SearchScope.album("A", "a")).sorts())
        // Album order outside an album is the name
        assertEquals(SearchSort.NAME, SearchSpec(sort = SearchSort.ALBUM_ORDER).effectiveSort())
    }

    // ---- AudioMuse's moods, vocals and BPM (spec 2026-11-09 T2) ----------------------------------

    private val sound = SearchFilters(moods = setOf("happy", "calm"), vocals = setOf("female"), bpmFrom = 90, bpmTo = 120)

    @Test
    fun soundFiltersDontApplyToArtists() {
        for (f in listOf(SearchFilters(moods = setOf("happy")), SearchFilters(vocals = setOf("male")), SearchFilters(bpmTo = 89))) {
            assertFalse(f.toString(), f.appliesTo(SearchType.ARTISTS))
            assertTrue(f.appliesTo(SearchType.SONGS))
            assertTrue(f.appliesTo(SearchType.ALBUMS))
            assertFalse(f.appliesTo(SearchType.PLAYLISTS))
            assertFalse(f.appliesTo(SearchType.GENRES))
        }
    }

    @Test
    fun soundFiltersCountOnTheButton() {
        // Two moods and a BPM range: 3, the range counting as one
        assertEquals(3, SearchFilters(moods = setOf("a", "b"), bpmFrom = 90).count())
        assertEquals(4, sound.count())
        assertFalse(SearchFilters(bpmTo = 89).isEmpty())
    }

    @Test
    fun searchWithSoundFiltersSavesAsRules() {
        val cards = SearchRules.from(SearchSpec(filters = sound), null).form.cards.associate { it.field.key to (it.match to it.value) }

        assertEquals(Match.IS_ANY_OF to CardValue.Texts(listOf("calm", "happy")), cards["mood"])
        assertEquals(Match.IS_ANY_OF to CardValue.Texts(listOf("female")), cards["vocals"])
        assertEquals(Match.BETWEEN to CardValue.Range(90, 120), cards["bpm"])
    }

    @Test
    fun bpmOpenEndsSaveAsRules() {
        fun bpm(from: Int?, to: Int?) = SearchRules.from(SearchSpec(filters = SearchFilters().withBpm(from, to)), null).form.cards.single()

        // From 121: strictly more than 120, as the year rules
        val fast = bpm(121, null)
        assertEquals(Match.MORE_THAN to CardValue.Number(120), fast.match to fast.value)
        // Up to 89: from 1, never "fewer than", which would take every track without BPM (0 on the server)
        val slow = bpm(null, 89)
        assertEquals(Match.BETWEEN to CardValue.Range(1, 89), slow.match to slow.value)
    }

    @Test
    fun typingYearsDoesNotSwapThemMidway() {
        // "2000" then "19…" on the way to "1999": turned round only when applied
        assertEquals(2000 to 19, SearchFilters().withYearsAsTyped(2000, 19).let { it.yearFrom to it.yearTo })
        assertEquals(19 to 2000, SearchFilters().withYears(2000, 19).let { it.yearFrom to it.yearTo })
        assertEquals(130 to 9, SearchFilters().withBpmAsTyped(130, 9).let { it.bpmFrom to it.bpmTo })
        assertEquals(9 to 130, SearchFilters().withBpmAsTyped(130, 9).applied().let { it.bpmFrom to it.bpmTo })
    }

    @Test
    fun removingAGenreChipKeepsTheSoundFilters() {
        val f = sound.withGenres(setOf("Tango", "Pop")).withStarred(true).withYearsAsTyped(1970, 1979).withReleaseTypes(setOf("live"))
        val parts = com.cappielloantonio.tempo.ui.search.FilterPart.of(f)
        assertEquals(9, parts.size) // starred, 2 genres, years, live, 2 moods, female, BPM

        val withoutTango = parts[2].without(f) // the genres are sorted: Pop, Tango
        assertEquals(sound.withGenres(setOf("Pop")).withStarred(true).withYearsAsTyped(1970, 1979).withReleaseTypes(setOf("live")), withoutTango)
        // Each part removes itself alone
        for (part in parts) assertEquals(f.count() - 1, part.without(f).count())
        assertEquals(f.withBpmAsTyped(null, null), parts.last().without(f))
    }
    @Test
    fun instrumentsHaveTheirOwnChips() {
        val f = SearchFilters().withInstruments(setOf("piano", "electric guitar")).withMoods(setOf("calm"))
        val parts = com.cappielloantonio.tempo.ui.search.FilterPart.of(f)
        assertEquals(3, parts.size)

        val withoutGuitar = parts[1].without(f) // after the mood, the instruments sorted: electric guitar, piano
        assertEquals(f.withInstruments(setOf("piano")), withoutGuitar)
        for (part in parts) assertEquals(f.count() - 1, part.without(f).count())
    }
}
