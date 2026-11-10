package com.cappielloantonio.tempo.subsonic

import com.cappielloantonio.tempo.BuildConfig
import com.cappielloantonio.tempo.util.Util
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.java.net.cookiejar.JavaNetCookieJar
import okhttp3.logging.HttpLoggingInterceptor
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
    private val lane = BackgroundLane()
    private val base: OkHttpClient by lazy { build(connections, lane) }
    private val backgroundClient: OkHttpClient by lazy { background(base, lane) }
    private val inBackground = ThreadLocal<Boolean>()

    // One for every API request: one dispatcher, so the 16-at-once limit is the app's, not each
    // client's (code health NET-1)
    private val foregroundBuilt = lazy { derive(base) }
    private val foreground: OkHttpClient by foregroundBuilt
    private val callFactory: Call.Factory by lazy { laneCallFactory(foreground, backgroundClient) }

    /**
     * What a [Subsonic] sends its requests through: the foreground client, or, for a request made in
     * [runInBackground], the background lane's; each request carrying [params] (the credentials and
     * client parameters) ahead of its own.
     */
    @JvmStatic
    fun withParams(params: Map<String, String>): Call.Factory = withParams(params, callFactory)

    /**
     * Cancels the API reads on their way or waiting (an account switch, NET-3): their answers are
     * for an account no longer in use, and each fails as cancelled. Not the changes (a star, a
     * scrobble, a playlist edit): those belong to the account that made them and go through. Not the
     * media, cover or native clients: streams and covers are the player's and Glide's to stop.
     */
    @JvmStatic
    fun cancelAll() {
        val dispatchers = listOfNotNull(foreground.dispatcher.takeIf { foregroundBuilt.isInitialized() }, lane.dispatcher)
        for (dispatcher in dispatchers) {
            (dispatcher.queuedCalls() + dispatcher.runningCalls())
                .filter { ApiRetry.isRead(it.request().url.pathSegments.lastOrNull()) }
                .forEach { it.cancel() }
        }
    }

    internal fun withParams(params: Map<String, String>, calls: Call.Factory): Call.Factory = Call.Factory { request ->
        val own = request.url
        val url = own.newBuilder().query(null).apply {
            params.forEach { (name, value) -> addQueryParameter(name, value) }
            for (i in 0 until own.querySize) addQueryParameter(own.queryParameterName(i), own.queryParameterValue(i))
        }.build()
        calls.newCall(request.newBuilder().url(url).build())
    }

    /**
     * Runs [block], sending every Subsonic request it makes in the background lane (see
     * [BackgroundLane]): for requests sent ahead of need. Only those sent before it returns: a
     * request made later, in a reply's callback, is an ordinary one.
     */
    @JvmStatic
    fun runInBackground(block: Runnable) {
        val outer = inBackground.get()
        inBackground.set(true)
        try {
            block.run()
        } finally {
            inBackground.set(outer)
        }
    }

    @JvmStatic
    fun isInBackground(): Boolean = inBackground.get() == true

    /** Whether an API request or a cover is loading, or a prefetch waits: start-up work waits it out. */
    @JvmStatic
    fun busy(): Boolean = lane.busy()

    /** Someone is now waiting on what the background lane is loading: it goes at once. */
    @JvmStatic
    fun promoteBackground() = lane.promote()

    /**
     * Cover art, for Glide. It went through HttpURLConnection, whose pool OkHttp's can't share: on
     * HTTP/1.1, up to four connections of its own beside the API's, each with its own handshake after
     * the server closed the last idle ones. On the shared pool covers travel with the API requests, on
     * one HTTP/2 connection. The timeouts are the ones it had, short so that a slow sized cover falls
     * back to the plain one (CoverArtSize); no logging, cache or call timeout, as before.
     */
    @JvmStatic
    val imageClient: OkHttpClient by lazy { images(connections, lane) }

    /**
     * Artist photos: [imageClient], waiting longer for the first byte. A photo the server looks up
     * online, or resizes on its first request, can take longer than a cover's 2.5 s; it then failed
     * twice (sized, then plain) and the round stand-in stayed. Called asynchronously (Glide's
     * IPv6StringLoader), on a dispatcher of its own: a slow photo waits on OkHttp's threads, not on
     * one of Glide's few download threads, and at most [ARTIST_PHOTOS_AT_ONCE] wait at once.
     */
    @JvmStatic
    val artistPhotoClient: OkHttpClient by lazy { artistPhotos(imageClient) }

    /**
     * A sized cover asked for again after [imageClient]'s wait ran out (Glide's IPv6StringLoader,
     * code health PERF-2): as [artistPhotoClient], waiting longer on a dispatcher of its own, so a
     * cover the server is still resizing comes at its size instead of falling back to the original.
     */
    @JvmStatic
    val slowCoverClient: OkHttpClient by lazy { artistPhotos(imageClient) }

    /** The server resizes 4 images at once (CustomGlideModule); more photos would only wait there. */
    internal const val ARTIST_PHOTOS_AT_ONCE = 4

    internal fun artistPhotos(images: OkHttpClient): OkHttpClient =
        images.newBuilder()
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = ARTIST_PHOTOS_AT_ONCE })
            // Connecting may take longer too (NET-11): a cold connection over a slow route (a
            // Tailscale relay) took more than the covers' 2.5 s for its handshake alone
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()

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

    /**
     * Navidrome's native API, for the library sync: on the shared pool and in the background lane,
     * so browsing goes first. A page can take a while (nginx gives up at 60 s, so a read timeout
     * above it), with no call timeout. No redirects followed by OkHttp, which would carry the token
     * header to another host and resend the password on a 307 ([com.cappielloantonio.tempo.navidrome.NativeApi]
     * follows same-host ones itself); no cache, and no logging (at BODY it would buffer a 17 MB page).
     */
    @JvmStatic
    val nativeClient: OkHttpClient by lazy { nativeClient(connections, lane) }

    /**
     * Navidrome's native API for smart playlists: someone is waiting on these (a Save, the Library
     * section), so not in the background lane, and pages are small; otherwise as [nativeClient].
     */
    @JvmStatic
    val nativeUiClient: OkHttpClient by lazy { nativeUiClient(connections) }

    internal fun nativeUiClient(connections: OkHttpClient): OkHttpClient =
        connections.newBuilder().dispatcher(Dispatcher())
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

    internal fun nativeClient(connections: OkHttpClient, lane: BackgroundLane): OkHttpClient {
        val builder = connections.newBuilder().dispatcher(Dispatcher())
        // On a connection of its own (code health PERF-5), as the streams are: on the API's HTTP/2
        // connection the server sends a page (1–17 MB) as fast as the link takes it, and an answer
        // someone waits for queued behind it. A 546 KB playlist took 20 s during a Full Scan,
        // 0.9 s without. Out of the connection gate too, which would take the sync's HTTP/1.1 for
        // the server's and stand aside for the API (see media)
        builder.interceptors().clear()
        builder.networkInterceptors().clear()
        builder.interceptors().add(lane.backgroundInterceptor)
        return builder
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(75, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    /** The connection pool every client here shares, behind one [ConnectionGate]. */
    internal fun connections(): OkHttpClient {
        val gate = ConnectionGate()
        return OkHttpClient.Builder()
            .addInterceptor(gate.interceptor)
            .addNetworkInterceptor(gate.networkInterceptor)
            .build()
    }

    internal fun images(connections: OkHttpClient, lane: BackgroundLane = BackgroundLane()): OkHttpClient =
        connections.newBuilder()
            // A cover on its way holds back the background lane like an API request
            .addInterceptor(lane.foregroundInterceptor)
            // Covers are fetched with execute() on Glide's threads, which no dispatcher limit holds back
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
     * A client sharing the base's connection pool and cache, with a dispatcher of its own. Up to 16
     * requests at once to the server: OkHttp's default of five held back Home's start-up requests,
     * which share one HTTP/2 connection (on HTTP/1.1 the connection gate stands aside and each takes
     * a connection of its own, as before).
     */
    internal fun derive(base: OkHttpClient): OkHttpClient =
        base.newBuilder()
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 16 })
            .build()

    /**
     * The background lane's client: the base's, waiting in the lane before anything else (before the
     * connection gate, which it would otherwise hold while waiting), on the lane's dispatcher, and not
     * counted as a foreground call.
     */
    internal fun background(base: OkHttpClient, lane: BackgroundLane): OkHttpClient {
        val builder = base.newBuilder().dispatcher(lane.dispatcher)
        builder.interceptors().remove(lane.foregroundInterceptor)
        builder.interceptors().add(0, lane.backgroundInterceptor)
        return builder.build()
    }

    internal fun laneCallFactory(foreground: OkHttpClient, background: OkHttpClient): Call.Factory =
        Call.Factory { request -> if (isInBackground()) background.newCall(request) else foreground.newCall(request) }

    internal fun build(connections: OkHttpClient = connections(), lane: BackgroundLane = BackgroundLane()): OkHttpClient {
        return connections.newBuilder()
            .callTimeout(2, TimeUnit.MINUTES)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(lane.foregroundInterceptor)
            .apply { if (BuildConfig.DEBUG) addInterceptor(getHttpLoggingInterceptor()) }
            // Offline: not sent; a read that met a busy server or a reset: once more (NET-6). The
            // 10 MB HTTP cache is gone: Navidrome's API answers carry no freshness, so it held nothing
            .addInterceptor(ApiRetry())
            // A journey waits up to 60 s for its answer, past the 30 s read (Navidrome allows 50 s)
            .addInterceptor(SlowReads())
            .build()
    }

    private fun getHttpLoggingInterceptor(): HttpLoggingInterceptor {
        // Every request URL carries the Subsonic credentials (u, p/t, s), so mask them. Debug builds
        // only (the caller): release builds must not write credentials or response bodies to logcat
        val loggingInterceptor = HttpLoggingInterceptor { message ->
            HttpLoggingInterceptor.Logger.DEFAULT.log(Util.redactCredentials(message))
        }
        loggingInterceptor.setLevel(HttpLoggingInterceptor.Level.BODY)
        return loggingInterceptor
    }
}
