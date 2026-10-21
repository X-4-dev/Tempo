package com.cappielloantonio.tempo.ui.player

import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.model.QueueSummary

/** What the queue page's chip row shows: one chip per queue, in the list's order, the current one checked. */
object QueueChips {
    /** [generator]: a smart playlist generator's queue, marked with ✦. */
    data class Chip(val id: String, val label: String, val pinned: Boolean, val checked: Boolean, val generator: Boolean = false)

    @JvmStatic
    fun chips(queues: List<QueueSummary>, currentId: String?, label: (String, Int) -> String): List<Chip> =
        queues.map {
            Chip(it.info.id, label(it.info.name, it.songCount), it.info.pinned, it.info.id == currentId,
                it.info.sourceType == QueueSource.Type.GENERATOR.name)
        }

    /** No queues, no row. */
    @JvmStatic
    fun showRow(queues: List<QueueSummary>): Boolean = queues.isNotEmpty()
}
