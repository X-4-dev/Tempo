package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

/**
 * A song's mood ([KIND_MOOD]), album type ([KIND_ALBUM_TYPE]), vocals ([KIND_VOCALS]: AudioMuse's
 * female, male or instrumental) or instrument ([KIND_INSTRUMENT]), lower-cased for case-insensitive
 * rules; [ValueLabelRow] keeps the display spelling.
 */
@Keep
@Entity(tableName = "song_value", primaryKeys = ["kind", "value", "song_rowid"], indices = [Index("song_rowid")])
data class SongValueRow(
    @ColumnInfo(name = "kind") var kind: Int = 0,
    @ColumnInfo(name = "value") var value: String = "",
    @ColumnInfo(name = "song_rowid") var songRowid: Long = 0,
) {
    companion object {
        const val KIND_MOOD = 0
        const val KIND_ALBUM_TYPE = 1
        const val KIND_VOCALS = 2
        const val KIND_INSTRUMENT = 3
    }
}
