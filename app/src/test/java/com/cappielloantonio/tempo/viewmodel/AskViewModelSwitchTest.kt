package com.cappielloantonio.tempo.viewmodel

import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.AppContainer
import com.cappielloantonio.tempo.sonic.SonicCall
import com.cappielloantonio.tempo.sonic.SonicRepository
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.FreshProcess
import com.cappielloantonio.tempo.util.AccountScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Shadows.shadowOf

/**
 * Ask's model hearing of an account switch off the main thread (final review, 2026-11-12). Without
 * InstantTaskExecutorRule, so LiveData checks its thread as on a device: the listener set its values
 * directly, which threw there (AccountScope logged it), and the old account's songs stayed.
 */
@RunWith(AndroidJUnit4::class)
class AskViewModelSwitchTest {
    private lateinit var server: FakeSubsonic
    private lateinit var store: ViewModelStore
    private lateinit var viewModel: AskViewModel
    private val sonic = mock(SonicRepository::class.java)
    private var cancelled = false

    @Before
    fun setUp() {
        FreshProcess.reset()
        // Other switch listeners (BlendStore's) read the app's preferences
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        doAnswer { SonicCall { cancelled = true } }.`when`(sonic).prompt(anyString(), anyInt(), anything())
        AppContainer.install(object : AppContainer() {
            override fun sonic() = this@AskViewModelSwitchTest.sonic
        })
        store = ViewModelStore()
        viewModel = ViewModelProvider(store, ViewModelProvider.NewInstanceFactory())[AskViewModel::class.java]
    }

    @After
    fun tearDown() {
        store.clear()
        server.close()
        FreshProcess.reset()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anything(): T { org.mockito.ArgumentMatchers.any<T>(); return null as T }

    @Test
    fun aSwitchOffTheMainThreadStillDropsTheCall() {
        viewModel.ask("drive")
        assertEquals(AskStatus.ASKING, viewModel.status.value)

        Thread { AccountScope.switched() }.apply { start(); join() }
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(cancelled)
        assertEquals(AskStatus.EMPTY, viewModel.status.value)
    }
}
