package com.cappielloantonio.tempo.model

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.cappielloantonio.tempo.subsonic.models.Child

@Keep
@Entity(tableName = "download")
class Download(@PrimaryKey override val id: String) : SongColumns(id) {
    @ColumnInfo(name = "playlist_id")
    var playlistId: String? = null

    @ColumnInfo(name = "playlist_name")
    var playlistName: String? = null

    @ColumnInfo(name = "download_state", defaultValue = "1")
    var downloadState: Int = 0

    @ColumnInfo(name = "download_uri", defaultValue = "")
    var downloadUri: String? = null

    constructor(child: Child) : this(child.id) {
        copyFrom(child)
    }
}

@Keep
data class DownloadStack(
    var id: String,
    var view: String?
)