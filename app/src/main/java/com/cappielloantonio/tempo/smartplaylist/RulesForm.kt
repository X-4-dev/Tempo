package com.cappielloantonio.tempo.smartplaylist

import java.time.LocalDate

/** A card's value. Numbers cover counts, days, stars and seconds; ranges are inclusive. */
sealed class CardValue {
    data class Texts(val values: List<String>) : CardValue()
    data class Text(val value: String) : CardValue()
    data class Number(val value: Long) : CardValue()
    data class Range(val from: Long, val to: Long) : CardValue()
    data class Date(val value: LocalDate) : CardValue()
    data class Bool(val value: Boolean) : CardValue()
}

/** One condition: a field, how it matches, and its value (null until filled in). */
data class Card(val field: SmartField, val match: Match, val value: CardValue?)

/** The order choices (spec §4); [SERVER] writes no `sort`, for playlists made elsewhere without one. */
enum class Order(val sort: String?) {
    RANDOM("random"), RECENTLY_ADDED("-dateadded"), YEAR_OLDEST("year"), YEAR_NEWEST("-year"), MOST_PLAYED("-playcount"),
    HIGHEST_RATED("-rating"), RECENTLY_PLAYED("-lastplayed"), TITLE("title"), SERVER(null);

    companion object {
        @JvmStatic
        fun bySort(sort: String?): Order? = values().firstOrNull { it.sort == sort }
    }
}

/** How often Navidrome rebuilds the list: its default, daily, weekly, or a value kept from elsewhere (e.g. "12h"). */
data class Refresh(val delay: String?) {
    companion object {
        @JvmField val DEFAULT = Refresh(null)
        @JvmField val DAILY = Refresh("1d")
        @JvmField val WEEKLY = Refresh("1w")
    }
}

/** Everything the builder edits in a playlist's rules. */
data class RulesForm(val cards: List<Card>, val order: Order, val limit: Int?, val refresh: Refresh) {
    companion object {
        @JvmField
        val NEW = RulesForm(emptyList(), Order.RANDOM, 200, Refresh.DEFAULT)
    }
}
