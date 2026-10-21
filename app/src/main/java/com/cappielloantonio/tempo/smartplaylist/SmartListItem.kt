package com.cappielloantonio.tempo.smartplaylist

import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import com.cappielloantonio.tempo.model.GeneratorRow
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.model.QueueSummary

/** A row of the Smart playlists section and page: a generator on this device, or a Navidrome smart playlist (view-only). */
sealed class SmartListItem {
    /** [queue] is the generator's queue (null before it first generated). */
    data class Gen(val row: GeneratorRow, val queue: QueueSummary?, val waiting: Boolean) : SmartListItem() {
        val songCount: Int? get() = queue?.songCount
    }

    data class Server(val row: SmartPlaylistRow) : SmartListItem()
}

object SmartLists {
    /** What the section shows: the rows, and whether Navidrome's list failed to load. */
    class Shown(val items: List<SmartListItem>, val serverFailed: Boolean)

    /** Generators by name, then Navidrome smart playlists by name (spec §10.2). [server] null: it didn't load. */
    @JvmStatic
    fun merge(generators: List<GeneratorRow>, queues: Map<Long, QueueSummary>, server: List<SmartPlaylistRow>?): List<SmartListItem> =
        generators.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it: GeneratorRow -> it.name }.thenBy { it.id })
            .map { SmartListItem.Gen(it, queues[it.id], it.waiting) } +
            server.orEmpty().sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it: SmartPlaylistRow -> it.name }).map { SmartListItem.Server(it) }

    /** Each generator's queue, by generator id. */
    @JvmStatic
    fun generatorQueues(queues: List<QueueSummary>): Map<Long, QueueSummary> =
        queues.filter { it.info.sourceType == QueueSource.Type.GENERATOR.name }
            .mapNotNull { q -> q.info.sourceId?.toLongOrNull()?.let { it to q } }
            .toMap()

    /** The three lists together; Navidrome's while it loads counts as empty. */
    @JvmStatic
    fun live(
        generators: LiveData<List<GeneratorRow>>,
        queues: LiveData<List<QueueSummary>>,
        server: LiveData<List<SmartPlaylistRow>?>,
    ): LiveData<Shown> {
        val shown = MediatorLiveData<Shown>()
        fun update() {
            val serverRows = server.value
            val failed = serverRows == null && server.isInitialized
            shown.value = Shown(merge(generators.value.orEmpty(), generatorQueues(queues.value.orEmpty()), serverRows), failed)
        }
        shown.addSource(generators) { update() }
        shown.addSource(queues) { update() }
        shown.addSource(server) { update() }
        return shown
    }
}
