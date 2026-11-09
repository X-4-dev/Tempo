package com.cappielloantonio.tempo.service

import com.cappielloantonio.tempo.util.AppExecutors
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import com.cappielloantonio.tempo.util.DownloadUtil
import com.cappielloantonio.tempo.util.NetworkMonitor
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.util.SongUri
import com.cappielloantonio.tempo.util.StreamingCacheKeyFactory
import com.cappielloantonio.tempo.util.StreamingCacheKeyUsers
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pre-caches the next tracks of the queue into the streaming cache (Tempus #866), so skips start
 * at once and playback survives short signal drops. The player reads the same cache with the same
 * keys (StreamingCacheKeyFactory), so what is written here is used without anything else knowing.
 *
 * Only when turned on in Settings (off by default), only on unmetered networks unless the user
 * allows otherwise, and never for downloaded songs. Cached audio lands in the
 * size-limited streaming cache, not in downloads.
 */
@UnstableApi
object QueuePreloader {
    private const val TAG = "QueuePreloader"

    // Replaced by tests, which run or hold the work themselves
    @VisibleForTesting
    internal var executor: Executor = AppExecutors.lowPriority()
    private val generation = AtomicInteger(0)

    @Volatile
    private var activeWriter: CacheWriter? = null

    /** What the queued or running task is caching; empty when idle. */
    @Volatile
    @VisibleForTesting
    internal var runningUris: List<Uri> = emptyList()

    /**
     * Brings the pre-cache in line with the queue, the settings and the network. Cheap to call
     * often: a task already working on the same tracks is left alone. Call on the player's thread.
     */
    fun preload(context: Context, player: Player) {
        val count = Preferences.getPrecacheTracksCount()
        // With the streaming cache off the player bypasses it, so caching would be wasted
        if (count <= 0 || !DownloadUtil.isStreamingCacheOn()) {
            cancel()
            return
        }

        val appContext = context.applicationContext

        if (Preferences.isPrecacheWifiOnly() && isMetered(appContext)) {
            cancel()
            return
        }

        // Not before the io lane has read the downloads at start-up: building the tracker here would
        // wait on this thread for the caches it opens (v1 review PB-8). The service calls again
        // when it is built (DownloadChanges)
        val tracker = DownloadUtil.trackerIfBuilt() ?: return

        val uris = collectUpcomingStreamUris(appContext, player, count, tracker)

        // Not while the player is still fetching the song it is on: the pre-cache would take its
        // bandwidth, and a tap or skip would wait for it (code health PB-12). A task for other
        // tracks (the queue changed) stops now; one for these tracks (a seek) carries on. The
        // service calls again once the player is ready and done loading.
        if (player.playbackState != Player.STATE_READY || player.isLoading) {
            if (uris != runningUris) cancel()
            return
        }

        val myGeneration: Int
        synchronized(this) {
            // Restarting would throw away progress on a transcode of unknown length (it can't be
            // resumed), and this is called on every timeline, track and network change
            if (uris == runningUris) return

            myGeneration = generation.incrementAndGet()
            runningUris = uris
            activeWriter?.cancel()
        }

        if (uris.isEmpty()) return

        executor.execute {
            for (uri in uris) {
                if (generation.get() != myGeneration) return@execute
                if (isFullyCached(appContext, uri)) continue
                cacheTrack(appContext, uri, myGeneration)
            }
            // Idle again, so the next call retries tracks that failed (cached ones are skipped)
            synchronized(this) {
                if (generation.get() == myGeneration) runningUris = emptyList()
            }
        }
    }

    fun cancel() {
        synchronized(this) {
            generation.incrementAndGet()
            runningUris = emptyList()
            activeWriter?.cancel()
        }
    }

    @VisibleForTesting
    internal fun collectUpcomingStreamUris(
        context: Context,
        player: Player,
        count: Int,
        tracker: DownloaderManager = DownloadUtil.getDownloadTracker(context)
    ): List<Uri> {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return emptyList()

        val currentIndex = player.currentMediaItemIndex
        if (currentIndex == C.INDEX_UNSET) return emptyList()

        val uris = ArrayList<Uri>(count)
        var index = currentIndex

        // In play order: follows shuffle, and wraps around with repeat all. Repeat one counts as off:
        // it would only name the current song again, and Next still goes on to the following ones
        val repeatMode = if (player.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else player.repeatMode
        while (uris.size < count) {
            index = timeline.getNextWindowIndex(index, repeatMode, player.shuffleModeEnabled)
            if (index == C.INDEX_UNSET || index == currentIndex) break

            val mediaItem = player.getMediaItemAt(index)

            if (tracker.isDownloaded(mediaItem.mediaId)) continue

            val raw = mediaItem.localConfiguration?.uri
                ?: mediaItem.requestMetadata.mediaUri
                ?: continue
            // The address the player will open (PB-4): the same key in the streaming cache
            val uri = SongUri.resolve(context, raw)
            if (uri.scheme != "http" && uri.scheme != "https") continue

            uris.add(uri)
        }

        return uris
    }

    private fun cacheTrack(context: Context, uri: Uri, myGeneration: Int) {
        val dataSpec = DataSpec.Builder().setUri(uri).build()
        val dataSource = DownloadUtil.getStreamingCacheWriterFactory(context).createDataSource()
        val cacheKey = dataSource.cacheKeyFactory.buildCacheKey(dataSpec)

        // Shared with the player, which may be reading or writing the same song: only the last
        // one to let go of a partial may delete it
        val soleUser = StreamingCacheKeyUsers.acquire(cacheKey)
        try {
            // A partial of unknown length left by an earlier run can't be resumed: start clean,
            // unless the player is using it right now
            if (soleUser) removePartialResource(context, cacheKey)

            val writer = CacheWriter(dataSource, dataSpec, null, null)

            // Checked under the lock cancel() takes, so a cancel() in between can't miss this writer
            synchronized(this) {
                if (generation.get() != myGeneration) return
                activeWriter = writer
            }

            try {
                writer.cache()
                Log.d(TAG, "Pre-cached $cacheKey")
            } catch (exception: Exception) {
                Log.d(TAG, "Pre-cache stopped for $cacheKey: $exception")
            } finally {
                synchronized(this) {
                    if (activeWriter === writer) activeWriter = null
                }
            }
        } finally {
            // The last user cleans up, whoever left the partial (e.g. the player, which let go
            // first); a fully cached song has a known length and is kept. Offline: keep what got
            // cached, a valid prefix an offline skip can play. Online: drop it as the player
            // would, so playback never resumes into a different transcode.
            if (StreamingCacheKeyUsers.release(cacheKey) && hasActiveNetwork(context)) {
                removePartialResource(context, cacheKey)
            }
        }
    }

    private fun isFullyCached(context: Context, uri: Uri): Boolean {
        return try {
            val cache = DownloadUtil.getStreamingCache(context)
            val cacheKey = StreamingCacheKeyFactory().buildCacheKey(DataSpec.Builder().setUri(uri).build())
            val contentLength = ContentMetadata.getContentLength(cache.getContentMetadata(cacheKey))
            contentLength != C.LENGTH_UNSET.toLong() && cache.isCached(cacheKey, 0, contentLength)
        } catch (exception: Exception) {
            false
        }
    }

    /** As StreamingCacheDataSource.close(): a resource whose length never became known is dropped. */
    private fun removePartialResource(context: Context, cacheKey: String) {
        try {
            val cache = DownloadUtil.getStreamingCache(context)
            val contentLength = ContentMetadata.getContentLength(cache.getContentMetadata(cacheKey))
            if (contentLength == C.LENGTH_UNSET.toLong()) {
                cache.removeResource(cacheKey)
            }
        } catch (exception: Exception) {
            Log.w(TAG, "Failed to clean up partial cache entry $cacheKey: $exception")
        }
    }

    private fun isMetered(context: Context): Boolean = !NetworkMonitor.state(context).unmetered

    private fun hasActiveNetwork(context: Context): Boolean = NetworkMonitor.state(context).online
}
