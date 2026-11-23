package com.cappielloantonio.tempo.search

import com.cappielloantonio.tempo.library.db.LibrarySql
import androidx.sqlite.db.SimpleSQLiteQuery
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.library.read.FtsQuery

/**
 * The unified search's queries over the local copy (unified search, boards 3–6): the words through
 * the full-text tables (a song's title, artist and album; an album's name and album artist; an
 * artist's name), the filters and the scope as conditions, the order, and a page.
 *
 * Lists of ids (a scope's items, the downloaded songs) are bound as one JSON array read by
 * `json_each` ([idSet]): a playlist or the downloads can hold thousands, past SQLite's 999 bound
 * values on Android 11, and none is left out (code health LIB-P7: written into the SQL as literals
 * they stopped at 20,000, and the rest were silently missing). Where SQLite has no JSON, they are
 * literals as before.
 */
object SearchSql {
    /** Ids written into one query as literals at most (no JSON): about 0.5 MB of SQL. */
    const val MAX_IDS = 20_000

    /** Whether this SQLite reads JSON (`json_each`); [LocalLibrary] asks when it opens a library. */
    @Volatile
    @JvmStatic
    var jsonIds: Boolean = true

    private val gson = com.google.gson.Gson()

    /** A set of [ids] for `IN (...)`: its SQL, and the arguments it binds. */
    class IdSet(val sql: String, val args: Array<Any?>)

    /**
     * A condition on the set of [ids]: [condition] gets the set's SQL, to use as often as it needs,
     * and the set's arguments are bound once for each use, in order.
     */
    private fun Query.whereIds(ids: Collection<String>, condition: (String) -> String) {
        val set = idSet(ids)
        val text = condition(set.sql)
        val uses = text.split(set.sql).size - 1
        where(text, *Array(uses) { set.args }.flatten().toTypedArray())
    }

    @JvmStatic
    fun idSet(ids: Collection<String>): IdSet = when {
        ids.isEmpty() -> IdSet("NULL", emptyArray())
        jsonIds -> IdSet("SELECT value FROM json_each(?)", arrayOf(gson.toJson(ids)))
        else -> IdSet(literals(ids), emptyArray())
    }

    /** One run of the results, in their order: [LocalSearch] reads a page across the runs in turn. */
    class Part internal constructor(private val sql: String, private val args: List<Any?>, private val countSql: String, private val countArgs: List<Any?>) {
        fun select(limit: Int, offset: Int) = SimpleSQLiteQuery("$sql LIMIT ? OFFSET ?", (args + listOf(limit, offset)).toTypedArray())

        /** This run's rows, counted (needed only to skip past all of them). */
        fun count() = SimpleSQLiteQuery(countSql, countArgs.toTypedArray())
    }

    private class Query(var from: String) {
        // What the count reads: [from] as built, before a list switches to walking an index
        private val countFrom = from
        val where = mutableListOf<String>()
        val whereArgs = mutableListOf<Any?>()
        // How many arguments each condition binds, in order (see conditionsBut)
        private val argCounts = mutableListOf<Int>()
        // Whether a condition reads the item's row; with words, one that doesn't is tested on the word
        // index's docid alone, so the count needs no row (see count)
        var needsRow = false
        // The words as a set of rowids tested while walking an order index, instead of their matches
        // driving (see songs): their table's rowid is then the item's
        var walked = false
        var order = ""
        val orderArgs = mutableListOf<Any?>()
        // The full-text table and match when the words are the only condition (see count)
        var wordsTable: String? = null
        var wordsMatch: String? = null
        // Where the match is among the conditions
        var matchAt = -1
        // With words, the indexed name column read first (see parts), and the order of the rows found by the other columns
        var nameColumn: String? = null
        var restOrder = ""
        // A run read before the others straight from an index, and the condition keeping its rows out of them (see songs)
        var lead: Part? = null
        var leadOut: String? = null
        val leadOutArgs = mutableListOf<Any?>()
        // Most played as two runs: the played rows by their plays, then the rest by [restOrder] from [restFrom] (see mostPlayed)
        var played: String? = null
        var restFrom: String? = null
        // A count quicker than counting the rows the conditions give (see songs)
        var quickCount: SimpleSQLiteQuery? = null

        /** A condition on the item's row. */
        fun where(condition: String, vararg args: Any?) {
            whereRowFree(condition, *args)
            needsRow = true
        }

        /** A condition on the item's rowid alone (with words, written on the word index's docid). */
        fun whereRowFree(condition: String, vararg args: Any?) {
            where += condition
            whereArgs.addAll(args)
            argCounts += args.size
        }

        /** The conditions but the one at [skip], with their arguments. */
        fun conditionsBut(skip: Int): Pair<List<String>, List<Any?>> {
            val conditions = ArrayList<String>()
            val args = ArrayList<Any?>()
            var at = 0
            for (i in where.indices) {
                if (i != skip) {
                    conditions += where[i]
                    args.addAll(whereArgs.subList(at, at + argCounts[i]))
                }
                at += argCounts[i]
            }
            return conditions to args
        }

