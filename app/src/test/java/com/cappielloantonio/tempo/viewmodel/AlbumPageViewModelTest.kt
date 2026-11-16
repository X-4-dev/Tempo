package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.repository.AlbumRepository
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.FavoriteRepository
import com.cappielloantonio.tempo.repository.FavoriteToggle
import com.cappielloantonio.tempo.repository.StarredSyncRepository
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumInfo
import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakePreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedStatic
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.function.Consumer

class AlbumPageViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private val albums = mock(AlbumRepository::class.java)
    private val sync = mock(StarredSyncRepository::class.java)

    // getAlbumWithSongs requests waiting for their answer, by album id
    private val loads = mutableListOf<Pair<String, Consumer<AlbumWithSongsID3?>>>()
    private val soundsLikeRequests = mutableListOf<MutableLiveData<List<AlbumID3>>>()

    private lateinit var viewModel: AlbumPageViewModel

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        doAnswer {
            loads.add(it.getArgument<String>(0) to it.getArgument(1))
            null
        }.`when`(albums).getAlbumWithSongs(anyString(), any())
        `when`(albums.getAlbumInfo(anyString())).thenAnswer { MutableLiveData<AlbumInfo>() }
        `when`(albums.getSoundsLikeAlbums(anyString())).thenAnswer { MutableLiveData<List<AlbumID3>>().also(soundsLikeRequests::add) }
        val favorites = mock(FavoriteRepository::class.java)
        `when`(favorites.toggleAlbum(any())).thenReturn(true)

        viewModel = AlbumPageViewModel(mock(Application::class.java), albums, mock(ArtistRepository::class.java), FavoriteToggle(favorites, sync))
    }

    @After
    fun tearDown() {
        app.close()
    }

    private fun album(id: String) = AlbumID3().apply { this.id = id; name = "shown $id" }

    private fun loaded(id: String, vararg songs: String) = AlbumWithSongsID3().apply {
        this.id = id
        name = "loaded $id"
        this.songs = songs.map { Child(id = it) }
    }

    private fun answer(index: Int, album: AlbumWithSongsID3?) = loads[index].second.accept(album)

    @Test
    fun theAlbumShowsAtOnceThenItsDetailsAndSongsFromOneRequest() {
        viewModel.setAlbum(album("a"))
        assertEquals("shown a", viewModel.album.value?.name)

        answer(0, loaded("a", "1", "2"))

        assertEquals("loaded a", viewModel.album.value?.name)
        assertEquals(listOf("1", "2"), viewModel.albumSongLiveList!!.value?.map { it.id })
        assertEquals(1, loads.size)
    }

    // The repository answers twice: the local copy, then the same with the server's user fields
    @Test
    fun theUserFieldsRefreshRedrawsThePageAndIsKeptForTheNextVisit() {
        viewModel.setAlbum(album("a"))
        answer(0, loaded("a", "1", "2"))
        answer(0, loaded("a", "1", "2").apply { userRating = 4 })

        assertEquals(4, viewModel.album.value?.userRating)
        assertEquals(listOf("1", "2"), viewModel.albumSongLiveList!!.value?.map { it.id })

        viewModel.setAlbum(album("a"))

        assertEquals(1, loads.size)
        assertEquals(4, viewModel.album.value?.userRating)
    }

    @Test
    fun returningToTheLastAlbumDrawsItFromMemory() {
        viewModel.setAlbum(album("a"))
        answer(0, loaded("a", "1", "2"))
        val firstSongs = viewModel.albumSongLiveList!!.value

        viewModel.setAlbum(album("a"))

        assertEquals(1, loads.size)
        assertEquals("loaded a", viewModel.album.value?.name)
        assertEquals(listOf("1", "2"), viewModel.albumSongLiveList!!.value?.map { it.id })
        // A copy each time: Shuffle reorders the page's list
        assertNotSame(firstSongs, viewModel.albumSongLiveList!!.value)
    }

    @Test
    fun aFailedLoadKeepsTheAlbumShownWithNoSongs() {
        viewModel.setAlbum(album("a"))

        answer(0, null)

        assertEquals("shown a", viewModel.album.value?.name)
        assertEquals(emptyList<Child>(), viewModel.albumSongLiveList!!.value)
    }

    @Test
    fun theAlbumNotesAreAskedForOncePerAlbum() {
        viewModel.setAlbum(album("a"))
        val first = viewModel.albumInfo
        assertSame(first, viewModel.albumInfo)

        viewModel.setAlbum(album("b"))
        viewModel.albumInfo

        verify(albums, times(1)).getAlbumInfo("a")
        verify(albums, times(1)).getAlbumInfo("b")
    }

    // A redraw, or Back from an album opened from the row, reads nothing again
    @Test
    fun soundsLikeIsAskedForOncePerAlbum() {
        viewModel.setAlbum(album("a"))
        viewModel.soundsLikeAlbums
        soundsLikeRequests[0].value = listOf(album("z"))
        viewModel.soundsLikeAlbums

        viewModel.setAlbum(album("b"))
        viewModel.soundsLikeAlbums

        verify(albums, times(1)).getSoundsLikeAlbums("a")
        verify(albums, times(1)).getSoundsLikeAlbums("b")
    }

    @Test
    fun aSoundsLikeReadThatFailedIsAskedAgain() {
        viewModel.setAlbum(album("a"))
        viewModel.soundsLikeAlbums
        soundsLikeRequests[0].value = null

        viewModel.soundsLikeAlbums

        verify(albums, times(2)).getSoundsLikeAlbums("a")
    }

    @Test
    fun starringSyncsTheAlbumOnlyWithAlbumSyncOn() {
        viewModel.setAlbum(album("a"))

        viewModel.setFavorite()
        verify(sync, never()).syncAlbum(any(), any())

        store.edit().putBoolean("sync_starred_albums_for_offline_use", true).apply()
        viewModel.setFavorite()
        verify(sync).syncAlbum(any(), any())
    }
}
