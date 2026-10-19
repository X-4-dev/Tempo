package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.Child
import kotlin.random.Random

/**
 * The artist instant mix: a few of the artist's own top tracks and mostly the top tracks of
 * related artists, shuffled so one artist doesn't play twice in a row where that can be avoided.
 */
object ArtistMix {
    const val SIZE = 50
    const val SEED_TRACKS = 10
    const val SEED_TRACKS_MAX = 20
    const val RELATED_ARTISTS = 8
    const val RELATED_SLOTS = 40
    const val RELATED_TRACKS_MAX = 10

    /** Asked of the artist's own top songs: enough for a mix without related artists. */
    const val SEED_TRACKS_FETCHED = SIZE

    /** Asked of each related artist's top songs: more than their usual share, for filling gaps. */
    const val RELATED_TRACKS_FETCHED = RELATED_TRACKS_MAX

    /**
     * The mix, its first song first: the seed's first track when it has any. [related] is in
     * similarity order, one list per artist; the first [RELATED_ARTISTS] with tracks are used.
     */
    @JvmStatic
    @JvmOverloads
    fun build(seed: List<Child>, related: List<List<Child>>, random: Random = Random.Default): List<Child> {
        val seen = HashSet<String>()
        val seedTracks = seed.filter { seen.add(it.id) }
        val relatedTracks = related.map { tracks -> tracks.filter { seen.add(it.id) } }
            .filter { it.isNotEmpty() }
            .take(RELATED_ARTISTS)

        if (relatedTracks.isEmpty()) return order(seedTracks.take(SIZE), random)

        // One more track for each artist in turn: five each with eight artists, up to ten each
        // with fewer, until the related share is full or their tracks run out.
        val quotas = IntArray(relatedTracks.size)
        var used = 0
        var grew = true
        while (used < RELATED_SLOTS && grew) {
            grew = false
            for (i in relatedTracks.indices) {
                if (used >= RELATED_SLOTS) break
                if (quotas[i] < RELATED_TRACKS_MAX && quotas[i] < relatedTracks[i].size) {
                    quotas[i]++
                    used++
                    grew = true
                }
            }
        }
        val relatedPicked = relatedTracks.flatMapIndexed { i, tracks -> tracks.take(quotas[i]) }

        // A short related share is made up with more of the artist's own tracks
        val seedCount = maxOf(SEED_TRACKS, minOf(SEED_TRACKS_MAX, SIZE - relatedPicked.size))
        return order(seedTracks.take(seedCount) + relatedPicked, random)
    }

    /**
     * Keeps [songs]'s first song first and shuffles the rest. Each next song is by a different
     * artist than the one before when possible, preferring the artist with the most songs left,
     * so one artist's songs don't bunch up at the end.
     */
    private fun order(songs: List<Child>, random: Random): List<Child> {
        if (songs.isEmpty()) return emptyList()

        val result = mutableListOf(songs[0])
        val rest = songs.drop(1).shuffled(random).toMutableList()
        val left = rest.groupingBy { it.artistId }.eachCount().toMutableMap()

        while (rest.isNotEmpty()) {
            val last = result.last().artistId
            var pick = -1
            for (i in rest.indices) {
                val artist = rest[i].artistId
                if (artist != null && artist == last) continue
                if (pick < 0 || left.getValue(artist) > left.getValue(rest[pick].artistId)) pick = i
            }
            if (pick < 0) pick = 0

            val song = rest.removeAt(pick)
            left[song.artistId] = left.getValue(song.artistId) - 1
            result.add(song)
        }
        return result
    }

    /**
     * Top songs are looked up by artist **name**: keeps the ones by this artist, and the ones that
     * don't say (some servers leave artistId out).
     */
    @JvmStatic
    fun ownedBy(songs: List<Child>?, artistId: String?): List<Child> =
        songs.orEmpty().filter { artistId == null || it.artistId == null || it.artistId == artistId }

    /**
     * At most [count] of [songs], picked at random: the tracks of an artist without top tracks, as
     * the local copy keeps no play counts to rank them by.
     */
    @JvmStatic
    @JvmOverloads
    fun sample(songs: List<Child>, count: Int, random: Random = Random.Default): List<Child> =
        songs.shuffled(random).take(count)
}
