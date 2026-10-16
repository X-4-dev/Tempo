package com.cappielloantonio.tempo.library.read

import java.text.Normalizer
import java.util.Locale

/** Turns what the user typed into an FTS4 MATCH expression that is never read as FTS syntax. */
object FtsQuery {
    private val word = Regex("[\\p{L}\\p{N}\\p{M}]+")
    private val marks = Regex("\\p{M}+")

    /**
     * Each word of [userText] as a quoted prefix, all of them required (`"miles*" "dav*"`); null
     * when it has no words. The star goes inside the quotes: FTS4 drops a star after a closing
     * quote, so `"dav"*` would only match the whole word.
     */
    @JvmStatic
    fun matchText(userText: String): String? {
        val text = Normalizer.normalize(userText, Normalizer.Form.NFC).lowercase(Locale.ROOT)
        val words = word.findAll(text).map { it.value }.toList()
        if (words.isEmpty()) return null
        return words.joinToString(" ") { "\"$it*\"" }
    }

    /** [text] without accents, lower-cased (for indexing names when the tokenizer can't fold). */
    @JvmStatic
    fun fold(text: String?): String? {
        if (text == null) return null
        return marks.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
    }
}