        private fun clause(conditions: List<String>) = if (conditions.isEmpty()) "" else " WHERE " + conditions.joinToString(" AND ")

        private fun part(columns: String, conditions: List<String>, args: List<Any?>, order: String, orderArgs: List<Any?>, from: String = this.from) =
            Part("SELECT $columns FROM $from${clause(conditions)} ORDER BY $order", args + orderArgs, "SELECT COUNT(*) FROM $from${clause(conditions)}", args)

        /**
         * The results as runs. Best match with words is two: the rows whose name holds every word,
         * in best-match order, then those found only by another column (a song by its artist or
         * album), by name. Ordering the whole match in one query sorted every row the other columns
         * added: "l" matches 522 k songs where titles alone match 252 k, and took 0.79 s warm where
         * 0.46 s did before (emulator pass 2026-10-29). Read in turn, a page that the first run fills
         * never reads the second. (One UNION ALL ran both: 1.03 s.) A [lead] run goes before both.
         */
        fun parts(columns: String): List<Part> {
            val playedRows = played
            if (playedRows != null) {
                return listOf(
                    part(columns, where + playedRows, whereArgs, order, orderArgs),
                    part(columns, where + "NOT ($playedRows)", whereArgs, restOrder, emptyList(), restFrom ?: from),
                )
            }
            val table = wordsTable
            val name = nameColumn
            if (table == null || name == null || matchAt < 0) return listOf(part(columns, where, whereArgs, order, orderArgs))
            val out = listOfNotNull(leadOut)
            // Walked, the words are rowid sets tested on the walked index's rows (see songs)
            val rowid = if (walked) "song.rowid" else "$table.rowid"
            val nameMatch = if (walked) "$rowid IN (SELECT n.docid FROM $table n WHERE n.$name MATCH ?)" else "$table.$name MATCH ?"
            val named = where.toMutableList().also { it[matchAt] = nameMatch } + out
            val rest = where + "$rowid NOT IN (SELECT t.docid FROM $table t WHERE t.$name MATCH ?)" + out
            return listOfNotNull(
                lead,
                part(columns, named, whereArgs + leadOutArgs, order, orderArgs),
                part(columns, rest, whereArgs + wordsMatch + leadOutArgs, restOrder, emptyList()),
            )
        }

        /**
         * The rows' count. With the words and conditions on the docid alone it is read from the
         * full-text index and those sets, no row: 0.02 s for "love" in 1.7 M songs, where the join
         * read each of its 51 k rows (2 s warm, 21 s cold, emulator pass 2026-10-29).
         */
        fun count(): SimpleSQLiteQuery {
            quickCount?.let { return it }
            val table = wordsTable
            if (table != null && !walked && !needsRow) return SimpleSQLiteQuery("SELECT COUNT(*) FROM $table${clause(where)}", whereArgs.toTypedArray())
            return SimpleSQLiteQuery("SELECT COUNT(*) FROM $countFrom${clause(where)}", whereArgs.toTypedArray())
        }
    }

    /** [ids] as `'a','b'` (quotes doubled); `NULL` for none, which matches nothing. */
    @JvmStatic
    fun literals(ids: Collection<String>): String =
        if (ids.isEmpty()) "NULL" else ids.asSequence().take(MAX_IDS).joinToString(",") { "'" + it.replace("'", "''") + "'" }

    private fun placeholders(count: Int) = List(count) { "?" }.joinToString(",")

    /** [text] for a LIKE prefix test, its wildcards escaped with `\`. */
    private fun likePrefix(text: String) = LibrarySql.escapeLike(text) + "%"

    // The words as an FTS match; text without words matches nothing ("0"), as the old search did
    private fun Query.words(spec: SearchSpec, table: String) {
        if (spec.text.isBlank()) return
        val match = FtsQuery.matchText(spec.text)
        if (match == null) {
            where("0")
            return
        }
        matchAt = where.size
        if (walked) whereRowFree("song.rowid IN (SELECT w.docid FROM $table w WHERE w.$table MATCH ?)", match)
        else whereRowFree("$table MATCH ?", match)
        wordsTable = table
        wordsMatch = match
    }

    /**
     * [column] being the words, then starting with them, then the rest, [then] between equals. [column]
     * is a folded name (`search_`, LIB-1), compared with the words folded alike: SQLite's NOCASE and
     * LIKE fold ASCII only, so "αγαπη" didn't put "Αγάπη" first. With [indexed], the full-text column
     * holding [column]: the rows found by the index's other columns come after all of these (see Query.parts).
     */
    private fun Query.bestMatch(column: String, spec: SearchSpec, then: String, indexed: String? = null) {
        val text = FtsQuery.fold(FtsQuery.withApostrophes(spec.text.trim())).orEmpty()
        order = "CASE WHEN $column = ? THEN 0 WHEN $column LIKE ? ESCAPE '\\' THEN 1 ELSE 2 END, $then"
        orderArgs.add(text)
        orderArgs.add(likePrefix(text))
        nameColumn = indexed
        restOrder = then
    }

