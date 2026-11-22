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
        if (switching) engine.onSoundGenres()
    }
}
