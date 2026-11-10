package com.cappielloantonio.tempo.subsonic

import okhttp3.Interceptor
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * API calls that may take longer than the client's 30 s read to answer get the wait they need, on
 * the same client (its connections, dispatcher and lanes). Navidrome sends nothing until AudioMuse
 * answers, so the read timeout is the whole wait.
 *
 * - **`findSonicPath` (journeys), 60 s:** Navidrome waits up to 50 s for AudioMuse's path, then
 *   answers code 0; a cold journey took 21 s during AudioMuse's import (Navidrome `ee0c27e6`, plugin
 *   1.1.1, handoff/AUDIOMUSE-SERVER-FIXES.md). At 30 s the phone gave up while the server still waited.
 *
 * Not `getSonicSimilarTracks`: Navidrome's 30 s fits the 30 s read already. An application
 * interceptor: OkHttp lets only those change a timeout.
 */
class SlowReads(private val limitsMs: Map<String, Int> = LIMITS_MS) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val limit = limitsMs[chain.request().url.pathSegments.lastOrNull()]
        val next = if (limit != null && limit > chain.readTimeoutMillis()) chain.withReadTimeout(limit, TimeUnit.MILLISECONDS) else chain
        return next.proceed(chain.request())
    }

    companion object {
        val LIMITS_MS: Map<String, Int> = mapOf("findSonicPath" to 60_000)
    }
}