    private fun genreIds(names: Set<String>) = "SELECT g.id FROM genre g WHERE g.name IN (${placeholders(names.size)})"

    // The year range, either end open; a song or album without a year (0) is in no range
    private fun Query.years(column: String, filters: SearchFilters) {
        val from = filters.yearFrom
        val to = filters.yearTo
        when {
            from != null && to != null -> where("$column BETWEEN ? AND ?", from, to)
            from != null -> where("$column >= ?", from)
            to != null -> where("$column BETWEEN 1 AND ?", to)
        }
    }

    // ---- Songs ----

    /**
     * [bigGenre]: the chosen genres hold at least [BIG_GENRE] songs (LocalSearch counts them with
     * [genreSongCount]), so a list of them by name is read walking the name index, testing each
     * song, rather than sorting all of them: Pop's first 60 of 220 k songs took 0.86 s warm and 21 s
     * cold, walking 0.08 s (emulator pass 2026-10-29). A small genre would have the walk read most of
     * the index for its songs, so it keeps the sort.
     *
     * [walkWords]: the words match many songs (LocalSearch decides with [wordWalkCount]), so the
     * list walks the order's index, testing each song against the words and filters as sets of
     * rowids, rather than reading and sorting every match: "love" by name took 64.9 s cold, walking
     * 0.28 s; with 1990–1999, 1.6 s (emulator pass 2026-11-03, PERF-1). Only [mayWalkWords] specs.
     */
    private fun songs(spec: SearchSpec, lib: Int?, downloaded: Collection<String>?, bigGenre: Boolean = false, walkWords: Boolean = false): Query {
        val text = spec.text.isNotBlank()
        val filters = spec.filters
        val mostPlayed = spec.effectiveSort() == SearchSort.MOST_PLAYED
        val walked = walkWords && text && mayWalkWords(spec)
        // Where a song's rowid is first known. With words driving, it is their docid: a filter given as
        // a set of rowids is then tested before the song's row is read. "love" in Orchestral read a row
        // per title holding the word, 53 k, to keep 218: 20.8 s cold; tested on the docid 0.75 s
        // (emulator pass 2026-11-03, PERF-1)
        val rowid = if (text && !walked) "song_fts.docid" else "song.rowid"
        // Never played is read per song without words: most songs pass, and so the order's index can be
        // walked. "Not among the played songs" had SQLite sort every song instead: by year, 0.04 s
        // became 3.6 s (emulator pass 2026-10-29). With words it is a set like the others
        val neverPlayedPerRow = filters.neverPlayed && !text
        // The facts only when a filter or the order reads them: joining them for every match was a
        // read per song (51 k for "love")
        val factsJoin = if (neverPlayedPerRow || mostPlayed) " LEFT JOIN song_facts f ON f.song_rowid = song.rowid" else ""
        // With words, from their matches (CROSS JOIN keeps that order): left to SQLite, "tango" in
        // Jazz started from the genre's 181 k songs and took 110 s; this way 0.09 s (emulator pass 2026-10-29)
        val q = Query((if (text && !walked) "song_fts CROSS JOIN song ON song.rowid = song_fts.rowid" else "song") + factsJoin)
        q.walked = walked
        q.words(spec, "song_fts")
        // A list of songs (Describe's answer) is looked up by its ids, each filter a lookup per song: left
        // to SQLite, AudioMuse's 196 songs in Rock started from the genre's 154,587 rowids, reading a song
        // for each, 22.5 s cold; with the ids driving but the genre's set still built first, seconds more;
        // looked up per song, 0.36 s cold (plan 5 device check, 2026-11-12). A unary + keeps a term off
        // the indexes
        val perSong = spec.scope?.kind == SearchScope.Kind.SONGS
        val test = if (perSong) "+" else ""
        if (lib != null) q.where("${test}song.library_id = ?", lib)
        if (perSong) rowTests(q, filters) else rowSets(q, filters, rowid)
        if (neverPlayedPerRow) q.where("COALESCE(f.play_count, 0) = 0")
        // Walked, the years are a set from their index too: tested per word match they read each
        // match's row (22 s cold for "love" in the 1990s)
        if (walked) yearSet(q, filters, rowid) else q.years("${test}song.year", filters)
        if (filters.downloaded) q.whereIds(downloaded.orEmpty()) { set -> "song.id IN ($set)" }
        val scope = spec.scope
        if (scope != null) {
            when (scope.kind) {
                SearchScope.Kind.SONGS -> q.whereIds(scope.ids) { set -> "song.id IN ($set)" }
                SearchScope.Kind.DOWNLOADS -> q.whereIds(downloaded.orEmpty()) { set -> "song.id IN ($set)" }
                SearchScope.Kind.ALBUM -> q.where("song.album_id = ?", scope.ids.firstOrNull())
                SearchScope.Kind.ALBUMS -> q.whereIds(scope.ids) { set -> "song.album_id IN ($set)" }
                SearchScope.Kind.ARTIST -> {
                    val id = scope.ids.firstOrNull()
                    q.where("(song.artist_id = ? OR song.album_artist_id = ? OR song.rowid IN (SELECT sa.song_rowid FROM song_artist sa WHERE sa.artist_id = ?))", id, id, id)
                }
                SearchScope.Kind.ARTISTS -> {
                    q.whereIds(scope.ids) { set -> "(song.artist_id IN ($set) OR song.album_artist_id IN ($set) OR song.rowid IN (SELECT sa.song_rowid FROM song_artist sa WHERE sa.artist_id IN ($set)))" }
                }
            }
        }
        val ties = "song.sort_title, song.id"
        val walk = (bigGenre && mayWalkGenre(spec)) || walked
        val byName = if (walk) "song INDEXED BY index_song_sort_title_id$factsJoin" else q.from
        when (spec.effectiveSort()) {
            // Walked, each run comes in name order from the index: the names that are the words or start
            // with them come first, in their own run (namesStartingWith), as they do without a walk
            SearchSort.BEST_MATCH -> if (walked) {
                q.bestMatch("song.search_title", spec, ties, indexed = "search_title")
                q.order = ties
                q.orderArgs.clear()
            } else q.bestMatch("song.search_title", spec, ties, indexed = "search_title")
            SearchSort.NAME -> q.order = ties
            SearchSort.YEAR -> q.order = "song.year DESC, $ties"
            // With words, one sort of their matches: as two runs each read them all again ("l": 0.6 s became 1 s)
            SearchSort.MOST_PLAYED -> if (text) q.order = "COALESCE(f.play_count, 0) DESC, $ties" else mostPlayed(q, "f.play_count DESC, $ties", PLAYED_SONGS, ties, byName)
            SearchSort.RECENTLY_ADDED -> q.order = "song.created_at DESC, song.id DESC"
            // As the album page orders them (LIB-6): untagged songs by title
            SearchSort.ALBUM_ORDER -> q.order = "song.disc, song.track, song.title COLLATE NOCASE, song.id"
        }
        // By year or date added the walk takes their indexes: Pop by year 0.97 s became 0.10 s, by date 0.99 s 0.07 s
        val walkIndex = when {
            !walk -> null
            q.order == ties -> "index_song_sort_title_id"
            spec.effectiveSort() == SearchSort.YEAR -> "index_song_year"
            spec.effectiveSort() == SearchSort.RECENTLY_ADDED -> "index_song_created_at_id"
            else -> null
        }
        if (walkIndex != null) q.from = "song INDEXED BY $walkIndex$factsJoin"
        // A genre alone is counted from its rows (their foreign key keeps them to stored songs): counting
        // Pop's songs through the song table took 1 s, its rows 0.08 s (emulator pass 2026-10-29)
        if (!text && scope == null && lib == null && filters == SearchFilters(genres = filters.genres) && filters.genres.isNotEmpty()) {
            q.quickCount = SimpleSQLiteQuery("SELECT COUNT(DISTINCT sg.song_id) FROM song_genre sg WHERE sg.genre_id IN (${genreIds(filters.genres)})", filters.genres.toTypedArray())
        }
        if (spec.effectiveSort() == SearchSort.BEST_MATCH && q.matchAt >= 0 && ((filters.isEmpty() && scope == null) || walked)) {
            namesStartingWith(q, spec, lib, "song", "sort_title", ties)
        }
        return q
    }

