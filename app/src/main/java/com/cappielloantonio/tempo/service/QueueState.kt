package com.cappielloantonio.tempo.service

import androidx.media3.common.Player
import com.cappielloantonio.tempo.util.MusicUtil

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
) {
    companion object {
        /** What the player shows, for the songs at [contentsVersion]; null with nothing on it, or something other than a song. */
        @JvmStatic
        fun of(player: Player, contentsVersion: Long): QueueState? {
            if (player.mediaItemCount == 0 || !MusicUtil.isMusic(player.mediaMetadata)) return null
            val shuffle = player.shuffleModeEnabled
            return QueueState(
                contentsVersion,
                player.currentMediaItem?.mediaId,
                player.currentPosition,
                shuffle,
                player.repeatMode,
                if (shuffle) ShuffleOrders.playOrder(player.currentTimeline)?.let(ShuffleOrders::encode) else null,
            )
        }
    }
}
