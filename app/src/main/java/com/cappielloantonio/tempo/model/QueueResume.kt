package com.cappielloantonio.tempo.model

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * When a queue's song was last played, and how far into it (code health DB-1). The fallback resume
 * point for a queue whose `queue_list.current_song_id` is unset. A table of its own, so that a track
 * change no longer rewrites a `queue` row and re-runs every observer of the queue's songs.
 * Rows of songs no longer in the queue are ignored, and go with the queue's next full rewrite.
 */
@Keep
@Entity(tableName = "queue_resume", primaryKeys = ["queue_id", "song_id"])
class QueueResume(
    @ColumnInfo(name = "queue_id")
    val queueId: String,
    @ColumnInfo(name = "song_id")
    val songId: String,
    @ColumnInfo(name = "last_play")
    val lastPlay: Long,
    @ColumnInfo(name = "position_ms")
    val positionMs: Long,
)
