package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.util.AppExecutors
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.Consumer

/**
 * When Navidrome last finished a scan, for "Sync now" and a stopped first sync: the sync's own
 * [NativeApi.scanStatus], on a thread of its own, answered on the main thread.
 */
class LastScan(
    private val api: () -> NativeApi?,
    private val background: Executor,
    private val main: Executor,
) {
    /**
     * Answers the last scan's time, or null while Navidrome scans or when it doesn't say;
     * [onFailure] when it couldn't be asked (signed out, offline, an error).
     */
    fun ask(onLastScan: Consumer<String?>, onFailure: Runnable) {
        background.execute {
            val lastScan = try {
                val state = (api() ?: throw IllegalStateException("not signed in")).scanStatus()
                // Navidrome holds lastScan while it scans: unknown until the scan ends, so "Sync now"
                // doesn't take a scan in progress for nothing new
                if (state.scanning) null else state.lastScan
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't ask Navidrome for its last scan", e)
                main.execute(onFailure)
                return@execute
            }
            main.execute { onLastScan.accept(lastScan) }
        }
    }

    companion object {
        private const val TAG = "LastScan"

        @Volatile private var instance: LastScan? = null

        // The smart playlists' client with the 10 s of the Subsonic call this replaced: a hung server
        // keeps "Sync now" waiting 10 s, not the 30 s a smart playlist page may take
        private val client by lazy {
            SubsonicHttpClient.nativeUiClient.newBuilder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .build()
        }

        @JvmStatic
        fun get(): LastScan = instance ?: synchronized(this) {
            instance ?: LastScan(
                api = { NativeApi.forCurrentLogin(client) },
                // On the shared pool: one question held by a stalled server (up to a 30 s read) doesn't
                // hold up the next, and they no longer add a thread each without bound
                background = AppExecutors.io(),
                main = Handler(Looper.getMainLooper()).let { handler -> Executor { handler.post(it) } },
            ).also { instance = it }
        }

        /** Replaces the shared one (tests); null goes back to the default. */
        @JvmStatic
        fun install(lastScan: LastScan?) {
            instance = lastScan
        }
    }
}
