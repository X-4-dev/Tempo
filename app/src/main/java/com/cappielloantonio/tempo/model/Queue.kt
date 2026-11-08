package com.cappielloantonio.tempo.model

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cappielloantonio.tempo.subsonic.models.Child

@Keep
// id: the star fan-out (QueueDao.setStarred) updates by song id. row_id is the key, not
// (queue_id, track_order), so an insert or a move shifts track_order in one statement without
// clashing with itself (code health PB-2)
@Entity(tableName = "queue", indices = [Index("id"), Index("queue_id", "track_order")])
class Queue(override val id: String) : SongColumns(id) {
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "row_id")
    var rowId: Long = 0

    /** The queue_list row this song belongs to. */
    @ColumnInfo(name = "queue_id")
    var queueId: String = ""

    @ColumnInfo(name = "track_order")
    var trackOrder: Int = 0

    constructor(child: Child) : this(child.id) {
        copyFrom(child)
    }
}