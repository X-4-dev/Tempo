package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.model.DownloadStack
import com.cappielloantonio.tempo.model.Server
import com.cappielloantonio.tempo.repository.DirectoryRepository
import com.cappielloantonio.tempo.repository.DownloadRepository
import com.cappielloantonio.tempo.repository.GenreRepository
import com.cappielloantonio.tempo.repository.PlaylistRepository
import com.cappielloantonio.tempo.repository.RadioRepository
import com.cappielloantonio.tempo.repository.ScanRepository
import com.cappielloantonio.tempo.repository.ServerRepository
import com.cappielloantonio.tempo.repository.SharingRepository
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.subsonic.models.InternetRadioStation
import com.cappielloantonio.tempo.subsonic.models.MusicFolder
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.subsonic.models.Share
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.MockedConstruction
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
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
    private val constructions = mutableListOf<MockedConstruction<*>>()

    private val playlistAnswers = mutableListOf<MutableLiveData<List<Playlist>>>()
    private val folderAnswers = mutableListOf<MutableLiveData<List<MusicFolder>>>()
    private val genreAnswers = mutableListOf<MutableLiveData<List<Genre>>>()
    private val downloads = MutableLiveData<List<Download>>()

    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        constructions += mockConstruction(PlaylistRepository::class.java) { repository, _ ->
            `when`(repository.getOrdinaryPlaylists(anyBoolean(), anyInt(), anyBoolean())).thenAnswer { MutableLiveData<List<Playlist>>().also(playlistAnswers::add) }
        }
        constructions += mockConstruction(DirectoryRepository::class.java) { repository, _ ->
            `when`(repository.musicFolders).thenAnswer { MutableLiveData<List<MusicFolder>>().also(folderAnswers::add) }
        }
        constructions += mockConstruction(GenreRepository::class.java) { repository, _ ->
            `when`(repository.getGenres(anyBoolean(), anyInt())).thenAnswer { MutableLiveData<List<Genre>>().also(genreAnswers::add) }
        }
        constructions += mockConstruction(DownloadRepository::class.java) { repository, _ ->
            `when`(repository.liveDownload).thenReturn(downloads)
        }
        constructions += mockConstruction(ServerRepository::class.java)
        constructions += mockConstruction(RadioRepository::class.java)
        constructions += mockConstruction(SharingRepository::class.java)
        constructions += mockConstruction(ScanRepository::class.java)
    }

    @After
    fun tearDown() {
        constructions.reversed().forEach { it.close() }
        app.close()
    }

    private val application = mock(Application::class.java)

    @Suppress("UNCHECKED_CAST")
    private fun <T> constructed(type: Class<T>): T =
        constructions.first { it.constructed().firstOrNull()?.let(type::isInstance) == true }.constructed().last() as T

    // ---- Playlists catalogue -------------------------------------------------------------------

    @Test
    fun thePlaylistCatalogueAsksOnce() {
        val viewModel = PlaylistCatalogueViewModel(application)
        val list = viewModel.getPlaylistList(owner)
        val answer = listOf(mock(Playlist::class.java))
        playlistAnswers.single().value = answer

        assertSame(list, viewModel.getPlaylistList(owner))
        assertEquals(1, playlistAnswers.size)
        assertEquals(answer, list.value)
    }

    @Test
    fun thePlaylistCatalogueRefetchesOnlyWhenThePlaylistsChanged() {
        val viewModel = PlaylistCatalogueViewModel(application)
        val list = viewModel.getPlaylistList(owner)

        viewModel.onPlaylistsChanged(owner, 3)
        viewModel.onPlaylistsChanged(owner, 3)
        assertEquals("the first version is only recorded, an unchanged one ignored", 1, playlistAnswers.size)

        viewModel.onPlaylistsChanged(owner, 4)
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
        val viewModel = SettingViewModel(application)
        val folders = viewModel.getMusicFolders(owner)

        assertSame(folders, viewModel.getMusicFolders(owner))
        assertTrue(folderAnswers.isEmpty())
        assertEquals(emptyList<MusicFolder>(), folders.value)
    }

    @Test
    fun theGenreCatalogueLoadsOnce() {
        val viewModel = GenreCatalogueViewModel(application)
        viewModel.loadGenreList()
        val genres = viewModel.genreList
        viewModel.loadGenreList()

        assertSame(genres, viewModel.genreList)
        assertEquals(1, genreAnswers.size)
    }

    // ---- Genre filter --------------------------------------------------------------------------

    @Test
    fun theGenreFilterKeepsIdsAndNamesTogether() {
        val viewModel = FilterViewModel(application)
        viewModel.addFilter("g1", "Jazz")
        viewModel.addFilter("g2", "Soul")
        viewModel.addFilter("g3", "Funk")

        viewModel.removeFilter("g2", "Soul")

        assertEquals(listOf("g1", "g3"), viewModel.filters)
        assertEquals(listOf("Jazz", "Funk"), viewModel.filterNames)
    }

    // ---- Login: server rows --------------------------------------------------------------------

    private fun server(id: String) = Server(id, "Home", "user", "pass", "https://music.example", null, 0L, false)

    @Test
    fun deletingAServerRowDeletesThatRow() {
        val viewModel = LoginViewModel(application)
        viewModel.setServerToEdit(server("s1"))
        val other = server("s2")

        viewModel.deleteServer(other)

        verify(constructed(ServerRepository::class.java)).delete(other)
        verify(constructed(ServerRepository::class.java), times(1)).delete(any())
    }

    @Test
    fun deletingAServerRowForgetsItsLocalLibraryTokens() {
        store.edit().putString("native_token_s2_user", "jwt").putString("native_token_s2_other", "jwt").putString("native_token_s1_user", "kept").apply()

        LoginViewModel(application).deleteServer(server("s2"))

        assertNull(store.getString("native_token_s2_user", null))
        assertNull(store.getString("native_token_s2_other", null))
        assertEquals("kept", store.getString("native_token_s1_user", null))
    }

    @Test
    fun deletingFromTheEditDialogDeletesTheRowBeingEdited() {
        val viewModel = LoginViewModel(application)
        val edited = server("s1")
        viewModel.setServerToEdit(edited)

        viewModel.deleteServer(null)

        verify(constructed(ServerRepository::class.java)).delete(edited)
    }

    @Test
    fun deletingWithNothingChosenDeletesNothing() {
        LoginViewModel(application).deleteServer(null)

        verify(constructed(ServerRepository::class.java), never()).delete(any())
    }

    // ---- Radio station editor ------------------------------------------------------------------

    private fun station(id: String) = InternetRadioStation().apply { this.id = id }

    @Test
    fun editingAStationChangesThatStation() {
        val viewModel = RadioEditorViewModel(application)
        viewModel.radioToEdit = station("rs-4")

        viewModel.updateRadio("Jazz FM", "https://radio.example/jazz", "https://jazz.example")
        viewModel.deleteRadio()

        val radio = constructed(RadioRepository::class.java)
        verify(radio).updateInternetRadioStation("rs-4", "Jazz FM", "https://radio.example/jazz", "https://jazz.example")
        verify(radio).deleteInternetRadioStation("rs-4")
    }

    @Test
    fun withoutAStationToEditUpdateAndDeleteDoNothing() {
        val viewModel = RadioEditorViewModel(application)

        viewModel.updateRadio("Jazz FM", "https://radio.example/jazz", null)
        viewModel.deleteRadio()

        verifyNoInteractions(constructed(RadioRepository::class.java))
    }

    // ---- Share sheet ---------------------------------------------------------------------------

    @Test
    fun theShareSheetEditsTheShareItShows() {
        val viewModel = ShareBottomSheetViewModel(application)
        viewModel.share = Share().apply { id = "sh-9" }

        viewModel.updateShare("Road trip", 1_800_000_000_000L)
        viewModel.deleteShare()

        val sharing = constructed(SharingRepository::class.java)
        verify(sharing).updateShare("sh-9", "Road trip", 1_800_000_000_000L)
        verify(sharing).deleteShare("sh-9")
    }

    // ---- Downloads tab -------------------------------------------------------------------------

    @Test
    fun theDownloadsTabOpensOnTheDefaultView() {
        assertEquals(listOf(DownloadStack(Constants.DOWNLOAD_TYPE_TRACK, null)), DownloadViewModel(application).viewStack.value)

        store.edit().putString("default_download_view_type", Constants.DOWNLOAD_TYPE_ALBUM).apply()
        assertEquals(listOf(DownloadStack(Constants.DOWNLOAD_TYPE_ALBUM, null)), DownloadViewModel(application).viewStack.value)
    }

    @Test
    fun openingAndLeavingAFolderMovesThroughTheStack() {
        val viewModel = DownloadViewModel(application)
        val album = DownloadStack(Constants.DOWNLOAD_TYPE_TRACK, "al-1")

        viewModel.pushViewStack(album)
        assertEquals(listOf(DownloadStack(Constants.DOWNLOAD_TYPE_TRACK, null), album), viewModel.viewStack.value)

        viewModel.popViewStack()
        assertEquals(listOf(DownloadStack(Constants.DOWNLOAD_TYPE_TRACK, null)), viewModel.viewStack.value)
    }

    @Test
    fun theDownloadedTracksAreTheDownloadsAsSongs() {
        val viewModel = DownloadViewModel(application)
        val tracks = viewModel.getDownloadedTracks(owner)

        downloads.value = listOf(Download("s1"), Download("s2"))

        assertEquals(listOf("s1", "s2"), tracks.value!!.map { it.id })
    }
}
