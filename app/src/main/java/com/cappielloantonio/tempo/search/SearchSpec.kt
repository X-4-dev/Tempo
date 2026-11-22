package com.cappielloantonio.tempo.search

import java.io.Serializable

/** What the results show: everything, or one kind of item. */
enum class SearchType { ALL, SONGS, ALBUMS, ARTISTS, PLAYLISTS, GENRES }

/**
 * The results' order. Without words, [BEST_MATCH] falls back to [NAME]. [ALBUM_ORDER] (disc and
 * track) is for a search inside one album, where it is the first order; elsewhere it is [NAME].
 */
enum class SearchSort { BEST_MATCH, NAME, YEAR, MOST_PLAYED, RECENTLY_ADDED, ALBUM_ORDER }

/**
 * The filter sheet's choices (unified search, board 5). Each set is "any of"; the sets, the switches
 * and the ranges all have to hold. Genres are names, as the sheet shows them; the years are a range,
 * either end open ([yearFrom] to [yearTo], both included); release types, moods and vocals are
 * lower-case, as the sync stores them; BPM is a range like the years ([bpmFrom] to [bpmTo]), never
 * an exact match (AudioMuse's BPM is right on 62–78% of tracks, spec 2026-11-09 T2).
 *
 * From Java, change one choice with the `with…` copies, never the positional constructor: one
 * written for fewer fields would drop the ones added later.
 */
data class SearchFilters(
    val starred: Boolean = false,
    val downloaded: Boolean = false,
    val ratedFourPlus: Boolean = false,
    val neverPlayed: Boolean = false,
    val genres: Set<String> = emptySet(),
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val releaseTypes: Set<String> = emptySet(),
    val moods: Set<String> = emptySet(),
    val vocals: Set<String> = emptySet(),
    val bpmFrom: Int? = null,
    val bpmTo: Int? = null,
    /** AudioMuse's instruments, lower-cased as stored (spec 2026-11-22 G2). */
    val instruments: Set<String> = emptySet(),
) : Serializable {
    /** Whether a year range is set (either end). */
    fun hasYears(): Boolean = yearFrom != null || yearTo != null

    /** Whether a BPM range is set (either end). */
    fun hasBpm(): Boolean = bpmFrom != null || bpmTo != null

    /** How many choices are on, for the Filters button's "· 2"; each range counts as one. */
    fun count(): Int = listOf(starred, downloaded, ratedFourPlus, neverPlayed, hasYears(), hasBpm()).count { it } +
        genres.size + releaseTypes.size + moods.size + vocals.size + instruments.size

    fun isEmpty(): Boolean = count() == 0

    /** These filters with the years [from] to [to] (either null), the ends swapped if typed the wrong way round. */
    fun withYears(from: Int?, to: Int?): SearchFilters =
        if (from != null && to != null && from > to) copy(yearFrom = to, yearTo = from) else copy(yearFrom = from, yearTo = to)

    /** The years as typed, not turned round yet: the sheet's fields while the user types (see [withYears] for applying). */
    fun withYearsAsTyped(from: Int?, to: Int?): SearchFilters = copy(yearFrom = from, yearTo = to)

    /** These filters with the BPM range [from] to [to] (either null), the ends swapped if typed the wrong way round. */
    fun withBpm(from: Int?, to: Int?): SearchFilters =
        if (from != null && to != null && from > to) copy(bpmFrom = to, bpmTo = from) else copy(bpmFrom = from, bpmTo = to)

    /** The BPM range as typed, not turned round yet (see [withBpm] for applying). */
    fun withBpmAsTyped(from: Int?, to: Int?): SearchFilters = copy(bpmFrom = from, bpmTo = to)

    fun withStarred(on: Boolean): SearchFilters = copy(starred = on)

    fun withDownloaded(on: Boolean): SearchFilters = copy(downloaded = on)

    fun withRatedFourPlus(on: Boolean): SearchFilters = copy(ratedFourPlus = on)

    fun withNeverPlayed(on: Boolean): SearchFilters = copy(neverPlayed = on)

    fun withGenres(names: Set<String>): SearchFilters = copy(genres = names.toSet())

    fun withReleaseTypes(types: Set<String>): SearchFilters = copy(releaseTypes = types.toSet())

    fun withMoods(values: Set<String>): SearchFilters = copy(moods = values.toSet())

    fun withVocals(values: Set<String>): SearchFilters = copy(vocals = values.toSet())

    fun withInstruments(values: Set<String>): SearchFilters = copy(instruments = values.toSet())

    /** These filters as a range, with the ends turned round where typed the wrong way: what a search applies. */
    fun applied(): SearchFilters = withYears(yearFrom, yearTo).withBpm(bpmFrom, bpmTo)

    /**
     * Whether every choice can be applied to [type]. A kind the filters can't judge is left out of
     * the results rather than shown unfiltered: artists have no rating, year or sound, playlists and genres none of it.
     */
    fun appliesTo(type: SearchType): Boolean = when (type) {
        SearchType.ALL -> true
        SearchType.SONGS, SearchType.ALBUMS -> true
        SearchType.ARTISTS -> !ratedFourPlus && !neverPlayed && !hasYears() && releaseTypes.isEmpty() &&
            moods.isEmpty() && vocals.isEmpty() && instruments.isEmpty() && !hasBpm()
        SearchType.PLAYLISTS, SearchType.GENRES -> isEmpty()
    }

    companion object {
        private const val serialVersionUID = 3L

        @JvmStatic
        fun genre(name: String) = SearchFilters(genres = setOf(name))

        @JvmStatic
        fun years(from: Int?, to: Int?) = SearchFilters().withYears(from, to)

        @JvmStatic
        fun starredOnly() = SearchFilters(starred = true)

        @JvmStatic
        fun downloadedOnly() = SearchFilters(downloaded = true)
    }
}

