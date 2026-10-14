package com.cappielloantonio.tempo.ui.fragment

import android.view.View
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.model.Server
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.ui.adapter.ServerAdapter
import com.cappielloantonio.tempo.ui.dialog.ServerSignupDialog
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowToast

/** The login page in the running app (Robolectric, MainActivity): the saved servers and signing in. */
@RunWith(AndroidJUnit4::class)
class LoginFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen

    private val home = Server("srv-1", "Home", "anna", "sesame", "https://music.example", null, 1L, false)
    private val office = Server("srv-2", "Office", "anna", "secret", "https://office.example", null, 2L, false)

    @Before
    fun setUp() {
        screen = MainScreen()
    }

    @After
    fun tearDown() {
        screen.close()
    }

    private fun servers(): RecyclerView = screen.activity.findViewById(R.id.server_list_recycler_view)

    private fun row(position: Int): ServerAdapter.ViewHolder =
        servers().findViewHolderForAdapterPosition(position) as ServerAdapter.ViewHolder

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

    @Test
    fun tappingAServerSignsInAndOpensHome() {
        screen.database.db.serverDao().insert(home)
        screen.launch()

        tapServer(0)
        assertEquals("srv-1", Preferences.getServerId())
        assertEquals("anna", Preferences.getUser())
        assertEquals("https://music.example", Preferences.getServer())

        screen.server.last("ping").reply { }
        screen.idle()

        assertEquals(R.id.homeFragment, screen.destination)
        assertEquals(View.VISIBLE, screen.activity.bind.bottomNavigation.visibility)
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
}
