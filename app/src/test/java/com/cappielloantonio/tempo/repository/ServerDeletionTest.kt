package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.database.DatabaseWorker
import com.cappielloantonio.tempo.model.Favorite
import com.cappielloantonio.tempo.model.GeneratorRow
import com.cappielloantonio.tempo.model.PinnedPlaylist
import com.cappielloantonio.tempo.model.Server
import com.cappielloantonio.tempo.testing.AppRule
import com.cappielloantonio.tempo.testing.InMemoryDatabase
import com.cappielloantonio.tempo.testing.InMemoryDatabase.Companion.answer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** v1 review DATA-10: a deleted server leaves nothing behind that no login could reach again. */
@RunWith(AndroidJUnit4::class)
class ServerDeletionTest {
    @get:Rule val instantTaskExecutorRule = InstantTaskExecutorRule()
    @get:Rule val app = AppRule()

    private lateinit var database: InMemoryDatabase
    private val db get() = database.db

    @Before
    fun setUp() {
        database = InMemoryDatabase()
    }

    @After
    fun tearDown() = database.close()

    private fun server(id: String) = Server(id, "Home $id", "ana", "", "https://$id.example", null, 1L)

    @Test
    fun deletingAServerDeletesItsGeneratorsAndQueuedStarsOnly() {
        listOf(server("s1"), server("s2")).forEach(db.serverDao()::insert)
        db.generatorDao().insert(GeneratorRow(serverId = "s1", user = "ana", name = "Gone"))
        db.generatorDao().insert(GeneratorRow(serverId = "s2", user = "ana", name = "Kept"))
        db.favoriteDao().insert(Favorite(1, "a", null, null, true, "s1", "ana"))
        val kept = Favorite(2, "b", null, null, true, "s2", "ana")
        db.favoriteDao().insert(kept)

        ServerRepository().delete(server("s1"))
        DatabaseWorker.read({ null }, null)

        assertEquals(listOf("s2"), db.serverDao().getAll().answer()!!.map { it.serverId })
        assertEquals(emptyList<String>(), db.generatorDao().all("s1", "ana").map { it.name })
        assertEquals(listOf("Kept"), db.generatorDao().all("s2", "ana").map { it.name })
        assertEquals(emptyList<Favorite>(), db.favoriteDao().getAll("s1", "ana"))
        assertEquals(listOf(kept), db.favoriteDao().getAll("s2", "ana"))
    }

    // Pins are kept per login since app database 21: a deleted server's would stay for good
    @Test
    fun deletingAServerDeletesItsPinsOnly() {
        listOf(server("s1"), server("s2")).forEach(db.serverDao()::insert)
        db.playlistDao().insert(PinnedPlaylist("p1", "Gone", serverId = "s1", user = "ana"))
        db.playlistDao().insert(PinnedPlaylist("p1", "Kept", serverId = "s2", user = "ana"))
        db.playlistDao().insert(PinnedPlaylist("p2", "No login yet"))

        ServerRepository().delete(server("s1"))
        DatabaseWorker.read({ null }, null)

        assertEquals(emptyList<String>(), db.playlistDao().getAll("s1", "ana").answer()!!.map { it.name })
        assertEquals(listOf("Kept"), db.playlistDao().getAll("s2", "ana").answer()!!.map { it.name })
        assertEquals(listOf("No login yet"), db.playlistDao().getAll("", "").answer()!!.map { it.name })
    }
}
