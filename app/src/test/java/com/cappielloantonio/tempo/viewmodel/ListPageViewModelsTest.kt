package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.repository.AlbumRepository
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.DownloadRepository
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.nullable
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.Calendar
import java.util.Date

/** The "See all" album and artist lists opened from Home and Library. */
class ListPageViewModelsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private class AlbumsRequest(val type: String, val size: Int, val fromYear: Int?, val toYear: Int?) {
        val answer = MutableLiveData<List<AlbumID3>>()
    }

    private val albumRequests = mutableListOf<AlbumsRequest>()
    private val starredAlbums = MutableLiveData<List<AlbumID3>>()
    private val starredArtists = MutableLiveData<List<ArtistID3>>()

    private val albumRepositories = mock(AlbumRepository::class.java)
    private val artistRepositories = mock(ArtistRepository::class.java)
    private val downloadRepositories = mock(DownloadRepository::class.java)

    @Before
    fun setUp() {
        `when`(albumRepositories.getAlbums(anyString(), anyInt(), nullable(Int::class.javaObjectType), nullable(Int::class.javaObjectType))).thenAnswer {
            AlbumsRequest(it.getArgument(0), it.getArgument(1), it.getArgument(2), it.getArgument(3)).also(albumRequests::add).answer
        }
        `when`(albumRepositories.getStarredAlbums(anyBoolean(), anyInt())).thenReturn(starredAlbums)
        `when`(artistRepositories.getStarredArtists(anyBoolean(), anyInt())).thenReturn(starredArtists)
    }

    @After
    fun tearDown() {
    }

    private fun albumPage(title: String) = AlbumListPageViewModel(mock(Application::class.java), albumRepositories, downloadRepositories).apply { this.title = title }

    private fun album(id: String, created: Date? = null) = AlbumID3().apply { this.id = id; this.created = created }

    private fun date(year: Int, month: Int) = Calendar.getInstance().apply { clear(); set(year, month - 1, 1) }.time

    @Test
    fun eachHomeSectionAsksForItsOwnKindOfList() {
        for ((title, type) in listOf(
            Constants.ALBUM_RECENTLY_PLAYED to "recent",
            Constants.ALBUM_MOST_PLAYED to "frequent",
            Constants.ALBUM_RECENTLY_ADDED to "newest",
        )) {
            albumRequests.clear()
            val list = albumPage(title).getAlbumList().also { it.observeForever { } }

            val request = albumRequests.single()
            assertEquals(title, type, request.type)
            assertEquals(title, 500, request.size)

            val answer = listOf(album("a1"), album("a2"))
            request.answer.value = answer
            assertEquals(title, answer, list.value)
        }
    }

    @Test
    fun newReleasesAreThisYearsAlbums() {
        albumPage(Constants.ALBUM_NEW_RELEASES).getAlbumList()

        val year = Calendar.getInstance().get(Calendar.YEAR)
        val request = albumRequests.single()
        assertEquals("byYear", request.type)
        assertEquals(year, request.fromYear)
        assertEquals(year, request.toYear)
    }

    @Test
    fun newReleasesKeepTheReadsOrder() {
        // Sorted newest first with the read, off the main thread (LocalReadsTest; code health VM-3)
        val list = albumPage(Constants.ALBUM_NEW_RELEASES).getAlbumList().also { it.observeForever { } }

        albumRequests.single().answer.value = listOf(
            album("september", date(2026, 9)),
            album("march", date(2026, 3)),
            album("undated"),
        )

        assertEquals(listOf("september", "march", "undated"), list.value!!.map { it.id })
    }

    @Test
    fun newReleasesThatCantBeLoadedAnswerNull() {
        val list = albumPage(Constants.ALBUM_NEW_RELEASES).getAlbumList().also { it.observeForever { } }
        albumRequests.single().answer.value = null

        // The page says it couldn't load (DATA-1), rather than showing an empty list
        assertTrue(list.isInitialized)
        assertNull(list.value)
    }

    // ---- Asked once per view model (v1 review VM-5) -----------------------------------------------

    @Test
    fun aRotationOrABackToTheListAsksTheServerNothingAgain() {
        val page = albumPage(Constants.ALBUM_MOST_PLAYED)
        val first = page.getAlbumList().also { it.observeForever { } }
        albumRequests.single().answer.value = listOf(album("a1"))

        // The page's view made again: the 500-album request was sent again
        val again = page.getAlbumList()

        assertSame(first, again)
        assertEquals(1, albumRequests.size)
        assertEquals(listOf("a1"), again.value!!.map { it.id })
    }

    @Test
    fun beforeTheAnswerTheListHasNoValueNotAnEmptyOne() {
        // An empty list first read "0 albums" in the subtitle
        val list = albumPage(Constants.ALBUM_MOST_PLAYED).getAlbumList().also { it.observeForever { } }

        assertFalse(list.isInitialized)
    }

    @Test
    fun aListThatCouldNotBeLoadedIsAskedForAgain() {
        val page = albumPage(Constants.ALBUM_RECENTLY_ADDED)
        page.getAlbumList().also { it.observeForever { } }
        albumRequests.single().answer.value = null

        page.getAlbumList()

        assertEquals(2, albumRequests.size)
    }

    @Test
    fun theStarredAlbumsAreReadAgainForAStarChangedSince() {
        val page = albumPage(Constants.ALBUM_STARRED)
        page.getAlbumList()
        page.getAlbumList()

        verify(albumRepositories, times(2)).getStarredAlbums(false, -1)
    }

    @Test
    fun starredAlbumsAreTheStarredListItself() {
        val list = albumPage(Constants.ALBUM_STARRED).getAlbumList().also { it.observeForever { } }

        assertSame(starredAlbums, list)
        assertTrue("no album list request", albumRequests.isEmpty())
    }

    @Test
    fun starredArtistsAreTheStarredListItself() {
        val page = ArtistListPageViewModel(mock(Application::class.java), artistRepositories).apply { title = Constants.ARTIST_STARRED }

        assertSame(starredArtists, page.getArtistList())
    }
}
