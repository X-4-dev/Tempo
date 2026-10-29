package com.cappielloantonio.tempo.library.read

import java.text.Normalizer
import java.util.Locale

/** Turns what the user typed into an FTS4 MATCH expression that is never read as FTS syntax. */
object FtsQuery {
    private val word = Regex("[\\p{L}\\p{N}\\p{M}]+")
    private val marks = Regex("\\p{M}+")

    // The contractions, by the word before the apostrophe and the ending after it. Known ones only:
    // splitting every "s" or "nt" word ("miles", "want") would add a phrase read of the large "s"
    // and "t" lists to most searches
    private val pronouns = setOf("i", "you", "we", "they", "he", "she", "it", "who", "that", "there", "what", "here", "let", "would", "could", "should")
    private val negatives = setOf("don", "can", "won", "isn", "aren", "wasn", "weren", "didn", "doesn", "hasn", "haven", "hadn", "couldn", "wouldn", "shouldn", "ain", "mustn", "needn")
    private val contractions = listOf("s", "re", "ll", "ve", "d", "m")

    /**
     * Each word of [userText] as a quoted prefix, all of them required (`"miles*" "dav*"`); null
     * when it has no words. The star goes inside the quotes: FTS4 drops a star after a closing
     * quote, so `"dav"*` would only match the whole word.
     *
     * The index splits a word at an apostrophe ("Don't" is `don` and `t`), the server's search drops
     * it ("dont"): a word typed without one also matches where it would split, `("dont*" OR "don t")`.
     * The parentheses group under SQLite's enhanced query syntax; the standard one ignores them, and
     * there OR binds tighter than the words' AND anyway.
     */
    @JvmStatic
    fun matchText(userText: String): String? {
        val words = words(userText)
        if (words.isEmpty()) return null
        return words.joinToString(" ") { term(it) }
    }

    private fun term(word: String): String {
        val splits = apostropheSplits(word)
        if (splits.isEmpty()) return "\"$word*\""
        return "(" + (listOf("\"$word*\"") + splits.map { "\"$it\"" }).joinToString(" OR ") + ")"
    }

    /** Where [word] could have had an apostrophe: "dont" → "don t", "its" → "it s", "youre" → "you re". */
    internal fun apostropheSplits(word: String): List<String> {
        val splits = mutableListOf<String>()
        if (word.endsWith("t") && word.dropLast(1) in negatives) splits += word.dropLast(1) + " t"
        for (ending in contractions) {
            val stem = word.removeSuffix(ending)
            if (stem != word && stem in pronouns) splits += "$stem $ending"
        }
        return splits
    }

    // Contractions typed without their apostrophe that are no word of their own, or a rare one ("cant";
    // "its", "well" and "were" are left as typed)
    private val unambiguous = negatives.map { it + "t" }.toSet() +
        setOf("im", "ive", "youre", "youve", "theyre", "theyve", "weve", "thats", "whats", "lets", "theres", "hes", "shes")

    /**
     * [userText], lower-cased, with the apostrophe put back into the contractions that can only be
     * one ("dont stop" → "don't stop"): the text that titles start with, for the best-match order.
     */
    @JvmStatic
    fun withApostrophes(userText: String): String =
        userText.lowercase(Locale.ROOT).split(' ').joinToString(" ") { word ->
            if (word !in unambiguous) word
            else apostropheSplits(word).firstOrNull()?.let { val (stem, ending) = it.split(' '); "$stem'$ending" } ?: word
        }

    // [userText]'s words, lower-cased
    private fun words(userText: String): List<String> {
        val text = Normalizer.normalize(userText, Normalizer.Form.NFC).lowercase(Locale.ROOT)
        return word.findAll(text).map { it.value }.toList()
    }

    /** [text] without accents, lower-cased (for indexing names when the tokenizer can't fold). */
    @JvmStatic
    fun fold(text: String?): String? {
        if (text == null) return null
        return marks.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
    }
}
