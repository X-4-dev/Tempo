package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.db.BrowseDao
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.ArtistInfo2
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.util.ArtistMix
import kotlin.math.abs
import kotlin.random.Random

/**
 * Instant mixes and artist info from the synced artist data (spec 6.3), never the server: an
 * artist's top songs and similar artists, and the genres, moods, years and BPM the songs carry.
 * Ids the phone hasn't synced (an artist that isn't an album artist, a song from another library)
 * are skipped. Synchronous: call it off the main thread.
 */
object LocalArtistData {
    /** A mix's makings before [ArtistMix.build]: the seed artist's tracks, then one list per related artist. */
    class Ingredients(val seed: List<Child>, val related: List<List<Child>>)

    /** The artist's mix: its top songs (or its own tracks) and its similar artists' (spec 6.3). */
    @JvmStatic
    @JvmOverloads
    fun artistMix(db: LibraryDatabase, artistId: String, random: Random = Random.Default): List<Child> {
        val ingredients = artistIngredients(db, artistId, random)
        return ArtistMix.build(ingredients.seed, ingredients.related, random)
    }

    /**
     * What [artistMix] is built from, for a caller that filters the songs first (the minimum
     * rating): local genre and mood matches stand in for the related artists when there are none.
     */
    @JvmStatic
    @JvmOverloads
    fun artistIngredients(db: LibraryDatabase, artistId: String, random: Random = Random.Default): Ingredients {
        val dao = db.browseDao()
        val (seed, related) = artistTracks(dao, artistId, random)
        val mixed = related.ifEmpty { chunked(localMatches(dao, artistTraits(dao, seed), artistId, seed.map { it.id }.toSet(), random)) }
        return ingredients(dao, seed, mixed)
    }

    /**
     * A mix from one song: its artist's ingredients (the album artist's when the track artist isn't
     * synced), each list leaning towards the song. The song first when [includeSeed], else left out.
     */
    @JvmStatic
    @JvmOverloads
    fun songMix(db: LibraryDatabase, songId: String, count: Int, includeSeed: Boolean, random: Random = Random.Default): List<Child> {
        val ingredients = songIngredients(db, songId, includeSeed, random) ?: return emptyList()
        return ArtistMix.build(ingredients.seed, ingredients.related, random).take(count)
    }

    /** A mix from an album: its album artist's ingredients, leaning towards the album's genres and years. */
    @JvmStatic
    @JvmOverloads
    fun albumMix(db: LibraryDatabase, albumId: String, count: Int, random: Random = Random.Default): List<Child> {
        val ingredients = albumIngredients(db, albumId, random) ?: return emptyList()
        return ArtistMix.build(ingredients.seed, ingredients.related, random).take(count)
    }

    /** The bio and the synced similar artists, in similarity order; null when the artist has no data yet. */
    @JvmStatic
    fun artistInfo(db: LibraryDatabase, artistId: String): ArtistInfo2? {
        val dao = db.browseDao()
        val row = dao.artistData(artistId) ?: return null
        val ids = dao.similarIds(artistId)
        val byId = dao.artistsByIds(ids).associateBy { it.id }
        return ArtistInfo2().apply {
            biography = row.biography
            similarArtists = ids.mapNotNull { byId[it] }.map(LocalMapping::similarArtist)
        }
    }

    /** The artist's synced top songs, in the server's order. */
    @JvmStatic
    fun topSongs(db: LibraryDatabase, artistId: String, count: Int): List<Child> =
        topRows(db.browseDao(), artistId).take(count).map(LocalMapping::song)

    internal fun songIngredients(db: LibraryDatabase, songId: String, includeSeed: Boolean, random: Random = Random.Default): Ingredients? {
        val dao = db.browseDao()
        val song = dao.songsByIds(listOf(songId)).firstOrNull() ?: return null
        val artistId = song.artistId?.takeIf { dao.artist(it) != null } ?: song.albumArtistId ?: song.artistId
        val (seed, related) = if (artistId != null) artistTracks(dao, artistId, random) else Pair(emptyList(), emptyList())
        val target = traits(dao, listOf(song)).getValue(song.id)
        val lists = related.ifEmpty { listOf(localMatches(dao, target, artistId, setOf(song.id), random)) }
        return leaning(dao, target, listOfNotNull(song.takeIf { includeSeed }), seed.filter { it.id != song.id },
            lists.map { list -> list.filter { it.id != song.id } }, chunk = related.isEmpty())
    }

