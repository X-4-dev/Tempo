package com.cappielloantonio.tempo.smartplaylist

import androidx.sqlite.db.SupportSQLiteProgram
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import java.time.LocalDate
import java.time.ZoneOffset

/** A generator's rules as one query over the local copy, with Navidrome's meaning for each field (spec §11.1). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class GeneratorQueryTest {
    private val library = InMemoryLibrary()
    private val db get() = library.db
    private val day = 86_400_000L
    private val now = LocalDate.of(2026, 10, 21).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    @After
    fun tearDown() = library.close()

    private fun card(key: String, match: Match, value: CardValue?) = Card(SmartFields.byKey(key)!!, match, value)
    private fun texts(vararg values: String) = CardValue.Texts(values.toList())

    private fun songs(vararg cards: Card, order: Order = Order.TITLE, limit: Int? = 200, lib: Int? = null): List<String> =
        Generator.songs(db, RulesForm(cards.toList(), order, limit, Refresh.DEFAULT), lib, now).map { it.id }

    /**
     * The owner's example and its traps: tango by year, an Electrotango track, Gotan Project (also
     * featured on another), a late tango, and a song stored without its rule fields.
     */
    @Before
    fun seedTheLibrary() = library.seed {
        genre("latin", "Latin")
        genre("tango", "Tango")
        genre("milonga", "Milonga")
        genre("electro", "Electrotango")
        album(AlbumRow(id = "al", name = "Al"))

        fun s(id: String, title: String, year: Int, artist: String, vararg genres: String, credits: List<Pair<String, String>> = listOf(artist.lowercase() to artist)) {
            song(SongRow(id = id, albumId = "al", title = title, sortTitle = title.lowercase(), year = year, artist = artist, album = "Al", artistId = credits.first().first, createdAt = now - 10 * day), genres.toList())
            facts(id) {}
            credits.forEach { (cid, name) -> songArtist(id, cid, name) }
        }
        s("nonino", "Adiós Nonino", 1960, "Astor Piazzolla", "tango")
        s("cumparsita", "La Cumparsita", 1950, "Juan D'Arienzo", "tango", "milonga")
        s("electro", "Electro 1970", 1970, "Bajofondo", "tango", "electro")
        s("gotan", "Gotan Song", 1965, "Gotan Project", "latin", credits = listOf("gotan" to "Gotan Project"))
        s("late", "Late Tango", 1990, "Someone", "tango")
        s("feat", "Featuring", 1966, "Cristina Vilallonga", "latin", credits = listOf("cristina" to "Cristina Vilallonga", "gotan" to "Gotan Project"))
        // Stored before a Quick Scan wrote its rule fields: no facts, no credits
        song(SongRow(id = "bossa", albumId = "al", title = "Bossa", sortTitle = "bossa", year = 1962, artist = "Joao", createdAt = now - 400 * day), listOf("latin"))
    }

    @Test
    fun theOwnersExampleReturnsExactlyTheExpectedSongs() {
        val result = songs(
            card("genre", Match.IS_ANY_OF, texts("Latin", "Tango", "Milonga")),
            card("year", Match.BETWEEN, CardValue.Range(1941, 1973)),
            card("genre", Match.IS_NONE_OF, texts("Electrotango")),
            card("artist", Match.IS_NONE_OF, texts("Gotan Project")),
        )

        assertEquals(listOf("nonino", "bossa", "cumparsita"), result)
    }

    /** The query's plan, one line per step. */
    private fun plan(vararg cards: Card): List<String> {
        val query = GeneratorQuery.build(RulesForm(cards.toList(), Order.TITLE, 200, Refresh.DEFAULT), null, now)
        val explain = object : androidx.sqlite.db.SupportSQLiteQuery {
            override val sql = "EXPLAIN QUERY PLAN " + query.sql
            override val argCount = query.argCount
            override fun bindTo(statement: SupportSQLiteProgram) = query.bindTo(statement)
        }
        return db.query(explain).use { cursor -> generateSequence { if (cursor.moveToNext()) cursor.getString(3) else null }.toList() }
    }

    @Test
    fun creditLookupsGoBySongNotByRole() {
        // On 1.6 M songs, a credit test searched by role alone scans every credit row for each song:
        // the owner's example never finished on the emulator
        val steps = plan(
            card("artist", Match.IS_NONE_OF, texts("Gotan Project")),
            card("albumartist", Match.IS_ANY_OF, texts("Someone")),
            card("artistloved", Match.IS, CardValue.Bool(true)),
        )

        val credits = steps.filter { " sa " in " $it " }
        assertTrue(steps.joinToString("\n"), credits.isNotEmpty())
        credits.forEach { assertTrue(steps.joinToString("\n"), "song_rowid=?" in it) }
    }

    @Test
    fun genreAndValueRulesStartFromTheMatchingRows() {
        // A per-song test over every song took 23 s warm on 1.6 M songs (~100 s cold) for one genre;
        // starting from the genre's rows takes 0.1 s
        val steps = plan(
            card("genre", Match.IS_ANY_OF, texts("Tango")),
            card("genre", Match.IS_NONE_OF, texts("Electrotango")),
            card("genre", Match.CONTAINS, CardValue.Text("tan")),
            card("mood", Match.IS_ANY_OF, texts("happy")),
            card("releasetype", Match.IS_NONE_OF, texts("live")),
        )

        assertTrue(steps.joinToString("\n"), steps.none { "CORRELATED" in it })
    }

    @Test
    fun aGenreRuleLooksUpTheGenresFirst() {
        // The case-insensitive OR on the genre's name made SQLite scan every song_genre row and look up
        // its genre: 6.7 s warm on the device for one genre (12-36 s in the app) instead of 0.07 s
        listOf(Match.IS_ANY_OF, Match.IS_NONE_OF, Match.CONTAINS).forEach { match ->
            val steps = plan(card("genre", match, texts("Latin Jazz")))

            assertTrue("$match:\n" + steps.joinToString("\n"), steps.none { it.contains("SCAN sg") })
        }
    }

    @Test
    fun genreMatchingIsCaseInsensitive() {
        assertEquals(listOf("cumparsita"), songs(card("genre", Match.IS_ANY_OF, texts("MILONGA"))))
        assertEquals(listOf("electro"), songs(card("genre", Match.CONTAINS, CardValue.Text("ELECTRO"))))
    }

    @Test
    fun anyOfMatchesAnyOfASongsGenres() {
        assertEquals(listOf("electro", "cumparsita"), songs(card("genre", Match.IS_ANY_OF, texts("Milonga", "Electrotango"))))
    }

    @Test
    fun noneOfExcludesASongWithAnyListedGenre() {
        val result = songs(card("genre", Match.IS_NONE_OF, texts("Milonga", "Latin")))

        assertEquals(listOf("nonino", "electro", "late"), result)
    }

    @Test
    fun aFeaturedArtistIsExcludedByArtistNoneOf() {
        val result = songs(card("artist", Match.IS_NONE_OF, texts("gotan project")))

        assertTrue("feat credits Gotan Project", "feat" !in result)
        assertTrue("gotan" !in result)
        assertTrue("bossa has no credits but isn't by them", "bossa" in result)
    }

    @Test
    fun artistAnyOfFindsAFeaturedArtist() {
        assertEquals(listOf("feat", "gotan"), songs(card("artist", Match.IS_ANY_OF, texts("Gotan Project"))))
    }

    @Test
    fun albumArtistMatchesEveryAlbumArtist() {
        library.seed {
            songArtist("nonino", "a1", "First", role = 1)
            songArtist("nonino", "a2", "Second", role = 1)
        }

        assertEquals(listOf("nonino"), songs(card("albumartist", Match.IS_ANY_OF, texts("second"))))
        assertTrue("nonino" !in songs(card("albumartist", Match.IS_NONE_OF, texts("First"))))
    }

    @Test
    fun likeWildcardsInAValueAreMatchedLiterally() {
        library.seed {
            song(SongRow(id = "pure", albumId = "al", title = "100% Pure", sortTitle = "100% pure"))
            song(SongRow(id = "plain", albumId = "al", title = "100 Pure", sortTitle = "100 pure"))
            song(SongRow(id = "guns", albumId = "al", title = "Guns N' Roses Live", sortTitle = "guns n' roses live"))
            song(SongRow(id = "under", albumId = "al", title = "a_b", sortTitle = "a_b"))
            song(SongRow(id = "axb", albumId = "al", title = "axb", sortTitle = "axb"))
        }

        assertEquals(listOf("pure"), songs(card("title", Match.CONTAINS, CardValue.Text("100%"))))
        assertEquals(listOf("guns"), songs(card("title", Match.CONTAINS, CardValue.Text("N' Ro"))))
        assertEquals(listOf("under"), songs(card("title", Match.CONTAINS, CardValue.Text("_"))))
        assertEquals(listOf("guns"), songs(card("title", Match.STARTS_WITH, CardValue.Text("guns"))))
        assertEquals(listOf("plain"), songs(card("title", Match.IS, CardValue.Text("100 PURE"))))
    }

    @Test
    fun titleMatchesNonAsciiLetters() {
        assertEquals(listOf("nonino"), songs(card("title", Match.CONTAINS, CardValue.Text("adiós"))))
    }

    @Test
    fun titleContainsGreekWordsWhateverTheirAccents() {
        // LIB-1: through the word index, which held Greek accents as written
        library.seed {
            song(SongRow(id = "agapi", albumId = "al", title = "Αγάπη μου", sortTitle = "αγαπη μου", artist = "ΜΑΛΑΜΑΣ"))
            song(SongRow(id = "kosmos", albumId = "al", title = "ΚΟΣΜΟΣ", sortTitle = "κοσμος"))
        }

        assertEquals(listOf("agapi"), songs(card("title", Match.CONTAINS, CardValue.Text("αγαπη"))))
        assertEquals(listOf("kosmos"), songs(card("title", Match.CONTAINS, CardValue.Text("κόσμος"))))
        assertEquals(listOf("agapi"), songs(card("artist", Match.CONTAINS, CardValue.Text("Μάλαμας"))))
        assertTrue("agapi" !in songs(card("title", Match.NOT_CONTAINS, CardValue.Text("ΑΓΑΠΗ"))))
    }

    @Test
    fun doesntContainKeepsSongsWithoutTheText() {
        val result = songs(card("title", Match.NOT_CONTAINS, CardValue.Text("tango")))

        assertTrue("late" !in result)
        assertTrue("nonino" in result)
    }

    @Test
    fun aSongWithoutFactsStillMatchesAndCountsAsUnplayed() {
        assertTrue("bossa" in songs(card("genre", Match.IS_ANY_OF, texts("Latin"))))
        assertTrue("bossa" in songs(card("playcount", Match.FEWER_THAN, CardValue.Number(1))))
        assertTrue("bossa" !in songs(card("loved", Match.IS, CardValue.Bool(true))))
        assertTrue("bossa" in songs(card("loved", Match.IS, CardValue.Bool(false))))
        assertTrue("bossa" in songs(card("rating", Match.IS, CardValue.Number(0))))
    }

    @Test
    fun notInTheLastIncludesNeverPlayed() {
        library.seed {
            facts("nonino") { playDate = now - 2 * day; playCount = 1 }
            facts("late") { playDate = now - 40 * day; playCount = 1 }
        }

        val result = songs(card("lastplayed", Match.NOT_IN_THE_LAST, CardValue.Number(30)))

        assertTrue("nonino" !in result)
        assertTrue("late" in result)
        assertTrue("never played", "bossa" in result)
        assertEquals(listOf("nonino"), songs(card("lastplayed", Match.IN_THE_LAST, CardValue.Number(30))))
    }

    @Test
    fun ratingAtLeastAndAtMost() {
        library.seed {
            facts("nonino") { rating = 4 }
            facts("late") { rating = 3 }
            facts("gotan") { rating = 5 }
        }

        assertEquals(setOf("nonino", "gotan"), songs(card("rating", Match.AT_LEAST, CardValue.Number(4))).toSet())
        assertEquals(setOf("late"), songs(card("rating", Match.AT_MOST, CardValue.Number(3)), card("rating", Match.AT_LEAST, CardValue.Number(1))).toSet())
        assertEquals(setOf("late"), songs(card("rating", Match.IS, CardValue.Number(3))).toSet())
    }

    @Test
    fun dateAddedInTheLastNDays() {
        assertTrue("bossa" !in songs(card("dateadded", Match.IN_THE_LAST, CardValue.Number(30))))
        assertTrue("nonino" in songs(card("dateadded", Match.IN_THE_LAST, CardValue.Number(30))))
        assertEquals(listOf("bossa"), songs(card("dateadded", Match.NOT_IN_THE_LAST, CardValue.Number(30))))
        assertEquals(listOf("bossa"), songs(card("dateadded", Match.BEFORE_DATE, CardValue.Date(LocalDate.of(2026, 1, 1)))))
        assertTrue("bossa" !in songs(card("dateadded", Match.AFTER_DATE, CardValue.Date(LocalDate.of(2026, 1, 1)))))
    }

    @Test
    fun lengthBetween() {
        library.seed {
            song(SongRow(id = "short", albumId = "al", title = "Short", sortTitle = "short", duration = 90))
            song(SongRow(id = "long", albumId = "al", title = "Long", sortTitle = "long", duration = 400))
        }

        assertEquals(listOf("long"), songs(card("duration", Match.BETWEEN, CardValue.Range(300, 500))))
        assertEquals(listOf("long"), songs(card("duration", Match.LONGER_THAN, CardValue.Number(120))))
        assertTrue("short" in songs(card("duration", Match.SHORTER_THAN, CardValue.Number(120))))
    }

    @Test
    fun aRangeTypedBackwardsStillMatches() {
        assertEquals(setOf("nonino", "cumparsita"), songs(card("year", Match.BETWEEN, CardValue.Range(1960, 1941)), card("genre", Match.IS_ANY_OF, texts("Tango"))).toSet())
    }

    @Test
    fun bpmUnknownNeverMatches() {
        library.seed { facts("nonino") { bpm = 120 } }

        assertEquals(listOf("nonino"), songs(card("bpm", Match.MORE_THAN, CardValue.Number(0))))
        assertEquals(emptyList<String>(), songs(card("bpm", Match.FEWER_THAN, CardValue.Number(100))))
        assertEquals(listOf("nonino"), songs(card("bpm", Match.BETWEEN, CardValue.Range(100, 130))))
    }

    @Test
    fun compilationAndOriginalYear() {
        library.seed {
            facts("nonino") { compilation = true; originalYear = 1959 }
        }

        assertEquals(listOf("nonino"), songs(card("compilation", Match.IS, CardValue.Bool(true))))
        assertTrue("nonino" !in songs(card("compilation", Match.IS, CardValue.Bool(false))))
        assertEquals(listOf("nonino"), songs(card("originalyear", Match.IS, CardValue.Number(1959))))
        assertEquals(listOf("nonino"), songs(card("originalyear", Match.BEFORE, CardValue.Number(1960)), card("originalyear", Match.AFTER, CardValue.Number(0))))
    }

    @Test
    fun moodAndAlbumTypeAnyAndNoneOf() {
        library.seed {
            value("nonino", 0, "Sad")
            value("late", 0, "Calm")
            value("late", 1, "Live")
        }

        assertEquals(listOf("nonino"), songs(card("mood", Match.IS_ANY_OF, texts("sad"))))
        assertTrue("late" !in songs(card("mood", Match.IS_NONE_OF, texts("CALM"))))
        assertEquals(listOf("late"), songs(card("releasetype", Match.IS_ANY_OF, texts("live"))))
        assertTrue("late" !in songs(card("releasetype", Match.IS_NONE_OF, texts("live"))))
        assertEquals(listOf("late"), songs(card("mood", Match.CONTAINS, CardValue.Text("al"))))
    }

    @Test
    fun albumRatingAndArtistLoved() {
        library.seed {
            album(AlbumRow(id = "rated", name = "Rated", rating = 5))
            song(SongRow(id = "onrated", albumId = "rated", title = "On rated", sortTitle = "on rated"))
            lovedArtist("gotan")
        }

        assertEquals(listOf("onrated"), songs(card("albumrating", Match.AT_LEAST, CardValue.Number(4))))
        assertEquals(listOf("feat", "gotan"), songs(card("artistloved", Match.IS, CardValue.Bool(true))))
        assertTrue("feat" !in songs(card("artistloved", Match.IS, CardValue.Bool(false))))
    }

    @Test
    fun dateLovedInTheLast() {
        library.seed {
            facts("nonino") { starred = true; starredAt = now - 3 * day }
            facts("late") { starred = true; starredAt = now - 60 * day }
            facts("gotan") { starred = false; starredAt = now - 1 * day }
        }

        assertEquals(listOf("nonino"), songs(card("dateloved", Match.IN_THE_LAST, CardValue.Number(30))))
    }

    @Test
    fun ordersAndTieBreaks() {
        library.seed {
            facts("nonino") { playCount = 5; rating = 2; playDate = 10 }
            facts("late") { playCount = 5; rating = 4; playDate = 30 }
            facts("gotan") { playCount = 7; rating = 4; playDate = 20 }
        }
        val tango = card("genre", Match.IS_ANY_OF, texts("Tango", "Latin"))

        // Equal play counts fall back to the title
        assertEquals(listOf("gotan", "nonino", "late"), songs(tango, order = Order.MOST_PLAYED).take(3))
        assertEquals(listOf("gotan", "late", "nonino"), songs(tango, order = Order.HIGHEST_RATED).take(3))
        assertEquals(listOf("late", "gotan", "nonino"), songs(tango, order = Order.RECENTLY_PLAYED).take(3))
        assertEquals(listOf("cumparsita", "nonino", "bossa"), songs(tango, order = Order.YEAR_OLDEST).take(3))
        assertEquals(listOf("late", "electro", "feat"), songs(tango, order = Order.YEAR_NEWEST).take(3))
        assertEquals("bossa", songs(tango, order = Order.RECENTLY_ADDED).last())
        assertEquals(songs(tango, order = Order.TITLE), songs(tango, order = Order.SERVER))
    }

    @Test
    fun equalTitlesFallBackToTheId() {
        library.seed {
            song(SongRow(id = "z-twin", albumId = "al", title = "Twin", sortTitle = "twin"))
            song(SongRow(id = "a-twin", albumId = "al", title = "Twin", sortTitle = "twin"))
        }

        assertEquals(listOf("a-twin", "z-twin"), songs(card("title", Match.IS, CardValue.Text("twin"))))
    }

    @Test
    fun randomRespectsTheLimit() {
        val result = songs(card("genre", Match.IS_ANY_OF, texts("Tango", "Latin")), order = Order.RANDOM, limit = 3)

        assertEquals(3, result.size)
        assertEquals(3, result.toSet().size)
    }

    @Test
    fun theLimitIsCappedAt5000() {
        val query = GeneratorQuery.build(RulesForm(listOf(card("year", Match.IS, CardValue.Number(1960))), Order.TITLE, 9_000, Refresh.DEFAULT), null, now)
        val longs = mutableListOf<Long>()
        query.bindTo(object : SupportSQLiteProgram {
            override fun bindNull(index: Int) {}
            override fun bindLong(index: Int, value: Long) { longs += value }
            override fun bindDouble(index: Int, value: Double) {}
            override fun bindString(index: Int, value: String) {}
            override fun bindBlob(index: Int, value: ByteArray) {}
            override fun clearBindings() {}
            override fun close() {}
        })

        assertEquals(5000L, longs.last())
        assertTrue(query.sql.trimEnd().endsWith("LIMIT ?"))
    }

    @Test
    fun onlyTheShownLibraryIsUsed() {
        library.seed {
            song(SongRow(id = "elsewhere", albumId = "al", title = "Elsewhere", sortTitle = "elsewhere", year = 1960, libraryId = 2))
            song(SongRow(id = "here", albumId = "al", title = "Here", sortTitle = "here", year = 1960, libraryId = 1))
        }

        assertEquals(listOf("here"), songs(card("year", Match.IS, CardValue.Number(1960)), lib = 1))
    }

    // ---- Random order: the songs picked before any song row is read (FOLLOWUPS 1.13, 1) ------------

    private fun sampleOf(vararg cards: Card, order: Order = Order.RANDOM, lib: Int? = null) =
        GeneratorQuery.sample(RulesForm(cards.toList(), order, 200, Refresh.DEFAULT), lib, now)

    private fun explain(query: androidx.sqlite.db.SupportSQLiteQuery): List<String> {
        val explain = object : androidx.sqlite.db.SupportSQLiteQuery {
            override val sql = "EXPLAIN QUERY PLAN " + query.sql
            override val argCount = query.argCount
            override fun bindTo(statement: SupportSQLiteProgram) = query.bindTo(statement)
        }
        return db.query(explain).use { cursor -> generateSequence { if (cursor.moveToNext()) cursor.getString(3) else null }.toList() }
    }

    @Test
    fun aRandomGenreOrValueRuleNeverReadsTheSongTable() {
        // "Genre contains jazz" read and sorted every matching song before keeping 200: 9.9 s cold on 1.6 M songs
        listOf(
            card("genre", Match.CONTAINS, CardValue.Text("tan")),
            card("genre", Match.IS_ANY_OF, texts("Tango", "Milonga")),
            card("mood", Match.IS_ANY_OF, texts("sad")),
            card("releasetype", Match.CONTAINS, CardValue.Text("li")),
        ).forEach { rule ->
            val sample = sampleOf(rule) as GeneratorQuery.Sample.Keys
            val steps = explain(sample.query)
            assertTrue(steps.joinToString("\n"), steps.none { Regex("""\b(SCAN|SEARCH) (s|song)\b""").containsMatchIn(it) })
        }
    }

    @Test
    fun aRandomGenreRuleKeepsEachMatchingSongOnce() {
        // La Cumparsita is both tango and milonga
        val result = songs(card("genre", Match.IS_ANY_OF, texts("Tango", "Milonga")), order = Order.RANDOM)

        assertEquals(setOf("nonino", "cumparsita", "electro", "late"), result.toSet())
        assertEquals(4, result.size)
        // A repeated key would take a place of the limit
        val sample = sampleOf(card("genre", Match.IS_ANY_OF, texts("Tango", "Milonga"))) as GeneratorQuery.Sample.Keys
        val keys = db.query(sample.query).use { cursor -> generateSequence { if (cursor.moveToNext()) cursor.getString(0) else null }.toList() }
        assertEquals(keys.toSet().size, keys.size)
        assertEquals(setOf("nonino", "cumparsita", "electro", "late"), songs(card("genre", Match.CONTAINS, CardValue.Text("TAN")), order = Order.RANDOM).toSet())
    }

    @Test
    fun aRandomValueRuleKeepsToItsValues() {
        library.seed {
            value("nonino", 0, "Sad")
            value("late", 0, "Sad and calm")
            value("late", 1, "Live")
        }

        assertEquals(listOf("nonino"), songs(card("mood", Match.IS_ANY_OF, texts("SAD")), order = Order.RANDOM))
        assertEquals(setOf("nonino", "late"), songs(card("mood", Match.CONTAINS, CardValue.Text("sad")), order = Order.RANDOM).toSet())
        assertEquals(listOf("late"), songs(card("releasetype", Match.IS_ANY_OF, texts("live")), order = Order.RANDOM))
    }

    @Test
    fun randomWithoutRulesPicksFromEverySongUpToTheLimit() {
        val all = setOf("nonino", "cumparsita", "electro", "gotan", "late", "feat", "bossa")

        assertEquals(all, songs(order = Order.RANDOM).toSet())
        val three = songs(order = Order.RANDOM, limit = 3)
        assertEquals(3, three.toSet().size)
        assertTrue(all.containsAll(three))
    }

    @Test
    fun randomWithoutRulesKeepsToTheShownLibrary() {
        library.seed {
            song(SongRow(id = "elsewhere", albumId = "al", title = "Elsewhere", libraryId = 2))
            song(SongRow(id = "here", albumId = "al", title = "Here", libraryId = 1))
        }

        assertEquals(listOf("here"), songs(order = Order.RANDOM, lib = 1))
    }

    @Test
    fun aRandomRuleKeepsToTheShownLibraryWithoutReadingEverySong() {
        // LIB-P6: with a library the shortcut was skipped, and every matching song was read and sorted
        library.seed {
            song(SongRow(id = "tango2", albumId = "al", title = "Tango Two", sortTitle = "tango two", libraryId = 2), listOf("tango"))
            value("tango2", 0, "sad")
            value("nonino", 0, "sad")
        }

        val tango = card("genre", Match.IS_ANY_OF, texts("Tango"))

        val was = com.cappielloantonio.tempo.search.SearchSql.genreRowids
        try {
            // Until the genre rows' song rowids are indexed, a genre in a library takes the full query
            com.cappielloantonio.tempo.search.SearchSql.genreRowids = false
            assertEquals(null, sampleOf(tango, lib = 2))
            assertEquals(listOf("tango2"), songs(tango, order = Order.RANDOM, lib = 2))
            com.cappielloantonio.tempo.search.SearchSql.genreRowids = true
            assertEquals(listOf("tango2"), songs(tango, order = Order.RANDOM, lib = 2))
            assertEquals(listOf("tango2"), songs(card("genre", Match.CONTAINS, CardValue.Text("tan")), order = Order.RANDOM, lib = 2))
            assertEquals(emptyList<String>(), songs(tango, order = Order.RANDOM, lib = 3))
            assertEquals(listOf("tango2"), songs(card("mood", Match.IS_ANY_OF, texts("sad")), order = Order.RANDOM, lib = 2))
            listOf(tango, card("mood", Match.IS_ANY_OF, texts("sad"))).forEach { rule ->
                val steps = explain((sampleOf(rule, lib = 2) as GeneratorQuery.Sample.Keys).query)
                // No song row read: the library's index searched by rowid
                assertTrue(steps.joinToString("\n"), steps.any { "COVERING INDEX index_song_library_id (library_id=? AND rowid=?)" in it })
                assertTrue(steps.joinToString("\n"), steps.none { Regex("""\b(SCAN|SEARCH) (s|song)\b""").containsMatchIn(it) })
            }
        } finally {
            com.cappielloantonio.tempo.search.SearchSql.genreRowids = was
        }
    }

    // ---- LIB-P6: words through the word index, the name index's order ------------------------------

    @Test
    fun containsMatchesWhereWordsStart() {
        library.seed {
            song(SongRow(id = "glove", albumId = "al", title = "Glove Box", sortTitle = "glove box", artist = "Xavier Tangos", album = "Live At Home"))
        }

        // "tango" starts a word of "Late Tango" and of "Tangos"; "ango" starts none
        assertEquals(listOf("late"), songs(card("title", Match.CONTAINS, CardValue.Text("tango"))))
        assertEquals(emptyList<String>(), songs(card("title", Match.CONTAINS, CardValue.Text("ango"))))
        assertEquals(listOf("glove"), songs(card("title", Match.CONTAINS, CardValue.Text("GLOVE"))))
        assertEquals(emptyList<String>(), songs(card("title", Match.CONTAINS, CardValue.Text("love"))))
        // Words in a row, the last one a prefix
        assertEquals(listOf("late"), songs(card("title", Match.CONTAINS, CardValue.Text("late tan"))))
        assertEquals(emptyList<String>(), songs(card("title", Match.CONTAINS, CardValue.Text("tango late"))))
        // Any of several values; accents don't matter
        assertEquals(listOf("nonino", "late"), songs(card("title", Match.CONTAINS, texts("adios", "tango"))))
        assertEquals(listOf("glove"), songs(card("album", Match.CONTAINS, CardValue.Text("live"))))
        assertEquals(listOf("glove"), songs(card("artist", Match.CONTAINS, CardValue.Text("tangos"))))
        assertEquals(listOf("nonino"), songs(card("artist", Match.CONTAINS, CardValue.Text("piazz"))))
        val without = songs(card("title", Match.NOT_CONTAINS, CardValue.Text("tango")))
        assertTrue("late" !in without)
        assertTrue("glove" in without)
    }

    @Test
    fun containsReadsTheWordIndexNotEverySong() {
        val steps = plan(card("title", Match.CONTAINS, CardValue.Text("love")), card("album", Match.CONTAINS, CardValue.Text("live")),
            card("artist", Match.CONTAINS, CardValue.Text("john smith")))

        assertEquals(steps.joinToString("\n"), 3, steps.count { "VIRTUAL TABLE" in it })
        assertTrue(steps.joinToString("\n"), steps.none { "SCAN sa" in it || " sa " in " $it " })
    }

    @Test
    fun theTitleOrderIsTheSortTitlesThenTheId() {
        library.seed {
            // Stored sort titles drop "The"; the order compares them byte by byte
            song(SongRow(id = "the-zoo", albumId = "al", title = "The Zoo", sortTitle = "zoo", year = 2001))
            song(SongRow(id = "abc", albumId = "al", title = "ABC", sortTitle = "abc", year = 2001))
            song(SongRow(id = "b-twin", albumId = "al", title = "Twin", sortTitle = "twin", year = 2001))
            song(SongRow(id = "a-twin", albumId = "al", title = "twin", sortTitle = "twin", year = 2001))
        }
        val year = card("year", Match.IS, CardValue.Number(2001))

        assertEquals(listOf("abc", "a-twin", "b-twin", "the-zoo"), songs(year))
        assertEquals(listOf("abc", "a-twin", "b-twin", "the-zoo"), songs(year, order = Order.YEAR_OLDEST))
    }

    @Test
    fun theShortcutIsOnlyTakenWhenNothingElseFiltersTheSongs() {
        val tango = card("genre", Match.IS_ANY_OF, texts("Tango"))

        assertTrue(sampleOf(tango) is GeneratorQuery.Sample.Keys)
        assertTrue(sampleOf() is GeneratorQuery.Sample.AllSongs)
        // An empty card adds no condition
        assertTrue(sampleOf(tango, card("year", Match.IS, null)) is GeneratorQuery.Sample.Keys)
        assertEquals(null, sampleOf(tango, order = Order.TITLE))
        assertTrue("the shown library is a test per key", sampleOf(card("mood", Match.IS_ANY_OF, texts("sad")), lib = 1) is GeneratorQuery.Sample.Keys)
        assertEquals(null, sampleOf(tango, card("year", Match.IS, CardValue.Number(1960))))
        assertEquals(null, sampleOf(card("genre", Match.IS_NONE_OF, texts("Tango"))))
        assertEquals(null, sampleOf(card("year", Match.IS, CardValue.Number(1960))))
    }

    // A bpm test that can't be built is dropped, as for every other field: as text it read "AND null" (v1 review DATA-7)
    @Test
    fun aBpmConditionThatCantBeBuiltIsDropped() {
        library.seed { facts("nonino") { bpm = 120 } }

        assertTrue(songs(card("bpm", Match.CONTAINS, CardValue.Number(1))).isNotEmpty())
    }

    // ---- AudioMuse vocals (spec 2026-11-09 T2) --------------------------------------------------

    private fun seedVocals() = library.seed {
        value("nonino", com.cappielloantonio.tempo.library.db.SongValueRow.KIND_VOCALS, "female")
        value("late", com.cappielloantonio.tempo.library.db.SongValueRow.KIND_VOCALS, "male")
    }

    @Test
    fun vocalsRuleMatchesLocally() {
        seedVocals()

        // The English value as sent to Navidrome; stored lower-cased
        assertEquals(listOf("nonino"), songs(card("vocals", Match.IS_ANY_OF, texts("Female"))))
        assertEquals(listOf("late", "nonino"), songs(card("vocals", Match.IS_ANY_OF, texts("Female", "Male"))).sorted())
    }

    @Test
    fun vocalsRuleSamplesByRowid() {
        seedVocals()

        val sample = sampleOf(card("vocals", Match.IS_ANY_OF, texts("Female"))) as GeneratorQuery.Sample.Keys

        assertTrue(sample.byRowid)
        val rowid = db.query("SELECT rowid FROM song WHERE id = 'nonino'", null).use { it.moveToFirst(); it.getLong(0) }
        assertEquals(listOf(rowid), db.query(sample.query).use { c -> generateSequence { if (c.moveToNext()) c.getLong(0) else null }.toList() })
    }
}
