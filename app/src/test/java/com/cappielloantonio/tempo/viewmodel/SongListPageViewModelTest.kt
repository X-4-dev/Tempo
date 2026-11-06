package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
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
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class SongListPageViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private class GenreRequest(val size: Int, val answer: MutableLiveData<List<Child>>, val onFailure: Runnable, val leftOut: Set<String> = emptySet())

    private class DecadeRequest(
        val fromYear: Int, val toYear: Int, val count: Int, val shown: Set<String>,
        val answer: AlbumRepository.YearAlbums, val onFailure: Runnable
    )

    private val songs = mock(SongRepository::class.java)
    private val artists = mock(ArtistRepository::class.java)
    private val albums = mock(AlbumRepository::class.java)

    // What the page asked for, in order, for the test to answer
    private val genreRequests = mutableListOf<GenreRequest>()
    private val decadeRequests = mutableListOf<DecadeRequest>()
    private val trackRequests = mutableListOf<AlbumRepository.AlbumsTracksCallback>()

    private lateinit var viewModel: SongListPageViewModel

    @Before
    fun setUp() {
        `when`(songs.getRandomSampleWithGenre(anyInt(), any(), any(), anyString(), any())).thenAnswer {
            MutableLiveData<List<Child>>().also { answer -> genreRequests.add(GenreRequest(it.getArgument(0), answer, it.getArgument(4))) }
        }
        `when`(songs.getRandomSampleWithGenre(anyInt(), any(), any(), anyString(), any<Set<String>>(), any())).thenAnswer {
            MutableLiveData<List<Child>>().also { answer -> genreRequests.add(GenreRequest(it.getArgument(0), answer, it.getArgument(5), HashSet(it.getArgument<Set<String>>(4)))) }
        }
        doAnswer {
            trackRequests.add(it.getArgument(1))
            null
        }.`when`(albums).getTracksOfAlbums(anyList(), any())
        doAnswer {
            decadeRequests.add(DecadeRequest(it.getArgument(0), it.getArgument(1), it.getArgument(2), HashSet(it.getArgument<Set<String>>(3)), it.getArgument(4), it.getArgument(5)))
            null
        }.`when`(albums).getRandomAlbumsOfYears(anyInt(), anyInt(), anyInt(), any(), any(), any())
        viewModel = newPage()
    }

    // Each page has its own view model (code health VM-4)
    private fun newPage() = SongListPageViewModel(mock(Application::class.java), songs, artists, albums)

    @After
    fun tearDown() {
    }

    private fun songRepository() = songs

    private fun songs(count: Int, from: Int = 1) = (from until from + count).map { Child(id = "$it") }

    private fun album(id: String) = AlbumID3().apply { this.id = id }

    private fun openGenre() {
        viewModel.genre = Genre().apply { genre = "Jazz" }
        viewModel.title = Constants.MEDIA_BY_GENRE
        viewModel.pageDrawn()
    }

    private fun openDecade() {
        viewModel.year = 1990
        viewModel.title = Constants.MEDIA_BY_YEAR
        viewModel.pageDrawn()
    }

    @Test
    fun eachKindOfListComesFromItsRequest() {
        openGenre()
        viewModel.songList
        // No year range: 0 to 3000 changed nothing but made the server's query several times slower
        verify(songRepository()).getRandomSampleWithGenre(eq(500), isNull(), isNull(), eq("Jazz"), any())

        viewModel = newPage()
        viewModel.artist = ArtistID3().apply { id = "ar-1"; name = "Name" }
        viewModel.title = Constants.MEDIA_BY_ARTIST
        viewModel.pageDrawn()
        viewModel.songList
        verify(artists).getTopSongs("ar-1", 50)

        viewModel = newPage()
        openDecade()
        viewModel.songList
        assertEquals(1, decadeRequests.size)
        assertEquals(listOf(1990, 1999, 500), decadeRequests[0].let { listOf(it.fromYear, it.toYear, it.count) })
        verify(songRepository(), never()).getRandomSample(anyInt(), any(), any())

        viewModel = newPage()
        viewModel.title = Constants.MEDIA_STARRED
        viewModel.pageDrawn()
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
    fun aGenrePageDrawnAgainKeepsItsSongs() {
        openGenre()
        val list = viewModel.songList

        viewModel.pageDrawn()

        assertSame(list, viewModel.songList)
        verify(songRepository()).getRandomSampleWithGenre(eq(500), isNull(), isNull(), eq("Jazz"), any())
    }

    @Test
    fun aDecadePageDrawnAgainKeepsItsSongs() {
        openDecade()
        val list = viewModel.songList

        viewModel.pageDrawn()

        assertSame(list, viewModel.songList)
        assertEquals(1, decadeRequests.size)
    }

    @Test
    fun aFailedGenrePageDrawnAgainAsksAgain() {
        openGenre()
        viewModel.songList
        genreRequests[0].onFailure.run()

        viewModel.pageDrawn()
        viewModel.songList

        verify(songRepository(), times(2)).getRandomSampleWithGenre(eq(500), isNull(), isNull(), eq("Jazz"), any())
    }

    @Test
    fun theStarredPageDrawnAgainReadsItsSongsAfresh() {
        // A star taken off on a page opened from here must not be shown after Back
        viewModel.title = Constants.MEDIA_STARRED
        viewModel.pageDrawn()
        viewModel.songList

        viewModel.pageDrawn()
        viewModel.songList

        verify(songRepository(), times(2)).getStarredSongs(false, -1)
    }

    // Decades

    @Test
    fun aDecadeIsOneSongFromEachOfItsRandomAlbums() {
        openDecade()
        viewModel.decadeFirstAlbums = 3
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
    }

    // Y6: fewer albums than asked for are all the decade has, so its count has no "+" to lose
    @Test
    fun aDecadeSmallerThanAPageSaysSoAsItArrives() {
        openDecade()
        val heard = mutableListOf<Boolean>()
        viewModel.songList.observeForever { if (it != null) heard += viewModel.hasMorePages() }

        decadeRequests[0].answer.onAlbums(listOf(album("a"), album("b")))
        trackRequests[0].onSongsCollected(songs(2))

        assertEquals(listOf(false), heard)
    }

    @Test
    fun aDecadesShortNextPageIsItsLast() {
        openDecade()
        viewModel.decadeFirstAlbums = 1
        val list = viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a")))
        trackRequests[0].onSongsCollected(songs(1))
        val heard = mutableListOf<Boolean>()
        list.observeForever { heard += viewModel.hasMorePages() }

        viewModel.getSongsByPage()
        decadeRequests[1].answer.onAlbums(listOf(album("b")))
        trackRequests[1].onSongsCollected(songs(1, from = 2))

        assertEquals(listOf(true, false), heard)
        assertEquals(2, list.value?.size)
    }

    @Test
    fun scrollingBeforeTheDecadesFirstPageAsksForNothing() {
        openDecade()
        viewModel.songList

        viewModel.getSongsByPage()

        assertEquals(1, decadeRequests.size)
    }

    @Test
    fun aDecadesNextPageAddsAlbumsNotShownYet() {
        openDecade()
        viewModel.decadeFirstAlbums = 2
        val list = viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a"), album("b")))
        trackRequests[0].onSongsCollected(songs(5))

        viewModel.getSongsByPage()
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
        viewModel.decadeFirstAlbums = 1
        viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a")))
        trackRequests[0].onSongsCollected(songs(5))
        viewModel.getSongsByPage()

        decadeRequests[1].answer.onAlbums(emptyList())

        assertFalse(viewModel.hasMorePages())
        viewModel.getSongsByPage()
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
        viewModel.decadeFirstAlbums = 1
        viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a")))
        trackRequests[0].onSongsCollected(songs(5))

        viewModel.getSongsByPage()
        decadeRequests[1].onFailure.run()

        assertEquals(false, viewModel.songListFailed.value)
        assertFalse(viewModel.hasMorePages())
    }

    @Test
    fun aDecadePageWhoseAlbumsAllFailLeavesTheListAsItWas() {
        openDecade()
        viewModel.decadeFirstAlbums = 1
        val list = viewModel.songList
        decadeRequests[0].answer.onAlbums(listOf(album("a")))
        trackRequests[0].onSongsCollected(songs(5))
        viewModel.getSongsByPage()
        decadeRequests[1].answer.onAlbums(listOf(album("b")))

        trackRequests[1].onSongsCollected(emptyList())

        assertEquals(false, viewModel.songListFailed.value)
        assertEquals(5, list.value?.size)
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

        viewModel.pageDrawn()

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

    // Y6: the page reads the count as the list arrives; "500 songs" opening, "500+ songs" after Back
    // Review of Y6: random pages that could repeat the list's songs ended paging on a page of
    // repeats, and the count then read a firm "500" with songs still to come
    @Test
    fun aGenresNextPageLeavesOutTheSongsShown() {
        val list = genreSampleOf500()

        viewModel.getSongsByPage()

        assertEquals(list.value?.map { it.id }?.toSet(), genreRequests[1].leftOut)
    }

    @Test
    fun aShortGenrePageEndsThePagingAsItArrives() {
        val list = genreSampleOf500()
        val heard = mutableListOf<Boolean>()
        viewModel.getSongsByPage()
        list.observeForever { heard += viewModel.hasMorePages() }

        genreRequests[1].answer.value = songs(40, from = 501)

        assertEquals(listOf(true, false), heard)
        assertEquals(540, list.value?.size)
    }

    @Test
    fun aFullGenreSampleSaysSoAsItArrives() {
        openGenre()
        val heard = mutableListOf<Boolean>()
        viewModel.songList.observeForever { if (it != null) heard += viewModel.hasMorePages() }

        genreRequests[0].answer.value = songs(500)

        assertEquals(listOf(true), heard)
    }

    // Y6: the last page brings nothing, so nothing told the page its "+" had stopped being true
    @Test
    fun theListIsToldWhenPagingEnds() {
        val list = genreSampleOf500()
        val heard = mutableListOf<Boolean>()
        list.observeForever { heard += viewModel.hasMorePages() }

        viewModel.getSongsByPage()
        genreRequests[1].answer.value = songs(100, from = 1)

        assertEquals(listOf(true, false), heard)
    }

    // A page that fails adds nothing, and no more are asked for: the "+" goes, as a decade's does
    @Test
    fun aFailedGenrePageEndsThePaging() {
        val list = genreSampleOf500()
        val heard = mutableListOf<Boolean>()
        list.observeForever { heard += viewModel.hasMorePages() }

        viewModel.getSongsByPage()
        genreRequests[1].onFailure.run()

        assertEquals(listOf(true, false), heard)
        assertEquals(false, viewModel.songListFailed.value)
    }

    @Test
    fun aGenreSmallerThanAPageHasNoMorePages() {
        openGenre()
        val list = viewModel.songList

        genreRequests[0].answer.value = songs(120)

        assertEquals(120, list.value?.size)
        assertFalse(viewModel.hasMorePages())
        viewModel.getSongsByPage()
        assertEquals(1, genreRequests.size)
    }

    @Test
    fun scrollingBeforeTheGenresFirstPageAsksForNothing() {
        openGenre()
        viewModel.songList

        viewModel.getSongsByPage()

        assertEquals(1, genreRequests.size)
    }

    @Test
    fun aFullGenreSampleLoadsMoreRandomSongsOntoIt() {
        val list = genreSampleOf500()

        viewModel.getSongsByPage()
        verify(songRepository()).getRandomSampleWithGenre(eq(100), isNull(), isNull(), eq("Jazz"), any<Set<String>>(), any())
        // 490 to 589: the first eleven were on the list already
        genreRequests[1].answer.value = songs(100, from = 490)

        assertEquals(589, list.value?.size)
        assertEquals(589, list.value?.map { it.id }?.toSet()?.size)
    }

    @Test
    fun aGenrePageWithNothingNewStopsPaging() {
        val list = genreSampleOf500()

        viewModel.getSongsByPage()
        genreRequests[1].answer.value = songs(100, from = 1)

        assertEquals(500, list.value?.size)
        assertFalse(viewModel.hasMorePages())
        viewModel.getSongsByPage()
        assertEquals(2, genreRequests.size)
    }

    @Test
    fun aNextPageAnsweredAfterANewBatchIsDropped() {
        val list = genreSampleOf500()
        viewModel.getSongsByPage()

        viewModel.reloadSongList()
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
    fun aShuffleWaitingGetsTheFirstPageAfterAnotherPageOpens() {
        // Each page has its own view model. MediaManager.addToMix drops the songs if something else started.
        openGenre()
        viewModel.songList
        var handed: List<Child>? = null
        viewModel.whenFirstPageLoaded { handed = it }
        val waiting = genreRequests[0]

        viewModel = newPage()
        openGenre()
        viewModel.songList
        waiting.answer.value = songs(500)

        assertEquals(500, handed?.size)
    }

    @Test
    fun otherListsHaveNoPages() {
        viewModel.title = Constants.MEDIA_STARRED
        viewModel.pageDrawn()
        viewModel.songList

        viewModel.getSongsByPage()

        assertFalse(viewModel.hasMorePages())
        assertEquals(0, genreRequests.size)
        assertEquals(0, decadeRequests.size)
    }
}