    /**
     * The filters that are sets of song rowids, tested on [rowid]: starred, rated, never played (with
     * words), the genres and the album types. Their rows come from small indexes or index ranges.
     */
    private fun rowSets(q: Query, filters: SearchFilters, rowid: String) {
        // The loved songs' index (song_facts_loved): a few rows among one per song
        if (filters.starred) q.whereRowFree("$rowid IN (SELECT l.song_rowid FROM song_facts l WHERE l.starred = 1)")
        // From the rated songs' index (its "rating != 0" spelled out for the planner): a test per song
        // walked all 1.7 M songs by name for a few rated ones, 3 s (emulator pass 2026-10-29)
        if (filters.ratedFourPlus) q.whereRowFree("$rowid IN (SELECT r.song_rowid FROM song_facts r WHERE r.rating != 0 AND r.rating >= 4)")
        // With words (see songs): not among the played songs, from their index (song_facts_counted)
        if (filters.neverPlayed && q.wordsTable != null) q.whereRowFree("$rowid NOT IN (SELECT c.song_rowid FROM song_facts c WHERE c.play_count > 0)")
        if (filters.genres.isNotEmpty()) {
            if (genreRowids) {
                // As rowids from the (genre_id, song_rowid) index, no song read (PERF-1)
                q.whereRowFree("$rowid IN (SELECT sg.song_rowid FROM song_genre sg WHERE sg.genre_id IN (${genreIds(filters.genres)}))", *filters.genres.toTypedArray())
            } else {
                // Until the genre rows hold their songs' rowids (GenreRowids): from the genre's rows, as
                // the smart playlists do; a test per song took seconds on 1.6 M songs
                q.where("song.id IN (SELECT sg.song_id FROM song_genre sg WHERE sg.genre_id IN (${genreIds(filters.genres)}))", *filters.genres.toTypedArray())
            }
        }
        // The album types and AudioMuse's moods and vocals: from the (kind, value) key
        for ((kind, values) in valueSets(filters)) {
            if (values.isEmpty()) continue
            q.whereRowFree(
                "$rowid IN (SELECT v.song_rowid FROM song_value v WHERE v.kind = $kind AND v.value IN (${placeholders(values.size)}))",
                *values.toTypedArray(),
            )
        }
        // The BPM range, from song_facts' bpm index; an unknown BPM (null) never matches
        bpmRange(filters) { range, args -> q.whereRowFree("$rowid IN (SELECT b.song_rowid FROM song_facts b WHERE $range)", *args) }
    }

