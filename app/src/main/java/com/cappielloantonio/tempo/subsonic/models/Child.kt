package com.cappielloantonio.tempo.subsonic.models

import android.os.Parcelable
import androidx.annotation.Keep
import com.google.gson.annotations.SerializedName
import kotlinx.parcelize.Parcelize
import java.util.*

/**
 * A song (or folder) as the server sends it. The app database keeps songs as
 * [com.cappielloantonio.tempo.model.SongColumns] (v1 review DATA-2). Final: Parcelize writes only the
 * primary-constructor properties of the class it is on, so a subclass parcelled its id alone and a
 * song sheet restored after process death showed no title or artist (v1 review DATA-3).
 */
@Keep
@Parcelize
class Child(
    val id: String,
    @SerializedName("parent")
    var parentId: String? = null,
    var isDir: Boolean = false,
    var title: String? = null,
    var album: String? = null,
    var artist: String? = null,
    var track: Int? = null,
    var year: Int? = null,
    @SerializedName("genre")
    var genre: String? = null,
    @SerializedName("coverArt")
    var coverArtId: String? = null,
    var size: Long? = null,
    var contentType: String? = null,
    var suffix: String? = null,
    var transcodedContentType: String? = null,
    var transcodedSuffix: String? = null,
    var duration: Int? = null,
    @SerializedName("bitRate")
    var bitrate: Int? = null,
    @SerializedName("samplingRate")
    var samplingRate: Int? = null,
    @SerializedName("bitDepth")
    var bitDepth: Int? = null,
    var path: String? = null,
    @SerializedName("isVideo")
    var isVideo: Boolean = false,
    var userRating: Int? = null,
    var averageRating: Double? = null,
    var playCount: Long? = null,
    var discNumber: Int? = null,
    var created: Date? = null,
    var starred: Date? = null,
    var albumId: String? = null,
    var artistId: String? = null,
    var type: String? = null,
    var bookmarkPosition: Long? = null,
    var originalWidth: Int? = null,
    var originalHeight: Int? = null
) : Parcelable
