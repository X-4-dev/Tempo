package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.ScanKind
import com.cappielloantonio.tempo.library.db.ScanResult
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.navidrome.AlbumItem
import com.cappielloantonio.tempo.navidrome.ArtistDataItem
import com.cappielloantonio.tempo.navidrome.ArtistItem
import com.cappielloantonio.tempo.navidrome.NativeApiException
import com.cappielloantonio.tempo.navidrome.NativePage
import com.cappielloantonio.tempo.navidrome.ScanState
import com.cappielloantonio.tempo.navidrome.SongItem

/**
 * Downloads the whole library (spec §7): genres, album artists, albums, songs and artist data, each
 * row marked with this scan's id, so that what the server no longer lists can be swept at the end.
 * A stopped or killed scan resumes at its next page, unless Navidrome scanned meanwhile: then the
 * stage it was in starts again. Nothing starts while Navidrome is scanning.
 */
class FullScan(private val engine: SyncEngine) {
    private val dao = engine.db.syncDao()
    private val api = engine.api
    private val writer = RowWriter(dao)

    fun run(resume: Boolean): SyncOutcome = engine.run {
        val state = engine.state()
        // Never while Navidrome scans or imports: its artist data fill and AudioMuse's import write until they end
        val scan = api.scanStatus()
        if (scan.busy) return@run engine.waitForServer()
        if (resume && isResumable(state)) {
            state.result = ScanResult.RUNNING
            state.waitingForScan = false
            engine.save(state)
            if (engine.lastScanMoved(state)) restartStage(state)
        } else {
            startNewScan(state, scan)
        }

        // A first scan stopped while it wrote its songs without the indexes (LIB-P2) and started anew,
        // or past them: they are made again. Resumed in SONGS, it carries on without them
        if (state.stage != Stage.SONGS.name) LibraryDatabase.restoreSongIndexes(engine.db.openHelper.writableDatabase)

        val first = STEPS.indexOf(state.stage).coerceAtLeast(0)
        for (step in STEPS.drop(first)) {
            val stage = Stage.values().firstOrNull { it.name == step }
            if (step != state.stage) {
                // SWEEP reads the scan status itself, for its guard
                if (stage != null) engine.lastScanMoved(state)
                state.stage = step
                restartStage(state)
            }
            when (step) {
                SWEEP -> sweep(state)
                FINISH -> return@run finish(state)
                else -> {
                    if (stage == Stage.SONGS) dropIndexesForAFirstScan(state)
                    runStage(stage!!, state)
                    finishStage(stage, state)
                }
            }
        }
        throw IllegalStateException("Full Scan ended without finishing")
    }

    /**
     * Deletes, table by table, the rows this scan didn't see: only where every row of the stage
     * arrived and its total held, and only if Navidrome hasn't scanned since the scan started.
     * Otherwise that removal waits for the next Full Scan.
     */
    private fun sweep(state: SyncStateRow) {
        val calm = !engine.lastScanMoved(state) && !state.scanMoved
        if (!calm) return
        for (stage in Stage.values()) {
            if (stage.name !in sweptStages(state)) continue
            while (true) {
                val deleted = engine.db.runInTransaction<Int> { sweepChunk(stage, state.scanId) }
                if (deleted == 0) break
            }
        }
    }

    private fun sweepChunk(stage: Stage, scanId: Long): Int = when (stage) {
        Stage.GENRES -> dao.sweepGenres(scanId)
        Stage.ARTISTS -> dao.sweepArtists(scanId)
        Stage.ALBUMS -> dao.sweepAlbums(scanId)
        Stage.SONGS -> dao.sweepSongs(scanId)
        Stage.ARTIST_DATA -> dao.sweepArtistData(scanId)
    }

    /** The stages whose counts held; none count once Navidrome scanned during the sync. */
    private fun sweptStages(state: SyncStateRow): Set<String> =
        if (state.scanMoved) emptySet() else state.sweepOk.split(",").filter { it.isNotEmpty() }.toSet()

    private fun finish(state: SyncStateRow): SyncOutcome {
        val skipped = Stage.values().filter { it.name !in sweptStages(state) }.toSet()
        dao.recountGenres()
        engine.finishScan(state, KIND, if (skipped.isEmpty()) ScanResult.DONE else ScanResult.DONE_PARTIAL, dao.maxArtistDataChangedAt())
        state.apply {
            fullScanDone = true
            // Every song's listening data was just written: the listening check starts from here
            listeningMark = startedAt
        }
        engine.save(state)
        return SyncOutcome.Done(skipped)
    }

    private fun isResumable(state: SyncStateRow) = state.isInterruptedFullScan()

