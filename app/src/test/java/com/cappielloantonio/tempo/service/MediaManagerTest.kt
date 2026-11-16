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
import com.cappielloantonio.tempo.testing.FakeMediaBrowser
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
import org.mockito.MockedStatic
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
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

    // The player behind the browser (testing/FakeMediaBrowser); its songs are music items
    private val fake = FakeMediaBrowser(::item)

    // What reached the browser, in order: "add <ids>", "set <ids>", "release"
    private val events get() = fake.events
    private var released: Boolean
        get() = !fake.connected
        set(value) { fake.connected = !value }

    // The player's queue length; see usePlayingQueue for the tests where it follows [playing]
    private var queueSize: Int?
        get() = fake.itemCount
        set(value) { fake.itemCount = value }

    private lateinit var app: MockedStatic<App>
    private lateinit var prefs: FakePreferences
    // The app's song and artist repositories (AppContainer), mocks the mix code is checked against
    private val songs = mock(SongRepository::class.java)

    // What the mix code asked the song repositories for; each test answers them itself
    private val genreAnswers = mutableListOf<Pair<String, SongRepository.SimilarSongsCallback>>()
    private val mixRequests = mutableListOf<String>()

    // What the mix code asked AudioMuse for (seed id, count, answer); each test answers them itself
    private val sonic = mock(com.cappielloantonio.tempo.sonic.SonicRepository::class.java)
    private val sonicAsks = mutableListOf<Triple<String, Int, com.cappielloantonio.tempo.sonic.SonicAnswer>>()

    private val artists = mock(ArtistRepository::class.java)

    // What the mix code asked the artist repositories for; each test answers them itself
    private val artistMixes = mutableListOf<ArtistRepository.ArtistMixCallbacks>()

    // The player's queue by media id, for the mix tests (see usePlayingQueue)
    private val playing get() = fake.playing

    private val browser: MediaBrowser get() = fake.browser
    private val future: ListenableFuture<MediaBrowser> get() = fake.future
    private lateinit var queues: QueueManager

    // The player's state, as the browser reports it
    private var nowPlaying: MediaItem?
        get() = fake.nowPlaying
        set(value) { fake.nowPlaying = value }
    private var position: Long
        get() = fake.position
        set(value) { fake.position = value }
    private var shuffleOn: Boolean
        get() = fake.shuffleOn
        set(value) { fake.shuffleOn = value }
    private var timeline: Timeline
        get() = fake.timeline
        set(value) { fake.timeline = value }
    private var isPlaying: Boolean
        get() = fake.isPlaying
        set(value) { fake.isPlaying = value }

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

        // Three songs on the player unless a test says otherwise; the custom command checks the
        // shuffle order goes with the songs on the player
        queueSize = 3
        fake.onCustomCommand = { command, args ->
            if (command.customAction == Constants.CUSTOM_COMMAND_SET_SHUFFLE_ORDER) {
                events.add("order " + args.getIntArray(Constants.SHUFFLE_ORDER)!!.joinToString(","))
                assertEquals(playing, args.getStringArrayList(Constants.SHUFFLE_ORDER_IDS))
            }
        }

        queues = mock(QueueManager::class.java)
        `when`(queues.prepareStart(anything())).thenAnswer { QueueManager.Started(QueueInfo("m"), false) }
        positions.clear()
        `when`(queues.position(anyString(), anyString())).thenAnswer { positions[it.getArgument<String>(0) to it.getArgument<String>(1)] ?: 0L }
        MediaManager.queueManager = queues
        MediaManager.shownQueueId = null
        MediaManager.shownVersion = 0

        // startMix marks the mix in the preferences; the rating filter reads them
        app = mockStatic(App::class.java)
        prefs = FakePreferences.installOn(app)
        app.`when`<Context> { App.getContext() }.thenReturn(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        songs.let { repository ->
            doAnswer {
                genreAnswers.add(it.getArgument<String>(0) to it.getArgument(2))
                null
            }.`when`(repository).getGenreMix(anyString(), anyInt(), any())
        }
        doAnswer {
            sonicAsks.add(Triple(it.getArgument<String>(0), it.getArgument(1), it.getArgument(2)))
            mixRequests.add(it.getArgument<String>(0))
            null
        }.`when`(sonic).similarTracks(anyString(), anyInt(), anything())
        artists.let { repository ->
            doAnswer {
                artistMixes.add(it.getArgument(1))
                null
            }.`when`(repository).getArtistMix(any(), any())
        }
        com.cappielloantonio.tempo.AppContainer.install(object : com.cappielloantonio.tempo.AppContainer() {
            override fun songs() = this@MediaManagerTest.songs
            override fun artists() = this@MediaManagerTest.artists
            override fun sonic() = this@MediaManagerTest.sonic
        })
    }

    @After
    fun tearDown() {
        MediaManager.browserConnector = originalConnector
        MediaManager.browserClosed(future)
        MediaManager.queueManager = null
        MediaManager.shownQueueId = null
        MediaManager.shownVersion = 0
        com.cappielloantonio.tempo.AppContainer.install(null)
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

    private val positions = HashMap<Pair<String, String>, Long>()

    private fun queueInfo(id: String, song: String? = null, positionMs: Long = 0, shuffle: Boolean = false, repeatMode: Int = 0, order: String? = null, version: Long = 0) =
        QueueInfo(id).apply {
            currentSongId = song
            // Where its song was left, as the queue rules answer it (queue_resume)
            if (song != null) positions[id to song] = positionMs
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
        queueSize = null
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

    private class MixOutcome {
        var started = 0
        var empty = 0
        var unavailable = 0
    }

    private fun startInstantMix(count: Int = 20) = MixOutcome().also { o ->
        MediaManager.startInstantMix(future, Child(id = "seed"), count, { o.started++ }, { o.empty++ }, { o.unavailable++ })
        runThreads()
    }

    @Test
    fun anInstantMixPlaysTheSeedThenTheAnswerOnce() {
        usePlayingQueue()
        val outcome = startInstantMix()
        assertEquals("seed" to 20, sonicAsks.single().let { it.first to it.second })
        sonicAsks.single().third.onSongs(songs("b", "c"))
        runThreads()

        assertEquals(listOf("set seed @0 0", "play", "insert 1 b,c"), events)
        assertEquals(1, outcome.started)
        assertEquals(0, outcome.empty + outcome.unavailable)
    }

    @Test
    fun nothingPlaysBeforeTheAnswer() {
        usePlayingQueue()
        val outcome = startInstantMix()

        assertEquals(emptyList<String>(), events)
        assertEquals(0, outcome.started)
    }

    @Test
    fun anUnavailableMixPlaysNothing() {
        usePlayingQueue()
        val outcome = startInstantMix()
        sonicAsks.single().third.onUnavailable()
        runThreads()

        assertEquals(emptyList<String>(), events)
        assertEquals(1, outcome.unavailable)
        assertEquals(0, outcome.empty + outcome.started)
    }

    @Test
    fun aSongMixWithNothingSimilarSaysSoAndPlaysNothing() {
        usePlayingQueue()
        val outcome = startInstantMix()
        sonicAsks.single().third.onSongs(emptyList())
        runThreads()

        assertEquals(emptyList<String>(), events)
        assertEquals(1, outcome.empty)
        assertEquals(0, outcome.unavailable + outcome.started)
    }

    @Test
    fun aMixAllBelowTheMinimumRatingIsEmpty() {
        usePlayingQueue()
        prefs.edit().putInt("min_star_rating", 3).apply()
        val outcome = startInstantMix()
        sonicAsks.single().third.onSongs(listOf(rated("low", 1), rated("lower", 2)))
        runThreads()

        assertEquals(emptyList<String>(), events)
        assertEquals(1, outcome.empty)
        assertEquals(0, outcome.unavailable)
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

        MediaManager.startArtistMix(future, pageArtist, { started++ }, {}) {}
        verify(artists).getArtistMix(same(pageArtist), any())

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
        MediaManager.startArtistMix(future, pageArtist, {}, {}) {}
        MediaManager.startArtistMix(future, pageArtist, {}, {}) {}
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

        MediaManager.startArtistMix(future, pageArtist, {}, { empty++ }) {}
        artistMixes.single().onEmpty()
        runThreads()

        assertEquals(1, empty)
        assertTrue(events.isEmpty())
    }

    // ---- A mix answered after a rotation (2026-11-07): the tap's activity has released its browser ----

    /** The screen turned while the mix was being made: the old activity's browser released, the new one's open. */
    private fun rotate(): FakeMediaBrowser {
        val rotated = FakeMediaBrowser(::item)
        released = true
        MediaManager.browserClosed(future)
        MediaManager.browserOpened(rotated.future)
        return rotated
    }

    @Test
    fun anUnavailableArtistMixPlaysNothing() {
        usePlayingQueue()
        var unavailable = 0
        var empty = 0
        MediaManager.startArtistMix(future, pageArtist, {}, { empty++ }) { unavailable++ }
        artistMixes.single().onUnavailable()
        runThreads()

        assertEquals(emptyList<String>(), events)
        assertEquals(1, unavailable)
        assertEquals(0, empty)
    }

    @Test
    fun anArtistMixAnsweredAfterARotationPlaysThroughTheNewActivitysBrowser() {
        usePlayingQueue()
        val top = artistTracks("a1", "a2")
        MediaManager.startArtistMix(future, pageArtist, {}, {}) {}

        val rotated = rotate()
        try {
            val mix = artistMixes.single()
            mix.onFirst(top[0])
            runThreads()
            mix.onBackfill(top[0], listOf(top[1]))
            runThreads()

            assertEquals(listOf("set a1 @0 0", "play", "insert 1 a2"), rotated.events)
        } finally {
            MediaManager.browserClosed(rotated.future)
        }
    }

    @Test
    fun aSongMixAnsweredAfterARotationPlaysThroughTheNewActivitysBrowser() {
        usePlayingQueue()
        startInstantMix()

        val rotated = rotate()
        try {
            sonicAsks.single().third.onSongs(songs("b", "c"))
            runThreads()

            assertEquals(listOf("set seed @0 0", "play", "insert 1 b,c"), rotated.events)
        } finally {
            MediaManager.browserClosed(rotated.future)
        }
    }

    @Test
    fun aGenreMixAnsweredAfterARotationPlaysThroughTheNewActivitysBrowser() {
        usePlayingQueue()
        MediaManager.startGenreMix(future, "Rock", {}) {}

        val rotated = rotate()
        try {
            genreAnswers.single().second.onSongsAvailable(songs("a", "b"))
            runThreads()

            assertEquals(listOf("set a @0 0", "play", "insert 1 b"), rotated.events)
        } finally {
            MediaManager.browserClosed(rotated.future)
        }
    }

    @Test
    fun aShufflesLaterSongsAfterARotationFollowItsFirstOnTheNewActivitysBrowser() {
        // A genre or decade page's shuffle, and ArtistPlay: the first song at once, the rest when read
        usePlayingQueue()
        MediaManager.startMix(future, Child(id = "first"), QueueSource(QueueSource.Type.SONG_LIST, "rock", "Rock"))
        runThreads()

        val rotated = rotate().apply { playing.add("first") }
        try {
            MediaManager.addToMix(future, "first", songs("b", "c"))
            runThreads()

            assertEquals(listOf("insert 1 b,c"), rotated.events)
        } finally {
            MediaManager.browserClosed(rotated.future)
        }
    }

    @Test
    fun aQueueStartedThroughAReleasedBrowserGoesToTheOpenActivitysInstead() {
        // Any tap whose songs came after a rotation (a playlist's from the server, a search read)
        val rotated = rotate()
        try {
            MediaManager.startQueue(future, songs("a", "b"), 0, album)
            runThreads()

            assertTrue(rotated.events.toString(), rotated.events.contains("play"))
            assertTrue(rotated.events.toString(), rotated.events.any { it.startsWith("set a,b") })
        } finally {
            MediaManager.browserClosed(rotated.future)
        }
    }

    @Test
    fun aQueueStartedThroughAReleasedBrowserWithNoActivityOpenGoesThroughOneOfItsOwn() {
        // The app was left while the tap's songs were read: the tap still plays (one rule, code review 2026-11-07)
        val own = FakeMediaBrowser(::item)
        val connects = connectingCounted(own)
        released = true
        MediaManager.browserClosed(future)

        MediaManager.startQueue(future, songs("a"), 0, album)
        runThreads()

        assertEquals(1, connects.size)
        assertTrue(own.events.toString(), own.events.contains("play"))
        assertEquals("release", events.last())
    }

    @Test
    fun aClosedBrowserWhoseReleaseHasNotRunYetIsNotUsed() {
        // The activity stopped and queued its release just as the songs came: the commands would be dropped by it
        val connects = connectingCounted(FakeMediaBrowser(::item))
        val rotated = FakeMediaBrowser(::item)
        MediaManager.browserOpened(rotated.future)
        try {
            MediaManager.browserClosed(future)

            MediaManager.startQueue(future, songs("a"), 0, album)
            runThreads()

            assertTrue(events.toString(), events.isEmpty())
            assertTrue(rotated.events.toString(), rotated.events.contains("play"))
            assertTrue(connects.isEmpty())
        } finally {
            MediaManager.browserClosed(rotated.future)
        }
    }

    @Test
    fun aMixAnsweredWithNoActivityOpenConnectsABrowserOfItsOwnAndReleasesIt() {
        usePlayingQueue()
        val own = FakeMediaBrowser(::item)
        val connects = mutableListOf<Context>()
        MediaManager.browserConnector = java.util.function.Function { context -> connects += context; own.future }
        MediaManager.startArtistMix(future, pageArtist, {}, {}) {}
        // The app left the screen before the mix answered
        released = true
        MediaManager.browserClosed(future)

        artistMixes.single().onFirst(artistTracks("a1")[0])
        runThreads()

        assertEquals(1, connects.size)
        assertEquals(listOf("set a1 @0 0", "play"), own.events)
        // The release goes behind the commands (the static stub logs it on the first fake's list)
        assertEquals("release", events.last())
    }

    @Test
    fun aMixAnsweredBeforeAnyRotationStaysOnItsOwnBrowser() {
        usePlayingQueue()
        val connects = connectingCounted()
        val other = FakeMediaBrowser(::item)
        // Another activity's browser is the open one, but the tap's is still connected
        MediaManager.browserOpened(other.future)
        try {
            MediaManager.startArtistMix(future, pageArtist, {}, {}) {}
            artistMixes.single().onFirst(artistTracks("a1")[0])
            runThreads()

            assertEquals(listOf("set a1 @0 0", "play"), events)
            assertTrue(other.events.isEmpty())
            assertTrue(connects.isEmpty())
        } finally {
            MediaManager.browserClosed(other.future)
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
    fun aCommandForABrowserReleasedEarlierGoesThroughABrowserOfItsOwn() {
        // Was dropped; one rule since the code review of 2026-11-07: an action still happens
        val own = FakeMediaBrowser(::item)
        val connects = connectingCounted(own)
        MediaManager.release(future)
        runThreads()

        MediaManager.enqueue(future, songs("a"), false)
        runThreads()

        assertEquals(1, connects.size)
        assertEquals(listOf("add a"), own.events)
    }

    @Test
    fun aRowRemovedFromTheShownQueueLeavesThePlayer() {
        MediaManager.shownQueueId = "Q"
        prefs.edit().putString("current_queue_id", "Q").apply()
        onThePlayer("a", "b", "c")
        `when`(browser.currentMediaItemIndex).thenReturn(0)
        val rows = songs("a", "b", "c").toMutableList()

        MediaManager.remove(future, rows, 2)
        runThreads()

        verify(browser).removeMediaItem(2)
        assertEquals(listOf("a", "b"), rows.map { it.id })
        verify(database.dao(QueueDao::class.java)).removeAt("Q", 2, "c")
    }

    @Test
    fun aDragMovesOneSongInThePlayerAndTheTable() {
        MediaManager.shownQueueId = "Q"
        prefs.edit().putString("current_queue_id", "Q").apply()

        onThePlayer("a", "b", "c")

        // The page has already moved it in its list
        MediaManager.swap(future, songs("b", "c", "a"), 0, 2)
        runThreads()

        verify(browser).moveMediaItem(0, 2)
        verify(database.dao(QueueDao::class.java)).move("Q", 0, 2, "a")
    }

    /** The player holds these songs (by id), in this order. */
    private fun onThePlayer(vararg ids: String) {
        queueSize = null
        playing.clear()
        playing.addAll(ids)
    }

    // ---- v1 review PB-2: offline the player holds only some of the page's rows ---------------------

    /** Offline, an album queue of 6 songs with a, d and f downloaded: the player holds only those. */
    private fun offlineAlbum(): MutableList<Child> {
        MediaManager.shownQueueId = "Q"
        prefs.edit().putString("current_queue_id", "Q").apply()
        onThePlayer("a", "d", "f")
        return songs("a", "b", "c", "d", "e", "f").toMutableList()
    }

    @Test
    fun removingARowThatIsntOnThePlayerLeavesThePlayerAlone() {
        // Swiping row 2 (c) used to remove the player's item 2 (f): a song the user kept
        val rows = offlineAlbum()
        fake.currentIndex = 0

        MediaManager.remove(future, rows, 2)
        runThreads()

        verify(browser, org.mockito.Mockito.never()).removeMediaItem(anyInt())
        assertEquals(listOf("a", "b", "d", "e", "f"), rows.map { it.id })
        verify(database.dao(QueueDao::class.java)).removeAt("Q", 2, "c")
    }

    @Test
    fun removingARowOnThePlayerRemovesThatSong() {
        val rows = offlineAlbum()
        fake.currentIndex = 0

        MediaManager.remove(future, rows, 5)
        runThreads()

        verify(browser).removeMediaItem(2)
        assertEquals(listOf("a", "b", "c", "d", "e"), rows.map { it.id })
    }

    @Test
    fun thePlayingSongIsFoundByIdAndStays() {
        // d plays (the player's item 1); row 1 (b) is not it, row 3 is
        val rows = offlineAlbum()
        fake.currentIndex = 1

        MediaManager.remove(future, rows, 3)
        runThreads()

        verify(browser, org.mockito.Mockito.never()).removeMediaItem(anyInt())
        assertEquals(6, rows.size)
    }

    // PB-11: the playing song's row could be swiped, then sprang back with no word why
    @Test
    fun onlyThePlayingSongsRowCantBeSwipedAway() {
        val rows = offlineAlbum()
        fake.currentIndex = 1

        assertEquals(false, MediaManager.removable(browser, rows, 3))
        assertEquals(true, MediaManager.removable(browser, rows, 1))
        assertEquals(true, MediaManager.removable(browser, rows, 0))
    }

    @Test
    fun aDragMovesTheSongAmongTheSongsOnThePlayer() {
        // f dragged from row 5 to row 1: on the player it goes from 2 to 1 (before d)
        offlineAlbum()

        MediaManager.swap(future, songs("a", "f", "b", "c", "d", "e"), 5, 1)
        runThreads()

        verify(browser).moveMediaItem(2, 1)
        verify(database.dao(QueueDao::class.java)).move("Q", 5, 1, "f")
    }

    @Test
    fun aDragOfARowThatIsntOnThePlayerOnlyMovesTheRow() {
        offlineAlbum()

        MediaManager.swap(future, songs("a", "c", "b", "d", "e", "f"), 2, 1)
        runThreads()

        verify(browser, org.mockito.Mockito.never()).moveMediaItem(anyInt(), anyInt())
        verify(database.dao(QueueDao::class.java)).move("Q", 2, 1, "c")
    }

    @Test
    fun aDragPastSongsNotOnThePlayerKeepsThePlayersOrder() {
        // a dragged past b and c: still before d on the player, nothing to move there
        offlineAlbum()

        MediaManager.swap(future, songs("b", "c", "a", "d", "e", "f"), 0, 2)
        runThreads()

        verify(browser, org.mockito.Mockito.never()).moveMediaItem(anyInt(), anyInt())
    }

    @Test
    fun aSongTwiceInTheQueueIsMatchedByItsOccurrence() {
        MediaManager.shownQueueId = "Q"
        prefs.edit().putString("current_queue_id", "Q").apply()
        onThePlayer("x", "a", "x")
        fake.currentIndex = 0
        val rows = songs("x", "b", "a", "x").toMutableList()

        MediaManager.remove(future, rows, 3)
        runThreads()

        verify(browser).removeMediaItem(2)
    }

    @Test
    fun theShuffleButtonRebuildsThePlayersTailFromTheShuffledRowsOnIt() {
        // a plays; the page shuffled rows 1-5 to f, b, e, d, c
        offlineAlbum()
        fake.currentIndex = 0
        val rows = songs("a", "f", "b", "e", "d", "c").toMutableList()

        MediaManager.shuffle(future, rows, 1, 5)
        runThreads()

        verify(browser).removeMediaItems(1, 3)
        assertEquals("add f,d", events.last())
    }

    @Test
    fun theRowOfThePlayingSongIsFoundById() {
        offlineAlbum()
        fake.currentIndex = 1

        assertEquals(3, MediaManager.playingRow(browser, songs("a", "b", "c", "d", "e", "f")))
        fake.currentIndex = -1
        assertEquals(-1, MediaManager.playingRow(browser, songs("a", "b", "c", "d", "e", "f")))
    }

    @Test
    fun theSecondCopyOfASongQueuedTwiceIsFoundAsPlaying() {
        MediaManager.shownQueueId = "Q"
        prefs.edit().putString("current_queue_id", "Q").apply()
        onThePlayer("x", "a", "x")
        fake.currentIndex = 2
        val rows = songs("x", "b", "a", "x")

        assertEquals(3, MediaManager.playingRow(browser, rows))
        assertEquals(true, MediaManager.removable(browser, rows, 0))
        assertEquals(false, MediaManager.removable(browser, rows, 3))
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
        verify(database.dao(QueueDao::class.java), org.mockito.Mockito.never()).move(anyString(), anyInt(), anyInt(), anyString())
        verify(database.dao(QueueDao::class.java), org.mockito.Mockito.never()).removeAt(anyString(), anyInt(), anyString())
    }

    @Test
    fun songsAreAddedAtTheEndOfTheQueueAndInTheQueueTable() {
        queueSize = 5
        prefs.edit().putString("current_queue_id", "Q").apply()

        `when`(database.dao(QueueDao::class.java).count("Q")).thenReturn(5)

        MediaManager.enqueue(future, songs("x"), false)
        runThreads()

        assertEquals(listOf("add x"), events)
        // Only the new song is written, after the five already queued (PB-2)
        verify(database.dao(QueueDao::class.java)).insertAt(eq("Q"), eq(5), anyList())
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
        `when`(database.dao(QueueDao::class.java).getLastPlayed("Q")).thenReturn(com.cappielloantonio.tempo.model.QueueResume("Q", "c", 1, 900))
        positions["Q" to "c"] = 900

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
        order.verify(queues).prepareStart(equal(album))
        assertEquals("m", MediaManager.shownQueueId)
    }

    @Test
    fun aStartHandsTheSongsToThePlayerBeforeStoringThem() {
        // PB-1: the player's half is on its way to the main thread before the store begins
        var postedBeforeStore = -1
        doAnswer {
            postedBeforeStore = main.size
            null
        }.`when`(queues).commitStart(anything(), anyList())

        MediaManager.startQueue(future, songs("a", "b"), 0, album)
        runThreads()

        assertEquals(1, postedBeforeStore)
        assertEquals(listOf("set a,b @0 0", "play"), events)
        verify(queues).commitStart(anything(), matching<List<Child>> { it.map { song -> song.id } == listOf("a", "b") })
    }

    @Test
    fun aStartPlaysTheChosenSong() {
        MediaManager.startQueue(future, songs("a", "b", "c"), 1, album)
        runThreads()

        assertEquals(listOf("set a,b,c @1 0", "play"), events)
    }

    @Test
    fun aReusedQueueBringsBackItsModes() {
        `when`(queues.prepareStart(anything())).thenReturn(QueueManager.Started(queueInfo("m", shuffle = true, repeatMode = 2), true))
        MediaManager.startQueue(future, songs("a"), 0, album)
        runThreads()
        assertTrue(events.containsAll(listOf("shuffle true", "repeat 2")))

        events.clear()
        `when`(queues.prepareStart(anything())).thenReturn(QueueManager.Started(queueInfo("n", shuffle = true, repeatMode = 2), false))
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

    /** Counts the browsers of its own MediaManager connects; [to] is the one they get (a fresh one once [future] is closed). */
    private fun connectingCounted(to: FakeMediaBrowser = fake): MutableList<Context> {
        val connects = mutableListOf<Context>()
        MediaManager.browserConnector = java.util.function.Function { context -> connects += context; to.future }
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
        // A browser of its own is a new one: the closed activity's is never used again
        val own = FakeMediaBrowser(::item)
        val connects = connectingCounted(own)
        `when`(queues.makeCurrent("G")).thenReturn(queueInfo("G", song = "a"))
        stored("G", "a")
        MediaManager.browserOpened(future)

        MediaManager.startGeneratorQueue(androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>(), "G", false)
        MediaManager.browserClosed(future)
        runThreads()

        assertEquals(1, connects.size)
        assertTrue(own.events.toString(), own.events.contains("play"))
    }

    @Test
    fun anActivityClosingForgetsOnlyItsOwnBrowser() {
        val connects = connectingCounted(FakeMediaBrowser(::item))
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
        `when`(queues.prepareStart(anything())).thenReturn(QueueManager.Started(queueInfo("A"), false))
        `when`(queues.makeCurrent("B")).thenReturn(queueInfo("B", song = "b1"))
        stored("B", "b1")

        MediaManager.startQueue(future, songs("a1", "a2"), 0, album)
        MediaManager.switchQueue(future, "B")
        runThreads()

        assertEquals("set b1 @0 0", events.last { it.startsWith("set") })
        val order = inOrder(queues)
        order.verify(queues).prepareStart(equal(album))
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

    // PB-12: between a switch and the player getting the new songs, the player still plays the old
    // queue's; a song both queues hold must not have the old one's position saved under the new one
    @Test
    fun aSaveBeforeTheSwitchReachesThePlayerIsDropped() {
        MediaManager.shownQueueId = "B"
        nowPlaying = MediaManager.forQueue("A", listOf(item("shared"))).single()

        MediaManager.saveQueueState(browser)
        runThreads()

        verify(queues, never()).saveState(anyString(), anything())
    }

    @Test
    fun aSongOfTheShownQueueIsSaved() {
        MediaManager.shownQueueId = "B"
        nowPlaying = MediaManager.forQueue("B", listOf(item("shared"))).single()

        MediaManager.saveQueueState(browser)
        runThreads()

        verify(queues).saveState(equal("B"), matching { it.currentSongId == "shared" })
    }

    @Test
    fun theSongsASwitchPutsOnThePlayerNameTheirQueue() {
        `when`(queues.makeCurrent("N")).thenReturn(queueInfo("N"))
        stored("N", "n1", "n2")
        var sent: List<MediaItem> = emptyList()

        MediaManager.switchQueue(future, "N")
        runThreads()

        verify(browser).setMediaItems(matching<List<MediaItem>> { sent = it; true }, anyInt(), anyLong())
        assertEquals(listOf("N", "N"), sent.map { MediaManager.queueOf(it) })
        assertEquals("the song's own extras stay", listOf(Constants.MEDIA_TYPE_MUSIC, Constants.MEDIA_TYPE_MUSIC),
            sent.map { it.mediaMetadata.extras!!.getString("type") })
    }

    // A song added later and then played is still the old queue's once a switch is under way
    @Test
    fun songsAddedToThePlayerTakeTheQueueOfTheSongPlaying() {
        MediaManager.shownQueueId = "B"
        nowPlaying = MediaManager.forQueue("A", listOf(item("a1"))).single()

        val added = MediaManager.forQueueOn(browser, listOf(item("x")))

        assertEquals(listOf("A"), added.map { MediaManager.queueOf(it) })
    }

    @Test
    fun songsAddedBesideAnUnmarkedSongTakeTheShownQueue() {
        MediaManager.shownQueueId = "B"
        nowPlaying = item("a1")

        val added = MediaManager.forQueueOn(browser, listOf(item("x")))

        assertEquals(listOf("B"), added.map { MediaManager.queueOf(it) })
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
        order.verify(database.dao(QueueDao::class.java)).insertAt(eq("M"), anyInt(), anyList())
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
    fun aLastPlayedMarkGoesToTheShownQueue() {
        // The position goes with the queue's state (saveQueueState), to the shown queue too
        MediaManager.shownQueueId = "S"
        prefs.edit().putString("current_queue_id", "T").apply()

        MediaManager.setLastPlayedTimestamp(item("x"))

        verify(database.dao(QueueDao::class.java)).setLastPlay(eq("S"), eq("x"), anyLong())
    }

    @Test
    fun withNoShownQueueNoLastPlayedMarkIsWritten() {
        prefs.edit().putString("current_queue_id", "T").apply()

        MediaManager.setLastPlayedTimestamp(item("x"))

        verify(database.dao(QueueDao::class.java), never()).setLastPlay(anyString(), anyString(), anyLong())
    }

    @Test
    fun aTapInsideTheQueuePageMakesNoNewQueue() {
        prefs.edit().putString("current_queue_id", "Q").apply()
        `when`(queues.current()).thenReturn(queueInfo("Q", version = 2))

        MediaManager.playFromQueue(future, songs("a", "b"), 1)
        runThreads()

        verify(queues, never()).prepareStart(anything())
        verify(database.dao(QueueDao::class.java)).replaceAllFresh(eq("Q"), anyList())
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
        verify(database.dao(QueueDao::class.java)).replaceAllFresh(eq("Q"), matching<List<Queue>> { it.size == 3 })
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
        assertEquals(10, sonicAsks.single().second)
    }

    @Test
    fun continuousPlayAddsNothingWhenAudioMuseIsUnavailable() {
        `when`(queues.current()).thenReturn(queueInfo("A").apply { sourceType = QueueSource.Type.ALBUM.name })
        val player = mock(androidx.media3.common.Player::class.java)

        MediaManager.continuousPlay(item("last"), player)
        runThreads()
        sonicAsks.single().third.onUnavailable()
        runThreads()

        verify(player, never()).addMediaItems(anyInt(), anyList())
        // Marked as just asked, so the next song doesn't ask again at once
        assertFalse(com.cappielloantonio.tempo.util.Preferences.isInstantMixUsable())
    }

    @Test
    fun continuousPlayAddsNothingToASmartPlaylistsQueue() {
        // A generator's queue holds what its rules match, and nothing else
        `when`(queues.current()).thenReturn(queueInfo("G").apply { sourceType = QueueSource.Type.GENERATOR.name })

        MediaManager.continuousPlay(item("last"), mock(androidx.media3.common.Player::class.java))
        runThreads()

        assertTrue(mixRequests.isEmpty())
    }

    // Y8: a restore puts the songs on the player before their stored order or repeat mode arrive,
    // so for a moment the song resumed can look like the last one to play
    @Test
    fun aMixAskedForWhileAQueueRestoresStaysOutOfIt() {
        `when`(queues.current()).thenReturn(queueInfo("A").apply { sourceType = QueueSource.Type.ALBUM.name })
        val player = shuffledPlayer(current = 1, order = intArrayOf(0, 2, 1))

        MediaManager.continuousPlayIfQueueEnds(player)
        runThreads()

        // The stored order lands: two songs still follow this one
        `when`(player.currentTimeline).thenReturn(TestTimeline(3, intArrayOf(1, 2, 0)))
        `when`(player.nextMediaItemIndex).thenReturn(2)
        sonicAsks.single().third.onSongs(songs("m1", "m2"))
        runThreads()

        verify(player, never()).addMediaItems(anyInt(), anyList())
    }

    @Test
    fun aMixAtARealEndGoesAfterEverySong() {
        `when`(queues.current()).thenReturn(queueInfo("A").apply { sourceType = QueueSource.Type.ALBUM.name })
        val player = shuffledPlayer(current = 1, order = intArrayOf(0, 2, 1))

        MediaManager.continuousPlayIfQueueEnds(player)
        runThreads()
        sonicAsks.single().third.onSongs(songs("m1", "m2"))
        runThreads()

        verify(player).addMediaItems(eq(3), anyList())
    }

    // The player scatters added songs through a shuffle: most landed before the song that was the
    // last to play, so they never played and the queue still ended there
    @Test
    fun aMixAtTheEndOfAShuffleIsWhatPlaysNext() {
        `when`(queues.current()).thenReturn(queueInfo("A").apply { sourceType = QueueSource.Type.ALBUM.name })
        val player = exoPlayerAtTheEnd(shuffle = true, before = TestTimeline(3, intArrayOf(0, 2, 1)), after = TestTimeline(5, intArrayOf(3, 0, 2, 4, 1)))

        MediaManager.continuousPlayIfQueueEnds(player)
        runThreads()
        sonicAsks.single().third.onSongs(songs("m1", "m2"))
        runThreads()

        val order = org.mockito.ArgumentCaptor.forClass(androidx.media3.exoplayer.source.ShuffleOrder::class.java)
        verify(player).setShuffleOrder(order.capture())
        val played = generateSequence(order.value.firstIndex) { order.value.getNextIndex(it) }
            .takeWhile { it != androidx.media3.common.C.INDEX_UNSET }.toList()
        assertEquals(listOf(0, 2, 1, 3, 4), played)
    }

    // "Mixes and shuffle skip songs under N★": Continuous Play's mix too
    @Test
    fun continuousPlayLeavesOutSongsBelowTheMinimumRating() {
        prefs.edit().putInt("min_star_rating", 3).apply()
        `when`(queues.current()).thenReturn(queueInfo("A").apply { sourceType = QueueSource.Type.ALBUM.name })
        val player = exoPlayerAtTheEnd(shuffle = false, before = TestTimeline(2), after = TestTimeline(4))

        MediaManager.continuousPlayIfQueueEnds(player)
        runThreads()
        sonicAsks.single().third.onSongs(listOf(rated("low", 1), rated("ok", 4), Child(id = "unrated")))
        runThreads()

        val added = org.mockito.ArgumentCaptor.forClass(List::class.java) as org.mockito.ArgumentCaptor<List<androidx.media3.common.MediaItem>>
        verify(player).addMediaItems(eq(2), added.capture())
        assertEquals(listOf("ok", "unrated"), added.value.map { it.mediaId })
    }

    @Test
    fun aMixWithoutShuffleLeavesTheShuffleOrderAlone() {
        `when`(queues.current()).thenReturn(queueInfo("A").apply { sourceType = QueueSource.Type.ALBUM.name })
        val player = exoPlayerAtTheEnd(shuffle = false, before = TestTimeline(2), after = TestTimeline(4))

        MediaManager.continuousPlayIfQueueEnds(player)
        runThreads()
        sonicAsks.single().third.onSongs(songs("m1", "m2"))
        runThreads()

        verify(player).addMediaItems(eq(2), anyList())
        verify(player, never()).setShuffleOrder(any())
    }

    // The song at index 1 is the last to play
    private fun exoPlayerAtTheEnd(shuffle: Boolean, before: Timeline, after: Timeline) = mock(androidx.media3.exoplayer.ExoPlayer::class.java).also {
        var timeline = before
        doAnswer { timeline }.`when`(it).currentTimeline
        doAnswer { timeline = after; null }.`when`(it).addMediaItems(anyInt(), anyList())
        `when`(it.currentMediaItemIndex).thenReturn(1)
        `when`(it.currentMediaItem).thenReturn(item("s1"))
        `when`(it.shuffleModeEnabled).thenReturn(shuffle)
        `when`(it.repeatMode).thenReturn(androidx.media3.common.Player.REPEAT_MODE_OFF)
        `when`(it.mediaItemCount).thenReturn(before.windowCount)
    }

    private fun shuffledPlayer(current: Int, order: IntArray) = mock(androidx.media3.common.Player::class.java).also {
        `when`(it.currentTimeline).thenReturn(TestTimeline(3, order))
        `when`(it.currentMediaItemIndex).thenReturn(current)
        `when`(it.currentMediaItem).thenReturn(item("s$current"))
        `when`(it.shuffleModeEnabled).thenReturn(true)
        `when`(it.repeatMode).thenReturn(androidx.media3.common.Player.REPEAT_MODE_OFF)
        `when`(it.mediaItemCount).thenReturn(3)
        `when`(it.nextMediaItemIndex).thenReturn(androidx.media3.common.C.INDEX_UNSET)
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