    /**
     * [rowSets]' filters as a lookup per song, for a short list of songs that drives the query: each from
     * its table's key (song_genre's song id, song_facts' and song_value's song rowid), never a filter's
     * whole set. Never played is read per song by the caller already (no words).
     */
    private fun rowTests(q: Query, filters: SearchFilters) {
        if (filters.starred) q.whereRowFree("EXISTS (SELECT 1 FROM song_facts l WHERE l.song_rowid = song.rowid AND l.starred = 1)")
        if (filters.ratedFourPlus) q.whereRowFree("EXISTS (SELECT 1 FROM song_facts r WHERE r.song_rowid = song.rowid AND r.rating >= 4)")
        if (filters.genres.isNotEmpty()) {
            q.where("EXISTS (SELECT 1 FROM song_genre sg WHERE sg.song_id = song.id AND sg.genre_id IN (${genreIds(filters.genres)}))", *filters.genres.toTypedArray())
        }
        for ((kind, values) in valueSets(filters)) {
            if (values.isEmpty()) continue
            q.whereRowFree(
                "EXISTS (SELECT 1 FROM song_value v WHERE v.song_rowid = song.rowid AND v.kind = $kind AND v.value IN (${placeholders(values.size)}))",
                *values.toTypedArray(),
            )
        }
        bpmRange(filters) { range, args -> q.whereRowFree("EXISTS (SELECT 1 FROM song_facts b WHERE b.song_rowid = song.rowid AND $range)", *args) }
    }

    /** The filters read from song_value: each kind with its chosen values (empty: not filtered). */
    private fun valueSets(filters: SearchFilters): List<Pair<Int, Set<String>>> = listOf(
        SongValueRow.KIND_ALBUM_TYPE to filters.releaseTypes,
        SongValueRow.KIND_MOOD to filters.moods,
        SongValueRow.KIND_VOCALS to filters.vocals,
        SongValueRow.KIND_INSTRUMENT to filters.instruments,
    )

    /**
     * The BPM range's test on `b.bpm` and its arguments, if one is set: an open start is from 1, as a
     * track without BPM has 0 on the server (spec 2026-11-09 T2).
     */
    private fun bpmRange(filters: SearchFilters, use: (String, Array<Any?>) -> Unit) {
        val from = filters.bpmFrom
        val to = filters.bpmTo
        when {
            from != null && to != null -> use("b.bpm BETWEEN ? AND ?", arrayOf(minOf(from, to), maxOf(from, to)))
            from != null -> use("b.bpm >= ?", arrayOf(from))
            to != null -> use("b.bpm BETWEEN 1 AND ?", arrayOf(to))
        }
    }

    // The year range as a set of rowids from the year index; see years
    private fun yearSet(q: Query, filters: SearchFilters, rowid: String) {
        val from = filters.yearFrom
        val to = filters.yearTo
        val set = "$rowid IN (SELECT y.rowid FROM song y INDEXED BY index_song_year WHERE "
        when {
            from != null && to != null -> q.whereRowFree("$set y.year BETWEEN ? AND ?)", from, to)
            from != null -> q.whereRowFree("$set y.year >= ?)", from)
            to != null -> q.whereRowFree("$set y.year BETWEEN 1 AND ?)", to)
        }
    }

    /**
     * Whether the genre rows hold their songs' rowids, indexed (GenreRowids made the index once they
     * all did): the search then reads a genre's songs as rowids. [LocalLibrary] sets it when it opens
     * a library.
     */
    @Volatile
    @JvmStatic
    var genreRowids: Boolean = false

    /** The index over song_genre (genre_id, song_rowid), made once every row holds its song's rowid. */
    const val GENRE_ROWID_INDEX = "song_genre_rowid"

    /** Songs the words and filters keep at least for the list to walk an order's index (see songs). */
    const val WALK_WORDS = 1_000

    /**
     * Whether a list of [spec]'s songs could walk an order index testing its words as a set: words,
     * no scope or Downloaded filter (their ids would be read per song), an order an index gives, and
     * genres only once they are read as rowids.
     */
    @JvmStatic
    fun mayWalkWords(spec: SearchSpec): Boolean {
        val filters = spec.filters
        return spec.text.isNotBlank() && FtsQuery.matchText(spec.text) != null && spec.scope == null && !filters.downloaded &&
            (filters.genres.isEmpty() || genreRowids) &&
            spec.effectiveSort() in setOf(SearchSort.BEST_MATCH, SearchSort.NAME, SearchSort.YEAR, SearchSort.RECENTLY_ADDED)
    }

