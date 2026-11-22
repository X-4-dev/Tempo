package com.cappielloantonio.tempo.library

import com.cappielloantonio.tempo.util.AppExecutors
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.util.Preferences
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.function.Consumer

/**
 * The local copy of the signed-in server's library, one database file per server and user
 * (spec §4.1). Opened once a login has succeeded (and at start-up for a saved login), closed at
 * logout, which keeps the file; deleting the server, or changing its address, deletes its files.
 * Knows which stages a Full Scan has made ready and whether the first one has finished.
 *
 * Reads run on a few database threads of their own and answer on the main thread; a failed read answers
 * as a failure, never with a server request (plan deviation 20).
 */
class LocalLibrary(
    private val lanes: Lanes,
    private val opener: Opener = Opener.ROOM,
    private val contextSource: () -> android.content.Context? = { App.getContext() },
) {
    /**
     * Where the library's work runs (code health LIB-X2): reads ([reads], a few at once: SQLite in
     * WAL mode reads concurrently, and on one thread a slow read held every other page's reads up
     * behind it), writes in order on a lane of their own (they used to take a reader thread, behind
     * a sync's transactions), searches, and the main thread answers go to (LIB-T2).
     */
    interface Lanes {
        val reads: Executor
        val writes: Executor
        val searches: Executor
        val main: Executor
    }

    /** Opens a library file; [reads] and [writes] are the library's lanes, counted as its work. */
    fun interface Opener {
        fun open(context: android.content.Context, name: String, reads: Executor, writes: Executor): LibraryDatabase

        companion object {
            /** Room's own queries (LiveData, paging) run on the library's lanes, counted as its reads and writes. */
            @JvmField
            val ROOM = Opener { context, name, reads, writes -> LibraryDatabase.open(context, name, reads, writes) }
        }
    }

    private val lock = Any()
    // Opening, closing and deleting a library, one at a time (code health LIB-R3): two activations
    // at once each opened the file, and one connection pool leaked. Apart from [lock], which reads
    // take: nobody waits on it behind a file being opened or closed.
    private val lifecycle = Any()
    private var active: Pair<String, String>? = null
    private var db: LibraryDatabase? = null
    private var generation = 0L
    private var ready: Set<Stage> = emptySet()
    // Guarded by lock; set on open and by the sync's switch (markSoundGenres)
    private var soundGenresValue = false
    /** Null until the state has been read. */
    private var setUpValue: Boolean? = null
    /** Null until read: the libraries with synced albums. */
    private var libraries: Set<Int>? = null
    private val setUpLive = MutableLiveData<Boolean?>(null)

    private val latestSearch = java.util.concurrent.ConcurrentHashMap<String, AtomicLong>()
    private val inFlight = java.util.concurrent.atomic.AtomicInteger()

    /** Opens the library of [serverId] and [user] (closing another one); a null for either closes. */
    fun activate(serverId: String?, user: String?) = synchronized(lifecycle) {
        if (serverId == null || user == null) return close()
        val pair = serverId to user
        synchronized(lock) { if (active == pair && db != null) return }
        close()
        val context = contextSource() ?: return
        val opened = opener.open(context, fileName(serverId, user), Executor { task -> counted(lanes.reads) { task.run() } }, Executor { task -> counted(lanes.writes) { task.run() } })
        val current = synchronized(lock) {
            active = pair
            db = opened
            ++generation
        }
        LibraryHealth.clear()
        counted(lanes.reads) {
            load(current, opened)
        }
    }

    private fun load(current: Long, opened: LibraryDatabase) {
        val state: SyncStateRow?
        val synced: Set<Int>
        // Whether the search can bind a scope's ids as JSON (LIB-P7); else literals, capped
        try {
            opened.openHelper.readableDatabase.query("SELECT json_each.value FROM json_each('[1]')").use { it.moveToFirst() }
            com.cappielloantonio.tempo.search.SearchSql.jsonIds = true
        } catch (e: android.database.sqlite.SQLiteException) {
            // Only SQLite's own "no such function/table" says it has no JSON; a file that won't
            // open fails again below, where it is reported (LibraryHealth)
            if (e.message?.contains("json", ignoreCase = true) == true) {
                Log.w(TAG, "This SQLite has no JSON: a search scope keeps its first ${com.cappielloantonio.tempo.search.SearchSql.MAX_IDS} ids", e)
                com.cappielloantonio.tempo.search.SearchSql.jsonIds = false
            }
        } catch (e: Exception) {
            // Not a JSON question: the state read below meets the same problem and reports it
        }
        // Whether the genre rows hold their songs' rowids, indexed (PERF-1); if not, filled in the background
        val genreRowids = try {
            com.cappielloantonio.tempo.library.db.GenreRowids.indexed(opened.openHelper.readableDatabase)
        } catch (e: Exception) {
            false
        }
        // Only for the library open now: loads run on a pool, so one for the library before can
        // finish after this one's (code review 2026-11-03)
        synchronized(lock) {
            if (current != generation) return
            com.cappielloantonio.tempo.search.SearchSql.genreRowids = genreRowids
        }
        if (!genreRowids) fillGenreRowids(current, opened)
        try {
            state = opened.syncDao().state()
            synced = opened.syncDao().syncedLibraryIds().toSet()
        } catch (e: Exception) {
            // Said, not left unset for good: "not set up" offers a Full Scan, and the status line
            // says why (code health LIB-R2)
            LibraryHealth.unreadable(e)
            val unset = synchronized(lock) {
                if (current != generation) return
                ready = emptySet()
                setUpValue = false
                libraries = emptySet()
                false
            }
            publishSetUp(current, unset)
            return
        }
        val setUp = synchronized(lock) {
            if (current != generation) return
            ready = readyStages(state)
            soundGenresValue = state?.genreSource == SyncStateRow.GENRE_SOURCE_SOUND
            setUpValue = state?.fullScanDone == true
            libraries = synced
            setUpValue
        }
        publishSetUp(current, setUp)
        // Generations set waiting before this state was read (or in an earlier process) run now
        if (isReady(Stage.SONGS)) onSongsReady?.run()
    }

    private fun readyStages(state: SyncStateRow?): Set<Stage> {
        if (state == null) return emptySet()
        return Stage.values().filter(state::isReady).toSet()
    }

    private fun publishSetUp(current: Long, value: Boolean?) {
        lanes.main.execute { if (synchronized(lock) { current == generation }) setUpLive.value = value }
    }

    /** Closes the open library (a logout or a server switch); its file stays. */
    fun close() = synchronized(lifecycle) {
        val closing: LibraryDatabase?
        val closingPair: Pair<String, String>?
        val current = synchronized(lock) {
            closing = db
            closingPair = active
            db = null
            active = null
            soundGenresValue = false
            ready = emptySet()
            setUpValue = null
            libraries = null
            ++generation
        }
        // A running or waiting sync of this library stops with it
        closingPair?.let { com.cappielloantonio.tempo.library.sync.SyncScheduler.cancel(App.getContext(), it.first, it.second) }
        // Lists paging through it start over on the library open next, or show none (LIB-3)
        closing?.let { com.cappielloantonio.tempo.library.read.CountedPagingSource.invalidateAll(it) }
        closing?.close()
        publishSetUp(current, null)
    }

    fun isReady(stage: Stage): Boolean = synchronized(lock) { stage in ready }

    /** Whether the first Full Scan has finished; false when closed or not read yet. */
    fun isSetUp(): Boolean = synchronized(lock) { setUpValue == true }

    /** Null until the state has been read, then [isSetUp]. */
    fun setUp(): LiveData<Boolean?> = setUpLive

    /** A Full Scan has finished. */
    fun markSetUp() {
        val current = synchronized(lock) {
            if (db == null) return
            setUpValue = true
            generation
        }
        publishSetUp(current, true)
    }

    /** Whether the open library's genres are AudioMuse's sound genres (spec 2026-11-22 §5.3), not the files'. */
    fun soundGenres(): Boolean = synchronized(lock) { soundGenresValue }

    /** The sync switched [switched] (the open library, unless the login changed) to sound genres. */
    fun markSoundGenres(switched: LibraryDatabase) {
        synchronized(lock) { if (db === switched) soundGenresValue = true }
    }

    fun markReady(stage: Stage) {
        val songsNow = synchronized(lock) {
            val before = stage in ready
            if (db != null) ready = ready + stage
            stage == Stage.SONGS && !before && stage in ready
        }
        if (songsNow) onSongsReady?.run()
    }

    /** Runs when the songs become ready (generations waiting for the library); set at start-up. */
    @Volatile
    var onSongsReady: Runnable? = null

    /** Reads again which libraries have synced albums. */
    fun reloadLibraries() {
        val (current, opened) = synchronized(lock) { generation to db }
        opened ?: return
        counted(lanes.reads) {
            val synced = try {
                opened.syncDao().syncedLibraryIds().toSet()
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't read the synced libraries", e)
                return@counted
            }
            synchronized(lock) { if (current == generation) libraries = synced }
        }
    }

    @VisibleForTesting
    fun syncedLibraryIds(): Set<Int> = synchronized(lock) { libraries ?: emptySet() }

    fun database(): LibraryDatabase? = synchronized(lock) { db }

    /** The open library if it is [serverId]'s and [user]'s; opens it when that is the signed-in login; else null. */
    fun databaseFor(serverId: String, user: String): LibraryDatabase? {
        synchronized(lock) { if (active == serverId to user) return db }
        if (Preferences.getServerId() != serverId || Preferences.getUser() != user) return null
        activate(serverId, user)
        return database()
    }

    /**
     * The library to show: null for all libraries. A chosen library that has no synced albums counts
     * as all, and the setting goes back to all (plan deviation 25). Before the synced libraries are
     * known, the choice is kept and nothing is filtered.
     */
    fun libraryFilter(): Int? {
        val chosen = Preferences.getActiveMusicFolderId() ?: return null
        val synced = synchronized(lock) { libraries } ?: return null
        val id = chosen.toIntOrNull()
        if (id != null && id in synced) return narrow(id)
        Preferences.setActiveMusicFolderId(null)
        return null
    }

    /**
     * [id] as a filter: null (all) when it is the only synced library, whose rows are all of them.
     * Its queries read only indexes without a library; with one they looked up an album per row
     * (the folder index: 6.4 s cold instead of 1.5 s, emulator pass 2026-10-17).
     */
    fun narrow(id: Int?): Int? {
        id ?: return null
        val synced = synchronized(lock) { libraries }
        return if (synced == setOf(id)) null else id
    }

    /** Deletes this server's library for [user]: closes it if open, removes its files and the native token. */
    fun delete(serverId: String, user: String) = synchronized(lifecycle) {
        com.cappielloantonio.tempo.library.sync.SyncScheduler.cancel(App.getContext(), serverId, user)
        if (synchronized(lock) { active == serverId to user }) close()
        val context = App.getContext()
        context?.getDatabasePath(fileName(serverId, user))?.let(::deleteWithCompanions)
        Preferences.clearNativeToken(serverId, user)
    }

    /** Deletes every user's library of [serverId] (the server is deleted, or its address changed). */
    fun deleteServer(serverId: String) = synchronized(lifecycle) {
        if (synchronized(lock) { active?.first == serverId }) close()
        val directory = App.getContext()?.getDatabasePath("x")?.parentFile
        val prefix = "library_${safe(serverId)}_"
        directory?.listFiles { file -> file.name.startsWith(prefix) }?.forEach { it.delete() }
        Preferences.clearNativeTokens(serverId)
    }

    private fun deleteWithCompanions(file: File) {
        for (suffix in listOf("", "-wal", "-shm", "-journal")) File(file.path + suffix).delete()
    }

    /** The open library's files on disk, in bytes. */
    fun sizeBytes(): Long {
        val (pair, context) = synchronized(lock) { active } to App.getContext()
        if (pair == null || context == null) return 0
        val file = context.getDatabasePath(fileName(pair.first, pair.second)) ?: return 0
        return listOf("", "-wal", "-shm").sumOf { File(file.path + it).length() }
    }

    /** Whether a read, write or search is waiting or running: start-up's regenerations wait it out. */
    fun busy(): Boolean = inFlight.get() > 0

    private inline fun counted(on: Executor, crossinline task: () -> Unit) {
        inFlight.incrementAndGet()
        try {
            on.execute {
                try {
                    task()
                } finally {
                    inFlight.decrementAndGet()
                }
            }
        } catch (e: RuntimeException) {
            // Refused (a shut-down executor): it never runs
            inFlight.decrementAndGet()
            throw e
        }
    }

    /** Runs [block] on the open library's database thread; nothing without a library. A failure is logged. */
    fun write(block: (LibraryDatabase) -> Unit) {
        val (current, opened) = synchronized(lock) { generation to db }
        opened ?: return
        counted(lanes.writes) {
            // Not into a library closed meanwhile (an account switch): its file is another account's
            if (!isCurrent(current)) return@counted
            try {
                block(opened)
            } catch (e: Exception) {
                Log.w(TAG, "A local library write failed", e)
                LibraryHealth.report(e)
            }
        }
    }

    private fun isCurrent(current: Long) = synchronized(lock) { current == generation }

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /**
     * Fills the genre rows' song rowids (GenreRowids) once the app has settled, a chunk per write
     * task, each waiting while pages read so it doesn't compete with them for the disk. Not counted
     * as busy: start-up's regenerations don't wait minutes behind it. Stops with the library.
     */
    private fun fillGenreRowids(current: Long, opened: LibraryDatabase) {
        com.cappielloantonio.tempo.smartplaylist.IdleWait(post = { delayMs, task -> mainHandler.postDelayed(task, delayMs) }, busy = { busy() })
            .then(Runnable { genreRowidsStep(current, opened, null) })
    }

    private fun genreRowidsStep(current: Long, opened: LibraryDatabase, after: Long?) {
        if (!isCurrent(current)) return
        if (busy()) {
            mainHandler.postDelayed({ genreRowidsStep(current, opened, after) }, 1_000)
            return
        }
        lanes.writes.execute {
            if (!isCurrent(current)) return@execute
            val next = try {
                val db = opened.openHelper.writableDatabase
                com.cappielloantonio.tempo.library.db.GenreRowids.step(db, after ?: com.cappielloantonio.tempo.library.db.GenreRowids.start(db))
            } catch (e: Exception) {
                // A library closed meanwhile isn't a problem with the file
                if (isCurrent(current)) {
                    Log.w(TAG, "Couldn't fill the genre rows' song rowids", e)
                    LibraryHealth.report(e)
                }
                return@execute
            }
            if (next == null) {
                if (isCurrent(current)) com.cappielloantonio.tempo.search.SearchSql.genreRowids = true
                Log.i(TAG, "The genre rows hold their songs' rowids")
            } else {
                mainHandler.post { genreRowidsStep(current, opened, next) }
            }
        }
    }

    /**
     * Runs [query] on the database thread and answers [onResult] on the main thread; a failure is
     * logged and answers [onFailure] there instead.
     */
    fun <T> read(query: Callable<T>, onResult: Consumer<T>, onFailure: Runnable) {
        // The library when asked: an answer from one that changed meanwhile (an account switch) is
        // another account's, so it answers as a failure (code health LIB-R4)
        val current = synchronized(lock) { generation }
        counted(lanes.reads) {
            // Not run on a library closed meanwhile: Room would open its file again to answer
            if (!isCurrent(current)) {
                lanes.main.execute(onFailure)
                return@counted
            }
            val result = try {
                query.call()
            } catch (e: Exception) {
                Log.w(TAG, "A local library read failed", e)
                LibraryHealth.report(e)
                lanes.main.execute(onFailure)
                return@counted
            }
            lanes.main.execute { if (isCurrent(current)) onResult.accept(result) else onFailure.run() }
        }
    }

    /**
     * Runs [query] on the search thread and answers on the main thread, unless a newer search of
     * the same [lane] has been asked for meanwhile (it then doesn't run, or doesn't answer) or it was
     * cancelled. Lanes keep the search box's suggestions from replacing the page's search. A failed
     * query answers [onFailure] instead, under the same conditions.
     */
    @JvmOverloads
    fun <T> search(query: Callable<T>, onResult: Consumer<T>, lane: String = "search", onFailure: Runnable? = null): Cancellable {
        val latest = latestSearch.computeIfAbsent(lane) { AtomicLong() }
        val id = latest.incrementAndGet()
        val cancelled = AtomicBoolean(false)
        val library = synchronized(lock) { generation }
        fun current() = !cancelled.get() && id == latest.get() && isCurrent(library)
        counted(lanes.searches) {
            if (!current()) return@counted
            val result = try {
                query.call()
            } catch (e: Exception) {
                Log.w(TAG, "A local library search failed", e)
                LibraryHealth.report(e)
                if (onFailure != null) lanes.main.execute { if (current()) onFailure.run() }
                return@counted
            }
            if (!current()) return@counted
            lanes.main.execute { if (current()) onResult.accept(result) }
        }
        return Cancellable { cancelled.set(true) }
    }

    /**
     * Runs [query] on the calling thread, which must be a background one (the generators' lane),
     * counted as a read ([busy]); null if it fails, or if the library changed while it ran (an
     * account switch), so a caller never takes another account's songs.
     */
    fun <T> readNow(query: (LibraryDatabase, Int?) -> T): T? {
        val (current, opened) = synchronized(lock) { generation to db }
        opened ?: return null
        inFlight.incrementAndGet()
        try {
            val result = query(opened, libraryFilter())
            return if (synchronized(lock) { current == generation }) result else null
        } catch (e: Exception) {
            Log.w(TAG, "A local library read failed", e)
            LibraryHealth.report(e)
            return null
        } finally {
            inFlight.decrementAndGet()
        }
    }

    /**
     * Opens [db] (already open: a test's in-memory library) as the library, with [ready] stages
     * ready and set up when all are. With [pretendSetUp], the test seams left besides [install] (LIB-X2).
     */
    @VisibleForTesting
    internal fun open(db: LibraryDatabase, ready: Set<Stage>) {
        close()
        val current = synchronized(lock) {
            active = "test" to "test"
            this.db = db
            this.ready = ready
            soundGenresValue = try {
                db.syncDao().state()?.genreSource == SyncStateRow.GENRE_SOURCE_SOUND
            } catch (e: Exception) {
                false
            }
            setUpValue = Stage.values().all { it in ready }
            ++generation
        }
        com.cappielloantonio.tempo.search.SearchSql.genreRowids = try {
            com.cappielloantonio.tempo.library.db.GenreRowids.indexed(db.openHelper.readableDatabase)
        } catch (e: Exception) {
            // A test's broken library
            false
        }
        reloadLibraries()
        publishSetUp(current, synchronized(lock) { setUpValue })
    }

    /**
     * Stands for a library that has finished a Full Scan, without a file: screen tests that sign in
     * without a library, so Home opens. Call it on the main thread.
     */
    @VisibleForTesting
    internal fun pretendSetUp() {
        synchronized(lock) { setUpValue = true }
        setUpLive.value = true
    }

    companion object {
        private const val TAG = "LocalLibrary"

        private object Production : Lanes {
            override val reads: Executor by lazy { AppExecutors.pool("local-library", 3, Thread.NORM_PRIORITY) }
            override val writes: Executor by lazy { AppExecutors.serial("local-library-write") }
            override val searches: Executor by lazy { AppExecutors.serial("local-library-search") }
            override val main: Executor = Executor { Handler(Looper.getMainLooper()).post(it) }
        }

        /** The app's lanes, for a library built elsewhere (tests) that should run as the app's does. */
        @JvmStatic
        val productionLanes: Lanes get() = Production

        @Volatile
        private var instance: LocalLibrary? = null

        /** The app's library: one for the process. */
        @JvmStatic
        fun get(): LocalLibrary = instance ?: synchronized(this) { instance ?: LocalLibrary(Production).also { instance = it } }

        /** Whether the open library uses sound genres; false with none open. Never makes the library. */
        @JvmStatic
        fun soundGenresNow(): Boolean = instance?.soundGenres() ?: false

        /**
         * Makes [library] the app's, closing the one before; null goes back to a new production one
         * at the next [get]. For tests, as `SmartPlaylistRepository.install` and `LastScan.install`.
         */
        @VisibleForTesting
        @JvmStatic
        fun install(library: LocalLibrary?) {
            val before = synchronized(this) { instance.also { instance = library } }
            if (before !== library) before?.close()
        }

        /** `library_<server>_<user>.db`, each part kept to `[A-Za-z0-9_-]` (see [safe]). */
        @JvmStatic
        fun fileName(serverId: String, user: String): String = "library_${safe(serverId)}_${safe(user)}.db"

        /**
         * [text] with every character outside `[A-Za-z0-9_-]` replaced by `_`, plus a short hash of the
         * exact text whenever something was replaced or it has capitals (file systems may ignore case),
         * so two users never share a file.
         */
        private fun safe(text: String): String {
            val kept = text.replace(Regex("[^A-Za-z0-9_-]"), "_")
            if (kept == text && text.none { it.isUpperCase() }) return text
            val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            return kept + "-" + digest.take(4).joinToString("") { "%02x".format(it) }
        }

        /**
         * Whether two server addresses are the same server: trimmed, without a trailing `/`, scheme and
         * host in lower case; the path as written.
         */
        @JvmStatic
        fun sameAddress(a: String?, b: String?): Boolean = normalise(a) == normalise(b)

        private fun normalise(address: String?): String? {
            val trimmed = address?.trim()?.trimEnd('/') ?: return null
            val url = trimmed.toHttpUrlOrNull() ?: return trimmed
            val port = if (url.port == okhttp3.HttpUrl.defaultPort(url.scheme)) "" else ":${url.port}"
            return "${url.scheme}://${url.host}$port${url.encodedPath.trimEnd('/')}"
        }

        // Scans running now: a count, as two can overlap (a stale account's scan ending, a debug run), and
        // the first to end mustn't say none runs
        private val syncRuns = java.util.concurrent.atomic.AtomicInteger()

        /** Whether a sync is writing the library now: lists then refresh at most every few seconds (LIB-P11). */
        @JvmStatic
        val syncing: Boolean get() = syncRuns.get() > 0

        /** A scan starts writing ([SyncEngine.run]); each start is ended by one [syncEnded]. */
        @JvmStatic
        fun syncStarted() {
            syncRuns.incrementAndGet()
        }

        @JvmStatic
        fun syncEnded() {
            syncRuns.updateAndGet { maxOf(0, it - 1) }
            syncsEnded.incrementAndGet()
        }

        private val syncsEnded = java.util.concurrent.atomic.AtomicInteger()

        /**
         * Moves each time a sync ends, whatever it wrote: a list read once and kept (the artist
         * index) reads again when this has moved since (v1 review VM-6).
         */
        @JvmStatic
        fun contentVersion(): Int = syncsEnded.get()
    }
}
