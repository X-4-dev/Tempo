package com.cappielloantonio.tempo.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkInfo
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.AppRule
import com.cappielloantonio.tempo.testing.TestTimeline
import com.cappielloantonio.tempo.util.DownloadUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.`when`
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkInfo
import java.util.concurrent.Executor

/**
 * What the pre-cache picks: the next tracks in play order (shuffle, repeat all wrapping round,
 * repeat one counted as off), streamed ones only, and nothing at all when it is off, when the
 * streaming cache is off, or on a metered network while "Wi-Fi only" is on. The caching itself
 * (Media3's CacheWriter) isn't run here: the preloader's work is held, not done.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(markerClass = [UnstableApi::class])
class QueuePreloaderTest {
    @get:Rule
    val app = AppRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val player: Player = mock(Player::class.java)
    private val held = ArrayDeque<Runnable>()
    private lateinit var originalExecutor: Executor
    private lateinit var downloads: MockedStatic<DownloadUtil>
    private val downloaded = mutableSetOf<String>()
    private var trackerBuilt = true

    // The player's queue: song ids, the one playing, the modes
    private var queue = listOf<String>()
    private var current = 0
    private var shuffle = false
    private var repeat = Player.REPEAT_MODE_OFF
    private var state = Player.STATE_READY
    private var loading = false
    private var timeline: Timeline = Timeline.EMPTY

    @Before
    fun setUp() {
        originalExecutor = QueuePreloader.executor
        QueuePreloader.executor = Executor { held.addLast(it) }
        QueuePreloader.cancel()

        downloads = mockStatic(DownloadUtil::class.java)
        val tracker = mock(DownloaderManager::class.java)
        `when`(tracker.isDownloaded(anyString())).thenAnswer { it.getArgument<String>(0) in downloaded }
        downloads.`when`<DownloaderManager> { DownloadUtil.getDownloadTracker(any()) }.thenReturn(tracker)
        downloads.`when`<DownloaderManager?> { DownloadUtil.trackerIfBuilt() }.thenAnswer { if (trackerBuilt) tracker else null }
        // Read live here, so a test can turn the streaming cache off
        downloads.`when`<Boolean> { DownloadUtil.isStreamingCacheOn() }.thenAnswer { com.cappielloantonio.tempo.util.Preferences.getStreamingCacheSize() > 0 }

        `when`(player.currentTimeline).thenAnswer { timeline }
        `when`(player.playbackState).thenAnswer { state }
        `when`(player.isLoading).thenAnswer { loading }
        `when`(player.currentMediaItemIndex).thenAnswer { if (queue.isEmpty()) C.INDEX_UNSET else current }
        `when`(player.shuffleModeEnabled).thenAnswer { shuffle }
        `when`(player.repeatMode).thenAnswer { repeat }
        `when`(player.getMediaItemAt(anyInt())).thenAnswer { song(queue[it.getArgument(0)]) }

        // On by default for these tests: two tracks, on Wi-Fi
        app.prefs.edit().putString("precache_tracks_count", "2").apply()
        unmetered()
    }

    @After
    fun tearDown() {
        QueuePreloader.cancel()
        QueuePreloader.executor = originalExecutor
        downloads.close()
    }

    private fun song(id: String): MediaItem = MediaItem.Builder().setMediaId(id).setUri(uri(id)).build()

    private fun uri(id: String) = Uri.parse(if (id.startsWith("file:")) id else "https://music.example/rest/stream?id=$id")

    private fun queue(vararg ids: String, playing: Int = 0, shuffled: IntArray? = null) {
        queue = ids.toList()
        current = playing
        timeline = TestTimeline(ids.size, shuffled)
    }

    private fun upcoming(count: Int = 2) =
        QueuePreloader.collectUpcomingStreamUris(context, player, count, DownloadUtil.getDownloadTracker(context)).map { it.getQueryParameter("id") ?: it.toString() }

    private fun network(type: Int) {
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(
            ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, type, 0, true, NetworkInfo.State.CONNECTED)
        )
    }

    private fun unmetered() = network(ConnectivityManager.TYPE_WIFI)

    private fun metered() = network(ConnectivityManager.TYPE_MOBILE)

    @Test
    fun theNextTracksInQueueOrderAreTheOnesCached() {
        queue("a", "b", "c", "d")
        assertEquals(listOf("b", "c"), upcoming())
        assertEquals(listOf("b", "c", "d"), upcoming(count = 5))
    }

    @Test
    fun theEndOfTheQueueIsTheEndUnlessRepeatAllWrapsRoundToItsStart() {
        queue("a", "b", "c", playing = 2)
        assertEquals(emptyList<String>(), upcoming())

        repeat = Player.REPEAT_MODE_ALL
        assertEquals(listOf("a", "b"), upcoming())

        // and stops before it reaches the song playing again
        assertEquals(listOf("a", "b"), upcoming(count = 9))
    }

    @Test
    fun repeatOneCountsAsOffSoNextStillHasSomethingCached() {
        queue("a", "b", "c")
        repeat = Player.REPEAT_MODE_ONE
        assertEquals(listOf("b", "c"), upcoming())
    }

    @Test
    fun underShuffleItFollowsTheShuffleOrder() {
        queue("a", "b", "c", "d", playing = 1, shuffled = intArrayOf(1, 3, 0, 2))
        shuffle = true
        assertEquals(listOf("d", "a"), upcoming())
    }

    @Test
    fun downloadedSongsAndLocalFilesAreSkippedAndTheNextOnesTakenInstead() {
        queue("a", "b", "file:///downloads/c.mp3", "d", "e")
        downloaded.add("b")
        assertEquals(listOf("d", "e"), upcoming())
    }

    @Test
    fun anEmptyQueueHasNothingToCache() {
        queue()
        assertEquals(emptyList<String>(), upcoming())
    }

    @Test
    fun preloadQueuesOneTaskForTheUpcomingTracks() {
        queue("a", "b", "c")
        QueuePreloader.preload(context, player)

        assertEquals(1, held.size)
        assertEquals(listOf(uri("b"), uri("c")), QueuePreloader.runningUris)
    }

    @Test
    fun beforeTheDownloadsAreReadItWaitsRatherThanReadThemOnThePlayersThread() {
        // PB-8: building the tracker waits on DownloadUtil's lock while the io lane opens the caches
        trackerBuilt = false
        queue("a", "b", "c")
        QueuePreloader.preload(context, player)
        assertTrue(held.isEmpty())
        downloads.verify({ DownloadUtil.getDownloadTracker(any()) }, never())

        // Read on the io lane: the next call (the service's, on DownloadChanges) caches
        trackerBuilt = true
        QueuePreloader.preload(context, player)
        assertEquals(1, held.size)
    }

    @Test
    fun nothingStartsWhileTheSongPlayingStillLoads() {
        // PB-12: the pre-cache would take the bandwidth of the song the user is waiting for
        queue("a", "b", "c")
        state = Player.STATE_BUFFERING
        QueuePreloader.preload(context, player)
        state = Player.STATE_READY
        loading = true
        QueuePreloader.preload(context, player)
        assertTrue(QueuePreloader.runningUris.isEmpty())

        loading = false
        QueuePreloader.preload(context, player)
        assertFalse(QueuePreloader.runningUris.isEmpty())
    }

    @Test
    fun aNewQueueBufferingStopsThePreCacheOfTheOldOneButASeekDoesNot() {
        queue("a", "b", "c")
        QueuePreloader.preload(context, player)
        val running = QueuePreloader.runningUris

        // A seek in the same song: the same tracks come next, so the task carries on
        state = Player.STATE_BUFFERING
        QueuePreloader.preload(context, player)
        assertEquals(running, QueuePreloader.runningUris)

        // Another queue, still loading its first song: the old task stops
        queue("x", "y", "z")
        QueuePreloader.preload(context, player)
        assertTrue(QueuePreloader.runningUris.isEmpty())
    }

    @Test
    fun theSameTracksAgainLeaveTheTaskUnderWayAlone() {
        // Called on every timeline, track and network change: restarting would throw away a
        // transcode's progress
        queue("a", "b", "c")
        QueuePreloader.preload(context, player)
        QueuePreloader.preload(context, player)
        assertEquals(1, held.size)
    }

    @Test
    fun otherTracksReplaceTheTaskUnderWay() {
        queue("a", "b", "c", "d")
        QueuePreloader.preload(context, player)
        current = 1
        QueuePreloader.preload(context, player)

        assertEquals(2, held.size)
        assertEquals(listOf(uri("c"), uri("d")), QueuePreloader.runningUris)
    }

    @Test
    fun turnedOffItCachesNothing() {
        app.prefs.edit().putString("precache_tracks_count", "0").apply()
        queue("a", "b", "c")
        QueuePreloader.preload(context, player)
        assertTrue(held.isEmpty())
    }

    @Test
    fun theOffSettingIsTheDefault() {
        app.prefs.edit().remove("precache_tracks_count").apply()
        queue("a", "b", "c")
        QueuePreloader.preload(context, player)
        assertTrue(held.isEmpty())
    }

    @Test
    fun withTheStreamingCacheOffItCachesNothing() {
        // The player then bypasses the cache, so what was cached would never be read
        app.prefs.edit().putString("streaming_cache_size", "0").apply()
        queue("a", "b", "c")
        QueuePreloader.preload(context, player)
        assertTrue(held.isEmpty())
    }

    @Test
    fun onMobileDataItWaitsForWiFiUnlessAllowed() {
        metered()
        queue("a", "b", "c")
        QueuePreloader.preload(context, player)
        assertTrue(held.isEmpty())

        app.prefs.edit().putBoolean("precache_wifi_only", false).apply()
        QueuePreloader.preload(context, player)
        assertEquals(1, held.size)
    }

    @Test
    fun movingToMobileDataCancelsTheTaskUnderWay() {
        queue("a", "b", "c")
        QueuePreloader.preload(context, player)
        metered()
        QueuePreloader.preload(context, player)

        assertEquals(emptyList<Uri>(), QueuePreloader.runningUris)
        // The held task now belongs to an old generation: run, it stops before caching anything
        held.removeFirst().run()
    }
}