    /**
     * How many songs hold the words and pass the set filters, read from the word index and those sets
     * alone (no song row), for [mayWalkWords] specs: the years and library left aside (see [yearShare]).
     */
    @JvmStatic
    fun wordWalkCount(spec: SearchSpec): SimpleSQLiteQuery {
        val q = Query("song_fts")
        q.words(spec, "song_fts")
        rowSets(q, spec.filters, "song_fts.docid")
        return q.count()
    }

    /** The songs in [spec]'s year range, from the year index, and (second query) about how many songs there are. */
    @JvmStatic
    fun yearShare(spec: SearchSpec): Pair<SimpleSQLiteQuery, SimpleSQLiteQuery> {
        val q = Query("song INDEXED BY index_song_year")
        q.years("song.year", spec.filters)
        // Rowids are kept (LIB-P3) and never VACUUMed: the largest is close to the count, and read at once
        return q.count() to SimpleSQLiteQuery("SELECT IFNULL(MAX(rowid), 0) FROM song")
    }

    /**
     * Plain typing's first run: the names that are the words or start with them, read in order from
     * the order-name index ([table].[sortColumn], [ties] its columns). The name run sorted every name
     * holding the words first: "l" sorted 252 k titles for its first six (0.42 s warm, 24 s cold);
     * this reads six (0.011 s cold, emulator pass 2026-10-29). Only without filters or scope, which
     * the index walk would test row by row.
     *
     * The key is the words as Navidrome writes an order name; a name it folds otherwise still comes,
     * in the name run. One it folds alike but the full-text index doesn't ("weiss" for "Weiß") comes
     * here though the count leaves it out, as would one whose sort tag differs from its name. The
     * run takes the order name's word for it rather than testing the full-text match per row: FTS4
     * runs the whole match for each, 5.7 s for "l". On the test library no order name in the "love"
     * range failed the match, and the 3,324 songs whose order title starts otherwise than their title
     * differ by a leading space or folding (emulator pass 2026-10-29).
     */
    private fun namesStartingWith(q: Query, spec: SearchSpec, lib: Int?, table: String, sortColumn: String, ties: String) {
        val key = orderKey(FtsQuery.withApostrophes(spec.text))
        if (key.isEmpty()) return
        val range = "$table.$sortColumn >= ? AND $table.$sortColumn < ?"
        val rangeArgs = listOf<Any?>(key, key + LAST_CHARACTER)
        var conditions = range
        var args = rangeArgs
        if (q.walked) {
            // The filters (and library) as the other runs test them: on the walked index's rows
            val (others, othersArgs) = q.conditionsBut(q.matchAt)
            if (others.isNotEmpty()) {
                conditions += " AND " + others.joinToString(" AND ")
                args = args + othersArgs
            }
        } else if (lib != null) {
            conditions += " AND $table.library_id = ?"
            args = args + lib
        }
        val from = "$table INDEXED BY index_${table}_${sortColumn}_id"
        q.lead = Part("SELECT $table.* FROM $from WHERE $conditions ORDER BY $ties", args, "SELECT COUNT(*) FROM $from WHERE $conditions", args)
        // A row without an order name is outside the range: the NULL of a bare NOT would drop it from the other runs
        q.leadOut = "($table.$sortColumn IS NULL OR NOT ($range))"
        q.leadOutArgs.addAll(rangeArgs)
    }

    // U+10FFFF, after every character: the end of the range of strings starting with a key
    private val LAST_CHARACTER = String(Character.toChars(0x10FFFF))
    private val spaces = Regex("\\s+")

    /** [text] as Navidrome writes an order title: lower case, accents off, straight quotes, ß as ss, single spaces. */
    internal fun orderKey(text: String): String =
        (FtsQuery.fold(text) ?: "").replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"').replace("ß", "ss")
            .trim().replace(spaces, " ")

    // The played songs and their albums, from the played songs' index (a few rows among one per song).
    // The albums leave out a song without one: a NULL would make NOT IN match nothing
    private const val PLAYED_SONGS = "song.rowid IN (SELECT c.song_rowid FROM song_facts c WHERE c.play_count > 0)"
    private const val PLAYED_ALBUMS =
        "album.id IN (SELECT s.album_id FROM song_facts c JOIN song s ON s.rowid = c.song_rowid WHERE c.play_count > 0 AND s.album_id IS NOT NULL)"

    /**
     * Whether a list of [spec]'s songs could walk an order index for its genres (with [bigGenre]): no
     * words or scope, and only a genre (and never played, which most songs are) narrows it: anything
     * rarer could have the walk read the whole index. LocalSearch counts the genre only then.
     */
    @JvmStatic
    fun mayWalkGenre(spec: SearchSpec): Boolean {
        val filters = spec.filters
        return spec.text.isBlank() && spec.scope == null && filters.genres.isNotEmpty() && !filters.starred && !filters.ratedFourPlus &&
            !filters.hasYears() && filters.releaseTypes.isEmpty() && !filters.downloaded &&
            filters.moods.isEmpty() && filters.vocals.isEmpty() && filters.instruments.isEmpty() && !filters.hasBpm()
    }

