package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.testing.FakePreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.MockedStatic
import org.mockito.Mockito.CALLS_REAL_METHODS
import org.mockito.Mockito.mockStatic

/**
 * Switching account (code health NET-2, NET-3): the real App.getSubsonicClientInstance and
 * refreshSubsonicClient over in-memory preferences.
 */
class AccountScopeTest {
    private lateinit var app: MockedStatic<App>
    private lateinit var prefs: FakePreferences
    private var cleared = 0

    @Before
    fun setUp() {
        app = mockStatic(App::class.java, CALLS_REAL_METHODS)
        prefs = FakePreferences.installOn(app)
        signIn("server-1", "anna", "https://music.example")
        App.refreshSubsonicClient()
        AccountScope.onSwitch { cleared++ }
    }

    @After
    fun tearDown() {
        app.close()
    }

    private fun signIn(serverId: String?, user: String?, address: String?) {
        prefs.edit()
            .putString("server_id", serverId)
            .putString("user", user)
            .putString("server", address)
            .putString("in_use_server_address", address)
            .putString("password", if (user == null) null else "sesame")
            .apply()
    }

    @Test
    fun anAddressSwitchKeepsTheAccountsState() {
        // Local <-> public: starred lists and loves stayed cleared until reloaded each time
        val epoch = AccountScope.epoch()
        prefs.edit().putString("in_use_server_address", "http://192.168.1.2:4533").apply()

        App.refreshSubsonicClient()

        assertEquals(0, cleared)
        assertTrue(AccountScope.isCurrent(epoch))
        assertTrue(App.getSubsonicClientInstance(false).url.startsWith("http://192.168.1.2:4533"))
    }

    @Test
    fun anotherUserOrServerIsAnotherAccount() {
        val epoch = AccountScope.epoch()

        signIn("server-1", "bob", "https://music.example")
        App.refreshSubsonicClient()
        assertEquals(1, cleared)
        assertFalse(AccountScope.isCurrent(epoch))

        signIn("server-2", "bob", "https://other.example")
        App.refreshSubsonicClient()
        assertEquals(2, cleared)
    }

    @Test
    fun signingOutIsASwitchToo() {
        signIn(null, null, null)

        App.refreshSubsonicClient()

        assertEquals(1, cleared)
    }

    @Test
    fun thePublicClientIsKeptUntilTheSharedOneIsReplaced() {
        val first = App.getSubsonicPublicClientInstance()
        assertSame(first, App.getSubsonicPublicClientInstance())

        App.refreshSubsonicClient()

        assertNotSame(first, App.getSubsonicPublicClientInstance())
    }

    @Test
    fun aRemovedListenerIsNotRun() {
        var ran = 0
        val listener = Runnable { ran++ }
        AccountScope.onSwitch(listener)
        AccountScope.removeOnSwitch(listener)
        AccountScope.switched()
        assertEquals(0, ran)
    }
}
