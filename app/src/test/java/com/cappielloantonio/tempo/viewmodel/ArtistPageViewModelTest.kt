package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import android.content.Context
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.repository.AlbumRepository
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.FavoriteRepository
import com.cappielloantonio.tempo.repository.StarredSyncRepository
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.ArtistInfo2
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakePreferences
import org.junit.After
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedConstruction
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class ArtistPageViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private lateinit var albums: MockedConstruction<AlbumRepository>
    private lateinit var artists: MockedConstruction<ArtistRepository>
    private lateinit var favorites: MockedConstruction<FavoriteRepository>
    private lateinit var syncs: MockedConstruction<StarredSyncRepository>

    private val albumRequests = mutableListOf<MutableLiveData<List<AlbumID3>>>()
    private val topSongRequests = mutableListOf<MutableLiveData<List<Child>>>()

    private lateinit var viewModel: ArtistPageViewModel

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        albums = mockConstruction(AlbumRepository::class.java) { repository, _ ->
            `when`(repository.getArtistAlbums(anyString())).thenAnswer {
                // A placeholder, as AlbumRepository.getArtistAlbums starts with
                MutableLiveData<List<AlbumID3>>(ArrayList()).also(albumRequests::add)
            }
        }
        artists = mockConstruction(ArtistRepository::class.java) { repository, _ ->
            `when`(repository.getTopSongs(anyString(), anyInt())).thenAnswer {
                MutableLiveData<List<Child>>(ArrayList()).also(topSongRequests::add)
            }
            `when`(repository.getArtistFullInfo(anyString())).thenAnswer { MutableLiveData<Any>() }
        }
        favorites = mockConstruction(FavoriteRepository::class.java) { repository, _ ->
            `when`(repository.toggleArtist(any())).thenReturn(true)
        }
        syncs = mockConstruction(StarredSyncRepository::class.java)

        viewModel = ArtistPageViewModel(mock(Application::class.java))
        viewModel.setArtist(artist("a"))
    }

    @After
    fun tearDown() {
        syncs.close()
        favorites.close()
        artists.close()
        albums.close()
        app.close()
    }

    private fun artist(id: String) = ArtistID3().apply { this.id = id; name = "Artist $id" }

    private fun artistRepository() = artists.constructed()[0]

    @Test
    fun theAlbumsAreAskedForOncePerArtist() {
        val first = viewModel.albumList
        assertSame(first, viewModel.albumList)

        viewModel.setArtist(artist("b"))
        assertNotSame(first, viewModel.albumList)

        verify(albums.constructed()[0], times(1)).getArtistAlbums("a")
        verify(albums.constructed()[0], times(1)).getArtistAlbums("b")
    }

    @Test
    fun theInfoIsSharedByTheBioAndSimilarArtists() {
        assertSame(viewModel.getArtistInfo("a"), viewModel.getArtistInfo("a"))

        verify(artistRepository(), times(1)).getArtistFullInfo("a")
    }

    @Test
    fun anEmptyTopSongsAnswerIsAskedForAgain() {
        viewModel.artistTopSongList
        topSongRequests[0].value = ArrayList()

        viewModel.artistTopSongList

        verify(artistRepository(), times(2)).getTopSongs("Artist a", 20)
    }

    @Test
    fun topSongsThatCameBackAreKept() {
        val first = viewModel.artistTopSongList
        topSongRequests[0].value = listOf(Child(id = "s"))

        assertSame(first, viewModel.artistTopSongList)
    }

    @Test
    fun shuffleUsesTheAlbumsThePageLoaded() {
        viewModel.albumList
        val loaded = listOf(AlbumID3().apply { id = "x" })
        albumRequests[0].value = loaded

        viewModel.artistShuffleList

        verify(artistRepository()).getRandomSong(loaded, 50)
        verify(artistRepository(), never()).getRandomSong(any(ArtistID3::class.java), anyInt())
    }

    @Test
    fun shuffleBeforeTheAlbumsLoadAsksForTheArtist() {
        viewModel.albumList

        viewModel.artistShuffleList

        verify(artistRepository()).getRandomSong(viewModel.artist, 50)
        verify(artistRepository(), never()).getRandomSong(anyList(), anyInt())
    }

    @Test
    fun starringSyncsTheArtistOnlyWithArtistSyncOn() {
        val context = mock(Context::class.java)

        viewModel.setFavorite(context)
        verify(syncs.constructed()[0], never()).syncArtist(any(), anyString())

        store.edit().putBoolean("sync_starred_artists_for_offline_use", true).apply()
        viewModel.setFavorite(context)
        verify(syncs.constructed()[0]).syncArtist(context, "a")
    }

    // The local artist is shown at once; the server's star arrives in the background (plan deviation 23)
    @Test
    fun theServersStarIsRefreshedOncePerArtist() {
        val captor = org.mockito.ArgumentCaptor.forClass(java.util.function.Consumer::class.java)
        verify(artistRepository()).refreshArtistFields(org.mockito.ArgumentMatchers.eq(viewModel.artist), captor.capture() as java.util.function.Consumer<ArtistID3>?)
        val starred = ArtistID3().apply { id = "a"; name = "Artist a"; this.starred = java.util.Date(5) }

        @Suppress("UNCHECKED_CAST")
        (captor.value as java.util.function.Consumer<ArtistID3>).accept(starred)

        assertSame(starred, viewModel.artist)
        assertSame(starred, viewModel.refreshedArtist.value)
        viewModel.setArtist(artist("a"))
        verify(artistRepository(), times(1)).refreshArtistFields(any(), any())
        assertSame("the refreshed artist is kept for its page", starred, viewModel.artist)
    }

    @Test
    fun theMixGetsTheTopSongsThePageLoaded() {
        assertNull(viewModel.loadedTopSongs)

        viewModel.artistTopSongList
        // The placeholder isn't an answer
        assertNull(viewModel.loadedTopSongs)

        val songs = listOf(Child(id = "s"))
        topSongRequests[0].value = songs
        assertSame(songs, viewModel.loadedTopSongs)
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun theMixGetsTheInfoThePageLoaded() {
        assertNull(viewModel.loadedArtistInfo)

        val info = ArtistInfo2()
        (viewModel.getArtistInfo("a") as MutableLiveData<ArtistInfo2>).value = info

        assertSame(info, viewModel.loadedArtistInfo)
    }
}
