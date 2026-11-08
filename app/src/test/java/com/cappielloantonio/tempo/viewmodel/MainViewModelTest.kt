package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Observer
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.database.dao.QueueDao
import com.cappielloantonio.tempo.repository.QueueRepository
import com.cappielloantonio.tempo.repository.SystemRepository
import com.cappielloantonio.tempo.subsonic.Subsonic
import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Share
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.util.ServerAddressCheck
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class MainViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private lateinit var database: FakeDatabase
    private val systems = mock(SystemRepository::class.java)
    private lateinit var viewModel: MainViewModel

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        database = FakeDatabase()
        Preferences.setServerId("server")
        viewModel = MainViewModel(mock(Application::class.java), systems, QueueRepository())
    }

    @After
    fun tearDown() {
        database.close()
        app.close()
    }

    // Code review of fix/v1-migration-20: queued star changes wait for their own login (DATA-1), so a
    // login that comes back in the same activity has its changes sent; a rotation doesn't send again
    @Test
    fun theStarChangesAreReplayedOncePerLogin() {
        val favorites = database.dao(com.cappielloantonio.tempo.database.dao.FavoriteDao::class.java)
        fun replay(user: String) {
            Preferences.setUser(user)
            viewModel.replayQueuedFavoritesOnce()
            com.cappielloantonio.tempo.database.DatabaseWorker.read({ null }, null)
        }

        replay("ana")
        replay("ana")
        replay("bob")
        replay("ana")

        org.mockito.Mockito.verify(favorites, org.mockito.Mockito.times(2)).takeAll("server", "ana")
        org.mockito.Mockito.verify(favorites).takeAll("server", "bob")
    }

    @Test
    fun choosingALibraryTellsTheScreensOnDisplay() {
        assertNull(viewModel.activeMusicFolderId.value)

        viewModel.setActiveMusicFolderId("3")

        assertEquals("3", viewModel.activeMusicFolderId.value)
        assertEquals("3", Preferences.getActiveMusicFolderId())
    }

    @Test
    fun everyLibraryArrivesAsNull() {
        viewModel.setActiveMusicFolderId("3")

        viewModel.setActiveMusicFolderId(Preferences.MUSIC_FOLDER_ALL)

        assertNull(viewModel.activeMusicFolderId.value)
    }

    @Test
    fun theQueueIsLoadedWhenTheTableHasRows() {
        val queue = database.dao(QueueDao::class.java)
        store.edit().putString("current_queue_id", "Q").apply()

        val answers = mutableListOf<Boolean>()
        viewModel.isQueueLoaded { answers += it }
        `when`(queue.count("Q")).thenReturn(4)
        viewModel.isQueueLoaded { answers += it }

        assertEquals(listOf(false, true), answers)
    }

    @Test
    fun theLocalAddressIsProbedThroughItsOwnClient() {
        val local = mock(Subsonic::class.java)
        Preferences.setLocalAddress("http://192.168.1.2")
        app.`when`<Subsonic> { App.getSubsonicClientFor("http://192.168.1.2") }.thenReturn(local)
        val answer = SystemRepository.PingAnswer { }

        viewModel.probeLocalAddress(answer)

        verify(systems).probe(local, ServerAddressCheck.PROBE_TIMEOUT_MS, answer)
    }

    // The share loader's callbacks, answered when a test says so
    private val shareLoads = mutableListOf<Pair<String, java.util.function.Consumer<Share?>>>()

    private fun loadSharesByHand() {
        viewModel.shareLoader = MainViewModel.ShareLoader { id, onDone -> shareLoads += id to onDone }
    }

    @Test
    fun aShareThatLoadsDuringARotationReachesTheNewActivityOnce() {
        loadSharesByHand()
        val before = Observer<MainViewModel.ShareLinkAnswer?> { }
        viewModel.shareLinkAnswer.observeForever(before)
        viewModel.openShareLink("abc")
        // The old activity is gone, the new one isn't observing yet, when the server answers
        viewModel.shareLinkAnswer.removeObserver(before)
        shareLoads.single().second.accept(Share().apply { id = "abc" })

        val handled = mutableListOf<String?>()
        val after = Observer<MainViewModel.ShareLinkAnswer?> { answer ->
            if (answer != null) {
                viewModel.shareLinkHandled()
                handled += answer.share?.id
            }
        }
        viewModel.shareLinkAnswer.observeForever(after)

        assertEquals("abc", shareLoads.single().first)
        assertEquals(listOf<String?>("abc"), handled)
        // Handled: the next activity (another rotation) doesn't play it again
        viewModel.shareLinkAnswer.removeObserver(after)
        viewModel.shareLinkAnswer.observeForever(after)
        assertEquals(listOf<String?>("abc"), handled)
    }

    @Test
    fun anAnswerThatWaitedLongForTempoIsStale() {
        loadSharesByHand()
        var now = 1_000L
        viewModel.clock = java.util.function.LongSupplier { now }
        viewModel.openShareLink("abc")
        shareLoads.single().second.accept(Share())
        val answer = viewModel.shareLinkAnswer.value!!

        now += 1_000 // a rotation
        assertFalse(viewModel.isStale(answer))
        now += MainViewModel.SHARE_LINK_ANSWER_KEPT_MS // the user went elsewhere, and came back
        assertTrue(viewModel.isStale(answer))
    }

    @Test
    fun anAnswerForAnotherLoginIsDropped() {
        loadSharesByHand()
        Preferences.setUser("alice")
        viewModel.openShareLink("abc")

        Preferences.setUser("bob")
        shareLoads.single().second.accept(Share())

        assertNull(viewModel.shareLinkAnswer.value)
    }

    // ---- A Shares-section share that lists albums (getShares) ---------------------------------

    private fun album(id: String) = Child(id, isDir = true)

    private fun albumShare(vararg entries: Child) = Share().apply { id = "sh"; description = "Shared"; this.entries = entries.toList() }

    private fun FakeSubsonic.answerAlbum(id: String, vararg songs: String) =
        calls("getAlbum").single { it.arg<String>(0) == id }.reply { it.album = AlbumWithSongsID3().apply { this.songs = songs.map { song -> Child(song) } } }

    @Test
    fun anAlbumSharesAlbumsOpenWithTheUsersLoginInTheSharesOrder() {
        val server = FakeSubsonic(app)
        viewModel.openShare(albumShare(album("a1"), Child("loose"), album("a2")))

        assertEquals(listOf("a1", "a2"), server.calls("getAlbum").map { it.arg<String>(0) })
        assertNull("nothing until every album answered", viewModel.shareLinkAnswer.value)
        // Answered out of order
        server.answerAlbum("a2", "s3")
        server.answerAlbum("a1", "s1", "s2")

        val share = viewModel.shareLinkAnswer.value!!.share!!
        assertEquals(listOf("s1", "s2", "loose", "s3"), share.entries!!.map { it.id })
        assertEquals("sh", share.id)
        assertEquals("Shared", share.description)
    }

    @Test
    fun anAlbumThatCantBeHadIsLeftOut() {
        val server = FakeSubsonic(app)
        viewModel.openShare(albumShare(album("a1"), album("a2")))

        server.calls("getAlbum").single { it.arg<String>(0) == "a1" }.fail()
        server.answerAlbum("a2", "s3")

        assertEquals(listOf("s3"), viewModel.shareLinkAnswer.value!!.share!!.entries!!.map { it.id })
    }

    @Test
    fun anAlbumShareWithNothingToPlayIsAnAnswerWithoutAShare() {
        val server = FakeSubsonic(app)
        viewModel.openShare(albumShare(album("a1")))

        server.calls("getAlbum").single().fail()

        assertNull(viewModel.shareLinkAnswer.value!!.share)
    }

    // A second tap while it loaded started the queue twice, the player jumping back to the first song
    @Test
    fun aSecondTapWhileTheAlbumsLoadIsIgnored() {
        val server = FakeSubsonic(app)
        viewModel.openShare(albumShare(album("a1")))
        viewModel.openShare(albumShare(album("a1")))
        assertEquals(1, server.count("getAlbum"))

        server.answerAlbum("a1", "s1")
        viewModel.shareLinkHandled()
        viewModel.openShare(albumShare(album("a1")))

        assertEquals("tapped again once played", 2, server.count("getAlbum"))
    }

    @Test
    fun anAlbumShareAnsweredForAnotherLoginIsDropped() {
        val server = FakeSubsonic(app)
        Preferences.setUser("alice")
        viewModel.openShare(albumShare(album("a1")))

        Preferences.setUser("bob")
        server.answerAlbum("a1", "s1")

        assertNull(viewModel.shareLinkAnswer.value)
    }

    @Test
    fun aShareThatCouldNotBeOpenedIsAnAnswerWithoutAShare() {
        loadSharesByHand()
        viewModel.openShareLink("gone")

        shareLoads.single().second.accept(null)

        val answer = viewModel.shareLinkAnswer.value!!
        assertNull(answer.share)
    }
}
