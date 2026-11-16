package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.model.DownloadStack
import com.cappielloantonio.tempo.model.Server
import com.cappielloantonio.tempo.repository.DirectoryRepository
import com.cappielloantonio.tempo.repository.DownloadRepository
import com.cappielloantonio.tempo.repository.GenreRepository
import com.cappielloantonio.tempo.repository.PlaylistRepository
import com.cappielloantonio.tempo.repository.ServerRepository
import com.cappielloantonio.tempo.repository.SharingRepository
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.subsonic.models.MusicFolder
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

/**
 * The smaller view models: what each one decides itself (fetch once, refetch on a new version,
 * which item an edit or delete goes to, the Downloads tab's folder stack). Pure forwarding to a
 * repository isn't tested here.
 */
class SmallViewModelsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private val playlistRepository = mock(PlaylistRepository::class.java)
    private val directoryRepository = mock(DirectoryRepository::class.java)
    private val genreRepository = mock(GenreRepository::class.java)
    private val downloadRepository = mock(DownloadRepository::class.java)
    private val serverRepository = mock(ServerRepository::class.java)
    private val sharingRepository = mock(SharingRepository::class.java)
    private val mocks: Map<Class<*>, Any> get() = mapOf(PlaylistRepository::class.java to playlistRepository, DirectoryRepository::class.java to directoryRepository, GenreRepository::class.java to genreRepository, DownloadRepository::class.java to downloadRepository, ServerRepository::class.java to serverRepository, SharingRepository::class.java to sharingRepository)

    private val playlistAnswers = mutableListOf<MutableLiveData<List<Playlist>>>()
    private val folderAnswers = mutableListOf<MutableLiveData<List<MusicFolder>>>()
    private val genreAnswers = mutableListOf<MutableLiveData<List<Genre>>>()
    private val downloads = MutableLiveData<List<Download>>()

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        `when`(playlistRepository.getOrdinaryPlaylists(anyBoolean(), anyInt(), anyBoolean())).thenAnswer { MutableLiveData<List<Playlist>>().also(playlistAnswers::add) }
        `when`(directoryRepository.musicFolders).thenAnswer { MutableLiveData<List<MusicFolder>>().also(folderAnswers::add) }
        `when`(genreRepository.getGenres(anyBoolean(), anyInt())).thenAnswer { MutableLiveData<List<Genre>>().also(genreAnswers::add) }
        `when`(downloadRepository.liveDownload).thenReturn(downloads)
    }

    @After
    fun tearDown() {
        app.close()
    }

    private val application = mock(Application::class.java)

    @Suppress("UNCHECKED_CAST")
    private fun <T> constructed(type: Class<T>): T =
        mocks.getValue(type) as T

    // ---- Playlists catalogue -------------------------------------------------------------------

    @Test
    fun thePlaylistCatalogueAsksOnce() {
        val viewModel = com.cappielloantonio.tempo.testing.Sections.observed(PlaylistCatalogueViewModel(application, playlistRepository))
        val list = viewModel.getPlaylistList()
        val answer = listOf(mock(Playlist::class.java))
        playlistAnswers.single().value = answer

        assertSame(list, viewModel.getPlaylistList())
        assertEquals(1, playlistAnswers.size)
        assertEquals(answer, list.value)
    }

    @Test
    fun thePlaylistCatalogueRefetchesOnlyWhenThePlaylistsChanged() {
        val viewModel = com.cappielloantonio.tempo.testing.Sections.observed(PlaylistCatalogueViewModel(application, playlistRepository))
        val list = viewModel.getPlaylistList()

        viewModel.onPlaylistsChanged(3)
        viewModel.onPlaylistsChanged(3)
        assertEquals("the first version is only recorded, an unchanged one ignored", 1, playlistAnswers.size)

        viewModel.onPlaylistsChanged(4)
        assertEquals(2, playlistAnswers.size)
        val renamed = listOf(mock(Playlist::class.java))
        playlistAnswers.last().value = renamed
        assertEquals(renamed, list.value)
    }

    // ---- Settings, genres ----------------------------------------------------------------------

    // The library picker lists the synced libraries (plan deviation 25; the local read itself is in
    // SearchAndSettingsFragmentTest): the server is never asked, and with no library open there are none
    @Test
    fun settingsNeverAskTheServerForMusicFolders() {
        val viewModel = SettingViewModel(application, directoryRepository)
        val folders = viewModel.getMusicFolders()

        assertSame(folders, viewModel.getMusicFolders())
        assertTrue(folderAnswers.isEmpty())
        assertEquals(emptyList<MusicFolder>(), folders.value)
    }

    @Test
    fun theGenreCatalogueLoadsOnce() {
        val viewModel = GenreCatalogueViewModel(application, genreRepository)
        viewModel.loadGenreList()
        val genres = viewModel.genreList
        viewModel.loadGenreList()

        assertSame(genres, viewModel.genreList)
        assertEquals(1, genreAnswers.size)
    }

    // The view model outlives the page: the list stayed the first library's
    @Test
    fun theGenreCatalogueFollowsTheMusicLibrary() {
        Preferences.setServerId("s1")
        val viewModel = GenreCatalogueViewModel(application, genreRepository)
        viewModel.loadGenreList()
        val genres = viewModel.genreList

        Preferences.setActiveMusicFolderId("2")
        viewModel.loadGenreList()

        assertNotSame(genres, viewModel.genreList)
        assertEquals(2, genreAnswers.size)
    }

    // The view model is the activity's: the genres read first stayed, without the ones a sync added
    // since, until the app was restarted
    @Test
    fun theGenreCatalogueReadsAgainAfterASync() {
        val viewModel = GenreCatalogueViewModel(application, genreRepository)
        viewModel.loadGenreList()
        val genres = viewModel.genreList

        com.cappielloantonio.tempo.library.LocalLibrary.syncEnded()
        viewModel.loadGenreList()

        assertNotSame(genres, viewModel.genreList)
        assertEquals(2, genreAnswers.size)
    }

    @Test
    fun theGenreCatalogueReadsAgainAfterAFailedRead() {
        val viewModel = GenreCatalogueViewModel(application, genreRepository)
        viewModel.loadGenreList()
        genreAnswers.last().value = null

        viewModel.loadGenreList()

        assertEquals(2, genreAnswers.size)
    }

    // ---- Login: server rows --------------------------------------------------------------------

    private fun server(id: String) = Server(id, "Home", "user", "pass", "https://music.example", null, 0L)

    @Test
    fun deletingAServerRowDeletesThatRow() {
        val viewModel = LoginViewModel(application, serverRepository)
        viewModel.setServerToEdit(server("s1"))
        val other = server("s2")

        viewModel.deleteServer(other)

        verify(constructed(ServerRepository::class.java)).delete(other)
        verify(constructed(ServerRepository::class.java), times(1)).delete(any())
    }

    @Test
    fun deletingAServerRowForgetsItsLocalLibraryTokens() {
        store.edit().putString("native_token_s2_user", "jwt").putString("native_token_s2_other", "jwt").putString("native_token_s1_user", "kept").apply()

        LoginViewModel(application, serverRepository).deleteServer(server("s2"))

        assertNull(store.getString("native_token_s2_user", null))
        assertNull(store.getString("native_token_s2_other", null))
        assertEquals("kept", store.getString("native_token_s1_user", null))
    }

    @Test
    fun deletingFromTheEditDialogDeletesTheRowBeingEdited() {
        val viewModel = LoginViewModel(application, serverRepository)
        val edited = server("s1")
        viewModel.setServerToEdit(edited)

        viewModel.deleteServer(null)

        verify(constructed(ServerRepository::class.java)).delete(edited)
    }

    // Code review of fix/v1-migration-20: queued star changes now wait for their login (DATA-1), and
    // a server edited to another address may be another Navidrome, where its song ids mean nothing
    @Test
    fun aServerMovedToAnotherAddressForgetsItsQueuedStars() {
        val viewModel = LoginViewModel(application, serverRepository)
        viewModel.setServerToEdit(server("s1"))

        viewModel.addServer(Server("s1", "Home", "user", "pass", "https://elsewhere.example", null, 0L))

        verify(constructed(ServerRepository::class.java)).forgetQueuedStars("s1")
    }

    @Test
    fun aServerRenamedKeepsItsQueuedStars() {
        val viewModel = LoginViewModel(application, serverRepository)
        viewModel.setServerToEdit(server("s1"))

        viewModel.addServer(Server("s1", "Renamed", "user", "pass", "https://music.example", null, 0L))

        verify(constructed(ServerRepository::class.java), never()).forgetQueuedStars(any())
    }

    @Test
    fun deletingWithNothingChosenDeletesNothing() {
        LoginViewModel(application, serverRepository).deleteServer(null)

        verify(constructed(ServerRepository::class.java), never()).delete(any())
    }

    // ---- Downloads tab -------------------------------------------------------------------------

    @Test
    fun theDownloadsTabOpensOnTheDefaultView() {
        assertEquals(listOf(DownloadStack(Constants.DOWNLOAD_TYPE_TRACK, null)), DownloadViewModel(application, downloadRepository).viewStack.value)

        store.edit().putString("default_download_view_type", Constants.DOWNLOAD_TYPE_ALBUM).apply()
        assertEquals(listOf(DownloadStack(Constants.DOWNLOAD_TYPE_ALBUM, null)), DownloadViewModel(application, downloadRepository).viewStack.value)
    }

    @Test
    fun openingAndLeavingAFolderMovesThroughTheStack() {
        val viewModel = com.cappielloantonio.tempo.testing.Sections.observed(DownloadViewModel(application, downloadRepository))
        val album = DownloadStack(Constants.DOWNLOAD_TYPE_TRACK, "al-1")

        viewModel.pushViewStack(album)
        assertEquals(listOf(DownloadStack(Constants.DOWNLOAD_TYPE_TRACK, null), album), viewModel.viewStack.value)

        viewModel.popViewStack()
        assertEquals(listOf(DownloadStack(Constants.DOWNLOAD_TYPE_TRACK, null)), viewModel.viewStack.value)
    }

    @Test
    fun theDownloadedTracksAreTheDownloadsAsSongs() {
        val viewModel = com.cappielloantonio.tempo.testing.Sections.observed(DownloadViewModel(application, downloadRepository))
        val tracks = viewModel.getDownloadedTracks()

        downloads.value = listOf(Download("s1"), Download("s2"))

        assertEquals(listOf("s1", "s2"), tracks.value!!.map { it.id })
    }

    // A second tap on the go-back button lands before the button hides (v1 review VM-8)
    @Test
    fun goingBackAtTheTopLevelStaysThere() {
        val viewModel = com.cappielloantonio.tempo.testing.Sections.observed(DownloadViewModel(application, downloadRepository))

        viewModel.popViewStack()
        viewModel.popViewStack()

        assertEquals(listOf(DownloadStack(Constants.DOWNLOAD_TYPE_TRACK, null)), viewModel.viewStack.value)
    }

    @Test
    fun openingAFolderMakesANewStack() {
        val viewModel = com.cappielloantonio.tempo.testing.Sections.observed(DownloadViewModel(application, downloadRepository))
        val before = viewModel.viewStack.value

        viewModel.pushViewStack(DownloadStack(Constants.DOWNLOAD_TYPE_TRACK, "al-1"))

        assertNotSame(before, viewModel.viewStack.value)
        assertEquals(1, before!!.size)
    }
}
