package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.repository.MusicIndexCache
import com.cappielloantonio.tempo.subsonic.models.Indexes
import org.junit.After
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`

class IndexViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var caches: MockedStatic<MusicIndexCache>
    private val cache = mock(MusicIndexCache::class.java)

    @Before
    fun setUp() {
        caches = mockStatic(MusicIndexCache::class.java)
        caches.`when`<MusicIndexCache> { MusicIndexCache.getInstance() }.thenReturn(cache)
    }

    @After
    fun tearDown() {
        caches.close()
    }

    @Test
    fun theFolderPageShowsTheKeptIndex() {
        val kept = MutableLiveData(Indexes())
        `when`(cache.get("1")).thenReturn(kept)

        assertSame(kept, IndexViewModel(mock(Application::class.java)).getIndexes("1"))
    }
}
