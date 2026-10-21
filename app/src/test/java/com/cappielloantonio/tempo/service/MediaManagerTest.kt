package com.cappielloantonio.tempo.service

import androidx.media3.common.MediaItem
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaController
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.database.dao.QueueDao
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.SongRepository
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.ArtistInfo2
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

    private lateinit var app: MockedStatic<App>
    private lateinit var prefs: FakePreferences
    private lateinit var songRepositories: MockedConstruction<SongRepository>

    // What the mix code asked the song repositories for; each test answers them itself
    private val similarAnswers = mutableListOf<SongRepository.SimilarSongsCallback>()
    private val genreAnswers = mutableListOf<Pair<String, SongRepository.SimilarSongsCallback>>()

    private lateinit var artistRepositories: MockedConstruction<ArtistRepository>

    // What the mix code asked the artist repositories for; each test answers them itself
    private val artistMixes = mutableListOf<ArtistRepository.ArtistMixCallbacks>()

    // The player's queue by media id, for the mix tests (see usePlayingQueue)
    private val playing = mutableListOf<String>()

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

        // startMix marks the mix in the preferences; the rating filter reads them
        app = mockStatic(App::class.java)
        prefs = FakePreferences.installOn(app)
        songRepositories = mockConstruction(SongRepository::class.java) { repository, _ ->
            doAnswer {
                similarAnswers.add(it.getArgument(2))
                null
            }.`when`(repository).getSimilarToTrack(any(Child::class.java), anyInt(), any())
            doAnswer {
                genreAnswers.add(it.getArgument<String>(0) to it.getArgument(2))
                null
            }.`when`(repository).getGenreMix(anyString(), anyInt(), any())
        }
        artistRepositories = mockConstruction(ArtistRepository::class.java) { repository, _ ->
            doAnswer {
                artistMixes.add(it.getArgument(3))
                null
            }.`when`(repository).getArtistMix(any(), any(), any(), any())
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
        songRepositories.close()
        artistRepositories.close()
        app.close()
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

    /** The browser's queue length follows [playing], as the mix code reads it back. */
    private fun usePlayingQueue() {
        `when`(browser.mediaItemCount).thenAnswer { playing.size }
    }

    private fun rated(id: String, rating: Int) = Child(id = id).apply { userRating = rating }

    @Test
    fun aMixPlaysItsFirstSongAtOnceAndAddsTheRestAfterIt() {
        usePlayingQueue()
        val first = Child(id = "first")

        MediaManager.startMix(future, first)
        runThreads()
        assertEquals(listOf("set first"), events)

        MediaManager.backfillMix(future, first, songs("b", "c")) { throw AssertionError("not empty") }
        runThreads()

        assertEquals(listOf("set first", "insert 1 b,c"), events)
        verify(browser).play()
    }

    @Test
    fun aBackfillAfterTheUserStartedSomethingElseIsDropped() {
        usePlayingQueue()
        val first = Child(id = "first")

        MediaManager.startMix(future, first)
        MediaManager.startQueue(future, Child(id = "other"))
        runThreads()
        MediaManager.backfillMix(future, first, songs("b")) {}
        runThreads()

        assertEquals(listOf("set first", "set other"), events)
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

        MediaManager.startMix(future, first)
        runThreads()
        MediaManager.backfillMix(future, first, listOf(rated("low", 1), rated("ok", 4), Child(id = "unrated"))) {}
        runThreads()

        assertEquals(listOf("set first", "insert 1 ok,unrated"), events)
    }

    @Test
    fun aSongMixStillPlaysTheSeedThenItsSimilarSongs() {
        usePlayingQueue()
        var empty = 0

        MediaManager.startInstantMix(future, Child(id = "seed"), 20) { empty++ }
        runThreads()
        similarAnswers.single().onSongsAvailable(songs("b", "c"))
        runThreads()

        assertEquals(listOf("set seed", "insert 1 b,c"), events)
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

        assertEquals(listOf("set seed"), events)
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

        assertEquals(listOf("set a", "insert 1 b,c"), events)
        assertEquals(1, started)
    }

    @Test
    fun aGenreMixSkipsAFirstSongBelowTheMinimumRating() {
        usePlayingQueue()
        prefs.edit().putInt("min_star_rating", 3).apply()

        MediaManager.startGenreMix(future, "Rock", {}) {}
        genreAnswers.single().second.onSongsAvailable(listOf(rated("low", 1), Child(id = "b"), Child(id = "c")))
        runThreads()

        assertEquals(listOf("set b", "insert 1 c"), events)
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
        val info = ArtistInfo2()

        MediaManager.startArtistMix(future, pageArtist, top, info, { started++ }) {}
        verify(artistRepositories.constructed()[0]).getArtistMix(same(pageArtist), same(top), same(info), any())

        val mix = artistMixes.single()
        mix.onFirst(top[0])
        runThreads()
        assertEquals(listOf("set a1"), events)
        assertEquals(1, started)

        mix.onBackfill(top[0], listOf(top[1]))
        runThreads()
        assertEquals(listOf("set a1", "insert 1 a2"), events)
    }

    @Test
    fun aSecondTapDoesNotDoubleTheMix() {
        usePlayingQueue()
        val tracks = artistTracks("a1", "a2", "a3")

        // Two quick taps: both mixes are answered before either reaches the player
        MediaManager.startArtistMix(future, pageArtist, tracks, ArtistInfo2(), {}) {}
        MediaManager.startArtistMix(future, pageArtist, tracks, ArtistInfo2(), {}) {}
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

        MediaManager.startArtistMix(future, pageArtist, null, null, {}) { empty++ }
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
        prefs.edit().putString("current_queue_id", "Q").apply()

        MediaManager.enqueue(future, songs("x"), false)
        runThreads()

        assertEquals(listOf("add x"), events)
        // The queue table is rewritten with the songs after the five already queued
        verify(database.dao(QueueDao::class.java)).replaceAll(eq("Q"), anyList())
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
