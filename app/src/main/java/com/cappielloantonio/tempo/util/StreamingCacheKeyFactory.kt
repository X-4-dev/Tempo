package com.cappielloantonio.tempo.util

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheKeyFactory
import java.net.URI
import java.net.URLDecoder

/**
 * Streaming cache keys from what identifies the audio (server, song id, requested transcode)
 * instead of the full URL (Tempus #865). The URL carries the auth token and salt and whichever
 * server address (local or public) is in use, so a cached song became a miss, and a duplicate
 * entry, whenever one of those changed. The endpoint (stream or download), maxBitRate and format
 * stay in the key: a different transcode, or the original file, is different audio.
 */
@UnstableApi
class StreamingCacheKeyFactory : CacheKeyFactory {
    override fun buildCacheKey(dataSpec: DataSpec): String =
        keyFor(dataSpec.key, dataSpec.uri.toString(), Preferences.getServerId())

    companion object {
        /**
         * The key for a request: a key the request already carries wins, unless it is just the URL.
         * The downloads cache layer in front of the streaming cache (DownloadUtil) stamps every
         * request with its own key, the URL, so taking that as given threw the stable key away.
         */
        @JvmStatic
        fun keyFor(existingKey: String?, url: String, serverId: String?): String {
            if (existingKey != null && existingKey != url) return existingKey
            return keyFor(url, serverId) ?: url
        }

        /** The key for a stream URL, or null when it isn't an http(s) URL with a song id. */
        @JvmStatic
        fun keyFor(url: String, serverId: String?): String? {
            val uri = try {
                URI(url)
            } catch (e: Exception) {
                return null
            }
            if (uri.scheme != "http" && uri.scheme != "https") return null

            val params = HashMap<String, String>()
            uri.rawQuery?.split('&')?.forEach { pair ->
                val name = pair.substringBefore('=')
                // The first value wins, as with Uri.getQueryParameter
                if (name.isNotEmpty() && name !in params) {
                    params[name] = decode(pair.substringAfter('=', ""))
                }
            }

            // "stream" and "download" serve different bytes for the same id (a transcode or the original)
            val endpoint = uri.rawPath.orEmpty().substringAfterLast('/')
            val id = params["id"]?.takeIf { it.isNotEmpty() } ?: return null
            val bitrate = params["maxBitRate"].orEmpty()
            val format = params["format"].orEmpty()
            val timeOffset = params["timeOffset"].orEmpty()
            return "${serverId.orEmpty()}|$endpoint|$id|$bitrate|$format|$timeOffset"
        }

        private fun decode(value: String): String = try {
            URLDecoder.decode(value, "UTF-8")
        } catch (e: Exception) {
            value
        }
    }
}