    /** Songs in the chosen genres at least, for [bigGenre]: past about √(60 × 1.7 M) the walk reads fewer rows than the sort. */
    const val BIG_GENRE = 10_000

    /**
     * Most played as two runs: the played rows ([played]) by [playedOrder], then the rest by
     * [restOrder] from [restFrom]. Ordering every row by its plays read the plays of each (1–1.4 s for
     * a genre's songs, 2 s for albums never played); the played rows are a few, and the rest come in
     * name order, which an index gives (emulator pass 2026-10-29).
     */
    private fun mostPlayed(q: Query, playedOrder: String, played: String, restOrder: String, restFrom: String) {
        q.order = playedOrder
        q.played = played
        q.restOrder = restOrder
        q.restFrom = restFrom
    }

    /** How many songs [genres] hold (a song in two of them twice), for [songParts]' bigGenre. */
    @JvmStatic
    fun genreSongCount(genres: Set<String>) =
        SimpleSQLiteQuery("SELECT COUNT(*) FROM song_genre sg WHERE sg.genre_id IN (${genreIds(genres)})", genres.toTypedArray())

    /**
     * The songs (`song.*`) as runs to page through (LocalSearch.songs). [downloaded]: the downloaded
     * songs' ids, needed by the Downloaded filter and scope; [bigGenre] and [walkWords]: see [songs].
     */
    @JvmStatic
    @JvmOverloads
    fun songParts(spec: SearchSpec, lib: Int?, downloaded: Collection<String>?, bigGenre: Boolean = false, walkWords: Boolean = false) =
        songs(spec, lib, downloaded, bigGenre, walkWords).parts("song.*")

    @JvmStatic
    fun songCount(spec: SearchSpec, lib: Int?, downloaded: Collection<String>?) = songs(spec, lib, downloaded).count()

    // ---- Albums ----

    private fun albums(spec: SearchSpec, lib: Int?, downloaded: Collection<String>?): Query {
        val text = spec.text.isNotBlank()
        val q = Query(if (text) "album_fts CROSS JOIN album ON album.rowid = album_fts.rowid" else "album")
        q.words(spec, "album_fts")
        if (lib != null) q.where("album.library_id = ?", lib)
        val filters = spec.filters
        if (filters.starred) q.where("album.id IN (SELECT album_id FROM loved_album)")
        // From the rated albums' index (LibraryDatabase.TRIGGERS): tested per album it read all 181 k for 2, 0.8 s
        if (filters.ratedFourPlus) q.where("album.id IN (SELECT r.id FROM album r WHERE r.rating != 0 AND r.rating >= 4)")
        // Not among the played songs' albums: a test of each album's songs took 1 s to count 181 k albums, this 0.04 s (emulator pass 2026-10-29)
        if (filters.neverPlayed) q.where("NOT ($PLAYED_ALBUMS)")
        if (filters.genres.isNotEmpty()) q.where("album.id IN (SELECT ag.album_id FROM album_genre ag WHERE ag.genre_id IN (${genreIds(filters.genres)}))", *filters.genres.toTypedArray())
        q.years("album.max_year", filters)
        // Its songs' album types, moods and vocals, as the songs filter reads them: an album matches when
        // any of its songs does. The album row keeps MusicBrainz's primary type alone ("album"), so a
        // LIKE on it found 23 of the 2,429 live albums, reading all 181 k albums (0.47 s); this 0.035 s
        // (emulator pass 2026-10-29)
        for ((kind, values) in valueSets(filters)) {
            if (values.isEmpty()) continue
            q.where(
                "album.id IN (SELECT s.album_id FROM song_value v JOIN song s ON s.rowid = v.song_rowid " +
                    "WHERE v.kind = $kind AND v.value IN (${placeholders(values.size)}))",
                *values.toTypedArray(),
            )
        }
        bpmRange(filters) { range, args -> q.where("album.id IN (SELECT s.album_id FROM song_facts b JOIN song s ON s.rowid = b.song_rowid WHERE $range)", *args) }
        if (filters.downloaded) q.whereIds(downloaded.orEmpty()) { set -> "album.id IN (SELECT s.album_id FROM song s WHERE s.id IN ($set))" }
        val scope = spec.scope
        if (scope != null) {
            when (scope.kind) {
                SearchScope.Kind.SONGS -> q.whereIds(scope.ids) { set -> "album.id IN (SELECT s.album_id FROM song s WHERE s.id IN ($set))" }
                SearchScope.Kind.DOWNLOADS -> q.whereIds(downloaded.orEmpty()) { set -> "album.id IN (SELECT s.album_id FROM song s WHERE s.id IN ($set))" }
                SearchScope.Kind.ALBUMS -> q.whereIds(scope.ids) { set -> "album.id IN ($set)" }
                SearchScope.Kind.ALBUM -> q.where("album.id = ?", scope.ids.firstOrNull())
                SearchScope.Kind.ARTIST -> q.where("album.id IN (SELECT aa.album_id FROM album_artist aa WHERE aa.artist_id = ?)", scope.ids.firstOrNull())
                SearchScope.Kind.ARTISTS -> q.whereIds(scope.ids) { set -> "album.id IN (SELECT aa.album_id FROM album_artist aa WHERE aa.artist_id IN ($set))" }
            }
        }
        val ties = "album.sort_name, album.id"
        when (spec.effectiveSort()) {
            SearchSort.BEST_MATCH -> q.bestMatch("album.search_name", spec, ties, indexed = "search_name")
            SearchSort.NAME -> q.order = ties
            SearchSort.YEAR -> q.order = "album.max_year DESC, $ties"
            SearchSort.MOST_PLAYED -> mostPlayed(q, "(SELECT SUM(f.play_count) FROM song s JOIN song_facts f ON f.song_rowid = s.rowid WHERE s.album_id = album.id) DESC, $ties", PLAYED_ALBUMS, ties, q.from)
            SearchSort.RECENTLY_ADDED -> q.order = "album.created_at DESC, album.id DESC"
            SearchSort.ALBUM_ORDER -> q.order = ties
        }
        if (spec.effectiveSort() == SearchSort.BEST_MATCH && q.matchAt >= 0 && filters.isEmpty() && scope == null) {
            namesStartingWith(q, spec, lib, "album", "sort_name", ties)
        }
        return q
    }

