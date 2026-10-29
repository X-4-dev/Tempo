package com.cappielloantonio.tempo.search

import androidx.sqlite.db.SimpleSQLiteQuery
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.library.read.FtsQuery

/**
 * The unified search's queries over the local copy (unified search, boards 3–6): the words through
 * the full-text tables (a song's title, artist and album; an album's name and album artist; an
 * artist's name), the filters and the scope as conditions, the order, and a page.
 *
 * Lists of ids (a scope's items, the downloaded songs) are written into the SQL as quoted literals
 * rather than bound: a playlist or the downloads can hold thousands, past SQLite's 999 bound values
 * on Android 11. The quotes in an id are doubled, so an id can't end the literal.
 */
object SearchSql {
    /** Ids written into one query at most; past it the rest are left out (about 0.5 MB of SQL). */
    const val MAX_IDS = 20_000

    /** One run of the results, in their order: [LocalSearch] reads a page across the runs in turn. */
    class Part internal constructor(private val sql: String, private val args: List<Any?>, private val countSql: String, private val countArgs: List<Any?>) {
        fun select(limit: Int, offset: Int) = SimpleSQLiteQuery("$sql LIMIT ? OFFSET ?", (args + listOf(limit, offset)).toTypedArray())

        /** This run's rows, counted (needed only to skip past all of them). */
        fun count() = SimpleSQLiteQuery(countSql, countArgs.toTypedArray())
    }

    private class Query(val from: String) {
        val where = mutableListOf<String>()
        val whereArgs = mutableListOf<Any?>()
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

        fun where(condition: String, vararg args: Any?) {
            where += condition
            whereArgs.addAll(args)
        }

        private fun clause(conditions: List<String>) = if (conditions.isEmpty()) "" else " WHERE " + conditions.joinToString(" AND ")

        private fun part(columns: String, conditions: List<String>, args: List<Any?>, order: String, orderArgs: List<Any?>) =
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
            val table = wordsTable
            val name = nameColumn
            if (table == null || name == null || matchAt < 0) return listOf(part(columns, where, whereArgs, order, orderArgs))
            val out = listOfNotNull(leadOut)
            val named = where.toMutableList().also { it[matchAt] = "$table.$name MATCH ?" } + out
            val rest = where + "$table.rowid NOT IN (SELECT t.docid FROM $table t WHERE t.$name MATCH ?)" + out
            return listOfNotNull(
                lead,
                part(columns, named, whereArgs + leadOutArgs, order, orderArgs),
                part(columns, rest, whereArgs + wordsMatch + leadOutArgs, restOrder, emptyList()),
            )
        }

