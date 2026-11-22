package com.cappielloantonio.tempo.search

import com.cappielloantonio.tempo.smartplaylist.Card
import com.cappielloantonio.tempo.smartplaylist.CardValue
import com.cappielloantonio.tempo.smartplaylist.Match
import com.cappielloantonio.tempo.smartplaylist.Order
import com.cappielloantonio.tempo.smartplaylist.Refresh
import com.cappielloantonio.tempo.smartplaylist.RulesForm
import com.cappielloantonio.tempo.smartplaylist.SmartFields

/**
 * A search kept as a smart playlist (board 7): its words and filters as the builder's rules. What the
 * rules can't say is left out and named, so the sheet can tell the user.
 */
object SearchRules {
    // A word as the full-text search splits them: letters, digits and their marks
    private val WORD = Regex("[\\p{L}\\p{N}\\p{M}]+")

    /** A part of the search the rules can't hold. */
    enum class LeftOut {
        /** The Downloaded filter or the Downloads scope: only this phone knows. */
        DOWNLOADED,

        /** A page the search was opened from (a playlist, an album…). */
        SCOPE,
    }

    class Result(@JvmField val form: RulesForm, @JvmField val leftOut: List<LeftOut>) {
        /** A playlist needs a rule: one without any would hold the whole library. */
        fun canSave(): Boolean = form.cards.isNotEmpty()
    }

    @JvmStatic
    fun from(spec: SearchSpec, limit: Int?): Result {
        val cards = mutableListOf<Card>()
        val leftOut = mutableListOf<LeftOut>()
        fun card(key: String, match: Match, value: CardValue) {
            cards += Card(SmartFields.byKey(key)!!, match, value)
        }

        // A rule per word, as the search matches each word on its own and in any order: "you love"
        // finds "Love You", which one "contains you love" rule would drop (code review 2026-10-29)
        for (word in WORD.findAll(spec.text)) card("title", Match.CONTAINS, CardValue.Text(word.value))
        val filters = spec.filters
        if (filters.genres.isNotEmpty()) card("genre", Match.IS_ANY_OF, CardValue.Texts(filters.genres.sorted()))
        val from = filters.yearFrom
        val to = filters.yearTo
        when {
            from != null && to != null -> card("year", Match.BETWEEN, CardValue.Range(from.toLong(), to.toLong()))
            // Navidrome's year rules are strictly after and before: one year out from the range's end
            from != null -> card("year", Match.AFTER, CardValue.Number(from - 1L))
            to != null -> card("year", Match.BEFORE, CardValue.Number(to + 1L))
        }
        if (filters.releaseTypes.isNotEmpty()) card("releasetype", Match.IS_ANY_OF, CardValue.Texts(filters.releaseTypes.sorted()))
        // Navidrome matches moods and vocals without case (spec 2026-11-09 §4.5): the stored values go as they are
        if (filters.moods.isNotEmpty()) card("mood", Match.IS_ANY_OF, CardValue.Texts(filters.moods.sorted()))
        if (filters.vocals.isNotEmpty()) card("vocals", Match.IS_ANY_OF, CardValue.Texts(filters.vocals.sorted()))
        if (filters.instruments.isNotEmpty()) card("instrument", Match.IS_ANY_OF, CardValue.Texts(filters.instruments.sorted()))
        val bpmFrom = filters.bpmFrom
        val bpmTo = filters.bpmTo
        when {
            bpmFrom != null && bpmTo != null -> card("bpm", Match.BETWEEN, CardValue.Range(bpmFrom.toLong(), bpmTo.toLong()))
            bpmFrom != null -> card("bpm", Match.MORE_THAN, CardValue.Number(bpmFrom - 1L))
            // Never "fewer than": a track without BPM has 0 on the server, so "bpm lt 90" would take every
            // untagged track, where the search reads from 1
            bpmTo != null -> card("bpm", Match.BETWEEN, CardValue.Range(1, bpmTo.toLong()))
        }
        if (filters.starred) card("loved", Match.IS, CardValue.Bool(true))
        if (filters.ratedFourPlus) card("rating", Match.AT_LEAST, CardValue.Number(4))
        if (filters.neverPlayed) card("playcount", Match.IS, CardValue.Number(0))
        if (filters.downloaded || spec.scope?.kind == SearchScope.Kind.DOWNLOADS) leftOut += LeftOut.DOWNLOADED
        if (spec.scope != null && spec.scope.kind != SearchScope.Kind.DOWNLOADS) leftOut += LeftOut.SCOPE

        return Result(RulesForm(cards, order(spec.sort), limit, Refresh.DEFAULT), leftOut)
    }

    /** The playlist's order for the search's: best match has no rule of its own, so the most played come first. */
    @JvmStatic
    fun order(sort: SearchSort): Order = when (sort) {
        SearchSort.BEST_MATCH, SearchSort.MOST_PLAYED -> Order.MOST_PLAYED
        SearchSort.NAME -> Order.TITLE
        SearchSort.YEAR -> Order.YEAR_NEWEST
        SearchSort.RECENTLY_ADDED -> Order.RECENTLY_ADDED
        // No rule follows an album's tracks; the album itself is left out with the scope
        SearchSort.ALBUM_ORDER -> Order.TITLE
    }
}
