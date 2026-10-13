package com.cappielloantonio.tempo.subsonic

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.BuildConfig
import com.cappielloantonio.tempo.subsonic.utils.CacheUtil
import com.cappielloantonio.tempo.util.Util
import okhttp3.Cache
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.java.net.cookiejar.JavaNetCookieJar
import okhttp3.logging.HttpLoggingInterceptor
import java.io.File
import java.net.CookieManager
import java.net.CookiePolicy
import java.util.concurrent.TimeUnit

/**
 * The HTTP client behind every Subsonic API client.
 *
 * Each API client (browsing, album lists, annotations and so on) used to build a client of its own,
 * each with its own connection pool. A request from one could not reuse a connection another had
 * just finished with, so each paid for a new connection and TLS handshake. They now share the pool,
 * and the one cache OkHttp allows on the cache folder. Cover art travels on the same connections;
 * streams share the pool and its TLS sessions (see mediaClient).
 */
internal object SubsonicHttpClient {
    private val connections: OkHttpClient by lazy { connections() }
    private val base: OkHttpClient by lazy { build(App.getContext().cacheDir, connections) }

    fun newClient(): OkHttpClient = derive(base)

    /**
     * Cover art, for Glide. It went through HttpURLConnection, whose pool OkHttp's can't share: on
     * HTTP/1.1, up to four connections of its own beside the API's, each with its own handshake after
     * the server closed the last idle ones. On the shared pool covers travel with the API requests, on
     * one HTTP/2 connection. The timeouts are the ones it had, short so that a slow sized cover falls
     * back to the plain one (CoverArtSize); no logging, cache or call timeout, as before.
     */
    @JvmStatic
    val imageClient: OkHttpClient by lazy { images(connections) }

    /**
     * Streams, downloads and the queue pre-cache, for Media3: on HTTP/1.1, on connections of their
     * own, and not behind the gate. On HTTP/2 the server may send a stream up to 16 MB ahead of the
     * player (OkHttp's flow-control window, which it doesn't let us change): a skip then threw away
     * the rest of the song, twice the data of HTTP/1.1, where the socket's buffers hold it back. What
     * they gain from OkHttp is the API's TLS sessions, so a new stream connection resumes one
     * instead of a full handshake. The timeouts are DefaultHttpDataSource's (8 s), with no call
     * timeout: a stream is read for as long as the song plays. Cookies are kept as the
     * HttpURLConnection stack kept them.
     */
    @JvmStatic
    val mediaClient: OkHttpClient by lazy { media(connections) }

    /**
     * The notification's cover (Media3's session bitmap loader). Like a Glide cover, on the API's
     * HTTP/2 connection, with OkHttp's default timeouts (10 s), close to Media3's own 8 s.
     */
    @JvmStatic
    val artworkClient: OkHttpClient by lazy { connections.newBuilder().dispatcher(Dispatcher()).build() }

    /** The connection pool every client here shares, behind one [ConnectionGate]. */
    internal fun connections(): OkHttpClient {
        val gate = ConnectionGate()
        return OkHttpClient.Builder()
            .addInterceptor(gate.interceptor)
            .addNetworkInterceptor(gate.networkInterceptor)
            .build()
    }

    internal fun images(connections: OkHttpClient): OkHttpClient =
        connections.newBuilder()
            .dispatcher(Dispatcher())
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(2500, TimeUnit.MILLISECONDS)
            .build()

    internal fun media(connections: OkHttpClient): OkHttpClient {
        val cookieManager = CookieManager()
        cookieManager.setCookiePolicy(CookiePolicy.ACCEPT_ORIGINAL_SERVER)
        val builder = connections.newBuilder()
        // Not behind the gate: it waits for an HTTP/2 connection these don't use, and their HTTP/1.1
        // would make it stand aside for the API too
        builder.interceptors().clear()
        builder.networkInterceptors().clear()
        return builder
            .protocols(listOf(Protocol.HTTP_1_1))
            .dispatcher(Dispatcher())
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .cookieJar(JavaNetCookieJar(cookieManager))
            .build()
    }

    /**
     * A client sharing the base's connection pool and cache. Each keeps a dispatcher of its own, so
     * how many requests one API client runs at once is unchanged.
     */
    internal fun derive(base: OkHttpClient): OkHttpClient =
        base.newBuilder()
            .dispatcher(Dispatcher())
            .build()

    internal fun build(cacheDir: File, connections: OkHttpClient = connections()): OkHttpClient {
        val cacheUtil = CacheUtil(60, 60 * 60 * 24 * 30)

        // BrowsingClient 60
        // MediaAnnotationClient 0
        // MediaLibraryScanningClient 0
        // MediaRetrievalClient 0
        // PlaylistClient 0
        // PodcastClient 60
        // SearchClient 60
        // SystemClient 60
        // AlbumSongListClient 60

        return connections.newBuilder()
            .callTimeout(2, TimeUnit.MINUTES)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(getHttpLoggingInterceptor())
            .addInterceptor(cacheUtil.offlineInterceptor)
            // .addNetworkInterceptor(cacheUtil.onlineInterceptor)
            .cache(Cache(cacheDir, 10L * 1024 * 1024))
            .build()
    }

    private fun getHttpLoggingInterceptor(): HttpLoggingInterceptor {
        // Every request URL carries the Subsonic credentials (u, p/t, s), so mask them, and log
        // only in debug builds: release builds must not write credentials or response bodies to logcat
        val loggingInterceptor = HttpLoggingInterceptor { message ->
            HttpLoggingInterceptor.Logger.DEFAULT.log(Util.redactCredentials(message))
        }
        loggingInterceptor.setLevel(
            if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BODY else HttpLoggingInterceptor.Level.NONE
        )
        return loggingInterceptor
    }
}
