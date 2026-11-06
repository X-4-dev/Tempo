package com.cappielloantonio.tempo.library.read

import android.database.Cursor
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.BrowseDao
import com.cappielloantonio.tempo.library.db.SongRow
import java.util.Random

/**
 * Uniform random albums and songs from the local copy (spec §9.5), without `ORDER BY RANDOM()`
 * over whole tables and with memory proportional to the sample, not to the set:
 * - all albums or songs: random rowids, fetched by `rowid IN (…)` (a few rounds, for the gaps
 *   deletions leave), any shortfall filled by the pass below;
 * - a genre's songs, a decade's albums: one pass over the set's ids keeping a uniform sample
 *   (reservoir sampling), then the rows fetched by id.
 * Call it off the main thread.
 */
class RandomSample(private val dao: BrowseDao, private val random: Random = Random()) {
    fun albums(n: Int, lib: Int?, fromYear: Int? = null, toYear: Int? = null, exclude: Set<String> = emptySet()): List<AlbumRow> {
        if (n <= 0) return emptyList()
        if (fromYear != null || toYear != null) {
            val ids = reservoir(dao.albumIdsOfYears(fromYear ?: Int.MIN_VALUE, toYear ?: Int.MAX_VALUE, lib), n, exclude)
            return dao.albumsByIds(ids).shuffled(random)
        }
        val picked = byRowid(n, dao.maxAlbumRowid(), { dao.albumsByRowids(it, lib) }, { it.id }, exclude)
        if (picked.size < n) {
            val more = reservoir(dao.albumIdsOfYears(Int.MIN_VALUE, Int.MAX_VALUE, lib), n - picked.size, exclude + picked.keys)
            dao.albumsByIds(more).forEach { picked[it.id] = it }
        }
        return picked.values.toList().shuffled(random)
    }

    fun songs(n: Int, lib: Int?): List<SongRow> {
        if (n <= 0) return emptyList()
        val picked = byRowid(n, dao.maxSongRowid(), { dao.songsByRowids(it, lib) }, { it.id }, emptySet())
        if (picked.size < n) {
            val more = reservoir(dao.songIds(lib), n - picked.size, picked.keys)
            dao.songsByIds(more).forEach { picked[it.id] = it }
        }
        return picked.values.toList().shuffled(random)
    }

    /** [n] songs of the genre named [genreName] (in any case), none of [exclude]; none for an unknown name. */
    fun songsOfGenre(genreName: String, n: Int, lib: Int?, exclude: Set<String> = emptySet()): List<SongRow> {
        if (n <= 0) return emptyList()
        val genreId = dao.genreIdByName(genreName) ?: return emptyList()
        val cursor = if (lib == null) dao.songIdsOfGenre(genreId) else dao.songIdsOfGenreInLibrary(genreId, lib)
        return dao.songsByIds(reservoir(cursor, n, exclude)).shuffled(random)
    }

    /** One song from each album that has any, picked at random, in the albums' order. */
    fun oneSongEach(albums: List<AlbumRow>): List<SongRow> {
        val byAlbum = dao.songsOfAlbums(albums.map { it.id }).groupBy { it.albumId }
        return albums.mapNotNull { album -> byAlbum[album.id]?.let { it[random.nextInt(it.size)] } }
    }

    /** Up to five rounds of random rowids in `[1, maxRowid]`, keeping new rows not in [exclude]. */
    private fun <T> byRowid(n: Int, maxRowid: Long?, fetch: (List<Long>) -> List<T>, id: (T) -> String, exclude: Set<String>): LinkedHashMap<String, T> {
        val picked = LinkedHashMap<String, T>()
        if (maxRowid == null || maxRowid <= 0) return picked
        repeat(5) {
            if (picked.size >= n) return@repeat
            val tries = (1..maxOf(n * 2, 50)).map { 1 + (random.nextDouble() * maxRowid).toLong().coerceAtMost(maxRowid - 1) }.distinct()
            for (row in fetch(tries)) {
                if (picked.size >= n) break
                val key = id(row)
                if (key !in exclude && key !in picked) picked[key] = row
            }
        }
        return picked
    }

    /** A uniform sample of [n] ids from the cursor's first column (Algorithm R), skipping [exclude]. */
    private fun reservoir(cursor: Cursor, n: Int, exclude: Set<String>): List<String> {
        val kept = ArrayList<String>(n)
        var seen = 0L
        cursor.use {
            while (it.moveToNext()) {
                val id = it.getString(0) ?: continue
                if (id in exclude) continue
                seen++
                if (kept.size < n) {
                    kept += id
                } else {
                    val slot = (random.nextDouble() * seen).toLong()
                    if (slot < n) kept[slot.toInt()] = id
                }
            }
        }
        return kept
    }
}
