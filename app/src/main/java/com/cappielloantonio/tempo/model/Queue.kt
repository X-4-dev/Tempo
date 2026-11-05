package com.cappielloantonio.tempo.model

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.util.RatingRegistry
import kotlinx.parcelize.Parcelize

@Keep
@Parcelize
// id: the star fan-out (QueueDao.setStarred) updates by song id. row_id is the key, not
// (queue_id, track_order), so an insert or a move shifts track_order in one statement without
// clashing with itself (code health PB-2)
@Entity(tableName = "queue", indices = [Index("id"), Index("queue_id", "track_order")])
class Queue(override val id: String) : Child(id) {
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "row_id")
    var rowId: Long = 0

    /** The queue_list row this song belongs to. */
    @ColumnInfo(name = "queue_id")
    var queueId: String = ""

    @ColumnInfo(name = "track_order")
    var trackOrder: Int = 0

    constructor(child: Child) : this(child.id) {
        parentId = child.parentId
        isDir = child.isDir
        title = child.title
        album = child.album
        artist = child.artist
        track = child.track
        year = child.year
        genre = child.genre
        coverArtId = child.coverArtId
        size = child.size
        contentType = child.contentType
        suffix = child.suffix
        transcodedContentType = child.transcodedContentType
        transcodedSuffix = child.transcodedSuffix
        duration = child.duration
        bitrate = child.bitrate
        samplingRate = child.samplingRate
        bitDepth = child.bitDepth
        path = child.path
        isVideo = child.isVideo
        userRating = RatingRegistry.resolve(child.id, child.userRating)
        averageRating = child.averageRating
        playCount = child.playCount
        discNumber = child.discNumber
        created = child.created
        starred = child.starred
        albumId = child.albumId
        artistId = child.artistId
        type = child.type
        bookmarkPosition = child.bookmarkPosition
        originalWidth = child.originalWidth
        originalHeight = child.originalHeight
    }
}