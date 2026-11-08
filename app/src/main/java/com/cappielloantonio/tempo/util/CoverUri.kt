package com.cappielloantonio.tempo.util

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource

/**
 * A queue item's cover is `tempo://cover/{coverArtId}?size=N&square=true`, resolved to the server's
 * `getCoverArt` address only as the session's bitmap loader opens it (v1 review NET-1).
 *
 * The session publishes every item's artwork address to any app that connects a controller, and to
 * the platform session's metadata. A `getCoverArt` URL carries the user name, token and salt, and
 * Subsonic accepts any salt with its token, so one leaked address was lasting access to the account.
 * The same rule as [SongUri]: no credentials in anything the session hands out.
 */
object CoverUri {
    private const val SCHEME = "tempo"
    private const val AUTHORITY = "cover"
    private const val SIZE = "size"
    private const val SQUARE = "square"

    /** The cover address for [coverArtId] at [size] (-1: the original), or null without a cover. */
    @JvmStatic
    fun of(coverArtId: String?, size: Int, square: Boolean): Uri? {
        if (coverArtId.isNullOrEmpty()) return null
        val builder = Uri.Builder().scheme(SCHEME).authority(AUTHORITY).appendPath(coverArtId)
            .appendQueryParameter(SIZE, size.toString())
        if (square) builder.appendQueryParameter(SQUARE, "true")
        return builder.build()
    }

    /** Whether [uri] is a `tempo://cover/` address. */
    @JvmStatic
    fun isCover(uri: Uri?): Boolean = uri != null && uri.scheme == SCHEME && uri.authority == AUTHORITY

    /** The server's `getCoverArt` address for a `tempo://cover/` [uri], with the credentials in use now; any other address as it is. */
    @JvmStatic
    fun resolve(uri: Uri): Uri {
        if (!isCover(uri)) return uri
        val id = uri.lastPathSegment ?: return uri
        val size = uri.getQueryParameter(SIZE)?.toIntOrNull() ?: -1
        val square = uri.getQueryParameter(SQUARE) == "true"
        return Uri.parse(MediaUrls.cover(id, size, square))
    }

    /** [upstream], with `tempo://cover/` addresses resolved as each read opens. */
    @OptIn(UnstableApi::class)
    @JvmStatic
    fun resolving(upstream: DataSource.Factory): DataSource.Factory =
        ResolvingDataSource.Factory(upstream) { dataSpec ->
            val uri = resolve(dataSpec.uri)
            if (uri === dataSpec.uri) dataSpec else dataSpec.withUri(uri)
        }
}
