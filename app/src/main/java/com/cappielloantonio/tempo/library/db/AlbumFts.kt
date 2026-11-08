package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions

/**
 * Full-text index over [AlbumRow]'s name and album artist, kept by Room's content triggers; case and
 * accents don't matter (their folded copies, LIB-1). Lookups by name alone match the name column
 * (BrowseDao.searchAlbums).
 */
@Keep
@Fts4(contentEntity = AlbumRow::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61, tokenizerArgs = ["remove_diacritics=2"])
@Entity(tableName = "album_fts")
data class AlbumFts(
    @ColumnInfo(name = "search_name") var searchName: String? = null,
    @ColumnInfo(name = "search_album_artist") var searchAlbumArtist: String? = null,
)
