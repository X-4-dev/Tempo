package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import android.os.Looper
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.AppContainer
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.search.SearchFilters
import com.cappielloantonio.tempo.search.SearchMode
import com.cappielloantonio.tempo.search.SearchScope
import com.cappielloantonio.tempo.search.SearchType
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.sonic.SonicCall
import com.cappielloantonio.tempo.sonic.SonicPrompted
import com.cappielloantonio.tempo.sonic.SonicRepository
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SonicMatch
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.FreshProcess
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.viewmodel.SearchViewModel.Status
import com.google.common.util.concurrent.SettableFuture
import androidx.media3.session.MediaBrowser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.argThat
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.SQLiteMode
import java.time.Duration

/**
 * Search's Describe mode (spec 2026-11-09 T4, plans 3 and 5): submit only, AudioMuse's LLM since plan 5, filters on
 * the phone, one call per search.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SearchSoundModeTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var database: FakeDatabase
    private lateinit var library: InMemoryLibrary
    private lateinit var viewModel: SearchViewModel
    private val sonic = mock(SonicRepository::class.java)

    /** One prompt the view model asked for: its words, its answer, and whether it was cancelled. */
    private class Asked(val words: String, val count: Int, val answer: SonicPrompted) {
        var cancelled = false
    }

    private val asked = mutableListOf<Asked>()
    // Offline: the repository answers before prompt returns
    private var unavailableAtOnce = false

    @Before
    fun setUp() {
        FreshProcess.reset()
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        database = FakeDatabase()
        library = InMemoryLibrary()
        library.seed {
            album(AlbumRow(id = "al1", name = "First"))
            for (id in listOf("s1", "s2", "s3")) song(SongRow(id = id, albumId = "al1", title = "Local $id"))
            value("s1", SongValueRow.KIND_MOOD, "calm")
            value("s1", SongValueRow.KIND_VOCALS, "female")
            value("s2", SongValueRow.KIND_MOOD, "energetic")
            value("s2", SongValueRow.KIND_VOCALS, "male")
            value("s3", SongValueRow.KIND_MOOD, "calm")
        }
        doAnswer {
            val a = Asked(it.getArgument(0), it.getArgument(1), it.getArgument(2))
            asked += a
            if (unavailableAtOnce) {
                a.answer.onUnavailable()
                SonicCall { }
            } else SonicCall { a.cancelled = true }
        }.`when`(sonic).prompt(anyString(), anyInt(), anything())
        AppContainer.install(object : AppContainer() {
            override fun sonic() = this@SearchSoundModeTest.sonic
        })
        viewModel = SearchViewModel(mock(Application::class.java), androidx.lifecycle.SavedStateHandle())
    }

    @After
    fun tearDown() {
        library.close()
        database.close()
        server.close()
        FreshProcess.reset()
    }

    private fun idle() {
        library.idle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anything(): T { org.mockito.ArgumentMatchers.any<T>(); return null as T }

    private fun matches(vararg ids: String) = ids.map { id -> SonicMatch().apply { entry = Child(id = id).apply { title = "Server $id" } } }

    private fun shownIds() = viewModel.results.value?.items?.map { (it as Child).id }

    private fun sound() {
        viewModel.start(null, null, null)
        idle()
        viewModel.setMode(SearchMode.SOUND)
    }

    private fun answered(vararg ids: String) {
        asked.last().answer.onAnswer("ignored name", matches(*ids))
        idle()
    }

    @Test
    fun typingInSoundModeSendsNothing() {
        sound()
        viewModel.setText("rain")
        viewModel.setText("rainy")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        idle()
        assertEquals(0, asked.size)
        assertEquals("rainy", viewModel.current().text)
    }

    @Test
    fun describeSendsTheWordsToThePromptFor200() {
        sound()
        viewModel.searchNow("  rainy night ")
        assertEquals(1, asked.size)
        assertEquals("rainy night", asked[0].words)
        assertEquals(200, asked[0].count)
        assertEquals(Status.SEARCHING, viewModel.status.value)
    }

    @Test
    fun aBlankSubmitShowsTheStartPage() {
        sound()
        viewModel.searchNow("   ")
        assertEquals(0, asked.size)
        assertEquals(Status.START, viewModel.status.value)
    }

    @Test
    fun enteringDescribeWarmsButAsksNoSuggestions() {
        sound()
        viewModel.setMode(SearchMode.WORDS)
        viewModel.setMode(SearchMode.SOUND)
        idle()
        verify(sonic, times(1)).warmupText()
        assertEquals(0, server.count("getSonicTextSuggestions"))
    }

    @Test
    fun describeShowsTheAnswerAsBefore() {
        sound()
        viewModel.searchNow("rain")
        answered("s3", "s1")
        assertEquals(listOf("s3", "s1"), shownIds())
        assertEquals(Status.RESULTS, viewModel.status.value)
        assertEquals(SearchType.SONGS, viewModel.results.value!!.spec.type)
    }

    @Test
    fun aFilterChangeReappliesWithoutANewCall() {
        sound()
        viewModel.searchNow("rain")
        answered("s3", "s2", "s1")
        viewModel.setFilters(SearchFilters(moods = setOf("calm")))
        idle()
        assertEquals(listOf("s3", "s1"), shownIds())
        viewModel.setFilters(SearchFilters())
        idle()
        assertEquals(listOf("s3", "s2", "s1"), shownIds())
        assertEquals(1, asked.size)
    }

    @Test
    fun anLlmFailureShowsUnavailableAndTryAgain() {
        sound()
        viewModel.searchNow("rain")
        asked.last().answer.onUnavailable()
        idle()
        assertEquals(Status.SOUND_UNAVAILABLE, viewModel.status.value)
        assertNull(viewModel.results.value)
        // Try again (SearchRenderer's) submits the same words once more
        viewModel.searchNow(viewModel.current().text)
        assertEquals(listOf("rain", "rain"), asked.map { it.words })
        assertEquals(Status.SEARCHING, viewModel.status.value)
    }

    @Test
    fun aLateDescribeAnswerIsIgnored() {
        sound()
        viewModel.searchNow("a")
        viewModel.searchNow("b")
        assertTrue(asked[0].cancelled)
        asked[0].answer.onAnswer("a", matches("s1"))
        idle()
        assertNull(viewModel.results.value)
        assertEquals(Status.SEARCHING, viewModel.status.value)
        answered("s2")
        assertEquals(listOf("s2"), shownIds())

        // Switching to Search during a wait: the call stops and its answer never shows
        viewModel.searchNow("c")
        viewModel.setMode(SearchMode.WORDS)
        assertTrue(asked[2].cancelled)
        asked[2].answer.onAnswer("c", matches("s3"))
        idle()
        viewModel.setMode(SearchMode.SOUND)
        idle()
        assertEquals(listOf("s2"), shownIds())
    }

    @Test
    fun switchingToWordsCancelsAndSearchesTheWords() {
        library.holdReads()
        sound()
        viewModel.searchNow("local")
        viewModel.setMode(SearchMode.WORDS)
        assertTrue(asked[0].cancelled)
        assertEquals(Status.SEARCHING, viewModel.status.value)
        while (library.heldReads > 0) library.runHeldRead()
        idle()
        assertEquals(Status.RESULTS, viewModel.status.value)
        assertEquals(1, asked.size)
    }

    @Test
    fun soundModeIsRefusedInsideAScope() {
        viewModel.start(SearchScope.album("First", "al1"), null, null)
        idle()
        viewModel.setMode(SearchMode.SOUND)
        assertEquals(SearchMode.WORDS, viewModel.mode.value)
        verify(sonic, never()).warmupText()
    }

    @Test
    fun filtersThatLeaveNothingAreNoResultsWithTheNote() {
        sound()
        viewModel.setFilters(SearchFilters(vocals = setOf("male")))
        viewModel.searchNow("rain")
        answered("s1", "x9")
        assertEquals(Status.NO_RESULTS, viewModel.status.value)
        assertEquals(1, viewModel.soundNotInLibrary.value)
    }

    @Test
    fun cancelGoesBackToTheLastResults() {
        sound()
        viewModel.searchNow("rain")
        answered("s3")
        viewModel.searchNow("snow")
        viewModel.cancelSound()
        idle()
        assertTrue(asked[1].cancelled)
        assertEquals(Status.RESULTS, viewModel.status.value)
        assertEquals(listOf("s3"), shownIds())
    }

    @Test
    fun cancelWithNothingShownGoesToTheStartPage() {
        sound()
        viewModel.searchNow("rain")
        viewModel.cancelSound()
        idle()
        assertEquals(Status.START, viewModel.status.value)
    }

    @Test
    fun theFilterSheetCountsTheKeptAnswer() {
        sound()
        viewModel.searchNow("rain")
        answered("s3", "s2", "s1")
        var count: Int? = null
        viewModel.count(viewModel.current().copy(filters = SearchFilters(moods = setOf("calm")))) { count = it }
        idle()
        assertEquals(2, count)
        assertEquals(1, asked.size)
    }

    @Test
    fun playAllPlaysTheShownSongsAsAPromptQueue() {
        sound()
        viewModel.searchNow("rainy night")
        answered("s3", "s1")
        val media = mockStatic(MediaManager::class.java)
        try {
            val browser = SettableFuture.create<MediaBrowser>()
            var shown = 0
            viewModel.playFound({ browser }, false, "Songs") { shown++ }
            idle()
            media.verify {
                MediaManager.startQueue(eq(browser), argThat<List<Child>> { songs -> songs.map { it.id } == listOf("s3", "s1") }, eq(0),
                    argThat<QueueSource> { it.type == QueueSource.Type.PROMPT && it.name == "rainy night" && it.id != null })
            }
            assertEquals(1, shown)
            assertEquals(listOf("s3", "s1"), viewModel.shownSongs().map { it.id })
        } finally {
            media.close()
        }
    }

    @Test
    fun aTappedSongPlaysTheShownListFromIt() {
        sound()
        viewModel.searchNow("rainy night")
        answered("s3", "s1")
        val media = mockStatic(MediaManager::class.java)
        try {
            val browser = SettableFuture.create<MediaBrowser>()
            viewModel.playTapped({ browser }, viewModel.shownSongs(), 1) {}
            media.verify {
                MediaManager.startQueue(eq(browser), argThat<List<Child>> { songs -> songs.map { it.id } == listOf("s3", "s1") }, eq(1),
                    argThat<QueueSource> { it.type == QueueSource.Type.PROMPT && it.name == "rainy night" && it.id != null })
            }
        } finally {
            media.close()
        }
    }

    @Test
    fun leavingThePageCancelsTheCall() {
        sound()
        viewModel.searchNow("rain")
        val cleared = androidx.lifecycle.ViewModel::class.java.getDeclaredMethod("onCleared").apply { isAccessible = true }
        cleared.invoke(viewModel)
        assertTrue(asked[0].cancelled)
    }

    @Test
    fun aWordSearchsLatePlaylistsNeverReplaceTheSoundResults() {
        viewModel.start(null, null, null)
        idle()
        // A word search in "All" asks the server for its playlists
        viewModel.searchNow("local")
        idle()
        viewModel.setMode(SearchMode.SOUND)
        viewModel.searchNow("rain")
        answered("s3")
        server.only("getPlaylists").reply { }
        idle()
        assertEquals(Status.RESULTS, viewModel.status.value)
        assertEquals(listOf("s3"), shownIds())
    }

    @Test
    fun aWholeNewSearchAppliedInSoundModeNarrowsTheAnswerInstead() {
        sound()
        viewModel.searchNow("rain")
        answered("s3", "s2", "s1")
        viewModel.apply(viewModel.current().copy(filters = SearchFilters(moods = setOf("calm"))))
        idle()
        assertEquals(listOf("s3", "s1"), shownIds())
        assertEquals(1, asked.size)
    }

    // ---- Code review (high), 2026-11-10 ----

    @Test
    fun switchingModesNeverShowsTheOtherModesAnswer() {
        sound()
        viewModel.searchNow("local")
        answered("s3")
        viewModel.setMode(SearchMode.WORDS)
        // Before the word search answers, nothing of By sound's is left to draw, play or save as words
        assertNull(viewModel.results.value)
        idle()
        assertEquals(Status.RESULTS, viewModel.status.value)
        viewModel.setMode(SearchMode.SOUND)
        // And the word answer isn't drawn as sound's while the kept answer is read again
        assertNull(viewModel.results.value)
        idle()
        assertEquals(listOf("s3"), shownIds())
    }

    @Test
    fun aSearchRefusedAtOnceStillLetsTheFiltersNarrowTheKeptAnswer() {
        sound()
        viewModel.searchNow("rain")
        answered("s3", "s2", "s1")
        unavailableAtOnce = true
        viewModel.searchNow("rain")
        assertEquals(Status.SOUND_UNAVAILABLE, viewModel.status.value)
        viewModel.setFilters(SearchFilters(moods = setOf("calm")))
        idle()
        assertEquals(listOf("s3", "s1"), shownIds())
    }

    @Test
    fun aWordSearchsFailedPlaylistsNeverReplaceBySound() {
        viewModel.start(null, SearchType.PLAYLISTS, null)
        idle()
        viewModel.setMode(SearchMode.SOUND)
        server.only("getPlaylists").fail()
        idle()
        assertEquals(Status.START, viewModel.status.value)
    }

    @Test
    fun bySoundComesBackAfterAProcessDeath() {
        val restored = SearchViewModel(mock(Application::class.java), androidx.lifecycle.SavedStateHandle(mapOf<String, Any?>("search_sound" to true)))
        restored.start(null, null, null)
        idle()
        assertEquals(SearchMode.SOUND, restored.mode.value)
        assertEquals(0, asked.size)
    }

    // ---- Plan 5: Describe asks the LLM ----

    @Test
    fun eachDescribeAnswerIsItsOwnQueue() {
        sound()
        viewModel.searchNow("upbeat guitar")
        answered("s3", "s1")
        val media = mockStatic(MediaManager::class.java)
        val played = mutableListOf<QueueSource>()
        try {
            val browser = SettableFuture.create<MediaBrowser>()
            viewModel.playFound({ browser }, false, "Songs") {}
            idle()
            viewModel.playFound({ browser }, true, "Songs") {}
            idle()
            // A filter change keeps the answer, and its queue
            viewModel.setFilters(SearchFilters(moods = setOf("calm")))
            idle()
            viewModel.playTapped({ browser }, viewModel.shownSongs(), 0) {}
            // The same words asked again: a new answer, a new queue
            viewModel.searchNow("upbeat guitar")
            answered("s1")
            viewModel.playFound({ browser }, false, "Songs") {}
            idle()
            val sources = org.mockito.ArgumentCaptor.forClass(QueueSource::class.java)
            media.verify({
                MediaManager.startQueue(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyList(), anyInt(), sources.capture())
            }, times(4))
            played += sources.allValues
        } finally {
            media.close()
        }
        assertEquals(4, played.size)
        assertTrue(played.all { it.type == QueueSource.Type.PROMPT && it.name == "upbeat guitar" })
        assertEquals(1, played.take(3).map { it.id }.distinct().size)
        assertTrue(played[3].id != played[0].id)
        assertEquals("upbeat guitar", viewModel.shownName())
    }

    @Test
    fun theShownNameIsTheAnswersWords() {
        sound()
        assertEquals("", viewModel.shownName())
        viewModel.searchNow("upbeat guitar")
        answered("s3")
        viewModel.searchNow("calm piano")
        // Still waiting: the shown answer is the first one
        assertEquals("upbeat guitar", viewModel.shownName())
        viewModel.setMode(SearchMode.WORDS)
        idle()
        assertEquals("", viewModel.shownName())
    }

    // Final review: Describe sent any length while Ask stops at 300
    @Test
    fun describeSendsAtMost300Characters() {
        sound()
        viewModel.searchNow("a".repeat(299) + "\uD83C\uDFB8" + "b".repeat(20))
        assertEquals(1, asked.size)
        // Cut at 300, never inside a character (the emoji's two halves would be 300 and 301)
        assertEquals("a".repeat(299), asked[0].words)
        viewModel.searchNow("c".repeat(400))
        assertEquals(300, asked[1].words.length)
    }
}
