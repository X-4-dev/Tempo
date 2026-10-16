package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions

/** Full-text index over [SongRow]'s title, kept by Room's content triggers; case and accents don't matter. */
@Keep
@Fts4(contentEntity = SongRow::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61, tokenizerArgs = ["remove_diacritics=2"])
@Entity(tableName = "song_fts")
data class SongFts(
    @ColumnInfo(name = "title") var title: String? = null,
)
