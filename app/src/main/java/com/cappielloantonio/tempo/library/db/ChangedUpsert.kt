package com.cappielloantonio.tempo.library.db

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteStatement

/**
 * The sync's row writes, in two compiled statements (code health LIB-P1):
 *
 * 1. `INSERT … ON CONFLICT(id) DO UPDATE SET … WHERE <a content column differs>`: a new row is
 *    inserted, a changed one rewritten, an unchanged one left alone. Room's `@Upsert` tried an
 *    insert, caught the constraint failure and rewrote every existing row in full.
 * 2. `UPDATE … SET seen_scan` for a row the first left alone: only the scan stamp (the sweeps
 *    delete rows it doesn't reach), which no longer fires the word index's triggers, as those
 *    fire only on the indexed columns ([LibraryDatabase.TRIGGERS]).
 *
 * A resync of an unchanged library then costs one narrow write per row, not a full rewrite and a
 * word-index delete and insert.
 */
class ChangedUpsert<T>(
    private val table: String,
    /** Every column, in [bind]'s order; `id` first and `seen_scan` among them. */
    private val columns: List<String>,
    private val bind: Binder.(T) -> Unit,
    private val id: (T) -> String,
    private val scan: (T) -> Long,
) {
    private val upsertSql: String
    private val stampSql = "UPDATE `$table` SET `seen_scan` = ? WHERE `id` = ? AND `seen_scan` != ?"

    init {
        require(columns.first() == "id" && "seen_scan" in columns) { "id first, and seen_scan" }
        val content = columns.filter { it != "id" && it != "seen_scan" }
        upsertSql = "INSERT INTO `$table` (" + columns.joinToString { "`$it`" } + ") VALUES (" + columns.joinToString { "?" } + ") " +
            "ON CONFLICT(`id`) DO UPDATE SET " + (content + "seen_scan").joinToString { "`$it` = excluded.`$it`" } +
            " WHERE " + content.joinToString(" OR ") { "`$table`.`$it` IS NOT excluded.`$it`" }
    }

    /** Writes [rows]; run inside the page's transaction. */
    fun write(db: SupportSQLiteDatabase, rows: List<T>) {
        if (rows.isEmpty()) return
        val upsert = db.compileStatement(upsertSql)
        val stamp = db.compileStatement(stampSql)
        try {
            val binder = Binder(upsert)
            for (row in rows) {
                upsert.clearBindings()
                binder.at = 0
                binder.bind(row)
                check(binder.at == columns.size) { "$table: bound ${binder.at} of ${columns.size} columns" }
                // Nothing written: the row was there, unchanged; only then does it need its stamp
                if (upsert.executeUpdateDelete() > 0) continue
                val scanId = scan(row)
                stamp.bindLong(1, scanId)
                stamp.bindString(2, id(row))
                stamp.bindLong(3, scanId)
                stamp.executeUpdateDelete()
            }
        } finally {
            upsert.close()
            stamp.close()
        }
    }

    /** Binds the next column. */
    class Binder(private val statement: SupportSQLiteStatement) {
        internal var at = 0

        fun text(value: String?) {
            at++
            if (value == null) statement.bindNull(at) else statement.bindString(at, value)
        }

        fun long(value: Long) {
            at++
            statement.bindLong(at, value)
        }

        fun int(value: Int) = long(value.toLong())

        fun intOrNull(value: Int?) {
            at++
            if (value == null) statement.bindNull(at) else statement.bindLong(at, value.toLong())
        }

        fun bool(value: Boolean) = long(if (value) 1 else 0)
    }

    companion object {
        @JvmField
        val SONGS = ChangedUpsert<SongRow>(
            "song",
            listOf("id", "album_id", "title", "sort_title", "artist", "artist_id", "album", "album_artist_id", "track", "disc",
                "year", "duration", "bit_rate", "sample_rate", "bit_depth", "channels", "suffix", "content_type", "size", "path",
                "cover_art", "genre", "created_at", "library_id", "seen_scan", "search_title", "search_artist", "search_album"),
            { r ->
                text(r.id); text(r.albumId); text(r.title); text(r.sortTitle); text(r.artist); text(r.artistId); text(r.album)
                text(r.albumArtistId); int(r.track); int(r.disc); int(r.year); int(r.duration); int(r.bitRate); int(r.sampleRate)
                int(r.bitDepth); int(r.channels); text(r.suffix); text(r.contentType); long(r.size); text(r.path); text(r.coverArt)
                text(r.genre); long(r.createdAt); intOrNull(r.libraryId); long(r.seenScan)
                text(r.searchTitle); text(r.searchArtist); text(r.searchAlbum)
            },
            { it.id }, { it.seenScan },
        )

        @JvmField
        val ALBUMS = ChangedUpsert<AlbumRow>(
            "album",
            listOf("id", "name", "sort_name", "album_artist_id", "album_artist", "album_artist_sort", "min_year", "max_year", "date",
                "song_count", "duration", "release_type", "compilation", "cover_art", "imported_at", "created_at", "library_id",
                "genre", "seen_scan", "rating", "search_name", "search_album_artist"),
            { r ->
                text(r.id); text(r.name); text(r.sortName); text(r.albumArtistId); text(r.albumArtist); text(r.albumArtistSort)
                int(r.minYear); int(r.maxYear); text(r.date); int(r.songCount); int(r.duration); text(r.releaseType)
                bool(r.compilation); text(r.coverArt); long(r.importedAt); long(r.createdAt); intOrNull(r.libraryId)
                text(r.genre); long(r.seenScan); int(r.rating); text(r.searchName); text(r.searchAlbumArtist)
            },
            { it.id }, { it.seenScan },
        )

        @JvmField
        val ARTISTS = ChangedUpsert<ArtistRow>(
            "artist",
            listOf("id", "name", "sort_name", "album_count", "song_count", "cover_art", "library_id", "seen_scan", "search_name"),
            { r ->
                text(r.id); text(r.name); text(r.sortName); int(r.albumCount); int(r.songCount); text(r.coverArt)
                intOrNull(r.libraryId); long(r.seenScan); text(r.searchName)
            },
            { it.id }, { it.seenScan },
        )

        @JvmField
        val GENRES = ChangedUpsert<GenreRow>(
            "genre",
            listOf("id", "name", "song_count", "album_count", "seen_scan"),
            { r -> text(r.id); text(r.name); int(r.songCount); int(r.albumCount); long(r.seenScan) },
            { it.id }, { it.seenScan },
        )
    }
}
