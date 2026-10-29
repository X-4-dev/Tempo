package com.cappielloantonio.tempo.search

import java.io.Serializable

/** What the results show: everything, or one kind of item. */
enum class SearchType { ALL, SONGS, ALBUMS, ARTISTS, PLAYLISTS, GENRES }

/** The results' order. Without words, [BEST_MATCH] falls back to [NAME]. */
enum class SearchSort { BEST_MATCH, NAME, YEAR, MOST_PLAYED, RECENTLY_ADDED }

/**
 * The filter sheet's choices (unified search, board 5). Each set is "any of"; the sets and the
 * switches all have to hold. Genres are names, as the sheet shows them; decades are their first year
 * (1970 for the 70s); release types are lower-case, as the sync stores them.
 */
data class SearchFilters(
    val starred: Boolean = false,
    val downloaded: Boolean = false,
    val ratedFourPlus: Boolean = false,
    val neverPlayed: Boolean = false,
    val genres: Set<String> = emptySet(),
    val decades: Set<Int> = emptySet(),
    val releaseTypes: Set<String> = emptySet(),
) : Serializable {
    /** How many choices are on, for the Filters button's "· 2". */
    fun count(): Int = listOf(starred, downloaded, ratedFourPlus, neverPlayed).count { it } + genres.size + decades.size + releaseTypes.size

    fun isEmpty(): Boolean = count() == 0

    /**
     * Whether every choice can be applied to [type]. A kind the filters can't judge is left out of
     * the results rather than shown unfiltered: artists have no rating, playlists and genres none of it.
     */
    fun appliesTo(type: SearchType): Boolean = when (type) {
        SearchType.ALL -> true
        SearchType.SONGS, SearchType.ALBUMS -> true
        SearchType.ARTISTS -> !ratedFourPlus && !neverPlayed && decades.isEmpty() && releaseTypes.isEmpty()
        SearchType.PLAYLISTS, SearchType.GENRES -> isEmpty()
    }

    companion object {
        /** The decades the sheet offers, by first year. */
        @JvmField
        val DECADES = listOf(1960, 1970, 1980, 1990, 2000, 2010, 2020)

        private const val serialVersionUID = 1L
    }
}

/**
 * Where a search looks when it was opened from a page (board 6): its songs, albums or artists, one
 * album or artist, or the downloads. [title] names it on the chip; [ids] are the items for the list
 * kinds (empty for [Kind.DOWNLOADS], whose songs are read when the search runs).
 */
data class SearchScope(val kind: Kind, val title: String, val ids: List<String> = emptyList()) : Serializable {
    enum class Kind { SONGS, ALBUMS, ARTISTS, ALBUM, ARTIST, DOWNLOADS }

    /** The kinds of result a search inside this scope can show, in the chips' order. */
    fun types(): List<SearchType> = when (kind) {
        Kind.SONGS, Kind.DOWNLOADS -> listOf(SearchType.ALL, SearchType.SONGS, SearchType.ALBUMS, SearchType.ARTISTS)
        Kind.ALBUMS -> listOf(SearchType.ALBUMS)
        Kind.ARTISTS -> listOf(SearchType.ARTISTS)
        Kind.ALBUM -> listOf(SearchType.SONGS)
        Kind.ARTIST -> listOf(SearchType.ALL, SearchType.SONGS, SearchType.ALBUMS)
    }

    companion object {
        private const val serialVersionUID = 1L

        @JvmStatic
        fun songs(title: String, ids: List<String>) = SearchScope(Kind.SONGS, title, ids.distinct())

        @JvmStatic
        fun albums(title: String, ids: List<String>) = SearchScope(Kind.ALBUMS, title, ids.distinct())

        @JvmStatic
        fun artists(title: String, ids: List<String>) = SearchScope(Kind.ARTISTS, title, ids.distinct())

        @JvmStatic
        fun album(title: String, id: String) = SearchScope(Kind.ALBUM, title, listOf(id))

        @JvmStatic
        fun artist(title: String, id: String) = SearchScope(Kind.ARTIST, title, listOf(id))

        @JvmStatic
        fun downloads(title: String) = SearchScope(Kind.DOWNLOADS, title)
    }
}

/** One search: the words, the kind of result, the filters, the order and where it looks. */
data class SearchSpec(
    val text: String = "",
    val type: SearchType = SearchType.ALL,
    val filters: SearchFilters = SearchFilters(),
    val sort: SearchSort = SearchSort.BEST_MATCH,
    val scope: SearchScope? = null,
) : Serializable {
    /** The kinds the type chips offer: those of the scope, or all of them. */
    fun types(): List<SearchType> = scope?.types() ?: SearchType.values().toList()

    /** Whether there is anything to look for: words, a filter or a scope. Otherwise the search shows its start page. */
    fun isBlank(): Boolean = text.isBlank() && filters.isEmpty() && scope == null && type == SearchType.ALL && sort == SearchSort.BEST_MATCH

    /** The order to use: best match needs words. */
    fun effectiveSort(): SearchSort = if (sort == SearchSort.BEST_MATCH && text.isBlank()) SearchSort.NAME else sort

    companion object {
        private const val serialVersionUID = 1L
    }
}
