package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * How a song value of [kind] ([SongValueRow]'s kinds) is spelled for display: [value] is stored
 * lower-cased for case-insensitive rules, [label] as the server sent it ("Drum Machine").
 */
@Keep
@Entity(tableName = "value_label", primaryKeys = ["kind", "value"])
data class ValueLabelRow(
    @ColumnInfo(name = "kind") var kind: Int = 0,
    @ColumnInfo(name = "value") var value: String = "",
    @ColumnInfo(name = "label") var label: String = "",
)
