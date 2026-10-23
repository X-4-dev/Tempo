package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo

/** A song's id with one of its values: a mood, or a genre id. */
@Keep
data class SongTag(
    @ColumnInfo(name = "id") var id: String = "",
    @ColumnInfo(name = "value") var value: String = "",
)
