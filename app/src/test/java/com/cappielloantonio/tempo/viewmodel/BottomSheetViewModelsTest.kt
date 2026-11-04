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
import com.cappielloantonio.tempo.repository.SharingRepository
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
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

/** The song, album and artist long-press menus: star with sync, the album's tracks, sharing. */
class BottomSheetViewModelsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private val albums = mock(AlbumRepository::class.java)
    private val favorites = mock(FavoriteRepository::class.java)
    private val syncs = mock(StarredSyncRepository::class.java)
    private val shares = mock(SharingRepository::class.java)
    private val artists = mock(ArtistRepository::class.java)

    private val trackRequests = mutableListOf<MutableLiveData<List<Child>>>()
    private var starredNow = true
    private val context = mock(Context::class.java)

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        `when`(albums.getAlbumTracks(anyString())).thenAnswer { MutableLiveData<List<Child>>().also(trackRequests::add) }
        `when`(favorites.toggleSong(any())).thenAnswer { starredNow }
        `when`(favorites.toggleAlbum(any())).thenAnswer { starredNow }
        `when`(favorites.toggleArtist(any())).thenAnswer { starredNow }
    }

    @After
    fun tearDown() {
        app.close()
    }

    private fun sync() = syncs

    private fun syncOn(key: String) = store.edit().putBoolean(key, true).apply()

    @Test
    fun aSongStarredOnlineIsDownloadedWithTrackSyncOn() {
        val viewModel = SongBottomSheetViewModel(mock(Application::class.java), albums, artists, FavoriteToggle(favorites, syncs), shares)
        val song = Child(id = "s", title = "Song", albumId = "al", artistId = "ar")
        viewModel.song = song

        viewModel.setFavorite(context)
        verify(sync(), never()).syncSong(any(), any())

        syncOn("sync_starred_tracks_for_offline_use")
        viewModel.setFavorite(context)
        verify(sync()).syncSong(context, song)

        starredNow = false
        viewModel.setFavorite(context)
        verify(sync()).syncSong(context, song)
    }

    @Test
    fun theSongMenuLooksUpItsAlbumArtistAndShare() {
        val viewModel = SongBottomSheetViewModel(mock(Application::class.java), albums, artists, FavoriteToggle(favorites, syncs), shares)
        viewModel.song = Child(id = "s", title = "Song", albumId = "al", artistId = "ar")

        viewModel.album
        viewModel.artist
        viewModel.shareTrack()

        verify(albums).getAlbum("al")
        verify(artists).getArtistInfo("ar") // answers null when it can't read the artist: Go to artist then says so
        verify(shares).createShare("s", "Song", null)
    }

    @Test
    fun theAlbumMenuSharesOneTrackRequest() {
        val viewModel = AlbumBottomSheetViewModel(mock(Application::class.java), albums, artists, FavoriteToggle(favorites, syncs), shares)
        viewModel.album = AlbumID3().apply { id = "al"; name = "Album" }

        val first = viewModel.albumTracks
        trackRequests[0].value = listOf(Child(id = "t"))

        assertSame(first, viewModel.albumTracks)
    }

    @Test
    fun aFailedTrackRequestIsAskedForAgain() {
        val viewModel = AlbumBottomSheetViewModel(mock(Application::class.java), albums, artists, FavoriteToggle(favorites, syncs), shares)
        viewModel.album = AlbumID3().apply { id = "al" }

        val first = viewModel.albumTracks
        trackRequests[0].value = emptyList()

        assertNotSame(first, viewModel.albumTracks)
    }

    @Test
    fun anAlbumStarredWithAlbumSyncOnIsDownloaded() {
        val viewModel = AlbumBottomSheetViewModel(mock(Application::class.java), albums, artists, FavoriteToggle(favorites, syncs), shares)
        val album = AlbumID3().apply { id = "al"; name = "Album" }
        viewModel.album = album

        syncOn("sync_starred_albums_for_offline_use")
        viewModel.setFavorite(context)
        viewModel.shareAlbum()

        verify(sync()).syncAlbum(context, album)
        verify(shares).createShare("al", "Album", null)
    }

    @Test
    fun anArtistStarredWithArtistSyncOnIsDownloaded() {
        val viewModel = ArtistBottomSheetViewModel(mock(Application::class.java), artists, FavoriteToggle(favorites, syncs))
        viewModel.artist = ArtistID3().apply { id = "ar" }

        viewModel.setFavorite(context)
        verify(sync(), never()).syncArtist(any(), anyString())

        syncOn("sync_starred_artists_for_offline_use")
        viewModel.setFavorite(context)
        verify(sync()).syncArtist(context, "ar")
    }
}
