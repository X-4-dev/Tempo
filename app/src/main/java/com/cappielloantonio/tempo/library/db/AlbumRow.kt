package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cappielloantonio.tempo.library.read.FtsQuery

/** An album; the indexes end in `id` so offset paging has a total order. */
@Keep
@Entity(
    tableName = "album",
    indices = [
        Index("sort_name", "id"),
        Index("album_artist_sort", "sort_name", "id"),
        Index("max_year", "sort_name", "id"),
        Index("album_artist_id"),
        Index("imported_at"),
        Index("created_at", "id"),
        Index("max_year", "created_at", "id"),
        Index("library_id"),
        Index("seen_scan"),
    ]
)
data class AlbumRow(
    @PrimaryKey @ColumnInfo(name = "id") var id: String = "",
    @ColumnInfo(name = "name") var name: String? = null,
    @ColumnInfo(name = "sort_name") var sortName: String? = null,
    @ColumnInfo(name = "album_artist_id") var albumArtistId: String? = null,
    @ColumnInfo(name = "album_artist") var albumArtist: String? = null,
    @ColumnInfo(name = "album_artist_sort") var albumArtistSort: String? = null,
    @ColumnInfo(name = "min_year") var minYear: Int = 0,
    @ColumnInfo(name = "max_year") var maxYear: Int = 0,
    @ColumnInfo(name = "date") var date: String? = null,
    @ColumnInfo(name = "song_count") var songCount: Int = 0,
    @ColumnInfo(name = "duration") var duration: Int = 0,
    @ColumnInfo(name = "release_type") var releaseType: String? = null,
    @ColumnInfo(name = "compilation") var compilation: Boolean = false,
    @ColumnInfo(name = "cover_art") var coverArt: String? = null,
    @ColumnInfo(name = "imported_at") var importedAt: Long = 0,
    @ColumnInfo(name = "created_at") var createdAt: Long = 0,
    @ColumnInfo(name = "library_id") var libraryId: Int? = null,
    @ColumnInfo(name = "genre") var genre: String? = null,
    @ColumnInfo(name = "seen_scan") var seenScan: Long = 0,
    /** The user's rating, 0 = unrated. */
    @ColumnInfo(name = "rating") var rating: Int = 0,
) {
    // The word index's columns (LIB-1): the names folded by FtsQuery.fold, which the index's tokenizer
    // can't do for Greek. Derived from the names whatever writes the row (the sync's upserts, Room's
    // inserts), so never out of step with them; a value set is ignored
    @ColumnInfo(name = "search_name") var searchName: String? = null
        get() = FtsQuery.fold(name)
    @ColumnInfo(name = "search_album_artist") var searchAlbumArtist: String? = null
        get() = FtsQuery.fold(albumArtist)
}
