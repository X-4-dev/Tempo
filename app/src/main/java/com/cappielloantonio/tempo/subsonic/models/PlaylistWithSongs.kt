package com.cappielloantonio.tempo.subsonic.models

import android.os.Parcelable
import androidx.annotation.Keep
import com.google.gson.annotations.SerializedName
import kotlinx.parcelize.Parcelize

@Keep
@Parcelize
class PlaylistWithSongs(
    @SerializedName("_id")
    override var id: String
) : Playlist(id), Parcelable {
    @SerializedName("entry")
    var entries: List<Child>? = null

    /**
     * The playlist's id as the server sent it. This class's own [id] is mapped to "_id" (two Gson
     * fields named "id" would clash), so for a parsed response it stays empty and the server's "id"
     * lands in [Playlist]'s field instead.
     */
    val serverId: String?
        get() = super.id
}
