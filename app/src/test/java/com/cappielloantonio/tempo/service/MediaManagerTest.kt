package com.cappielloantonio.tempo.service

import androidx.media3.common.MediaItem
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaController
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.database.dao.QueueDao
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.SongRepository
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.util.MappingUtil
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.eq
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.same
import org.mockito.MockedConstruction
import org.mockito.MockedStatic
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.concurrent.Executor
import android.content.Context
import androidx.core.os.bundleOf
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Timeline
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.model.Queue
import com.cappielloantonio.tempo.model.QueueInfo
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.testing.TestTimeline
import com.cappielloantonio.tempo.util.Constants
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.argThat
import org.mockito.Mockito.inOrder

/**
 * MediaManager's queue commands map their songs on a background thread and reach the player on the
 * main thread afterwards. Both threads are queues here that the test runs by hand. Robolectric for
 * real Bundles: the song-or-radio check and the shuffle order command read them.
 */
@RunWith(AndroidJUnit4::class)
class MediaManagerTest {
    private val background = ArrayDeque<Runnable>()
    private val main = ArrayDeque<Runnable>()
    private lateinit var originalBackground: Executor
    private lateinit var originalMain: Executor
    private val originalConnector = MediaManager.browserConnector

    private lateinit var mapping: MockedStatic<MappingUtil>
    private lateinit var controllers: MockedStatic<MediaController>
    private lateinit var database: FakeDatabase

    // What reached the browser, in order: "add <ids>", "set <ids>", "release"
    private val events = mutableListOf<String>()
    private var released = false
    private var queueSize = 3

    private lateinit var app: MockedStatic<App>
    private lateinit var prefs: FakePreferences
    private lateinit var songRepositories: MockedConstruction<SongRepository>

    // What the mix code asked the song repositories for; each test answers them itself
    private val similarAnswers = mutableListOf<SongRepository.SimilarSongsCallback>()
    private val genreAnswers = mutableListOf<Pair<String, SongRepository.SimilarSongsCallback>>()
    private val mixRequests = mutableListOf<String>()

    private lateinit var artistRepositories: MockedConstruction<ArtistRepository>

    // What the mix code asked the artist repositories for; each test answers them itself
    private val artistMixes = mutableListOf<ArtistRepository.ArtistMixCallbacks>()

    // The player's queue by media id, for the mix tests (see usePlayingQueue)
    private val playing = mutableListOf<String>()

    private lateinit var browser: MediaBrowser
    private lateinit var future: ListenableFuture<MediaBrowser>
    private lateinit var queues: QueueManager

    // The player's state, as the browser reports it
    private var nowPlaying: MediaItem? = null
    private var position = 0L
    private var shuffleOn = false
    private var repeat = 0
    private var timeline: Timeline = Timeline.EMPTY
    private var isPlaying = false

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
        mapping.`when`<Int> { MappingUtil.indexOfMediaId(anyList(), anyString()) }.thenCallRealMethod()
        mapping.`when`<List<Child>> { MappingUtil.playable(anyList()) }.thenAnswer { it.getArgument<List<Child>>(0) }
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

