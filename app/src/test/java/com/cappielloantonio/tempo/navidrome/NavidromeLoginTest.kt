package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.subsonic.BackgroundLane
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.util.Preferences
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import java.util.concurrent.Executor

/** Signing in to Navidrome's own API when a login succeeds: the token kept, a refusal explained. */
class NavidromeLoginTest {
    private val fake = FakeNavidrome()
    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private val answers = mutableListOf<String?>()

    private lateinit var savedClient: OkHttpClient
    private lateinit var savedWorker: Executor
    private lateinit var savedMainThread: Executor

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        savedClient = NavidromeLogin.client
        savedWorker = NavidromeLogin.worker
        savedMainThread = NavidromeLogin.mainThread
        NavidromeLogin.client = SubsonicHttpClient.nativeClient(SubsonicHttpClient.connections(), BackgroundLane())
        NavidromeLogin.worker = Executor { it.run() }
        NavidromeLogin.mainThread = Executor { it.run() }
    }

    @After
    fun tearDown() {
        NavidromeLogin.client = savedClient
        NavidromeLogin.worker = savedWorker
        NavidromeLogin.mainThread = savedMainThread
        app.close()
        fake.close()
    }

    private fun signIn() = NavidromeLogin.signIn("srv-1", "test", "secret", fake.baseUrl) { answers += it }

    @Test
    fun aSuccessfulNativeLoginStoresTheToken() {
        signIn()

        assertEquals(listOf<String?>(null), answers)
        assertEquals("test-token", store.getString("native_token_srv-1_test", null))
        assertEquals("test-token", Preferences.getNativeToken("srv-1", "test"))
    }

    @Test
    fun aRefusedNativeLoginAnswersTheServersMessage() {
        fake.acceptLogin = false

        signIn()

        assertEquals(listOf<String?>("Invalid username or password"), answers)
        assertNull(Preferences.getNativeToken("srv-1", "test"))
    }

    @Test
    fun aServerErrorAnswersItsCode() {
        fake.failNext("/auth/login", 503)

        signIn()

        assertTrue(answers.single()!!, answers.single()!!.contains("503"))
        assertNull(Preferences.getNativeToken("srv-1", "test"))
    }

    @Test
    fun theLoginRunsOffTheCallersThreadAndAnswersOnTheMainThread() {
        val onWorker = mutableListOf<Runnable>()
        val onMain = mutableListOf<Runnable>()
        NavidromeLogin.worker = Executor { onWorker += it }
        NavidromeLogin.mainThread = Executor { onMain += it }

        signIn()
        assertTrue(answers.isEmpty())
        onWorker.single().run()
        assertTrue("answered only on the main thread", answers.isEmpty())
        assertNull("the token is stored on the main thread", Preferences.getNativeToken("srv-1", "test"))
        onMain.single().run()

        assertEquals(listOf<String?>(null), answers)
        assertEquals("test-token", Preferences.getNativeToken("srv-1", "test"))
    }
}
