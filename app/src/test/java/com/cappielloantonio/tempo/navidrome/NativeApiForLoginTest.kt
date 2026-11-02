package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.testing.FakePreferences
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic

/**
 * A native API client bound to one login (code health LIB-R1): the library sync's address and
 * password followed whichever login was current while its token stayed the first one's, so a
 * switch mid-sync sent one account's token to another's address.
 */
class NativeApiForLoginTest {
    private lateinit var app: MockedStatic<App>
    private lateinit var prefs: FakePreferences

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        prefs = FakePreferences.installOn(app)
        signIn("server-a", "anna", "http://127.0.0.1:9")
    }

    @After
    fun tearDown() {
        app.close()
    }

    private fun signIn(serverId: String, user: String, address: String) {
        prefs.edit().putString("server_id", serverId).putString("user", user)
            .putString("in_use_server_address", address).putString("password", "secret-of-$user").apply()
    }

    @Test
    fun afterASwitchToAnotherLoginItSendsNothing() {
        val api = NativeApi.forLogin("server-a", "anna", OkHttpClient())
        assertTrue(NativeApi.isInUse("server-a", "anna"))

        signIn("server-b", "bob", "https://b.example")

        assertFalse(NativeApi.isInUse("server-a", "anna"))
        try {
            api.scanStatus()
            fail("a request went out for a login no longer in use")
        } catch (e: NativeApiException.SignInAgain) {
            // No address: nothing was sent, to B's address or any other
        }
    }
}
