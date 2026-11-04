package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import com.cappielloantonio.tempo.repository.AlbumRepository
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.RatingRepository
import com.cappielloantonio.tempo.repository.RatingRepository.Kind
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
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions

class RatingViewModelTest {
    private val songs = mock(SongRepository::class.java)
    private val albums = mock(AlbumRepository::class.java)
    private val artists = mock(ArtistRepository::class.java)
    private val ratings = mock(RatingRepository::class.java)
    private lateinit var viewModel: RatingViewModel

    @Before
    fun setUp() {
        viewModel = RatingViewModel(mock(Application::class.java), songs, albums, artists, ratings)
    }

    @After
    fun tearDown() {
    }

    @Test
    fun theRatingGoesToWhateverWasSetLast() {
        viewModel.setSong(Child(id = "s"))
        viewModel.setAlbum(AlbumID3().apply { id = "al" })

        viewModel.rate(4)

        verify(ratings).rate(Kind.ALBUM, "al", 4)
        verify(ratings, never()).rate(eq(Kind.SONG), anyString(), anyInt())
        assertNull(viewModel.song)
    }

    @Test
    fun aSongArtistOrNothingIsRated() {
        viewModel.setSong(Child(id = "s"))
        viewModel.rate(3)
        viewModel.setArtist(ArtistID3().apply { id = "ar" })
        viewModel.rate(5)

        verify(ratings).rate(Kind.SONG, "s", 3)
        verify(ratings).rate(Kind.ARTIST, "ar", 5)
        assertNull(viewModel.album)
    }

    @Test
    fun withNothingSetNothingIsSent() {
        viewModel.rate(1)

        verifyNoInteractions(ratings)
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
