package com.cappielloantonio.tempo.library.sync

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.navidrome.Credentials
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.TokenStore
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.util.Preferences
import okhttp3.Call
import okhttp3.EventListener
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * The library sync's prototype run, for measuring on a phone (debug builds only, from Settings):
 * a Full Scan of the current login into `library_debug.db`, logging per stage the rows, the time
 * and the bytes on the wire, and at the end the file size and the peak memory. Tag `LibraryProto`.
 */
object DebugSync {
    private const val TAG = "LibraryProto"
    private const val FILE = "library_debug.db"

    /**
     * Starts the run on a thread of its own; [songLimit] stops the songs stage after that many rows,
     * and [resume] continues the last run from where it stopped instead of starting a new scan.
     */
    fun runFullScan(context: Context, songLimit: Int?, resume: Boolean, log: (String) -> Unit) {
        val app = context.applicationContext
        Thread({ measure(app, songLimit, resume) { message -> Log.i(TAG, message); log(message) } }, "library-proto").start()
    }

    private fun measure(context: Context, songLimit: Int?, resume: Boolean, log: (String) -> Unit) {
        val wire = AtomicLong()
        val client = SubsonicHttpClient.nativeClient.newBuilder()
            .eventListener(object : EventListener() {
                override fun responseBodyEnd(call: Call, byteCount: Long) {
                    wire.addAndGet(byteCount)
                }
            })
            .build()
        val token = object : TokenStore {
            @Volatile private var value: String? = null
            override fun get() = value
            override fun set(token: String?) {
                value = token
            }
        }
        val api = NativeApi(
            client = client,
            baseUrl = { Preferences.getInUseServerAddress() },
            credentials = {
                val user = Preferences.getUser()
                val password = Preferences.getPassword()
                if (user == null || password == null) null else Credentials(user, password)
            },
            tokens = token,
            subsonicParams = { App.getSubsonicClientInstance(false).params },
            serverVersion = { Preferences.getServerVersion() },
        )

        val peak = AtomicLong()
        val sampler = Executors.newSingleThreadScheduledExecutor()
        sampler.scheduleAtFixedRate({
            val runtime = Runtime.getRuntime()
            peak.accumulateAndGet(runtime.totalMemory() - runtime.freeMemory()) { a, b -> maxOf(a, b) }
        }, 0, 1, TimeUnit.SECONDS)

        val db = LibraryDatabase.open(context, FILE)
        var stage: Stage? = null
        var stageStart = SystemClock.elapsedRealtime()
        var stageBytes = 0L
        var rows = 0
        var songs = 0
        val start = SystemClock.elapsedRealtime()

        fun endStage() {
            val current = stage ?: return
            val seconds = (SystemClock.elapsedRealtime() - stageStart) / 1000.0
            log("$current: $rows rows, %.1f s, %d bytes on the wire".format(seconds, wire.get() - stageBytes))
        }

        val engine = SyncEngine(
            db = db, api = api, clock = { System.currentTimeMillis() },
            progress = { progress ->
                if (progress.stage != stage) {
                    endStage()
                    stage = progress.stage
                    stageStart = SystemClock.elapsedRealtime()
                    stageBytes = wire.get()
                }
                rows = progress.done
                if (progress.stage == Stage.SONGS) songs = progress.done
            },
            isStopped = { songLimit != null && songs >= songLimit },
            onReady = { log("ready: $it") },
        )
        try {
            log((if (resume) "Full Scan resumed" else "Full Scan started") + (songLimit?.let { ", songs limited to $it" } ?: ""))
            val outcome = FullScan(engine).run(resume)
            endStage()
            log("outcome: $outcome")
        } catch (e: Exception) {
            log("failed: $e")
        } finally {
            engine.close()
            db.close()
            sampler.shutdownNow()
            val seconds = (SystemClock.elapsedRealtime() - start) / 1000.0
            val file = context.getDatabasePath(FILE)
            log("total %.1f s, %d bytes on the wire, database %d bytes (+ wal %d), peak memory %d bytes".format(
                seconds, wire.get(), file.length(), context.getDatabasePath("$FILE-wal").length(), peak.get()
            ))
        }
    }
}
