package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.model.DownloadStack
import com.cappielloantonio.tempo.repository.DownloadRepository
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.Sections
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.annotation.SQLiteMode

/** Downloads grouped by genre use each song's main sound genre from the library (spec 2026-11-22 §5.4). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class DownloadSoundGenresTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    // The app started, as on a phone (preferences)
    private val screens = com.cappielloantonio.tempo.testing.Screens()
    private val library = InMemoryLibrary()
    private val downloads = MutableLiveData<List<Download>>()
    private val repository = mock(DownloadRepository::class.java).also { `when`(it.liveDownload).thenReturn(downloads) }

    @After
    fun tearDown() {
        library.close()
        screens.close()
    }

    private fun rowsOf(viewModel: DownloadViewModel): List<String> =
        viewModel.rows(DownloadStack(Constants.DOWNLOAD_TYPE_GENRE, null), viewModel.getDownloadedTracks().value).rows.map { it.key }

    @Test
    fun genreGroupsUseTheLibrarysSoundGenres() {
        library.seed {
            album(AlbumRow(id = "al", name = "Al"))
            song(SongRow(id = "s1", albumId = "al", title = "One"))
            soundGenres("s1", "Jazz", "Bebop")
            genreTree(Triple("Jazz", null, false), Triple("Bebop", "Jazz", false))
            soundSource()
        }
        val viewModel = Sections.observed(DownloadViewModel(ApplicationProvider.getApplicationContext<Application>(), repository))
        viewModel.getDownloadedTracks()

        downloads.value = listOf(Download("s1"))
        library.idle()

        assertEquals(listOf("Bebop"), rowsOf(viewModel))
    }
}
