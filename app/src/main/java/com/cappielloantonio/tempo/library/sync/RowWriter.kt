package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.db.AlbumArtistRow
import com.cappielloantonio.tempo.library.db.AlbumGenreRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.GenreRow
import com.cappielloantonio.tempo.library.db.SongGenreRow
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
        dao.insertIgnoreSongGenres(items.flatMap { item -> item.genres.map { SongGenreRow(item.row.id, it.id) } })
    }

    /** Stub rows for genres not stored yet, and every named genre marked seen, so the sweep keeps them. */
    private fun stubGenres(genres: List<GenreRef>, scanId: Long) {
        dao.insertIgnoreGenres(genres.map { GenreRow(id = it.id, name = it.name, seenScan = scanId) })
        dao.touchGenres(genres.map { it.id }, scanId)
    }
}
