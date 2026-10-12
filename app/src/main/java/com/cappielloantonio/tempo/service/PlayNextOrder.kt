package com.cappielloantonio.tempo.service

/**
 * The shuffle-order arithmetic behind "Play next" under shuffle (Tempus #910), kept apart from
 * the player so it can be unit tested.
 */
object PlayNextOrder {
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
