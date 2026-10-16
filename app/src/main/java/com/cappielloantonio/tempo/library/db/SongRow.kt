package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Keep
@Entity(tableName = "song", indices = [Index("album_id"), Index("artist_id"), Index("year"), Index("seen_scan")])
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
    @ColumnInfo(name = "rg_track_gain") var rgTrackGain: Double? = null,
    @ColumnInfo(name = "rg_track_peak") var rgTrackPeak: Double? = null,
    @ColumnInfo(name = "rg_album_gain") var rgAlbumGain: Double? = null,
    @ColumnInfo(name = "rg_album_peak") var rgAlbumPeak: Double? = null,
    @ColumnInfo(name = "genre") var genre: String? = null,
    @ColumnInfo(name = "created_at") var createdAt: Long = 0,
    @ColumnInfo(name = "library_id") var libraryId: Int? = null,
    @ColumnInfo(name = "seen_scan") var seenScan: Long = 0,
)
