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
 * 17 to 18 adds indexes, and 18 to 19 rekeys the queue and moves the resume positions (code health PB-2, DB-1), keeping every row.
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
        assertEquals(listOf("19"), read("PRAGMA user_version"))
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
        assertEquals(listOf("index_chronology_id", "index_chronology_server_timestamp", "index_queue_id", "index_queue_queue_id_track_order"),
            read("SELECT name FROM sqlite_master WHERE type = 'index' AND name LIKE 'index_%' " +
                "AND tbl_name IN ('chronology', 'queue') ORDER BY name"))
    }

    @Test
    fun theQueueKeepsItsSongsUnderTheNewKey() {
        // Code health PB-2 and DB-1: row_id becomes the key; the resume marks leave the rows
        olderVersion(18) {
            execSQL("INSERT INTO queue (id, queue_id, track_order, last_play, playing_changed, is_dir, is_video) VALUES ('s1', 'q', 0, 9, 700, 0, 0)")
            execSQL("INSERT INTO queue (id, queue_id, track_order, last_play, playing_changed, is_dir, is_video) VALUES ('s2', 'q', 1, 0, 0, 0, 0)")
            execSQL("INSERT INTO queue_list (id, name, renamed, source_type, pinned, created, last_used, current_song_id, position_ms, shuffle, repeat_mode, contents_version) " +
                "VALUES ('q', 'Q', 0, 'ALBUM', 1, 1, 50, 's2', 4200, 0, 0, 3)")
        }

        open()

        assertEquals(listOf("s1|q|0", "s2|q|1"), read("SELECT id, queue_id, track_order FROM queue ORDER BY track_order"))
        assertEquals(2, read("SELECT DISTINCT row_id FROM queue").size)
        // The queue keeps its row and where it was left; the old per-song marks go
        assertEquals(listOf("q|Q|1|s2|3"), read("SELECT id, name, pinned, current_song_id, contents_version FROM queue_list"))
        assertEquals(listOf("q|s2|50|4200"), read("SELECT queue_id, song_id, last_play, position_ms FROM queue_resume"))
    }
}
