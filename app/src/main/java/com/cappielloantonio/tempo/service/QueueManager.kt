package com.cappielloantonio.tempo.service

import com.cappielloantonio.tempo.model.QueueInfo
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.repository.QueueRepository
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.util.Preferences
import java.util.UUID

/**
 * The play queue rules: which queue a play starts or reuses, the cap, deleting, which queue is
 * current, and generator queues. Every method blocks; `MediaManager` calls them on its background
 * executor, the only place the current queue changes.
 */
class QueueManager(
    private val store: Store,
    private val prefs: Prefs,
    private val clock: () -> Long,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    interface Store {
        fun all(): List<QueueInfo>
        fun get(id: String): QueueInfo?
        fun findBySource(type: String, id: String): QueueInfo?
        fun insert(queue: QueueInfo)
        fun update(queue: QueueInfo)
        fun delete(id: String)
        fun deleteAll()
        fun replaceSongs(id: String, songs: @JvmSuppressWildcards List<Child>)
        fun hasSong(id: String, songId: String): Boolean
        fun evictable(currentId: String): QueueInfo?
        fun countCapped(): Int
    }

    interface Prefs {
        var currentQueueId: String?
        val cap: Int
        val defaultShuffle: Boolean
        val defaultRepeatMode: Int
    }

    object PreferencesPrefs : Prefs {
        override var currentQueueId: String?
            get() = Preferences.getCurrentQueueId()
            set(value) = QueueRepository.setCurrentQueueId(value)
        override val cap: Int get() = Preferences.getQueueCap()
        override val defaultShuffle: Boolean get() = Preferences.isShuffleModeEnabled()
        override val defaultRepeatMode: Int get() = Preferences.getRepeatMode()
    }

    data class Started(val queue: QueueInfo, val reused: Boolean)

    data class Deleted(val wasCurrent: Boolean, val next: QueueInfo?)

    fun all(): List<QueueInfo> = store.all()

    /** Starts playback from [source]: its queue, reused or new, holds [songs] and becomes current. */
    fun start(source: QueueSource, songs: List<Child>): Started = prepareStart(source).also { commitStart(it, songs) }

    /**
     * The first half of [start], reads only: picks the queue (reused or new, with its fields set as
     * [start] leaves them) and makes it current, so the player can be given the songs before they
     * are stored. [commitStart] stores it; nothing else may run on the queue thread in between.
     */
    fun prepareStart(source: QueueSource): Started {
        val existing = forSource(source)
        val queue: QueueInfo
        if (existing != null) {
            queue = existing
            if (!queue.renamed) queue.name = source.name
            queue.shuffleOrder = null
            queue.currentSongId = null
            queue.positionMs = 0
            queue.contentsVersion += 1
        } else {
            queue = newQueue(source)
        }
        queue.lastUsed = clock()
        prefs.currentQueueId = queue.id
        return Started(queue, existing != null)
    }

    /** The second half of [start]: stores the queue [prepareStart] picked, with [songs], and applies the cap. */
    fun commitStart(started: Started, songs: List<Child>) {
        val queue = started.queue
        if (started.reused) store.update(queue) else store.insert(queue)
        store.replaceSongs(queue.id, songs)
        applyCap(queue.id)
    }

    /**
     * Writes a generator's new list into its queue (made if missing): first song, position 0, no
     * stored order, modes kept. It doesn't become current, and generator queues don't count
     * towards the cap.
     */
    fun regenerate(source: QueueSource, songs: List<Child>): QueueInfo {
        require(source.type == QueueSource.Type.GENERATOR) { "only a generator regenerates" }
        require(songs.isNotEmpty()) { "a generated queue has songs" }
        val existing = forSource(source)
        val queue = existing ?: newQueue(source)
        if (!queue.renamed) queue.name = source.name
        queue.currentSongId = songs[0].id
        queue.positionMs = 0
        queue.shuffleOrder = null
        queue.contentsVersion += 1
        queue.lastUsed = clock()
        if (existing != null) store.update(queue) else store.insert(queue)
        store.replaceSongs(queue.id, songs)
        return queue
    }

    fun forSource(source: QueueSource): QueueInfo? = source.id?.let { store.findBySource(source.type.name, it) }

    /** The source's queue, if any, takes the source's name unless it was renamed by hand. */
    fun renameFromSource(source: QueueSource) {
        val queue = forSource(source) ?: return
        if (queue.renamed || queue.name == source.name) return
        queue.name = source.name
        store.update(queue)
    }

    /** The current queue; a missing one falls back to the most recently used. Null when unset. */
    fun current(): QueueInfo? {
        val id = prefs.currentQueueId ?: return null
        store.get(id)?.let { return it }
        val fallback = store.all().maxByOrNull { it.lastUsed }
        prefs.currentQueueId = fallback?.id
        return fallback
    }

    /** The current queue, or a new empty MANUAL one made current (Add or Play next with none). */
    fun ensureCurrent(manualName: String): QueueInfo {
        current()?.let { return it }
        val queue = newQueue(QueueSource(QueueSource.Type.MANUAL, null, manualName))
        queue.lastUsed = clock()
        store.insert(queue)
        prefs.currentQueueId = queue.id
        applyCap(queue.id)
        return queue
    }

    /**
     * Stores where queue [id] was left. Ignored for a queue that is gone, a song it doesn't hold
     * (a late track change), or songs a regeneration has since replaced.
     */
    fun saveState(id: String, state: QueueState) {
        val queue = store.get(id) ?: return
        if (state.contentsVersion != queue.contentsVersion) return
        val song = state.currentSongId ?: return
        if (!store.hasSong(id, song)) return
        val now = clock()
        // Several player events report the same state; each write re-runs every queue summary observer
        val unchanged = queue.currentSongId == song && queue.positionMs == state.positionMs &&
            queue.shuffle == state.shuffle && queue.repeatMode == state.repeatMode && queue.shuffleOrder == state.shuffleOrder
        if (unchanged && now - queue.lastUsed < MINUTE_MS) return
        queue.currentSongId = song
        queue.positionMs = state.positionMs
        queue.shuffle = state.shuffle
        queue.repeatMode = state.repeatMode
        queue.shuffleOrder = state.shuffleOrder
        if (now - queue.lastUsed >= MINUTE_MS) queue.lastUsed = now
        store.update(queue)
    }

    fun makeCurrent(id: String): QueueInfo? {
        val queue = store.get(id) ?: return null
        queue.lastUsed = clock()
        store.update(queue)
        prefs.currentQueueId = id
        return queue
    }

    fun delete(id: String): Deleted {
        val wasCurrent = prefs.currentQueueId == id
        store.delete(id)
        if (!wasCurrent) return Deleted(false, null)
        val next = store.all().maxByOrNull { it.lastUsed }
        prefs.currentQueueId = next?.id
        return Deleted(true, next)
    }

    /** Every other queue, pinned and generator queues too. */
    fun deleteAllExcept(id: String) {
        store.all().filter { it.id != id }.forEach { store.delete(it.id) }
    }

    /** Every queue, the current one too; none is current after. */
    fun deleteAll() {
        store.deleteAll()
        prefs.currentQueueId = null
    }

    fun clearCurrent() {
        prefs.currentQueueId = null
    }

    fun rename(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val queue = store.get(id) ?: return
        queue.name = trimmed
        queue.renamed = true
        store.update(queue)
    }

    fun setPinned(id: String, pinned: Boolean) {
        val queue = store.get(id) ?: return
        queue.pinned = pinned
        store.update(queue)
    }

    // A new queue takes the outgoing current queue's modes, or the global prefs without one
    private fun newQueue(source: QueueSource): QueueInfo {
        val modes = current()
        return QueueInfo(newId()).apply {
            name = source.name
            sourceType = source.type.name
            sourceId = source.id
            created = clock()
            shuffle = modes?.shuffle ?: prefs.defaultShuffle
            repeatMode = modes?.repeatMode ?: prefs.defaultRepeatMode
        }
    }

    private fun applyCap(keepId: String) {
        while (store.countCapped() > prefs.cap) {
            val victim = store.evictable(keepId) ?: break
            store.delete(victim.id)
        }
    }

    private companion object {
        const val MINUTE_MS = 60_000L
    }
}
