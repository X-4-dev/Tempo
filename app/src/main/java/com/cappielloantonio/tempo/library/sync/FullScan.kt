package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.navidrome.AlbumItem
import com.cappielloantonio.tempo.navidrome.ArtistDataItem
import com.cappielloantonio.tempo.navidrome.ArtistItem
import com.cappielloantonio.tempo.navidrome.NativeApiException
import com.cappielloantonio.tempo.navidrome.NativePage
import com.cappielloantonio.tempo.navidrome.NativeRules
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
        // Never while Navidrome scans: its artist data fill writes until the scan ends
        val scan = api.scanStatus()
        if (scan.scanning) return@run engine.waitForServer()
        if (resume && isResumable(state)) {
            state.result = "RUNNING"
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
        val now = engine.clock()
        state.apply {
            // An album that Navidrome's scan re-imported after we read it can sit below newer ones read
            // later: the next Quick Scan then starts from before that scan
            watermark = if (scanMoved) minOf(pendingWatermark, NativeRules.epochMillis(lastScanAtStart)) else pendingWatermark
            lastSuccessLastScan = lastScanAtStart
            lastSuccessKind = KIND
            lastSuccessAt = now
            fullScanDone = true
            artistDataMark = engine.artistDataMark(this, dao.maxArtistDataChangedAt())
            // Everything was read: a Quick Scan's unfinished artist data pass is done with
            artistDataPass = null
            artistDataOffset = 0
            // Every song's listening data was just written: the listening check starts from here
            listeningMark = startedAt
            finishedAt = now
            result = if (skipped.isEmpty()) "DONE" else "DONE_PARTIAL"
        }
        engine.save(state)
        return SyncOutcome.Done(skipped)
    }

    private fun isResumable(state: SyncStateRow) =
        state.kind == KIND && state.result in setOf("RUNNING", "STOPPED", "FAILED")

    private fun startNewScan(state: SyncStateRow, scan: ScanState) {
        state.apply {
            scanId += 1
            kind = KIND
            lastScanAtStart = scan.lastScan
            lastScanSeen = scan.lastScan
            result = "RUNNING"
            stage = Stage.GENRES.name
            sweepOk = ""
            scanMoved = scan.scanning
            pendingWatermark = 0
            failureReason = null
            error = null
            waitingForScan = false
            startedAt = engine.clock()
            finishedAt = 0
        }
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
                    dao.upsertGenres(page.items.map { it.row.apply { seenScan = st.scanId } })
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
        if (isReady(state, Stage.SONGS) || state.nextOffset != 0) return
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

        val newlyReady = !isReady(state, stage)
        if (newlyReady) setReady(state, stage)
        engine.save(state)
        if (newlyReady) engine.onReady(stage)
    }

    private fun isReady(state: SyncStateRow, stage: Stage) = when (stage) {
        Stage.GENRES -> state.readyGenres
        Stage.ARTISTS -> state.readyArtists
        Stage.ALBUMS -> state.readyAlbums
        Stage.SONGS -> state.readySongs
        Stage.ARTIST_DATA -> state.readyArtistData
    }

    private fun setReady(state: SyncStateRow, stage: Stage) = when (stage) {
        Stage.GENRES -> state.readyGenres = true
        Stage.ARTISTS -> state.readyArtists = true
        Stage.ALBUMS -> state.readyAlbums = true
        Stage.SONGS -> state.readySongs = true
        Stage.ARTIST_DATA -> state.readyArtistData = true
    }

    private companion object {
        const val KIND = "full"
        const val SWEEP = "SWEEP"
        const val FINISH = "FINISH"
        val STEPS = Stage.values().map { it.name } + listOf(SWEEP, FINISH)
    }
}
