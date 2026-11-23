package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.ListingPassRow
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.navidrome.NativeApiException
import com.cappielloantonio.tempo.navidrome.NativeRules

/**
 * AudioMuse's sound genre tree, and the one-way switch of the genre tables from Navidrome's file
 * genres to sound genres (spec 2026-11-22 §5.3), before a scan writes songs:
 * - the tree is read while the library is on file genres (each sync: one small call, until the
 *   server has one), and after that whenever Navidrome imported since the stored tree;
 * - a server without it (404), or with one this app can't read, changes nothing; nor does one that has it but hasn't imported a tree
 *   yet (`changedAt` null or no node: every song's `audioGenres` is still empty, and switching
 *   then would empty every genre);
 * - the switch, in one transaction: the file genres and their joins deleted, the source set to
 *   sound, and the tags pass's mark dropped, so this sync's tags pass reads every row again and
 *   fills the sound genres. Never switched back: a later 404 or an emptied tree keeps them.
 */
class GenreTreeStep(private val engine: SyncEngine) {
    private val dao = engine.db.syncDao()

    fun run(state: SyncStateRow) {
        val lastImport = NativeRules.epochMillis(state.lastImportAtStart)
        val sound = state.genreSource == SyncStateRow.GENRE_SOURCE_SOUND
        val stored = state.genreTreeChangedAt
        if (sound && stored != null && lastImport <= stored) return
        val tree = try {
            engine.api.audioGenreTree()
        } catch (e: NativeApiException.NotSupported) {
            return
        } catch (e: NativeApiException.ResponseChanged) {
            // A tree this app can't read leaves the genres as they are for this sync, rather than
            // stopping the songs and albums syncing (code review 2026-11-22); the next sync asks again
            return
        }
        val switching = !sound && tree.changedAt != null && tree.nodes.isNotEmpty()
        if (!sound && !switching) return
        if (switching) {
            // Settings shows the genres stage while the file genres go, not only "Library sync"
            val genres = maxOf(1, dao.genreCount())
            engine.progress(SyncProgress(Stage.GENRES, 0, genres))
            withoutForeignKeys { switchTransaction(tree, state, lastImport, stored, switching) }
            engine.progress(SyncProgress(Stage.GENRES, genres, genres))
        } else {
            switchTransaction(tree, state, lastImport, stored, switching)
        }
        if (switching) engine.onSoundGenres()
    }

    /**
     * [block] with foreign keys off on the writing connection: with them on, SQLite deletes a table's
     * rows one by one instead of emptying it (7 M song genres: 6 min on a PC, 20 on the emulator; 12 s
     * off, device check 2026-11-22). The switch deletes every genre and every join together, so no
     * row is left pointing at a deleted one. Set outside any transaction, where the pragma takes.
     * Read inside one: Android answers a plain read from a reader connection, where Room never turned
     * foreign keys on, so it said "off" while the writing connection had them on (device check).
     */
    private fun withoutForeignKeys(block: () -> Unit) {
        val db = engine.db.openHelper.writableDatabase
        val on = engine.db.runInTransaction(java.util.concurrent.Callable {
            db.query("PRAGMA foreign_keys").use { it.moveToFirst() && it.getInt(0) == 1 }
        })
        if (on) db.execSQL("PRAGMA foreign_keys = OFF")
        try {
            block()
        } finally {
            if (on) db.execSQL("PRAGMA foreign_keys = ON")
        }
    }

    private fun switchTransaction(tree: com.cappielloantonio.tempo.navidrome.GenreTreeItem, state: SyncStateRow, lastImport: Long, stored: Long?, switching: Boolean) {
        engine.db.runInTransaction {
            dao.replaceGenreTree(tree.nodes)
            // An import that cleared the tree has no stamp of its own: the import's stands for it
            state.genreTreeChangedAt = tree.changedAt ?: lastImport.takeIf { it > 0 } ?: stored
            if (switching) {
                dao.deleteAllGenres()
                state.genreSource = SyncStateRow.GENRE_SOURCE_SOUND
                dao.saveListingPass(ListingPassRow(Stage.TAGS.name))
            }
            engine.save(state)
        }
    }
}
