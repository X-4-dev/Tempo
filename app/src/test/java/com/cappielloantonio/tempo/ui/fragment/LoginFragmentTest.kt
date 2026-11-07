package com.cappielloantonio.tempo.ui.fragment

import com.cappielloantonio.tempo.testing.TestLibrary
import android.view.View
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.model.Server
import com.cappielloantonio.tempo.navidrome.NavidromeLogin
import com.cappielloantonio.tempo.subsonic.BackgroundLane
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.databinding.ItemLoginServerBinding
import com.cappielloantonio.tempo.ui.adapter.BindingListAdapter
import com.cappielloantonio.tempo.ui.adapter.ServerAdapter
import com.cappielloantonio.tempo.ui.dialog.ServerSignupDialog
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import org.robolectric.shadows.ShadowToast
import java.util.concurrent.Executor
import okhttp3.ExperimentalOkHttpApi

/** The login page in the running app (Robolectric, MainActivity): the saved servers and signing in. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE) // a login opens the local library, whose search tables need unicode61
@OptIn(ExperimentalOkHttpApi::class)
class LoginFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private val navidrome = FakeNavidrome()
    private val savedClient = NavidromeLogin.client
    private val savedWorker = NavidromeLogin.worker
    private val savedMainThread = NavidromeLogin.mainThread

    private val home = Server("srv-1", "Home", "anna", "sesame", "https://music.example", null, 1L)
    private val office = Server("srv-2", "Office", "anna", "secret", "https://office.example", null, 2L)

    @Before
    fun setUp() {
        screen = MainScreen()
        // The native login (after the Subsonic check) goes to a fake Navidrome, on this thread
        NavidromeLogin.client = SubsonicHttpClient.nativeClient(SubsonicHttpClient.connections(), BackgroundLane())
        NavidromeLogin.worker = Executor { it.run() }
        NavidromeLogin.mainThread = Executor { it.run() }
        NavidromeLogin.addressOverride = navidrome.baseUrl
        // A login opens its local library: in place, on files the test thread may query
        TestLibrary.lanes(Executor { it.run() }, Executor { it.run() })
        TestLibrary.opener(com.cappielloantonio.tempo.testing.InMemoryLibrary.fileOpener)
    }

    @After
    fun tearDown() {
        screen.close()
        NavidromeLogin.client = savedClient
        NavidromeLogin.worker = savedWorker
        NavidromeLogin.mainThread = savedMainThread
        NavidromeLogin.addressOverride = null
        navidrome.close()
        TestLibrary.reset()
        androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().getDatabasePath("x").parentFile?.listFiles()?.filter { it.name.startsWith("library_") }?.forEach { it.delete() }
    }

    private fun servers(): RecyclerView = screen.activity.findViewById(R.id.server_list_recycler_view)

    private fun row(position: Int): BindingListAdapter.Holder<ItemLoginServerBinding> =
        servers().findViewHolderForAdapterPosition(position) as BindingListAdapter.Holder<ItemLoginServerBinding>

    private fun tapServer(position: Int) {
        row(position).itemView.performClick()
        screen.idle()
    }

    @Test
    fun withNoServerSavedThePageSaysSo() {
        screen.launch()

        assertEquals(View.VISIBLE, screen.activity.findViewById<View>(R.id.no_server_added_text_view).visibility)
        assertEquals(View.GONE, servers().visibility)
    }

    @Test
    fun theSavedServersAreListed() {
        screen.database.db.serverDao().insert(home)
        screen.database.db.serverDao().insert(office)
        screen.launch()

        assertEquals(2, servers().adapter!!.itemCount)
        assertEquals("Home", row(0).itemView.findViewById<android.widget.TextView>(R.id.server_name_text_view).text.toString())
        assertEquals("https://office.example", row(1).itemView.findViewById<android.widget.TextView>(R.id.server_address_text_view).text.toString())
    }

    // K19: a saved server's long press opens its form
    @Test
    fun aLongPressOnAServerOpensItsForm() {
        screen.database.db.serverDao().insert(home)
        screen.launch()

        row(0).itemView.performLongClick()
        screen.idle()

        assertTrue(screen.activity.supportFragmentManager.fragments.any { it is com.cappielloantonio.tempo.ui.dialog.ServerSignupDialog })
    }

    @Test
    fun aLoginProvenAfterARotationStillGoesOnFromTheLoginPage() {
        screen.database.db.serverDao().insert(home)
        screen.launch()

        tapServer(0)
        // The screen turns while the server is asked: the page that asked has gone, and the saved
        // details aren't a login yet, so the new screen stays on the login page
        screen.recreate()
        assertEquals(R.id.loginFragment, screen.destination)

        screen.server.last("ping").reply { it.type = "navidrome" }
        screen.idle()

        assertEquals(R.id.librarySetupFragment, screen.destination)
        assertEquals("test-token", Preferences.getNativeToken("srv-1", "anna"))
        assertFalse(Preferences.isLoginPending())
    }

    @Test
    fun detailsSavedForALoginTheServerNeverConfirmedOpenTheLoginPage() {
        // The app was killed while the server was asked: the details are there, the login isn't
        screen.database.db.serverDao().insert(home)
        Preferences.setServerId("srv-1")
        Preferences.setUser("anna")
        Preferences.setPassword("secret")
        Preferences.setLoginPending(true)

        screen.launch()

        assertEquals(R.id.loginFragment, screen.destination)
    }

    @Test
    fun aRefusedLoginIsNoLongerPending() {
        screen.database.db.serverDao().insert(home)
        screen.launch()

        tapServer(0)
        assertTrue(Preferences.isLoginPending())
        screen.server.last("ping").refuse(40, "Wrong username or password")
        screen.idle()

        assertFalse(Preferences.isLoginPending())
        assertEquals(R.id.loginFragment, screen.destination)
    }

    @Test
    fun tappingAServerSignsInAndOpensTheLibrarySetup() {
        screen.database.db.serverDao().insert(home)
        screen.launch()

        tapServer(0)
        assertEquals("srv-1", Preferences.getServerId())
        assertEquals("anna", Preferences.getUser())
        assertEquals("https://music.example", Preferences.getServer())

        screen.server.last("ping").reply { it.type = "navidrome" }
        screen.idle()

        // A never-synced library: the setup page stands in for Home (plan deviation 21)
        assertEquals(R.id.librarySetupFragment, screen.destination)
        assertEquals(View.VISIBLE, screen.activity.bind.bottomNavigation.visibility)
        assertEquals(1, navidrome.requests("/auth/login").size)
        assertEquals("test-token", Preferences.getNativeToken("srv-1", "anna"))
        // No sync starts by itself: the first one is started from the library setup page (plan deviation 21)
        assertTrue(screen.work.enqueued.isEmpty())
    }

    @Test
    fun aWrongPasswordStaysOnTheLoginPageAndSaysWhy() {
        screen.database.db.serverDao().insert(home)
        screen.launch()

        tapServer(0)
        screen.server.last("ping").refuse(40, "Wrong username or password")
        screen.idle()

        assertEquals(R.id.loginFragment, screen.destination)
        assertEquals("40 - Wrong username or password", ShadowToast.getTextOfLatestToast())
        assertNull("signed out again", Preferences.getServerId())
        assertNull(Preferences.getPassword())
    }

    private fun libraryFiles(): List<String> =
        screen.activity.getDatabasePath("x").parentFile!!.listFiles()?.map { it.name }?.filter { it.startsWith("library_") } ?: emptyList()

    @Test
    fun aSignedInServerOpensItsLocalLibraryAndLogoutClosesItButKeepsTheFile() {
        TestLibrary.lanes(Executor { it.run() }, Executor { it.run() })
        TestLibrary.opener(com.cappielloantonio.tempo.testing.InMemoryLibrary.fileOpener)
        screen.database.db.serverDao().insert(home)
        screen.launch()
        tapServer(0)
        screen.server.last("ping").reply { it.type = "navidrome" }
        screen.idle()
        val library = com.cappielloantonio.tempo.library.LocalLibrary.get()
        assertTrue(library.database() != null)
        assertTrue(libraryFiles().contains("library_srv-1_anna.db"))

        screen.activity.quit()
        screen.idle()

        assertNull(library.database())
        assertTrue("the file stays for the next login", libraryFiles().contains("library_srv-1_anna.db"))
        assertNull("the native token goes with the login", Preferences.getNativeToken("srv-1", "anna"))
    }

    @Test
    fun aFailedLoginLeavesNoLibraryFile() {
        TestLibrary.lanes(Executor { it.run() }, Executor { it.run() })
        TestLibrary.opener(com.cappielloantonio.tempo.testing.InMemoryLibrary.fileOpener)
        screen.database.db.serverDao().insert(home)
        screen.launch()

        tapServer(0)
        screen.server.last("ping").refuse(40, "Wrong username or password")
        screen.idle()

        assertEquals(emptyList<String>(), libraryFiles())
        assertNull(com.cappielloantonio.tempo.library.LocalLibrary.get().database())
    }

    @Test
    fun aNativeLoginFailureBlocksTheLogin() {
        navidrome.acceptLogin = false
        screen.database.db.serverDao().insert(home)
        screen.launch()

        tapServer(0)
        screen.server.last("ping").reply { it.type = "navidrome" }
        screen.idle()

        assertEquals(R.id.loginFragment, screen.destination)
        assertEquals("Invalid username or password", ShadowToast.getTextOfLatestToast())
        assertNull("signed out again", Preferences.getServerId())
        assertNull(Preferences.getPassword())
        assertNull(Preferences.getNativeToken("srv-1", "anna"))
    }

    @Test
    fun noAnswerStaysOnTheLoginPage() {
        screen.database.db.serverDao().insert(home)
        screen.launch()

        tapServer(0)
        screen.server.last("ping").fail()
        screen.idle()

        assertEquals(R.id.loginFragment, screen.destination)
        assertEquals("no network", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun signingInToAnotherServerTalksToThatServer() {
        // Logout left the previous server's address in use, so the next login talked to it
        screen.store.edit().putString("in_use_server_address", "https://music.example").apply()
        screen.database.db.serverDao().insert(home)
        screen.database.db.serverDao().insert(office)
        screen.launch()

        tapServer(1)

        assertEquals("https://office.example", Preferences.getInUseServerAddress())
    }

    @Test
    fun aLongPressOpensTheServerForEditing() {
        screen.database.db.serverDao().insert(home)
        screen.launch()

        row(0).itemView.performLongClick()
        screen.idle()

        val dialog = screen.activity.supportFragmentManager.fragments.filterIsInstance<ServerSignupDialog>().single()
        assertTrue(dialog.requireDialog().isShowing)
        assertEquals("Home", dialog.requireDialog().findViewById<android.widget.EditText>(R.id.server_name_text_view).text.toString())
    }

    @Test
    fun theLoginPageSaysItIsForNavidrome() {
        screen.launch()

        val note = screen.activity.findViewById<android.widget.TextView>(R.id.login_navidrome_only_text_view)
        assertEquals("For Navidrome servers", note.text.toString())
        assertEquals(View.VISIBLE, note.visibility)
    }

    @Test
    fun aServerThatIsNotNavidromeIsRefusedAtLogin() {
        screen.database.db.serverDao().insert(home)
        screen.launch()

        tapServer(0)
        screen.server.last("ping").reply { it.type = "gonic" }
        screen.idle()

        assertEquals(R.id.loginFragment, screen.destination)
        assertEquals("Tempo works with Navidrome only. This server is gonic.", ShadowToast.getTextOfLatestToast())
        assertNull("signed out again", Preferences.getServerId())
    }

    // A saved server found not to be Navidrome at start-up shows why and logs out (plan deviation 14)
    @Test
    fun aSavedServerThatIsNotNavidromeLogsOutAtStartUp() {
        screen.signedIn().launch()

        screen.server.last("ping").reply { it.type = "subsonic" }
        screen.idle()

        assertEquals(R.id.loginFragment, screen.destination)
        assertEquals("Tempo works with Navidrome only. This server is subsonic.", ShadowToast.getTextOfLatestToast())
        assertNull(Preferences.getServerId())
    }

    @Test
    fun aSavedNavidromeServerStaysSignedInAndItsVersionIsKept() {
        screen.signedIn().launch()

        screen.server.last("ping").reply { it.type = "navidrome"; it.serverVersion = "0.58.0" }
        screen.idle()

        assertEquals(R.id.homeFragment, screen.destination)
        assertEquals("0.58.0", Preferences.getServerVersion())
    }

    @Test
    fun aLocalAddressThatIsNotNavidromeLogsOutToo() {
        screen.store.edit().putString("local_address", "http://192.168.1.2:4533").apply()
        screen.app.`when`<com.cappielloantonio.tempo.subsonic.Subsonic> { com.cappielloantonio.tempo.App.getSubsonicClientFor(org.mockito.ArgumentMatchers.anyString()) }
            .thenReturn(screen.server.subsonic)
        screen.signedIn().launch()

        screen.server.last("ping").reply { it.type = "subsonic" }
        screen.idle()

        assertEquals(R.id.loginFragment, screen.destination)
        assertEquals("Tempo works with Navidrome only. This server is subsonic.", ShadowToast.getTextOfLatestToast())
    }
}
