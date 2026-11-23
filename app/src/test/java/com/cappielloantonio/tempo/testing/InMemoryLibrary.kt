package com.cappielloantonio.tempo.testing

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.AlbumArtistRow
import com.cappielloantonio.tempo.library.db.AlbumGenreRow
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.GenreRow
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.LibraryRow
import com.cappielloantonio.tempo.library.db.SongGenreRow
import com.cappielloantonio.tempo.library.db.SongRow
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.Executor

/**
 * A local library in memory, installed as the open [LocalLibrary] (Robolectric only; the test
 * class needs `@SQLiteMode(SQLiteMode.Mode.NATIVE)` for the search tables). Queries run in place;
 * answers are posted to the main looper, as the app's are, so call [idle] before asserting. Close
 * it in `@After`.
 */
class InMemoryLibrary(ready: Set<Stage> = Stage.values().toSet()) : AutoCloseable {
    /** Stands in for WorkManager while the library is installed. */
    val work = RecordingWorkOps().install()

    val db: LibraryDatabase = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java)
        .allowMainThreadQueries()
        // As the app's: closed stays closed (LIB-3)
        .openHelperFactory(com.cappielloantonio.tempo.library.db.ClosedForGood(androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()))
        .addCallback(LibraryDatabase.TRIGGERS)
        .build()

    private val mainThread = Executor { Handler(Looper.getMainLooper()).post(it) }
    private val held = ArrayDeque<Runnable>()

    init {
        TestLibrary.lanes(Executor { it.run() }, mainThread).open(db, ready)
    }

    /** From now on reads wait until [runHeldRead] runs them, so a test can act between two of them. */
    fun holdReads() = TestLibrary.lanes(Executor { held.addLast(it) }, mainThread)

    /** Reads waiting (see [holdReads]). */
    val heldReads: Int get() = held.size

    /**
     * Stores bare rows with these ids, for tests of lists the server ranks: LocalFilter keeps what
     * is stored (plan deviation 22).
     */
    fun stored(songs: List<String> = emptyList(), albums: List<String> = emptyList(), artists: List<String> = emptyList()) = seed {
        artists.forEach { artist(ArtistRow(id = it, name = it)) }
        albums.forEach { album(AlbumRow(id = it, name = it)) }
        if (songs.isNotEmpty()) album(AlbumRow(id = "stored-album", name = "Stored"))
        songs.forEach { song(SongRow(id = it, albumId = "stored-album")) }
    }

    /** Reads, and their answers, run in place on the test's thread: a request test asserts right after its reply. */
    fun answerInPlace() = TestLibrary.lanes(Executor { it.run() }, Executor { it.run() })

    /** Runs the oldest waiting read and delivers its answer. */
    fun runHeldRead(idle: Boolean = true) {
        held.removeFirst().run()
        // Without idling, its answer waits on the main looper: a test can post something before it runs
        if (idle) idle()
    }

    /** Runs the newest waiting read first: the app's readers may finish in any order. */
    fun runNewestHeldRead() {
        held.removeLast().run()
        idle()
    }

    /** Writes rows through the sync's DAO. */
    fun seed(block: Seed.() -> Unit) {
        db.runInTransaction { Seed().block() }
        LocalLibrary.get().reloadLibraries()
    }

    fun idle() = shadowOf(Looper.getMainLooper()).idle()

    override fun close() {
        TestLibrary.reset()
        db.close()
        work.close()
    }

    inner class Seed {
        private val dao = db.syncDao()

        fun library(id: Int, name: String = "Library $id") = dao.replaceLibraries(listOf(LibraryRow(id, name)))
        fun genre(id: String, name: String) = dao.upsertGenres(listOf(GenreRow(id = id, name = name)))
        fun artist(row: ArtistRow) = dao.upsertArtists(listOf(row))
        /** The artist's facts from Navidrome's own API: its top songs and similar artists ("More like this"), in order. */
        fun artistData(artistId: String, topSongs: List<String> = emptyList(), similar: List<String> = emptyList()) =
            dao.replaceArtistData(listOf(com.cappielloantonio.tempo.navidrome.ArtistDataItem(artistId, null, similar, topSongs, 0, null)), 0)
        fun album(row: AlbumRow, genres: List<String> = emptyList(), artists: List<String> = listOfNotNull(row.albumArtistId)) {
            dao.upsertAlbums(listOf(row))
            dao.insertIgnoreAlbumGenres(genres.map { AlbumGenreRow(row.id, it) })
            dao.insertIgnoreAlbumArtists(artists.map { AlbumArtistRow(row.id, it) })
        }
        fun song(row: SongRow, genres: List<String> = emptyList()) {
            dao.upsertSongs(listOf(row))
            // With the song's rowid, as the sync writes them (the search reads genres by it)
            if (genres.isNotEmpty()) dao.insertIgnoreSongGenres(genres.map { SongGenreRow(row.id, it, rowid(row.id)) })
        }

        private fun rowid(songId: String): Long = dao.rowidsOf(listOf(songId)).single().songRowid

        /** AudioMuse's sound genres of song [songId], best first, as the sync stores them (spec 2026-11-22 §5.1). */
        fun soundGenres(songId: String, vararg names: String) {
            dao.insertIgnoreGenres(names.map { GenreRow(id = "am:" + it.lowercase(java.util.Locale.ROOT), name = it) })
            dao.insertIgnoreSongGenres(names.mapIndexed { i, name -> SongGenreRow(songId, "am:" + name.lowercase(java.util.Locale.ROOT), rowid(songId), i) })
        }

        /** Nodes of the sound genre tree: (name, parent, promoted). */
        fun genreTree(vararg nodes: Triple<String, String?, Boolean>) {
            val levels = HashMap<String, Int>()
            for ((name, parent, promoted) in nodes) {
                val level = if (parent == null) 1 else levels.getValue(parent) + 1
                levels[name] = level
                db.openHelper.writableDatabase.execSQL(
                    "INSERT INTO genre_node (name, name_key, parent, level, promoted) VALUES (?, ?, ?, ?, ?)",
                    arrayOf(name, name.lowercase(java.util.Locale.ROOT), parent, level, if (promoted) 1 else 0),
                )
            }
        }

        /** The library switched to sound genres (spec 2026-11-22 §5.3). */
        fun soundSource() {
            dao.saveState((dao.state() ?: com.cappielloantonio.tempo.library.db.SyncStateRow(fullScanDone = true)).apply {
                genreSource = com.cappielloantonio.tempo.library.db.SyncStateRow.GENRE_SOURCE_SOUND
            })
            com.cappielloantonio.tempo.library.LocalLibrary.get().markSoundGenres(db)
        }

        /** The display spelling of a song value, as the sync keeps it. */
        fun label(kind: Int, label: String, songCount: Int = 0) =
            dao.writeValueLabels(listOf(com.cappielloantonio.tempo.library.db.ValueLabelRow(kind, label.lowercase(java.util.Locale.ROOT), label, songCount)))

        /** Song [songId]'s rule fields (the song must be seeded first). */
        fun facts(songId: String, fill: com.cappielloantonio.tempo.library.db.SongFactsRow.() -> Unit) =
            dao.upsertFacts(listOf(com.cappielloantonio.tempo.library.db.SongFactsRow(songRowid = rowid(songId)).apply(fill)))

        /** An artist (role 0) or album artist (role 1) credited on song [songId]; the name is stored lower-cased, as the sync does. */
        fun songArtist(songId: String, artistId: String, name: String, role: Int = 0) =
            dao.insertIgnoreSongArtists(listOf(com.cappielloantonio.tempo.library.db.SongArtistRow(role, artistId, name.lowercase(java.util.Locale.ROOT), rowid(songId))))

        /** A mood (kind 0) or album type (kind 1) of song [songId], lower-cased as the sync stores it. */
        fun value(songId: String, kind: Int, value: String) =
            dao.insertIgnoreValues(listOf(com.cappielloantonio.tempo.library.db.SongValueRow(kind, value.lowercase(java.util.Locale.ROOT), rowid(songId))))

        /** AudioMuse's "Sounds like" list for artist [artistId], in rank order, as the sync stores it (an empty list is a tombstone). */
        fun artistSoundsLike(artistId: String, others: List<String>) =
            dao.replaceArtistSoundsLike(listOf(com.cappielloantonio.tempo.navidrome.SoundsLikeItem(artistId, others, 1L)))

        /** AudioMuse's "Sounds like" list for album [albumId], in rank order. */
        fun albumSoundsLike(albumId: String, others: List<String>) =
            dao.replaceAlbumSoundsLike(listOf(com.cappielloantonio.tempo.navidrome.SoundsLikeItem(albumId, others, 1L)))

        fun lovedArtist(artistId: String, atMs: Long = 0) = dao.insertLovedArtists(listOf(com.cappielloantonio.tempo.library.db.LovedArtistRow(artistId, atMs)))

        fun lovedAlbum(albumId: String, atMs: Long = 0) = dao.insertLovedAlbums(listOf(com.cappielloantonio.tempo.library.db.LovedAlbumRow(albumId, atMs)))

        /** Same-audio group: [others] have the same recording as [songId] (spec 2026-11-09 T8); the songs need not be seeded. */
        fun sameAudio(songId: String, vararg others: String) =
            dao.replaceSameAudio(listOf(com.cappielloantonio.tempo.navidrome.SameAudioItem(songId, others.toList(), 0)))

        /** A finished first sync, and a listening check after it (Home's listening sections read the local copy). */
        fun listeningChecked() = dao.saveState(com.cappielloantonio.tempo.library.db.SyncStateRow(fullScanDone = true, listeningChecked = true))
    }

    companion object {
        /** Opens library files that allow queries on the main thread, for tests whose executors run in place. */
        @JvmStatic
        val fileOpener: (Context, String) -> LibraryDatabase = { context, name ->
            Room.databaseBuilder(context, LibraryDatabase::class.java, name).allowMainThreadQueries().fallbackToDestructiveMigration(false)
                .openHelperFactory(com.cappielloantonio.tempo.library.db.ClosedForGood(androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory())).addCallback(LibraryDatabase.TRIGGERS).build()
        }
    }
}
