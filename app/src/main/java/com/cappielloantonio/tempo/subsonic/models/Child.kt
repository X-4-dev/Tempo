package com.cappielloantonio.tempo.subsonic.models

import android.os.Parcelable
import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.PrimaryKey
import com.google.gson.annotations.SerializedName
import kotlinx.parcelize.Parcelize
import java.util.*

/**
 * Also the app database's column holder: its fields are columns of the `queue`, `download` and
 * `chronology` tables (Queue, Download and Chronology extend it).
 * A field added, removed or renamed here changes the schema: that needs a new AppDatabase version
 * and a migration (AppDatabaseBaselineTest fails otherwise; v1 review DATA-2). Mark API-only
 * fields `@Ignore`.
 */
@Keep
@Parcelize
open class Child(
    @PrimaryKey
    @ColumnInfo(name = "id")
    open val id: String,
    @ColumnInfo(name = "parent_id")
    @SerializedName("parent")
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
    @SerializedName("genre")
    var genre: String? = null,
    @ColumnInfo(name = "cover_art_id")
    @SerializedName("coverArt")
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
    @SerializedName("bitRate")
    var bitrate: Int? = null,
    @ColumnInfo("sampling_rate")
    @SerializedName("samplingRate")
    var samplingRate: Int? = null,
    @ColumnInfo("bit_depth")
    @SerializedName("bitDepth")
    var bitDepth: Int? = null,
    @ColumnInfo
    var path: String? = null,
    @ColumnInfo(name = "is_video")
    @SerializedName("isVideo")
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
    var originalHeight: Int? = null
) : Parcelable {
    /**
     * This song as a plain Child, for a Bundle. Parcelize writes only the primary-constructor
     * properties of the class it is on: a Queue, Download or Chronology row parcels its id alone, so
     * after process death a song sheet showed a song with no title or artist (v1 review DATA-3).
     * A plain Child is itself.
     */
    fun forBundle(): Child = if (javaClass == Child::class.java) this else Child(
        id, parentId, isDir, title, album, artist, track, year, genre, coverArtId, size, contentType,
        suffix, transcodedContentType, transcodedSuffix, duration, bitrate, samplingRate, bitDepth, path,
        isVideo, userRating, averageRating, playCount, discNumber, created, starred, albumId, artistId,
        type, bookmarkPosition, originalWidth, originalHeight,
    )

    companion object {
        /** Each song as a plain Child, for a Bundle ([forBundle]). */
        @JvmStatic
        fun forBundle(songs: List<Child>): ArrayList<Child> = songs.mapTo(ArrayList(songs.size)) { it.forBundle() }
    }
}
