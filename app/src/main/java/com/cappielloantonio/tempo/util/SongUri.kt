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

    // What a song's stream was opened with: its download or a stream, and the stream's transcode.
    // Kept per song so that a seek, which opens the stream again part-way, reads the same bytes
    // even if the settings or the network type changed since it started. The server address and
    // credentials are not kept: each open builds them afresh (PB-4).
    private class Choice(val download: Boolean, val streamParameters: String)

    private const val CHOICES_KEPT = 32
    private val choices = object : LinkedHashMap<String, Choice>(CHOICES_KEPT, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Choice>) = size > CHOICES_KEPT
    }

    // Song ids belong to a server: another account's choices say nothing of this one's songs
    init {
        AccountScope.onSwitch { synchronized(choices) { choices.clear() } }
    }

    @OptIn(UnstableApi::class)
    private fun choiceNow(context: Context, id: String) =
        Choice(DownloadUtil.getDownloadTracker(context).isDownloaded(id), MusicUtil.streamParameters())

    private fun choice(context: Context, id: String): Choice = synchronized(choices) { choices[id] } ?: choiceNow(context, id)

    /** Whether song [id] plays (or would play) from its download. */
    @JvmStatic
    fun playsDownload(context: Context, id: String): Boolean = choice(context, id).download

    /**
     * The address to read for [uri]: as its stream was last opened from the start, else as it would
     * be opened now. Any other address as it is.
     */
    @JvmStatic
    fun resolve(context: Context, uri: Uri): Uri {
        val id = idOf(uri) ?: return uri
        return address(id, choice(context, id))
    }

    private fun address(id: String, choice: Choice): Uri =
        if (choice.download) MusicUtil.getDownloadUri(id) else MusicUtil.getStreamUri(id, choice.streamParameters)

    /**
     * [upstream], with `tempo://song/` addresses resolved as each read opens. A read from the start
     * chooses afresh; a read part-way (a seek, a retry) keeps the choice the song started with.
     */
    @UnstableApi
    @JvmStatic
    fun resolving(context: Context, upstream: DataSource.Factory): DataSource.Factory {
        val appContext = context.applicationContext
        return ResolvingDataSource.Factory(upstream) { dataSpec ->
            val id = idOf(dataSpec.uri) ?: return@Factory dataSpec
            val choice = if (dataSpec.position == 0L) {
                choiceNow(appContext, id).also { synchronized(choices) { choices[id] = it } }
            } else {
                choice(appContext, id)
            }
            dataSpec.withUri(address(id, choice))
        }
    }
}
