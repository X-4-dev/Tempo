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
import com.cappielloantonio.tempo.library.db.ValueLabelRow
import com.cappielloantonio.tempo.library.db.SyncDao
import com.cappielloantonio.tempo.navidrome.AlbumItem
import com.cappielloantonio.tempo.navidrome.GenreRef
import com.cappielloantonio.tempo.navidrome.SongItem
import java.util.Locale

/**
 * Writes listed albums and songs with their joins, plus stubs for the genres and album artists they
 * name, every row marked seen in [scanId]'s scan. Shared by Full Scan and Quick Scan; callers run it
 * inside their page's transaction. [recountSoundGenres]: as [SoundGenreWriter]'s `recount`.
 */
class RowWriter(private val dao: SyncDao, recountSoundGenres: Boolean = true) {
    private val soundGenres = SoundGenreWriter(dao, recountSoundGenres)

    fun albums(items: List<AlbumItem>, scanId: Long) {
        dao.upsertAlbums(items.map { it.row.apply { seenScan = scanId } })

        // Once switched to sound genres, an album's come from its tracks (SoundGenreWriter), not the listing's file genres
        val sound = soundGenres.isSound()
        val genres = items.flatMap { it.genres }.distinctBy { it.id }
        val artists = items.flatMap { it.albumArtists }.distinctBy { it.id }
        if (!sound) stubGenres(genres, scanId)
        dao.insertIgnoreArtists(artists.map { ArtistRow(id = it.id, name = it.name, sortName = it.name.lowercase(Locale.ROOT), seenScan = scanId) })
        dao.touchArtists(artists.map { it.id }, scanId)

        val ids = items.map { it.row.id }
        if (!sound) {
            dao.deleteAlbumGenres(ids)
            dao.insertIgnoreAlbumGenres(items.flatMap { item -> item.genres.map { AlbumGenreRow(item.row.id, it.id) } })
        }
        dao.deleteAlbumArtists(ids)
        dao.insertIgnoreAlbumArtists(items.flatMap { item -> item.albumArtists.map { AlbumArtistRow(item.row.id, it.id) } })
    }

    fun songs(items: List<SongItem>, scanId: Long) {
        dao.upsertSongs(items.map { it.row.apply { seenScan = scanId } })
        val ids = items.map { it.row.id }
        val rowids = dao.rowidsOf(ids)
        if (soundGenres.isSound()) {
            // The songs' sound genres (`tags.audiogenre`), and their albums' derived again (spec 2026-11-22 §5.2)
            soundGenres.writeSongs(rowids, items.associate { it.row.id to it.facts.audioGenres })
            facts(items, rowids)
            return
        }
        stubGenres(items.flatMap { it.genres }.distinctBy { it.id }, scanId)
        val rowidOf = rowids.associate { it.id to it.songRowid }
        // With each song's rowid, which the search reads a genre's songs by (PERF-1)
        changed(dao.storedSongGenres(ids), items.flatMap { item ->
            val rowid = rowidOf[item.row.id] ?: return@flatMap emptyList()
            item.genres.map { SongGenreRow(item.row.id, it.id, rowid) }
        }, dao::deleteSongGenreRows, dao::insertIgnoreSongGenres)
        facts(items, rowids)
    }

    /**
     * Writes only the join rows that differ from [stored]: the gone ones deleted (first, so a row
     * whose key stays but whose other columns change is replaced), the new ones inserted. A resync
     * deleted and reinserted every song's rows: deleting one page's 4,400 genre rows touched their
     * genre-keyed indexes at random, 21.5 s cold on the emulator (0.33 s warm for the page's joins),
     * against 1.1 s cold to read them; the resync of an unchanged library took 75 min against the
     * first scan's 58 (2026-11-03). A first scan finds nothing stored and inserts all.
     */
    private fun <T> changed(stored: List<T>, wanted: List<T>, delete: (List<T>) -> Unit, insert: (List<T>) -> Unit) {
        val want = LinkedHashSet(wanted)
        val have = HashSet(stored)
        val gone = stored.filter { it !in want }
        val added = want.filter { it !in have }
        if (gone.isNotEmpty()) delete(gone)
        if (added.isNotEmpty()) insert(added)
    }

    /**
     * The smart playlist rule fields of songs already stored: facts, moods, album types, vocals and instruments, credited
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
        changed(dao.storedValuesOf(keys), rowids.flatMap { r ->
            val f = byId.getValue(r.id).facts
            f.moods.map { SongValueRow(SongValueRow.KIND_MOOD, lower(it), r.songRowid) } +
                f.releaseTypes.map { SongValueRow(SongValueRow.KIND_ALBUM_TYPE, lower(it), r.songRowid) } +
                f.vocals.map { SongValueRow(SongValueRow.KIND_VOCALS, lower(it), r.songRowid) } +
                f.instruments.map { SongValueRow(SongValueRow.KIND_INSTRUMENT, lower(it), r.songRowid) }
        }, dao::deleteValueRows, dao::insertIgnoreValues)
        dao.writeValueLabels(rowids.flatMap { r ->
            val f = byId.getValue(r.id).facts
            f.moods.map { ValueLabelRow(SongValueRow.KIND_MOOD, lower(it), it) } +
                f.instruments.map { ValueLabelRow(SongValueRow.KIND_INSTRUMENT, lower(it), it) }
        })
        changed(dao.storedSongArtistsOf(keys), rowids.flatMap { r ->
            val f = byId.getValue(r.id).facts
            f.artists.map { SongArtistRow(SongArtistRow.ROLE_ARTIST, it.id, lower(it.name), r.songRowid) } +
                f.albumArtists.map { SongArtistRow(SongArtistRow.ROLE_ALBUM_ARTIST, it.id, lower(it.name), r.songRowid) }
        }, dao::deleteSongArtistRows, dao::insertIgnoreSongArtists)
    }

    private fun lower(text: String) = text.lowercase(Locale.ROOT)

    /** Stub rows for genres not stored yet, and every named genre marked seen, so the sweep keeps them. */
    private fun stubGenres(genres: List<GenreRef>, scanId: Long) {
        dao.insertIgnoreGenres(genres.map { GenreRow(id = it.id, name = it.name, seenScan = scanId) })
        dao.touchGenres(genres.map { it.id }, scanId)
    }
}
