package com.cappielloantonio.tempo.subsonic

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.BuildConfig
import com.cappielloantonio.tempo.subsonic.utils.CacheUtil
import com.cappielloantonio.tempo.util.Util
import okhttp3.Cache
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The HTTP client behind every Subsonic API client.
 *
 * Each API client (browsing, album lists, annotations and so on) used to build a client of its own,
 * each with its own connection pool. A request from one could not reuse a connection another had
 * just finished with, so each paid for a new connection and TLS handshake. They now share the pool,
 * and the one cache OkHttp allows on the cache folder.
 */
internal object SubsonicHttpClient {
    private val base: OkHttpClient by lazy { build(App.getContext().cacheDir) }

    fun newClient(): OkHttpClient = derive(base)

    /**
     * A client sharing the base's connection pool and cache. Each keeps a dispatcher of its own, so
     * how many requests one API client runs at once is unchanged.
     */
    internal fun derive(base: OkHttpClient): OkHttpClient =
        base.newBuilder()
            .dispatcher(Dispatcher())
            .build()

    internal fun build(cacheDir: File): OkHttpClient {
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

        return OkHttpClient.Builder()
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
