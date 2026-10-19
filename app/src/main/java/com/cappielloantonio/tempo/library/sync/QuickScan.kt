package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.navidrome.NativeApiException
import com.cappielloantonio.tempo.navidrome.ScanState

/**
 * Brings a fully synced library up to date with what Navidrome changed since (spec §8): the albums
 * it imported at or after the watermark, newest first, then their songs and album artists. Needs a
 * finished Full Scan. If Navidrome scans meanwhile, the Quick Scan starts again once; if it scans
 * again, the run ends to be retried later. A stopped Quick Scan isn't resumed but run again.
 */
class QuickScan(
    private val engine: SyncEngine,
    private val maxChangedAlbums: Int = 50_000,
    private val albumPage: Int = 500,
    private val songBatch: Int = 50,
    private val artistBatch: Int = 100,
) {
    private val dao = engine.db.syncDao()
    private val api = engine.api
    private val writer = RowWriter(dao)

    /** Navidrome scanned during this pass. */
    private class ServerScanned : RuntimeException("Navidrome scanned during the Quick Scan")

    /** The pass can't go on (too many changes); the outcome says why. */
    private class Ended(val outcome: SyncOutcome) : RuntimeException()

    fun run(): SyncOutcome = engine.run {
        val state = engine.state()
        if (!state.fullScanDone) return@run SyncOutcome.Failed(SyncOutcome.Reason.NEEDS_FULL_SCAN, null)

        var scan = api.scanStatus()
        if (!scan.scanning && scan.lastScan == state.lastSuccessLastScan) {
            state.result = "UP_TO_DATE"
            engine.save(state)
            return@run SyncOutcome.UpToDate
        }

        var restarted = false
        while (true) {
            start(state, scan)
            try {
                return@run pass(state)
            } catch (e: Ended) {
                return@run e.outcome
            } catch (e: ServerScanned) {
                if (restarted) return@run SyncOutcome.Retry(e)
                restarted = true
                scan = api.scanStatus()
            }
        }
        throw IllegalStateException("Quick Scan ended without finishing")
    }

    private fun pass(state: SyncStateRow): SyncOutcome {
        phase(state, Stage.GENRES)
        genres(state)
        phase(state, Stage.ALBUMS)
        albums(state)
        phase(state, Stage.SONGS)
        phase(state, Stage.ARTISTS)
        return finish(state)
    }

    /** Before each phase: starts the pass again if Navidrome has scanned since it began. */
    private fun phase(state: SyncStateRow, stage: Stage) {
        if (engine.lastScanMoved(state)) throw ServerScanned()
        state.stage = stage.name
        engine.save(state)
    }

    private fun start(state: SyncStateRow, scan: ScanState) {
        state.apply {
            scanId += 1
            kind = KIND
            lastScanAtStart = scan.lastScan
            lastScanSeen = scan.lastScan
            result = "RUNNING"
            stage = Stage.GENRES.name
            nextOffset = 0
            stageReceived = 0
            stageFirstTotal = -1
            stageLastTotal = -1
            sweepOk = ""
            scanMoved = scan.scanning
            pendingWatermark = watermark
            failureReason = null
            error = null
            startedAt = engine.clock()
            finishedAt = 0
        }
        engine.save(state)
    }

    /** All genres again; those the server no longer lists go when the count held (Full Scan's guard). */
    private fun genres(state: SyncStateRow) {
        engine.checkStop(Stage.GENRES, state)
        val libraries = api.musicFolders()
        val page = api.genres()
        engine.db.runInTransaction {
            dao.upsertGenres(page.items.map { it.row.apply { seenScan = state.scanId } })
            dao.replaceLibraries(libraries)
        }
        if (page.received != page.total || state.scanMoved) return
        while (engine.db.runInTransaction<Int> { dao.sweepGenres(state.scanId) } > 0) Unit
    }

    /**
     * Albums by import time, newest first, down to the first one imported before the watermark (those
     * equal to it are read again). Missing ones are deleted with their songs.
     */
    private fun albums(state: SyncStateRow) {
        val changed = LinkedHashSet<String>()
        var start = 0
        while (true) {
            engine.checkStop(Stage.ALBUMS, state)
            val page = try {
                api.albums(start, start + albumPage, byImportedAt = true)
            } catch (e: NativeApiException.TimedOut) {
                throw tooManyChanges(changed.size)
            }
            val fresh = page.items.filter { it.row.importedAt >= state.watermark }
            engine.db.runInTransaction {
                writer.albums(fresh, state.scanId)
                fresh.maxOfOrNull { it.row.importedAt }?.let { state.pendingWatermark = maxOf(state.pendingWatermark, it) }
                dao.deleteAlbumsWithSongs(page.missingIds)
                engine.save(state)
            }
            changed += fresh.map { it.row.id }
            changed += page.missingIds
            engine.progress(SyncProgress(Stage.ALBUMS, changed.size, changed.size))
            if (changed.size > maxChangedAlbums) throw tooManyChanges(changed.size)

            start += page.received
            if (fresh.size < page.items.size || page.received == 0 || start >= page.total) break
        }
    }

    /** Rows already written stay; the watermark doesn't move, so the next sync sees them again. */
    private fun tooManyChanges(count: Int) =
        Ended(engine.fail(SyncOutcome.Reason.TOO_MANY_CHANGES, count.toString(), count.toString()))

    private fun finish(state: SyncStateRow): SyncOutcome {
        state.finishedAt = engine.clock()
        state.result = "DONE"
        engine.save(state)
        return SyncOutcome.Done(emptySet())
    }

    private companion object {
        const val KIND = "quick"
    }
}
