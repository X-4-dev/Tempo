package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumList2
import com.cappielloantonio.tempo.testing.FakeCall
import com.cappielloantonio.tempo.testing.FakeSubsonic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mockito.mock

/** Library > Albums > See all: every album, 500 a page, in name order, until a short page. */
class AlbumCatalogueViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var viewModel: AlbumCatalogueViewModel

    @Before
    fun setUp() {
        server = FakeSubsonic()
        viewModel = AlbumCatalogueViewModel(mock(Application::class.java))
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun albums(count: Int, from: Int = 0) = (from until from + count).map { AlbumID3().apply { id = "al-$it" } }

    private fun FakeCall.replyAlbums(list: List<AlbumID3>) = reply { it.albumList2 = AlbumList2().apply { albums = list } }

    private fun shown() = viewModel.albumList.value!!.map { it.id }

    @Test
    fun theFirstPageIsTheFirst500ByName() {
        viewModel.loadAlbums()

        val first = server.only("getAlbumList2")
        assertEquals("alphabeticalByName", first.arg<String>(0))
        assertEquals(500, first.arg<Int>(1))
        assertEquals(0, first.arg<Int>(2))
        assertTrue(viewModel.loadingStatus.value!!)
    }

    @Test
    fun aFullPageAsksForTheNextOneUntilAShortPage() {
        viewModel.loadAlbums()
        server.last("getAlbumList2").replyAlbums(albums(500))

        assertEquals(500, server.last("getAlbumList2").arg<Int>(2))
        assertTrue(viewModel.loadingStatus.value!!)

        server.last("getAlbumList2").replyAlbums(albums(3, from = 500))
        assertEquals(2, server.count("getAlbumList2"))
        assertEquals(503, shown().size)
        assertEquals("al-502", shown().last())
        assertFalse(viewModel.loadingStatus.value!!)
    }

    @Test
    fun anEmptyPageAfterAFullOneEndsTheList() {
        viewModel.loadAlbums()
        server.last("getAlbumList2").replyAlbums(albums(500))
        server.last("getAlbumList2").replyAlbums(emptyList())

        assertEquals(500, shown().size)
        assertFalse(viewModel.loadingStatus.value!!)
        assertEquals(2, server.count("getAlbumList2"))
    }

    @Test
    fun leavingThePageStopsPaging() {
        viewModel.loadAlbums()
        server.last("getAlbumList2").replyAlbums(albums(500))

        viewModel.stopLoading()
        server.last("getAlbumList2").replyAlbums(albums(500, from = 500))

        assertEquals("the page that answered after leaving isn't added", 500, shown().size)
        assertEquals(2, server.count("getAlbumList2"))
        assertFalse(viewModel.loadingStatus.value!!)
    }

    @Test
    fun reopeningStartsAgainFromTheFirstPage() {
        viewModel.loadAlbums()
        server.last("getAlbumList2").replyAlbums(albums(3))

        viewModel.loadAlbums()
        assertTrue(shown().isEmpty())
        assertEquals(0, server.last("getAlbumList2").arg<Int>(2))
    }

    @Test
    fun aPageThatGetsNoAnswerEndsTheLoading() {
        // The spinner stayed up and the sort button disabled until the page was reopened
        viewModel.loadAlbums()
        server.last("getAlbumList2").replyAlbums(albums(500))
        server.last("getAlbumList2").fail()

        assertFalse(viewModel.loadingStatus.value!!)
        assertEquals("the albums already loaded stay", 500, shown().size)
        assertEquals(2, server.count("getAlbumList2"))
    }

    @Test
    fun aRefusedPageEndsTheLoading() {
        viewModel.loadAlbums()
        server.last("getAlbumList2").refuse(0, "error")

        assertFalse(viewModel.loadingStatus.value!!)
        assertTrue(shown().isEmpty())
        assertEquals(1, server.count("getAlbumList2"))
    }
}
