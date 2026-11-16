package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SongRow
import java.util.Locale

/** An album artist as the artist browser lists it, with its letter group. */
data class IndexArtist(
    val id: String,
    val name: String,
    val sortName: String?,
    val albumCount: Int,
    val coverArt: String?,
    val letter: String,
) {
    // The name's words, case and accents folded, for the filter: worked out once, not on every keystroke
    internal val words: List<String> by lazy { ArtistIndex.words(name) }
}

/**
 * The artist browser's reads from the local copy (UI refresh §3): every album artist A–Z, a filter
 * over their names, albums by title, and an artist's songs. Call off the main thread.
 */
object ArtistIndex {
    private val WORD = Regex("[\\p{L}\\p{N}]+")

    /** The letter groups: Navidrome's index groups, its "[Unknown]" joining "#". */
    @JvmField
    val LETTERS: List<String> = listOf("#") + ('A'..'W').map { it.toString() } + listOf("X-Z")

    /**
     * The group of an artist, from Navidrome's orderArtistName (lower case, articles stripped,
     * accents folded): its first character upper-cased when A to W; X, Y and Z share "X-Z";
     * anything else (digits, punctuation, other scripts, Navidrome's "[" for unknown) "#".
     */
    @JvmStatic
    fun letter(sortName: String?, name: String?): String {
        val first = (sortName?.takeIf { it.isNotEmpty() } ?: FtsQuery.fold(name).orEmpty()).firstOrNull() ?: return "#"
        val upper = first.toString().uppercase(Locale.ROOT)
        return when {
            upper == "X" || upper == "Y" || upper == "Z" -> "X-Z"
            upper.length == 1 && upper[0] in 'A'..'W' -> upper
            else -> "#"
        }
    }

    private val GROUP = LETTERS.withIndex().associate { it.value to it.index }

    /**
     * Every album artist, group by group in [LETTERS] order, sort-name order within each: byte order
     * alone puts other scripts and “-quoted names after "z", a second "#" group the shortcut missed.
     */
    @JvmStatic
    fun load(db: LibraryDatabase, lib: Int?): List<IndexArtist> = grouped(db.browseDao().albumArtistsOf(lib))

    /**
     * The artists whose name has a word starting with each typed word, from the name index, in
     * browser order: what [filter] finds, without the whole list, which takes seconds to read on a
     * cold start. At most [limit] of them.
     */
    @JvmStatic
    @JvmOverloads
    fun searchArtists(db: LibraryDatabase, text: String, lib: Int?, limit: Int = 2000): List<IndexArtist> {
        val match = FtsQuery.matchText(text) ?: return emptyList()
        return grouped(db.browseDao().searchArtists(match, lib, limit))
    }

    // One pass into the groups, sort-name order kept within each: a sort by group looked each
    // artist's group up on every comparison, which took most of two seconds for 35k artists
    private fun grouped(rows: List<ArtistRow>): List<IndexArtist> {
        val groups = Array(LETTERS.size) { ArrayList<IndexArtist>() }
        for (row in rows) {
            val letter = letter(row.sortName, row.name)
            groups[GROUP.getValue(letter)] += IndexArtist(row.id, row.name.orEmpty(), row.sortName, row.albumCount, row.coverArt, letter)
        }
        return groups.flatMapTo(ArrayList(rows.size)) { it }
    }

    /**
     * [text]'s words, accents off and lower case, split on anything but letters and digits. Plain
     * ASCII names (most of them) skip the Unicode folding, which made a first filter of 35k names
     * take about a second.
     */
    internal fun words(text: String?): List<String> {
        if (text == null) return emptyList()
        // Greek's final "ς" as "σ", as the word index's tokenizer reads it: "ΚΟΣ" (lower-cased to "κος")
        // and "κοσ" both start "Κοσμάς", and the filter finds what the index search does
        if (!text.all { it.code < 0x80 }) return WORD.findAll(FtsQuery.fold(text).orEmpty().replace('ς', 'σ')).map { it.value }.toList()

        val words = ArrayList<String>(4)
        var start = -1
        for (i in 0..text.length) {
            if (i < text.length && text[i].isLetterOrDigit()) {
                if (start < 0) start = i
            } else if (start >= 0) {
                words += text.substring(start, i).lowercase(Locale.ROOT)
                start = -1
            }
        }
        return words
    }

    /**
     * The artists whose name has, for every typed word, a word starting with it ("dorh" finds Kenny
     * Dorham, "orham" doesn't), case and accents aside; everyone for blank text.
     */
    @JvmStatic
    fun filter(all: List<IndexArtist>, text: String): List<IndexArtist> {
        val typed = words(text)
        if (typed.isEmpty()) return all
        return all.filter { artist ->
            typed.all { word -> artist.words.any { it.startsWith(word) } }
        }
    }

    /** Albums whose title matches [text], from its third letter or digit (shorter searches are slow on a large library). */
    @JvmStatic
    @JvmOverloads
    fun albumMatches(db: LibraryDatabase, text: String, lib: Int?, limit: Int = 50): List<AlbumRow> {
        if (words(text).sumOf { it.length } < 3) return emptyList()
        val match = FtsQuery.matchText(text) ?: return emptyList()
        return db.browseDao().searchAlbums(match, lib, limit)
    }

    /** The first row of [letter]'s group; without one, the next group's first row; past the end, the last row. */
    @JvmStatic
    fun positionOf(list: List<IndexArtist>, letter: String): Int {
        if (list.isEmpty()) return 0
        val wanted = LETTERS.indexOf(letter).coerceAtLeast(0)
        val found = list.indexOfFirst { LETTERS.indexOf(it.letter) >= wanted }
        return if (found >= 0) found else list.size - 1
    }

    /**
     * The song playing an artist starts with, read without reading all of them: the oldest album's
     * first song, or with [random] a random song of a random album. Null for an artist without songs.
     */
    @JvmStatic
    fun firstSong(db: LibraryDatabase, artistId: String, lib: Int?, random: java.util.Random?): SongRow? {
        val albums = db.browseDao().folderAlbumsOfArtist(artistId, lib)
        for (album in if (random != null) albums.shuffled(random) else albums) {
            val songs = db.browseDao().songsOfAlbum(album.id)
            if (songs.isNotEmpty()) return if (random != null) songs[random.nextInt(songs.size)] else songs[0]
        }
        return null
    }

    /** An artist's songs, album by album (oldest first, as its folder lists them), each in track order. */
    @JvmStatic
    fun artistSongs(db: LibraryDatabase, artistId: String, lib: Int?): List<SongRow> {
        val albums = db.browseDao().folderAlbumsOfArtist(artistId, lib)
        val byAlbum = db.browseDao().songsOfAlbums(albums.map { it.id }).groupBy { it.albumId }
        return albums.flatMap { byAlbum[it.id].orEmpty() }
    }
}
