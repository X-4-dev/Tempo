package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.repository.PlaylistRepository
import com.cappielloantonio.tempo.repository.ShownPlaylist
import com.cappielloantonio.tempo.repository.SharingRepository
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Playlist
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.ArgumentMatchers.isNull
import org.mockito.MockedConstruction
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class PlaylistEditorViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var playlists: MockedConstruction<PlaylistRepository>
    private lateinit var shares: MockedConstruction<SharingRepository>
    private val songs = MutableLiveData<ShownPlaylist>()
    private lateinit var viewModel: PlaylistEditorViewModel

    @Before
    fun setUp() {
        playlists = mockConstruction(PlaylistRepository::class.java) { repository, _ ->
            `when`(repository.getShownPlaylistSongs(anyString())).thenReturn(songs)
        }
        shares = mockConstruction(SharingRepository::class.java)
        viewModel = PlaylistEditorViewModel(mock(Application::class.java))
    }

    @After
    fun tearDown() {
        shares.close()
        playlists.close()
    }

    private fun repository() = playlists.constructed()[0]

    // All synced: the editor shows every song
    private fun shown(list: List<Child>) = ShownPlaylist.of(list, list)

    // As the editor dialog does: it observes the songs while open
    private fun edit(playlist: Playlist) {
        viewModel.setPlaylistToEdit(playlist)
        viewModel.playlistSongLiveList.observeForever { }
    }

    private fun playlist(public: Boolean?) = Playlist("p").apply { name = "Old"; isUniversal = public }

    @Suppress("UNCHECKED_CAST")
    private fun renamed(): Runnable {
        val onRenamed = ArgumentCaptor.forClass(Runnable::class.java)
        verify(repository()).renameAndReplaceSongs(eq("p"), eq("New"), any(), any(), onRenamed.capture())
        return onRenamed.value
    }

    @Test
    fun aNewPlaylistGetsTheSongsToAdd() {
        viewModel.setSongsToAdd(arrayListOf(Child(id = "a"), Child(id = "b")))

        viewModel.createPlaylist("Mix", true)

        verify(repository()).createPlaylist("Mix", listOf("a", "b"), true)
    }

    @Test
    fun anUntouchedSwitchKeepsAPublicPlaylistPublic() {
        edit(playlist(true))
        songs.value = shown(listOf(Child(id = "a")))

        viewModel.updatePlaylist("New", true)

        verify(repository()).renameAndReplaceSongs(eq("p"), eq("New"), eq(true), eq(arrayListOf("a")), any())
    }

    @Test
    fun anUntouchedSwitchSendsNoVisibilityForAPrivatePlaylist() {
        edit(playlist(null))
        songs.value = shown(emptyList())

        viewModel.updatePlaylist("New", false)

        verify(repository()).renameAndReplaceSongs(eq("p"), eq("New"), isNull(), eq(arrayListOf<String>()), any())
    }

    @Test
    fun aChangedSwitchSendsTheNewVisibility() {
        edit(playlist(true))

        viewModel.updatePlaylist("New", false)

        verify(repository()).renameAndReplaceSongs(eq("p"), eq("New"), eq(false), any(), any())
    }

    @Test
    fun songsThatNeverLoadedAreNotOverwritten() {
        edit(playlist(null))

        viewModel.updatePlaylist("New", false)

        verify(repository()).renameAndReplaceSongs(eq("p"), eq("New"), isNull(), isNull(), any())
    }

    @Test
    fun aSavedRenameUpdatesThePlaylistShown() {
        val shown = playlist(null)
        viewModel.setPlaylistToEdit(shown)

        viewModel.updatePlaylist("New", true)
        assertEquals("Old", shown.name)
        renamed().run()

        assertEquals("New", shown.name)
        assertEquals(true, shown.isUniversal)
    }

    @Test
    fun removingAndReorderingChangeTheSongsToSave() {
        edit(playlist(null))
        songs.value = shown(mutableListOf(Child(id = "a"), Child(id = "b"), Child(id = "c")))

        viewModel.removeFromPlaylistSongLiveList(1)
        assertEquals(listOf("a", "c"), viewModel.playlistSongLiveList.value?.map { it.id })

        viewModel.orderPlaylistSongLiveListAfterSwap(listOf(Child(id = "c"), Child(id = "a")))
        viewModel.updatePlaylist("New", false)
        verify(repository()).renameAndReplaceSongs(eq("p"), eq("New"), isNull(), eq(arrayListOf("c", "a")), any())
    }

    @Test
    fun onlyAnExistingPlaylistIsDeleted() {
        viewModel.setPlaylistToEdit(null)
        viewModel.deletePlaylist()
        verify(repository(), never()).deletePlaylist(anyString())
        assertNull(viewModel.playlistSongLiveList.value)

        edit(playlist(null))
        viewModel.deletePlaylist()
        verify(repository()).deletePlaylist("p")
    }

    @Test
    fun aShareIsForThePlaylistBeingEdited() {
        edit(playlist(null))

        viewModel.sharePlaylist()

        verify(shares.constructed()[0]).createShare("p", "Old", null)
    }
}
