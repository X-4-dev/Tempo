package com.cappielloantonio.tempo.util

/**
 * The song ids to save for a playlist edited while some of its songs were hidden (not synced,
 * plan deviation 22). The editor saves by replacing the whole playlist, so hidden songs must be
 * sent back too, each in its place among its neighbours.
 */
object PlaylistOrder {
    /**
     * Walks [full]'s slots in order: a slot in [hidden] (indexes into [full]) keeps its song, any
     * other slot takes the next of [shownInNewOrder] (or nothing once they run out); shown songs
     * left over go at the end. Hidden songs are never dropped.
     */
    @JvmStatic
    fun merge(full: List<String>, hidden: Set<Int>, shownInNewOrder: List<String>): List<String> {
        val shown = shownInNewOrder.iterator()
        val merged = ArrayList<String>(full.size)
        for (slot in full.indices) {
            if (slot in hidden) merged += full[slot]
            else if (shown.hasNext()) merged += shown.next()
        }
        shown.forEachRemaining { merged += it }
        return merged
    }
}
