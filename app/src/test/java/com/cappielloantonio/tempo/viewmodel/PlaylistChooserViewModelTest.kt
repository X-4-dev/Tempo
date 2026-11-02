package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import android.widget.Toast
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.repository.PlaylistRepository
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.util.NetworkUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedConstruction
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.stubbing.Answer

class PlaylistChooserViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private lateinit var network: MockedStatic<NetworkUtil>
    private lateinit var toasts: MockedStatic<Toast>
    private lateinit var repositories: MockedConstruction<PlaylistRepository>

    private val playlistSongs = MutableLiveData<List<Child>>()
    private val shown = mutableListOf<Int>()
    private var offline = false

    private lateinit var viewModel: PlaylistChooserViewModel

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        network = mockStatic(NetworkUtil::class.java)
        network.`when`<Boolean> { NetworkUtil.isOffline() }.thenAnswer { offline }
        val toast = mock(Toast::class.java)
        toasts = mockStatic(Toast::class.java, Answer {
            (it.arguments.getOrNull(1) as? Int)?.let(shown::add)
            toast
        })
        repositories = mockConstruction(PlaylistRepository::class.java) { repository, _ ->
            `when`(repository.getPlaylistSongs(anyString())).thenReturn(playlistSongs)
        }

        viewModel = PlaylistChooserViewModel(mock(Application::class.java))
        viewModel.setSongsToAdd(arrayListOf(Child(id = "a"), Child(id = "b"), Child(id = "c")))
    }

    @After
    fun tearDown() {
        repositories.close()
        toasts.close()
        network.close()
        app.close()
    }

    private fun repository() = repositories.constructed()[0]

    private fun playlist() = Playlist("p").apply { isUniversal = true }

    @Test
    fun songsAlreadyInThePlaylistAreLeftOut() {
        viewModel.addSongsToPlaylist(playlist())

        playlistSongs.value = listOf(Child(id = "b"))

        verify(repository()).addSongsToPlaylist("p", true, listOf("a", "c"))
    }

    @Test
    fun whenEverySongIsThereNothingIsAddedAndTheUserIsTold() {
        viewModel.addSongsToPlaylist(playlist())

        playlistSongs.value = listOf(Child(id = "a"), Child(id = "b"), Child(id = "c"))

        verify(repository(), never()).addSongsToPlaylist(anyString(), any(), anyList())
        assertEquals(listOf(R.string.playlist_chooser_dialog_toast_all_skipped), shown)
    }

    /** A playlist whose songs couldn't be loaded (DATA-1: null) can't be checked for duplicates. */
    @Test
    fun whenThePlaylistCantBeLoadedNothingIsAddedAndTheUserIsTold() {
        viewModel.addSongsToPlaylist(playlist())

        playlistSongs.value = null

        verify(repository(), never()).addSongsToPlaylist(anyString(), any(), anyList())
        assertEquals(listOf(R.string.playlist_chooser_dialog_toast_add_failure), shown)
    }

    @Test
    fun withDuplicatesAllowedEverySongIsAddedWithoutLookingAtThePlaylist() {
        store.edit().putBoolean("allow_playlist_duplicates", true).apply()

        viewModel.addSongsToPlaylist(playlist())

        verify(repository()).addSongsToPlaylist("p", true, listOf("a", "b", "c"))
        verify(repository(), never()).getPlaylistSongs(anyString())
    }

    @Test
    fun offlineNothingIsSentAndTheUserIsTold() {
        offline = true

        viewModel.addSongsToPlaylist(playlist())

        verify(repository(), never()).getPlaylistSongs(anyString())
        verify(repository(), never()).addSongsToPlaylist(anyString(), any(), anyList())
        assertEquals(listOf(R.string.playlist_chooser_dialog_toast_add_failure), shown)
    }

    @Test
    fun theChooserAsksForPlaylistsSongsCanBeAddedTo() {
        `when`(repository().getOrdinaryPlaylists(false, -1, true)).thenReturn(MutableLiveData(listOf(playlist())))
        val owner = object : androidx.lifecycle.LifecycleOwner {
            override val lifecycle = androidx.lifecycle.LifecycleRegistry.createUnsafe(this).apply { currentState = androidx.lifecycle.Lifecycle.State.RESUMED }
        }

        val playlists = viewModel.getPlaylistList(owner)

        // Smart playlists and ones the server won't let this user change (other users') are left out
        verify(repository()).getOrdinaryPlaylists(false, -1, true)
        assertEquals(listOf("p"), playlists.value!!.map { it.id })
    }

    @Test
    fun noSongsToAddIsAnEmptyList() {
        viewModel.setSongsToAdd(null)

        assertTrue(viewModel.songsToAdd.isEmpty())
    }

    @Test
    fun replacingSendsTheQueueInOrderAndKeepsTheName() {
        viewModel.setSongsToAdd(arrayListOf(Child(id = "s1"), Child(id = "s2"), Child(id = "s1")))

        viewModel.replaceSongsOfPlaylist(Playlist("p1").apply { isUniversal = false })

        // The duplicates stay: a replace copies the queue as it is; a null name keeps the name
        verify(repository()).renameAndReplaceSongs("p1", null, PlaylistRepository.keepVisibility(false), arrayListOf("s1", "s2", "s1"), null)
    }

    @Test
    fun offlineAReplaceSendsNothing() {
        offline = true

        viewModel.replaceSongsOfPlaylist(playlist())

        verify(repository(), never()).renameAndReplaceSongs(anyString(), any(), any(), any(), any())
        assertEquals(listOf(R.string.playlist_chooser_dialog_toast_add_failure), shown)
    }
}
