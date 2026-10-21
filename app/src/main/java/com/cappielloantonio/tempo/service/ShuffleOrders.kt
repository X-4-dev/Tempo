package com.cappielloantonio.tempo.service

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline

/** A queue's play order: read from the player's timeline, stored as text, checked before it goes back. */
object ShuffleOrders {
    /** The timeline indices in play order, or null unless the walk visits every window exactly once. */
    @JvmStatic
    fun playOrder(timeline: Timeline): IntArray? {
        val count = timeline.windowCount
        val order = ArrayList<Int>(count)
        var w = timeline.getFirstWindowIndex(true)
        while (w != C.INDEX_UNSET && order.size < count) {
            order.add(w)
            w = timeline.getNextWindowIndex(w, Player.REPEAT_MODE_OFF, true)
        }
        val array = order.toIntArray()
        return array.takeIf { isValid(it, count) }
    }

    @JvmStatic
    fun encode(order: IntArray): String = order.joinToString(",")

    /** Whether [order] is a permutation of `0 until count`. */
    @JvmStatic
    fun isValid(order: IntArray, count: Int): Boolean {
        if (order.size != count) return false
        val seen = BooleanArray(count)
        for (i in order) {
            if (i !in 0 until count || seen[i]) return false
            seen[i] = true
        }
        return true
    }

    /** The stored order, or null when there is none or it doesn't fit [count] songs. */
    @JvmStatic
    fun decode(text: String?, count: Int): IntArray? {
        if (text == null) return null
        if (text.isEmpty()) return if (count == 0) IntArray(0) else null
        val order = text.split(',').map { it.trim().toIntOrNull() ?: return null }.toIntArray()
        return order.takeIf { isValid(it, count) }
    }
}