        // What the player shows, read by QueueState.of when a queue's state is saved
        `when`(browser.currentMediaItem).thenAnswer { nowPlaying }
        `when`(browser.mediaMetadata).thenAnswer { nowPlaying?.mediaMetadata ?: MediaMetadata.EMPTY }
        `when`(browser.currentPosition).thenAnswer { position }
        `when`(browser.shuffleModeEnabled).thenAnswer { shuffleOn }
        `when`(browser.repeatMode).thenAnswer { repeat }
        `when`(browser.currentTimeline).thenAnswer { timeline }
        `when`(browser.isPlaying).thenAnswer { isPlaying }
        doAnswer {
            val items = it.getArgument<List<MediaItem>>(0)
            playing.clear()
            playing.addAll(items.map { item -> item.mediaId })
            events.add("set " + ids(items) + " @" + it.getArgument<Int>(1) + " " + it.getArgument<Long>(2))
            null
        }.`when`(browser).setMediaItems(anyList(), anyInt(), anyLong())
        doAnswer { events.add("shuffle " + it.getArgument<Boolean>(0)); null }.`when`(browser).setShuffleModeEnabled(ArgumentMatchers.anyBoolean())
        doAnswer { events.add("repeat " + it.getArgument<Int>(0)); null }.`when`(browser).repeatMode = anyInt()
        doAnswer { events.add("play"); null }.`when`(browser).play()
        doAnswer { events.add("stop"); null }.`when`(browser).stop()
        doAnswer { events.add("clear"); null }.`when`(browser).clearMediaItems()
        `when`(browser.sendCustomCommand(any(SessionCommand::class.java), any(android.os.Bundle::class.java))).thenAnswer {
            val command = it.getArgument<SessionCommand>(0)
            if (command.customAction == Constants.CUSTOM_COMMAND_SET_SHUFFLE_ORDER) {
                val args = it.getArgument<android.os.Bundle>(1)
                events.add("order " + args.getIntArray(Constants.SHUFFLE_ORDER)!!.joinToString(","))
                assertEquals(playing, args.getStringArrayList(Constants.SHUFFLE_ORDER_IDS))
            }
            Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        queues = mock(QueueManager::class.java)
        `when`(queues.start(anything(), anyList())).thenAnswer { QueueManager.Started(QueueInfo("m"), false) }
        MediaManager.queueManager = queues
        MediaManager.shownQueueId = null
        MediaManager.shownVersion = 0

        // startMix marks the mix in the preferences; the rating filter reads them
        app = mockStatic(App::class.java)
        prefs = FakePreferences.installOn(app)
        app.`when`<Context> { App.getContext() }.thenReturn(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        songRepositories = mockConstruction(SongRepository::class.java) { repository, _ ->
            doAnswer {
                similarAnswers.add(it.getArgument(2))
                null
            }.`when`(repository).getSimilarToTrack(any(Child::class.java), anyInt(), any())
            doAnswer {
                genreAnswers.add(it.getArgument<String>(0) to it.getArgument(2))
                null
            }.`when`(repository).getGenreMix(anyString(), anyInt(), any())
            doAnswer {
                mixRequests.add(it.getArgument(0))
                androidx.lifecycle.MutableLiveData<List<Child>>()
            }.`when`(repository).getInstantMix(anyString(), anyInt())
        }
        artistRepositories = mockConstruction(ArtistRepository::class.java) { repository, _ ->
            doAnswer {
                artistMixes.add(it.getArgument(1))
                null
            }.`when`(repository).getArtistMix(any(), any())
        }
        doAnswer {
            val id = it.getArgument<MediaItem>(0).mediaId
            playing.clear()
            playing.add(id)
            events.add("set $id")
            null
        }.`when`(browser).setMediaItem(any(MediaItem::class.java))
        doAnswer {
            val index = it.getArgument<Int>(0)
            val items = it.getArgument<List<MediaItem>>(1)
            playing.addAll(index, items.map { item -> item.mediaId })
            events.add("insert $index " + ids(items))
            null
        }.`when`(browser).addMediaItems(anyInt(), anyList())
        // Null past the queue's end: a test that stubs getMediaItemAt itself calls this one once
        `when`(browser.getMediaItemAt(anyInt())).thenAnswer { playing.getOrNull(it.getArgument(0))?.let(::item) }
    }

    @After
    fun tearDown() {
        MediaManager.browserConnector = originalConnector
        MediaManager.browserClosed(future)
        MediaManager.queueManager = null
        MediaManager.shownQueueId = null
        MediaManager.shownVersion = 0
        songRepositories.close()
        artistRepositories.close()
        app.close()
        MediaManager.backgroundExecutor = originalBackground
        MediaManager.mainThread = originalMain
        controllers.close()
        mapping.close()
        database.close()
    }

    private fun item(id: String) = MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setExtras(bundleOf("type" to Constants.MEDIA_TYPE_MUSIC)).build())
        .build()

    // Something the player holds that isn't one of the server's songs
    private fun otherItem(id: String) = MediaItem.Builder().setMediaId(id).build()

    private fun queueInfo(id: String, song: String? = null, positionMs: Long = 0, shuffle: Boolean = false, repeatMode: Int = 0, order: String? = null, version: Long = 0) =
        QueueInfo(id).apply {
            currentSongId = song
            this.positionMs = positionMs
            this.shuffle = shuffle
            this.repeatMode = repeatMode
            shuffleOrder = order
            contentsVersion = version
        }

    /** Queue [id]'s stored rows, as the queue table answers them. */
    private fun stored(id: String, vararg songIds: String) {
        `when`(database.dao(QueueDao::class.java).getAllSimple(id)).thenReturn(songIds.mapIndexed { i, s -> Queue(s).apply { trackOrder = i } })
    }

    /** The player shows song [id] of a music queue at [at] ms. */
    private fun showing(id: String, at: Long = 0) {
        nowPlaying = item(id)
        position = at
    }

    // Matchers for Kotlin parameters that may not be null: Mockito's answer null, which Kotlin checks at the call
    private fun <T> equal(value: T): T { ArgumentMatchers.eq(value); return value }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anything(): T { ArgumentMatchers.any<T>(); return null as T }

    @Suppress("UNCHECKED_CAST")
    private fun <T> matching(test: (T) -> Boolean): T { argThat<T> { test(it) }; return null as T }

    private val album = QueueSource(QueueSource.Type.ALBUM, "A", "Album A")

    private fun ids(items: List<MediaItem>) = items.joinToString(",") { it.mediaId }

    private fun songs(vararg ids: String) = ids.map { Child(id = it) }

