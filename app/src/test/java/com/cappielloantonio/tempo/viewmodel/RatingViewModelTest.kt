package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import com.cappielloantonio.tempo.repository.RatingRepository
import com.cappielloantonio.tempo.repository.SongRepository
import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions

/** The rating dialog's song: only songs are rated (albums and artists never were). */
class RatingViewModelTest {
    private val songs = mock(SongRepository::class.java)
    private val ratings = mock(RatingRepository::class.java)
    private lateinit var viewModel: RatingViewModel

    @Before
    fun setUp() {
        viewModel = RatingViewModel(mock(Application::class.java), songs, ratings)
    }

    @Test
    fun theSongSetIsRated() {
        viewModel.setSong(Child(id = "s"))

        viewModel.rate(3)

        verify(ratings).rateSong("s", 3)
    }

    @Test
    fun withNothingSetNothingIsSent() {
        viewModel.rate(1)

        verifyNoInteractions(ratings)
    }

    @Test
    fun theLiveSongIsAskedForByItsId() {
        viewModel.setSong(Child(id = "s"))
        viewModel.liveSong

        verify(songs).getSong("s")
    }
}
