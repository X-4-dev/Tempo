package com.cappielloantonio.tempo.model

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Embedded

/** A queue as the chip row and the Manage sheet show it. */
@Keep
class QueueSummary {
    @Embedded
    lateinit var info: QueueInfo

    @ColumnInfo(name = "song_count")
    var songCount: Int = 0

    /** The current song's place in the queue, or null when it isn't set or no longer there. */
    @ColumnInfo(name = "current_track_order")
    var currentTrackOrder: Int? = null

    @ColumnInfo(name = "current_cover_art_id")
    var coverArtId: String? = null
}
