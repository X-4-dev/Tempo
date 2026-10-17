package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.repository.AlbumRepository
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.FavoriteRepository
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
import org.mockito.MockedConstruction
import org.mockito.MockedStatic
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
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
    private lateinit var albums: MockedConstruction<AlbumRepository>
    private val others = mutableListOf<MockedConstruction<*>>()

    // getAlbumWithSongs requests waiting for their answer, by album id
    private val loads = mutableListOf<Pair<String, Consumer<AlbumWithSongsID3?>>>()

    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    private lateinit var viewModel: AlbumPageViewModel

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        albums = mockConstruction(AlbumRepository::class.java) { repository, _ ->
            doAnswer {
                loads.add(it.getArgument<String>(0) to it.getArgument(1))
                null
            }.`when`(repository).getAlbumWithSongs(anyString(), any())
            `when`(repository.getAlbumInfo(anyString())).thenAnswer { MutableLiveData<AlbumInfo>() }
        }
        others.add(mockConstruction(ArtistRepository::class.java))
        others.add(mockConstruction(FavoriteRepository::class.java) { repository, _ ->
            `when`(repository.toggleAlbum(any())).thenReturn(true)
        })
        others.add(mockConstruction(StarredSyncRepository::class.java))

        viewModel = AlbumPageViewModel(mock(Application::class.java))
    }

    @After
    fun tearDown() {
        others.forEach { it.close() }
        albums.close()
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
        viewModel.setAlbum(owner, album("a"))
        assertEquals("shown a", viewModel.album.value?.name)

        answer(0, loaded("a", "1", "2"))

        assertEquals("loaded a", viewModel.album.value?.name)
        assertEquals(listOf("1", "2"), viewModel.albumSongLiveList.value?.map { it.id })
        assertEquals(1, loads.size)
    }

    // The repository answers twice: the local copy, then the same with the server's user fields
    @Test
    fun theUserFieldsRefreshRedrawsThePageAndIsKeptForTheNextVisit() {
        viewModel.setAlbum(owner, album("a"))
        answer(0, loaded("a", "1", "2"))
        answer(0, loaded("a", "1", "2").apply { userRating = 4 })

        assertEquals(4, viewModel.album.value?.userRating)
        assertEquals(listOf("1", "2"), viewModel.albumSongLiveList.value?.map { it.id })

        viewModel.setAlbum(owner, album("a"))

        assertEquals(1, loads.size)
        assertEquals(4, viewModel.album.value?.userRating)
    }

    @Test
    fun returningToTheLastAlbumDrawsItFromMemory() {
        viewModel.setAlbum(owner, album("a"))
        answer(0, loaded("a", "1", "2"))
        val firstSongs = viewModel.albumSongLiveList.value

        viewModel.setAlbum(owner, album("a"))

        assertEquals(1, loads.size)
        assertEquals("loaded a", viewModel.album.value?.name)
        assertEquals(listOf("1", "2"), viewModel.albumSongLiveList.value?.map { it.id })
        // A copy each time: Shuffle reorders the page's list
        assertNotSame(firstSongs, viewModel.albumSongLiveList.value)
    }

    @Test
    fun anAnswerForAnAlbumThePageLeftIsDropped() {
        viewModel.setAlbum(owner, album("a"))
        viewModel.setAlbum(owner, album("b"))

        answer(0, loaded("a", "1"))

        assertEquals("shown b", viewModel.album.value?.name)
        assertEquals(null, viewModel.albumSongLiveList.value)
    }

    @Test
    fun aFailedLoadKeepsTheAlbumShownWithNoSongs() {
        viewModel.setAlbum(owner, album("a"))

        answer(0, null)

        assertEquals("shown a", viewModel.album.value?.name)
        assertEquals(emptyList<Child>(), viewModel.albumSongLiveList.value)
    }

    @Test
    fun theAlbumNotesAreAskedForOncePerAlbum() {
        viewModel.setAlbum(owner, album("a"))
        val first = viewModel.albumInfo
        assertSame(first, viewModel.albumInfo)

        viewModel.setAlbum(owner, album("b"))
        viewModel.albumInfo

        verify(albums.constructed()[0], times(1)).getAlbumInfo("a")
        verify(albums.constructed()[0], times(1)).getAlbumInfo("b")
    }

    @Test
    fun starringSyncsTheAlbumOnlyWithAlbumSyncOn() {
        viewModel.setAlbum(owner, album("a"))
        val sync = others[2].constructed()[0] as StarredSyncRepository

        viewModel.setFavorite()
        verify(sync, never()).syncAlbum(any(), any())

        store.edit().putBoolean("sync_starred_albums_for_offline_use", true).apply()
        viewModel.setFavorite()
        verify(sync).syncAlbum(any(), any())
    }
}