    internal fun albumIngredients(db: LibraryDatabase, albumId: String, random: Random = Random.Default): Ingredients? {
        val dao = db.browseDao()
        val album = dao.album(albumId) ?: return null
        val artistId = album.albumArtistId
        val (seed, related) = if (artistId != null) artistTracks(dao, artistId, random) else Pair(emptyList(), emptyList())
        val from = if (album.minYear > 0) album.minYear else album.maxYear
        val target = Traits(dao.genreIdsOfAlbum(albumId).toSet(), emptySet(), if (album.maxYear > 0) from..album.maxYear else null, null)
        val lists = related.ifEmpty { listOf(localMatches(dao, target, artistId, seed.map { it.id }.toSet(), random)) }
        return leaning(dao, target, emptyList(), seed, lists, chunk = related.isEmpty())
    }

    // ---- Ingredients ---------------------------------------------------------------------------

    /**
     * The artist's tracks, then those of the first [ArtistMix.RELATED_ARTISTS] synced similar artists
     * that have any. Each is its top songs, made up to the list's size with its own tracks at random.
     */
    private fun artistTracks(dao: BrowseDao, artistId: String, random: Random): Pair<List<SongRow>, List<List<SongRow>>> {
        val seed = tracksOf(dao, artistId, ArtistMix.SEED_TRACKS_FETCHED)
        val similar = dao.similarIds(artistId).filter { it != artistId }
        val synced = dao.storedArtistIds(similar).toSet()
        val related = similar.asSequence()
            .filter { it in synced }
            .map { tracksOf(dao, it, ArtistMix.RELATED_TRACKS_FETCHED) }
            .filter { it.isNotEmpty() }
            .take(ArtistMix.RELATED_ARTISTS)
            .toList()
        return seed to related
    }

    private fun tracksOf(dao: BrowseDao, artistId: String, count: Int): List<SongRow> {
        val top = topRows(dao, artistId).take(count)
        if (top.size >= count) return top
        val ids = top.map { it.id }.toSet()
        // As ArtistMix.sample: the local copy keeps no play counts to rank them by
        // [count] picked at random leave at least the [count] - top.size that aren't top songs
        return top + dao.songsOfArtist(artistId, count).filter { it.id !in ids }.take(count - top.size)
    }

    /** The synced top songs, in the server's order. */
    private fun topRows(dao: BrowseDao, artistId: String): List<SongRow> {
        val ids = dao.topSongIds(artistId)
        val byId = dao.songsByIds(ids).associateBy { it.id }
        return ids.distinct().mapNotNull { byId[it] }
    }

    /**
     * Synced songs sharing a genre or mood with [target], by other artists than [artistId]: a
     * random sample of at most [ArtistMix.RELATED_SLOTS], for a mix without related artists.
     */
    private fun localMatches(dao: BrowseDao, target: Traits, artistId: String?, exclude: Set<String>, random: Random): List<SongRow> {
        val wanted = ArtistMix.RELATED_SLOTS
        val run = (wanted * 2 + SLICES - 1) / SLICES
        val maxRowid = dao.maxSongRowid() ?: 0L
        val ids = LinkedHashSet<String>()
        target.genres.forEach { genre ->
            repeat(SLICES) {
                ids += slice(run, { from, n -> dao.genreSongIdsFrom(genre, from, n) }, { from, n -> dao.genreSongIdsBefore(genre, from, n) }, randomId(dao, maxRowid, random))
            }
        }
        target.moods.forEach { mood ->
            repeat(SLICES) {
                ids += slice(run, { from, n -> dao.moodSongIdsFrom(mood, from, n) }, { from, n -> dao.moodSongIdsBefore(mood, from, n) }, random.nextLong(maxRowid + 1))
            }
        }
        val candidates = ids.filter { it !in exclude }.shuffled(random).take(wanted * 2)
        return dao.songsByIds(candidates).filter { it.artistId != artistId }.shuffled(random).take(wanted)
    }

    /**
     * [n] ids of a set from [from] on, wrapping round to its start when they run out: one short
     * index read, where a uniform sample would read the whole set (a genre of hundreds of thousands).
     */
    private fun <K> slice(n: Int, fromOn: (K, Int) -> List<String>, before: (K, Int) -> List<String>, from: K): List<String> {
        val ids = fromOn(from, n)
        return if (ids.size >= n) ids else ids + before(from, n - ids.size)
    }

