package com.cappielloantonio.tempo.service

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.ByteArrayOutputStream

/**
 * A song the server no longer has (plan Task 4.8). A synced row stays until the next scan removes it
 * (deviation 23), so the player can be asked for one: Navidrome answers its stream with HTTP 200 and
 * a Subsonic error 70 document (or a 404), which ExoPlayer failed to parse, and the player stopped
 * (emulator pass 2026-10-17). The stream now fails as [Exception], and [Skipper] moves on.
 */
@UnstableApi
object ServerItemGone {
    /** The stream of a song the server doesn't know: file not found, which PlaybackRecovery doesn't retry. */
    class Exception(dataSpec: DataSpec) : HttpDataSource.HttpDataSourceException(
        "No longer on the server", dataSpec, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, TYPE_OPEN,
    )

    // The answers worth reading: a Subsonic document, not audio, nor a radio's XML playlist
    private val DOCUMENT_TYPES = setOf("text/xml", "application/xml", "application/json", "text/json")

    // Subsonic's "data not found", as XML or JSON
    private val NOT_FOUND = Regex("""<error\b[^>]*\bcode\s*=\s*["']70["']|"error"\s*:\s*\{[^}]*"code"\s*:\s*70\b""")

    // Subsonic error documents are a few hundred bytes; past this the answer is read as it came
    private const val MAX_DOCUMENT = 64 * 1024

    class Factory(private val upstream: HttpDataSource.Factory) : HttpDataSource.Factory {
        override fun createDataSource(): HttpDataSource = DataSource(upstream.createDataSource())

        override fun setDefaultRequestProperties(defaultRequestProperties: Map<String, String>): HttpDataSource.Factory {
            upstream.setDefaultRequestProperties(defaultRequestProperties)
            return this
        }
    }

    /** [upstream], with a 404 or a Subsonic error 70 answer turned into [Exception] at open. */
    class DataSource(private val upstream: HttpDataSource) : HttpDataSource by upstream {
        // A document's bytes, read to check it, then served to the reader as they came
        private var document: ByteArray? = null
        private var position = 0

        override fun open(dataSpec: DataSpec): Long {
            document = null
            val length = try {
                upstream.open(dataSpec)
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                if (e.responseCode == 404) throw Exception(dataSpec)
                throw e
            }
            if (!isDocument(upstream.responseHeaders)) return length

            val body = readUpTo(MAX_DOCUMENT)
            if (NOT_FOUND.containsMatchIn(String(body, Charsets.UTF_8))) {
                upstream.close()
                throw Exception(dataSpec)
            }
            document = body
            position = 0
            return length
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val held = document
            if (held != null && position < held.size) {
                val n = minOf(length, held.size - position)
                System.arraycopy(held, position, buffer, offset, n)
                position += n
                return n
            }
            return upstream.read(buffer, offset, length)
        }

        override fun close() {
            document = null
            upstream.close()
        }

        private fun isDocument(headers: Map<String, List<String>>): Boolean {
            val type = headers.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value?.firstOrNull() ?: return false
            return type.substringBefore(';').trim().lowercase() in DOCUMENT_TYPES
        }

        private fun readUpTo(max: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            while (out.size() < max) {
                val n = upstream.read(buffer, 0, minOf(buffer.size, max - out.size()))
                if (n == C.RESULT_END_OF_INPUT) break
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        }
    }

    /**
     * The player's load errors as Media3's default handles them, except a gone song: the server
     * has answered, so asking again only delays the skip (on the emulator, three retries and 4.5 s).
     */
    class LoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
            if (isGone(loadErrorInfo.exception)) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)
    }

    /** Whether [error] is, or was caused by, a gone song's stream. */
    fun isGone(error: Throwable?): Boolean {
        var cause = error
        while (cause != null) {
            if (cause is Exception) return true
            cause = cause.cause
        }
        return false
    }

    /** On a gone song: says so ([onGone]) and plays the next one, if there is one. */
    class Skipper(private val player: Player, private val onGone: Runnable) : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            if (!isGone(error)) return
            onGone.run()
            if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
            }
        }
    }
}
