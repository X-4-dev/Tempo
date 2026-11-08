package com.cappielloantonio.tempo.service

import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.cappielloantonio.tempo.util.MusicUtil
import java.lang.ref.WeakReference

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
                if (shuffle) shuffleOrderOf(player.currentTimeline) else null,
            )
        }

        // Several events per transition read the same timeline: its order is encoded once per
        // timeline, not each time (code health PB-12). The player's thread only. Held weakly, so
        // the last timeline and its items don't outlive the player (v1 review PB-13)
        private var lastTimeline = WeakReference<Timeline>(null)
        private var lastOrder: String? = null

        private fun shuffleOrderOf(timeline: Timeline): String? {
            if (timeline !== lastTimeline.get()) {
                lastOrder = ShuffleOrders.playOrder(timeline)?.let(ShuffleOrders::encode)
                lastTimeline = WeakReference(timeline)
            }
            return lastOrder
        }
    }
}
