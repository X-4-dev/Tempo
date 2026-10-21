package com.cappielloantonio.tempo.service

/**
 * Where a queue was left, read from the player: the song and position, the modes, and (shuffle on)
 * the play order. [contentsVersion] is the version of the songs that were on the player, so a save
 * from songs a regeneration has since replaced is dropped.
 */
data class QueueState(
    val contentsVersion: Long,
    val currentSongId: String?,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeatMode: Int,
    val shuffleOrder: String?,
)
