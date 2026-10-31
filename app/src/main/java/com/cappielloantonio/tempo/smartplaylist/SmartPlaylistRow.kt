package com.cappielloantonio.tempo.smartplaylist

import com.google.gson.JsonObject

/**
 * A smart playlist as Navidrome's native API lists it. [path] is set for one made from an `.nsp` file.
 * [coverVersion] changes with its cover (Navidrome's imageHash, or when it was last updated): it goes
 * after the cover's id, so a changed mosaic is fetched again rather than taken from the image cache.
 */
data class SmartPlaylistRow(
    val id: String,
    val name: String,
    val comment: String?,
    val public: Boolean,
    val ownerName: String?,
    val path: String?,
    val songCount: Int,
    val rules: JsonObject?,
    val coverVersion: String? = null,
)

