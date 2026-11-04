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
        MINUTES_SECONDS.matchEntire(trimmed)?.let { return it.groupValues[1].toLong() * 60 + it.groupValues[2].toLong() }
        if (MINUTES.matches(trimmed)) return trimmed.toLong() * 60
        return null
    }

    @JvmStatic
    fun format(seconds: Long): String = Durations.minutesSeconds(seconds)
}
