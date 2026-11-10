package com.cappielloantonio.tempo.sonic

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.subsonic.base.ApiResponse
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus
import com.cappielloantonio.tempo.subsonic.models.SonicMatch
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks
import com.cappielloantonio.tempo.util.AccountScope
import com.cappielloantonio.tempo.util.NetworkUtil
import com.cappielloantonio.tempo.util.OpenSubsonicExtensionsUtil
import retrofit2.Call

/** What an AudioMuse call tells its caller: exactly one of the two, on the main thread. */
interface SonicAnswer {
    /** The songs, in the server's order, resolved against the local copy; may be empty. */
    fun onSongs(songs: List<Child>)

    /** AudioMuse can't be asked or didn't answer: offline, not advertised, or any failure (spec 2026-11-09 §4.7). */
    fun onUnavailable()
}

/**
 * AudioMuse's mixes, through Navidrome (spec 2026-11-09 T3, T9). There is no local stand-in when
 * AudioMuse fails (O2, O8): the caller says so instead. Nothing here waits on AudioMuse unless a
 * caller asked.
 */
class SonicRepository {
    /** Songs like the song [seedId], without it: Instant Mix and Continuous Play (`sonicSimilarity`). */
    fun similarTracks(seedId: String, count: Int, answer: SonicAnswer) {
        if (!usable(OpenSubsonicExtensionsUtil.isSonicSimilarityAvailable(), answer)) return
        ask(client().getSonicSimilarTracks(seedId, count), { matches -> matches.filter { it.entry?.id != seedId } }, answer)
    }

    /**
     * An album's mix. No album call exists, so it seeds from up to [SEEDS] of the album's synced
     * tracks (first, middle, last), asks `count / 3 + 5` for each, and interleaves the answers in
     * seed order without the album's own tracks or repeats. What answered is the mix; when no seed
     * answered, AudioMuse is unavailable.
     */
    fun albumMix(albumId: String, count: Int, answer: SonicAnswer) {
        if (!usable(OpenSubsonicExtensionsUtil.isSonicSimilarityAvailable(), answer)) return
        val library = LocalLibrary.get()
        library.read({ library.database()?.browseDao()?.songsOfAlbum(albumId)?.map { it.id }.orEmpty() }, { tracks ->
            if (tracks.isEmpty()) answer.onSongs(emptyList()) else seedAlbum(tracks, count, answer)
        }, { answer.onSongs(emptyList()) })
    }

    /** The plugin's artist radio: the Artist mix (`audioMuseRadio`, O8). */
    fun artistRadio(artistId: String, count: Int, answer: SonicAnswer) {
        if (!usable(OpenSubsonicExtensionsUtil.isAudioMuseRadioAvailable(), answer)) return
        ask(client().getSonicArtistRadio(artistId, count), { it }, answer)
    }

    /** A journey from [from] to [to], both ends kept as the server puts them (`sonicSimilarity`). */
    fun path(from: Child, to: Child, count: Int, answer: SonicAnswer) {
        if (!usable(OpenSubsonicExtensionsUtil.isSonicSimilarityAvailable(), answer)) return
        ask(client().findSonicPath(from.id, to.id, count), { it }, answer)
    }

    private fun seedAlbum(tracks: List<String>, count: Int, answer: SonicAnswer) {
        val seeds = listOf(0, tracks.size / 2, tracks.size - 1).distinct().map { tracks[it] }
        val answers = arrayOfNulls<List<SonicMatch>>(seeds.size)
        var pending = seeds.size
        var answered = false
        val own = tracks.toHashSet()

        fun finished() {
            if (--pending > 0) return
            if (!answered) {
                answer.onUnavailable()
                return
            }
            val seen = HashSet<String>()
            val lists = answers.map { it.orEmpty() }
            val mixed = ArrayList<SonicMatch>()
            for (i in 0 until (lists.maxOfOrNull { it.size } ?: 0)) {
                for (list in lists) {
                    val id = list.getOrNull(i)?.entry?.id ?: continue
                    if (id !in own && seen.add(id)) mixed += list[i]
                }
            }
            resolve(mixed.take(count), answer)
        }

        seeds.forEachIndexed { i, seed ->
            client().getSonicSimilarTracks(seed, count / SEEDS + 5).enqueue(SubsonicCallbacks.onReply(SubsonicCallbacks.Reply { response ->
                if (response != null && ResponseStatus.OK == response.status) {
                    answers[i] = response.sonicMatch.orEmpty()
                    answered = true
                }
                finished()
            }, Runnable { finished() }))
        }
    }

    private fun usable(advertised: Boolean, answer: SonicAnswer): Boolean {
        if (advertised && !NetworkUtil.isOffline()) return true
        answer.onUnavailable()
        return false
    }

    private fun ask(call: Call<ApiResponse>, keep: (List<SonicMatch>) -> List<SonicMatch>, answer: SonicAnswer) {
        call.enqueue(SubsonicCallbacks.onReply(SubsonicCallbacks.Reply { response ->
            if (response == null || ResponseStatus.OK != response.status) answer.onUnavailable()
            else resolve(keep(response.sonicMatch.orEmpty()), answer)
        }, Runnable { answer.onUnavailable() }))
    }

    private fun resolve(matches: List<SonicMatch>, answer: SonicAnswer) {
        val library = LocalLibrary.get()
        val account = AccountScope.epoch()
        // A failed local read still has Navidrome's own entries to play, unless the account changed
        // meanwhile (the read then fails on purpose, LIB-R4): they're the old server's songs
        library.read({ SonicResolve.resolve(library.database(), matches, library.libraryFilter()).songs }, { answer.onSongs(it) }, {
            if (AccountScope.isCurrent(account)) answer.onSongs(SonicResolve.resolve(null, matches, null).songs)
            else answer.onUnavailable()
        })
    }

    private fun client() = App.getSubsonicClientInstance(false).sonicClient

    private companion object {
        const val SEEDS = 3
    }
}