    /**
     * A random song's id, as a point to start a run of a genre's ids: it follows the ids the library
     * has, whatever their form (an alphabet the ids don't use would pile the starts onto a few runs).
     */
    private fun randomId(dao: BrowseDao, maxRowid: Long, random: Random): String =
        dao.songIdFromRowid(random.nextLong(maxRowid + 1)) ?: ""

    /** Runs read per genre or mood: several, so one album's run of ids doesn't fill the sample. */
    private const val SLICES = 4

    /** Local matches spread over lists, so [ArtistMix.build] can fill its related share from them. */
    private fun chunked(songs: List<SongRow>): List<List<SongRow>> =
        songs.chunked(ArtistMix.RELATED_SLOTS / ArtistMix.RELATED_ARTISTS)

    // ---- Leaning towards the seed ---------------------------------------------------------------

    /** What a song is scored on, or what it's scored against (a song, or an album's genres and years). */
    private class Traits(val genres: Set<String>, val moods: Set<String>, val years: IntRange?, val bpm: Int?)

    private fun traits(dao: BrowseDao, songs: List<SongRow>): Map<String, Traits> {
        val ids = songs.map { it.id }
        val genres = dao.genresOfSongs(ids).groupBy({ it.id }, { it.value })
        val moods = dao.moodsOfSongs(ids).groupBy({ it.id }, { it.value })
        val bpms = dao.bpmsOfSongs(ids).associate { it.id to it.number }
        return songs.associate { s ->
            s.id to Traits(genres[s.id].orEmpty().toSet(), moods[s.id].orEmpty().toSet(), if (s.year > 0) s.year..s.year else null, bpms[s.id])
        }
    }

    /** An artist mix's local matches look for its tracks' commonest genres and moods. */
    private fun artistTraits(dao: BrowseDao, songs: List<SongRow>): Traits {
        val ids = songs.map { it.id }
        fun commonest(values: List<String>) = values.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(COMMONEST).map { it.key }.toSet()
        return Traits(commonest(dao.genresOfSongs(ids).map { it.value }), commonest(dao.moodsOfSongs(ids).map { it.value }), null, null)
    }

    /**
     * +2 per shared genre, +2 per shared mood, +1 for a year within 5 of the target's, +1 for a BPM
     * within 10% of the target's.
     */
    private fun score(song: Traits, target: Traits): Int {
        var score = 2 * song.genres.count { it in target.genres } + 2 * song.moods.count { it in target.moods }
        val year = song.years?.first
        val years = target.years
        if (year != null && years != null) {
            val distance = if (year < years.first) years.first - year else if (year > years.last) year - years.last else 0
            if (distance <= 5) score++
        }
        if (song.bpm != null && target.bpm != null && abs(song.bpm - target.bpm) <= target.bpm * 0.1) score++
        return score
    }

    /**
     * The lists ordered by score against [target], highest first (ties keep their order), so the
     * tracks that fit best are the ones [ArtistMix.build] takes; [first] stays ahead of the seed list.
     */
    private fun leaning(
        dao: BrowseDao, target: Traits, first: List<SongRow>, seed: List<SongRow>, related: List<List<SongRow>>, chunk: Boolean,
    ): Ingredients {
        val traits = traits(dao, (seed + related.flatten()).distinctBy { it.id })
        fun ordered(songs: List<SongRow>) = songs.sortedByDescending { score(traits.getValue(it.id), target) }
        val lists = if (chunk) chunked(ordered(related.flatten())) else related.map(::ordered)
        return ingredients(dao, first + ordered(seed), lists)
    }

    /** The rows as songs, with the user's ratings from the local copy (the minimum-rating filter reads them). */
    private fun ingredients(dao: BrowseDao, seed: List<SongRow>, related: List<List<SongRow>>): Ingredients {
        val ratings = dao.ratingsOfSongs((seed + related.flatten()).map { it.id }.distinct()).associate { it.id to it.number }
        fun songs(rows: List<SongRow>) = rows.map { row -> LocalMapping.song(row).apply { ratings[row.id]?.let { userRating = it } } }
        return Ingredients(songs(seed), related.filter { it.isNotEmpty() }.map(::songs))
    }

    private const val COMMONEST = 3
}
