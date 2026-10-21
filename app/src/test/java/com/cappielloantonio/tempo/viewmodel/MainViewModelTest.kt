package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.database.dao.QueueDao
import com.cappielloantonio.tempo.repository.SystemRepository
import com.cappielloantonio.tempo.subsonic.Subsonic
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.util.ServerAddressCheck
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.MockedConstruction
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class MainViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private lateinit var database: FakeDatabase
    private lateinit var systems: MockedConstruction<SystemRepository>
    private lateinit var viewModel: MainViewModel

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        database = FakeDatabase()
        systems = mockConstruction(SystemRepository::class.java)
        Preferences.setServerId("server")
        viewModel = MainViewModel(mock(Application::class.java))
    }

    @After
    fun tearDown() {
        systems.close()
        database.close()
        app.close()
    }

    @Test
    fun choosingALibraryTellsTheScreensOnDisplay() {
        assertNull(viewModel.activeMusicFolderId.value)

        viewModel.setActiveMusicFolderId("3")

        assertEquals("3", viewModel.activeMusicFolderId.value)
        assertEquals("3", Preferences.getActiveMusicFolderId())
    }

    @Test
    fun everyLibraryArrivesAsNull() {
        viewModel.setActiveMusicFolderId("3")

        viewModel.setActiveMusicFolderId(Preferences.MUSIC_FOLDER_ALL)

        assertNull(viewModel.activeMusicFolderId.value)
    }

    @Test
    fun theQueueIsLoadedWhenTheTableHasRows() {
        val queue = database.dao(QueueDao::class.java)
        store.edit().putString("current_queue_id", "Q").apply()

        assertFalse(viewModel.isQueueLoaded)
        `when`(queue.count("Q")).thenReturn(4)
        assertTrue(viewModel.isQueueLoaded)
    }

    @Test
    fun theLocalAddressIsProbedThroughItsOwnClient() {
        val local = mock(Subsonic::class.java)
        Preferences.setLocalAddress("http://192.168.1.2")
        app.`when`<Subsonic> { App.getSubsonicClientFor("http://192.168.1.2") }.thenReturn(local)
        val answer = SystemRepository.PingAnswer { }

        viewModel.probeLocalAddress(answer)

        verify(systems.constructed()[0]).probe(local, ServerAddressCheck.PROBE_TIMEOUT_MS, answer)
    }
}
