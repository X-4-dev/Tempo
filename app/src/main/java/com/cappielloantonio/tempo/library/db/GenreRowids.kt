package com.cappielloantonio.tempo.library.db

import androidx.sqlite.db.SupportSQLiteDatabase
import com.cappielloantonio.tempo.search.SearchSql

/**
 * Fills `song_genre.song_rowid` for rows written before the column existed (version 10), a chunk
 * at a time, then indexes it (code health PERF-1). The search reads a genre's songs as rowids from
 * that index once it exists ([SearchSql.genreRowids]), and the old way until then.
 *
 * Not in the migration: the test library's 7.1 M genre rows took about 10 minutes to fill and
 * index in one go on the emulator (2026-11-03), and a migration runs as the library opens. Chunks of
 * [CHUNK] rowids took about 1.5 s each there, warm. The sync writes the rowid with every genre row
 * it stores (RowWriter), and a new library makes the index while it is empty, so this runs once per
 * library, after the update or a migration that drops the index ([LibraryDatabase.dropOpenIndexes]).
 * A stopped fill starts again from the first chunk next time; filled rows are skipped.
 */
object GenreRowids {
    /** Rowids per step: a short write transaction, so a sync's writes interleave. */
    const val CHUNK = 50_000L

    @JvmStatic
    fun indexed(db: SupportSQLiteDatabase): Boolean =
        db.query("SELECT 1 FROM sqlite_master WHERE type = 'index' AND name = ?", arrayOf(SearchSql.GENRE_ROWID_INDEX)).use { it.moveToFirst() }

    /** The index, made over every genre row: on an empty table (a new library) at once. */
    @JvmStatic
    fun index(db: SupportSQLiteDatabase) =
        db.execSQL("CREATE INDEX IF NOT EXISTS `${SearchSql.GENRE_ROWID_INDEX}` ON `song_genre` (`genre_id`, `song_rowid`)")

    /** Where the first step starts: before the first genre row (the 8 to 9 migration wrote them past 7 M). */
    @JvmStatic
    fun start(db: SupportSQLiteDatabase): Long = db.query("SELECT IFNULL(MIN(rowid), 1) - 1 FROM song_genre").use { it.moveToFirst(); it.getLong(0) }

    /**
     * Fills the rows after rowid [after] (up to [CHUNK] of them) that have no song rowid yet; answers
     * where the next step starts, or null when the last row is done and the index is made.
     */
    @JvmStatic
    fun step(db: SupportSQLiteDatabase, after: Long): Long? {
        val last = db.query("SELECT IFNULL(MAX(rowid), 0) FROM song_genre").use { it.moveToFirst(); it.getLong(0) }
        if (after >= last) {
            index(db)
            return null
        }
        val to = after + CHUNK
        // A row whose song is missing keeps 0 (the foreign key deletes such rows, so there are none)
        db.execSQL(
            "UPDATE song_genre SET song_rowid = IFNULL((SELECT s.rowid FROM song s WHERE s.id = song_genre.song_id), 0) " +
                "WHERE rowid > ? AND rowid <= ? AND song_rowid = 0",
            arrayOf<Any?>(after, to),
        )
        return to
    }
}
