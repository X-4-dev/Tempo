package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.repository.DirectoryRepository
import com.cappielloantonio.tempo.subsonic.models.Directory
import org.junit.After
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedConstruction
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class DirectoryViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var directories: MockedConstruction<DirectoryRepository>
    private lateinit var viewModel: DirectoryViewModel

    @Before
    fun setUp() {
        directories = mockConstruction(DirectoryRepository::class.java) { repository, _ ->
            `when`(repository.getMusicDirectory(anyString())).thenAnswer { MutableLiveData<Directory>() }
        }
        viewModel = DirectoryViewModel(mock(Application::class.java))
    }

    @After
    fun tearDown() {
        directories.close()
    }

    private fun repository() = directories.constructed()[0]

    @Test
    fun thePageAndItsDownloadShareOneRequest() {
        val page = viewModel.loadMusicDirectory("a")
        (page as MutableLiveData<Directory>).value = Directory()

        val download = viewModel.loadMusicDirectory("a")

        assertSame(page, download)
        verify(repository(), times(1)).getMusicDirectory("a")
    }

    @Test
    fun aSubfolderHasItsOwnRequest() {
        val parent = viewModel.loadMusicDirectory("a")
        val child = viewModel.loadMusicDirectory("b")

        assertNotSame(parent, child)
        verify(repository()).getMusicDirectory("a")
        verify(repository()).getMusicDirectory("b")
    }
}