    /** Runs the two threads' queued work, each in its order, until neither has any left. */
    private fun runThreads() {
        while (background.isNotEmpty() || main.isNotEmpty()) {
            while (background.isNotEmpty()) background.removeFirst().run()
            while (main.isNotEmpty()) main.removeFirst().run()
        }
    }

    /** The browser's queue length follows [playing], as the mix code reads it back. */
    private fun usePlayingQueue() {
        `when`(browser.mediaItemCount).thenAnswer { playing.size }
    }

    private fun rated(id: String, rating: Int) = Child(id = id).apply { userRating = rating }

    @Test
    fun aMixPlaysItsFirstSongAtOnceAndAddsTheRestAfterIt() {
        usePlayingQueue()
        val first = Child(id = "first")

        MediaManager.startMix(future, first, album)
        runThreads()
        assertEquals(listOf("set first @0 0", "play"), events)

        MediaManager.backfillMix(future, first, songs("b", "c")) { throw AssertionError("not empty") }
        runThreads()

        assertEquals(listOf("set first @0 0", "play", "insert 1 b,c"), events)
        verify(browser).play()
    }

    @Test
    fun aBackfillAfterTheUserStartedSomethingElseIsDropped() {
        usePlayingQueue()
        val first = Child(id = "first")

        MediaManager.startMix(future, first, album)
        MediaManager.startQueue(future, Child(id = "other"), album)
        runThreads()
        MediaManager.backfillMix(future, first, songs("b")) {}
        runThreads()

        assertEquals(listOf("set first @0 0", "play", "set other @0 0", "play"), events)
    }

    @Test
    fun anEmptyBackfillRunsOnEmptyAndTouchesNothing() {
        var empty = 0

        MediaManager.backfillMix(future, Child(id = "first"), emptyList()) { empty++ }
        runThreads()

        assertEquals(1, empty)
        assertTrue(events.isEmpty())
    }

    @Test
    fun aBackfillLeavesOutSongsBelowTheMinimumRating() {
        usePlayingQueue()
        prefs.edit().putInt("min_star_rating", 3).apply()
        val first = Child(id = "first")

        MediaManager.startMix(future, first, album)
        runThreads()
        MediaManager.backfillMix(future, first, listOf(rated("low", 1), rated("ok", 4), Child(id = "unrated"))) {}
        runThreads()

        assertEquals(listOf("set first @0 0", "play", "insert 1 ok,unrated"), events)
    }

    @Test
    fun aSongMixStillPlaysTheSeedThenItsSimilarSongs() {
        usePlayingQueue()
        var empty = 0

        MediaManager.startInstantMix(future, Child(id = "seed"), 20) { empty++ }
        runThreads()
        similarAnswers.single().onSongsAvailable(songs("b", "c"))
        runThreads()

        assertEquals(listOf("set seed @0 0", "play", "insert 1 b,c"), events)
        assertEquals(0, empty)
    }

    @Test
    fun aSongMixWithNothingSimilarSaysSo() {
        usePlayingQueue()
        var empty = 0

        MediaManager.startInstantMix(future, Child(id = "seed"), 20) { empty++ }
        runThreads()
        similarAnswers.single().onSongsAvailable(emptyList())
        runThreads()

        assertEquals(listOf("set seed @0 0", "play"), events)
        assertEquals(1, empty)
    }

    @Test
    fun aGenreMixPlaysItsFirstSongThenTheRest() {
        usePlayingQueue()
        var started = 0

        MediaManager.startGenreMix(future, "R&B / Soul", { started++ }) {}
        runThreads()
        assertTrue(events.isEmpty())

        val (genre, answer) = genreAnswers.single()
        assertEquals("R&B / Soul", genre)
        answer.onSongsAvailable(songs("a", "b", "c"))
        runThreads()

        assertEquals(listOf("set a @0 0", "play", "insert 1 b,c"), events)
        assertEquals(1, started)
    }

    @Test
    fun aGenreMixSkipsAFirstSongBelowTheMinimumRating() {
        usePlayingQueue()
        prefs.edit().putInt("min_star_rating", 3).apply()

        MediaManager.startGenreMix(future, "Rock", {}) {}
        genreAnswers.single().second.onSongsAvailable(listOf(rated("low", 1), Child(id = "b"), Child(id = "c")))
        runThreads()

        assertEquals(listOf("set b @0 0", "play", "insert 1 c"), events)
    }

    @Test
    fun anEmptyGenreMixSaysSoAndPlaysNothing() {
        var started = 0
        var empty = 0

        MediaManager.startGenreMix(future, "Rock", { started++ }) { empty++ }
        genreAnswers.single().second.onSongsAvailable(emptyList())
        runThreads()

        assertTrue(events.isEmpty())
        assertEquals(0, started)
        assertEquals(1, empty)
    }

    private fun artistTracks(vararg ids: String) = ids.map { Child(id = it).apply { artistId = "a" } }

    private val pageArtist = ArtistID3().apply { id = "a"; name = "A" }

