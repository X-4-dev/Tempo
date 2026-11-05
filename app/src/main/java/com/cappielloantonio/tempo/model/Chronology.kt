package com.cappielloantonio.tempo.model

import androidx.annotation.Keep
import androidx.media3.common.MediaItem
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.util.RatingRegistry
import kotlinx.parcelize.Parcelize
import java.util.*

@Keep
@Parcelize
/**
 * One play of a song. A row per play (not per song, as before version 13, when a replay replaced
 * the row), so "Your top songs" can count plays; ChronologyDao.prune keeps the table small.
 */
// (server, timestamp): "Your top songs"; id: the star fan-out (ChronologyDao.setStarred)
@Entity(tableName = "chronology", indices = [Index("server", "timestamp"), Index("id")])
class Chronology(override val id: String) : Child(id) {
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "uid")
    var uid: Long = 0

    @ColumnInfo(name = "timestamp")
    var timestamp: Long = System.currentTimeMillis()

    @ColumnInfo(name = "server")
    var server: String? = null

    constructor(mediaItem: MediaItem) : this(mediaItem.mediaMetadata.extras!!.getString("id")!!) {
        parentId = mediaItem.mediaMetadata.extras!!.getString("parentId")
        isDir = mediaItem.mediaMetadata.extras!!.getBoolean("isDir")
        title = mediaItem.mediaMetadata.extras!!.getString("title")
        album = mediaItem.mediaMetadata.extras!!.getString("album")
        artist = mediaItem.mediaMetadata.extras!!.getString("artist")
        track = mediaItem.mediaMetadata.extras!!.getInt("track")
        year = mediaItem.mediaMetadata.extras!!.getInt("year")
        genre = mediaItem.mediaMetadata.extras!!.getString("genre")
        coverArtId = mediaItem.mediaMetadata.extras!!.getString("coverArtId")
        size = mediaItem.mediaMetadata.extras!!.getLong("size")
        contentType = mediaItem.mediaMetadata.extras!!.getString("contentType")
        suffix = mediaItem.mediaMetadata.extras!!.getString("suffix")
        transcodedContentType = mediaItem.mediaMetadata.extras!!.getString("transcodedContentType")
        transcodedSuffix = mediaItem.mediaMetadata.extras!!.getString("transcodedSuffix")
        duration = mediaItem.mediaMetadata.extras!!.getInt("duration")
        bitrate = mediaItem.mediaMetadata.extras!!.getInt("bitrate")
        // 0 is what an item mapped without them carries; stored as unknown, not as 0 Hz / 0 bits
        samplingRate = mediaItem.mediaMetadata.extras!!.getInt("samplingRate").takeIf { it != 0 }
        bitDepth = mediaItem.mediaMetadata.extras!!.getInt("bitDepth").takeIf { it != 0 }
        path = mediaItem.mediaMetadata.extras!!.getString("path")
        isVideo = mediaItem.mediaMetadata.extras!!.getBoolean("isVideo")
        userRating = RatingRegistry.resolve(mediaItem.mediaId, mediaItem.mediaMetadata.extras!!.getInt("userRating").takeIf { it != 0 })
        averageRating = mediaItem.mediaMetadata.extras!!.getDouble("averageRating")
        playCount = mediaItem.mediaMetadata.extras!!.getLong("playCount")
        discNumber = mediaItem.mediaMetadata.extras!!.getInt("discNumber")
        created = Date(mediaItem.mediaMetadata.extras!!.getLong("created"))
        // 0 is how the extras say unstarred; Date(0) would read as starred
        starred = mediaItem.mediaMetadata.extras!!.getLong("starred").takeIf { it != 0L }?.let { Date(it) }
        albumId = mediaItem.mediaMetadata.extras!!.getString("albumId")
        artistId = mediaItem.mediaMetadata.extras!!.getString("artistId")
        type = mediaItem.mediaMetadata.extras!!.getString("type")
        bookmarkPosition = mediaItem.mediaMetadata.extras!!.getLong("bookmarkPosition")
        originalWidth = mediaItem.mediaMetadata.extras!!.getInt("originalWidth")
        originalHeight = mediaItem.mediaMetadata.extras!!.getInt("originalHeight")
        server = Preferences.getServerId()
        timestamp = Date().time
    }
}