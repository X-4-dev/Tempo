package com.cappielloantonio.tempo.smartplaylist

import com.cappielloantonio.tempo.util.AppExecutors
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.model.GeneratorRow
import com.cappielloantonio.tempo.model.QueueInfo
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.util.Preferences
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.function.Consumer

/**
 * Generates a generator's songs into its queue (spec §11.2–§11.5). What a finished generation does
 * depends on the state then, not when it was asked: it never rewrites the current queue without the
 * user's say-so ([run]'s `confirmed`), and it starts playback only if nothing else was started since
 * it was asked for. Every method blocks; [later] runs them on the generators' own thread.
 */
class GeneratorRunner(
    private val store: Store,
    private val songs: (RulesForm) -> List<Child>?,
    private val queues: Queues,
    private val login: () -> String?,
    private val clock: () -> Long,
    private val isLibraryReady: () -> Boolean,
    private val notify: (Notice) -> Unit,
    private val executor: Executor = generatorsThread,
    /** Runs start-up's next regeneration once the app has settled ([IdleWait]). */
    private val whenIdle: (Runnable) -> Unit = { it.run() },
) {
    /** When the job running now was asked for (set by [later]); null for a direct call. */
    private var jobAskedAt: Long? = null

    enum class Trigger { PLAY, SHUFFLE, REGENERATE, SAVED_NEW, SAVED_EDIT, START_UP, LIBRARY_READY }

    enum class Notice { NO_SONGS, WAITING, QUEUE_BUSY, READ_FAILED }

    /** The generators of the signed-in login ([GeneratorStore]). */
    interface Store {
        fun get(id: Long): GeneratorRow?
        fun all(): List<GeneratorRow>
        fun markGenerated(id: Long, atMs: Long)
        fun setWaiting(id: Long, waiting: Boolean)
        fun delete(id: Long)
    }

    /** The play queues, as the runner needs them. [lastStartedAt] is on [clock]'s time. */
    interface Queues {
        fun current(): QueueInfo?
        fun forGenerator(id: Long): QueueInfo?
        fun regenerate(source: QueueSource, songs: List<Child>): QueueInfo
        fun lastStartedAt(): Long
        fun start(queueId: String, shuffle: Boolean)
    }

    /**
     * Generates generator [id] for [trigger]. [confirmed]: the user answered "Replace" to the
     * playing-queue prompt, asked before calling (§11.4).
     */
    @JvmOverloads
    fun run(generatorId: Long, trigger: Trigger, confirmed: Boolean = false) {
        // A job that waited in line behind other generations was asked for when it was queued
        val askedAt = jobAskedAt ?: clock()
        val who = login()
        store.get(generatorId) ?: return
        val wasCurrent = isCurrent(generatorId)

        if (!isLibraryReady()) {
            store.setWaiting(generatorId, true)
            if (trigger in ASKED_BY_THE_USER) notify(Notice.WAITING)
            return
        }

        val form = RulesReader.readGenerator(store.get(generatorId)?.rules ?: return)
        val found = songs(form)
        if (found == null) {
            // The library couldn't be read (LibraryHealth has the error); null from an account change says nothing
            if (trigger in ASKED_BY_THE_USER && login() == who) notify(Notice.READ_FAILED)
            return
        }
        if (found.isEmpty()) {
            store.setWaiting(generatorId, false)
            if (trigger in ASKED_BY_THE_USER) notify(Notice.NO_SONGS)
            return
        }

        // The state now, not when it was asked
        val generator = store.get(generatorId) ?: return
        if (login() != who) return
        if (isCurrent(generatorId) && !confirmed) {
            if (trigger == Trigger.REGENERATE || trigger == Trigger.SAVED_EDIT) notify(Notice.QUEUE_BUSY)
            return
        }

        val queue = queues.regenerate(QueueSource(QueueSource.Type.GENERATOR, generatorId.toString(), generator.name), found)
        store.markGenerated(generatorId, clock())
        store.setWaiting(generatorId, false)

        val wantsPlay = trigger in STARTS_PLAYBACK ||
            ((trigger == Trigger.REGENERATE || trigger == Trigger.SAVED_EDIT) && confirmed && wasCurrent)
        if (wantsPlay && queues.lastStartedAt() <= askedAt) queues.start(queue.id, trigger == Trigger.SHUFFLE)
    }

    /** Tap or Play (or Shuffle): a generator with a queue switches to it, without reading the library (§10.3). */
    fun playOrGenerate(generatorId: Long, shuffle: Boolean) {
        val queue = queues.forGenerator(generatorId)
        if (queue != null) queues.start(queue.id, shuffle)
        else run(generatorId, if (shuffle) Trigger.SHUFFLE else Trigger.PLAY)
    }

    /**
     * At start-up: every generator whose refresh is due and that already has a queue, one at a time
     * (§11.2), each once the app has settled and as its own job, so a tap doesn't wait for them all.
     * Only those whose rules [which] accepts (StartUpWork runs the ones that read listening data after
     * the listening check).
     */
    @JvmOverloads
    fun startUp(which: (RulesForm) -> Boolean = { true }) {
        val now = clock()
        startUpNext(store.all().filter { isDue(it, now) && queues.forGenerator(it.id) != null && which(RulesReader.readGenerator(it.rules)) }.map { it.id })
    }

    private fun startUpNext(due: List<Long>) {
        if (due.isEmpty()) return
        whenIdle(Runnable {
            later { runner ->
                try {
                    runner.run(due[0], Trigger.START_UP)
                } finally {
                    runner.startUpNext(due.drop(1))
                }
            }
        })
    }

    /** The library finished syncing: generations that waited for it run now, without starting playback (§11.5). */
    fun libraryReady() {
        store.all().filter { it.waiting }.forEach { run(it.id, Trigger.LIBRARY_READY) }
    }

    /**
     * Deletes generator [generatorId] and returns its queue, if it has one, for the caller to delete.
     * Run through [later], it comes after any generation of it already in line, so none can make its
     * queue afterwards.
     */
    fun delete(generatorId: Long): QueueInfo? {
        store.get(generatorId) ?: return null
        store.delete(generatorId)
        return queues.forGenerator(generatorId)
    }

    private fun isCurrent(generatorId: Long): Boolean {
        val queue = queues.forGenerator(generatorId) ?: return false
        return queues.current()?.id == queue.id
    }

    private fun isDue(row: GeneratorRow, now: Long): Boolean = when (GeneratorRefresh.of(row.refresh)) {
        GeneratorRefresh.ASK -> false
        GeneratorRefresh.START -> true
        GeneratorRefresh.DAILY -> now - row.generatedAt >= DAY_MS
        GeneratorRefresh.WEEKLY -> now - row.generatedAt >= 7 * DAY_MS
    }

    /** Runs [work] on the generators' thread; a failure is logged. */
    fun later(work: Consumer<GeneratorRunner>) {
        val askedAt = clock()
        executor.execute {
            jobAskedAt = askedAt
            try {
                work.accept(this)
            } catch (e: Exception) {
                Log.w(TAG, "A generation failed", e)
            } finally {
                jobAskedAt = null
            }
        }
    }

    companion object {
        private const val TAG = "GeneratorRunner"
        private const val DAY_MS = 86_400_000L
        private val ASKED_BY_THE_USER = setOf(Trigger.PLAY, Trigger.SHUFFLE, Trigger.REGENERATE, Trigger.SAVED_NEW, Trigger.SAVED_EDIT)
        private val STARTS_PLAYBACK = setOf(Trigger.PLAY, Trigger.SHUFFLE, Trigger.SAVED_NEW)

        private val generatorsThread: Executor = AppExecutors.serial("generators")

        private var instance: GeneratorRunner? = null

        @JvmStatic
        @Synchronized
        fun get(): GeneratorRunner = instance ?: GeneratorRunner(
            store = StoreOfLogin,
            // Through the library: counted as a read, and dropped if the account changed meanwhile
            songs = { form -> LocalLibrary.get().readNow { db, lib -> Generator.songs(db, form, lib, System.currentTimeMillis()) } },
            queues = PlayerQueues,
            login = { Preferences.getServerId()?.let { server -> Preferences.getUser()?.let { "$server/$it" } } },
            clock = { System.currentTimeMillis() },
            isLibraryReady = { LocalLibrary.get().isReady(Stage.SONGS) },
            notify = { notice ->
                val text = when (notice) {
                    Notice.NO_SONGS -> R.string.generator_no_songs
                    Notice.WAITING -> R.string.generator_waiting
                    Notice.QUEUE_BUSY -> R.string.generator_queue_busy
                    Notice.READ_FAILED -> R.string.generator_read_failed
                }
                Handler(Looper.getMainLooper()).post { Toast.makeText(App.getContext(), text, Toast.LENGTH_LONG).show() }
            },
            whenIdle = IdleWait(
                post = { delayMs, task -> Handler(Looper.getMainLooper()).postDelayed(task, delayMs) },
                busy = { LocalLibrary.get().busy() },
            )::then,
        ).also { instance = it }

        private object StoreOfLogin : Store {
            override fun get(id: Long) = GeneratorStore.get().get(id)
            override fun all() = GeneratorStore.get().all()
            override fun markGenerated(id: Long, atMs: Long) = GeneratorStore.get().markGenerated(id, atMs)
            override fun setWaiting(id: Long, waiting: Boolean) = GeneratorStore.get().setWaiting(id, waiting)
            override fun delete(id: Long) = GeneratorStore.get().delete(id)
        }

        /** The real queues: QueueManager on MediaManager's queue thread, playback through the open activity's browser or one of its own. */
        private object PlayerQueues : Queues {
            override fun current(): QueueInfo? = MediaManager.onQueueThread { MediaManager.getQueueManager().current() }

            override fun forGenerator(id: Long): QueueInfo? =
                MediaManager.onQueueThread { MediaManager.getQueueManager().forSource(QueueSource(QueueSource.Type.GENERATOR, id.toString(), "")) }

            override fun regenerate(source: QueueSource, songs: List<Child>): QueueInfo =
                MediaManager.onQueueThread { MediaManager.getQueueManager().regenerate(source, songs) }

            // MediaManager times starts on the elapsed-realtime clock; the runner's clock is the wall clock
            override fun lastStartedAt(): Long = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - MediaManager.lastStartedAt())

            override fun start(queueId: String, shuffle: Boolean) = MediaManager.startGeneratorQueue(App.getContext(), queueId, shuffle)
        }
    }
}
