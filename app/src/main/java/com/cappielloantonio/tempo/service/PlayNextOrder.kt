package com.cappielloantonio.tempo.service

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline

/**
 * The shuffle-order arithmetic behind "Play next" under shuffle (Tempus #910), kept apart from
 * the player so it can be unit tested.
 */
object PlayNextOrder {
    /**
     * How long a request waits for its insert. The app sends the insert right after the request, so
     * it lands within moments; one not seen by then never will (the queue was cleared or changed
     * under it), and waiting on held every later request behind it.
     */
    const val REQUEST_TIMEOUT_MS = 10_000L

    /** Whether a request received at [receivedAtMs] has waited past [REQUEST_TIMEOUT_MS] by [nowMs]. */
    fun isExpired(receivedAtMs: Long, nowMs: Long): Boolean = nowMs - receivedAtMs > REQUEST_TIMEOUT_MS

    /** Every item's timeline index, in shuffled play order. */
    fun playOrder(timeline: Timeline): List<Int> {
        val order = ArrayList<Int>(timeline.windowCount)
        var window = timeline.getFirstWindowIndex(true)
        while (window != C.INDEX_UNSET) {
            order.add(window)
            window = timeline.getNextWindowIndex(window, Player.REPEAT_MODE_OFF, true)
        }
        return order
    }

    /**
     * [playOrder] lists every item's timeline index in shuffled play order, including the [count]
     * items just inserted on the timeline at [insertPos]. Returns the play order with those items
     * taken out and put back, in timeline order, right after [current]; null if [current] is one
     * of the inserted items or missing.
     */
    fun splice(playOrder: List<Int>, current: Int, insertPos: Int, count: Int): IntArray? {
        val inserted = insertPos until insertPos + count
        val base = playOrder.filter { it !in inserted }.toMutableList()
        val currentPos = base.indexOf(current)
        if (currentPos < 0) return null

        base.addAll(currentPos + 1, inserted.toList())
        return base.toIntArray()
    }
}
