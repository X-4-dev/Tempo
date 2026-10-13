package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.SongRepository
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.MockedConstruction
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class SongListPageViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var songs: MockedConstruction<SongRepository>
    private lateinit var artists: MockedConstruction<ArtistRepository>
    private val sample = MutableLiveData<List<Child>>()
    private val pages = mutableListOf<MutableLiveData<List<Child>>>()
    // The onFailure of each genre or decade request, in the order they were sent
    private val failures = mutableListOf<Runnable>()

    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    private lateinit var viewModel: SongListPageViewModel

    @Before
    fun setUp() {
        songs = mockConstruction(SongRepository::class.java) { repository, _ ->
            `when`(repository.getRandomSampleWithGenre(anyInt(), anyInt(), anyInt(), anyString(), any())).thenAnswer {
                failures.add(it.getArgument(4))
                sample
            }
            `when`(repository.getRandomSample(anyInt(), anyInt(), anyInt(), any())).thenAnswer {
                failures.add(it.getArgument(3))
                MutableLiveData<List<Child>>()
            }
            `when`(repository.getSongsByGenre(anyString(), anyInt())).thenAnswer { MutableLiveData<List<Child>>().also(pages::add) }
        }
        artists = mockConstruction(ArtistRepository::class.java)
        viewModel = SongListPageViewModel(mock(Application::class.java))
    }

    @After
    fun tearDown() {
        artists.close()
        songs.close()
    }

    private fun songRepository() = songs.constructed()[0]

    private fun songs(count: Int) = (1..count).map { Child(id = "$it") }.toMutableList()

    @Test
    fun eachKindOfListComesFromItsRequest() {
        viewModel.genre = Genre().apply { genre = "Jazz" }
        viewModel.title = Constants.MEDIA_BY_GENRE
        viewModel.songList
        verify(songRepository()).getRandomSampleWithGenre(eq(500), eq(0), eq(3000), eq("Jazz"), any())

        viewModel.artist = ArtistID3().apply { name = "Name" }
        viewModel.title = Constants.MEDIA_BY_ARTIST
        viewModel.clearSongList()
        viewModel.songList
        verify(artists.constructed()[0]).getTopSongs("Name", 50)

        viewModel.filters = arrayListOf("Jazz", "Blues")
        viewModel.title = Constants.MEDIA_BY_GENRES
        viewModel.clearSongList()
        viewModel.songList
        verify(songRepository()).getSongsByGenres(arrayListOf("Jazz", "Blues"))

        viewModel.year = 1990
        viewModel.title = Constants.MEDIA_BY_YEAR
        viewModel.clearSongList()
        viewModel.songList
        verify(songRepository()).getRandomSample(eq(500), eq(1990), eq(2000), any())

        viewModel.title = Constants.MEDIA_STARRED
        viewModel.clearSongList()
        viewModel.songList
        verify(songRepository()).getStarredSongs(false, -1)
    }

    @Test
    fun aPageReadingItsListTwiceSendsOneRequest() {
        viewModel.year = 1990
        viewModel.title = Constants.MEDIA_BY_YEAR
        viewModel.clearSongList()

        val first = viewModel.songList
        val second = viewModel.songList

        assertSame(first, second)
        verify(songRepository(), times(1)).getRandomSample(eq(500), eq(1990), eq(2000), any())
    }

    @Test
    fun aPageOpeningAgainFetchesAfresh() {
        viewModel.genre = Genre().apply { genre = "Jazz" }
        viewModel.title = Constants.MEDIA_BY_GENRE
        viewModel.clearSongList()
        viewModel.songList

        viewModel.clearSongList()
        viewModel.songList

        verify(songRepository(), times(2)).getRandomSampleWithGenre(eq(500), eq(0), eq(3000), eq("Jazz"), any())
    }

    @Test
    fun aDecadeListThatFailsToLoadSaysSo() {
        viewModel.year = 1990
        viewModel.title = Constants.MEDIA_BY_YEAR
        viewModel.clearSongList()
        viewModel.songList
        assertEquals(false, viewModel.songListFailed.value)

        failures[0].run()

        assertEquals(true, viewModel.songListFailed.value)
    }

    @Test
    fun aGenreListThatFailsToLoadSaysSo() {
        viewModel.genre = Genre().apply { genre = "Jazz" }
        viewModel.title = Constants.MEDIA_BY_GENRE
        viewModel.clearSongList()
        viewModel.songList

        failures[0].run()

        assertEquals(true, viewModel.songListFailed.value)
    }

    @Test
    fun aFailureIsClearedWhenAPageOpens() {
        viewModel.year = 1990
        viewModel.title = Constants.MEDIA_BY_YEAR
        viewModel.clearSongList()
        viewModel.songList
        failures[0].run()

        viewModel.clearSongList()

        assertEquals(false, viewModel.songListFailed.value)
    }

    @Test
    fun aFailureAfterItsPageWasLeftIsNotShownOnTheNext() {
        viewModel.year = 1990
        viewModel.title = Constants.MEDIA_BY_YEAR
        viewModel.clearSongList()
        viewModel.songList

        viewModel.title = Constants.MEDIA_STARRED
        viewModel.clearSongList()
        viewModel.songList
        failures[0].run()

        assertEquals(false, viewModel.songListFailed.value)
    }

    @Test
    fun aFullGenreSampleLoadsTheNextPageOntoIt() {
        viewModel.genre = Genre().apply { genre = "Jazz" }
        viewModel.title = Constants.MEDIA_BY_GENRE
        val list = viewModel.songList
        sample.value = songs(500)

        viewModel.getSongsByPage(owner)
        verify(songRepository()).getSongsByGenre("Jazz", 1)
        pages[0].value = songs(3)

        assertEquals(503, list.value?.size)
    }

    @Test
    fun aGenreSampleThatCameBackShortHasNoMorePages() {
        viewModel.genre = Genre().apply { genre = "Jazz" }
        viewModel.title = Constants.MEDIA_BY_GENRE
        viewModel.songList
        sample.value = songs(120)

        viewModel.getSongsByPage(owner)

        verify(songRepository(), never()).getSongsByGenre(anyString(), anyInt())
    }

    @Test
    fun otherListsHaveNoPages() {
        viewModel.title = Constants.MEDIA_STARRED
        viewModel.songList

        viewModel.getSongsByPage(owner)

        verify(songRepository(), never()).getSongsByGenre(anyString(), anyInt())
    }
}
