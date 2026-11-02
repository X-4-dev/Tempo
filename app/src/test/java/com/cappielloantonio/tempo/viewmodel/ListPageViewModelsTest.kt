package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.repository.AlbumRepository
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.DownloadRepository
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.mockito.MockedConstruction
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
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

    private lateinit var albumRepositories: MockedConstruction<AlbumRepository>
    private lateinit var artistRepositories: MockedConstruction<ArtistRepository>
    private lateinit var downloadRepositories: MockedConstruction<DownloadRepository>

    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    @Before
    fun setUp() {
        albumRepositories = mockConstruction(AlbumRepository::class.java) { repository, _ ->
            `when`(repository.getAlbums(anyString(), anyInt(), nullable(Int::class.javaObjectType), nullable(Int::class.javaObjectType))).thenAnswer {
                AlbumsRequest(it.getArgument(0), it.getArgument(1), it.getArgument(2), it.getArgument(3)).also(albumRequests::add).answer
            }
            `when`(repository.getStarredAlbums(anyBoolean(), anyInt())).thenReturn(starredAlbums)
        }
        artistRepositories = mockConstruction(ArtistRepository::class.java) { repository, _ ->
            `when`(repository.getStarredArtists(anyBoolean(), anyInt())).thenReturn(starredArtists)
        }
        downloadRepositories = mockConstruction(DownloadRepository::class.java)
    }

    @After
    fun tearDown() {
        downloadRepositories.close()
        artistRepositories.close()
        albumRepositories.close()
    }

    private fun albumPage(title: String) = AlbumListPageViewModel(mock(Application::class.java)).apply { this.title = title }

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
            val list = albumPage(title).getAlbumList(owner)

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
        albumPage(Constants.ALBUM_NEW_RELEASES).getAlbumList(owner)

        val year = Calendar.getInstance().get(Calendar.YEAR)
        val request = albumRequests.single()
        assertEquals("byYear", request.type)
        assertEquals(year, request.fromYear)
        assertEquals(year, request.toYear)
    }

    @Test
    fun newReleasesKeepTheReadsOrder() {
        // Sorted newest first with the read, off the main thread (LocalReadsTest; code health VM-3)
        val list = albumPage(Constants.ALBUM_NEW_RELEASES).getAlbumList(owner)

        albumRequests.single().answer.value = listOf(
            album("september", date(2026, 9)),
            album("march", date(2026, 3)),
            album("undated"),
        )

        assertEquals(listOf("september", "march", "undated"), list.value!!.map { it.id })
    }

    @Test
    fun newReleasesThatCantBeLoadedAnswerNull() {
        val list = albumPage(Constants.ALBUM_NEW_RELEASES).getAlbumList(owner)
        albumRequests.single().answer.value = null

        // The page says it couldn't load (DATA-1), rather than showing an empty list
        assertTrue(list.isInitialized)
        assertNull(list.value)
    }

    @Test
    fun starredAlbumsAreTheStarredListItself() {
        val list = albumPage(Constants.ALBUM_STARRED).getAlbumList(owner)

        assertSame(starredAlbums, list)
        assertTrue("no album list request", albumRequests.isEmpty())
    }

    @Test
    fun starredArtistsAreTheStarredListItself() {
        val page = ArtistListPageViewModel(mock(Application::class.java)).apply { title = Constants.ARTIST_STARRED }

        assertSame(starredArtists, page.getArtistList(owner))
    }
}
