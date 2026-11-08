package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cappielloantonio.tempo.library.read.FtsQuery

@Keep
@Entity(
    tableName = "song",
    // Version 7 (2026-10-29): an album's songs in track order, songs by library, album artist, name and
    // date added, for the unified search and the pages without words to narrow them
    indices = [
        Index("album_id", "disc", "track"), Index("artist_id"), Index("year"), Index("seen_scan"),
        Index("library_id"), Index("album_artist_id"), Index("sort_title", "id"), Index("created_at", "id"),
    ],
)
data class SongRow(
    @PrimaryKey @ColumnInfo(name = "id") var id: String = "",
    @ColumnInfo(name = "album_id") var albumId: String? = null,
    @ColumnInfo(name = "title") var title: String? = null,
    @ColumnInfo(name = "sort_title") var sortTitle: String? = null,
    @ColumnInfo(name = "artist") var artist: String? = null,
    @ColumnInfo(name = "artist_id") var artistId: String? = null,
    @ColumnInfo(name = "album") var album: String? = null,
    @ColumnInfo(name = "album_artist_id") var albumArtistId: String? = null,
    @ColumnInfo(name = "track") var track: Int = 0,
    @ColumnInfo(name = "disc") var disc: Int = 0,
    @ColumnInfo(name = "year") var year: Int = 0,
    /** Seconds, truncated. */
    @ColumnInfo(name = "duration") var duration: Int = 0,
    @ColumnInfo(name = "bit_rate") var bitRate: Int = 0,
    @ColumnInfo(name = "sample_rate") var sampleRate: Int = 0,
    @ColumnInfo(name = "bit_depth") var bitDepth: Int = 0,
    @ColumnInfo(name = "channels") var channels: Int = 0,
    @ColumnInfo(name = "suffix") var suffix: String? = null,
    @ColumnInfo(name = "content_type") var contentType: String? = null,
    @ColumnInfo(name = "size") var size: Long = 0,
    @ColumnInfo(name = "path") var path: String? = null,
    @ColumnInfo(name = "cover_art") var coverArt: String? = null,
    @ColumnInfo(name = "genre") var genre: String? = null,
    @ColumnInfo(name = "created_at") var createdAt: Long = 0,
    @ColumnInfo(name = "library_id") var libraryId: Int? = null,
    @ColumnInfo(name = "seen_scan") var seenScan: Long = 0,
) {
    // The word index's columns (LIB-1): the names folded by FtsQuery.fold, which the index's tokenizer
    // can't do for Greek. Derived from the names whatever writes the row (the sync's upserts, Room's
    // inserts), so never out of step with them; a value set is ignored
    @ColumnInfo(name = "search_title") var searchTitle: String? = null
        get() = FtsQuery.fold(title)
    @ColumnInfo(name = "search_artist") var searchArtist: String? = null
        get() = FtsQuery.fold(artist)
    @ColumnInfo(name = "search_album") var searchAlbum: String? = null
        get() = FtsQuery.fold(album)
}
