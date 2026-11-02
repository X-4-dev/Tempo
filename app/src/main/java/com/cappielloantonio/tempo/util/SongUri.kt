package com.cappielloantonio.tempo.util

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource

/**
 * A queue item's address is `tempo://song/{id}`, resolved when its stream opens (code health PB-4):
 * the download if the song is downloaded by then, else the stream from the server address,
 * credentials and transcode settings in use at that moment. Mapping a queue no longer looks up
 * downloads or builds URLs, and a queue mapped on one network plays on another.
 */
object SongUri {
    private const val SCHEME = "tempo"
    private const val AUTHORITY = "song"

    @JvmStatic
    fun of(id: String): Uri = Uri.Builder().scheme(SCHEME).authority(AUTHORITY).appendPath(id).build()

    /** The song id of a `tempo://song/` address, else null. */
    @JvmStatic
    fun idOf(uri: Uri?): String? =
        if (uri != null && uri.scheme == SCHEME && uri.authority == AUTHORITY) uri.lastPathSegment else null

    /** The address to read for [uri] now; any other address as it is. */
    @OptIn(UnstableApi::class)
    @JvmStatic
    fun resolve(context: Context, uri: Uri): Uri {
        val id = idOf(uri) ?: return uri
        return if (DownloadUtil.getDownloadTracker(context).isDownloaded(id)) MusicUtil.getDownloadUri(id)
        else MusicUtil.getStreamUri(id)
    }

    /** [upstream], with `tempo://song/` addresses resolved as each read opens. */
    @UnstableApi
    @JvmStatic
    fun resolving(context: Context, upstream: DataSource.Factory): DataSource.Factory {
        val appContext = context.applicationContext
        return ResolvingDataSource.Factory(upstream) { dataSpec ->
            if (idOf(dataSpec.uri) == null) dataSpec else dataSpec.withUri(resolve(appContext, dataSpec.uri))
        }
    }
}
