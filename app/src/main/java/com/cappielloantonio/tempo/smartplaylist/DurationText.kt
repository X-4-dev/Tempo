package com.cappielloantonio.tempo.smartplaylist

import com.cappielloantonio.tempo.util.Durations

/** The Length field's text: m:ss (or whole minutes) in, seconds out. */
object DurationText {
    private val MINUTES_SECONDS = Regex("""(\d+):([0-5]\d)""")
    private val MINUTES = Regex("""\d+""")

    /** Seconds, or null for text that isn't a length. */
    @JvmStatic
    fun parse(text: String): Long? {
        val trimmed = text.trim()
        MINUTES_SECONDS.matchEntire(trimmed)?.let { return (minutes(it.groupValues[1]) ?: return null) * 60 + it.groupValues[2].toLong() }
        if (MINUTES.matches(trimmed)) return minutes(trimmed)?.times(60)
        return null
    }

    // The field takes any number of digits: more than a Long holds threw, and closed the builder with it
    private fun minutes(digits: String): Long? = digits.toLongOrNull()?.takeIf { it <= MAX_MINUTES }

    /** A hundred years of minutes: far past any song, and its seconds fit a Long many times over. */
    private const val MAX_MINUTES = 100L * 366 * 24 * 60

    @JvmStatic
    fun format(seconds: Long): String = Durations.minutesSeconds(seconds)
}