    @Test
    fun anArtistMixPlaysItsFirstSongThenTheRest() {
        usePlayingQueue()
        var started = 0
        val top = artistTracks("a1", "a2")

        MediaManager.startArtistMix(future, pageArtist, { started++ }) {}
        verify(artistRepositories.constructed()[0]).getArtistMix(same(pageArtist), any())

        val mix = artistMixes.single()
        mix.onFirst(top[0])
        runThreads()
        assertEquals(listOf("set a1 @0 0", "play"), events)
        assertEquals(1, started)

        mix.onBackfill(top[0], listOf(top[1]))
        runThreads()
        assertEquals(listOf("set a1 @0 0", "play", "insert 1 a2"), events)
    }

    @Test
    fun aSecondTapDoesNotDoubleTheMix() {
        usePlayingQueue()
        val tracks = artistTracks("a1", "a2", "a3")

        // Two quick taps: both mixes are answered before either reaches the player
        MediaManager.startArtistMix(future, pageArtist, {}) {}
        MediaManager.startArtistMix(future, pageArtist, {}) {}
        artistMixes.forEach { mix ->
            mix.onFirst(tracks[0])
            mix.onBackfill(tracks[0], tracks.drop(1))
        }
        runThreads()

        assertEquals(3, playing.size)
        assertEquals(setOf("a1", "a2", "a3"), playing.toSet())
    }

