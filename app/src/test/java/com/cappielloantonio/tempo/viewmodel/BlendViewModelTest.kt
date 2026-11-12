package com.cappielloantonio.tempo.viewmodel

import android.os.Looper
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.media3.session.MediaBrowser
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.AppContainer
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.sonic.BlendItem
import com.cappielloantonio.tempo.sonic.BlendSide
import com.cappielloantonio.tempo.sonic.BlendStore
import com.cappielloantonio.tempo.sonic.SonicBlend
import com.cappielloantonio.tempo.sonic.SonicCall
import com.cappielloantonio.tempo.sonic.SonicMatches
import com.cappielloantonio.tempo.sonic.SonicRepository
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SonicMatch
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.FreshProcess
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.AccountScope
import com.cappielloantonio.tempo.util.prefs.ServerPrefs
import com.google.common.util.concurrent.SettableFuture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.argThat
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.SQLiteMode

/** The Blend page's model (spec 2026-11-09 T5, plan 4): Make, its answer, and the picker's search. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class BlendViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var library: InMemoryLibrary
    private lateinit var store: ViewModelStore
    private lateinit var viewModel: BlendViewModel
    private val sonic = mock(SonicRepository::class.java)

    /** One Make the model asked for: the blend sent, its answer, and whether it was cancelled. */
    private class Asked(val blend: SonicBlend, val count: Int, val answer: SonicMatches) {
        var cancelled = false
    }

    private val asked = mutableListOf<Asked>()

    private val s1 = BlendItem(BlendItem.Kind.SONG, "s1", "Sliver Lane", "Ana")
    private val s2 = BlendItem(BlendItem.Kind.SONG, "s2", "Deep", "Sleepwave")
    private val a1 = BlendItem(BlendItem.Kind.ARTIST, "a1", "Ana")
    private val x9 = BlendItem(BlendItem.Kind.SONG, "x9", "Gone Tomorrow")

    @Before
    fun setUp() {
        FreshProcess.reset()
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        ServerPrefs.serverId = "server-a"
        ServerPrefs.user = "anna"
        library = InMemoryLibrary()
        library.seed {
            library(1)
            artist(ArtistRow(id = "a1", name = "Ana", sortName = "ana", libraryId = 1))
            album(AlbumRow(id = "al1", name = "First", libraryId = 1, albumArtistId = "a1", albumArtist = "Ana"))
            song(SongRow(id = "s1", albumId = "al1", title = "Sliver Lane", artist = "Ana", artistId = "a1", libraryId = 1))
            song(SongRow(id = "s2", albumId = "al1", title = "Deep", artist = "Sleepwave", libraryId = 1))
            song(SongRow(id = "s3", albumId = "al1", title = "Nocturne", artist = "Sleepwave", libraryId = 1))
        }
        doAnswer {
            val a = Asked(it.getArgument(0), it.getArgument(1), it.getArgument(2))
            asked += a
            SonicCall { a.cancelled = true }
        }.`when`(sonic).alchemy(anything(), anyInt(), anything())
        AppContainer.install(object : AppContainer() {
            override fun sonic() = this@BlendViewModelTest.sonic
        })
        store = ViewModelStore()
        viewModel = ViewModelProvider(store, ViewModelProvider.NewInstanceFactory())[BlendViewModel::class.java]
        idle()
    }

    @After
    fun tearDown() {
        store.clear()
        library.close()
        server.close()
        FreshProcess.reset()
    }

    private fun idle() {
        repeat(3) {
            library.idle()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anything(): T { org.mockito.ArgumentMatchers.any<T>(); return null as T }

    private fun matches(vararg ids: String) = ids.map { id -> SonicMatch().apply { entry = Child(id = id).apply { title = "Server $id" } } }

    private fun put(item: BlendItem, side: BlendSide = BlendSide.ADD) {
        BlendStore.put(item, side)
        idle()
    }

    private fun made(vararg ids: String) {
        viewModel.make()
        idle()
        asked.last().answer.onMatches(matches(*ids))
        idle()
    }

    private fun shownIds() = viewModel.songs.value!!.map { it.id }

    @Test
    fun makeSendsTheBlendWithoutWhatLeftTheLibrary() {
        put(s1); put(x9); put(a1, BlendSide.SUBTRACT)
        assertEquals(setOf(x9), viewModel.missing.value)

        viewModel.make()
        idle()

        assertEquals(1, asked.size)
        assertEquals(listOf(s1), asked[0].blend.add)
        assertEquals(listOf(a1), asked[0].blend.subtract)
        assertEquals(BlendViewModel.ALCHEMY_COUNT, asked[0].count)
        assertEquals(BlendStatus.MAKING, viewModel.status.value)
    }

    @Test
    fun makeIsRefusedWhenNoAddIsLeft() {
        put(x9)
        assertFalse(viewModel.canMake())
        viewModel.make()
        idle()
        assertTrue(asked.isEmpty())
        assertEquals(BlendStatus.EDITING, viewModel.status.value)
    }

    @Test
    fun theAnswerShowsAsSongsInItsOrder() {
        put(s2)
        made("s3", "x7", "s1")

        assertEquals(listOf("s3", "x7", "s1"), shownIds())
        // A synced song is the phone's own; an unsynced one keeps Navidrome's entry
        assertEquals("Nocturne", viewModel.songs.value!![0].title)
        assertEquals("Server x7", viewModel.songs.value!![1].title)
        assertEquals(BlendStatus.RESULTS, viewModel.status.value)
    }

    @Test
    fun anEmptyAnswerIsNoResults() {
        put(s1)
        made()
        assertEquals(BlendStatus.NO_RESULTS, viewModel.status.value)
        assertTrue(viewModel.songs.value!!.isEmpty())
    }

    @Test
    fun anUnavailableAnswerSaysSo() {
        put(s1)
        viewModel.make()
        idle()
        asked.last().answer.onUnavailable()
        idle()
        assertEquals(BlendStatus.UNAVAILABLE, viewModel.status.value)
    }

    @Test
    fun anAnswerBeforeAlchemyReturnsIsTaken() {
        // AudioMuse not offered: the repository answers before alchemy returns
        doAnswer {
            (it.getArgument(2) as SonicMatches).onUnavailable()
            SonicCall { }
        }.`when`(sonic).alchemy(anything(), anyInt(), anything())
        put(s1)
        viewModel.make()
        idle()
        assertEquals(BlendStatus.UNAVAILABLE, viewModel.status.value)
    }

    @Test
    fun aLateAnswerIsIgnored() {
        put(s1)
        viewModel.make()
        idle()
        viewModel.make()
        idle()
        assertTrue(asked[0].cancelled)

        asked[0].answer.onMatches(matches("s3"))
        idle()
        assertEquals(BlendStatus.MAKING, viewModel.status.value)
        assertTrue(viewModel.songs.value!!.isEmpty())
    }

    @Test
    fun cancelKeepsThePreviousResults() {
        put(s2)
        made("s1")
        viewModel.make()
        idle()
        viewModel.cancel()
        idle()

        assertTrue(asked[1].cancelled)
        assertEquals(BlendStatus.RESULTS, viewModel.status.value)
        assertEquals(listOf("s1"), shownIds())
        asked[1].answer.onMatches(matches("s3"))
        idle()
        assertEquals(listOf("s1"), shownIds())
    }

    @Test
    fun cancelWithNothingShownGoesBackToEditing() {
        put(s1)
        viewModel.make()
        idle()
        viewModel.cancel()
        assertEquals(BlendStatus.EDITING, viewModel.status.value)
    }

    @Test
    fun editingAfterResultsKeepsThemUntilTheNextMake() {
        put(s2); put(s1)
        made("s3")
        viewModel.remove(s1)
        viewModel.setTemperature(3.0)
        idle()

        assertEquals(BlendStatus.RESULTS, viewModel.status.value)
        assertEquals(listOf("s3"), shownIds())
        assertEquals(1, asked.size)
        assertEquals(SonicBlend(add = listOf(s2), temperature = 3.0), viewModel.blend.value)
    }

    @Test
    fun clearDropsTheBlendTheResultsAndTheCall() {
        put(s1)
        made("s3")
        viewModel.make()
        idle()
        viewModel.clear()
        idle()

        assertTrue(asked[1].cancelled)
        assertEquals(BlendStatus.EDITING, viewModel.status.value)
        assertTrue(viewModel.songs.value!!.isEmpty())
        assertTrue(viewModel.blend.value!!.isEmpty())
    }

    @Test
    fun theTemperatureSentIsTheBlends() {
        put(s1)
        viewModel.setTemperature(2.5)
        viewModel.make()
        idle()
        assertEquals(2.5, asked[0].blend.temperature, 0.0)
    }

    @Test
    fun playAllIsAnAlchemyQueueNamedAfterTheBlend() {
        put(s1); put(a1); put(s2, BlendSide.SUBTRACT)
        made("s3", "s1")

        val media = mockStatic(MediaManager::class.java)
        try {
            val browser = SettableFuture.create<MediaBrowser>()
            val ids = mutableSetOf<String?>()
            var started = 0
            viewModel.playAll({ browser }, false) { started++ }
            media.verify {
                MediaManager.startQueue(eq(browser), argThat<List<Child>> { songs -> songs.map { it.id } == listOf("s3", "s1") }, eq(0),
                    alchemy("Sliver Lane + Ana − Deep", ids))
            }
            assertEquals(1, started)

            viewModel.playTapped({ browser }, viewModel.shownSongs(), 1) {}
            media.verify {
                MediaManager.startQueue(eq(browser), argThat<List<Child>> { songs -> songs.map { it.id } == listOf("s3", "s1") }, eq(1),
                    alchemy("Sliver Lane + Ana − Deep", ids))
            }
            // One Make, one queue: the plays share its id
            assertEquals(1, ids.size)
            assertTrue(ids.single() != null)

            made("s1")
            viewModel.playAll({ browser }, false) {}
            media.verify {
                MediaManager.startQueue(eq(browser), argThat<List<Child>> { it.size == 1 }, eq(0), alchemy("Sliver Lane + Ana − Deep", ids))
            }
            // Another Make, another queue
            assertEquals(2, ids.size)
        } finally {
            media.close()
        }
    }

    @Test
    fun theQueueKeepsTheNameOfTheBlendThatWasSent() {
        put(s1)
        made("s3")
        put(a1)

        val media = mockStatic(MediaManager::class.java)
        try {
            val browser = SettableFuture.create<MediaBrowser>()
            viewModel.playAll({ browser }, true) {}
            media.verify {
                MediaManager.startQueue(eq(browser), argThat<List<Child>> { it.size == 1 }, eq(0),
                    alchemy("Sliver Lane", mutableSetOf()))
            }
        } finally {
            media.close()
        }
    }

    @Test
    fun anAccountSwitchDropsTheResultsAndTheCall() {
        put(s1)
        made("s3")
        viewModel.make()
        idle()

        ServerPrefs.user = "bob"
        AccountScope.switched()
        idle()

        assertTrue(asked[1].cancelled)
        assertEquals(BlendStatus.EDITING, viewModel.status.value)
        assertTrue(viewModel.songs.value!!.isEmpty())
        assertTrue(viewModel.blend.value!!.isEmpty())
        asked[1].answer.onMatches(matches("s2"))
        idle()
        assertTrue(viewModel.songs.value!!.isEmpty())
    }

    @Test
    fun anAccountSwitchToTheSameBlendStillDropsTheCall() {
        put(s1)
        viewModel.make()
        idle()
        // The other login happens to hold the same blend
        val json = com.cappielloantonio.tempo.util.prefs.UiPrefs.sonicBlend
        ServerPrefs.user = "bob"
        com.cappielloantonio.tempo.util.prefs.UiPrefs.sonicBlend = json
        AccountScope.switched()
        idle()

        assertTrue(asked[0].cancelled)
        assertEquals(BlendStatus.EDITING, viewModel.status.value)
    }

    // Review Focus 2: Make's local read answers on the main thread after the switch, before the page hears of it
    @Test
    fun aMakeReadAcrossAnAccountSwitchSendsNothing() {
        put(s1)
        library.holdReads()
        viewModel.make()
        // The read answers first, the switch's news of the blend after it
        library.runHeldRead(idle = false)
        ServerPrefs.user = "bob"
        AccountScope.switched()
        idle()

        assertTrue(asked.isEmpty())
    }

    @Test
    fun findListsArtistsThenSongs() {
        viewModel.find("ana")
        idle()
        assertEquals(listOf(BlendItem.Kind.ARTIST to "a1", BlendItem.Kind.SONG to "s1"), viewModel.found.value!!.map { it.kind to it.id })
        assertEquals(BlendItem(BlendItem.Kind.SONG, "s1", "Sliver Lane", "Ana"), viewModel.found.value!![1].copy(coverArt = null))
    }

    @Test
    fun findBlankIsEmptyAndTheLastFindWins() {
        viewModel.find("ana")
        idle()
        viewModel.find("  ")
        idle()
        assertTrue(viewModel.found.value!!.isEmpty())

        library.holdReads()
        viewModel.find("ana")
        viewModel.find("deep")
        while (library.heldReads > 0) library.runHeldRead()
        idle()
        assertEquals(listOf("s2"), viewModel.found.value!!.map { it.id })
    }

    @Test
    fun leavingThePageCancelsTheCall() {
        put(s1)
        viewModel.make()
        idle()
        store.clear()
        assertTrue(asked[0].cancelled)
    }

    // An ALCHEMY source named [name], its id kept in [ids]
    private fun alchemy(name: String, ids: MutableSet<String?>): QueueSource? = argThat<QueueSource> { source ->
        (source.type == QueueSource.Type.ALCHEMY && source.name == name).also { if (it) ids.add(source.id) }
    }

    @Test
    fun blendShowsOneCopyOfARecording() {
        library.seed { sameAudio("s3", "s1") }
        put(s2)
        made("s3", "x7", "s1")
        assertEquals(listOf("s3", "x7"), shownIds())
    }
}
