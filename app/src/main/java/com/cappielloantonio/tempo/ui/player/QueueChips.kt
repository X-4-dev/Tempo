package com.cappielloantonio.tempo.ui.player

import com.cappielloantonio.tempo.model.QueueSummary

/** What the queue page's chip row shows: one chip per queue, in the list's order, the current one checked. */
object QueueChips {
    data class Chip(val id: String, val label: String, val pinned: Boolean, val checked: Boolean)

    @JvmStatic
    fun chips(queues: List<QueueSummary>, currentId: String?, label: (String, Int) -> String): List<Chip> =
        queues.map { Chip(it.info.id, label(it.info.name, it.songCount), it.info.pinned, it.info.id == currentId) }

    /** No queues, no row. */
    @JvmStatic
    fun showRow(queues: List<QueueSummary>): Boolean = queues.isNotEmpty()
}
