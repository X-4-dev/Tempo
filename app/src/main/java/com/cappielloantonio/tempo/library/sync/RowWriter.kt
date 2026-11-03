package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.db.AlbumArtistRow
import com.cappielloantonio.tempo.library.db.AlbumGenreRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.GenreRow
import com.cappielloantonio.tempo.library.db.SongArtistRow
import com.cappielloantonio.tempo.library.db.SongFactsRow
import com.cappielloantonio.tempo.library.db.SongGenreRow
import com.cappielloantonio.tempo.library.db.SongRowid
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.library.db.SyncDao
import com.cappielloantonio.tempo.navidrome.AlbumItem
import com.cappielloantonio.tempo.navidrome.GenreRef
import com.cappielloantonio.tempo.navidrome.SongItem
import java.util.Locale

/**
 * Writes listed albums and songs with their joins, plus stubs for the genres and album artists they
 * name, every row marked seen in [scanId]'s scan. Shared by Full Scan and Quick Scan; callers run it
 * inside their page's transaction.
 */
class RowWriter(private val dao: SyncDao) {
    fun albums(items: List<AlbumItem>, scanId: Long) {
        dao.upsertAlbums(items.map { it.row.apply { seenScan = scanId } })

        val genres = items.flatMap { it.genres }.distinctBy { it.id }
        val artists = items.flatMap { it.albumArtists }.distinctBy { it.id }
        stubGenres(genres, scanId)
        dao.insertIgnoreArtists(artists.map { ArtistRow(id = it.id, name = it.name, sortName = it.name.lowercase(Locale.ROOT), seenScan = scanId) })
        dao.touchArtists(artists.map { it.id }, scanId)

        val ids = items.map { it.row.id }
        dao.deleteAlbumGenres(ids)
        dao.insertIgnoreAlbumGenres(items.flatMap { item -> item.genres.map { AlbumGenreRow(item.row.id, it.id) } })
        dao.deleteAlbumArtists(ids)
        dao.insertIgnoreAlbumArtists(items.flatMap { item -> item.albumArtists.map { AlbumArtistRow(item.row.id, it.id) } })
    }

    fun songs(items: List<SongItem>, scanId: Long) {
        dao.upsertSongs(items.map { it.row.apply { seenScan = scanId } })
        stubGenres(items.flatMap { it.genres }.distinctBy { it.id }, scanId)
        dao.deleteSongGenres(items.map { it.row.id })
        val rowids = dao.rowidsOf(items.map { it.row.id })
        val rowidOf = rowids.associate { it.id to it.songRowid }
        // With each song's rowid, which the search reads a genre's songs by (PERF-1)
        dao.insertIgnoreSongGenres(items.flatMap { item ->
            val rowid = rowidOf[item.row.id] ?: return@flatMap emptyList()
            item.genres.map { SongGenreRow(item.row.id, it.id, rowid) }
        })
        facts(items, rowids)
    }

    /**
     * The smart playlist rule fields of songs already stored: facts, moods and album types, credited
     * artists, each song's rows replaced. Songs not stored are skipped. [known]: their rowids, when
     * the caller has just read them.
     */
    fun facts(items: List<SongItem>, known: List<SongRowid>? = null) {
        val byId = items.associateBy { it.row.id }
        val rowids = known ?: dao.rowidsOf(byId.keys.toList())
        if (rowids.isEmpty()) return
        val keys = rowids.map { it.songRowid }
        dao.upsertFacts(rowids.map { r ->
            val f = byId.getValue(r.id).facts
            SongFactsRow(r.songRowid, f.bpm, f.originalYear, f.compilation, f.playCount, f.playDate, f.rating, f.starred, f.starredAt)
        })
        dao.deleteValuesOf(keys)
        dao.insertIgnoreValues(rowids.flatMap { r ->
            val f = byId.getValue(r.id).facts
            f.moods.map { SongValueRow(SongValueRow.KIND_MOOD, lower(it), r.songRowid) } +
                f.releaseTypes.map { SongValueRow(SongValueRow.KIND_ALBUM_TYPE, lower(it), r.songRowid) }
        })
        dao.deleteSongArtistsOf(keys)
        dao.insertIgnoreSongArtists(rowids.flatMap { r ->
            val f = byId.getValue(r.id).facts
            f.artists.map { SongArtistRow(SongArtistRow.ROLE_ARTIST, it.id, lower(it.name), r.songRowid) } +
                f.albumArtists.map { SongArtistRow(SongArtistRow.ROLE_ALBUM_ARTIST, it.id, lower(it.name), r.songRowid) }
        })
    }

    private fun lower(text: String) = text.lowercase(Locale.ROOT)

    /** Stub rows for genres not stored yet, and every named genre marked seen, so the sweep keeps them. */
    private fun stubGenres(genres: List<GenreRef>, scanId: Long) {
        dao.insertIgnoreGenres(genres.map { GenreRow(id = it.id, name = it.name, seenScan = scanId) })
        dao.touchGenres(genres.map { it.id }, scanId)
    }
}
