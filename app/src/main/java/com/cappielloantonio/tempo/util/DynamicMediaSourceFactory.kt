package com.cappielloantonio.tempo.util

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.hls.HlsMediaSource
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

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val useUpstream = Preferences.getStreamingCacheSize() <= 0

        val dataSourceFactory: DataSource.Factory = if (useUpstream) {
            DownloadUtil.getUpstreamDataSourceFactory(context)
        } else {
            DownloadUtil.getCacheDataSourceFactory(context)
        }

        return when {
            mediaItem.localConfiguration?.mimeType == MimeTypes.APPLICATION_M3U8 ||
                    mediaItem.localConfiguration?.uri?.lastPathSegment?.endsWith(".m3u8", ignoreCase = true) == true -> {
                HlsMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
            }

            else -> {
                // A transcode sent without a Content-Length reports no duration, so the player
                // showed 0:00; the wrapper fills it from the song's metadata only in that case.
                MetadataDurationMediaSource(
                    ProgressiveMediaSource.Factory(dataSourceFactory, EXTRACTORS)
                        // A song the server no longer has isn't asked for again (plan Task 4.8)
                        .setLoadErrorHandlingPolicy(ServerItemGone.LoadErrorPolicy())
                        .createMediaSource(mediaItem)
                )
            }
        }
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
        return intArrayOf(
            C.CONTENT_TYPE_HLS,
            C.CONTENT_TYPE_OTHER
        )
    }
}