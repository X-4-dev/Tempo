package com.cappielloantonio.tempo.service

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import com.cappielloantonio.tempo.subsonic.ServerAddress
import com.cappielloantonio.tempo.util.NetworkMonitor
import com.cappielloantonio.tempo.util.TailscaleStatus
import java.io.EOFException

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
    private val context = context.applicationContext
    private var recovering = false
    private var released = false

    /** Whether a network error is being retried: the service stays when the app is swiped away (PB-4). */
    val isRecovering: Boolean get() = recovering
    private var attempt = 0
    private var skips = 0
    private var songEndedTooSoon = C.INDEX_UNSET
    // This outage's Tailscale notice is up; kept through the give-up, ended by playing again or release
    private var tailscaleNoticed = false

    private val retry = Runnable { tryRecover() }

    // Playing steadily again ends the Tailscale outage; a short play is cached audio (owner, option B)
    private val playingSteadily = Runnable { clearTailscaleNotice() }

    // A network again, or another one (NetworkMonitor, code health NET-4): retry at once
    private val networkListener = NetworkMonitor.Listener { before, now ->
        if (recovering && now.online && (!before.online || before.network != now.network)) {
            Log.d(TAG, "Network available, retrying now")
            handler.removeCallbacks(retry)
            tryRecover()
        }
    }

    init {
        player.addListener(this)
        NetworkMonitor.listen(this.context, networkListener)
    }

    override fun onPlayerError(error: PlaybackException) {
        // Not steady after all: the outage goes on
        handler.removeCallbacks(playingSteadily)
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
            // Turning Tailscale on no longer resumes by itself: the notice says to press Play
            if (tailscaleNoticed) TailscaleOffNotice.show(context, gaveUp = true)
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
            // A partly cached song plays a few seconds between errors (device check 2026-11-19):
            // the notice ends only once playback has kept going, so one outage alerts once
            if (tailscaleNoticed) {
                handler.removeCallbacks(playingSteadily)
                handler.postDelayed(playingSteadily, STEADY_PLAY_MS)
            }
        }
    }

    // The queue cleared (Go to login, a queue emptied): nothing is left to press Play on, so no
    // "Turn Tailscale on, then press Play" stays behind
    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (timeline.isEmpty) clearTailscaleNotice()
    }

    // What ended too soon was at that place in the queue: another song there, or this one much later
    // (repeat all), hasn't had its retry
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        songEndedTooSoon = C.INDEX_UNSET
    }

    fun release() {
        released = true
        stop()
        clearTailscaleNotice()
        player.removeListener(this)
        NetworkMonitor.unlisten(context, networkListener)
    }

    private fun tryRecover() {
        if (player.playerError == null) return
        // The address may be what failed (NET-2): playback started at home on the local address
        // retried it for ever once the phone had left. Decided again first, then the stream opened
        // again (it is built from the address in use as it opens, SongUri)
        ServerAddress.decide { localAnswer ->
            // The service went, or something else (the user's Play) cleared the error meanwhile
            if (released || player.playerError == null) return@decide
            noticeTailscale(localAnswer == null)
            // Re-preparing resumes from the current position; a failure lands in onPlayerError again
            player.prepare()
        }
    }

    /**
     * Says Tailscale is off, once the address has been decided again: right after a network change
     * the public address is in use while the local one may answer (ServerAddress), so the first
     * error alone says nothing (Tailscale-off alert spec). Clears a notice Tailscale no longer earns
     * (on now, uninstalled, or the local address answers). Offline, or the addresses unread, says
     * nothing of Tailscale: the notice stays, so a dead zone doesn't end the outage and ask again.
     */
    private fun noticeTailscale(publicAddressInUse: Boolean) {
        if (!publicAddressInUse) {
            clearTailscaleNotice()
            return
        }
        when (TailscaleStatus.state(context)) {
            TailscaleStatus.State.OFF -> if (NetworkMonitor.state(context).online) {
                tailscaleNoticed = true
                TailscaleOffNotice.show(context, gaveUp = false)
            }
            TailscaleStatus.State.CONNECTED, TailscaleStatus.State.NOT_INSTALLED -> clearTailscaleNotice()
            TailscaleStatus.State.UNKNOWN -> {}
        }
    }

    private fun clearTailscaleNotice() {
        handler.removeCallbacks(playingSteadily)
        if (!tailscaleNoticed) return
        tailscaleNoticed = false
        TailscaleOffNotice.clear(context)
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

    private fun isSongUnreadable(error: PlaybackException): Boolean =
        error.errorCode in UNREADABLE || endedTooSoonAgain(error)

    // A truncated file: the extractor runs out of bytes, which Media3 reports as a plain read error.
    // A cut stream with no length ends the same way, so the song gets one retry, and only then is
    // it the song
    private fun endedTooSoonAgain(error: PlaybackException): Boolean {
        if (error.errorCode != PlaybackException.ERROR_CODE_IO_UNSPECIFIED) return false
        if (causes(error).none { it is EOFException }) return false

        val song = player.currentMediaItemIndex
        val again = song == songEndedTooSoon
        songEndedTooSoon = song
        return again
    }

    private fun causes(error: Throwable) = generateSequence(error) { it.cause }

    // The HTTP status a bad-status error carries, or null
    private fun responseCode(error: Throwable): Int? =
        causes(error).filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode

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

        // Playing this long without an error ends a Tailscale outage (owner's option B, 2026-11-19)
        const val STEADY_PLAY_MS = 30_000L
    }
}
