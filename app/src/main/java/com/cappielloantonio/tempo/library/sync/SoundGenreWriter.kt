package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.db.AlbumGenreRow
import com.cappielloantonio.tempo.library.db.GenreRow
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SongGenreRow
import com.cappielloantonio.tempo.library.db.SongRowid
import com.cappielloantonio.tempo.library.db.SyncDao
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.library.read.GenreTreeText
import com.cappielloantonio.tempo.navidrome.SongTagsItem
import java.util.Locale

/**
 * AudioMuse's sound genres in the genre tables (spec 2026-11-22 §5.1–5.2), once the library has
 * switched to them: each song's genres at every level with their rank, its album's genres derived
 * from its tracks ([AlbumGenres]), genres no song has any more removed, and the counts of every genre
 * touched. Callers run it inside their page's transaction. [recount] false leaves the removal and the
 * counts to the caller's end (Full Scan's finish recounts every genre): recounting the families on
 * every page read their whole (genre, song) index each time (v1 review LIB-4). [deferAlbums] (a
 * full re-read of the tags listing) writes only the songs' genres: an album's tracks lie on many
 * pages, so refreshing albums per page re-derived each album many times; [finishFullReRead] derives
 * every album once at the pass's end (device check 2026-11-22: a third of a 1.85M-row re-read).
 */
class SoundGenreWriter(private val dao: SyncDao, private val recount: Boolean = true, private val deferAlbums: Boolean = false) {
    /** Whether the genre tables hold sound genres (else file genres, which this leaves alone). */
    fun isSound(): Boolean = dao.state()?.genreSource == SyncStateRow.GENRE_SOURCE_SOUND

    /** A tags pass's page: moods, vocals, BPM and instruments, and the sound genres once switched. */
    fun songTags(items: List<SongTagsItem>) {
        dao.replaceSongTags(items)
        if (items.isEmpty() || !isSound()) return
        val byId = items.associateBy { it.id }
        writeSongs(dao.rowidsOf(byId.keys.toList()), byId.mapValues { it.value.audioGenres })
    }

    /** These stored songs' sound genres ([genresOf] by song id, best first) replace theirs; their albums follow. */
    fun writeSongs(rowids: List<SongRowid>, genresOf: Map<String, List<String>>) {
        if (rowids.isEmpty()) return
        val ids = rowids.map { it.id }
        val stored = dao.storedSongGenres(ids)
        val names = LinkedHashMap<String, String>()
        val wanted = rowids.flatMap { r ->
            (genresOf[r.id] ?: emptyList()).distinctBy(::key).mapIndexed { rank, name ->
                names.putIfAbsent(idOf(name), name)
                SongGenreRow(r.id, idOf(name), r.songRowid, rank)
            }
        }
        dao.insertIgnoreGenres(names.map { (id, name) -> GenreRow(id = id, name = name) })
        val want = wanted.toSet()
        val have = stored.toSet()
        stored.filter { it !in want }.takeIf { it.isNotEmpty() }?.let(dao::deleteSongGenreRows)
        wanted.filter { it !in have }.takeIf { it.isNotEmpty() }?.let(dao::insertIgnoreSongGenres)
        if (deferAlbums) return
        val touched = HashSet<String>()
        stored.mapTo(touched) { it.genreId }
        wanted.mapTo(touched) { it.genreId }
        refreshAlbums(dao.albumIdsOfSongs(ids), touched)
    }

    /**
     * These albums' genres derived again from their stored tracks; then the sound genres among
     * [touched] (and the albums' old and new ones) that nothing holds any more go, and the rest are recounted.
     */
    fun refreshAlbums(albumIds: Collection<String>, touched: MutableSet<String> = HashSet()) {
        if (albumIds.isNotEmpty()) {
            val tree = GenreTreeText.byKey(dao.genreNodes())
            val ids = albumIds.toList()
            touched += dao.albumGenreIds(ids)
            dao.deleteAlbumGenres(ids)
            val rows = ArrayList<AlbumGenreRow>()
            for (albumId in ids) {
                val tracks = dao.songGenresOfAlbum(albumId).groupBy({ it.songId }, { it.name }).values.toList()
                for (name in AlbumGenres.of(tracks, tree)) {
                    rows += AlbumGenreRow(albumId, idOf(name))
                    touched += idOf(name)
                }
            }
            dao.insertIgnoreAlbumGenres(rows)
        }
        if (touched.isEmpty() || !recount) return
        val list = touched.toList()
        dao.deleteEmptySoundGenres(list)
        dao.recountGenres(list)
    }

    companion object {
        private const val ALBUM_CHUNK = 500

        /**
         * The end of a full tags re-read ([deferAlbums]): every album's genres derived from its tracks,
         * a chunk per transaction ([beforeChunk] may stop the sync between them; a stopped end runs
         * again when the pass resumes), then the empty sound genres removed and every genre recounted.
         */
        @JvmStatic
        @JvmOverloads
        fun finishFullReRead(db: LibraryDatabase, dao: SyncDao, beforeChunk: () -> Unit = {}, progress: (done: Int, total: Int) -> Unit) {
            val writer = SoundGenreWriter(dao, recount = false)
            val ids = dao.allAlbumIds()
            var done = 0
            for (chunk in ids.chunked(ALBUM_CHUNK)) {
                beforeChunk()
                db.runInTransaction { writer.refreshAlbums(chunk) }
                done += chunk.size
                progress(done, ids.size)
            }
            db.runInTransaction {
                dao.deleteEmptySoundGenres(dao.soundGenreIds())
                dao.recountGenres()
            }
        }

        /** The prefix of a sound genre's id: never one of Navidrome's genre ids, so the switch can tell them apart. */
        const val ID_PREFIX = "am:"

        private fun key(name: String) = name.lowercase(Locale.ROOT)

        /** A sound genre's id: its lower-cased name, prefixed. */
        @JvmStatic
        fun idOf(name: String): String = ID_PREFIX + key(name)
    }
}
