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
import com.cappielloantonio.tempo.repository.YearRangeAlbums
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
        val answer: YearRangeAlbums.Albums, val onFailure: Runnable
    )

    private lateinit var songs: MockedConstruction<SongRepository>
    private lateinit var artists: MockedConstruction<ArtistRepository>
    private lateinit var albums: MockedConstruction<AlbumRepository>
    private lateinit var yearRanges: MockedConstruction<YearRangeAlbums>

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
        }
        yearRanges = mockConstruction(YearRangeAlbums::class.java) { repository, _ ->
            doAnswer {
                decadeRequests.add(DecadeRequest(it.getArgument(0), it.getArgument(1), it.getArgument(2), HashSet(it.getArgument<Set<String>>(3)), it.getArgument(4), it.getArgument(5)))
                null
            }.`when`(repository).getRandomAlbums(anyInt(), anyInt(), anyInt(), any(), any(), any())
        }
        viewModel = SongListPageViewModel(mock(Application::class.java))
    }

    @After
    fun tearDown() {
        yearRanges.close()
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
        verify(songRepository()).getRandomSampleWithGenre(eq(25), isNull(), isNull(), eq("Jazz"), any())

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

        openDecade()
        viewModel.songList
        assertEquals(1, decadeRequests.size)
        assertEquals(listOf(1990, 1999, 25), decadeRequests[0].let { listOf(it.fromYear, it.toYear, it.count) })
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

        verify(songRepository(), times(2)).getRandomSampleWithGenre(eq(25), isNull(), isNull(), eq("Jazz"), any())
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

    @Test
    fun aDecadeShowsItsFirstAlbumsThenBackfillsMore() {
        openDecade()
        val list = viewModel.songList
        assertEquals(1, decadeRequests.size)

        decadeRequests[0].answer.onAlbums(listOf(album("a"), album("b")))
        trackRequests[0].onSongsCollected(songs(2))

        // Shown first, then the rest of what used to be the first page (40 albums)
        assertEquals(2, list.value?.size)
        val backfill = decadeRequests[1]
        assertEquals(15, backfill.count)
        assertEquals(setOf("a", "b"), backfill.shown)
        backfill.answer.onAlbums(listOf(album("c")))
        trackRequests[1].onSongsCollected(songs(1, from = 3))

        // Each page is in random order; the backfill comes after the first albums
        assertEquals(setOf("1", "2"), list.value?.take(2)?.map { it.id }?.toSet())
        assertEquals("3", list.value?.last()?.id)
    }

    @Test
    fun scrollingDuringTheDecadeBackfillAsksForNothingMore() {
        openDecade()
        viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a")))
        trackRequests[0].onSongsCollected(songs(1))

        viewModel.getSongsByPage(owner)

        assertEquals(2, decadeRequests.size)
        assertTrue(viewModel.hasMorePages())
    }

    @Test
    fun aDecadesNextPageAddsAlbumsNotShownYet() {
        openDecade()
        val list = viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a"), album("b")))
        trackRequests[0].onSongsCollected(songs(5))
        decadeRequests[1].answer.onAlbums(listOf(album("x")))
        trackRequests[1].onSongsCollected(songs(1, from = 100))

        viewModel.getSongsByPage(owner)
        val page = decadeRequests[2]
        assertEquals(25, page.count)
        assertEquals(setOf("a", "b", "x"), page.shown)
        page.answer.onAlbums(listOf(album("c")))
        trackRequests[2].onSongsCollected(songs(4, from = 4))

        // Songs without an album id count as their own; 4 and 5 were on the list already
        assertEquals(((1..7).map { "$it" } + "100").toSet(), list.value?.map { it.id }?.toSet())
        assertEquals(8, list.value?.size)
    }

    @Test
    fun aDecadeWithNoMoreAlbumsStopsPaging() {
        openDecade()
        viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a")))
        trackRequests[0].onSongsCollected(songs(5))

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
        decadeRequests[1].answer.onAlbums(listOf(album("b")))
        trackRequests[1].onSongsCollected(songs(1, from = 6))

        viewModel.getSongsByPage(owner)
        decadeRequests[2].onFailure.run()

        assertEquals(false, viewModel.songListFailed.value)
        assertFalse(viewModel.hasMorePages())
    }

    @Test
    fun aFailedDecadeBackfillLeavesTheFirstAlbumsShown() {
        openDecade()
        val list = viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a")))
        trackRequests[0].onSongsCollected(songs(5))

        decadeRequests[1].onFailure.run()

        assertEquals(false, viewModel.songListFailed.value)
        assertEquals(5, list.value?.size)
    }

    @Test
    fun aFailedDecadeBackfillStillLetsScrollingLoadMore() {
        openDecade()
        viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a")))
        trackRequests[0].onSongsCollected(songs(5))

        decadeRequests[1].onFailure.run()

        assertTrue(viewModel.hasMorePages())
        viewModel.getSongsByPage(owner)
        assertEquals(3, decadeRequests.size)
        assertEquals(25, decadeRequests[2].count)
    }

    @Test
    fun aDecadeBackfillWhoseAlbumsAllFailStillLetsScrollingLoadMore() {
        openDecade()
        viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a")))
        trackRequests[0].onSongsCollected(songs(5))
        decadeRequests[1].answer.onAlbums(listOf(album("b")))

        trackRequests[1].onSongsCollected(emptyList())

        assertEquals(false, viewModel.songListFailed.value)
        assertTrue(viewModel.hasMorePages())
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

    // The first 25 songs and the 475 that follow them, 500 in all as the first sample used to be
    private fun genreSampleOf500(): androidx.lifecycle.LiveData<List<Child>> {
        openGenre()
        val list = viewModel.songList
        genreRequests[0].answer.value = songs(25)
        genreRequests[1].answer.value = songs(475, from = 26)
        return list
    }

    @Test
    fun aGenreShowsItsFirstSongsThenBackfillsTheRest() {
        openGenre()
        val list = viewModel.songList
        // Nothing more until the first songs are shown
        assertEquals(1, genreRequests.size)

        genreRequests[0].answer.value = songs(25)

        assertEquals(25, list.value?.size)
        assertEquals(475, genreRequests[1].size)
        assertTrue(viewModel.hasMorePages())
        // Random again, so some may already be shown: those are left out
        genreRequests[1].answer.value = songs(475, from = 21)

        assertEquals(495, list.value?.size)
        assertEquals((1..495).map { "$it" }, list.value?.map { it.id })
        assertTrue(viewModel.hasMorePages())
    }

    @Test
    fun aGenreSmallerThanTheFirstSongsAsksForNothingMore() {
        openGenre()
        val list = viewModel.songList

        genreRequests[0].answer.value = songs(10)

        assertEquals(10, list.value?.size)
        assertEquals(1, genreRequests.size)
        assertFalse(viewModel.hasMorePages())
    }

    @Test
    fun scrollingDuringTheGenreBackfillAsksForNothingMore() {
        openGenre()
        viewModel.songList
        genreRequests[0].answer.value = songs(25)

        viewModel.getSongsByPage(owner)

        assertEquals(2, genreRequests.size)
    }

    @Test
    fun aFailedGenreBackfillLeavesTheFirstSongsShown() {
        openGenre()
        val list = viewModel.songList
        genreRequests[0].answer.value = songs(25)

        genreRequests[1].onFailure.run()

        assertEquals(false, viewModel.songListFailed.value)
        assertEquals(25, list.value?.size)
    }

    @Test
    fun aGenreBackfillAnsweredAfterTheGenreWasLeftIsDropped() {
        openGenre()
        val list = viewModel.songList
        genreRequests[0].answer.value = songs(25)

        openGenre()
        viewModel.songList
        genreRequests[1].answer.value = songs(475, from = 1000)

        assertEquals(25, list.value?.size)
    }

    @Test
    fun aFullGenreSampleLoadsMoreRandomSongsOntoIt() {
        val list = genreSampleOf500()

        viewModel.getSongsByPage(owner)
        verify(songRepository()).getRandomSampleWithGenre(eq(100), isNull(), isNull(), eq("Jazz"), any())
        // 490 to 589: the first eleven were on the list already
        genreRequests[2].answer.value = songs(100, from = 490)

        assertEquals(589, list.value?.size)
        assertEquals(589, list.value?.map { it.id }?.toSet()?.size)
        verify(songRepository(), never()).getSongsByGenre(anyString(), anyInt())
    }

    @Test
    fun aGenrePageWithNothingNewStopsPaging() {
        val list = genreSampleOf500()

        viewModel.getSongsByPage(owner)
        genreRequests[2].answer.value = songs(100, from = 1)

        assertEquals(500, list.value?.size)
        assertFalse(viewModel.hasMorePages())
        viewModel.getSongsByPage(owner)
        assertEquals(3, genreRequests.size)
    }

    @Test
    fun aGenreSampleThatCameBackShortHasNoMorePages() {
        openGenre()
        viewModel.songList
        genreRequests[0].answer.value = songs(25)
        genreRequests[1].answer.value = songs(95, from = 26)

        viewModel.getSongsByPage(owner)

        assertFalse(viewModel.hasMorePages())
        assertEquals(2, genreRequests.size)
    }

    @Test
    fun aGenrePageAnsweredAfterTheGenreWasLeftIsDropped() {
        val list = genreSampleOf500()
        viewModel.getSongsByPage(owner)

        openGenre()
        viewModel.songList
        genreRequests[2].answer.value = songs(10, from = 1000)

        assertEquals(500, list.value?.size)
    }

    // Shuffle waits for the whole first page (whenFirstPageLoaded)

    @Test
    fun theWholeFirstPageIsHandedOverOnceTheBackfillArrives() {
        openGenre()
        viewModel.songList
        genreRequests[0].answer.value = songs(25)
        var handed: List<Child>? = null

        viewModel.whenFirstPageLoaded { handed = it }
        assertEquals(null, handed)
        genreRequests[1].answer.value = songs(475, from = 26)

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
    fun aFailedBackfillHandsOverTheFirstSongs() {
        openGenre()
        viewModel.songList
        genreRequests[0].answer.value = songs(25)
        var handed: List<Child>? = null
        viewModel.whenFirstPageLoaded { handed = it }

        genreRequests[1].onFailure.run()

        assertEquals(25, handed?.size)
    }

    @Test
    fun aDecadeHandsOverItsFirstPageOnceBackfilled() {
        openDecade()
        viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a")))
        trackRequests[0].onSongsCollected(songs(1))
        var handed: List<Child>? = null
        viewModel.whenFirstPageLoaded { handed = it }
        assertEquals(null, handed)

        decadeRequests[1].answer.onAlbums(listOf(album("b")))
        trackRequests[1].onSongsCollected(songs(1, from = 2))

        assertEquals(setOf("1", "2"), handed?.map { it.id }?.toSet())
    }

    @Test
    fun aPageLeftBeforeItsBackfillHandsNothingOver() {
        openGenre()
        viewModel.songList
        genreRequests[0].answer.value = songs(25)
        var handed: List<Child>? = null
        viewModel.whenFirstPageLoaded { handed = it }

        openGenre()
        viewModel.songList
        genreRequests[1].answer.value = songs(475, from = 26)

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
