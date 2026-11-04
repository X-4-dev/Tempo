package com.cappielloantonio.tempo.library.db

/**
 * SQL written more than once across the DAOs and the search (code health LIB-D5). Constants, so
 * Room's `@Query` annotations can use them.
 */
object LibrarySql {
    /** The artist (the outer query's `artist` row) has an album in library `:lib`. */
    const val ARTIST_IN_LIB = "EXISTS (SELECT 1 FROM album_artist aa JOIN album a ON a.id = aa.album_id " +
        "WHERE aa.artist_id = artist.id AND a.library_id = :lib)"

    /** [ARTIST_IN_LIB], or every artist when `:lib` is null (all libraries). */
    const val ARTIST_IN_LIB_OR_ALL = "(:lib IS NULL OR $ARTIST_IN_LIB)"

    /** [ARTIST_IN_LIB] with a `?` for the library, for queries built at run time. */
    const val ARTIST_IN_LIB_ARG = "EXISTS (SELECT 1 FROM album_artist aa JOIN album a ON a.id = aa.album_id " +
        "WHERE aa.artist_id = artist.id AND a.library_id = ?)"

    /** [text] for a `LIKE … ESCAPE '\'` pattern: its `\`, `%` and `_` match themselves. */
    @JvmStatic
    fun escapeLike(text: String): String = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
