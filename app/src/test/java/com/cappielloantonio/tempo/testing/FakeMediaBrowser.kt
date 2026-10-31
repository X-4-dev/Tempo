package com.cappielloantonio.tempo.testing

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Timeline
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/**
 * A connected `MediaBrowser` that keeps the player's queue in memory ([playing], by media id) and
 * logs what was sent to it in [events], in order:
 *
 * - `set <ids>` (setMediaItems / setMediaItem), `set <ids> @<index> <positionMs>`
 * - `add <ids>` (append), `insert <index> <ids>`
 * - `shuffle <bool>`, `repeat <mode>`, `play`, `stop`, `clear`
 * - whatever [onCustomCommand] adds for a custom command
 *
 * `pause()`, `prepare()`, `seekTo(..)`, `removeMediaItem(..)`, `moveMediaItem(..)` are left to
 * Mockito's `verify`, so the log stays a list of what changed the queue and its playing state.
 *
 * Reads answer from the fields below, which tests set directly: [nowPlaying], [position],
 * [shuffleOn], [repeat], [timeline], [isPlaying], [currentIndex]. [mediaItemCount] answers
 * [itemCount] when set, else the size of [playing]. [getMediaItemAt] answers [item] of the id at
 * that place, or null past the end. Verify anything else on [browser] with Mockito as usual.
 */
class FakeMediaBrowser(private val item: (String) -> MediaItem = ::plainItem) {
    val events = mutableListOf<String>()
    val playing = mutableListOf<String>()

    /** What `mediaItemCount` answers; null: the size of [playing]. */
    var itemCount: Int? = null
    var nowPlaying: MediaItem? = null
    var position = 0L
    var shuffleOn = false
    var repeat = 0
    var timeline: Timeline = Timeline.EMPTY
    var isPlaying = false
    var currentIndex = 0

    /** False once the owner releases it (set it from a `releaseFuture` stub). */
    var connected = true

    /** Custom commands sent, in order. */
    val customCommands = mutableListOf<Pair<SessionCommand, Bundle>>()

    /** Runs for each custom command before it answers success; logs nothing by default. */
    var onCustomCommand: (SessionCommand, Bundle) -> Unit = { _, _ -> }

    val browser: MediaBrowser = mock(MediaBrowser::class.java)

    /** An already connected future for [browser], as `MediaManager.connectBrowser` would give. */
    val future: ListenableFuture<MediaBrowser> = Futures.immediateFuture(browser)

    init {
        val b = browser
        `when`(b.isConnected).thenAnswer { connected }
        `when`(b.mediaItemCount).thenAnswer { itemCount ?: playing.size }
        `when`(b.currentMediaItemIndex).thenAnswer { currentIndex }
        `when`(b.currentMediaItem).thenAnswer { nowPlaying }
        `when`(b.mediaMetadata).thenAnswer { nowPlaying?.mediaMetadata ?: MediaMetadata.EMPTY }
        `when`(b.currentPosition).thenAnswer { position }
        `when`(b.shuffleModeEnabled).thenAnswer { shuffleOn }
        `when`(b.repeatMode).thenAnswer { repeat }
        `when`(b.currentTimeline).thenAnswer { timeline }
        `when`(b.isPlaying).thenAnswer { isPlaying }
        `when`(b.getMediaItemAt(anyInt())).thenAnswer { playing.getOrNull(it.getArgument(0))?.let(item) }

        doAnswer {
            val items = it.getArgument<List<MediaItem>>(0)
            replace(items)
            events.add("set " + ids(items))
            null
        }.`when`(b).setMediaItems(anyList())
        doAnswer {
            val items = it.getArgument<List<MediaItem>>(0)
            replace(items)
            events.add("set " + ids(items) + " @" + it.getArgument<Int>(1) + " " + it.getArgument<Long>(2))
            null
        }.`when`(b).setMediaItems(anyList(), anyInt(), anyLong())
        doAnswer {
            val one = it.getArgument<MediaItem>(0)
            replace(listOf(one))
            events.add("set " + one.mediaId)
            null
        }.`when`(b).setMediaItem(any(MediaItem::class.java))
        doAnswer {
            val items = it.getArgument<List<MediaItem>>(0)
            playing.addAll(items.map { item -> item.mediaId })
            events.add("add " + ids(items))
            null
        }.`when`(b).addMediaItems(anyList())
        doAnswer {
            val index = it.getArgument<Int>(0)
            val items = it.getArgument<List<MediaItem>>(1)
            playing.addAll(index.coerceIn(0, playing.size), items.map { item -> item.mediaId })
            events.add("insert $index " + ids(items))
            null
        }.`when`(b).addMediaItems(anyInt(), anyList())
        doAnswer { events.add("shuffle " + it.getArgument<Boolean>(0)); null }.`when`(b).setShuffleModeEnabled(anyBoolean())
        doAnswer { events.add("repeat " + it.getArgument<Int>(0)); null }.`when`(b).repeatMode = anyInt()
        doAnswer { events.add("play"); null }.`when`(b).play()
        doAnswer { events.add("stop"); null }.`when`(b).stop()
        doAnswer { playing.clear(); events.add("clear"); null }.`when`(b).clearMediaItems()
        `when`(b.sendCustomCommand(any(SessionCommand::class.java), any(Bundle::class.java))).thenAnswer {
            val command = it.getArgument<SessionCommand>(0)
            val args = it.getArgument<Bundle>(1)
            customCommands.add(command to args)
            onCustomCommand(command, args)
            Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private fun replace(items: List<MediaItem>) {
        playing.clear()
        playing.addAll(items.map { it.mediaId })
    }

    companion object {
        fun ids(items: List<MediaItem>) = items.joinToString(",") { it.mediaId }

        /** A media item with only its id. */
        @JvmStatic
        fun plainItem(id: String): MediaItem = MediaItem.Builder().setMediaId(id).build()
    }
}
