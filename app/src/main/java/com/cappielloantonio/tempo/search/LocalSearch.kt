package com.cappielloantonio.tempo.search

import androidx.sqlite.db.SimpleSQLiteQuery
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.read.FtsQuery
import com.cappielloantonio.tempo.library.read.LocalMapping
import com.cappielloantonio.tempo.library.read.LocalStarred
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.util.FavoriteRegistry

/** Some of a kind's results, and how many there are in all (in the overview: one more than shown when there are more). */
class Section<T>(val items: List<T>, val total: Int) {
    companion object {
        @JvmStatic
        fun <T> none(): Section<T> = Section(emptyList(), 0)
    }
}

/**
 * The "All" results (board 3): the best match on top when one stands out, then a few of each kind.
 * A kind the scope or the filters rule out is empty.
 */
class Overview(
    @JvmField val top: Any?,
    @JvmField val songs: Section<Child>,
    @JvmField val albums: Section<AlbumID3>,
    @JvmField val artists: Section<ArtistID3>,
    @JvmField val playlists: Section<Playlist>,
    @JvmField val genres: Section<Genre>,
) {
    fun isEmpty(): Boolean = songs.total + albums.total + artists.total + playlists.total + genres.total == 0
}

/** Name matching for the lists searched in memory (playlists, genres) and for picking the top result. */
object TextMatch {
    private val word = Regex("[\\p{L}\\p{N}]+")
    private val apostrophes = Regex("['’]")

    // Apostrophes dropped, as the server's search does: "dont" is "Don't"
    private fun words(text: String?): List<String> = word.findAll(apostrophes.replace(FtsQuery.fold(text) ?: "", "")).map { it.value }.toList()

    /** Whether each word of [text] starts a word of [name], accents and case aside: the full-text tables' rule. */
    @JvmStatic
    fun matches(name: String?, text: String): Boolean {
        val wanted = words(text)
        if (wanted.isEmpty()) return false
        val have = words(name)
        return wanted.all { w -> have.any { it.startsWith(w) } }
    }

    /** 0 when [name] is [text], 1 when it starts with it, 2 otherwise (accents, case and punctuation aside). */
    @JvmStatic
    fun rank(name: String?, text: String): Int {
        val n = words(name).joinToString(" ")
        val t = words(text).joinToString(" ")
        return when {
            t.isEmpty() -> 2
            n == t -> 0
            n.startsWith(t) -> 1
            else -> 2
        }
    }
}

/**
 * Runs the unified search on the local copy (blocking: call it on the library's search lane).
 * [downloaded] holds the downloaded songs' ids when [SearchSql.needsDownloads]; [playlists] is the
 * server's list, searched by name.
 */
object LocalSearch {
    const val OVERVIEW_SONGS = 5
    const val OVERVIEW_ALBUMS = 6
    const val OVERVIEW_ARTISTS = 5
    const val OVERVIEW_PLAYLISTS = 4
    const val OVERVIEW_GENRES = 6

    /** Whether "All" and the chips show [type] for [spec]: the scope offers it and the filters can judge it. */
    @JvmStatic
    fun shows(spec: SearchSpec, type: SearchType): Boolean = type in spec.types() && spec.filters.appliesTo(type)

    /** [limit] rows from [offset] across [parts], each read only when the ones before run out. */
    private fun <T> page(db: LibraryDatabase, parts: List<SearchSql.Part>, limit: Int, offset: Int, read: (SimpleSQLiteQuery) -> List<T>): List<T> {
        val rows = ArrayList<T>()
        var skip = offset
        for (part in parts) {
            if (rows.size >= limit) break
            val found = read(part.select(limit - rows.size, skip))
            rows += found
            // Nothing found from [skip]: this run is shorter than that, and its rows count towards it.
            // Counted again on each such page, not kept: past the first run that is 0.006 s ("love"),
            // and the dear count (the title run's, 3.2 s) only comes 51 k rows in (emulator pass 2026-10-29)
            skip = if (found.isEmpty() && skip > 0) maxOf(0, skip - db.browseDao().countRaw(part.count())) else 0
        }
        return rows
    }

