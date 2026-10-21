package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo

/** A song's id and its rowid, which the rule-field tables are keyed on. */
@Keep
data class SongRowid(
    @ColumnInfo(name = "song_rowid") var songRowid: Long = 0,
    @ColumnInfo(name = "id") var id: String = "",
)