    @JvmStatic
    fun albumParts(spec: SearchSpec, lib: Int?, downloaded: Collection<String>?) = albums(spec, lib, downloaded).parts("album.*")

    @JvmStatic
    fun albumCount(spec: SearchSpec, lib: Int?, downloaded: Collection<String>?) = albums(spec, lib, downloaded).count()

    // ---- Artists ----

    private fun artists(spec: SearchSpec, lib: Int?, downloaded: Collection<String>?): Query {
        val text = spec.text.isNotBlank()
        val q = Query(if (text) "artist_fts CROSS JOIN artist ON artist.rowid = artist_fts.rowid" else "artist")
        q.words(spec, "artist_fts")
        if (lib != null) q.where(LibrarySql.ARTIST_IN_LIB_ARG, lib)
        val filters = spec.filters
        // Filters an artist has no answer to leave no artists (SearchFilters.appliesTo keeps them out of the results)
        if (!filters.appliesTo(SearchType.ARTISTS)) q.where("0")
        if (filters.starred) q.where("artist.id IN (SELECT artist_id FROM loved_artist)")
        if (filters.genres.isNotEmpty()) {
            q.where(
                "artist.id IN (SELECT aa.artist_id FROM album_artist aa WHERE aa.album_id IN (SELECT ag.album_id FROM album_genre ag WHERE ag.genre_id IN (${genreIds(filters.genres)})))",
                *filters.genres.toTypedArray(),
            )
        }
        if (filters.downloaded) artistsOfSongs(q, downloaded.orEmpty())
        val scope = spec.scope
        if (scope != null) {
            when (scope.kind) {
                SearchScope.Kind.SONGS -> artistsOfSongs(q, scope.ids)
                SearchScope.Kind.DOWNLOADS -> artistsOfSongs(q, downloaded.orEmpty())
                SearchScope.Kind.ARTISTS -> q.whereIds(scope.ids) { set -> "artist.id IN ($set)" }
                SearchScope.Kind.ARTIST -> q.where("artist.id = ?", scope.ids.firstOrNull())
                SearchScope.Kind.ALBUM -> q.where("artist.id IN (SELECT aa.artist_id FROM album_artist aa WHERE aa.album_id = ?)", scope.ids.firstOrNull())
                SearchScope.Kind.ALBUMS -> q.whereIds(scope.ids) { set -> "artist.id IN (SELECT aa.artist_id FROM album_artist aa WHERE aa.album_id IN ($set))" }
            }
        }
        val ties = "artist.sort_name, artist.id"
        // Artists have no year, plays or date added of their own: those orders keep the name
        if (spec.effectiveSort() == SearchSort.BEST_MATCH) q.bestMatch("artist.search_name", spec, "artist.album_count DESC, $ties") else q.order = ties
        return q
    }

    private fun artistsOfSongs(q: Query, ids: Collection<String>) =
        q.whereIds(ids) { set -> "artist.id IN (SELECT s.artist_id FROM song s WHERE s.id IN ($set) UNION SELECT s.album_artist_id FROM song s WHERE s.id IN ($set))" }

    @JvmStatic
    fun artistParts(spec: SearchSpec, lib: Int?, downloaded: Collection<String>?) = artists(spec, lib, downloaded).parts("artist.*")

    @JvmStatic
    fun artistCount(spec: SearchSpec, lib: Int?, downloaded: Collection<String>?) = artists(spec, lib, downloaded).count()

    /** Whether the search needs the downloaded songs' ids: the Downloaded filter or the Downloads scope. */
    @JvmStatic
    fun needsDownloads(spec: SearchSpec): Boolean = spec.filters.downloaded || spec.scope?.kind == SearchScope.Kind.DOWNLOADS
}
