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
import org.mockito.MockedConstruction
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.never
import org.mockito.Mockito.verify

class RatingViewModelTest {
    private lateinit var songs: MockedConstruction<SongRepository>
    private lateinit var albums: MockedConstruction<AlbumRepository>
    private lateinit var artists: MockedConstruction<ArtistRepository>
    private lateinit var viewModel: RatingViewModel

    @Before
    fun setUp() {
        songs = mockConstruction(SongRepository::class.java)
        albums = mockConstruction(AlbumRepository::class.java)
        artists = mockConstruction(ArtistRepository::class.java)
        viewModel = RatingViewModel(mock(Application::class.java))
    }

    @After
    fun tearDown() {
        artists.close()
        albums.close()
        songs.close()
    }

    @Test
    fun theRatingGoesToWhateverWasSetLast() {
        viewModel.setSong(Child(id = "s"))
        viewModel.setAlbum(AlbumID3().apply { id = "al" })

        viewModel.rate(4)

        verify(albums.constructed()[0]).setRating("al", 4)
        verify(songs.constructed()[0], never()).setRating(anyString(), anyInt())
        assertNull(viewModel.song)
    }

    @Test
    fun aSongArtistOrNothingIsRated() {
        viewModel.setSong(Child(id = "s"))
        viewModel.rate(3)
        viewModel.setArtist(ArtistID3().apply { id = "ar" })
        viewModel.rate(5)

        verify(songs.constructed()[0]).setRating("s", 3)
        verify(artists.constructed()[0]).setRating("ar", 5)
        assertNull(viewModel.album)
    }

    @Test
    fun withNothingSetNothingIsSent() {
        viewModel.rate(1)

        verify(songs.constructed()[0], never()).setRating(anyString(), anyInt())
        verify(albums.constructed()[0], never()).setRating(anyString(), anyInt())
        verify(artists.constructed()[0], never()).setRating(anyString(), anyInt())
    }

    @Test
    fun theLiveItemIsAskedForByItsId() {
        viewModel.setSong(Child(id = "s"))
        viewModel.liveSong
        viewModel.setAlbum(AlbumID3().apply { id = "al" })
        viewModel.liveAlbum
        viewModel.setArtist(ArtistID3().apply { id = "ar" })
        viewModel.liveArtist

        verify(songs.constructed()[0]).getSong("s")
        verify(albums.constructed()[0]).getAlbum("al")
        verify(artists.constructed()[0]).getArtist("ar")
    }
}
