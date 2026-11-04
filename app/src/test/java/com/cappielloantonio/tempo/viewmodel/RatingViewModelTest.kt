package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import com.cappielloantonio.tempo.repository.AlbumRepository
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.SongRepository
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify

class RatingViewModelTest {
    private val songs = mock(SongRepository::class.java)
    private val albums = mock(AlbumRepository::class.java)
    private val artists = mock(ArtistRepository::class.java)
    private lateinit var viewModel: RatingViewModel

    @Before
    fun setUp() {
        viewModel = RatingViewModel(mock(Application::class.java), songs, albums, artists)
    }

    @After
    fun tearDown() {
    }

    @Test
    fun theRatingGoesToWhateverWasSetLast() {
        viewModel.setSong(Child(id = "s"))
        viewModel.setAlbum(AlbumID3().apply { id = "al" })

        viewModel.rate(4)

        verify(albums).setRating("al", 4)
        verify(songs, never()).setRating(anyString(), anyInt())
        assertNull(viewModel.song)
    }

    @Test
    fun aSongArtistOrNothingIsRated() {
        viewModel.setSong(Child(id = "s"))
        viewModel.rate(3)
        viewModel.setArtist(ArtistID3().apply { id = "ar" })
        viewModel.rate(5)

        verify(songs).setRating("s", 3)
        verify(artists).setRating("ar", 5)
        assertNull(viewModel.album)
    }

    @Test
    fun withNothingSetNothingIsSent() {
        viewModel.rate(1)

        verify(songs, never()).setRating(anyString(), anyInt())
        verify(albums, never()).setRating(anyString(), anyInt())
        verify(artists, never()).setRating(anyString(), anyInt())
    }

    @Test
    fun theLiveItemIsAskedForByItsId() {
        viewModel.setSong(Child(id = "s"))
        viewModel.liveSong
        viewModel.setAlbum(AlbumID3().apply { id = "al" })
        viewModel.liveAlbum
        viewModel.setArtist(ArtistID3().apply { id = "ar" })
        viewModel.liveArtist

        verify(songs).getSong("s")
        verify(albums).getAlbum("al")
        verify(artists).getArtist("ar")
    }
}
