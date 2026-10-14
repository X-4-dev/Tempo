package com.cappielloantonio.tempo.database

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.model.Chronology
import com.cappielloantonio.tempo.model.RecentSearch
import com.cappielloantonio.tempo.testing.InMemoryDatabase.Companion.answer
import com.google.gson.JsonParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * An install's database at an earlier version, opened by this build: the migrations keep what it
 * holds and Room accepts the result (it checks every table against the entities and throws
 * otherwise). The old database is built from the schema Room exported for that version.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "migration-test.db"
    private var opened: AppDatabase? = null

    @Before
    fun setUp() {
        context.deleteDatabase(name)
    }

    @After
    fun tearDown() {
        opened?.close()
        context.deleteDatabase(name)
    }

    /** Creates the database as that version left it, then lets [fill] write rows into it. */
    private fun createAtVersion(version: Int, fill: (SQLiteDatabase) -> Unit) {
        val schema = JsonParser.parseString(File("schemas/com.cappielloantonio.tempo.database.AppDatabase/$version.json").readText())
            .asJsonObject.getAsJsonObject("database")
        val db = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile!!.mkdirs() }, null)
        for (entity in schema.getAsJsonArray("entities").map { it.asJsonObject }) {
            val table = entity.get("tableName").asString
            db.execSQL(entity.get("createSql").asString.replace("\${TABLE_NAME}", table))
            entity.getAsJsonArray("indices")?.forEach { db.execSQL(it.asJsonObject.get("createSql").asString.replace("\${TABLE_NAME}", table)) }
        }
        schema.getAsJsonArray("setupQueries").forEach { db.execSQL(it.asString) }
        fill(db)
        db.version = version
        db.close()
    }

    private fun open(): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
            .also { opened = it }

    private fun SQLiteDatabase.play(id: String, at: Long, server: String = "srv-1") = insert("chronology", null, ContentValues().apply {
        put("id", id); put("timestamp", at); put("server", server); put("title", "Song $id"); put("is_dir", 0); put("is_video", 0)
    })

    @Test
    fun fromVersion12ThePlayHistoryIsKeptAsOnePlayEach() {
        createAtVersion(12) { db ->
            db.play("a", 1_000)
            db.play("b", 3_000)
            db.play("c", 2_000)
        }

        val history = open().chronologyDao()

        assertEquals(listOf("b", "c", "a"), history.getLastPlayed("srv-1", 10).answer()!!.map { it.id })
        assertEquals("Song b", history.getLastPlayed("srv-1", 1).answer()!!.single().title)
    }

    @Test
    fun fromVersion12NewPlaysAddUpWithTheOldOne() {
        createAtVersion(12) { db -> db.play("a", 1_000); db.play("b", 2_000) }

        val history = open().chronologyDao()
        history.insert(Chronology("a").apply { timestamp = 3_000; server = "srv-1" })

        assertEquals(listOf("a", "b"), history.getAllFrom(10_000, 0, "srv-1").answer()!!.map { it.id })
    }

    @Test
    fun fromVersion12RecentSearchesAreKeptBehindNewOnes() {
        createAtVersion(12) { db ->
            listOf("bach", "zappa").forEach { db.insert("recent_search", null, ContentValues().apply { put("search", it) }) }
        }

        val searches = open().recentSearchDao()
        searches.insert(RecentSearch("mozart", 5_000))

        assertEquals(listOf("mozart", "bach", "zappa"), searches.recent)
    }

    @Test
    fun fromVersion12TheOtherTablesAreUntouched() {
        createAtVersion(12) { db ->
            db.insert("server", null, ContentValues().apply {
                put("id", "srv-1"); put("server_name", "Home"); put("username", "anna"); put("password", "pw")
                put("address", "https://music.example"); put("timestamp", 1L); put("low_security", 0)
            })
            db.insert("queue", null, ContentValues().apply {
                put("id", "s1"); put("track_order", 0); put("last_play", 0L); put("playing_changed", 0L); put("is_dir", 0); put("is_video", 0)
            })
            db.insert("download", null, ContentValues().apply {
                put("id", "s1"); put("download_state", 1); put("download_uri", "content://media/7"); put("is_dir", 0); put("is_video", 0)
            })
        }

        val database = open()

        assertEquals(listOf("srv-1"), database.serverDao().all.answer()!!.map { it.serverId })
        assertEquals(listOf("s1"), database.queueDao().allSimple.map { it.id })
        assertEquals("content://media/7", database.downloadDao().getOne("s1").downloadUri)
    }
}
