package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions

/**
 * Full-text index over [SongRow]'s title, artist and album, kept by Room's content triggers; case and
 * accents don't matter. The artist and album let "nightmare halsey" find the song, as the server's
 * search did (library version 8).
 */
@Keep
@Fts4(contentEntity = SongRow::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61, tokenizerArgs = ["remove_diacritics=2"])
@Entity(tableName = "song_fts")
data class SongFts(
    @ColumnInfo(name = "title") var title: String? = null,
    @ColumnInfo(name = "artist") var artist: String? = null,
    @ColumnInfo(name = "album") var album: String? = null,
)