        /**
         * The rows' count. With the words as the only condition it is read from the full-text index
         * alone: 0.02 s for "love" in 1.7 M songs, where the join read each of its 51 k rows (2 s
         * warm, 21 s cold, emulator pass 2026-10-29).
         */
        fun count(): SimpleSQLiteQuery {
            val table = wordsTable
            if (table != null && where.size == 1) return SimpleSQLiteQuery("SELECT COUNT(*) FROM $table WHERE $table MATCH ?", arrayOf(wordsMatch))
            return SimpleSQLiteQuery("SELECT COUNT(*) FROM $from${clause(where)}", whereArgs.toTypedArray())
        }
    }

    /** [ids] as `'a','b'` (quotes doubled); `NULL` for none, which matches nothing. */
    @JvmStatic
    fun literals(ids: Collection<String>): String =
        if (ids.isEmpty()) "NULL" else ids.asSequence().take(MAX_IDS).joinToString(",") { "'" + it.replace("'", "''") + "'" }

    private fun placeholders(count: Int) = List(count) { "?" }.joinToString(",")

    /** [text] for a LIKE prefix test, its wildcards escaped with `\`. */
    private fun likePrefix(text: String) = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

    // The words as an FTS match; text without words matches nothing ("0"), as the old search did
    private fun Query.words(spec: SearchSpec, table: String) {
        if (spec.text.isBlank()) return
        val match = FtsQuery.matchText(spec.text)
        if (match == null) {
            where("0")
            return
        }
        matchAt = where.size
        where("$table MATCH ?", match)
        wordsTable = table
        wordsMatch = match
    }

    /**
     * [column] being the words, then starting with them, then the rest, [then] between equals. With
     * [indexed], the full-text column holding [column]: the rows found by the index's other columns
     * come after all of these (see Query.parts).
     */
    private fun Query.bestMatch(column: String, spec: SearchSpec, then: String, indexed: String? = null) {
        val text = FtsQuery.withApostrophes(spec.text.trim())
        order = "CASE WHEN $column = ? COLLATE NOCASE THEN 0 WHEN $column LIKE ? ESCAPE '\\' THEN 1 ELSE 2 END, $then"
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

    private fun songs(spec: SearchSpec, lib: Int?, downloaded: Collection<String>?): Query {
        val text = spec.text.isNotBlank()
        val filters = spec.filters
        // The facts only when a filter or the order reads them: joining them for every match was a
        // read per song (51 k for "love")
        val facts = filters.starred || filters.ratedFourPlus || filters.neverPlayed || spec.effectiveSort() == SearchSort.MOST_PLAYED
        // With words, from their matches (CROSS JOIN keeps that order): left to SQLite, "tango" in
        // Jazz started from the genre's 181 k songs and took 110 s; this way 0.09 s (emulator pass 2026-10-29)
        val q = Query((if (text) "song_fts CROSS JOIN song ON song.rowid = song_fts.rowid" else "song") + (if (facts) " LEFT JOIN song_facts f ON f.song_rowid = song.rowid" else ""))
        q.words(spec, "song_fts")
        if (lib != null) q.where("song.library_id = ?", lib)
        if (filters.starred) q.where("f.starred = 1")
        if (filters.ratedFourPlus) q.where("f.rating >= 4")
        if (filters.neverPlayed) q.where("COALESCE(f.play_count, 0) = 0")
        // From the genre's rows, as the smart playlists do: a test per song took seconds on 1.6 M songs
        if (filters.genres.isNotEmpty()) q.where("song.id IN (SELECT sg.song_id FROM song_genre sg WHERE sg.genre_id IN (${genreIds(filters.genres)}))", *filters.genres.toTypedArray())
        q.years("song.year", filters)
        if (filters.releaseTypes.isNotEmpty()) {
            q.where(
                "song.rowid IN (SELECT v.song_rowid FROM song_value v WHERE v.kind = ${SongValueRow.KIND_ALBUM_TYPE} AND v.value IN (${placeholders(filters.releaseTypes.size)}))",
                *filters.releaseTypes.toTypedArray(),
            )
        }
        if (filters.downloaded) q.where("song.id IN (${literals(downloaded.orEmpty())})")
        val scope = spec.scope
        if (scope != null) {
            when (scope.kind) {
                SearchScope.Kind.SONGS -> q.where("song.id IN (${literals(scope.ids)})")
                SearchScope.Kind.DOWNLOADS -> q.where("song.id IN (${literals(downloaded.orEmpty())})")
                SearchScope.Kind.ALBUM -> q.where("song.album_id = ?", scope.ids.firstOrNull())
                SearchScope.Kind.ALBUMS -> q.where("song.album_id IN (${literals(scope.ids)})")
                SearchScope.Kind.ARTIST -> {
                    val id = scope.ids.firstOrNull()
                    q.where("(song.artist_id = ? OR song.album_artist_id = ? OR song.rowid IN (SELECT sa.song_rowid FROM song_artist sa WHERE sa.artist_id = ?))", id, id, id)
                }
                SearchScope.Kind.ARTISTS -> {
                    val ids = literals(scope.ids)
                    q.where("(song.artist_id IN ($ids) OR song.album_artist_id IN ($ids) OR song.rowid IN (SELECT sa.song_rowid FROM song_artist sa WHERE sa.artist_id IN ($ids)))")
                }
            }
        }
        val ties = "song.sort_title, song.id"
        when (spec.effectiveSort()) {
            SearchSort.BEST_MATCH -> q.bestMatch("song.title", spec, ties, indexed = "title")
            SearchSort.NAME -> q.order = ties
            SearchSort.YEAR -> q.order = "song.year DESC, $ties"
            SearchSort.MOST_PLAYED -> q.order = "COALESCE(f.play_count, 0) DESC, $ties"
            SearchSort.RECENTLY_ADDED -> q.order = "song.created_at DESC, song.id DESC"
            SearchSort.ALBUM_ORDER -> q.order = "song.disc, song.track, $ties"
        }
        if (spec.effectiveSort() == SearchSort.BEST_MATCH && q.matchAt >= 0 && filters.isEmpty() && scope == null) {
            namesStartingWith(q, spec, lib, "song", "sort_title", ties)
        }
        return q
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
     * here though the count leaves it out.
     */
    private fun namesStartingWith(q: Query, spec: SearchSpec, lib: Int?, table: String, sortColumn: String, ties: String) {
        val key = orderKey(FtsQuery.withApostrophes(spec.text))
        if (key.isEmpty()) return
        val range = "$table.$sortColumn >= ? AND $table.$sortColumn < ?"
        val rangeArgs = listOf<Any?>(key, key + LAST_CHARACTER)
        val conditions = range + if (lib != null) " AND $table.library_id = ?" else ""
        val args = if (lib != null) rangeArgs + lib else rangeArgs
        val from = "$table INDEXED BY index_${table}_${sortColumn}_id"
        q.lead = Part("SELECT $table.* FROM $from WHERE $conditions ORDER BY $ties", args, "SELECT COUNT(*) FROM $from WHERE $conditions", args)
        q.leadOut = "NOT ($range)"
        q.leadOutArgs.addAll(rangeArgs)
    }

    // U+10FFFF, after every character: the end of the range of strings starting with a key
    private val LAST_CHARACTER = String(Character.toChars(0x10FFFF))
    private val spaces = Regex("\\s+")

    /** [text] as Navidrome writes an order title: lower case, accents off, straight quotes, ß as ss, single spaces. */
    internal fun orderKey(text: String): String =
        (FtsQuery.fold(text) ?: "").replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"').replace("ß", "ss")
            .trim().replace(spaces, " ")

    /** The songs (`song.*`) as runs to page through (LocalSearch.songs). [downloaded]: the downloaded songs' ids, needed by the Downloaded filter and scope. */
    @JvmStatic
    fun songParts(spec: SearchSpec, lib: Int?, downloaded: Collection<String>?) = songs(spec, lib, downloaded).parts("song.*")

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
        if (filters.ratedFourPlus) q.where("COALESCE(album.rating, 0) >= 4")
        if (filters.neverPlayed) q.where("NOT EXISTS (SELECT 1 FROM song s JOIN song_facts f ON f.song_rowid = s.rowid WHERE s.album_id = album.id AND f.play_count > 0)")
        if (filters.genres.isNotEmpty()) q.where("album.id IN (SELECT ag.album_id FROM album_genre ag WHERE ag.genre_id IN (${genreIds(filters.genres)}))", *filters.genres.toTypedArray())
        q.years("album.max_year", filters)
        // The album's own MusicBrainz type, which may name several ("album; live")
        if (filters.releaseTypes.isNotEmpty()) {
            val types = filters.releaseTypes.sorted()
            q.where("(" + types.joinToString(" OR ") { "lower(album.release_type) LIKE ?" } + ")", *types.map { "%$it%" }.toTypedArray())
        }
        if (filters.downloaded) q.where("album.id IN (SELECT s.album_id FROM song s WHERE s.id IN (${literals(downloaded.orEmpty())}))")
        val scope = spec.scope
        if (scope != null) {
            when (scope.kind) {
                SearchScope.Kind.SONGS -> q.where("album.id IN (SELECT s.album_id FROM song s WHERE s.id IN (${literals(scope.ids)}))")
                SearchScope.Kind.DOWNLOADS -> q.where("album.id IN (SELECT s.album_id FROM song s WHERE s.id IN (${literals(downloaded.orEmpty())}))")
                SearchScope.Kind.ALBUMS -> q.where("album.id IN (${literals(scope.ids)})")
                SearchScope.Kind.ALBUM -> q.where("album.id = ?", scope.ids.firstOrNull())
                SearchScope.Kind.ARTIST -> q.where("album.id IN (SELECT aa.album_id FROM album_artist aa WHERE aa.artist_id = ?)", scope.ids.firstOrNull())
                SearchScope.Kind.ARTISTS -> q.where("album.id IN (SELECT aa.album_id FROM album_artist aa WHERE aa.artist_id IN (${literals(scope.ids)}))")
            }
        }
        val ties = "album.sort_name, album.id"
        when (spec.effectiveSort()) {
            SearchSort.BEST_MATCH -> q.bestMatch("album.name", spec, ties, indexed = "name")
            SearchSort.NAME -> q.order = ties
            SearchSort.YEAR -> q.order = "album.max_year DESC, $ties"
            SearchSort.MOST_PLAYED -> q.order = "(SELECT COALESCE(SUM(f.play_count), 0) FROM song s JOIN song_facts f ON f.song_rowid = s.rowid WHERE s.album_id = album.id) DESC, $ties"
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
        if (lib != null) q.where("EXISTS (SELECT 1 FROM album_artist aa JOIN album a ON a.id = aa.album_id WHERE aa.artist_id = artist.id AND a.library_id = ?)", lib)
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
        if (filters.downloaded) q.where(artistsOfSongs(literals(downloaded.orEmpty())))
        val scope = spec.scope
        if (scope != null) {
            when (scope.kind) {
                SearchScope.Kind.SONGS -> q.where(artistsOfSongs(literals(scope.ids)))
                SearchScope.Kind.DOWNLOADS -> q.where(artistsOfSongs(literals(downloaded.orEmpty())))
                SearchScope.Kind.ARTISTS -> q.where("artist.id IN (${literals(scope.ids)})")
                SearchScope.Kind.ARTIST -> q.where("artist.id = ?", scope.ids.firstOrNull())
                SearchScope.Kind.ALBUM -> q.where("artist.id IN (SELECT aa.artist_id FROM album_artist aa WHERE aa.album_id = ?)", scope.ids.firstOrNull())
                SearchScope.Kind.ALBUMS -> q.where("artist.id IN (SELECT aa.artist_id FROM album_artist aa WHERE aa.album_id IN (${literals(scope.ids)}))")
            }
        }
        val ties = "artist.sort_name, artist.id"
        // Artists have no year, plays or date added of their own: those orders keep the name
        if (spec.effectiveSort() == SearchSort.BEST_MATCH) q.bestMatch("artist.name", spec, "artist.album_count DESC, $ties") else q.order = ties
        return q
    }

    private fun artistsOfSongs(ids: String) =
        "artist.id IN (SELECT s.artist_id FROM song s WHERE s.id IN ($ids) UNION SELECT s.album_artist_id FROM song s WHERE s.id IN ($ids))"

    @JvmStatic
    fun artistParts(spec: SearchSpec, lib: Int?, downloaded: Collection<String>?) = artists(spec, lib, downloaded).parts("artist.*")

    @JvmStatic
    fun artistCount(spec: SearchSpec, lib: Int?, downloaded: Collection<String>?) = artists(spec, lib, downloaded).count()

    /** Whether the search needs the downloaded songs' ids: the Downloaded filter or the Downloads scope. */
    @JvmStatic
    fun needsDownloads(spec: SearchSpec): Boolean = spec.filters.downloaded || spec.scope?.kind == SearchScope.Kind.DOWNLOADS
}
