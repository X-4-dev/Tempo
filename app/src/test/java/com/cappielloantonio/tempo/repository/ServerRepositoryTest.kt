package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import android.database.Cursor
import androidx.lifecycle.MutableLiveData
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.cappielloantonio.tempo.database.AppDatabase
import com.cappielloantonio.tempo.database.dao.ServerDao
import com.cappielloantonio.tempo.model.Server
import com.cappielloantonio.tempo.testing.AppRule
import com.cappielloantonio.tempo.testing.FakeDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.ArgumentMatchers.any

/** A server's password lives in the encrypted store, not the database (v1 review NET-9). */
class ServerRepositoryTest {
    @get:Rule val instantTaskExecutorRule = InstantTaskExecutorRule()
    @get:Rule val app = AppRule()

    private lateinit var database: FakeDatabase
    private lateinit var dao: ServerDao

    @Before
    fun setUp() {
        database = FakeDatabase()
        dao = database.dao(ServerDao::class.java)
    }

    @After
    fun tearDown() = database.close()

    private fun server(password: String) = Server("s1", "Home", "anna", password, "https://music.example", null, 1L)

    private fun scrubWorks() {
        val db = mock(SupportSQLiteDatabase::class.java)
        val helper = mock(SupportSQLiteOpenHelper::class.java)
        val checkpoint = mock(Cursor::class.java)
        `when`(checkpoint.moveToFirst()).thenReturn(true)
        `when`(db.query("PRAGMA wal_checkpoint(TRUNCATE)")).thenReturn(checkpoint)
        `when`(helper.writableDatabase).thenReturn(db)
        `when`(AppDatabase.getInstance().openHelper).thenReturn(helper)
    }

    private fun settle() = com.cappielloantonio.tempo.database.DatabaseWorker.read({ null }, null)

    private fun written(): Server {
        val row = ArgumentCaptor.forClass(Server::class.java)
        verify(dao).insert(row.capture())
        return row.value
    }

    @Test
    fun aSavedServersPasswordStaysOutOfTheDatabase() {
        ServerRepository().insert(server("sesame"))
        settle()

        assertEquals("", written().password)
        assertEquals("sesame", app.prefs.getString("server_password_s1", null))
    }

    @Test
    fun aServerReadBackHasItsPassword() {
        app.prefs.edit().putString("server_password_s1", "sesame").apply()
        `when`(dao.getAll()).thenReturn(MutableLiveData(listOf(server(""))))

        val servers = ServerRepository().getLiveServer()
        servers.observeForever { }

        assertEquals("sesame", servers.value!!.single().password)
    }

    @Test
    fun deletingAServerDeletesItsPassword() {
        app.prefs.edit().putString("server_password_s1", "sesame").apply()

        ServerRepository().delete(server("sesame"))
        settle()

        assertFalse(app.prefs.contains("server_password_s1"))
        verify(dao).delete(any())
    }

    @Test
    fun passwordsAlreadyInTheDatabaseMoveOnce() {
        `when`(dao.withPasswords()).thenReturn(listOf(server("old")))
        scrubWorks()

        ServerRepository.movePasswords()
        settle()

        assertEquals("old", app.prefs.getString("server_password_s1", null))
        assertEquals("", written().password)
        assertTrue(app.prefs.getBoolean("server_passwords_moved", false))
    }

    @Test
    fun aDatabaseNotScrubbedIsTriedAgainAtTheNextStart() {
        `when`(dao.withPasswords()).thenReturn(listOf(server("old")))

        ServerRepository.movePasswords()
        settle()

        assertEquals("", written().password)
        assertFalse(app.prefs.getBoolean("server_passwords_moved", false))
    }

    @Test
    fun aRowNotMovedYetKeepsItsPassword() {
        `when`(dao.getAll()).thenReturn(MutableLiveData(listOf(server("old"))))

        val servers = ServerRepository().getLiveServer()
        servers.observeForever { }

        assertEquals("old", servers.value!!.single().password)
    }

    @Test
    fun onceMovedTheDatabaseIsNotAskedAgain() {
        app.prefs.edit().putBoolean("server_passwords_moved", true).apply()

        ServerRepository.movePasswords()
        settle()

        verify(dao, never()).withPasswords()
    }
}