    @Test
    fun anArtistMixWithNothingToPlaySaysSo() {
        var empty = 0

        MediaManager.startArtistMix(future, pageArtist, {}) { empty++ }
        artistMixes.single().onEmpty()
        runThreads()

        assertEquals(1, empty)
        assertTrue(events.isEmpty())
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
        MediaManager.startQueue(future, songs("a", "b", "c"), 1, album)
        MediaManager.release(future)

        runThreads()

        assertEquals(listOf("set a,b,c @1 0", "play", "release"), events)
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
    fun aRowRemovedFromTheShownQueueLeavesThePlayer() {
        MediaManager.shownQueueId = "Q"
        prefs.edit().putString("current_queue_id", "Q").apply()
        `when`(browser.currentMediaItemIndex).thenReturn(0)
        val rows = songs("a", "b", "c").toMutableList()

        MediaManager.remove(future, rows, 2)
        runThreads()

        verify(browser).removeMediaItem(2)
        assertEquals(listOf("a", "b"), rows.map { it.id })
    }

    @Test
    fun editsDuringASwitchAreIgnored() {
        // The page shows the new queue while the player still holds the old one
        MediaManager.shownQueueId = "A"
        prefs.edit().putString("current_queue_id", "B").apply()
        `when`(browser.currentMediaItemIndex).thenReturn(0)
        val rows = songs("a", "b", "c").toMutableList()

        MediaManager.remove(future, rows, 2)
        MediaManager.swap(future, rows, 0, 1)
        runThreads()

        verify(browser, org.mockito.Mockito.never()).removeMediaItem(anyInt())
        verify(browser, org.mockito.Mockito.never()).moveMediaItem(anyInt(), anyInt())
        assertEquals(listOf("a", "b", "c"), rows.map { it.id })
        verify(database.dao(QueueDao::class.java), org.mockito.Mockito.never()).replaceAll(anyString(), anyList())
    }

    @Test
    fun songsAreAddedAtTheEndOfTheQueueAndInTheQueueTable() {
        queueSize = 5
        prefs.edit().putString("current_queue_id", "Q").apply()

        MediaManager.enqueue(future, songs("x"), false)
        runThreads()

        assertEquals(listOf("add x"), events)
        // The queue table is rewritten with the songs after the five already queued
        verify(database.dao(QueueDao::class.java)).replaceAll(eq("Q"), anyList())
    }

    @Test
    fun aRestoredQueueDoesNotReplaceOneTheUserStartedMeanwhile() {
        queueSize = 0
        `when`(queues.current()).thenReturn(queueInfo("Q"))
        stored("Q", "saved")

        MediaManager.check(future)
        queueSize = 2
        runThreads()

        assertTrue(events.isEmpty())
    }

    @Test
    fun restoreAtLaunchPutsBackTheQueueWithoutPlaying() {
        queueSize = 0
        `when`(queues.current()).thenReturn(queueInfo("Q", song = "b", positionMs = 7, shuffle = true, order = "1,0", version = 4))
        stored("Q", "a", "b")

        MediaManager.check(future)
        runThreads()

        assertEquals(listOf("set a,b @1 7", "shuffle true", "repeat 0", "order 1,0"), events)
        verify(browser).prepare()
        assertEquals("Q", MediaManager.shownQueueId)
        assertEquals(4L, MediaManager.shownVersion)
    }

    @Test
    fun aRestoredQueueWithoutAStoredSongResumesItsLastPlayedOne() {
        queueSize = 0
        `when`(queues.current()).thenReturn(queueInfo("Q"))
        stored("Q", "a", "b", "c")
        `when`(database.dao(QueueDao::class.java).getLastPlayed("Q")).thenReturn(Queue("c").apply { playingChanged = 900 })

        MediaManager.check(future)
        runThreads()

        assertEquals("set a,b,c @2 900", events.first())
    }

    @Test
    fun withNoCurrentQueueNothingIsRestored() {
        queueSize = 0

        MediaManager.check(future)
        runThreads()

        assertTrue(events.isEmpty())
    }

    // ---- Multiple queues -----------------------------------------------------------------------

    @Test
    fun startingSavesTheShownQueueBeforeTheNewOneIsMade() {
        MediaManager.shownQueueId = "old"
        showing("a", 30)
        val songs = songs("x", "y")

        MediaManager.startQueue(future, songs, 0, album)
        runThreads()

        val order = inOrder(queues)
        order.verify(queues).saveState(equal("old"), matching { it.currentSongId == "a" && it.positionMs == 30L })
        order.verify(queues).start(equal(album), anyList())
        assertEquals("m", MediaManager.shownQueueId)
    }

    @Test
    fun aStartPlaysTheChosenSong() {
        MediaManager.startQueue(future, songs("a", "b", "c"), 1, album)
        runThreads()

        assertEquals(listOf("set a,b,c @1 0", "play"), events)
    }

    @Test
    fun aReusedQueueBringsBackItsModes() {
        `when`(queues.start(anything(), anyList())).thenReturn(QueueManager.Started(queueInfo("m", shuffle = true, repeatMode = 2), true))
        MediaManager.startQueue(future, songs("a"), 0, album)
        runThreads()
        assertTrue(events.containsAll(listOf("shuffle true", "repeat 2")))

        events.clear()
        `when`(queues.start(anything(), anyList())).thenReturn(QueueManager.Started(queueInfo("n", shuffle = true, repeatMode = 2), false))
        MediaManager.startQueue(future, songs("a"), 0, album)
        runThreads()
        assertFalse(events.any { it.startsWith("shuffle") || it.startsWith("repeat") })
    }

    @Test
    fun switchQueueAppliesTheStoredSongPositionAndModes() {
        isPlaying = true
        `when`(queues.makeCurrent("T")).thenReturn(queueInfo("T", song = "b", positionMs = 42_000, shuffle = true, order = "2,0,1", version = 3))
        stored("T", "a", "b", "c")

        MediaManager.switchQueue(future, "T")
        runThreads()

        assertEquals(listOf("set a,b,c @1 42000", "shuffle true", "repeat 0", "order 2,0,1", "play"), events)
        assertEquals("T", MediaManager.shownQueueId)
        assertEquals(3L, MediaManager.shownVersion)
    }

    @Test
    fun aPausedPlayerStaysPausedAfterASwitch() {
        isPlaying = false
        `when`(queues.makeCurrent("T")).thenReturn(queueInfo("T", song = "a"))
        stored("T", "a")

        MediaManager.switchQueue(future, "T")
        runThreads()

        assertFalse(events.contains("play"))
    }

    @Test
    fun switchQueueSavesTheOutgoingStateFirst() {
        MediaManager.shownQueueId = "old"
        showing("a")
        `when`(queues.makeCurrent("T")).thenReturn(queueInfo("T"))
        stored("T", "x")

        MediaManager.switchQueue(future, "T")
        runThreads()

        val order = inOrder(queues)
        order.verify(queues).saveState(equal("old"), anything())
        order.verify(queues).makeCurrent("T")
    }

    // ---- A generator's start: the open activity's browser when there is one (FOLLOWUPS 1.13, 7) ----

    private fun connectingCounted(): MutableList<Context> {
        val connects = mutableListOf<Context>()
        MediaManager.browserConnector = java.util.function.Function { context -> connects += context; future }
        return connects
    }

    @Test
    fun aGeneratorStartGoesThroughTheOpenActivitysBrowser() {
        val connects = connectingCounted()
        `when`(queues.makeCurrent("G")).thenReturn(queueInfo("G", song = "a"))
        stored("G", "a", "b")
        MediaManager.browserOpened(future)

        MediaManager.startGeneratorQueue(androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>(), "G", false)
        runThreads()

        assertTrue(connects.isEmpty())
        assertEquals(listOf("set a,b @0 0", "repeat 0", "play"), events.filter { !it.startsWith("shuffle") })
        assertFalse(released)
    }

    @Test
    fun withoutAnOpenActivityAGeneratorStartConnectsItsOwnBrowserAndReleasesIt() {
        val connects = connectingCounted()
        `when`(queues.makeCurrent("G")).thenReturn(queueInfo("G", song = "a"))
        stored("G", "a", "b")

        MediaManager.startGeneratorQueue(androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>(), "G", false)
        runThreads()

        assertEquals(1, connects.size)
        assertTrue(events.toString(), events.contains("play"))
        assertEquals("release", events.last())
    }

    @Test
    fun aGeneratorStartThroughTheOpenBrowserWaitsForTheMainThread() {
        // The activity's browser is connected already: on the generators' thread the switch would
        // call the MediaController off its thread, which refuses
        connectingCounted()
        MediaManager.browserOpened(future)

        MediaManager.startGeneratorQueue(androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>(), "G", false)

        assertEquals(1, main.size)
        verify(queues, never()).makeCurrent(anything())
    }

    @Test
    fun anActivityThatStoppedBeforeTheStartLeavesItToABrowserOfItsOwn() {
        val connects = connectingCounted()
        `when`(queues.makeCurrent("G")).thenReturn(queueInfo("G", song = "a"))
        stored("G", "a")
        MediaManager.browserOpened(future)

        MediaManager.startGeneratorQueue(androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>(), "G", false)
        MediaManager.browserClosed(future)
        runThreads()

        assertEquals(1, connects.size)
        assertTrue(events.toString(), events.contains("play"))
    }

    @Test
    fun anActivityClosingForgetsOnlyItsOwnBrowser() {
        val connects = connectingCounted()
        val other = Futures.immediateFuture(browser)
        MediaManager.browserOpened(other)
        MediaManager.browserOpened(future)
        // The previous activity stops after the next one started
        MediaManager.browserClosed(other)

        MediaManager.startGeneratorQueue(androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>(), "gone", false)
        runThreads()
        assertTrue(connects.isEmpty())

        MediaManager.browserClosed(future)
        MediaManager.startGeneratorQueue(androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>(), "gone", false)
        runThreads()
        assertEquals(1, connects.size)
    }

    @Test
    fun aSwitchToAQueueThatIsGoneDoesNothing() {
        MediaManager.switchQueue(future, "gone")
        runThreads()

        assertTrue(events.isEmpty())
    }

    @Test
    fun aSwitchDropsTheStoredOrderWhenSongsFailToMap() {
        mapping.`when`<List<MediaItem>> { MappingUtil.mapMediaItems(anyList()) }.thenAnswer { invocation ->
            invocation.getArgument<List<Child>>(0).filter { it.id != "a" }.map { item(it.id) }
        }
        `when`(queues.makeCurrent("T")).thenReturn(queueInfo("T", song = "c", positionMs = 5, shuffle = true, order = "2,0,1"))
        stored("T", "a", "b", "c")

        MediaManager.switchQueue(future, "T")
        runThreads()

        assertEquals("set b,c @1 5", events.first())
        assertFalse(events.any { it.startsWith("order") })
    }

    @Test
    fun aSwitchPutsOnlyThePlayableSongsOnThePlayer() {
        // Offline, the songs that aren't downloaded can't play: the queue is loaded without them
        mapping.`when`<List<Child>> { MappingUtil.playable(anyList()) }.thenAnswer { invocation ->
            invocation.getArgument<List<Child>>(0).filter { it.id != "b" }
        }
        `when`(queues.makeCurrent("T")).thenReturn(queueInfo("T", song = "c", positionMs = 5, shuffle = true, order = "2,0,1"))
        stored("T", "a", "b", "c")

        MediaManager.switchQueue(future, "T")
        runThreads()

        assertEquals("set a,c @1 5", events.first())
        assertFalse(events.any { it.startsWith("order") })
    }

    @Test
    fun aSwitchRightAfterAStartEndsOnTheTargetAndSavesTheOldStateToTheOldQueue() {
        MediaManager.shownQueueId = "old"
        showing("o")
        `when`(queues.start(anything(), anyList())).thenReturn(QueueManager.Started(queueInfo("A"), false))
        `when`(queues.makeCurrent("B")).thenReturn(queueInfo("B", song = "b1"))
        stored("B", "b1")

        MediaManager.startQueue(future, songs("a1", "a2"), 0, album)
        MediaManager.switchQueue(future, "B")
        runThreads()

        assertEquals("set b1 @0 0", events.last { it.startsWith("set") })
        val order = inOrder(queues)
        order.verify(queues).start(equal(album), anyList())
        order.verify(queues).makeCurrent("B")
        verify(queues, never()).saveState(equal("A"), anything())
        verify(queues, org.mockito.Mockito.atLeastOnce()).saveState(equal("old"), anything())
    }

    @Test
    fun somethingOtherThanASongInThePlayerSavesNoQueueState() {
        MediaManager.shownQueueId = "Q"
        nowPlaying = otherItem("other")
        `when`(queues.makeCurrent("T")).thenReturn(queueInfo("T"))
        stored("T", "x")

        MediaManager.saveQueueState(browser)
        MediaManager.switchQueue(future, "T")
        runThreads()

        verify(queues, never()).saveState(anyString(), anything())
    }

    @Test
    fun aSaveFromTheOldSongsAfterARegenerateIsDropped() {
        // The player still shows version 1 of queue G; QueueManager drops it once G is at version 2
        MediaManager.shownQueueId = "G"
        MediaManager.shownVersion = 1
        showing("a")

        MediaManager.saveQueueState(browser)
        runThreads()

        verify(queues).saveState(equal("G"), matching { it.contentsVersion == 1L && it.currentSongId == "a" })
    }

    @Test
    fun theShuffleOrderIsSavedFromTheTimeline() {
        MediaManager.shownQueueId = "Q"
        showing("b")
        shuffleOn = true
        timeline = TestTimeline(3, intArrayOf(2, 0, 1))

        MediaManager.saveQueueState(browser)
        runThreads()

        verify(queues).saveState(equal("Q"), matching { it.shuffle && it.shuffleOrder == "2,0,1" })
    }

    @Test
    fun deletingTheCurrentQueueSwitchesPausedToTheNextOne() {
        isPlaying = true
        `when`(queues.delete("C")).thenReturn(QueueManager.Deleted(true, queueInfo("N", song = "n2")))
        stored("N", "n1", "n2")

        MediaManager.deleteQueue(future, "C") { throw AssertionError("one is left") }
        runThreads()

        assertEquals("set n1,n2 @1 0", events.first())
        assertFalse(events.contains("play"))
        // The deleted queue was playing: the next one must not carry on playing
        val order = inOrder(browser)
        order.verify(browser).pause()
        order.verify(browser).setMediaItems(anyList(), anyInt(), anyLong())
        verify(queues, never()).saveState(anyString(), anything())
        assertEquals("N", MediaManager.shownQueueId)
    }

    @Test
    fun deletingTheLastQueueStopsThePlayerAndSaysSo() {
        MediaManager.shownQueueId = "C"
        `when`(queues.delete("C")).thenReturn(QueueManager.Deleted(true, null))
        var noneLeft = 0

        MediaManager.deleteQueue(future, "C") { noneLeft++ }
        runThreads()

        assertEquals(listOf("stop", "clear"), events)
        assertEquals(1, noneLeft)
        assertNull(MediaManager.shownQueueId)
    }

    @Test
    fun deletingAllQueuesStopsThePlayerAndSaysSo() {
        MediaManager.shownQueueId = "C"
        var noneLeft = 0

        MediaManager.deleteAllQueues(future) { noneLeft++ }
        runThreads()

        verify(queues).deleteAll()
        assertEquals(listOf("stop", "clear"), events)
        assertEquals(1, noneLeft)
        assertNull(MediaManager.shownQueueId)
    }

    @Test
    fun deletingAnotherQueueLeavesThePlayerAlone() {
        `when`(queues.delete("X")).thenReturn(QueueManager.Deleted(false, null))

        MediaManager.deleteQueue(future, "X") { throw AssertionError() }
        runThreads()

        assertTrue(events.isEmpty())
    }

    @Test
    fun addingWithNoQueueMakesAManualOne() {
        `when`(queues.current()).thenReturn(null)
        `when`(queues.ensureCurrent(anyString())).thenAnswer {
            prefs.edit().putString("current_queue_id", "M").apply()
            queueInfo("M")
        }

        MediaManager.enqueue(future, songs("x"), false)
        runThreads()

        val order = inOrder(queues, database.dao(QueueDao::class.java))
        order.verify(queues).ensureCurrent("Queue")
        order.verify(database.dao(QueueDao::class.java)).replaceAll(eq("M"), anyList())
    }

    @Test
    fun resetKeepsTheQueuesAndForgetsWhichWasCurrent() {
        MediaManager.shownQueueId = "Q"

        MediaManager.reset(future)
        runThreads()

        verify(queues).clearCurrent()
        verify(queues, never()).delete(anyString())
        verify(database.dao(QueueDao::class.java), never()).deleteEverything()
        assertNull(MediaManager.shownQueueId)
    }

    @Test
    fun forgettingAllQueuesEmptiesTheTable() {
        MediaManager.forgetAllQueues()
        runThreads()

        verify(database.dao(QueueDao::class.java)).deleteEverything()
        verify(queues).clearCurrent()
    }

    @Test
    fun aResumePointGoesToTheShownQueue() {
        MediaManager.shownQueueId = "S"
        prefs.edit().putString("current_queue_id", "T").apply()

        MediaManager.setResumePoint(item("x"), 500)

        verify(database.dao(QueueDao::class.java)).setResumePoint(eq("S"), eq("x"), anyLong(), eq(500L))
    }

    @Test
    fun withNoShownQueueNoResumePointIsWritten() {
        prefs.edit().putString("current_queue_id", "T").apply()

        MediaManager.setResumePoint(item("x"), 500)
        MediaManager.setLastPlayedTimestamp(item("x"))

        verify(database.dao(QueueDao::class.java), never()).setResumePoint(anyString(), anyString(), anyLong(), anyLong())
        verify(database.dao(QueueDao::class.java), never()).setLastPlay(anyString(), anyString(), anyLong())
    }

    @Test
    fun aTapInsideTheQueuePageMakesNoNewQueue() {
        prefs.edit().putString("current_queue_id", "Q").apply()
        `when`(queues.current()).thenReturn(queueInfo("Q", version = 2))

        MediaManager.playFromQueue(future, songs("a", "b"), 1)
        runThreads()

        verify(queues, never()).start(anything(), anyList())
        verify(database.dao(QueueDao::class.java)).replaceAll(eq("Q"), anyList())
        assertEquals(listOf("set a,b @1 0", "play"), events)
        assertEquals("Q", MediaManager.shownQueueId)
    }

    @Test
    fun aTapInsideTheQueuePageGivesThePlayerOnlyThePlayableSongs() {
        // Offline, b isn't downloaded: the player gets a and c, the queue table keeps all three
        mapping.`when`<List<Child>> { MappingUtil.playable(anyList()) }.thenAnswer { invocation ->
            invocation.getArgument<List<Child>>(0).filter { it.id != "b" }
        }
        prefs.edit().putString("current_queue_id", "Q").apply()
        `when`(queues.current()).thenReturn(queueInfo("Q"))

        MediaManager.playFromQueue(future, songs("a", "b", "c"), 2)
        runThreads()

        assertEquals(listOf("set a,c @1 0", "play"), events)
        verify(database.dao(QueueDao::class.java)).replaceAll(eq("Q"), matching<List<Queue>> { it.size == 3 })
    }

    @Test
    fun startsAndSwitchesFromTheUiAreTimed() {
        val clock = MediaManager.clock
        try {
            MediaManager.clock = java.util.function.LongSupplier { 77 }
            MediaManager.lastStartedAt = 0
            MediaManager.startQueue(future, songs("a"), 0, album)
            assertEquals(77L, MediaManager.lastStartedAt)

            MediaManager.clock = java.util.function.LongSupplier { 88 }
            MediaManager.switchQueue(future, "T")
            assertEquals(88L, MediaManager.lastStartedAt)

            MediaManager.clock = java.util.function.LongSupplier { 99 }
            MediaManager.playFromQueue(future, songs("a"), 0)
            assertEquals(99L, MediaManager.lastStartedAt)
        } finally {
            MediaManager.clock = clock
        }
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
    fun continuousPlayAsksForSimilarSongsAfterAnAlbum() {
        `when`(queues.current()).thenReturn(queueInfo("A").apply { sourceType = QueueSource.Type.ALBUM.name })

        MediaManager.continuousPlay(item("last"), mock(androidx.media3.common.Player::class.java))
        runThreads()

        assertEquals(listOf("last"), mixRequests)
    }

    @Test
    fun continuousPlayAddsNothingToASmartPlaylistsQueue() {
        // A generator's queue holds what its rules match, and nothing else
        `when`(queues.current()).thenReturn(queueInfo("G").apply { sourceType = QueueSource.Type.GENERATOR.name })

        MediaManager.continuousPlay(item("last"), mock(androidx.media3.common.Player::class.java))
        runThreads()

        assertTrue(mixRequests.isEmpty())
    }

    @Test
    fun scrobbleThresholdIsHalfTheTrackOrFourMinutes() {
        assertEquals(false, MediaManager.meetsScrobbleThreshold(25_000, 30_000))
        assertEquals(false, MediaManager.meetsScrobbleThreshold(59_000, 120_000))
        assertEquals(true, MediaManager.meetsScrobbleThreshold(60_000, 120_000))
        assertEquals(true, MediaManager.meetsScrobbleThreshold(240_000, 3_600_000))
        assertEquals(false, MediaManager.meetsScrobbleThreshold(239_999, 3_600_000))
    }

    @Test
    fun startingAGeneratorQueueWithShuffleTurnsShuffleOn() {
        isPlaying = false
        `when`(queues.makeCurrent("G")).thenReturn(queueInfo("G", song = "a"))
        stored("G", "a", "b")

        MediaManager.startGeneratorQueue(future, "G", true)
        runThreads()

        // It plays even from a paused player: the user asked to play it
        assertEquals(listOf("set a,b @0 0", "play", "shuffle true"), events.filter { it != "repeat 0" && it != "shuffle false" })
        assertTrue(events.indexOf("shuffle true") > events.indexOf("set a,b @0 0"))
    }

    @Test
    fun startingAGeneratorQueueWithoutShuffleKeepsItsModes() {
        `when`(queues.makeCurrent("G")).thenReturn(queueInfo("G", song = "a"))
        stored("G", "a")

        MediaManager.startGeneratorQueue(future, "G", false)
        runThreads()

        assertFalse(events.contains("shuffle true"))
        assertTrue(events.contains("play"))
    }
}
