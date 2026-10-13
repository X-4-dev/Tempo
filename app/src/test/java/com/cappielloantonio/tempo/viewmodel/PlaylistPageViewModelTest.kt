package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.repository.PlaylistRepository
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Playlist
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedConstruction
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.function.Consumer

class PlaylistPageViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var playlists: MockedConstruction<PlaylistRepository>
    private val songs = MutableLiveData<List<Child>>()
    private val pins = MutableLiveData<List<Playlist>>()
    // removeSongFromPlaylist calls waiting for the server
    private val removals = mutableListOf<Consumer<Boolean>>()

    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    private lateinit var viewModel: PlaylistPageViewModel
    private val playlist = Playlist("p")

    @Before
    fun setUp() {
        playlists = mockConstruction(PlaylistRepository::class.java) { repository, _ ->
            `when`(repository.getPlaylistSongs(anyString())).thenReturn(songs)
            `when`(repository.getPinnedPlaylists()).thenReturn(pins)
            doAnswer {
                removals.add(it.getArgument(3))
                null
            }.`when`(repository).removeSongFromPlaylist(anyString(), any(), anyInt(), any())
        }
        viewModel = PlaylistPageViewModel(mock(Application::class.java))
        viewModel.setPlaylist(playlist)
    }

    @After
    fun tearDown() {
        playlists.close()
    }

    private fun repository() = playlists.constructed()[0]

    @Test
    fun theRowsSongObjectGivesItsIndex() {
        val twice = Child(id = "x")
        val again = Child(id = "x")
        songs.value = listOf(Child(id = "a"), twice, again)

        assertEquals(2, viewModel.indexInPlaylist(again))
    }

    @Test
    fun aSongIdFoundOnceGivesItsIndexAndOneFoundTwiceGivesNone() {
        songs.value = listOf(Child(id = "a"), Child(id = "x"), Child(id = "x"))

        assertEquals(0, viewModel.indexInPlaylist(Child(id = "a")))
        assertEquals(-1, viewModel.indexInPlaylist(Child(id = "x")))
        assertEquals(-1, viewModel.indexInPlaylist(Child(id = "missing")))
        assertEquals(-1, viewModel.indexInPlaylist(null))
    }

    @Test
    fun aRemovalTakesTheSongOffThePageOnceTheServerAgrees() {
        songs.value = listOf(Child(id = "a"), Child(id = "b"), Child(id = "c"))
        var removed = 0

        viewModel.removeSong(1) { removed++ }
        // Indexes on the page are stale while the server works
        assertEquals(-1, viewModel.indexInPlaylist(songs.value!![0]))
        viewModel.removeSong(0) { removed++ }
        removals[0].accept(true)

        assertEquals(1, removals.size)
        assertEquals(listOf("a", "c"), viewModel.playlistSongLiveList.value?.map { it.id })
        assertEquals(2, playlist.songCount)
        assertEquals(1, removed)
    }

    @Test
    fun aRefusedRemovalKeepsTheList() {
        songs.value = listOf(Child(id = "a"), Child(id = "b"))
        var removed = false

        viewModel.removeSong(0) { removed = true }
        removals[0].accept(false)

        assertEquals(listOf("a", "b"), viewModel.playlistSongLiveList.value?.map { it.id })
        assertFalse(removed)
        // The next removal may go
        viewModel.removeSong(0, null)
        assertEquals(2, removals.size)
    }

    @Test
    fun aRemovalAnsweredAfterTheUserOpenedAnotherPlaylistLeavesThatOneAlone() {
        songs.value = listOf(Child(id = "a"), Child(id = "b"))
        viewModel.removeSong(0, null)

        viewModel.setPlaylist(Playlist("other"))
        removals[0].accept(true)

        assertEquals(listOf("a", "b"), viewModel.playlistSongLiveList.value?.map { it.id })
    }

    @Test
    fun thePinnedStateFollowsThePins() {
        val pinned = viewModel.isPinned(owner)

        pins.value = listOf(Playlist("q"))
        assertEquals(false, pinned.value)
        pins.value = listOf(Playlist("q"), Playlist("p"))
        assertEquals(true, pinned.value)
    }

    @Test
    fun pinningStoresOrForgetsThePlaylist() {
        viewModel.setPinned(true)
        viewModel.setPinned(false)

        verify(repository()).insert(playlist)
        verify(repository()).delete(playlist)
        verify(repository(), times(1)).getPlaylistSongs("p")
        assertTrue(viewModel.playlist === playlist)
    }
}
