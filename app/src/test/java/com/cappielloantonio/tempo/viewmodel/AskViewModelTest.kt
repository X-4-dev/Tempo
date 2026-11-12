package com.cappielloantonio.tempo.viewmodel

import android.os.Looper
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.media3.session.MediaBrowser
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.AppContainer
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.sonic.SonicCall
import com.cappielloantonio.tempo.sonic.SonicPrompted
import com.cappielloantonio.tempo.sonic.SonicRepository
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SonicMatch
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.FreshProcess
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.AccountScope
import com.google.common.util.concurrent.SettableFuture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.atLeast
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.SQLiteMode

/** Ask's model (spec 2026-11-09 T6, plan 5): one sentence to AudioMuse's LLM, its answer as a queue. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AskViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var library: InMemoryLibrary
    private lateinit var store: ViewModelStore
    private lateinit var viewModel: AskViewModel
    private val sonic = mock(SonicRepository::class.java)

    /** One prompt the model sent: its words, count, answer, and whether it was cancelled. */
    private class Asked(val prompt: String, val count: Int, val answer: SonicPrompted) {
        var cancelled = false
    }

    private val asked = mutableListOf<Asked>()

    @Before
    fun setUp() {
        FreshProcess.reset()
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        library = InMemoryLibrary()
        library.seed {
            library(1)
            album(AlbumRow(id = "al1", name = "First", libraryId = 1))
            for (id in listOf("s1", "s2", "s3")) song(SongRow(id = id, albumId = "al1", title = "Local $id", libraryId = 1))
        }
        doAnswer {
            val a = Asked(it.getArgument(0), it.getArgument(1), it.getArgument(2))
            asked += a
            SonicCall { a.cancelled = true }
        }.`when`(sonic).prompt(anyString(), anyInt(), anything())
        AppContainer.install(object : AppContainer() {
            override fun sonic() = this@AskViewModelTest.sonic
        })
        store = ViewModelStore()
        viewModel = ViewModelProvider(store, ViewModelProvider.NewInstanceFactory())[AskViewModel::class.java]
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

    private fun matches(vararg ids: String) = ids.map { id -> SonicMatch().apply { entry = Child(id = id).apply { title = "Server $id" }; similarity = -1.0 } }

    private fun answered(name: String?, vararg ids: String) {
        asked.last().answer.onAnswer(name, matches(*ids))
        idle()
    }

    private fun shownIds() = viewModel.songs.value!!.map { it.id }

    /** Runs [block] with the player mocked; the queues it started, in order. */
    private fun played(block: (SettableFuture<MediaBrowser>) -> Unit): List<QueueSource> {
        val media = mockStatic(MediaManager::class.java)
        try {
            block(SettableFuture.create())
            val sources = ArgumentCaptor.forClass(QueueSource::class.java)
            media.verify({ MediaManager.startQueue(any(), anyList(), anyInt(), sources.capture()) }, atLeast(0))
            return sources.allValues
        } finally {
            media.close()
        }
    }

    @Test
    fun askSendsTheTrimmedPromptFor200() {
        viewModel.ask("  upbeat guitar \n")
        assertEquals(1, asked.size)
        assertEquals("upbeat guitar", asked[0].prompt)
        assertEquals(200, asked[0].count)
        assertEquals(AskStatus.ASKING, viewModel.status.value)
    }

    @Test
    fun aBlankPromptSendsNothing() {
        assertFalse(viewModel.canAsk("   "))
        assertTrue(viewModel.canAsk(" jazz "))
        viewModel.ask("   ")
        assertEquals(0, asked.size)
        assertEquals(AskStatus.EMPTY, viewModel.status.value)
    }

    @Test
    fun theAnswerShowsAsSongsInItsOrderUnderItsName() {
        viewModel.ask("drive")
        answered("Drive", "s3", "x7", "s1")
        assertEquals(listOf("s3", "x7", "s1"), shownIds())
        assertEquals("Local s3", viewModel.songs.value!![0].title)
        // Not synced yet: Navidrome's own entry stands in
        assertEquals("Server x7", viewModel.songs.value!![1].title)
        assertEquals("Drive", viewModel.title.value)
        assertEquals("Drive", viewModel.shownTitle())
        assertEquals(AskStatus.RESULTS, viewModel.status.value)
    }

    @Test
    fun noNameFallsBackToThePrompt() {
        viewModel.ask("  upbeat   guitar  ")
        answered(null, "s1")
        assertEquals("upbeat guitar", viewModel.title.value)
        viewModel.ask("calm piano")
        answered("  ", "s1")
        assertEquals("calm piano", viewModel.title.value)

        val long = "a".repeat(90)
        val title = AskViewModel.fallbackTitle(long)
        assertEquals(60, title.codePointCount(0, title.length))
        assertTrue(title.endsWith("…"))
        assertEquals("a".repeat(59) + "…", title)
        // Code points, not chars: an emoji counts once
        val emoji = AskViewModel.fallbackTitle("🎸".repeat(70))
        assertEquals(60, emoji.codePointCount(0, emoji.length))
        assertEquals("exactly", AskViewModel.fallbackTitle(" exactly "))
    }

    @Test
    fun anEmptyAnswerIsNoResults() {
        viewModel.ask("drive")
        answered("Drive")
        assertEquals(AskStatus.NO_RESULTS, viewModel.status.value)
        assertTrue(viewModel.shownSongs().isEmpty())
    }

    @Test
    fun unavailableSaysSoAndRetrySendsTheSamePrompt() {
        viewModel.ask(" drive ")
        asked.last().answer.onUnavailable()
        idle()
        assertEquals(AskStatus.UNAVAILABLE, viewModel.status.value)
        viewModel.retry()
        assertEquals(listOf("drive", "drive"), asked.map { it.prompt })
        assertEquals(AskStatus.ASKING, viewModel.status.value)
    }

    @Test
    fun aLateAnswerIsIgnored() {
        viewModel.ask("a")
        viewModel.ask("b")
        assertTrue(asked[0].cancelled)
        asked[0].answer.onAnswer("A", matches("s1"))
        idle()
        assertEquals(AskStatus.ASKING, viewModel.status.value)
        assertTrue(viewModel.shownSongs().isEmpty())
        answered("B", "s2")
        assertEquals(listOf("s2"), shownIds())
        assertEquals("B", viewModel.title.value)
    }

    @Test
    fun aLateLocalReadIsIgnored() {
        viewModel.ask("a")
        library.holdReads()
        asked[0].answer.onAnswer("A", matches("s1"))
        viewModel.ask("b")
        while (library.heldReads > 0) library.runHeldRead()
        idle()
        assertEquals(AskStatus.ASKING, viewModel.status.value)
        assertTrue(viewModel.shownSongs().isEmpty())
    }

    @Test
    fun cancelKeepsThePreviousResults() {
        viewModel.ask("drive")
        answered("Drive", "s1")
        viewModel.ask("night")
        viewModel.cancel()
        assertTrue(asked[1].cancelled)
        assertEquals(AskStatus.RESULTS, viewModel.status.value)
        assertEquals(listOf("s1"), shownIds())

        // With nothing shown before, back to the empty page
        store.clear()
        store = ViewModelStore()
        viewModel = ViewModelProvider(store, ViewModelProvider.NewInstanceFactory())[AskViewModel::class.java]
        viewModel.ask("x")
        viewModel.cancel()
        assertEquals(AskStatus.EMPTY, viewModel.status.value)
    }

    @Test
    fun eachAnswerIsItsOwnQueueSharedByItsPlays() {
        viewModel.ask("drive")
        answered("Drive", "s3", "s1")
        val first = played { browser ->
            viewModel.playAll({ browser }, false) {}
            viewModel.playAll({ browser }, true) {}
            viewModel.playTapped({ browser }, viewModel.shownSongs(), 1) {}
        }
        assertEquals(3, first.size)
        assertTrue(first.all { it.type == QueueSource.Type.PROMPT && it.name == "Drive" && it.id != null })
        assertEquals(1, first.map { it.id }.distinct().size)

        viewModel.ask("drive")
        answered("Drive", "s3", "s1")
        val second = played { browser -> viewModel.playAll({ browser }, false) {} }
        assertEquals(1, second.size)
        assertNotEquals(first[0].id, second[0].id)
    }

    @Test
    fun anAccountSwitchDropsTheResultsAndTheCall() {
        viewModel.ask("drive")
        answered("Drive", "s1")
        viewModel.ask("night")
        AccountScope.switched()
        idle()
        assertTrue(asked[1].cancelled)
        assertEquals(AskStatus.EMPTY, viewModel.status.value)
        assertTrue(viewModel.shownSongs().isEmpty())
        asked[1].answer.onAnswer("Night", matches("s2"))
        idle()
        assertEquals(AskStatus.EMPTY, viewModel.status.value)
        assertTrue(viewModel.shownSongs().isEmpty())
    }

    // The local read fails (its database closed meanwhile)
    private fun answerThenFailTheLocalRead(switchAccount: Boolean) {
        viewModel.ask("drive")
        library.holdReads()
        asked[0].answer.onAnswer("Drive", matches("x2"))
        if (switchAccount) AccountScope.switched()
        library.db.close()
        library.runHeldRead()
        idle()
    }

    @Test
    fun aFailedLocalReadShowsNavidromesEntries() {
        answerThenFailTheLocalRead(switchAccount = false)
        assertEquals(listOf("x2"), shownIds())
        assertEquals(AskStatus.RESULTS, viewModel.status.value)
    }

    @Test
    fun aFailedLocalReadAfterAnAccountSwitchShowsNothing() {
        answerThenFailTheLocalRead(switchAccount = true)
        assertTrue(viewModel.shownSongs().isEmpty())
        assertEquals(AskStatus.EMPTY, viewModel.status.value)
    }

    @Test
    fun leavingThePageCancelsTheCall() {
        viewModel.ask("drive")
        val cleared = viewModel
        store.clear()
        assertTrue(asked[0].cancelled)
        // The cleared model no longer listens for account switches
        AccountScope.switched()
        idle()
        assertEquals(AskStatus.ASKING, cleared.status.value)
        // tearDown clears a fresh store
        store = ViewModelStore()
    }

    @Test
    fun askShowsOneCopyOfARecording() {
        library.seed { sameAudio("s3", "s1") }
        viewModel.ask("drive")
        answered("Drive", "s3", "s2", "s1")
        assertEquals(listOf("s3", "s2"), shownIds())
    }
}
