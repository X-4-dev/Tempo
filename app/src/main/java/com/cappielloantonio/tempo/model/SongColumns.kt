package com.cappielloantonio.tempo.model

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.PrimaryKey
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.util.RatingRegistry
import java.util.Date

/**
 * A song's columns in the app database: the `queue`, `download` and `chronology` tables (Queue,
 * Download and Chronology extend it). Owned by the database, not by the server's response model
 * [Child], so a field the API gains can't change a table (v1 review DATA-2). A field added, removed
 * or renamed here changes the schema: that needs a new AppDatabase version and a migration
 * (AppDatabaseBaselineTest fails otherwise).
 *
 * The fields and their order are those Child had when it was the column holder, so the tables are
 * the same. A row is not a Child: [toChild] gives the song for the rest of the app.
 */
@Keep
open class SongColumns(
    @PrimaryKey
    @ColumnInfo(name = "id")
    open val id: String,
    @ColumnInfo(name = "parent_id")
    var parentId: String? = null,
    @ColumnInfo(name = "is_dir")
    var isDir: Boolean = false,
    @ColumnInfo
    var title: String? = null,
    @ColumnInfo
    var album: String? = null,
    @ColumnInfo
    var artist: String? = null,
    @ColumnInfo
    var track: Int? = null,
    @ColumnInfo
    var year: Int? = null,
    @ColumnInfo
    var genre: String? = null,
    @ColumnInfo(name = "cover_art_id")
    var coverArtId: String? = null,
    @ColumnInfo
    var size: Long? = null,
    @ColumnInfo(name = "content_type")
    var contentType: String? = null,
    @ColumnInfo
    var suffix: String? = null,
    @ColumnInfo("transcoding_content_type")
    var transcodedContentType: String? = null,
    @ColumnInfo(name = "transcoded_suffix")
    var transcodedSuffix: String? = null,
    @ColumnInfo
    var duration: Int? = null,
    @ColumnInfo("bitrate")
    var bitrate: Int? = null,
    @ColumnInfo("sampling_rate")
    var samplingRate: Int? = null,
    @ColumnInfo("bit_depth")
    var bitDepth: Int? = null,
    @ColumnInfo
    var path: String? = null,
    @ColumnInfo(name = "is_video")
    var isVideo: Boolean = false,
    @ColumnInfo(name = "user_rating")
    var userRating: Int? = null,
    @ColumnInfo(name = "average_rating")
    var averageRating: Double? = null,
    @ColumnInfo(name = "play_count")
    var playCount: Long? = null,
    @ColumnInfo(name = "disc_number")
    var discNumber: Int? = null,
    @ColumnInfo
    var created: Date? = null,
    @ColumnInfo
    var starred: Date? = null,
    @ColumnInfo(name = "album_id")
    var albumId: String? = null,
    @ColumnInfo(name = "artist_id")
    var artistId: String? = null,
    @ColumnInfo
    var type: String? = null,
    @ColumnInfo(name = "bookmark_position")
    var bookmarkPosition: Long? = null,
    @ColumnInfo(name = "original_width")
    var originalWidth: Int? = null,
    @ColumnInfo(name = "original_height")
    var originalHeight: Int? = null,
) {
    /** Takes [song]'s fields (its id is the row's own); the rating as the registry has it now. */
    protected fun copyFrom(song: Child) {
        parentId = song.parentId
        isDir = song.isDir
        title = song.title
        album = song.album
        artist = song.artist
        track = song.track
        year = song.year
        genre = song.genre
        coverArtId = song.coverArtId
        size = song.size
        contentType = song.contentType
        suffix = song.suffix
        transcodedContentType = song.transcodedContentType
        transcodedSuffix = song.transcodedSuffix
        duration = song.duration
        bitrate = song.bitrate
        samplingRate = song.samplingRate
        bitDepth = song.bitDepth
        path = song.path
        isVideo = song.isVideo
        userRating = RatingRegistry.resolve(song.id, song.userRating)
        averageRating = song.averageRating
        playCount = song.playCount
        discNumber = song.discNumber
        created = song.created
        starred = song.starred
        albumId = song.albumId
        artistId = song.artistId
        type = song.type
        bookmarkPosition = song.bookmarkPosition
        originalWidth = song.originalWidth
        originalHeight = song.originalHeight
    }

    /** This row's song, as the rest of the app takes it. */
    fun toChild(): Child = Child(
        id, parentId, isDir, title, album, artist, track, year, genre, coverArtId, size, contentType,
        suffix, transcodedContentType, transcodedSuffix, duration, bitrate, samplingRate, bitDepth, path,
        isVideo, userRating, averageRating, playCount, discNumber, created, starred, albumId, artistId,
        type, bookmarkPosition, originalWidth, originalHeight,
    )

    companion object {
        /** Each row's song ([toChild]). */
        @JvmStatic
        fun toChildren(rows: List<SongColumns>): MutableList<Child> = rows.mapTo(ArrayList(rows.size)) { it.toChild() }
    }
}
