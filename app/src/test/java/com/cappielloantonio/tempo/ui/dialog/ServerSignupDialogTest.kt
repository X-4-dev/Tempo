package com.cappielloantonio.tempo.ui.dialog

import android.os.Bundle
import android.widget.CheckBox
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.database.DatabaseWorker
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.model.Server
import com.cappielloantonio.tempo.testing.InMemoryDatabase
import com.cappielloantonio.tempo.testing.InMemoryDatabase.Companion.answer
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The login screen's add/edit server dialog (Robolectric, the real database in memory): what it
 * requires, what it saves, and editing and deleting a saved server.
 */
@RunWith(AndroidJUnit4::class)
class ServerSignupDialogTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screens: Screens
    private lateinit var database: InMemoryDatabase
    private lateinit var dialog: ServerSignupDialog

    @Before
    fun setUp() {
        screens = Screens()
        database = InMemoryDatabase()
    }

    @After
    fun tearDown() {
        database.close()
        screens.close()
    }

    private fun open(editing: Server? = null) {
        val activity = screens.activity().get()
        dialog = ServerSignupDialog().apply { if (editing != null) arguments = Bundle().apply { putParcelable("server_object", editing) } }
        dialog.show(activity.supportFragmentManager, "signup")
        screens.idle()
    }

    private fun field(id: Int): EditText = dialog.requireDialog().findViewById(id)

    private fun type(id: Int, text: String) = field(id).setText(text)

    private fun save() {
        (dialog.requireDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screens.idle()
    }

    private fun servers(): List<Server> {
        DatabaseWorker.read({ null }, null)
        return database.db.serverDao().all.answer()!!
    }

    private fun isOpen() = dialog.dialog?.isShowing == true

    private fun fillIn(name: String = "Home", user: String = "anna", password: String = "sesame", address: String = "https://music.example", local: String = "") {
        type(R.id.server_name_text_view, name)
        type(R.id.username_text_view, user)
        type(R.id.password_text_view, password)
        type(R.id.server_text_view, address)
        type(R.id.local_address_text_view, local)
    }

    // ---- What it requires ----------------------------------------------------------------------

    @Test
    fun aNameIsRequired() {
        open()
        fillIn(name = "  ")
        save()

        assertEquals("Required", field(R.id.server_name_text_view).error.toString())
        assertTrue(isOpen())
        assertTrue(servers().isEmpty())
    }

    @Test
    fun aUserAndAnAddressAreRequired() {
        open()
        fillIn(user = "")
        save()
        assertEquals("Required", field(R.id.username_text_view).error.toString())

        fillIn(address = " ")
        save()
        assertEquals("Required", field(R.id.server_text_view).error.toString())
        assertTrue(servers().isEmpty())
    }

    @Test
    fun anAddressNeedsHttpOrHttps() {
        open()
        fillIn(address = "music.example")
        save()

        assertEquals("http or https prefix required", field(R.id.server_text_view).error.toString())
        assertTrue(servers().isEmpty())
    }

    @Test
    fun aPlainHttpAddressIsAccepted() {
        // A server on the home network often has no certificate
        open()
        fillIn(address = "http://192.168.1.10:4533")
        save()

        assertEquals("http://192.168.1.10:4533", servers().single().address)
    }

    @Test
    fun aLocalAddressNeedsHttpOrHttpsToo() {
        open()
        fillIn(local = "192.168.1.10:4533")
        save()

        assertEquals("http or https prefix required", field(R.id.local_address_text_view).error.toString())
        assertTrue(servers().isEmpty())
    }

    // ---- What it saves -------------------------------------------------------------------------

    @Test
    fun aServerIsSavedTrimmedAndTheDialogCloses() {
        open()
        fillIn(name = " Home ", user = " anna ", address = " https://music.example ", local = " http://192.168.1.10:4533 ")
        save()

        val saved = servers().single()
        assertEquals("Home", saved.serverName)
        assertEquals("anna", saved.username)
        assertEquals("sesame", saved.password)
        assertEquals("https://music.example", saved.address)
        assertEquals("http://192.168.1.10:4533", saved.localAddress)
        assertFalse(saved.isLowSecurity)
        assertFalse(isOpen())
    }

    @Test
    fun noLocalAddressIsSavedAsNone() {
        open()
        fillIn(local = "   ")
        save()

        assertNull(servers().single().localAddress)
    }

    @Test
    fun lowSecuritySavesThePasswordHexEncoded() {
        open()
        fillIn(password = "pw")
        dialog.requireDialog().findViewById<CheckBox>(R.id.low_security_checkbox).isChecked = true
        save()

        val saved = servers().single()
        assertEquals("enc:7077", saved.password)
        assertTrue(saved.isLowSecurity)
    }

    // ---- Editing and deleting ------------------------------------------------------------------

    private val saved = Server("srv-1", "Home", "anna", "sesame", "https://music.example", "http://192.168.1.10:4533", 1L, false)

    @Test
    fun editingFillsInTheServerButNotItsPassword() {
        open(editing = saved)

        assertEquals("Home", field(R.id.server_name_text_view).text.toString())
        assertEquals("anna", field(R.id.username_text_view).text.toString())
        assertEquals("", field(R.id.password_text_view).text.toString())
        assertEquals("https://music.example", field(R.id.server_text_view).text.toString())
        assertEquals("http://192.168.1.10:4533", field(R.id.local_address_text_view).text.toString())
    }

    @Test
    fun anEditedServerKeepsItsRow() {
        database.db.serverDao().insert(saved)
        open(editing = saved)
        type(R.id.server_name_text_view, "Home (new name)")
        type(R.id.password_text_view, "new password")
        save()

        val after = servers().single()
        assertEquals("srv-1", after.serverId)
        assertEquals("Home (new name)", after.serverName)
        assertEquals("new password", after.password)
    }

    @Test
    fun editingWithoutRetypingThePasswordKeepsIt() {
        // The field starts empty when editing; saving a rename stored an empty password
        database.db.serverDao().insert(saved)
        open(editing = saved)
        type(R.id.server_name_text_view, "Home (new name)")
        save()

        assertEquals("sesame", servers().single().password)
    }

    // ---- The server's local library (plan deviation 19) ----------------------------------------

    private fun databaseDir() = screens.activity().get().getDatabasePath("x").parentFile!!.apply { mkdirs() }

    /** Library files (and a journal) for two users of srv-1 and one of another server, with their tokens. */
    private fun localLibraries() {
        for ((server, user) in listOf("srv-1" to "anna", "srv-1" to "bob", "srv-2" to "anna")) {
            val name = LocalLibrary.fileName(server, user)
            File(databaseDir(), name).writeText("db")
            File(databaseDir(), "$name-wal").writeText("wal")
            screens.store.edit().putString("native_token_${server}_$user", "jwt").apply()
        }
    }

    private fun libraryFiles() = databaseDir().listFiles()!!.map { it.name }.filter { it.startsWith("library_") }.sorted()

    @Test
    fun changingTheServerAddressDeletesItsLocalLibrary() {
        localLibraries()
        database.db.serverDao().insert(saved)
        open(editing = saved)
        type(R.id.server_text_view, "https://elsewhere.example")
        save()

        // The same server id could now point at another Navidrome: its copy would be wrong
        assertEquals(listOf("library_srv-2_anna.db", "library_srv-2_anna.db-wal"), libraryFiles())
        assertNull(screens.store.getString("native_token_srv-1_anna", null))
        assertNull(screens.store.getString("native_token_srv-1_bob", null))
        assertEquals("jwt", screens.store.getString("native_token_srv-2_anna", null))
        assertEquals("https://elsewhere.example", servers().single().address)
    }

    @Test
    fun changingOnlyTheLocalAddressKeepsTheLocalLibrary() {
        localLibraries()
        database.db.serverDao().insert(saved)
        val before = libraryFiles()

        open(editing = saved)
        type(R.id.local_address_text_view, "http://192.168.1.2:4533")
        type(R.id.server_name_text_view, "Home (new name)")
        type(R.id.password_text_view, "new password")
        type(R.id.server_text_view, saved.address + "/")
        save()

        assertEquals(before, libraryFiles())
        assertEquals("jwt", screens.store.getString("native_token_srv-1_anna", null))
    }

    @Test
    fun addingANewServerDeletesNothing() {
        localLibraries()
        val before = libraryFiles()

        open()
        fillIn(address = "https://elsewhere.example")
        save()

        assertEquals(before, libraryFiles())
        assertEquals(1, servers().size)
    }

    @Test
    fun holdingDeleteRemovesTheServerBeingEdited() {
        database.db.serverDao().insert(saved)
        open(editing = saved)

        (dialog.requireDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEUTRAL).performLongClick()
        screens.idle()

        assertTrue(servers().isEmpty())
        assertFalse(isOpen())
    }
}