    private fun startNewScan(state: SyncStateRow, scan: ScanState) {
        engine.beginScan(state, KIND, scan, pendingWatermark = 0)
        restartStage(state)
    }

    /** The stage starts again from its first page. */
    private fun restartStage(state: SyncStateRow) {
        state.nextOffset = 0
        state.stageReceived = 0
        state.stageFirstTotal = -1
        state.stageLastTotal = -1
        engine.save(state)
    }

    private fun runStage(stage: Stage, state: SyncStateRow) {
        val sizes = engine.pageSizes
        when (stage) {
            Stage.GENRES -> {
                val libraries = api.musicFolders()
                engine.onePage(stage, state, { api.genres() }) { page, st ->
                    // The listing has no counts: the stored ones stay until the recount at the end (LIB-4)
                    val stored = dao.storedGenres().associateBy { it.id }
                    dao.upsertGenres(page.items.map { item ->
                        item.row.apply {
                            seenScan = st.scanId
                            stored[id]?.let { songCount = it.songCount; albumCount = it.albumCount }
                        }
                    })
                    dao.replaceLibraries(libraries)
                }
            }
            Stage.ARTISTS -> engine.pageThrough(stage, state, sizes.artists, { start, end -> api.albumArtists(start, end) }, ::writeArtists)
            Stage.ALBUMS -> engine.pageThrough(stage, state, sizes.albums, { start, end -> api.albums(start, end) }, ::writeAlbums)
            Stage.SONGS -> engine.pageThrough(stage, state, sizes.songs, { start, end -> api.songs(start, end) }, ::writeSongs)
            Stage.ARTIST_DATA -> try {
                engine.pageThrough(stage, state, sizes.artistData, { start, end -> api.artistData(start, end) }, ::writeArtistData)
            } catch (e: NativeApiException.NotSupported) {
                // A server without the listing has no artist data: what was stored goes in the sweep
                state.stageFirstTotal = 0
                state.stageLastTotal = 0
                engine.save(state)
            }
        }
    }

    private fun writeArtists(page: NativePage<ArtistItem>, state: SyncStateRow) {
        dao.upsertArtists(page.items.map { it.row.apply { seenScan = state.scanId } })
        dao.deleteArtists(page.missingIds)
    }

    private fun writeAlbums(page: NativePage<AlbumItem>, state: SyncStateRow) {
        writer.albums(page.items, state.scanId)
        page.items.maxOfOrNull { it.row.importedAt }?.let { state.pendingWatermark = maxOf(state.pendingWatermark, it) }
        dao.deleteAlbums(page.missingIds)
    }

    private fun writeSongs(page: NativePage<SongItem>, state: SyncStateRow) {
        writer.songs(page.items, state.scanId)
        dao.deleteSongs(page.missingIds)
    }

    private fun writeArtistData(page: NativePage<ArtistDataItem>, state: SyncStateRow) {
        dao.replaceArtistData(page.items, state.scanId)
    }

    /**
     * A first scan writes its songs into an empty table without the song indexes and word-index
     * triggers, and makes them once the songs are in (code health LIB-P2: 100,000 songs took 20.9 s
     * to write with them, 8.2 s without, the build after included). A library that has songs keeps them.
     */
    private fun dropIndexesForAFirstScan(state: SyncStateRow) {
        if (state.isReady(Stage.SONGS) || state.nextOffset != 0) return
        val db = engine.db.openHelper.writableDatabase
        val empty = db.query("SELECT NOT EXISTS (SELECT 1 FROM song)").use { it.moveToFirst() && it.getInt(0) == 1 }
        if (empty) LibraryDatabase.dropSongIndexes(db)
    }

    /** Records whether the stage's counts allow its sweep, and marks it ready the first time. */
    private fun finishStage(stage: Stage, state: SyncStateRow) {
        // The songs are in: their indexes and word index before anything reads them (LIB-P2)
        if (stage == Stage.SONGS) LibraryDatabase.restoreSongIndexes(engine.db.openHelper.writableDatabase)
        val countsHeld = state.stageReceived == state.stageFirstTotal && state.stageLastTotal == state.stageFirstTotal
        val ok = state.sweepOk.split(",").filter { it.isNotEmpty() && it != stage.name }.toMutableList()
        if (countsHeld) ok += stage.name
        state.sweepOk = ok.joinToString(",")

        val newlyReady = !state.isReady(stage)
        if (newlyReady) state.setReady(stage)
        engine.save(state)
        if (newlyReady) engine.onReady(stage)
    }


    private companion object {
        val KIND = ScanKind.FULL
        const val SWEEP = "SWEEP"
        const val FINISH = "FINISH"
        val STEPS = Stage.values().map { it.name } + listOf(SWEEP, FINISH)
    }
}
