package com.cappielloantonio.tempo.library.sync

import android.util.Log
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.LovedAlbumRow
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

/** The user's loves by id, each with when it was loved (epoch ms; 0 when not known). */
data class StarredIds(val songs: Map<String, Long>, val albums: Map<String, Long>, val artists: Map<String, Long>)

/**
 * Keeps the listening data in the local copy fresh after start-up (spec §12.2), off every path that
 * opens the app or plays: (1) the albums played since the listening mark get their songs' play
 * counts and dates again; (2) loves are replaced from getStarred2; (3) when [ratingsDue], ratings
 * and album ratings from `/api/song` and `/api/album?has_rating=true`, where only a complete pass clears
 * ratings the server dropped.
 * The mark moves to this run's start once steps 1 and 2 complete, and the library is marked checked:
 * Home's listening sections read the local copy from then on ([lovesChanged] and [playsChanged] say
 * which of them to read again).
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

    /** Whether [run] changed a love. */
    var lovesChanged = false
        private set

    /** Whether [run] changed which albums were played last (plays Tempo stored itself change nothing). */
    var playsChanged = false
        private set

    fun run(): Outcome {
        val startedAt = clock()
        val state = dao.state()
        if (state == null || !state.fullScanDone) return Outcome.SKIPPED

        val playedBefore = lastPlayedAlbums()
        recentPlays(state.listeningMark)
        playsChanged = lastPlayedAlbums() != playedBefore
        loves()
        dao.setListeningMark(startedAt)
        dao.setListeningChecked()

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
            val before = lovesNow()
            dao.clearLoved()
            val rowids = dao.rowidsOf(starred.songs.keys.toList())
            dao.insertIgnoreFacts(rowids.map { SongFactsRow(songRowid = it.songRowid) })
            rowids.forEach { dao.setSongLoved(it.songRowid, true, starred.songs.getValue(it.id)) }
            dao.clearLovedArtists()
            dao.insertLovedArtists(starred.artists.map { (id, at) -> LovedArtistRow(id, at) })
            dao.clearLovedAlbums()
            dao.insertLovedAlbums(starred.albums.map { (id, at) -> LovedAlbumRow(id, at) })
            lovesChanged = lovesNow() != before
        }
    }

    /** The albums Home's Recently played shows first, in order. */
    private fun lastPlayedAlbums(): List<String> {
        val ids = LinkedHashSet<String>()
        db.browseDao().playedAlbumIds(null).use { cursor ->
            while (ids.size < LAST_PLAYED && cursor.moveToNext()) cursor.getString(0)?.let { ids += it }
        }
        return ids.toList()
    }

    /** Every love with its date, songs, albums and artists apart. */
    private fun lovesNow(): List<Map<String, Long>> {
        val browse = db.browseDao()
        return listOf(browse.lovedSongs(), browse.lovedAlbums(), dao.lovedArtistRows()).map { rows -> rows.associate { it.id to it.starredAt } }
    }

    /**
     * Whether the pass completed, songs then albums; a failed page keeps what was written and clears
     * nothing of its kind (the songs' pass, once complete, clears before the albums are read). Album
     * ratings came from the full sync alone before: one set elsewhere later never reached the search's
     * Rated 4+.
     */
    private fun ratings(): Boolean {
        val rated = HashSet<Long>()
        val ratedAlbums = HashSet<String>()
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
        // The songs' pass is complete on its own: an album page failing later doesn't keep their stale ratings
        db.runInTransaction { dao.zeroRatings(dao.ratedRowids().filter { it !in rated }) }
        try {
            eachPage({ start, end -> api.ratedAlbums(start, end) }) { page ->
                db.runInTransaction {
                    page.items.forEach {
                        dao.setAlbumRating(it.row.id, it.row.rating)
                        ratedAlbums += it.row.id
                    }
                }
            }
        } catch (e: NativeApiException) {
            Log.i(TAG, "The album ratings pass stopped early; no album rating cleared", e)
            return false
        }
        db.runInTransaction { dao.zeroAlbumRatings(dao.ratedAlbumIds().filter { it !in ratedAlbums }) }
        return true
    }

    private fun <T> eachPage(fetch: (Int, Int) -> NativePage<T>, write: (NativePage<T>) -> Unit) {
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
        const val LAST_PLAYED = 20
    }
}
