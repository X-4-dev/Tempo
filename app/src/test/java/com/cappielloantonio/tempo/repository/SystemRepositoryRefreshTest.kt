package com.cappielloantonio.tempo.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.Sonic
import com.cappielloantonio.tempo.util.AccountScope
import com.cappielloantonio.tempo.util.OpenSubsonicExtensionsUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLooper

/**
 * Re-reading the extension list during a session (plan 3): Navidrome advertises AudioMuse's engines
 * only once its first poll ends, so a list read at that moment misses them (handoff §7.2).
 */
@RunWith(AndroidJUnit4::class)
class SystemRepositoryRefreshTest {
    private lateinit var server: FakeSubsonic
    private val repository = SystemRepository()

    @Before
    fun setUp() {
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        Sonic.advertise()
        // Each test starts unthrottled: an account switch forgets the last refresh
        AccountScope.switched()
    }

    @After
    fun tearDown() = server.close()

    private fun extension(name: String) = OpenSubsonicExtension().apply { this.name = name; versions = listOf(1) }

    @Test
    fun refreshSavesTheNewExtensionList() {
        var done = 0
        repository.refreshExtensions { done++ }
        server.only("getOpenSubsonicExtensions").reply { it.openSubsonicExtensions = listOf(extension("audioMuseClap")) }
        ShadowLooper.idleMainLooper()
        assertTrue(OpenSubsonicExtensionsUtil.isAudioMuseClapAvailable())
        assertEquals(1, done)
    }

    @Test
    fun aSecondRefreshWithinAMinuteSendsNothing() {
        repository.refreshExtensions { }
        server.only("getOpenSubsonicExtensions").reply { it.openSubsonicExtensions = emptyList() }
        ShadowLooper.idleMainLooper()
        var done = 0
        repository.refreshExtensions { done++ }
        ShadowLooper.idleMainLooper()
        assertEquals(1, server.count("getOpenSubsonicExtensions"))
        assertEquals(1, done)
    }

    @Test
    fun anAccountSwitchAllowsARefreshAtOnce() {
        repository.refreshExtensions { }
        server.only("getOpenSubsonicExtensions").reply { it.openSubsonicExtensions = emptyList() }
        AccountScope.switched()
        repository.refreshExtensions { }
        assertEquals(2, server.count("getOpenSubsonicExtensions"))
    }

    @Test
    fun aFailedRefreshKeepsTheOldListAndStillCallsBack() {
        Sonic.advertise("audioMuseClap")
        var done = 0
        repository.refreshExtensions { done++ }
        server.only("getOpenSubsonicExtensions").fail()
        ShadowLooper.idleMainLooper()
        assertTrue(OpenSubsonicExtensionsUtil.isAudioMuseClapAvailable())
        assertEquals(1, done)
    }

    @Test
    fun anAnswerWithoutAListKeepsTheOldOne() {
        Sonic.advertise("audioMuseClap")
        repository.refreshExtensions { }
        server.only("getOpenSubsonicExtensions").reply { }
        ShadowLooper.idleMainLooper()
        assertTrue(OpenSubsonicExtensionsUtil.isAudioMuseClapAvailable())
        assertFalse(OpenSubsonicExtensionsUtil.isAudioMuseLlmAvailable())
    }
}
