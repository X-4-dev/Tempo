package com.cappielloantonio.tempo.subsonic

import com.cappielloantonio.tempo.util.NetworkUtil
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.internal.http2.StreamResetException
import java.io.IOException
import java.net.SocketException

/**
 * Subsonic API requests that fail for a moment get one more try (code health NET-6), and none go
 * out with no network.
 *
 * - **Offline:** fails at once, as the OkHttp cache's "only if cached" did (it held nothing:
 *   Navidrome's API answers carry no freshness, so the cache and its interceptors are gone).
 * - **Retried once, after [pauseMs]:** a read (`get…`, `search…`) answered 502, 503 or 504 (a
 *   restarting server, a busy proxy) or cut off (a reset, or closed mid-answer). Only reads: in Subsonic every
 *   call is a GET, and a scrobble or a playlist edit sent twice counts twice. Ping has retries of
 *   its own (ServerAddressCheck), and streams have PlaybackRecovery.
 */
class ApiRetry(private val pauseMs: Long = PAUSE_MS, private val offline: () -> Boolean = NetworkUtil::isOffline) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (offline()) throw IOException("Offline: not sent")
        if (!isRead(request.url.pathSegments.lastOrNull())) return chain.proceed(request)

        val first = try {
            chain.proceed(request)
        } catch (e: IOException) {
            if (!isCutOff(e) || chain.call().isCanceled()) throw e
            null
        }
        if (first != null && first.code !in BUSY) return first
        first?.close()

        try {
            Thread.sleep(pauseMs)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Interrupted before the retry", e)
        }
        if (chain.call().isCanceled()) throw IOException("Canceled")
        return chain.proceed(request)
    }

    companion object {
        const val PAUSE_MS = 1_000L
        private val BUSY = setOf(502, 503, 504)

        @JvmStatic
        fun isRead(endpoint: String?): Boolean =
            endpoint != null && (endpoint.startsWith("get") || endpoint.startsWith("search"))

        // A reset, or a connection closed mid-answer (a proxy dropping a kept-alive connection)
        private fun isCutOff(e: IOException): Boolean =
            e is StreamResetException || e is java.io.EOFException ||
                (e is SocketException && e.message?.contains("reset", ignoreCase = true) == true) ||
                e.message?.contains("unexpected end of stream", ignoreCase = true) == true
    }
}
