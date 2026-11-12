package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import android.content.Context
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.repository.AlbumRepository
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.FavoriteRepository
import com.cappielloantonio.tempo.repository.FavoriteToggle
import com.cappielloantonio.tempo.repository.StarredSyncRepository
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakePreferences
import org.junit.After
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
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
    private val albums = mock(AlbumRepository::class.java)
    private val artists = mock(ArtistRepository::class.java)
    private val favorites = mock(FavoriteRepository::class.java)
    private val syncs = mock(StarredSyncRepository::class.java)

    private val albumRequests = mutableListOf<MutableLiveData<List<AlbumID3>>>()
    private val topSongRequests = mutableListOf<MutableLiveData<List<Child>>>()
    private val soundsLikeRequests = mutableListOf<MutableLiveData<List<ArtistID3>>>()

    private lateinit var viewModel: ArtistPageViewModel

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        `when`(albums.getArtistAlbums(anyString())).thenAnswer {
            // A placeholder, as AlbumRepository.getArtistAlbums starts with
            MutableLiveData<List<AlbumID3>>(ArrayList()).also(albumRequests::add)
        }
        `when`(artists.getTopSongs(anyString(), anyInt())).thenAnswer {
            MutableLiveData<List<Child>>(ArrayList()).also(topSongRequests::add)
        }
        `when`(artists.getArtistFullInfo(anyString())).thenAnswer { MutableLiveData<Any>() }
        `when`(artists.getSoundsLikeArtists(anyString())).thenAnswer {
            MutableLiveData<List<ArtistID3>>().also(soundsLikeRequests::add)
        }
        `when`(favorites.toggleArtist(any())).thenReturn(true)

        viewModel = ArtistPageViewModel(mock(Application::class.java), albums, artists, FavoriteToggle(favorites, syncs))
        viewModel.setArtist(artist("a"))
    }

    @After
    fun tearDown() {
        app.close()
    }

    private fun artist(id: String) = ArtistID3().apply { this.id = id; name = "Artist $id" }

    private fun artistRepository() = artists

    @Test
    fun theAlbumsAreAskedForOncePerArtist() {
        val first = viewModel.albumList
        assertSame(first, viewModel.albumList)

        viewModel.setArtist(artist("b"))
        assertNotSame(first, viewModel.albumList)

        verify(albums, times(1)).getArtistAlbums("a")
        verify(albums, times(1)).getArtistAlbums("b")
    }

    // The bio is optional: an artist without one isn't asked for again on every redraw (review of Phases 2-3)
    @Test
    fun anArtistWithoutInfoIsNotAskedForAgain() {
        @Suppress("UNCHECKED_CAST")
        (viewModel.getArtistInfo("a") as MutableLiveData<Any?>).value = null

        viewModel.getArtistInfo("a")

        verify(artistRepository(), times(1)).getArtistFullInfo("a")
    }

    @Test
    fun theInfoIsSharedByTheBioAndSimilarArtists() {
        assertSame(viewModel.getArtistInfo("a"), viewModel.getArtistInfo("a"))

        verify(artistRepository(), times(1)).getArtistFullInfo("a")
    }

    // A redraw, or Back from an artist opened from the list, reads nothing again
    @Test
    fun soundsLikeIsAskedForOncePerArtist() {
        viewModel.soundsLikeArtists
        soundsLikeRequests[0].value = listOf(artist("c"))
        viewModel.soundsLikeArtists

        viewModel.setArtist(artist("b"))
        viewModel.soundsLikeArtists

        verify(artistRepository(), times(1)).getSoundsLikeArtists("a")
        verify(artistRepository(), times(1)).getSoundsLikeArtists("b")
    }

    @Test
    fun aSoundsLikeReadThatFailedIsAskedAgain() {
        viewModel.soundsLikeArtists
        soundsLikeRequests[0].value = null

        viewModel.soundsLikeArtists

        verify(artistRepository(), times(2)).getSoundsLikeArtists("a")
    }

    @Test
    fun noTopSongsIsAnAnswerAndIsKept() {
        viewModel.artistTopSongList
        topSongRequests[0].value = ArrayList()

        viewModel.artistTopSongList

        verify(artistRepository(), times(1)).getTopSongs("a", 20)
    }

    @Test
    fun topSongsThatCouldntLoadAreAskedForAgain() {
        viewModel.artistTopSongList
        topSongRequests[0].value = null

        viewModel.artistTopSongList

        verify(artistRepository(), times(2)).getTopSongs("a", 20)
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

        verify(artistRepository()).getRandomSong(viewModel.artist!!, 50)
        verify(artistRepository(), never()).getRandomSong(anyList(), anyInt())
    }

    @Test
    fun starringSyncsTheArtistOnlyWithArtistSyncOn() {
        val context = mock(Context::class.java)

        viewModel.setFavorite(context)
        verify(syncs, never()).syncArtist(any(), anyString())

        store.edit().putBoolean("sync_starred_artists_for_offline_use", true).apply()
        viewModel.setFavorite(context)
        verify(syncs).syncArtist(context, "a")
    }

    // The local artist is shown at once; the server's star arrives in the background (plan deviation 23)
    @Test
    fun theServersStarIsRefreshedOncePerArtist() {
        val captor = org.mockito.ArgumentCaptor.forClass(java.util.function.Consumer::class.java)
        verify(artistRepository()).refreshArtistFields(org.mockito.ArgumentMatchers.eq(viewModel.artist), (captor.capture() as java.util.function.Consumer<ArtistID3>?) ?: java.util.function.Consumer { })
        val starred = ArtistID3().apply { id = "a"; name = "Artist a"; this.starred = java.util.Date(5) }

        @Suppress("UNCHECKED_CAST")
        (captor.value as java.util.function.Consumer<ArtistID3>).accept(starred)

        assertSame(starred, viewModel.artist)
        assertSame(starred, viewModel.refreshedArtist.value)
        viewModel.setArtist(artist("a"))
        verify(artistRepository(), times(1)).refreshArtistFields(any(), any())
        assertSame("the refreshed artist is kept for its page", starred, viewModel.artist)
    }
}
