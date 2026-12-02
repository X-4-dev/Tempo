package com.cappielloantonio.tempo.smartplaylist

import com.cappielloantonio.tempo.util.AppExecutors
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.NativeApiException
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.util.Preferences
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.function.Consumer

/**
 * The Navidrome smart playlists the user can see, read-only (spec §10.6), and from the same listing
 * whose ordinary playlists' songs the user may change ([songsEditable]). The native API is called on
 * [background] and answers come back on [main]. A list younger than 30 s is reused, as Subsonic's
 * playlist list is, and only for the login it was read for ([identity]). Tempo never writes them.
 */
class SmartPlaylistRepository @JvmOverloads constructor(
    private val api: () -> NativeApi?,
    private val background: Executor,
    private val main: Executor,
    private val clock: () -> Long,
    private val identity: () -> String? = { null },
) {
    private val rows = MutableLiveData<List<SmartPlaylistRow>?>()
    private val waiting = mutableListOf<Runnable>()
    @Volatile private var ids: Set<String> = emptySet()
    /** The listed ordinary playlists not synced from a file, for an admin's write to another user's. */
    @Volatile private var songsChangeable: Set<String> = emptySet()
    /** Whether [adminFor] is an admin, once [roleKnown]; asked once per login, and again after a failed answer. */
    @Volatile private var admin = false
    @Volatile private var adminFor: String? = null
    @Volatile private var roleKnown = false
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

    /**
     * Whether the user may add songs to [playlist] and remove them: not a smart one, whose rules pick
     * its songs, and either not read-only or an admin's write to another user's ordinary playlist.
     * Navidrome lets an admin change any user's playlist, but its Subsonic answer marks every other
     * user's read-only, admins' included; a synced one stays read-only, as the next scan undoes a
     * change. Before the playlists are listed for this login only the server's flag counts. A pin
     * from the database keeps no read-only flag, so only the smart check applies to it.
     */
    fun songsEditable(playlist: Playlist): Boolean {
        if (isSmart(playlist)) return false
        if (playlist.readonly != true) return true
        val who = identity()
        return loadedFor == who && roleKnown && adminFor == who && admin && playlist.id in songsChangeable
    }

    private fun isFresh(): Boolean = loadedFor == identity() && (loadedAt?.let { clock() - it < KEPT_MS } ?: false)

    private fun load() {
        if (loading) return
        loading = true
        val who = identity()
        // Another login's list and ids are dropped at once, not shown until the new ones come
        if (loadedFor != who) {
            ids = emptySet()
            songsChangeable = emptySet()
            loadedAt = null
            if (rows.value != null) rows.value = emptyList()
        }
        val askRole = !roleKnown || adminFor != who
        background.execute {
            val answer = failSafe { api()?.playlistListing() }
            val role = if (askRole && answer != null) failSafe { api()?.isAdmin() } else null
            main.execute {
                loading = false
                // Read for a login since left: dropped, and asked again; the waiting callbacks wait for that answer
                if (identity() != who) return@execute load()
                loadedFor = who
                if (answer != null) {
                    ids = answer.smart.map { it.id }.toSet()
                    songsChangeable = answer.songsChangeable
                    loadedAt = clock()
                }
                if (role != null) {
                    admin = role
                    adminFor = who
                    roleKnown = true
                } else if (askRole) {
                    roleKnown = false
                }
                rows.value = answer?.smart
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
        internal val BACKGROUND: Executor = AppExecutors.serial("smart-playlists")

        @Volatile private var instance: SmartPlaylistRepository? = null

        @JvmStatic
        fun get(): SmartPlaylistRepository = instance ?: synchronized(this) {
            instance ?: SmartPlaylistRepository(
                api = { NativeApi.forCurrentLogin() },
                background = BACKGROUND,
                main = Handler(Looper.getMainLooper()).let { handler -> Executor { handler.post(it) } },
                clock = { SystemClock.elapsedRealtime() },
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
