package com.cappielloantonio.tempo.library.read

import java.text.Normalizer
import java.util.Locale

/** Turns what the user typed into an FTS4 MATCH expression that is never read as FTS syntax. */
object FtsQuery {
    private val word = Regex("[\\p{L}\\p{N}\\p{M}]+")
    private val marks = Regex("\\p{M}+")

    // The contractions, by the ending after the apostrophe and the words that take it. Known ones only:
    // splitting every "s" or "nt" word ("miles", "want") would add a phrase read of the large "s"
    // and "t" lists to most searches, and a stem taking any ending split "here" as "he 're"
    private val negatives = setOf("don", "can", "won", "isn", "aren", "wasn", "weren", "didn", "doesn", "hasn", "haven", "hadn", "couldn", "wouldn", "shouldn", "ain", "mustn", "needn")
    private val contractions = mapOf(
        "s" to setOf("it", "he", "she", "that", "what", "there", "here", "who", "let"),
        "re" to setOf("you", "we", "they", "who", "what", "there"),
        "ll" to setOf("i", "you", "he", "she", "it", "we", "they", "who", "that", "there", "what"),
        "ve" to setOf("i", "you", "we", "they", "who", "what", "would", "could", "should"),
        "d" to setOf("i", "you", "he", "she", "it", "we", "they", "who", "that", "there", "what"),
        "m" to setOf("i"),
    )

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
        for ((ending, stems) in contractions) {
            val stem = word.removeSuffix(ending)
            if (stem != word && stem in stems) splits += "$stem $ending"
        }
        return splits
    }

    // Contractions typed without their apostrophe that are no word of their own, or a rare one ("cant";
    // "its", "well" and "were" are left as typed)
    private val unambiguous = negatives.map { it + "t" }.toSet() +
        setOf("im", "ive", "youre", "youve", "theyre", "theyve", "weve", "thats", "whats", "lets", "theres", "hes", "shes")

    private val letters = Regex("\\p{L}+")

    /**
     * [userText] with the apostrophe put back into the contractions that can only be one ("dont stop"
     * → "don't stop", wherever they stand: "dont, stop" too): the text that titles start with, for the
     * best-match order. Everything else stays as typed, case included: its callers fold it.
     */
    @JvmStatic
    fun withApostrophes(userText: String): String =
        letters.replace(userText) { typed ->
            val word = typed.value.lowercase(Locale.ROOT)
            if (word !in unambiguous) typed.value
            else apostropheSplits(word).firstOrNull()?.let { val (stem, ending) = it.split(' '); "$stem'$ending" } ?: typed.value
        }

    // [userText]'s words, folded as the word index's columns are (LIB-1)
    private fun words(userText: String): List<String> = word.findAll(fold(userText).orEmpty()).map { it.value }.toList()

    /**
     * [text] without accents, lower-cased: what the word index holds (`song.search_title` and the
     * other `search_` columns) and what is looked up in it. SQLite's unicode61 tokenizer folds the
     * accents of Latin letters only, so Greek "Αγάπη" stayed "αγάπη" and missed a typed "αγαπη" (LIB-1).
     * Plain ASCII (most names) only needs the lower case.
     */
    @JvmStatic
    fun fold(text: String?): String? {
        if (text == null) return null
        if (text.all { it.code < 0x80 }) return text.lowercase(Locale.ROOT)
        return marks.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
    }
}
