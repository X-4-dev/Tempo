package com.cappielloantonio.tempo.subsonic.models

import android.os.Parcelable
import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.PrimaryKey
import com.google.gson.annotations.SerializedName
import kotlinx.parcelize.Parcelize
import java.util.*

/**
 * Also an app database entity: its fields are columns of the `playlist` table.
 * A field added, removed or renamed here changes the schema: that needs a new AppDatabase version
 * and a migration (AppDatabaseBaselineTest fails otherwise; v1 review DATA-2). Mark API-only
 * fields `@Ignore`.
 */
@Keep
@Parcelize
@Entity(tableName = "playlist")
open class Playlist(
    @PrimaryKey
    @ColumnInfo(name = "id")
    open var id: String
) : Parcelable {
    @ColumnInfo(name = "name")
    var name: String? = null
    @Ignore
    var comment: String? = null
    @Ignore
    var owner: String? = null
    @Ignore
    @SerializedName("public")
    var isUniversal: Boolean? = null
    @Ignore
    var songCount: Int = 0
    @ColumnInfo(name = "duration")
    var duration: Long = 0
    @Ignore
    var created: Date? = null
    @Ignore
    var changed: Date? = null
    @SerializedName("coverArt")
    @ColumnInfo(name = "coverArt")
    var coverArtId: String? = null
    @Ignore
    var allowedUsers: List<String>? = null
    /** OpenSubsonic: the user can't change its songs (a smart playlist, another user's, a synced file). */
    @Ignore
    var readonly: Boolean? = null
    /** OpenSubsonic: when a smart playlist is next rebuilt; only smart playlists have one. */
    @Ignore
    var validUntil: Date? = null
}