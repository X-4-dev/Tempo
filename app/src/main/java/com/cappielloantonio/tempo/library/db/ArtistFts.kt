package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions

/** Full-text index over [ArtistRow]'s name (its folded copy, LIB-1), kept by Room's content triggers; case and accents don't matter. */
@Keep
@Fts4(contentEntity = ArtistRow::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61, tokenizerArgs = ["remove_diacritics=2"])
@Entity(tableName = "artist_fts")
data class ArtistFts(
    @ColumnInfo(name = "search_name") var searchName: String? = null,
)
