package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cappielloantonio.tempo.library.read.FtsQuery

/** An album artist (the only artists synced). */
@Keep
@Entity(tableName = "artist", indices = [Index("sort_name", "id"), Index("seen_scan")])
data class ArtistRow(
    @PrimaryKey @ColumnInfo(name = "id") var id: String = "",
    @ColumnInfo(name = "name") var name: String? = null,
    @ColumnInfo(name = "sort_name") var sortName: String? = null,
    @ColumnInfo(name = "album_count") var albumCount: Int = 0,
    @ColumnInfo(name = "song_count") var songCount: Int = 0,
    @ColumnInfo(name = "cover_art") var coverArt: String? = null,
    @ColumnInfo(name = "library_id") var libraryId: Int? = null,
    @ColumnInfo(name = "seen_scan") var seenScan: Long = 0,
) {
    // The word index's columns (LIB-1): the names folded by FtsQuery.fold, which the index's tokenizer
    // can't do for Greek. Derived from the names whatever writes the row (the sync's upserts, Room's
    // inserts), so never out of step with them; a value set is ignored
    @ColumnInfo(name = "search_name") var searchName: String? = null
        get() = FtsQuery.fold(name)

    /**
     * When a Quick Scan last asked the server for this artist while it had no photo (ms; 0 = never):
     * those are asked again at most once a day, not on every sync (LIB-2). Only
     * [SyncDao.markCoverChecked] writes it; the sync's upserts leave it alone.
     */
    @ColumnInfo(name = "cover_checked_at", defaultValue = "0") var coverCheckedAt: Long = 0
}
