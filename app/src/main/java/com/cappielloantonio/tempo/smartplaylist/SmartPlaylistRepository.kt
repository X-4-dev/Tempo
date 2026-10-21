package com.cappielloantonio.tempo.smartplaylist

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.NativeApiException
import com.cappielloantonio.tempo.repository.PlaylistRepository
import com.cappielloantonio.tempo.repository.PlaylistSongsCache
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.util.Preferences
import com.google.gson.JsonObject
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.function.Consumer

/** How a write ended: the playlist's id (a create's new one), or the reason to show. */
sealed class WriteResult {
    data class Ok(val id: String?) : WriteResult()
    data class Failed(val reason: String) : WriteResult()
}

/**
 * The smart playlists on the server (spec §3, §7). The native API is called on [background] and
 * answers come back on [main]. A list younger than 30 s is reused, as Subsonic's playlist list is,
 * and only for the login it was read for ([identity]). After a write the list is refetched and
 * [onChanged] is told the playlist's id, so the other playlist lists refetch and its kept songs are
 * dropped.
 */
class SmartPlaylistRepository @JvmOverloads constructor(
    private val api: () -> NativeApi?,
    private val background: Executor,
    private val main: Executor,
    private val clock: () -> Long,
    private val onChanged: Consumer<String?>,
    private val identity: () -> String? = { null },
) {
    private val rows = MutableLiveData<List<SmartPlaylistRow>?>()
    private val waiting = mutableListOf<Runnable>()
    @Volatile private var ids: Set<String> = emptySet()
    private var loadedAt: Long? = null
    private var loadedFor: String? = null
    private var loading = false

    /** The smart playlists by name; null after a failed load. Asks the server when the list is older than 30 s. */
    fun list(): LiveData<List<SmartPlaylistRow>?> {
        if (!isFresh()) load()
        return rows
    }

    /** Asks the server now, as after a change made elsewhere. */
    fun refresh() = load()

    /** One playlist: from the list when it has it, else from the server; null when it can't be read. */
    fun row(id: String, onRow: Consumer<SmartPlaylistRow?>) {
        if (isFresh()) rows.value?.firstOrNull { it.id == id }?.let { return onRow.accept(it) }
        fetch(id, onRow)
    }

    /**
     * One playlist, read from the server whatever is kept: the builder edits it, and a save from a
     * copy kept while another app changed it would undo that change. Null when it can't be read.
     */
    fun fetch(id: String, onRow: Consumer<SmartPlaylistRow?>) {
        background.execute {
            val row = failSafe { api()?.playlist(id) }
            main.execute { onRow.accept(row) }
        }
    }

    /**
     * Runs [then] on [main] once the smart ids are known: at once while fresh, else after one load,
     * failed or not. Safe from any thread.
     */
    fun whenIdsKnown(then: Runnable) {
        main.execute {
            if (isFresh()) {
                then.run()
            } else {
                waiting += then
                load()
            }
        }
    }

    /**
     * Whether [playlist] is smart: by the ids last listed for this login, else by what Subsonic says
     * of it (read-only with a rebuild time, which only smart playlists have once they have been evaluated).
     */
    fun isSmart(playlist: Playlist): Boolean =
        (loadedFor == identity() && playlist.id in ids) || (playlist.readonly == true && playlist.validUntil != null)

    fun create(name: String, public: Boolean, rules: JsonObject, onDone: Consumer<WriteResult>) =
        write(onDone) { api -> api.createPlaylist(name, public, rules) }

    fun update(id: String, changes: PlaylistChanges, onDone: Consumer<WriteResult>) =
        write(onDone) { api -> api.updatePlaylist(id, changes); id }

    fun delete(id: String, onDone: Consumer<WriteResult>) =
        write(onDone) { api -> api.deletePlaylist(id); id }

    private fun write(onDone: Consumer<WriteResult>, call: (NativeApi) -> String) {
        background.execute {
            val result = try {
                val api = api() ?: throw NativeApiException.SignInAgain("not signed in")
                WriteResult.Ok(call(api))
            } catch (e: NativeApiException.Refused) {
                WriteResult.Failed(e.reason ?: "HTTP ${e.code}")
            } catch (e: NativeApiException) {
                WriteResult.Failed(e.message ?: e.toString())
            } catch (e: RuntimeException) {
                WriteResult.Failed(e.message ?: e.toString())
            }
            main.execute {
                if (result is WriteResult.Ok) {
                    loadedAt = null
                    onChanged.accept(result.id)
                    load()
                }
                onDone.accept(result)
            }
        }
    }

    private fun isFresh(): Boolean = loadedFor == identity() && (loadedAt?.let { clock() - it < KEPT_MS } ?: false)

    private fun load() {
        if (loading) return
        loading = true
        val who = identity()
        // Another login's list and ids are dropped at once, not shown until the new ones come
        if (loadedFor != who) {
            ids = emptySet()
            loadedAt = null
            if (rows.value != null) rows.value = emptyList()
        }
        background.execute {
            val answer = failSafe { api()?.smartPlaylists() }
            main.execute {
                loading = false
                loadedFor = who
                if (answer != null) {
                    ids = answer.map { it.id }.toSet()
                    loadedAt = clock()
                }
                rows.value = answer
                val ready = waiting.toList()
                waiting.clear()
                ready.forEach(Runnable::run)
            }
        }
    }

    /** Null for any failure: the server's, the network's, or an answer this Tempo can't read. */
    private fun <T> failSafe(call: () -> T?): T? = try {
        call()
    } catch (e: NativeApiException) {
        null
    } catch (e: RuntimeException) {
        null
    }

    companion object {
        private const val KEPT_MS = 30_000L

        /**
         * The app's thread for these calls. [com.cappielloantonio.tempo.subsonic.SubsonicHttpClient.runInBackground]
         * only marks a lane and runs on the caller's thread: from the main thread, a native API call
         * throws NetworkOnMainThreadException (final review, 2026-10-21).
         */
        @JvmField
        internal val BACKGROUND: Executor = Executors.newSingleThreadExecutor { Thread(it, "smart-playlists").apply { isDaemon = true } }

        @Volatile private var instance: SmartPlaylistRepository? = null

        @JvmStatic
        fun get(): SmartPlaylistRepository = instance ?: synchronized(this) {
            instance ?: SmartPlaylistRepository(
                api = { NativeApi.forCurrentLogin() },
                background = BACKGROUND,
                main = Handler(Looper.getMainLooper()).let { handler -> Executor { handler.post(it) } },
                clock = { SystemClock.elapsedRealtime() },
                onChanged = { id ->
                    PlaylistRepository.notifyPlaylistsChanged()
                    if (id != null) PlaylistSongsCache.forget(id)
                },
                identity = { "${Preferences.getServerId()}/${Preferences.getUser()}" },
            ).also { instance = it }
        }

        /** Replaces the shared repository (tests); null goes back to the default. */
        @JvmStatic
        fun install(repository: SmartPlaylistRepository?) {
            instance = repository
        }
    }
}
