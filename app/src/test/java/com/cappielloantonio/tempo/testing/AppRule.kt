package com.cappielloantonio.tempo.testing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.subsonic.Subsonic
import com.cappielloantonio.tempo.subsonic.SubsonicPreferences
import org.junit.rules.ExternalResource
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic

/**
 * The `App` static standing in, as a JUnit rule: `App.getInstance()` answers [prefs] (in memory),
 * `App.getContext()` the Robolectric application (left unstubbed in a plain JVM test), and, with
 * [withSubsonic], `App.getSubsonicClientInstance(..)` a real client for `https://music.example`
 * signed in as `anna`, for code that builds stream or cover addresses. Closed after each test.
 *
 * ```
 * @get:Rule val app = AppRule()
 * ... app.prefs.edit().putInt("...", 1).apply()
 * ```
 *
 * Mockito's static mocks belong to the thread that made them: code under test that reads `App` on
 * another thread sees the real class.
 */
class AppRule(private val withSubsonic: Boolean = false) : ExternalResource() {
    private var mocked: MockedStatic<App>? = null
    private var store: FakePreferences? = null

    /** The mocked static, to stub more of `App` in a test. */
    val app: MockedStatic<App> get() = mocked ?: throw IllegalStateException("AppRule is only active during a test")

    /** The preferences `App.getInstance().getPreferences()` answers. */
    val prefs: FakePreferences get() = store ?: throw IllegalStateException("AppRule is only active during a test")

    /** The client `App.getSubsonicClientInstance(..)` answers when [withSubsonic] is set. */
    var subsonic: Subsonic? = null
        private set

    public override fun before() {
        val app = mockStatic(App::class.java)
        mocked = app
        store = FakePreferences.installOn(app)
        robolectricContext()?.let { context -> app.`when`<Context> { App.getContext() }.thenReturn(context) }
        if (withSubsonic) {
            val client = Subsonic(SubsonicPreferences().apply {
                serverUrl = "https://music.example"
                username = "anna"
                setAuthentication("sesame", null, null)
            })
            subsonic = client
            app.`when`<Subsonic> { App.getSubsonicClientInstance(anyBoolean()) }.thenReturn(client)
        }
    }

    public override fun after() {
        mocked?.close()
        mocked = null
        store = null
        subsonic = null
    }

    private fun robolectricContext(): Context? = try {
        ApplicationProvider.getApplicationContext()
    } catch (e: IllegalStateException) {
        null // A plain JVM test: no application to hand out
    } catch (e: NoClassDefFoundError) {
        null
    }
}
