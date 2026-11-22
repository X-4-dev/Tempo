package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Keep
@Entity(
    tableName = "song_genre",
    primaryKeys = ["song_id", "genre_id"],
    foreignKeys = [
        ForeignKey(entity = SongRow::class, parentColumns = ["id"], childColumns = ["song_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = GenreRow::class, parentColumns = ["id"], childColumns = ["genre_id"], onDelete = ForeignKey.CASCADE),
    ],
    // (genre_id, song_rowid) is indexed too, by GenreRowids once every row holds its rowid: declared
    // here, a migration would have to build it over millions of rows as the library opens
    indices = [Index("genre_id", "song_id")]
)
data class SongGenreRow(
    @ColumnInfo(name = "song_id") var songId: String = "",
    @ColumnInfo(name = "genre_id") var genreId: String = "",
    /**
     * The song's rowid (code health PERF-1): a genre's songs come as rowids straight from the
     * (genre_id, song_rowid) index, so the search tests a genre against its word matches without
     * reading a song row or id-index entry per match ("love" in Orchestral read 21 k scattered
     * id-index entries for 218 songs: 7.9 s cold). Songs keep their rowids (LIB-P3; never VACUUMed).
     */
    @ColumnInfo(name = "song_rowid", defaultValue = "0") var songRowid: Long = 0,
    /** The genre's place in the song's AudioMuse genres, best first (spec 2026-11-22 §5.1); 0 for a file genre. */
    @ColumnInfo(name = "rank", defaultValue = "0") var rank: Int = 0,
)
