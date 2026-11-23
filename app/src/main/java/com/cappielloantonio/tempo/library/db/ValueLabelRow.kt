package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * How a song value of [kind] ([SongValueRow]'s kinds) is spelled for display: [value] is stored
 * lower-cased for case-insensitive rules, [label] as the server sent it ("Drum Machine"). [songCount]:
 * its songs at the last recount (after a sync read AudioMuse's values), for most-common-first lists.
 */
@Keep
@Entity(tableName = "value_label", primaryKeys = ["kind", "value"])
data class ValueLabelRow(
    @ColumnInfo(name = "kind") var kind: Int = 0,
    @ColumnInfo(name = "value") var value: String = "",
    @ColumnInfo(name = "label") var label: String = "",
    @ColumnInfo(name = "song_count", defaultValue = "0") var songCount: Int = 0,
)
