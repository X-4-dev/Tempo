package com.cappielloantonio.tempo.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import java.io.File
import java.util.concurrent.Executors

/**
 * An app database file of an older [version] opened by this one, built from the schema Room exported
 * for it. Version 19 is where 1.0.0 starts (no install has an older one: the app id is new); each later
 * schema change adds its migration's case here, with its rows (AppDatabaseBaselineTest fails until
 * AppDatabase.MIGRATIONS has the step).
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AppDatabaseMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "app_migration_test.db"
    private var db: AppDatabase? = null

    @After
    fun tearDown() {
        db?.close()
        context.deleteDatabase(name)
    }

    /** A file of an older [version], built from the schema Room exported for it. */
    private fun olderVersion(version: Int, rows: SQLiteDatabase.() -> Unit) {
        val schema = JSONObject(File("schemas/com.cappielloantonio.tempo.database.AppDatabase/$version.json").readText())
            .getJSONObject("database")
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    old.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
            old.rows()
            old.version = version
        }
    }

    private fun open(): AppDatabase =
        // No destructive fallback: a migration that fails throws instead of wiping
        Room.databaseBuilder(context, AppDatabase::class.java, name).addMigrations(*AppDatabase.MIGRATIONS).build().also { db = it }

    private fun read(sql: String): List<String> = Executors.newSingleThreadExecutor().submit<List<String>> {
        db!!.openHelper.readableDatabase.query(sql).use { c ->
            buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "null" }) }
        }
    }.get()

    @Test
    fun aDatabaseAtTheReleaseBaselineOpensWithItsRows() {
        olderVersion(19) {
            execSQL("INSERT INTO queue_list (id, name, renamed, source_type, pinned, created, last_used, shuffle, repeat_mode, contents_version) " +
                "VALUES ('q', 'Q', 0, 'ALBUM', 1, 1, 50, 0, 0, 3)")
            execSQL("INSERT INTO queue (id, queue_id, track_order, is_dir, is_video) VALUES ('s1', 'q', 0, 0, 0)")
            execSQL("INSERT INTO queue_resume (queue_id, song_id, last_play, position_ms) VALUES ('q', 's1', 50, 4200)")
        }

        open()

        assertEquals(listOf("q|Q|1|3"), read("SELECT id, name, pinned, contents_version FROM queue_list"))
        assertEquals(listOf("s1|q|0"), read("SELECT id, queue_id, track_order FROM queue"))
        assertEquals(listOf("q|s1|4200"), read("SELECT queue_id, song_id, position_ms FROM queue_resume"))
        assertEquals(listOf("21"), read("PRAGMA user_version"))
    }

    // 19 to 20: the star queue keeps its rows, with an empty login for the next replay to claim
    // (DATA-1), and the unused recent_search table goes (DATA-8, UTIL-7)
    @Test
    fun version19ToVersion20KeepsTheStarQueueAndDropsTheRecentSearches() {
        olderVersion(19) {
            execSQL("INSERT INTO favorite (timestamp, songId, albumId, artistId, toStar) VALUES (7, 's1', NULL, NULL, 1)")
            execSQL("INSERT INTO recent_search (search, timestamp) VALUES ('bach', 1)")
            execSQL("INSERT INTO download (id, is_dir, is_video, title) VALUES ('d1', 0, 0, 'So What')")
            execSQL("INSERT INTO chronology (id, is_dir, is_video, timestamp, server) VALUES ('c1', 0, 0, 5, 'srv')")
            execSQL("INSERT INTO playlist (id, name, duration, coverArt) VALUES ('p1', 'Pinned', 60, 'cv')")
        }

        open()

        assertEquals(listOf("7|s1|1||"), read("SELECT timestamp, songId, toStar, server_id, user FROM favorite"))
        assertEquals(emptyList<String>(), read("SELECT name FROM sqlite_master WHERE name = 'recent_search'"))
        assertEquals(listOf("d1|So What"), read("SELECT id, title FROM download"))
        assertEquals(listOf("c1|srv"), read("SELECT id, server FROM chronology"))
        assertEquals(listOf("p1|Pinned|60|cv"), read("SELECT id, name, duration, coverArt FROM playlist"))
        // Room checked the result against the current entities when it opened: a column missing,
        // extra or of another type would have thrown
        assertEquals(listOf("21"), read("PRAGMA user_version"))
    }

    // 20 to 21: a pin keeps the login that made it (code review 2026-11-11, Q5). The pins already
    // there keep their columns and get an empty login, for the account whose server lists them to claim
    @Test
    fun version20ToVersion21KeepsThePinsWithAnEmptyLogin() {
        olderVersion(20) {
            execSQL("INSERT INTO playlist (id, name, duration, coverArt) VALUES ('p1', 'Pinned', 60, 'cv')")
            execSQL("INSERT INTO playlist (id, name, duration, coverArt) VALUES ('p2', NULL, 0, NULL)")
            execSQL("INSERT INTO favorite (timestamp, songId, albumId, artistId, toStar, server_id, user) VALUES (7, 's1', NULL, NULL, 1, 'srv', 'ann')")
        }

        open()

        assertEquals(listOf("p1|Pinned|60|cv||", "p2|null|0|null||"), read("SELECT id, name, duration, coverArt, server_id, user FROM playlist ORDER BY id"))
        assertEquals(listOf("7|s1|srv|ann"), read("SELECT timestamp, songId, server_id, user FROM favorite"))
        assertEquals(listOf("21"), read("PRAGMA user_version"))
    }
}
