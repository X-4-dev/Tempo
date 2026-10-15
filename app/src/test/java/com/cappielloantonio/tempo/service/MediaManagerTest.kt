package com.cappielloantonio.tempo.service

import androidx.media3.common.MediaItem
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaController
import com.cappielloantonio.tempo.database.dao.QueueDao
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.util.MappingUtil
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.MockedStatic
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.concurrent.Executor

/**
 * MediaManager's queue commands map their songs on a background thread and reach the player on the
 * main thread afterwards. Both threads are queues here that the test runs by hand.
 */
class MediaManagerTest {
    private val background = ArrayDeque<Runnable>()
    private val main = ArrayDeque<Runnable>()
    private lateinit var originalBackground: Executor
    private lateinit var originalMain: Executor

    private lateinit var mapping: MockedStatic<MappingUtil>
    private lateinit var controllers: MockedStatic<MediaController>
    private lateinit var database: FakeDatabase

    // What reached the browser, in order: "add <ids>", "set <ids>", "release"
    private val events = mutableListOf<String>()
    private var released = false
    private var queueSize = 3

    private lateinit var browser: MediaBrowser
    private lateinit var future: ListenableFuture<MediaBrowser>

    @Before
    fun setUp() {
        originalBackground = MediaManager.backgroundExecutor
        originalMain = MediaManager.mainThread
        MediaManager.backgroundExecutor = Executor { background.addLast(it) }
        MediaManager.mainThread = Executor { main.addLast(it) }

        database = FakeDatabase()
        mapping = mockStatic(MappingUtil::class.java)
        mapping.`when`<List<MediaItem>> { MappingUtil.mapMediaItems(anyList()) }.thenAnswer { invocation ->
            invocation.getArgument<List<Child>>(0).map { item(it.id) }
        }
        mapping.`when`<MediaItem> { MappingUtil.mapMediaItem(any(Child::class.java)) }.thenAnswer { invocation ->
            item(invocation.getArgument<Child>(0).id)
        }

        controllers = mockStatic(MediaController::class.java)
        controllers.`when`<Any> { MediaController.releaseFuture(any()) }.thenAnswer {
            released = true
            events.add("release")
            null
        }

        browser = mock(MediaBrowser::class.java)
        `when`(browser.isConnected).thenAnswer { !released }
        `when`(browser.mediaItemCount).thenAnswer { queueSize }
        `when`(browser.currentMediaItemIndex).thenReturn(0)
        doAnswer {
            events.add("add " + ids(it.getArgument(0)))
            null
        }.`when`(browser).addMediaItems(anyList())
        doAnswer {
            events.add("set " + ids(it.getArgument(0)))
            null
        }.`when`(browser).setMediaItems(anyList())
        future = Futures.immediateFuture(browser)
    }

    @After
    fun tearDown() {
        MediaManager.backgroundExecutor = originalBackground
        MediaManager.mainThread = originalMain
        controllers.close()
        mapping.close()
        database.close()
    }

    private fun item(id: String) = MediaItem.Builder().setMediaId(id).build()

    private fun ids(items: List<MediaItem>) = items.joinToString(",") { it.mediaId }

    private fun songs(vararg ids: String) = ids.map { Child(id = it) }

    /** Runs the two threads' queued work, each in its order, until neither has any left. */
    private fun runThreads() {
        while (background.isNotEmpty() || main.isNotEmpty()) {
            while (background.isNotEmpty()) background.removeFirst().run()
            while (main.isNotEmpty()) main.removeFirst().run()
        }
    }

    @Test
    fun aSheetThatQueuesThenDismissesItselfStillQueuesItsSongs() {
        // The artist sheet: "Add to queue", then dismiss() releases its browser in onStop
        MediaManager.enqueue(future, songs("a", "b"), false)
        MediaManager.release(future)

        runThreads()

        assertEquals(listOf("add a,b", "release"), events)
    }

    @Test
    fun aStartedQueueReachesThePlayerBeforeTheRelease() {
        MediaManager.startQueue(future, songs("a", "b", "c"), 1)
        MediaManager.release(future)

        runThreads()

        assertEquals(listOf("set a,b,c", "release"), events)
        verify(browser).seekTo(1, 0)
        verify(browser).play()
    }

    @Test
    fun aBrowserStillConnectingIsReleasedAtOnce() {
        val connecting = SettableFuture.create<MediaBrowser>()

        MediaManager.release(connecting)

        assertEquals(listOf("release"), events)
        assertTrue(background.isEmpty())
    }

    @Test
    fun noBrowserIsNothingToRelease() {
        MediaManager.release(null)

        assertTrue(events.isEmpty())
    }

    @Test
    fun aCommandForABrowserReleasedEarlierIsDropped() {
        MediaManager.release(future)
        runThreads()

        MediaManager.enqueue(future, songs("a"), false)
        runThreads()

        assertEquals(listOf("release"), events)
    }

    @Test
    fun songsAreAddedAtTheEndOfTheQueueAndInTheQueueTable() {
        queueSize = 5

        MediaManager.enqueue(future, songs("x"), false)
        runThreads()

        assertEquals(listOf("add x"), events)
        // The queue table is rewritten with the songs after the five already queued
        verify(database.dao(QueueDao::class.java)).replaceAll(anyList())
    }

    @Test
    fun aRestoredQueueDoesNotReplaceOneTheUserStartedMeanwhile() {
        queueSize = 2

        MediaManager.init(future, songs("saved"))
        runThreads()

        verify(browser, never()).setMediaItems(anyList())
        verify(browser, never()).seekTo(anyInt(), anyLong())
    }

    @Test
    fun anEmptyPlayerGetsTheRestoredQueue() {
        queueSize = 0

        MediaManager.init(future, songs("a", "b"))
        runThreads()

        assertEquals(listOf("set a,b"), events)
        verify(browser).prepare()
    }

    @Test
    fun songsAddedToAMixGoAfterItsFirstSong() {
        queueSize = 1
        `when`(browser.getMediaItemAt(0)).thenReturn(item("seed"))
        val added = mutableListOf<String>()
        doAnswer {
            added.add("${it.getArgument<Int>(0)}: " + ids(it.getArgument(1)))
            null
        }.`when`(browser).addMediaItems(anyInt(), anyList())

        MediaManager.addToMix(future, "seed", songs("a", "seed", "b"))
        runThreads()

        // The first song isn't queued twice
        assertEquals(listOf("1: a,b"), added)
    }

    @Test
    fun songsForAMixTheUserHasLeftAreDropped() {
        queueSize = 1
        `when`(browser.getMediaItemAt(0)).thenReturn(item("something else"))

        MediaManager.addToMix(future, "seed", songs("a", "b"))
        runThreads()

        verify(browser, never()).addMediaItems(anyInt(), anyList())
    }

    @Test
    fun scrobbleThresholdIsHalfTheTrackOrFourMinutes() {
        assertEquals(false, MediaManager.meetsScrobbleThreshold(25_000, 30_000))
        assertEquals(false, MediaManager.meetsScrobbleThreshold(59_000, 120_000))
        assertEquals(true, MediaManager.meetsScrobbleThreshold(60_000, 120_000))
        assertEquals(true, MediaManager.meetsScrobbleThreshold(240_000, 3_600_000))
        assertEquals(false, MediaManager.meetsScrobbleThreshold(239_999, 3_600_000))
    }
}
