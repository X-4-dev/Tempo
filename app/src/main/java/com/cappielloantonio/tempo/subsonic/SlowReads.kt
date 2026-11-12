package com.cappielloantonio.tempo.subsonic

import okhttp3.Interceptor
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * AudioMuse's calls get the wait they need, past the client's 30 s read, on the same client (its
 * connections, dispatcher and lanes). Navidrome sends nothing until AudioMuse answers, so the read
 * timeout is the whole wait; past its own limit Navidrome answers code 0, and the phone has to still
 * be listening to hear it.
 *
 * Each is Navidrome's limit plus 10 s (Navidrome `ee0c27e6`, plugin 1.1.1; its
 * `docs/audiomuse-tempo-sync-handoff.md` §7.2, and handoff/AUDIOMUSE-SERVER-FIXES.md). A cold journey
 * took 21 s during AudioMuse's import. `getSonicTextSuggestions` (15 s) fits the read already;
 * `createPromptPlaylist` (130 s) also needs more than the client's 2-minute call timeout: plan 5 raises
 * that on the call itself (`SonicRepository.prompt`), no second client. An application interceptor:
 * OkHttp lets only those change a timeout.
 */
class SlowReads(private val limitsMs: Map<String, Int> = LIMITS_MS) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val limit = limitsMs[chain.request().url.pathSegments.lastOrNull()]
        val next = if (limit != null && limit > chain.readTimeoutMillis()) chain.withReadTimeout(limit, TimeUnit.MILLISECONDS) else chain
        return next.proceed(chain.request())
    }

    companion object {
        val LIMITS_MS: Map<String, Int> = mapOf(
            "getSonicSimilarTracks" to 40_000, // Navidrome 30 s
            "findSonicPath" to 60_000, // 50 s
            "searchSonicText" to 45_000, // 35 s
            "warmupSonicText" to 75_000, // 65 s
            "createSonicAlchemy" to 45_000, // 35 s
            "getSonicArtistRadio" to 45_000, // 35 s
            "createPromptPlaylist" to 140_000, // Navidrome 130 s
        )
    }
}
