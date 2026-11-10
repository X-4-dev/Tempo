package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.util.AppExecutors
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.ScanState
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.Consumer

/**
 * When Navidrome last finished a scan and an AudioMuse import, for "Sync now" and a stopped first
 * sync: the sync's own [NativeApi.scanStatus], on a thread of its own, answered on the main thread.
 */
class LastScan(
    private val api: () -> NativeApi?,
    private val background: Executor,
    private val main: Executor,
) {
    /**
     * Answers the scan status, or null while Navidrome scans; [onFailure] when it couldn't be asked
     * (signed out, offline, an error). An import comes through with [ScanState.importing] set:
     * [com.cappielloantonio.tempo.library.SyncNowChoice] never counts it as nothing new, but a
     * stopped Full Scan can still resume across it (an import never shifts its listings).
     */
    fun ask(onScan: Consumer<ScanState?>, onFailure: Runnable) {
        background.execute {
            val scan = try {
                val state = (api() ?: throw IllegalStateException("not signed in")).scanStatus()
                // Navidrome holds lastScan while it scans: unknown until the scan ends, so "Sync now"
                // doesn't take one in progress for nothing new
                if (state.scanning) null else state
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't ask Navidrome for its last scan", e)
                main.execute(onFailure)
                return@execute
            }
            main.execute { onScan.accept(scan) }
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