/**
 * Where a search looks when it was opened from a page (board 6): its songs, albums or artists, one
 * album or artist, or the downloads. [title] names it on the chip; [ids] are the items for the list
 * kinds (empty for [Kind.DOWNLOADS], whose songs are read when the search runs).
 */
data class SearchScope(
    val kind: Kind,
    val title: String,
    val ids: List<String> = emptyList(),
    /** The file ScopeStore keeps a long [ids] list in, when it does; [ids] is then empty in saved state. */
    val stored: String? = null,
) : Serializable {
    enum class Kind { SONGS, ALBUMS, ARTISTS, ALBUM, ARTIST, DOWNLOADS }

    /** This scope as saved state holds it: a stored list by its file's name alone (ScopeStore.resolve reads it back). */
    fun forState(): SearchScope = if (stored != null && ids.isNotEmpty()) copy(ids = emptyList()) else this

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

    /** This search as saved state holds it: see [SearchScope.forState]. */
    fun forState(): SearchSpec = if (scope == null) this else copy(scope = scope.forState())

    /** This search in [scope] (null: everywhere). */
    fun withScope(scope: SearchScope?): SearchSpec = copy(scope = scope)

    /** Whether there is anything to look for: words, a filter or a scope. Otherwise the search shows its start page. */
    fun isBlank(): Boolean = text.isBlank() && filters.isEmpty() && scope == null && type == SearchType.ALL && sort == SearchSort.BEST_MATCH

    /** The order to use: best match needs words. */
    fun effectiveSort(): SearchSort = when {
        sort == SearchSort.ALBUM_ORDER && scope?.kind != SearchScope.Kind.ALBUM -> SearchSort.NAME
        // Artists have no year, plays or date added of their own (see sorts): they keep the name
        type == SearchType.ARTISTS && (sort == SearchSort.YEAR || sort == SearchSort.MOST_PLAYED || sort == SearchSort.RECENTLY_ADDED) -> SearchSort.NAME
        sort == SearchSort.BEST_MATCH && text.isBlank() -> if (scope?.kind == SearchScope.Kind.ALBUM) SearchSort.ALBUM_ORDER else SearchSort.NAME
        else -> sort
    }

    /** The orders the summary and the sheet offer: best match needs words, album order an album. */
    fun sorts(): List<SearchSort> = SearchSort.values().filter { sort ->
        when (sort) {
            SearchSort.BEST_MATCH -> text.isNotBlank()
            SearchSort.ALBUM_ORDER -> scope?.kind == SearchScope.Kind.ALBUM && type == SearchType.SONGS
            // Artists have no year, plays or date added of their own
            SearchSort.YEAR, SearchSort.MOST_PLAYED, SearchSort.RECENTLY_ADDED -> type != SearchType.ARTISTS
            SearchSort.NAME -> true
        }
    }

    companion object {
        private const val serialVersionUID = 1L
    }
}
