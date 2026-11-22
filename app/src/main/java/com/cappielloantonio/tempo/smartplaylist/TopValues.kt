package com.cappielloantonio.tempo.smartplaylist

import java.util.Locale

/**
 * A long chip list shortened (spec 2026-11-22 G4: 48 moods): the [SHOWN] most common, then a More
 * chip that shows the rest. A chosen value is always shown, even below the top.
 */
object TopValues {
    const val SHOWN = 12

    /** [chips] to show, in [byCount]'s order; [more]: whether a More chip goes after them. */
    data class Shown(val chips: List<String>, val more: Boolean)

    /** [byCount]: the values, most common first; [chosen] compared without case. */
    @JvmStatic
    fun split(byCount: List<String>, chosen: Set<String>, expanded: Boolean): Shown {
        if (expanded || byCount.size <= SHOWN) return Shown(byCount, false)
        val picked = chosen.map { it.lowercase(Locale.ROOT) }.toSet()
        val chips = byCount.filterIndexed { i, value -> i < SHOWN || value.lowercase(Locale.ROOT) in picked }
        return Shown(chips, true)
    }
}
