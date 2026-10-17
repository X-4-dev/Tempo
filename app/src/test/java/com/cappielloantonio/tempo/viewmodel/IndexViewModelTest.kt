package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.repository.DirectoryRepository
import com.cappielloantonio.tempo.subsonic.models.Indexes
import org.junit.After
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.isNull
import org.mockito.MockedConstruction
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.`when`

class IndexViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val local = MutableLiveData(Indexes())
    private lateinit var directories: MockedConstruction<DirectoryRepository>

    @Before
    fun setUp() {
        directories = mockConstruction(DirectoryRepository::class.java) { repository, _ ->
            `when`(repository.getIndexes(org.mockito.ArgumentMatchers.eq("1"), isNull())).thenReturn(local)
        }
    }

    @After
    fun tearDown() {
        directories.close()
    }

    // The folder's index is read from the local copy (plan deviation 26), no longer a kept server answer
    @Test
    fun theFolderPageShowsTheLocalIndex() {
        assertSame(local, IndexViewModel(mock(Application::class.java)).getIndexes("1"))
    }
}
