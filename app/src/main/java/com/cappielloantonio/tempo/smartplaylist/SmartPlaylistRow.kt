package com.cappielloantonio.tempo.smartplaylist

import com.google.gson.JsonObject

/** A smart playlist as Navidrome's native API lists it. [path] is set for one made from an `.nsp` file. */
data class SmartPlaylistRow(
    val id: String,
    val name: String,
    val comment: String?,
    val public: Boolean,
    val ownerName: String?,
    val path: String?,
    val songCount: Int,
    val rules: JsonObject?,
)

/** What a save changes: only the fields set are sent, as the server updates only those it is sent. */
data class PlaylistChanges @JvmOverloads constructor(
    val name: String? = null,
    val public: Boolean? = null,
    val rules: JsonObject? = null,
) {
    fun isEmpty(): Boolean = name == null && public == null && rules == null
}
