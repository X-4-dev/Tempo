package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.repository.AlbumRepository
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.SongRepository
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.ArgumentMatchers.isNull
import org.mockito.MockedConstruction
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class SongListPageViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private class GenreRequest(val size: Int, val answer: MutableLiveData<List<Child>>, val onFailure: Runnable)

    private class DecadeRequest(
        val fromYear: Int, val toYear: Int, val count: Int, val shown: Set<String>,
        val answer: AlbumRepository.YearAlbums, val onFailure: Runnable
    )

    private lateinit var songs: MockedConstruction<SongRepository>
    private lateinit var artists: MockedConstruction<ArtistRepository>
    private lateinit var albums: MockedConstruction<AlbumRepository>

    // What the page asked for, in order, for the test to answer
    private val genreRequests = mutableListOf<GenreRequest>()
    private val decadeRequests = mutableListOf<DecadeRequest>()
    private val trackRequests = mutableListOf<AlbumRepository.AlbumsTracksCallback>()

    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    private lateinit var viewModel: SongListPageViewModel

    @Before
    fun setUp() {
        songs = mockConstruction(SongRepository::class.java) { repository, _ ->
            `when`(repository.getRandomSampleWithGenre(anyInt(), any(), any(), anyString(), any())).thenAnswer {
                MutableLiveData<List<Child>>().also { answer -> genreRequests.add(GenreRequest(it.getArgument(0), answer, it.getArgument(4))) }
            }
        }
        artists = mockConstruction(ArtistRepository::class.java)
        albums = mockConstruction(AlbumRepository::class.java) { repository, _ ->
            doAnswer {
                trackRequests.add(it.getArgument(1))
                null
            }.`when`(repository).getTracksOfAlbums(anyList(), any())
            doAnswer {
                decadeRequests.add(DecadeRequest(it.getArgument(0), it.getArgument(1), it.getArgument(2), HashSet(it.getArgument<Set<String>>(3)), it.getArgument(4), it.getArgument(5)))
                null
            }.`when`(repository).getRandomAlbumsOfYears(anyInt(), anyInt(), anyInt(), any(), any(), any())
        }
        viewModel = SongListPageViewModel(mock(Application::class.java))
    }

    @After
    fun tearDown() {
        albums.close()
        artists.close()
        songs.close()
    }

    private fun songRepository() = songs.constructed()[0]

    private fun songs(count: Int, from: Int = 1) = (from until from + count).map { Child(id = "$it") }

    private fun album(id: String) = AlbumID3().apply { this.id = id }

    private fun openGenre() {
        viewModel.genre = Genre().apply { genre = "Jazz" }
        viewModel.title = Constants.MEDIA_BY_GENRE
        viewModel.clearSongList()
    }

    private fun openDecade() {
        viewModel.year = 1990
        viewModel.title = Constants.MEDIA_BY_YEAR
        viewModel.clearSongList()
    }

    @Test
    fun eachKindOfListComesFromItsRequest() {
        openGenre()
        viewModel.songList
        // No year range: 0 to 3000 changed nothing but made the server's query several times slower
        verify(songRepository()).getRandomSampleWithGenre(eq(500), isNull(), isNull(), eq("Jazz"), any())

        viewModel.artist = ArtistID3().apply { id = "ar-1"; name = "Name" }
        viewModel.title = Constants.MEDIA_BY_ARTIST
        viewModel.clearSongList()
        viewModel.songList
        verify(artists.constructed()[0]).getTopSongs("ar-1", 50)

        viewModel.filters = arrayListOf("Jazz", "Blues")
        viewModel.title = Constants.MEDIA_BY_GENRES
        viewModel.clearSongList()
        viewModel.songList
        verify(songRepository()).getSongsByGenres(arrayListOf("Jazz", "Blues"))

        openDecade()
        viewModel.songList
        assertEquals(1, decadeRequests.size)
        assertEquals(listOf(1990, 1999, 500), decadeRequests[0].let { listOf(it.fromYear, it.toYear, it.count) })
        verify(songRepository(), never()).getRandomSample(anyInt(), any(), any())

        viewModel.title = Constants.MEDIA_STARRED
        viewModel.clearSongList()
        viewModel.songList
        verify(songRepository()).getStarredSongs(false, -1)
    }

    @Test
    fun aPageReadingItsListTwiceSendsOneRequest() {
        openDecade()

        val first = viewModel.songList
        val second = viewModel.songList

        assertSame(first, second)
        assertEquals(1, decadeRequests.size)
    }

    @Test
    fun aPageOpeningAgainFetchesAfresh() {
        openGenre()
        viewModel.songList

        viewModel.clearSongList()
        viewModel.songList

        verify(songRepository(), times(2)).getRandomSampleWithGenre(eq(500), isNull(), isNull(), eq("Jazz"), any())
    }

    // Decades

    @Test
    fun aDecadeIsOneSongFromEachOfItsRandomAlbums() {
        openDecade()
        val list = viewModel.songList

        decadeRequests[0].answer.onAlbums(listOf(album("a"), album("b"), album("c")))
        assertEquals(1, trackRequests.size)
        val a = (1..10).map { Child(id = "a$it", albumId = "a") }
        val b = (1..3).map { Child(id = "b$it", albumId = "b") }
        val c = listOf(Child(id = "c1", albumId = "c"))
        trackRequests[0].onSongsCollected(a + b + c)

        assertEquals(3, list.value?.size)
        assertEquals(listOf("a", "b", "c"), list.value?.mapNotNull { it.albumId }?.sorted())
        assertTrue(list.value!!.any { it.id == "c1" })
        assertTrue(viewModel.hasMorePages())
    }

    // The first page in one read of the local copy (owner's request, 2026-10-17): it used to come
    // in two parts, 25 first and the rest after, because the server was slow to answer 500

    @Test
    fun aDecadesFirstPageIsOneReadOf500Albums() {
        openDecade()
        val list = viewModel.songList

        decadeRequests[0].answer.onAlbums(listOf(album("a"), album("b")))
        trackRequests[0].onSongsCollected(songs(2))

        assertEquals(2, list.value?.size)
        assertEquals(500, decadeRequests[0].count)
        assertEquals("nothing more is asked for", 1, decadeRequests.size)
        assertTrue(viewModel.hasMorePages())
    }

    @Test
    fun scrollingBeforeTheDecadesFirstPageAsksForNothing() {
        openDecade()
        viewModel.songList

        viewModel.getSongsByPage(owner)

        assertEquals(1, decadeRequests.size)
    }

    @Test
    fun aDecadesNextPageAddsAlbumsNotShownYet() {
        openDecade()
        val list = viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a"), album("b")))
        trackRequests[0].onSongsCollected(songs(5))

        viewModel.getSongsByPage(owner)
        val page = decadeRequests[1]
        assertEquals(25, page.count)
        assertEquals(setOf("a", "b"), page.shown)
        page.answer.onAlbums(listOf(album("c")))
        trackRequests[1].onSongsCollected(songs(4, from = 4))

        // Songs without an album id count as their own; 4 and 5 were on the list already
        assertEquals((1..7).map { "$it" }.toSet(), list.value?.map { it.id }?.toSet())
        assertEquals(7, list.value?.size)
    }

    @Test
    fun aDecadeWithNoMoreAlbumsStopsPaging() {
        openDecade()
        viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a")))
        trackRequests[0].onSongsCollected(songs(5))
        viewModel.getSongsByPage(owner)

        decadeRequests[1].answer.onAlbums(emptyList())

        assertFalse(viewModel.hasMorePages())
        viewModel.getSongsByPage(owner)
        assertEquals(2, decadeRequests.size)
        assertEquals(1, trackRequests.size)
    }

    @Test
    fun aDecadeWithoutAlbumsIsAnEmptyList() {
        openDecade()
        val list = viewModel.songList

        decadeRequests[0].answer.onAlbums(emptyList())

        assertEquals(emptyList<Child>(), list.value)
        assertEquals(false, viewModel.songListFailed.value)
        assertFalse(viewModel.hasMorePages())
    }

    @Test
    fun aDecadeListThatFailsToLoadSaysSo() {
        openDecade()
        viewModel.songList
        assertEquals(false, viewModel.songListFailed.value)

        decadeRequests[0].onFailure.run()

        assertEquals(true, viewModel.songListFailed.value)
    }

    @Test
    fun aDecadeWhoseAlbumsAllFailSaysSo() {
        openDecade()
        val list = viewModel.songList

        decadeRequests[0].answer.onAlbums(listOf(album("a")))
        trackRequests[0].onSongsCollected(emptyList())

        assertEquals(true, viewModel.songListFailed.value)
        assertFalse(list.isInitialized)
    }

    @Test
    fun aFailedDecadePageStopsPagingWithoutAnError() {
        openDecade()
        viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a")))
        trackRequests[0].onSongsCollected(songs(5))

        viewModel.getSongsByPage(owner)
        decadeRequests[1].onFailure.run()

        assertEquals(false, viewModel.songListFailed.value)
        assertFalse(viewModel.hasMorePages())
    }

    @Test
    fun aDecadePageWhoseAlbumsAllFailLeavesTheListAsItWas() {
        openDecade()
        val list = viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a")))
        trackRequests[0].onSongsCollected(songs(5))
        viewModel.getSongsByPage(owner)
        decadeRequests[1].answer.onAlbums(listOf(album("b")))

        trackRequests[1].onSongsCollected(emptyList())

        assertEquals(false, viewModel.songListFailed.value)
        assertEquals(5, list.value?.size)
    }

    @Test
    fun albumsAnsweredAfterTheDecadeWasLeftAreDropped() {
        openDecade()
        val list = viewModel.songList

        openDecade()
        viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a")))

        assertEquals(0, trackRequests.size)
        assertFalse(list.isInitialized)
    }

    // Genres

    @Test
    fun aGenreListThatFailsToLoadSaysSo() {
        openGenre()
        viewModel.songList

        genreRequests[0].onFailure.run()

        assertEquals(true, viewModel.songListFailed.value)
    }

    @Test
    fun aFailureIsClearedWhenAPageOpens() {
        openDecade()
        viewModel.songList
        decadeRequests[0].onFailure.run()

        viewModel.clearSongList()

        assertEquals(false, viewModel.songListFailed.value)
    }

    @Test
    fun aFailureAfterItsPageWasLeftIsNotShownOnTheNext() {
        openDecade()
        viewModel.songList

        viewModel.title = Constants.MEDIA_STARRED
        viewModel.clearSongList()
        viewModel.songList
        decadeRequests[0].onFailure.run()

        assertEquals(false, viewModel.songListFailed.value)
    }

    private fun genreSampleOf500(): androidx.lifecycle.LiveData<List<Child>> {
        openGenre()
        val list = viewModel.songList
        genreRequests[0].answer.value = songs(500)
        return list
    }

    @Test
    fun aGenresFirstPageIsOneReadOf500Songs() {
        val list = genreSampleOf500()

        assertEquals(500, genreRequests[0].size)
        assertEquals(500, list.value?.size)
        assertEquals("nothing more is asked for", 1, genreRequests.size)
        assertTrue(viewModel.hasMorePages())
    }

    @Test
    fun aGenreSmallerThanAPageHasNoMorePages() {
        openGenre()
        val list = viewModel.songList

        genreRequests[0].answer.value = songs(120)

        assertEquals(120, list.value?.size)
        assertFalse(viewModel.hasMorePages())
        viewModel.getSongsByPage(owner)
        assertEquals(1, genreRequests.size)
    }

    @Test
    fun scrollingBeforeTheGenresFirstPageAsksForNothing() {
        openGenre()
        viewModel.songList

        viewModel.getSongsByPage(owner)

        assertEquals(1, genreRequests.size)
    }

    @Test
    fun aGenresFirstPageAnsweredAfterTheGenreWasLeftIsDropped() {
        openGenre()
        val list = viewModel.songList

        openGenre()
        viewModel.songList
        genreRequests[0].answer.value = songs(500, from = 1000)

        assertFalse(list.isInitialized)
    }

    @Test
    fun aFullGenreSampleLoadsMoreRandomSongsOntoIt() {
        val list = genreSampleOf500()

        viewModel.getSongsByPage(owner)
        verify(songRepository()).getRandomSampleWithGenre(eq(100), isNull(), isNull(), eq("Jazz"), any())
        // 490 to 589: the first eleven were on the list already
        genreRequests[1].answer.value = songs(100, from = 490)

        assertEquals(589, list.value?.size)
        assertEquals(589, list.value?.map { it.id }?.toSet()?.size)
    }

    @Test
    fun aGenrePageWithNothingNewStopsPaging() {
        val list = genreSampleOf500()

        viewModel.getSongsByPage(owner)
        genreRequests[1].answer.value = songs(100, from = 1)

        assertEquals(500, list.value?.size)
        assertFalse(viewModel.hasMorePages())
        viewModel.getSongsByPage(owner)
        assertEquals(2, genreRequests.size)
    }

    @Test
    fun aGenrePageAnsweredAfterTheGenreWasLeftIsDropped() {
        val list = genreSampleOf500()
        viewModel.getSongsByPage(owner)

        openGenre()
        viewModel.songList
        genreRequests[1].answer.value = songs(10, from = 1000)

        assertEquals(500, list.value?.size)
    }

    // Shuffle waits for the first page (whenFirstPageLoaded)

    @Test
    fun theFirstPageIsHandedOverOnceItArrives() {
        openGenre()
        viewModel.songList
        var handed: List<Child>? = null

        viewModel.whenFirstPageLoaded { handed = it }
        assertEquals(null, handed)
        genreRequests[0].answer.value = songs(500)

        assertEquals(500, handed?.size)
    }

    @Test
    fun aFirstPageAlreadyCompleteIsHandedOverAtOnce() {
        val list = genreSampleOf500()
        var handed: List<Child>? = null

        viewModel.whenFirstPageLoaded { handed = it }

        assertEquals(list.value, handed)
    }

    @Test
    fun aFailedFirstPageHandsOverNothingToPlay() {
        openGenre()
        viewModel.songList
        var handed: List<Child>? = null
        viewModel.whenFirstPageLoaded { handed = it }

        genreRequests[0].onFailure.run()

        assertEquals(emptyList<Child>(), handed)
    }

    @Test
    fun aDecadeHandsOverItsFirstPageOnceItArrives() {
        openDecade()
        viewModel.songList
        var handed: List<Child>? = null
        viewModel.whenFirstPageLoaded { handed = it }
        assertEquals(null, handed)

        decadeRequests[0].answer.onAlbums(listOf(album("a"), album("b")))
        trackRequests[0].onSongsCollected(songs(2))

        assertEquals(setOf("1", "2"), handed?.map { it.id }?.toSet())
    }

    @Test
    fun aPageLeftBeforeItsFirstPageHandsNothingOver() {
        openGenre()
        viewModel.songList
        var handed: List<Child>? = null
        viewModel.whenFirstPageLoaded { handed = it }

        openGenre()
        viewModel.songList
        genreRequests[0].answer.value = songs(500)

        assertEquals(null, handed)
    }

    @Test
    fun otherListsHaveNoPages() {
        viewModel.title = Constants.MEDIA_STARRED
        viewModel.clearSongList()
        viewModel.songList

        viewModel.getSongsByPage(owner)

        assertFalse(viewModel.hasMorePages())
        assertEquals(0, genreRequests.size)
        assertEquals(0, decadeRequests.size)
    }
}
