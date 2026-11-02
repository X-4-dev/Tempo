package com.cappielloantonio.tempo.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource

/**
 * Gets playback going again after a network error (e.g. a Wi-Fi <-> mobile switch or a dead zone)
 * instead of leaving the player stuck in the error state until the user presses Play.
 *
 * Retries as soon as the system reports a network again, and in the meantime with a growing delay
 * (2 s ... 60 s), giving up after about five minutes so a lasting outage can't keep retrying forever.
 * Recovery stops as soon as the player is ready again, or for errors that are not network related.
 * A server that answers 502, 503 or 504 (restarting, a transcoder busy) is retried the same way.
 *
 * A song the player can't read (a malformed file, a format the decoder refuses) is skipped for the
 * next one, at most [MAX_SKIPS] in a row, so a bad song no longer leaves the player stuck in its
 * error state (code health PB-11).
 *
 * Attach one per ExoPlayer in the media service and call [release] when the service is destroyed.
 */
@UnstableApi
class PlaybackRecovery(context: Context, private val player: Player) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
    private var recovering = false
    private var attempt = 0
    private var skips = 0

    private val retry = Runnable { tryRecover() }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            handler.post {
                if (recovering) {
                    Log.d(TAG, "Network available, retrying now")
                    handler.removeCallbacks(retry)
                    tryRecover()
                }
            }
        }
    }

    init {
        player.addListener(this)
        try {
            connectivityManager?.registerDefaultNetworkCallback(networkCallback)
        } catch (e: RuntimeException) {
            // Without the callback the timed retries still apply
            Log.w(TAG, "Could not register network callback", e)
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        if (isSongUnreadable(error)) {
            stop()
            skip(error)
            return
        }
        if (!isRecoverable(error)) {
            if (recovering) Log.d(TAG, "Stopping recovery: not a network error (${error.errorCodeName})")
            stop()
            return
        }

        if (!recovering) {
            recovering = true
            attempt = 0
        }

        if (attempt >= RETRY_DELAYS_MS.size) {
            Log.w(TAG, "Giving up automatic recovery after $attempt attempts")
            stop()
            return
        }

        val delay = RETRY_DELAYS_MS[attempt++]
        Log.d(TAG, "Network error (${error.errorCodeName}), retry $attempt/${RETRY_DELAYS_MS.size} in ${delay / 1000} s")
        handler.removeCallbacks(retry)
        handler.postDelayed(retry, delay)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_READY) {
            if (recovering) Log.d(TAG, "Recovered after $attempt attempt(s)")
            stop()
            skips = 0
        }
    }

    fun release() {
        stop()
        player.removeListener(this)
        try {
            connectivityManager?.unregisterNetworkCallback(networkCallback)
        } catch (e: RuntimeException) {
            // Not registered
        }
    }

    private fun tryRecover() {
        // Re-preparing resumes from the current position; a failure lands in onPlayerError again
        if (player.playerError != null) player.prepare()
    }

    private fun skip(error: PlaybackException) {
        if (skips >= MAX_SKIPS || !player.hasNextMediaItem()) {
            Log.w(TAG, "Unreadable song (${error.errorCodeName}), not skipping: $skips skipped in a row")
            return
        }
        skips++
        Log.d(TAG, "Unreadable song (${error.errorCodeName}), skipping to the next ($skips in a row)")
        player.seekToNextMediaItem()
        player.prepare()
    }

    private fun stop() {
        recovering = false
        attempt = 0
        handler.removeCallbacks(retry)
    }

    private fun isRecoverable(error: PlaybackException): Boolean = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> true
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> responseCode(error) in SERVER_BUSY
        else -> false
    }

    private fun isSongUnreadable(error: PlaybackException): Boolean = error.errorCode in UNREADABLE

    // The HTTP status a bad-status error carries, or null
    private fun responseCode(error: Throwable): Int? {
        var cause: Throwable? = error
        while (cause != null) {
            if (cause is HttpDataSource.InvalidResponseCodeException) return cause.responseCode
            cause = cause.cause
        }
        return null
    }

    companion object {
        private const val TAG = "PlaybackRecovery"

        // About five minutes in total
        private val RETRY_DELAYS_MS = longArrayOf(2_000, 5_000, 10_000, 20_000, 30_000, 60_000, 60_000, 60_000, 60_000)

        // A server restarting or overloaded (Navidrome, a reverse proxy in front of it)
        private val SERVER_BUSY = setOf(502, 503, 504)

        // Errors of the song itself: another try reads the same bytes
        private val UNREADABLE = setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        )

        // Unreadable songs skipped in a row before the player is left in its error state
        const val MAX_SKIPS = 3
    }
}
