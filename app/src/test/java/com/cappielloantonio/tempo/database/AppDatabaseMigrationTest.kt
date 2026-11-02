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
 * An older app database opened by this version: version 16 to 17 clears the history's unset stars and ratings,
 * and 17 to 18 adds indexes, keeping every row.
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
        Room.databaseBuilder(context, AppDatabase::class.java, name).build().also { db = it }

    private fun read(sql: String): List<String> = Executors.newSingleThreadExecutor().submit<List<String>> {
        db!!.openHelper.readableDatabase.query(sql).use { c ->
            buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "null" }) }
        }
    }.get()

    @Test
    fun unsetStarsAndRatingsBecomeNullAndRealOnesStay() {
        olderVersion(16) {
            execSQL("INSERT INTO chronology (id, timestamp, is_dir, is_video, starred, user_rating) VALUES ('unset', 1, 0, 0, 0, 0)")
            execSQL("INSERT INTO chronology (id, timestamp, is_dir, is_video, starred, user_rating) VALUES ('set', 2, 0, 0, 1700000000000, 4)")
            execSQL("INSERT INTO queue (id, queue_id, track_order, last_play, playing_changed, is_dir, is_video, starred, user_rating) VALUES ('unset', 'q', 0, 0, 0, 0, 0, 0, 0)")
            execSQL("INSERT INTO queue (id, queue_id, track_order, last_play, playing_changed, is_dir, is_video, starred, user_rating) VALUES ('set', 'q', 1, 0, 0, 0, 0, 1700000000000, 4)")
            execSQL("INSERT INTO download (id, is_dir, is_video, starred, user_rating) VALUES ('unset', 0, 0, 0, 0)")
            execSQL("INSERT INTO download (id, is_dir, is_video, starred, user_rating) VALUES ('set', 0, 0, 1700000000000, 4)")
        }

        open()

        for (table in listOf("chronology", "queue", "download")) {
            assertEquals(table, listOf("set|1700000000000|4", "unset|null|null"),
                read("SELECT id, starred, user_rating FROM $table ORDER BY id"))
        }
        assertEquals(listOf("18"), read("PRAGMA user_version"))
    }

    @Test
    fun theIndexesArriveAndTheHistoryAndQueueStay() {
        olderVersion(17) {
            execSQL("INSERT INTO chronology (id, timestamp, server, is_dir, is_video) VALUES ('s1', 5, 'srv', 0, 0)")
            execSQL("INSERT INTO queue (id, queue_id, track_order, last_play, playing_changed, is_dir, is_video) VALUES ('s1', 'q', 0, 0, 0, 0, 0)")
        }

        open()

        assertEquals(listOf("s1|5|srv"), read("SELECT id, timestamp, server FROM chronology"))
        assertEquals(listOf("s1|q|0"), read("SELECT id, queue_id, track_order FROM queue"))
        assertEquals(listOf("index_chronology_id", "index_chronology_server_timestamp", "index_queue_id"),
            read("SELECT name FROM sqlite_master WHERE type = 'index' AND name LIKE 'index_%' " +
                "AND tbl_name IN ('chronology', 'queue') ORDER BY name"))
    }
}
