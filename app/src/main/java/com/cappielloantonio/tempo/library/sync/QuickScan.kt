package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.ScanKind
import com.cappielloantonio.tempo.library.db.ScanResult
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.navidrome.NativeApiException
import com.cappielloantonio.tempo.navidrome.NativeRules
import com.cappielloantonio.tempo.navidrome.ScanState
import com.cappielloantonio.tempo.navidrome.SongItem

/**
 * Brings a fully synced library up to date with what Navidrome changed since (spec §8): the albums
 * it imported at or after the watermark, newest first, then their songs and album artists, then the
 * artist data that changed since the last sync read it, then the AudioMuse listings an import changed
 * ([ListingPass]). Needs a finished Full Scan, and doesn't
 * start while Navidrome is scanning. If Navidrome scans meanwhile, the Quick Scan starts again once; if it scans
 * again, the run ends to be retried later. A stopped Quick Scan isn't resumed but run again.
 *
 * The artists stored without a photo are asked for again, changed or not: a photo can reach the
 * server with no scan to tell us and no album changed, so a row synced before that stayed grey in
 * the lists until the next Full Scan, while the artist page, which asks the server by id, showed the
 * photo. Each at most once in [COVER_RECHECK_MS] (LIB-2): asked on every sync, a library with
 * thousands of artists that never get a photo made a request per hundred of them every time.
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
    private val soundGenres = SoundGenreWriter(dao)

    /**
     * The genres whose counts this run may have changed (v1 review LIB-4): those of every album and
     * song it rewrote or deleted, read before and after. A pass started again keeps what the first
     * one touched.
     */
    private val touchedGenres = LinkedHashSet<String>()

    /** The last sync didn't finish: what it rewrote no longer looks changed, so every genre is recounted. */
    private var recountAll = false

    /** Navidrome scanned or imported during this pass. */
    private class ServerScanned : RuntimeException("Navidrome scanned or imported during the Quick Scan")

    /** The pass can't go on (too many changes); the outcome says why. */
    private class Ended(val outcome: SyncOutcome) : RuntimeException()

    fun run(): SyncOutcome = engine.run {
        val state = engine.state()
        if (!state.fullScanDone) return@run SyncOutcome.Failed(SyncOutcome.Reason.NEEDS_FULL_SCAN, null)
        recountAll = state.result?.interrupted == true

        var scan = api.scanStatus()
        // Never while Navidrome scans or imports: its artist data fill and AudioMuse's import write until they end
        if (scan.busy) return@run engine.waitForServer()
        // A library synced before artist data existed reads it even when Navidrome hasn't scanned since;
        // a scan or an import since the last successful sync is a change
        if (scan.lastScan == state.lastSuccessLastScan && scan.lastImport == state.lastSuccessLastImport && state.readyArtistData &&
            !dao.listingPassUnderWay() && !switchesToSoundGenres(state)
        ) {
            return@run upToDate(state)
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
                // Still scanning or importing (a fill takes hours): wait for it, as a sync starting now would
                if (scan.busy) return@run engine.waitForServer()
            }
        }
        throw IllegalStateException("Quick Scan ended without finishing")
    }

    /**
     * Navidrome hasn't scanned: only the artists without a photo are asked for. No scan begins, so
     * [SyncEngine.checkStop] isn't for here: it would mark the last scan stopped, and a finished Full
     * Scan would be offered for resuming. An interrupted Full Scan stays resumable, and one that
     * skipped removals goes on saying so.
     */
    private fun upToDate(state: SyncStateRow): SyncOutcome {
        val ids = dao.artistsWithoutCover(engine.clock() - COVER_RECHECK_MS)
        var done = 0
        for (batch in ids.chunked(artistBatch)) {
            if (engine.isStopped()) return SyncOutcome.Stopped(Stage.ARTISTS, done, ids.size)
            checkArtists(batch, state)
            done += batch.size
            engine.progress(SyncProgress(Stage.ARTISTS, done, ids.size))
        }
        if (!state.isInterruptedFullScan() && state.result != ScanResult.DONE_PARTIAL) state.result = ScanResult.UP_TO_DATE
        state.waitingForScan = false
        engine.save(state)
        return SyncOutcome.UpToDate
    }

    /**
     * A library still on file genres, on a server that has imported, asks for the genre tree even when
     * Navidrome hasn't changed (one small call): an app update installed after the server's import must switch on its first sync,
     * not at the next scan (device check 2026-11-22). True when it just switched: the pass then reads
     * every tag again.
     */
    private fun switchesToSoundGenres(state: SyncStateRow): Boolean {
        if (state.genreSource == SyncStateRow.GENRE_SOURCE_SOUND) return false
        // A tree comes with an AudioMuse import: a server that never imported has none to ask for
        if (state.lastSuccessLastImport == null) return false
        GenreTreeStep(engine).run(state)
        return state.genreSource == SyncStateRow.GENRE_SOURCE_SOUND
    }

    private fun pass(state: SyncStateRow): SyncOutcome {
        phase(state, Stage.GENRES)
        genres(state)
        phase(state, Stage.ALBUMS)
        val changes = albums(state)
        phase(state, Stage.SONGS)
        songs(changes, state)
        phase(state, Stage.ARTISTS)
        artists(changes.artists + dao.artistsWithoutCover(engine.clock() - COVER_RECHECK_MS), state)
        phase(state, Stage.ARTIST_DATA)
        artistData(state)
        // The AudioMuse listings, only those an import changed or a killed pass left part way: on a
        // server without imports nothing more runs, not even a check
        // The genre tree, and the switch to sound genres: before the tags pass, which then reads every row
        GenreTreeStep(engine).run(state)
        val due = listings(state).filter { it.isDue(state) }
        for (listing in due) {
            phase(state, listing.stage)
            listing.run(state)
        }
        // AudioMuse's values changed: the mood (and instrument) counts the filter sheet orders by
        if (due.any { it.stage == Stage.TAGS }) dao.recountValueLabels()
        // No phase check comes after this one: a scan that started during it is noted for finish
        engine.lastScanMoved(state)
        return finish(state)
    }

    /**
     * The AudioMuse listing passes (spec 2026-11-09 §5.2), in stage order. On sound genres the tags
     * pass writes only songs per page and derives the albums once at its end: those whose tracks'
     * genres changed, or every album when it read the whole listing (the switch's, a first read), the
     * tree changed since its mark (an album's main genre and spelling come from it), or it resumed
     * part way (the changed albums of the earlier run are gone).
     */
    private fun listings(state: SyncStateRow): List<ListingPass<*>> {
        val sound = state.genreSource == SyncStateRow.GENRE_SOURCE_SOUND
        val mark = dao.listingPass(Stage.TAGS.name)?.mark
        val treeMoved = mark != null && (state.genreTreeChangedAt ?: 0) > mark
        val tags = SoundGenreWriter(dao, recount = false, deferAlbums = true)
        return listOf(
            ListingPass(engine, Stage.TAGS, api::songTags, tags::songTags, finish = { resumed ->
                if (sound) {
                    val albums = if (mark == null || treeMoved || resumed) dao.allAlbumIds() else tags.changedAlbums.toList()
                    SoundGenreWriter.finishDeferred(engine.db, dao, albums, { engine.checkStop(Stage.TAGS, state) }) { done, total ->
                        engine.progress(SyncProgress(Stage.ALBUMS, done, total))
                    }
                }
            }),
            ListingPass(engine, Stage.ARTIST_SOUNDS_LIKE, api::artistSoundsLike, dao::replaceArtistSoundsLike),
            ListingPass(engine, Stage.ALBUM_SOUNDS_LIKE, api::albumSoundsLike, dao::replaceAlbumSoundsLike),
            ListingPass(engine, Stage.SAME_AUDIO, api::songSameAudio, dao::replaceSameAudio),
        )
    }

    /** What the albums phase found: albums still listed, every changed id, and album artists to check. */
    private class Changes {
        val listed = LinkedHashSet<String>()
        val all = LinkedHashSet<String>()
        val artists = LinkedHashSet<String>()
    }

    /** Before each phase: starts the pass again if Navidrome has scanned or imported since it began. */
    private fun phase(state: SyncStateRow, stage: Stage) {
        if (engine.serverMoved(state)) throw ServerScanned()
        state.stage = stage.name
        engine.save(state)
    }

    private fun start(state: SyncStateRow, scan: ScanState) {
        engine.beginScan(state, KIND, scan, pendingWatermark = state.watermark)
        engine.save(state)
    }

    /** All genres again; those the server no longer lists go when the count held (Full Scan's guard). */
    private fun genres(state: SyncStateRow) {
        engine.checkStop(Stage.GENRES, state)
        val libraries = api.musicFolders()
        val page = api.genres()
        // Once switched, the genres are AudioMuse's (spec 2026-11-22 §5.3): Navidrome's listing is only read for the libraries
        val sound = state.genreSource == SyncStateRow.GENRE_SOURCE_SOUND
        engine.db.runInTransaction {
            // The listing has no counts: the stored ones stay until this run recounts them (LIB-4)
            if (!sound) {
                val stored = dao.storedGenres().associateBy { it.id }
                dao.upsertGenres(page.items.map { item ->
                    item.row.apply {
                        seenScan = state.scanId
                        stored[id]?.let { songCount = it.songCount; albumCount = it.albumCount }
                    }
                })
            }
            dao.replaceLibraries(libraries)
        }
        if (sound || page.received != page.total || state.scanMoved) return
        while (engine.db.runInTransaction<Int> { dao.sweepGenres(state.scanId) } > 0) Unit
    }

    /**
     * Albums by import time, newest first, down to the first one imported before the watermark (those
     * equal to it are read again). Missing ones are deleted with their songs.
     */
    private fun albums(state: SyncStateRow): Changes {
        val changes = Changes()
        val changed = changes.all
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
                // the artists they named before, as well as now
                changes.artists += dao.albumArtistIdsOf(fresh.map { it.row.id } + page.missingIds)
                touchedGenres += dao.genreIdsOfAlbums(fresh.map { it.row.id } + page.missingIds)
                writer.albums(fresh, state.scanId)
                fresh.maxOfOrNull { it.row.importedAt }?.let { state.pendingWatermark = maxOf(state.pendingWatermark, it) }
                dao.deleteAlbumsWithSongs(page.missingIds)
                touchedGenres += dao.genreIdsOfAlbums(fresh.map { it.row.id })
                engine.save(state)
            }
            changes.listed += fresh.map { it.row.id }
            changes.artists += fresh.flatMap { item -> item.albumArtists.map { it.id } + listOfNotNull(item.row.albumArtistId) }
            changed += fresh.map { it.row.id }
            changed += page.missingIds
            engine.progress(SyncProgress(Stage.ALBUMS, changed.size, changed.size))
            if (changed.size > maxChangedAlbums) throw tooManyChanges(changed.size)

            start += page.received
            if (fresh.size < page.items.size || page.received == 0 || start >= page.total) break
        }
        return changes
    }

    /**
     * The changed albums' songs, [songBatch] albums at a time, each batch replaced in one transaction.
     * Then the albums songs moved out of, which Navidrome doesn't list as changed (write tests,
     * 2026-10-19): deleted when no song is left, else recounted.
     */
    private fun songs(changes: Changes, state: SyncStateRow) {
        val movedFrom = LinkedHashSet<String>()
        var done = 0
        for (batch in changes.listed.toList().chunked(songBatch)) {
            engine.checkStop(Stage.SONGS, state)
            val items = mutableListOf<SongItem>()
            val missing = mutableListOf<String>()
            var start = 0
            while (true) {
                val page = api.songs(start, start + engine.pageSizes.songs, batch)
                items += page.items
                missing += page.missingIds
                start += page.received
                if (page.received == 0 || start >= page.total) break
            }
            engine.db.runInTransaction {
                movedFrom += dao.albumsSongsLeave(items.map { it.row.id } + missing, batch)
                // their genres before: the albums' own songs were read with the albums; these are songs
                // coming from albums not listed as changed (or from an earlier batch)
                touchedGenres += dao.genreIdsOfSongs(items.map { it.row.id } + missing)
                // Written in place, then what didn't come back goes: songs keep their rowids (LIB-P3)
                writer.songs(items, state.scanId)
                dao.deleteSongsOfAlbumsNotSeen(batch, state.scanId)
                dao.deleteSongs(missing)
                // Sound genres: the albums derived again without the songs that just went (the writer saw them still stored)
                if (soundGenres.isSound()) soundGenres.refreshAlbums(batch)
                touchedGenres += dao.genreIdsOfAlbums(batch)
            }
            done += batch.size
            engine.progress(SyncProgress(Stage.SONGS, done, changes.listed.size))
        }

        val left = (movedFrom - changes.all).toList()
        if (left.isEmpty()) return
        engine.db.runInTransaction {
            val empty = dao.albumsWithoutSongs(left)
            changes.artists += dao.albumArtistIdsOf(empty)
            touchedGenres += dao.genreIdsOfAlbums(empty)
            dao.deleteAlbumsWithSongs(empty)
            dao.recountAlbums(left - empty.toSet())
            // Sound genres: the albums songs left derive theirs again from the songs they kept
            if (soundGenres.isSound()) soundGenres.refreshAlbums(left - empty.toSet())
        }
    }

    /** The album artists to check, [artistBatch] at a time. */
    private fun artists(ids: Set<String>, state: SyncStateRow) {
        for (batch in ids.toList().chunked(artistBatch)) {
            engine.checkStop(Stage.ARTISTS, state)
            checkArtists(batch, state)
        }
    }

    /** One batch of album artists: refreshed, or deleted when gone and unused. */
    private fun checkArtists(batch: List<String>, state: SyncStateRow) {
        val page = api.albumArtists(0, batch.size, batch)
        engine.db.runInTransaction {
            dao.upsertArtists(page.items.map { it.row.apply { seenScan = state.scanId } })
            dao.markCoverChecked(batch, engine.clock())
            val returned = page.items.map { it.row.id }.toSet()
            val gone = dao.unreferencedArtists(batch.filter { it !in returned })
            dao.deleteArtists(gone)
            dao.deleteArtistData(gone)
        }
    }

    /**
     * The artist data that changed at or after the last mark (all of it without one), page by page.
     * No sweep: an artist's row goes with the next Full Scan, and readers skip artists not synced.
     * A server without the listing has none to give.
     */
    private fun artistData(state: SyncStateRow) {
        val since = state.artistDataMark?.let(NativeRules::rfc3339)
        // A killed run carries on where it stopped while the listing can't have changed: the same mark,
        // and no Navidrome scan since (the server writes artist data only while scanning)
        val pass = "${since ?: ""}|${state.lastScanAtStart}"
        var start = if (state.artistDataPass == pass) state.artistDataOffset else 0
        while (true) {
            engine.checkStop(Stage.ARTIST_DATA, state)
            val page = try {
                api.artistData(start, start + engine.pageSizes.artistData, since)
            } catch (e: NativeApiException.NotSupported) {
                return
            }
            start += page.received
            engine.db.runInTransaction {
                dao.replaceArtistData(page.items, state.scanId)
                state.artistDataPass = pass
                state.artistDataOffset = start
                engine.save(state)
            }
            engine.afterPage(Stage.ARTIST_DATA, start)
            engine.progress(SyncProgress(Stage.ARTIST_DATA, start, page.total))
            if (page.received == 0 || start >= page.total) break
        }
    }

    /** Rows already written stay; the watermark doesn't move, so the next sync sees them again. */
    private fun tooManyChanges(count: Int) =
        Ended(engine.fail(SyncOutcome.Reason.TOO_MANY_CHANGES, count.toString(), count.toString()))

    private fun finish(state: SyncStateRow): SyncOutcome {
        // Sound genres whose songs all went (deleted albums, a retune) go too
        if (state.genreSource == SyncStateRow.GENRE_SOURCE_SOUND) dao.deleteEmptySoundGenres(dao.soundGenreIds())
        if (recountAll) dao.recountGenres() else dao.recountGenres(touchedGenres.toList())
        engine.finishScan(state, KIND, ScanResult.DONE, dao.maxArtistDataChangedAt() ?: state.artistDataMark)
        // A library synced before artist data existed has it from its first Quick Scan
        val artistDataNow = !state.readyArtistData
        state.readyArtistData = true
        engine.save(state)
        if (artistDataNow) engine.onReady(Stage.ARTIST_DATA)
        return SyncOutcome.Done(emptySet())
    }

    companion object {
        private val KIND = ScanKind.QUICK

        /** How long an artist asked about while without a photo isn't asked again (LIB-2). */
        const val COVER_RECHECK_MS = 24 * 60 * 60 * 1000L
    }
}
