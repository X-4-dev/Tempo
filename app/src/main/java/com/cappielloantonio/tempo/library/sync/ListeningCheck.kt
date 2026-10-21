package com.cappielloantonio.tempo.library.sync

import android.util.Log
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.LovedArtistRow
import com.cappielloantonio.tempo.library.db.SongFactsRow
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.NativeApiException
import com.cappielloantonio.tempo.navidrome.NativePage
import com.cappielloantonio.tempo.navidrome.SongItem

/** What the listening check asks the Subsonic API: the recently played albums and the user's loves. */
interface ListeningSubsonic {
    /** Albums by when they were last played, newest first. */
    fun recentAlbums(offset: Int, size: Int): List<RecentAlbum>

    fun starred(): StarredIds
}

data class RecentAlbum(val id: String, val playedMs: Long)

/** The user's loves: songs with when they were loved, albums, artists. */
data class StarredIds(val songs: Map<String, Long>, val albums: Set<String>, val artists: Set<String>)

/**
 * Keeps the listening data in the local copy fresh after start-up (spec §12.2), off every path that
 * opens the app or plays: (1) the albums played since the listening mark get their songs' play
 * counts and dates again; (2) loves are replaced from getStarred2; (3) when [ratingsDue], ratings
 * from `/api/song?has_rating=true`, where only a complete pass clears ratings the server dropped.
 * The mark moves to this run's start once steps 1 and 2 complete.
 */
class ListeningCheck(
    private val db: LibraryDatabase,
    private val api: NativeApi,
    private val subsonic: ListeningSubsonic,
    private val clock: () -> Long,
    private val ratingsDue: () -> Boolean,
    private val ratingsDone: (Long) -> Unit,
    private val songBatch: Int = 50,
    private val ratingsPage: Int = 500,
) {
    enum class Outcome { DONE, PARTIAL, SKIPPED }

    private val dao = db.syncDao()
    private val writer = RowWriter(dao)

    fun run(): Outcome {
        val startedAt = clock()
        val state = dao.state()
        if (state == null || !state.fullScanDone) return Outcome.SKIPPED

        recentPlays(state.listeningMark)
        loves()
        dao.setListeningMark(startedAt)

        if (!ratingsDue()) return Outcome.DONE
        return if (ratings()) {
            ratingsDone(clock())
            Outcome.DONE
        } else {
            Outcome.PARTIAL
        }
    }

    private fun recentPlays(mark: Long) {
        val played = ArrayList<String>()
        var offset = 0
        pages@ while (true) {
            val page = subsonic.recentAlbums(offset, RECENT_PAGE)
            for (album in page) {
                if (album.playedMs <= mark) break@pages
                played += album.id
            }
            if (page.size < RECENT_PAGE) break
            offset += RECENT_PAGE
        }
        for (batch in played.chunked(songBatch)) {
            eachPage({ start, end -> api.songs(start, end, batch) }) { page -> db.runInTransaction { writer.facts(page.items) } }
        }
    }

    private fun loves() {
        val starred = subsonic.starred()
        db.runInTransaction {
            dao.clearLoved()
            val rowids = dao.rowidsOf(starred.songs.keys.toList())
            dao.insertIgnoreFacts(rowids.map { SongFactsRow(songRowid = it.songRowid) })
            rowids.forEach { dao.setSongLoved(it.songRowid, true, starred.songs.getValue(it.id)) }
            dao.clearLovedArtists()
            dao.insertLovedArtists(starred.artists.map { LovedArtistRow(it) })
        }
    }

    /** Whether the pass completed; a failed page keeps what was written and clears nothing. */
    private fun ratings(): Boolean {
        val rated = HashSet<Long>()
        try {
            eachPage({ start, end -> api.ratedSongs(start, end) }) { page ->
                db.runInTransaction {
                    val ratings = page.items.associate { it.row.id to it.facts.rating }
                    val rowids = dao.rowidsOf(ratings.keys.toList())
                    dao.insertIgnoreFacts(rowids.map { SongFactsRow(songRowid = it.songRowid) })
                    rowids.forEach {
                        dao.setSongRating(it.songRowid, ratings.getValue(it.id))
                        rated += it.songRowid
                    }
                }
            }
        } catch (e: NativeApiException) {
            Log.i(TAG, "The ratings pass stopped early; nothing cleared", e)
            return false
        }
        db.runInTransaction { dao.zeroRatings(dao.ratedRowids().filter { it !in rated }) }
        return true
    }

    private fun eachPage(fetch: (Int, Int) -> NativePage<SongItem>, write: (NativePage<SongItem>) -> Unit) {
        var start = 0
        while (true) {
            val page = fetch(start, start + ratingsPage)
            write(page)
            start += page.received
            if (page.received == 0 || start >= page.total) return
        }
    }

    private companion object {
        const val TAG = "ListeningCheck"
        const val RECENT_PAGE = 50
    }
}
