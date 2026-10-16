package com.cappielloantonio.tempo.repository

import android.content.Context
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.interfaces.SystemCallback
import com.cappielloantonio.tempo.subsonic.base.ApiResponse
import com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic

// Robolectric for the refusal's text (a string resource)
@RunWith(AndroidJUnit4::class)
class SystemRepositoryRequestsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var preferences: MockedStatic<Preferences>
    private val repository = SystemRepository()

    private val results = mutableListOf<String>()
    private val credentials = object : SystemCallback {
        override fun onError(exception: Exception) {
            results.add("error " + exception.message)
        }

        override fun onSuccess(password: String?, token: String?, salt: String?) {
            results.add("ok $password $token $salt")
        }
    }

    @Before
    fun setUp() {
        server = FakeSubsonic()
        // Every preference at its default (0 / false): ping still gets a deadline (at least 1 s)
        preferences = mockStatic(Preferences::class.java)
        server.app.`when`<Context> { App.getContext() }.thenReturn(ApplicationProvider.getApplicationContext())
    }

    @After
    fun tearDown() {
        preferences.close()
        server.close()
    }

    @Test
    fun acceptedCredentialsAreTheOnesTheRequestCarried() {
        repository.checkUserCredential(credentials)

        server.only("ping").reply({ it.type = "navidrome" }, "http://localhost/rest/ping?u=me&t=token&s=salt")

        assertEquals(listOf("ok null token salt"), results)
    }

    @Test
    fun aServerThatIsNotNavidromeIsRefusedWithItsType() {
        repository.checkUserCredential(credentials)

        server.only("ping").reply { it.type = "gonic" }

        assertEquals(listOf("error Tempo works with Navidrome only. This server is gonic."), results)
    }

    @Test
    fun aServerWithoutATypeIsRefusedAsUnknown() {
        repository.checkUserCredential(credentials)

        server.only("ping").reply { }

        assertEquals(listOf("error Tempo works with Navidrome only. This server is unknown."), results)
    }

    @Test
    fun navidromeInAnyCaseIsAccepted() {
        repository.checkUserCredential(credentials)

        server.only("ping").reply({ it.type = "Navidrome"; it.serverVersion = "0.58.0" }, "http://localhost/rest/ping?u=me&t=token&s=salt")

        assertEquals(listOf("ok null token salt"), results)
        preferences.verify { Preferences.setServerVersion("0.58.0") }
    }

    @Test
    fun aRefusalReportsTheServersError() {
        repository.checkUserCredential(credentials)

        server.only("ping").refuse(40, "Wrong username or password")

        assertEquals(listOf("error 40 - Wrong username or password"), results)
    }

    @Test
    fun anHttpErrorReportsItsCode() {
        repository.checkUserCredential(credentials)

        server.only("ping").httpError(404)

        assertEquals(listOf("error 404"), results)
    }

    @Test
    fun noReplyReportsTheFailure() {
        repository.checkUserCredential(credentials)

        server.only("ping").fail()

        assertEquals(listOf("error no network"), results)
    }

    @Test
    fun aProbeAnswersTheResponseOrNull() {
        val answers = mutableListOf<SubsonicResponse?>()
        repository.probe(server.subsonic, 1500) { answers.add(it) }
        repository.probe(server.subsonic, 1500) { answers.add(it) }

        server.calls("ping")[0].reply { it.version = "1.16.1" }
        server.calls("ping")[1].fail()

        assertEquals("1.16.1", answers[0]?.version)
        assertNull(answers[1])
        assertEquals(1_500_000_000L, server.calls("ping")[0].timeout().timeoutNanos())
    }

    // At a cold start the first connection alone can outlast the deadline (4.3 s against 4 s on
    // the emulator); by the time it runs out the connection is usually open
    @Test
    fun aPingThatTimesOutIsSentOnceMore() {
        val ping = repository.ping()

        server.calls("ping")[0].timeOut()
        assertEquals(2, server.calls("ping").size)
        assertTrue(server.calls("ping")[1].timeout().timeoutNanos() > 0)
        assertTrue("no answer before the second try", !ping.isInitialized)

        server.calls("ping")[1].reply { it.version = "1.16.1" }
        assertEquals("1.16.1", ping.value?.version)
    }

    @Test
    fun twoTimeoutsAnswerNull() {
        val ping = repository.ping()

        server.calls("ping")[0].timeOut()
        server.calls("ping")[1].timeOut()

        assertEquals(2, server.calls("ping").size)
        assertTrue(ping.isInitialized)
        assertNull(ping.value)
    }

    // A refused connection or a failed lookup says at once that the server can't be reached
    @Test
    fun anotherFailureAnswersNullWithoutTryingAgain() {
        val ping = repository.ping()

        server.calls("ping")[0].fail()

        assertEquals(1, server.calls("ping").size)
        assertTrue(ping.isInitialized)
        assertNull(ping.value)
    }

    @Test
    fun pingHasTheConfiguredDeadline() {
        val ping = repository.ping()
        val failed = repository.ping()

        server.calls("ping")[0].reply { it.version = "1.16.1" }
        server.calls("ping")[1].httpError(502)

        assertEquals("1.16.1", ping.value?.version)
        assertTrue(failed.isInitialized)
        assertNull(failed.value)
        assertTrue(server.calls("ping")[0].timeout().timeoutNanos() > 0)
    }

    @Test
    fun openSubsonicExtensionsAnswerTheListOrNullOnFailure() {
        val extensions = repository.getOpenSubsonicExtensions()
        val failed = repository.getOpenSubsonicExtensions()

        server.calls("getOpenSubsonicExtensions")[0].reply {
            it.openSubsonicExtensions = listOf(OpenSubsonicExtension().apply { name = "songLyrics" })
        }
        server.calls("getOpenSubsonicExtensions")[1].fail()

        assertEquals(listOf("songLyrics"), extensions.value?.map { it.name })
        assertTrue(failed.isInitialized)
        assertNull(failed.value)
    }

    @Test
    fun aReplyWithoutAStatusIsAnError() {
        repository.checkUserCredential(credentials)

        server.only("ping").reply { it.status = null }

        assertEquals(listOf("error Empty response"), results)
    }

    @Test
    fun aBodyWithoutASubsonicResponseIsARefusal() {
        repository.checkUserCredential(credentials)

        // Gson leaves ApiResponse's own default, a "failed" response without an error
        server.only("ping").replyBody(ApiResponse())

        assertEquals(listOf("error Unknown server error"), results)
    }
}
