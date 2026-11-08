package com.cappielloantonio.tempo.subsonic.models

import android.os.Parcelable
import androidx.annotation.Keep
import com.google.gson.annotations.SerializedName
import kotlinx.parcelize.Parcelize
import java.util.*

/** A playlist as the server sends it. The pins on Home are stored as [com.cappielloantonio.tempo.model.PinnedPlaylist]. */
@Keep
@Parcelize
open class Playlist(
    open var id: String
) : Parcelable {
    var name: String? = null
    var comment: String? = null
    var owner: String? = null
    @SerializedName("public")
    var isUniversal: Boolean? = null
    var songCount: Int = 0
    var duration: Long = 0
    var created: Date? = null
    var changed: Date? = null
    @SerializedName("coverArt")
    var coverArtId: String? = null
    var allowedUsers: List<String>? = null
    /** OpenSubsonic: the user can't change its songs (a smart playlist, another user's, a synced file). */
    var readonly: Boolean? = null
    /** OpenSubsonic: when a smart playlist is next rebuilt; only smart playlists have one. */
    var validUntil: Date? = null
}