    @JvmStatic
    fun songs(db: LibraryDatabase, spec: SearchSpec, lib: Int?, downloaded: Collection<String>?, limit: Int, offset: Int): List<Child> {
        val walks = walks(db, spec, lib)
        val rows = page(db, SearchSql.songParts(spec, lib, downloaded, walks.bigGenre, walks.words), limit, offset) { db.browseDao().searchSongsRaw(it) }
        // With the user's ratings: a list played from Search goes through the minimum rating
        val ratings = if (rows.isEmpty()) emptyMap() else db.browseDao().ratingsOfSongs(rows.map { it.id }).associate { it.id to it.number }
        return LocalStarred.apply(rows.map { row -> LocalMapping.song(row).apply { ratings[row.id]?.let { userRating = it } } }, FavoriteRegistry.Kind.SONG)
    }

    /** Whether a list of songs walks an order index, for a genre's size or for its words. */
    internal data class Walks(val bigGenre: Boolean, val words: Boolean)

    private data class WalksKey(val db: LibraryDatabase, val spec: SearchSpec, val lib: Int?)

    // The last search's decision. Decided once per search, not per page: each page re-ran the counts,
    // and a sync or the genre rowids' fill ending mid-scroll could switch the order between pages, so
    // offsets skipped or repeated songs (code review 2026-11-03)
    @Volatile
    private var lastWalks: Pair<WalksKey, Walks>? = null

    internal fun walks(db: LibraryDatabase, spec: SearchSpec, lib: Int?): Walks {
        val key = WalksKey(db, spec, lib)
        lastWalks?.let { (k, walks) -> if (k == key) return walks }
        // A genre's size, from its rows (0.08 s for Pop's 220 k), says whether its list walks the name
        // index; counted only when the other filters would let it walk
        val bigGenre = SearchSql.mayWalkGenre(spec) && db.browseDao().countRaw(SearchSql.genreSongCount(spec.filters.genres)) >= SearchSql.BIG_GENRE
        val walks = Walks(bigGenre, walkWords(db, spec))
        lastWalks = key to walks
        return walks
    }

    /**
     * Whether a list of [spec]'s songs walks an order index (SearchSql.songs): when the words and
     * filters keep enough songs that a page comes from a short walk. Counted from the word index and
     * the filters' sets, no song row (0.06 s for "love" in a genre); a year range counts as its share
     * of the songs (its index range: 1.9 s cold for a decade, then warm for the walk that reads it).
     * Below [SearchSql.WALK_WORDS] sorting the few matches reads fewer rows than the walk would.
     */
    private fun walkWords(db: LibraryDatabase, spec: SearchSpec): Boolean {
        if (!SearchSql.mayWalkWords(spec)) return false
        val dao = db.browseDao()
        val kept = dao.countRaw(SearchSql.wordWalkCount(spec))
        if (kept < SearchSql.WALK_WORDS) return false
        if (!spec.filters.hasYears()) return true
        val (inRange, songs) = SearchSql.yearShare(spec)
        val all = dao.countRaw(songs)
        return all > 0 && kept.toLong() * dao.countRaw(inRange) / all >= SearchSql.WALK_WORDS
    }

    @JvmStatic
    fun songCount(db: LibraryDatabase, spec: SearchSpec, lib: Int?, downloaded: Collection<String>?): Int =
        db.browseDao().countRaw(SearchSql.songCount(spec, lib, downloaded))

    @JvmStatic
    fun albums(db: LibraryDatabase, spec: SearchSpec, lib: Int?, downloaded: Collection<String>?, limit: Int, offset: Int): List<AlbumID3> {
        val rows = page(db, SearchSql.albumParts(spec, lib, downloaded), limit, offset) { db.browseDao().searchAlbumsRaw(it) }
        return LocalStarred.apply(rows.map(LocalMapping::album), FavoriteRegistry.Kind.ALBUM)
    }

    @JvmStatic
    fun albumCount(db: LibraryDatabase, spec: SearchSpec, lib: Int?, downloaded: Collection<String>?): Int =
        db.browseDao().countRaw(SearchSql.albumCount(spec, lib, downloaded))

