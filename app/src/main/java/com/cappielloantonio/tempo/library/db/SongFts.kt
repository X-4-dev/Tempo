package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions

/**
 * Full-text index over [SongRow]'s title, artist and album, kept by Room's content triggers; case and
 * accents don't matter. The artist and album let "nightmare halsey" find the song, as the server's
 * search did (library version 8). It indexes their folded copies (`search_`, library version 11,
 * LIB-1): the tokenizer folds Latin accents only, not Greek ones.
 */
@Keep
@Fts4(contentEntity = SongRow::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61, tokenizerArgs = ["remove_diacritics=2"])
@Entity(tableName = "song_fts")
data class SongFts(
    @ColumnInfo(name = "search_title") var searchTitle: String? = null,
    @ColumnInfo(name = "search_artist") var searchArtist: String? = null,
    @ColumnInfo(name = "search_album") var searchAlbum: String? = null,
)
