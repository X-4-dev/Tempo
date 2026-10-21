package com.cappielloantonio.tempo.model

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** One play queue: what it was started from, and where it was left. Its songs are the `queue` rows with its id. */
@Keep
@Entity(tableName = "queue_list")
class QueueInfo(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
) {
    @ColumnInfo(name = "name")
    var name: String = ""

    /** Set when the user renames it, so a reuse for the same source keeps the name. */
    @ColumnInfo(name = "renamed")
    var renamed: Boolean = false

    /** A [QueueSource.Type] name. */
    @ColumnInfo(name = "source_type")
    var sourceType: String = ""

    /** Null never matches another source. */
    @ColumnInfo(name = "source_id")
    var sourceId: String? = null

    @ColumnInfo(name = "pinned")
    var pinned: Boolean = false

    @ColumnInfo(name = "created")
    var created: Long = 0

    @ColumnInfo(name = "last_used")
    var lastUsed: Long = 0

    @ColumnInfo(name = "current_song_id")
    var currentSongId: String? = null

    @ColumnInfo(name = "position_ms")
    var positionMs: Long = 0

    @ColumnInfo(name = "shuffle")
    var shuffle: Boolean = false

    @ColumnInfo(name = "repeat_mode")
    var repeatMode: Int = 0

    /** Comma-separated timeline indices in play order, or null. */
    @ColumnInfo(name = "shuffle_order")
    var shuffleOrder: String? = null

    /** Raised whenever the songs are replaced: a state save carrying an older version is dropped. */
    @ColumnInfo(name = "contents_version")
    var contentsVersion: Long = 0
}
