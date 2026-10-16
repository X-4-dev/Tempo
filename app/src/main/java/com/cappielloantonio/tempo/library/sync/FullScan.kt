package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.AlbumArtistRow
import com.cappielloantonio.tempo.library.db.AlbumGenreRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.GenreRow
import com.cappielloantonio.tempo.library.db.SongGenreRow
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.navidrome.AlbumItem
import com.cappielloantonio.tempo.navidrome.ArtistItem
import com.cappielloantonio.tempo.navidrome.GenreRef
import com.cappielloantonio.tempo.navidrome.NativePage
import com.cappielloantonio.tempo.navidrome.NativeRules
import com.cappielloantonio.tempo.navidrome.SongItem
import java.util.Locale

/**
 * Downloads the whole library (spec §7): genres, album artists, albums and songs, each row marked
 * with this scan's id, so that what the server no longer lists can be swept at the end. A stopped
 * or killed scan resumes at its next page, unless Navidrome scanned meanwhile: then the stage it
 * was in starts again.
 */
class FullScan(private val engine: SyncEngine) {
    private val dao = engine.db.syncDao()
    private val api = engine.api

    fun run(resume: Boolean): SyncOutcome = engine.run {
        val state = engine.state()
        if (resume && isResumable(state)) {
            state.result = "RUNNING"
            engine.save(state)
            if (engine.lastScanMoved(state)) restartStage(state)
        } else {
            startNewScan(state)
        }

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
            finishedAt = now
            result = if (skipped.isEmpty()) "DONE" else "DONE_PARTIAL"
        }
        engine.save(state)
        return SyncOutcome.Done(skipped)
    }

    private fun isResumable(state: SyncStateRow) =
        state.kind == KIND && state.result in setOf("RUNNING", "STOPPED", "FAILED")

    private fun startNewScan(state: SyncStateRow) {
        val scan = api.scanStatus()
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
        }
    }

    private fun writeArtists(page: NativePage<ArtistItem>, state: SyncStateRow) {
        dao.upsertArtists(page.items.map { it.row.apply { seenScan = state.scanId } })
        dao.deleteArtists(page.missingIds)
    }

    private fun writeAlbums(page: NativePage<AlbumItem>, state: SyncStateRow) {
        val scanId = state.scanId
        dao.upsertAlbums(page.items.map { it.row.apply { seenScan = scanId } })

        val genres = page.items.flatMap { it.genres }.distinctBy { it.id }
        val artists = page.items.flatMap { it.albumArtists }.distinctBy { it.id }
        stubGenres(genres, scanId)
        dao.insertIgnoreArtists(artists.map { ArtistRow(id = it.id, name = it.name, sortName = it.name.lowercase(Locale.ROOT), seenScan = scanId) })
        dao.touchArtists(artists.map { it.id }, scanId)

        val ids = page.items.map { it.row.id }
        dao.deleteAlbumGenres(ids)
        dao.insertIgnoreAlbumGenres(page.items.flatMap { item -> item.genres.map { AlbumGenreRow(item.row.id, it.id) } })
        dao.deleteAlbumArtists(ids)
        dao.insertIgnoreAlbumArtists(page.items.flatMap { item -> item.albumArtists.map { AlbumArtistRow(item.row.id, it.id) } })

        page.items.maxOfOrNull { it.row.importedAt }?.let { state.pendingWatermark = maxOf(state.pendingWatermark, it) }
        dao.deleteAlbums(page.missingIds)
    }

    private fun writeSongs(page: NativePage<SongItem>, state: SyncStateRow) {
        val scanId = state.scanId
        dao.upsertSongs(page.items.map { it.row.apply { seenScan = scanId } })
        stubGenres(page.items.flatMap { it.genres }.distinctBy { it.id }, scanId)
        dao.deleteSongGenres(page.items.map { it.row.id })
        dao.insertIgnoreSongGenres(page.items.flatMap { item -> item.genres.map { SongGenreRow(item.row.id, it.id) } })
        dao.deleteSongs(page.missingIds)
    }

    /** Stub rows for genres not stored yet, and every named genre marked seen, so the sweep keeps them. */
    private fun stubGenres(genres: List<GenreRef>, scanId: Long) {
        dao.insertIgnoreGenres(genres.map { GenreRow(id = it.id, name = it.name, seenScan = scanId) })
        dao.touchGenres(genres.map { it.id }, scanId)
    }

    /** Records whether the stage's counts allow its sweep, and marks it ready the first time. */
    private fun finishStage(stage: Stage, state: SyncStateRow) {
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
    }

    private fun setReady(state: SyncStateRow, stage: Stage) = when (stage) {
        Stage.GENRES -> state.readyGenres = true
        Stage.ARTISTS -> state.readyArtists = true
        Stage.ALBUMS -> state.readyAlbums = true
        Stage.SONGS -> state.readySongs = true
    }

    private companion object {
        const val KIND = "full"
        const val SWEEP = "SWEEP"
        const val FINISH = "FINISH"
        val STEPS = Stage.values().map { it.name } + listOf(SWEEP, FINISH)
    }
}
