package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.MutableLiveData
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.AppContainer
import com.cappielloantonio.tempo.model.Chronology
import com.cappielloantonio.tempo.repository.AlbumRepository
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.ChronologyRepository
import com.cappielloantonio.tempo.repository.SongRepository
import com.cappielloantonio.tempo.testing.AppRule
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.nullable
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.annotation.SQLiteMode

/** Your top songs' full list: the library's readers may finish in any order (v1 review VM-7). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SongListPageTopSongsTest {
    @get:Rule val instantTaskExecutorRule = InstantTaskExecutorRule()
    @get:Rule val app = AppRule()

    private lateinit var library: InMemoryLibrary
    private val plays = MutableLiveData<List<Chronology>>()

    @Before
    fun setUp() {
        library = InMemoryLibrary().apply {
            stored(songs = listOf("older", "newer"))
            answerInPlace()
        }
        val chronology = mock(ChronologyRepository::class.java)
        `when`(chronology.getChronology(nullable(String::class.java), anyLong(), anyLong(), anyInt())).thenReturn(plays)
        AppContainer.install(mock(AppContainer::class.java).also { `when`(it.chronology()).thenReturn(chronology) })
    }

    @After
    fun tearDown() {
        AppContainer.install(null)
        library.close()
    }

    @Test
    fun anOlderListFinishingLastIsDropped() {
        val page = SongListPageViewModel(mock(Application::class.java), mock(SongRepository::class.java), mock(ArtistRepository::class.java), mock(AlbumRepository::class.java))
        page.title = Constants.MEDIA_CHRONOLOGY
        val songs = page.getSongList()
        songs.observeForever { }
        library.holdReads()
        plays.value = listOf(Chronology("older"))
        plays.value = listOf(Chronology("newer"))

        library.runNewestHeldRead()
        library.runNewestHeldRead()

        assertEquals(listOf("newer"), songs.value!!.map { it.id })
    }
}
