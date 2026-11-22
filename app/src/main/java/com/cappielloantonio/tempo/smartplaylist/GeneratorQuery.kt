package com.cappielloantonio.tempo.smartplaylist

import com.cappielloantonio.tempo.library.db.LibrarySql
import androidx.sqlite.db.SimpleSQLiteQuery
import com.cappielloantonio.tempo.library.db.SongArtistRow
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.library.read.FtsQuery
import com.cappielloantonio.tempo.search.SearchSql
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/**
 * A generator's rules as one query over the local copy (spec §11.1), with Navidrome's meaning for
 * every field of §10.4: the selected columns are the songs' rowids and ids, in the rules' order.
 * Every value is a bound argument. Text matches are case-insensitive; a song without a rule-fields
 * row counts as unplayed, unrated and unloved, and its credits fall back to the song's artist.
 */
object GeneratorQuery {
    private const val DAY_MS = 86_400_000L

    fun build(form: RulesForm, libraryId: Int?, nowMs: Long): SimpleSQLiteQuery {
        val args = ArrayList<Any?>()
        val where = form.cards.mapNotNull { condition(it, nowMs, args) }.toMutableList()
        if (libraryId != null) {
            where += "s.library_id = ?"
            args += libraryId
        }
        args += minOf(form.limit ?: MAX_LIMIT, MAX_LIMIT)
        val sql = buildString {
            append("SELECT s.rowid, s.id FROM song s LEFT JOIN song_facts f ON f.song_rowid = s.rowid LEFT JOIN album a ON a.id = s.album_id")
            if (where.isNotEmpty()) append(" WHERE ").append(where.joinToString(" AND ") { "($it)" })
            append(" ORDER BY ").append(orderBy(form.order))
            append(" LIMIT ?")
        }
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    /** A random order's songs picked without [build]'s sort over every match. */
    sealed class Sample {
        /** Up to [limit] random songs of the whole library (or the shown one). */
        class AllSongs(val limit: Int) : Sample()

        /** The picked songs' keys in random order: rowids when [byRowid], song ids otherwise. */
        class Keys(val query: SimpleSQLiteQuery, val byRowid: Boolean) : Sample()
    }

    /**
     * The shortcut for a random order when no rule needs the songs' own columns: no rule, or one
     * genre, mood or album type rule that matches by "is any of" or "contains". The keys are picked
     * from the rule's own rows (each looked up for the shown library, when there is one), so only the
     * picked songs are read: `ORDER BY
     * random()` over [build] reads every matching song first ("Genre contains jazz": 9.9 s cold on
     * 1.6 M songs). Null when [build] is needed.
     */
    fun sample(form: RulesForm, libraryId: Int?, nowMs: Long): Sample? {
        if (form.order != Order.RANDOM) return null
        val limit = minOf(form.limit ?: MAX_LIMIT, MAX_LIMIT)
        val rules = form.cards.filter { condition(it, nowMs, ArrayList()) != null }
        if (rules.isEmpty()) return Sample.AllSongs(limit)
        val rule = rules.singleOrNull() ?: return null
        val like = when (rule.match) {
            Match.IS_ANY_OF -> false
            Match.CONTAINS -> true
            else -> return null
        }
        val values = texts(rule.value ?: return null)
        val args = ArrayList<Any?>()
        // The shown library is tested on rowids, so a genre's keys are its rows' song rowids then, once
        // they are all filled and indexed (GenreRowids)
        if (libraryId != null && rule.field.key == "genre" && !SearchSql.genreRowids) return null
        val keys = when (rule.field.key) {
            "genre" -> if (libraryId != null) genreSongRowids(values, like, args) else genreSongIds(values, like, args)
            "mood" -> valueRowids(SongValueRow.KIND_MOOD, values, like, args)
            "releasetype" -> valueRowids(SongValueRow.KIND_ALBUM_TYPE, values, like, args)
            "vocals" -> valueRowids(SongValueRow.KIND_VOCALS, values, like, args)
            "instrument" -> valueRowids(SongValueRow.KIND_INSTRUMENT, values, like, args)
            else -> return null
        }
        val byRowid = rule.field.key != "genre" || libraryId != null
        // The shown library, each key looked up in the small library index (LIB-P6): Jazz in a library
        // read and sorted every one of its songs, 24–30 s cold on 1.8 M songs; this way 2.5 s. A song
        // row looked up per key instead took 34–46 s (emulator, 2026-11-03)
        val inLibrary = if (libraryId == null) "" else {
            args += libraryId
            " WHERE EXISTS (SELECT 1 FROM song y INDEXED BY index_song_library_id WHERE y.library_id = ? AND y.rowid = k.song_rowid)"
        }
        args += limit
        // DISTINCT: a song can be in two of the matching genres
        val sql = "SELECT * FROM (SELECT DISTINCT * FROM ($keys)) k$inLibrary ORDER BY random() LIMIT ?"
        return Sample.Keys(SimpleSQLiteQuery(sql, args.toTypedArray()), byRowid)
    }

    // The song name index's order, as the search's (LIB-P6): NOCASE on COALESCE(sort_title, title)
    // sorted every match; sort_title drops a leading "The" and compares bytes
    private fun orderBy(order: Order): String {
        val ties = "s.sort_title, s.id"
        return when (order) {
            Order.RANDOM -> "random()"
            Order.RECENTLY_ADDED -> "s.created_at DESC, $ties"
            Order.YEAR_OLDEST -> "s.year ASC, $ties"
            Order.YEAR_NEWEST -> "s.year DESC, $ties"
            Order.MOST_PLAYED -> "COALESCE(f.play_count, 0) DESC, $ties"
            Order.HIGHEST_RATED -> "COALESCE(f.rating, 0) DESC, $ties"
            Order.RECENTLY_PLAYED -> "COALESCE(f.play_date, 0) DESC, $ties"
            Order.TITLE, Order.SERVER -> ties
        }
    }

    // ---- Conditions --------------------------------------------------------------------------

    private fun condition(card: Card, nowMs: Long, args: MutableList<Any?>): String? {
        val value = card.value ?: return null
        val match = card.match
        return when (card.field.key) {
            "title" -> words("search_title", match, value, args) ?: text("COALESCE(s.title, '')", match, value, args)
            "album" -> words("search_album", match, value, args) ?: text("COALESCE(s.album, '')", match, value, args)
            // From the genre's rows, not a test per song: 0.1 s instead of 23 s on 1.6 M songs. The genres
            // are looked up first: as a join, the name test's OR made SQLite scan every song_genre row
            "genre" -> anyNone(match, value, args) { values, like -> "s.id IN (${genreSongIds(values, like, args)})" }
            "mood" -> songValue(SongValueRow.KIND_MOOD, match, value, args)
            "releasetype" -> songValue(SongValueRow.KIND_ALBUM_TYPE, match, value, args)
            "vocals" -> songValue(SongValueRow.KIND_VOCALS, match, value, args)
            "instrument" -> songValue(SongValueRow.KIND_INSTRUMENT, match, value, args)
            "artist" -> words("search_artist", match, value, args) ?: credited(SongArtistRow.ROLE_ARTIST, "s.artist", match, value, args)
            "albumartist" -> credited(SongArtistRow.ROLE_ALBUM_ARTIST, "a.album_artist", match, value, args)
            "compilation" -> bool("COALESCE(f.compilation, a.compilation, 0)", value, args)
            "year" -> number("s.year", match, value, args)
            "originalyear" -> number("COALESCE(f.original_year, 0)", match, value, args)
            "dateadded" -> date("s.created_at", match, value, nowMs, args)
            "rating" -> number("COALESCE(f.rating, 0)", match, value, args)
            "loved" -> bool("COALESCE(f.starred, 0)", value, args)
            "playcount" -> number("COALESCE(f.play_count, 0)", match, value, args)
            "lastplayed" -> lastPlayed(match, value, nowMs, args)
            "dateloved" -> {
                args += cutoff(value, nowMs)
                "COALESCE(f.starred, 0) = 1 AND COALESCE(f.starred_at, 0) >= ?"
            }
            "albumrating" -> number("COALESCE(a.rating, 0)", match, value, args)
            "artistloved" -> {
                val loved = "EXISTS (SELECT 1 FROM song_artist sa JOIN loved_artist la ON la.artist_id = sa.artist_id " +
                    "WHERE sa.song_rowid = s.rowid AND +sa.role = ${SongArtistRow.ROLE_ARTIST}) " +
                    "OR EXISTS (SELECT 1 FROM loved_artist la WHERE la.artist_id = s.artist_id)"
                if ((value as? CardValue.Bool)?.value != false) loved else "NOT ($loved)"
            }
            "duration" -> number("s.duration", match, value, args)
            "bpm" -> number("f.bpm", match, value, args)?.let { "f.bpm IS NOT NULL AND $it" }
            else -> null
        }
    }

    private fun lower(text: String) = text.lowercase(Locale.ROOT)

    /** `%`, `_` and `\` matched literally, with `\` as the escape. */
    private fun escape(text: String) = LibrarySql.escapeLike(text)

    /**
     * Case-insensitive: SQLite's LIKE and NOCASE fold ASCII only, so each test also compares the
     * column's lower() with the value lower-cased (letters like "Ó" in the value).
     */
    private fun like(column: String, pattern: (String) -> String, value: String, args: MutableList<Any?>): String {
        args += pattern(escape(value))
        args += pattern(escape(lower(value)))
        return "$column LIKE ? ESCAPE '\\' OR lower($column) LIKE ? ESCAPE '\\'"
    }

    private fun equalsText(column: String, value: String, args: MutableList<Any?>): String {
        args += value
        args += lower(value)
        return "$column = ? COLLATE NOCASE OR lower($column) = ?"
    }

    private fun equalsAny(column: String, values: List<String>, args: MutableList<Any?>): String =
        "(" + values.joinToString(" OR ") { equalsText(column, it, args) } + ")"

    private fun likeAny(column: String, values: List<String>, args: MutableList<Any?>): String =
        "(" + values.joinToString(" OR ") { like(column, { p -> "%$p%" }, it, args) } + ")"

    private fun texts(value: CardValue): List<String> = when (value) {
        is CardValue.Texts -> RulesWriter.clean(value.values)
        is CardValue.Text -> listOfNotNull(value.value.trim().takeIf { it.isNotEmpty() })
        else -> emptyList()
    }

    private val wordShaped = Regex("[\\p{L}\\p{N}\\p{M}]+( +[\\p{L}\\p{N}\\p{M}]+)*")

    /**
     * "Contains" and "doesn't contain" through the word index's [ftsColumn] when every value is words
     * only (LIB-P6): a substring LIKE read every song ("title contains love": 26–30 s cold on 1.8 M
     * songs). Each value is a phrase whose last word is a prefix, `"dark side*"`, so it matches where
     * the words start ("love" finds "Lovely", no longer "Glove"), case and accents aside. Null for
     * other matches and for values with other characters ("100%", "AC/DC"), which keep the LIKE.
     */
    private fun words(ftsColumn: String, match: Match, value: CardValue, args: MutableList<Any?>): String? {
        if (match != Match.CONTAINS && match != Match.NOT_CONTAINS) return null
        // Folded as the index's columns are (LIB-1)
        val values = texts(value).map { FtsQuery.fold(it).orEmpty() }
        if (values.isEmpty() || !values.all { wordShaped.matches(it) }) return null
        val any = "(" + values.joinToString(" OR ") { v ->
            args += "\"" + v.split(' ').filter { it.isNotEmpty() }.joinToString(" ") + "*\""
            "s.rowid IN (SELECT w.docid FROM song_fts w WHERE w.$ftsColumn MATCH ?)"
        } + ")"
        return if (match == Match.CONTAINS) any else "NOT $any"
    }

    private fun text(column: String, match: Match, value: CardValue, args: MutableList<Any?>): String? {
        val values = texts(value)
        if (values.isEmpty()) return null
        return when (match) {
            Match.CONTAINS -> likeAny(column, values, args)
            Match.NOT_CONTAINS -> "NOT " + likeAny(column, values, args)
            Match.STARTS_WITH -> "(" + values.joinToString(" OR ") { like(column, { p -> "$p%" }, it, args) } + ")"
            Match.IS, Match.IS_ANY_OF -> equalsAny(column, values, args)
            else -> null
        }
    }

    /** Any of / none of / contains over a multi-valued field, [exists] building one EXISTS test. */
    private fun anyNone(match: Match, value: CardValue, args: MutableList<Any?>, exists: (List<String>, Boolean) -> String): String? {
        val values = texts(value)
        if (values.isEmpty()) return null
        return when (match) {
            Match.IS_ANY_OF -> exists(values, false)
            Match.IS_NONE_OF -> "NOT " + exists(values, false)
            Match.CONTAINS -> exists(values, true)
            else -> null
        }
    }

    /**
     * The ids of the songs in the genres matching [values]: from the genre's rows, not a test per song
     * (0.1 s instead of 23 s on 1.6 M songs). The genres are looked up first: as a join, the name test's
     * OR made SQLite scan every song_genre row.
     */
    private fun genreSongIds(values: List<String>, like: Boolean, args: MutableList<Any?>): String =
        "SELECT sg.song_id FROM song_genre sg WHERE sg.genre_id IN (SELECT g.id FROM genre g WHERE " +
            (if (like) likeAny("g.name", values, args) else equalsAny("g.name", values, args)) + ")"

    /** As [genreSongIds], the songs' rowids (filled and indexed: [SearchSql.genreRowids]). */
    private fun genreSongRowids(values: List<String>, like: Boolean, args: MutableList<Any?>): String =
        "SELECT sg.song_rowid FROM song_genre sg WHERE sg.genre_id IN (SELECT g.id FROM genre g WHERE " +
            (if (like) likeAny("g.name", values, args) else equalsAny("g.name", values, args)) + ")"

    private fun songValue(kind: Int, match: Match, value: CardValue, args: MutableList<Any?>): String? =
        anyNone(match, value, args) { values, like -> "s.rowid IN (${valueRowids(kind, values, like, args)})" }

    // Moods and album types are stored lower-cased (Kotlin's folding), so lower-cased values match exactly
    private fun valueRowids(kind: Int, values: List<String>, like: Boolean, args: MutableList<Any?>): String {
        val test = if (like) {
            "(" + values.joinToString(" OR ") { args += "%" + escape(lower(it)) + "%"; "v.value LIKE ? ESCAPE '\\'" } + ")"
        } else {
            args.addAll(values.map(::lower))
            "v.value IN (" + values.joinToString(",") { "?" } + ")"
        }
        return "SELECT v.song_rowid FROM song_value v WHERE v.kind = $kind AND $test"
    }

    /**
     * Every credited artist (or album artist), so a featured artist counts; a song without credit rows
     * (stored before its rule fields) is matched on its display [fallback] instead. `+sa.role` keeps
     * SQLite off the primary key's role prefix, which scanned every credit row for each song.
     */
    private fun credited(role: Int, fallback: String, match: Match, value: CardValue, args: MutableList<Any?>): String? =
        anyNone(match, value, args) { values, like ->
            val credits = if (like) {
                "(" + values.joinToString(" OR ") { args += "%" + escape(lower(it)) + "%"; "sa.name LIKE ? ESCAPE '\\'" } + ")"
            } else {
                args.addAll(values.map(::lower))
                "sa.name IN (" + values.joinToString(",") { "?" } + ")"
            }
            val display = if (like) likeAny("COALESCE($fallback, '')", values, args) else equalsAny("COALESCE($fallback, '')", values, args)
            "(EXISTS (SELECT 1 FROM song_artist sa WHERE sa.song_rowid = s.rowid AND +sa.role = $role AND $credits) " +
                "OR (NOT EXISTS (SELECT 1 FROM song_artist sa WHERE sa.song_rowid = s.rowid AND +sa.role = $role) AND $display))"
        }

    private fun bool(column: String, value: CardValue, args: MutableList<Any?>): String? {
        val wanted = (value as? CardValue.Bool)?.value ?: return null
        args += if (wanted) 1 else 0
        return "$column = ?"
    }

    private fun number(column: String, match: Match, value: CardValue, args: MutableList<Any?>): String? {
        if (value is CardValue.Range) {
            args += minOf(value.from, value.to)
            args += maxOf(value.from, value.to)
            return "$column BETWEEN ? AND ?"
        }
        val number = (value as? CardValue.Number)?.value ?: return null
        args += number
        return when (match) {
            Match.IS -> "$column = ?"
            Match.AFTER, Match.MORE_THAN, Match.LONGER_THAN -> "$column > ?"
            Match.BEFORE, Match.FEWER_THAN, Match.SHORTER_THAN -> "$column < ?"
            Match.AT_LEAST -> "$column >= ?"
            Match.AT_MOST -> "$column <= ?"
            else -> null.also { args.removeAt(args.lastIndex) }
        }
    }

    // At most MAX_DAYS back: the field takes any number, and enough days overflowed the product, so
    // "in the last 999999999999 days" came out as a time in the future and matched nothing
    private fun cutoff(value: CardValue, nowMs: Long): Long =
        nowMs - ((value as? CardValue.Number)?.value ?: 0).coerceIn(0, MAX_DAYS) * DAY_MS

    /** About 270 years: before any song, and far from overflowing. */
    private const val MAX_DAYS = 100_000L

    private fun startOfDay(date: LocalDate): Long = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun date(column: String, match: Match, value: CardValue, nowMs: Long, args: MutableList<Any?>): String? = when (match) {
        Match.IN_THE_LAST -> "$column >= ?".also { args += cutoff(value, nowMs) }
        Match.NOT_IN_THE_LAST -> "$column < ?".also { args += cutoff(value, nowMs) }
        Match.AFTER_DATE -> (value as? CardValue.Date)?.let { "$column >= ?".also { _ -> args += startOfDay(it.value.plusDays(1)) } }
        Match.BEFORE_DATE -> (value as? CardValue.Date)?.let { "$column < ?".also { _ -> args += startOfDay(it.value) } }
        else -> null
    }

    // Not in the last N days includes songs never played
    private fun lastPlayed(match: Match, value: CardValue, nowMs: Long, args: MutableList<Any?>): String? = when (match) {
        Match.IN_THE_LAST -> "COALESCE(f.play_date, 0) > 0 AND f.play_date >= ?".also { args += cutoff(value, nowMs) }
        Match.NOT_IN_THE_LAST -> "COALESCE(f.play_date, 0) < ?".also { args += cutoff(value, nowMs) }
        else -> null
    }
}
