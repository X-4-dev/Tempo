package com.cappielloantonio.tempo.util

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import com.cappielloantonio.tempo.service.ServerItemGone

@UnstableApi
class DynamicMediaSourceFactory(
    private val context: Context
) : MediaSource.Factory {

    // Chosen once, as the streaming cache's size is (DownloadUtil builds the cache once): read per
    // song, a size changed in Settings switched the cache on or off while the old size still
    // applied (code health PB-5). A change takes effect when the app next starts.
    private val chosenFactory: DataSource.Factory by lazy {
        if (DownloadUtil.isStreamingCacheOn()) DownloadUtil.getCacheDataSourceFactory(context)
        else DownloadUtil.getUpstreamDataSourceFactory(context)
    }

    // Chosen when the first song's stream is opened, on the player's own thread: building it opens
    // the caches, or waits under DownloadUtil's lock for the io lane opening them at start-up, which
    // the main thread (setting the queue) must not do (v1 review PB-8)
    private val dataSourceFactory = DataSource.Factory { chosenFactory.createDataSource() }

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {

        // A transcode sent without a Content-Length reports no duration, so the player
        // showed 0:00; the wrapper fills it from the song's metadata only in that case.
        return MetadataDurationMediaSource(
            ProgressiveMediaSource.Factory(dataSourceFactory, EXTRACTORS)
                // A song the server no longer has isn't asked for again (plan Task 4.8)
                .setLoadErrorHandlingPolicy(ServerItemGone.LoadErrorPolicy())
                .createMediaSource(mediaItem)
        )
    }

    private companion object {
        /**
         * One for every song (it holds only flags). Constant-bitrate seeking lets a seek in an MP3 or
         * ADTS stream without a seek table jump straight to its byte instead of reading up to it.
         */
        val EXTRACTORS: ExtractorsFactory = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
    }

    override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory {
        // Not used: this factory builds its own sources and ignores DRM / error-policy overrides.
        return this
    }

    override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory {
        // Not used: this factory builds its own sources and ignores DRM / error-policy overrides.
        return this
    }

    override fun getSupportedTypes(): IntArray {
        return intArrayOf(C.CONTENT_TYPE_OTHER)
    }
}