    @JvmStatic
    fun artists(db: LibraryDatabase, spec: SearchSpec, lib: Int?, downloaded: Collection<String>?, limit: Int, offset: Int): List<ArtistID3> {
        val rows = page(db, SearchSql.artistParts(spec, lib, downloaded), limit, offset) { db.browseDao().searchArtistsRaw(it) }
        return LocalStarred.apply(rows.map(LocalMapping::artist), FavoriteRegistry.Kind.ARTIST)
    }

    @JvmStatic
    fun artistCount(db: LibraryDatabase, spec: SearchSpec, lib: Int?, downloaded: Collection<String>?): Int =
        db.browseDao().countRaw(SearchSql.artistCount(spec, lib, downloaded))

    /** The playlists whose names match the words, in their order; all of them without words. */
    @JvmStatic
    fun playlists(all: List<Playlist>?, spec: SearchSpec): List<Playlist> {
        val list = all.orEmpty()
        if (spec.text.isBlank()) return list
        return list.filter { TextMatch.matches(it.name, spec.text) }
    }

    /** The genres whose names match the words (all of them without words), by name. */
    @JvmStatic
    fun genres(db: LibraryDatabase, spec: SearchSpec, lib: Int?): List<Genre> {
        val rows = db.browseDao().genres(lib)
        val kept = if (spec.text.isBlank()) rows else rows.filter { TextMatch.matches(it.name, spec.text) }
        return kept.map(LocalMapping::genre)
    }

    @JvmStatic
    fun overview(db: LibraryDatabase, spec: SearchSpec, lib: Int?, downloaded: Collection<String>?, playlists: List<Playlist>?): Overview {
        // One row more than shown says whether there are more, without counting them all
        fun <T> section(type: SearchType, shown: Int, read: (Int) -> List<T>): Section<T> {
            if (!shows(spec, type)) return Section.none()
            val rows = read(shown + 1)
            return Section(rows.take(shown), rows.size)
        }
        val songs = section(SearchType.SONGS, OVERVIEW_SONGS) { songs(db, spec, lib, downloaded, it, 0) }
        val albums = section(SearchType.ALBUMS, OVERVIEW_ALBUMS) { albums(db, spec, lib, downloaded, it, 0) }
        val artists = section(SearchType.ARTISTS, OVERVIEW_ARTISTS) { artists(db, spec, lib, downloaded, it, 0) }
        val foundPlaylists = if (shows(spec, SearchType.PLAYLISTS) && spec.text.isNotBlank()) playlists(playlists, spec) else emptyList()
        val foundGenres = if (shows(spec, SearchType.GENRES) && spec.text.isNotBlank()) genres(db, spec, lib) else emptyList()
        return Overview(
            top(spec.text, artists.items.firstOrNull(), albums.items.firstOrNull(), foundPlaylists.firstOrNull(), songs.items.firstOrNull()),
            songs, albums, artists,
            Section(foundPlaylists.take(OVERVIEW_PLAYLISTS), foundPlaylists.size),
            Section(foundGenres.take(OVERVIEW_GENRES), foundGenres.size),
        )
    }

    /**
     * The result shown on top: the first artist, album, playlist or song whose name is the words or
     * starts with them, the closer match first and, between equals, in that order. A song's name is
     * its title, or its title with its artist either way round ("nightmare halsey"). None when nothing
     * stands out (a match inside a name only): the sections then speak for themselves.
     */
    @JvmStatic
    fun top(text: String, artist: ArtistID3?, album: AlbumID3?, playlist: Playlist?, song: Child?): Any? {
        if (text.isBlank()) return null
        fun songRank(song: Child): Int {
            val title = TextMatch.rank(song.title, text)
            val by = song.artist ?: return title
            // Artist first only in full: "halsey" alone starts "halsey nightmare" but names the artist
            val byFirst = if (TextMatch.rank("$by ${song.title}", text) == 0) 0 else 2
            return minOf(title, TextMatch.rank("${song.title} $by", text), byFirst)
        }
        // minByOrNull keeps the first of equals: the order of this list breaks ties
        val ranked = listOfNotNull(
            artist?.let { it to TextMatch.rank(it.name, text) },
            album?.let { it to TextMatch.rank(it.name, text) },
            playlist?.let { it to TextMatch.rank(it.name, text) },
            song?.let { it to songRank(it) },
        )
        val best = ranked.minByOrNull { it.second } ?: return null
        return if (best.second <= 1) best.first else null
    }
}
