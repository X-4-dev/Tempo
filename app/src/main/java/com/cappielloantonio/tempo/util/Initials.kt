package com.cappielloantonio.tempo.util

import java.util.Locale

/** Initials for an avatar without a photo: the first letter or digit of the first two words, or "#". */
object Initials {
    private val WORD = Regex("[\\p{L}\\p{N}]+")

    @JvmStatic
    fun of(name: String?): String {
        val initials = WORD.findAll(name.orEmpty()).take(2).joinToString("") { it.value.substring(0, 1) }
        return if (initials.isEmpty()) "#" else initials.uppercase(Locale.ROOT)
    }
}
