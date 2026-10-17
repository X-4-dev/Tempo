package com.cappielloantonio.tempo.service

import android.app.PendingIntent.FLAG_IMMUTABLE
import android.app.PendingIntent.FLAG_UPDATE_CURRENT
import android.app.TaskStackBuilder
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import android.widget.Toast
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.ui.activity.MainActivity
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.DownloadUtil
import com.cappielloantonio.tempo.util.DynamicMediaSourceFactory
import com.cappielloantonio.tempo.util.MusicUtil
import com.cappielloantonio.tempo.util.PlaybackSpeed
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.util.ReplayGainUtil
import com.cappielloantonio.tempo.util.SleepTimerManager
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlin.random.Random

private const val TAG = "BasePlaybackService"

/**
 * The playback service code every flavor shares: the ExoPlayer, its listener (scrobbling,
 * continuous play, resume point, shuffle/repeat), error recovery and the media session.
 * Each flavor's MediaService adds only what differs: Cast and Android Auto browsing
 * (src/tempo), or its own session callback without them (src/degoogled, the build without
 * Google Play services).
 *
 * Tempo's own base, not Tempus's BaseMediaService (handoff/PHASE_B_PLAN.md, F2).
 */
@UnstableApi
abstract class BasePlaybackService : MediaLibraryService() {
    companion object {
        // The player's audio session as announced to equalizer apps; unset while there is none.
        // Settings opens the equalizer on it, so changes apply to what is playing at once.
        @JvmStatic
        @Volatile
        var audioSessionId: Int = C.AUDIO_SESSION_ID_UNSET
            private set
    }

    protected lateinit var player: ExoPlayer
    protected lateinit var mediaLibrarySession: MediaLibrarySession
    private lateinit var playbackRecovery: PlaybackRecovery

    /** The flavor's session callback. */
    protected abstract fun createSessionCallback(): MediaLibrarySession.Callback

    /** After the ExoPlayer is built, before the session (e.g. the Cast player). */
    protected open fun onPlayerCreated() {}

    /** After the session and the player listener are set up. */
    protected open fun onSessionCreated() {}

    /** Before the ExoPlayer and the session are released (the flavor's own players and data). */
    protected open fun onReleasePlayers() {}

    /** Shuffle or repeat changed, from anywhere (app, notification, Android Auto): e.g. refresh the notification buttons. */
    protected open fun onPlayerModesChanged() {}

    override fun onCreate() {
        super.onCreate()

        initializePlayer()
        onPlayerCreated()
        initializeMediaLibrarySession()
        initializePlayerListener()
        playbackRecovery = PlaybackRecovery(this, player)
        // A song the server no longer has: say so and play the next (plan Task 4.8)
        player.addListener(ServerItemGone.Skipper(player) {
            Toast.makeText(this, R.string.library_item_gone, Toast.LENGTH_LONG).show()
        })
        onSessionCreated()
        initializeSleepTimer()
        registerNetworkCallback()
    }

    override fun onGetSession(controllerInfo: ControllerInfo): MediaLibrarySession {
        return mediaLibrarySession
    }

    /** The custom commands the app's own controller may send; each flavor's onConnect adds them. */
    fun appSessionCommands(session: MediaSession, controller: ControllerInfo): List<SessionCommand> {
        if (controller.packageName != packageName || session.isMediaNotificationController(controller)) {
            return emptyList()
        }
        return listOf(SessionCommand(Constants.CUSTOM_COMMAND_PLAY_NEXT, Bundle.EMPTY))
    }

    /** Runs an app command from either flavor's onCustomCommand; null when the command isn't one. */
    fun handleAppCommand(command: SessionCommand, args: Bundle): ListenableFuture<SessionResult>? {
        when (command.customAction) {
            Constants.CUSTOM_COMMAND_PLAY_NEXT -> requestPlayNextFixup(
                args.getInt(Constants.PLAY_NEXT_INSERT_POS, -1),
                args.getInt(Constants.PLAY_NEXT_COUNT, 0),
                args.getInt(Constants.PLAY_NEXT_TARGET_COUNT, -1)
            )
            else -> return null
        }
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    // "Play next" under shuffle (Tempus #910): the app inserts items at current+1 on the timeline
    // and asks for them to be moved to just after the current item in the shuffle order too. The
    // insert lands asynchronously, so requests wait here until onTimelineChanged shows the target count, or for at most
    // PlayNextOrder.REQUEST_TIMEOUT_MS.
    private data class PlayNextRequest(val insertPos: Int, val count: Int, val target: Int, val receivedAt: Long)
    private val playNextQueue = ArrayDeque<PlayNextRequest>()

    private fun requestPlayNextFixup(insertPos: Int, count: Int, target: Int) {
        if (insertPos < 0 || count <= 0 || target < 0) return
        // Only the ExoPlayer's shuffle order can be set; a Cast session plays in its own order
        if (mediaLibrarySession.player !== player) return
        playNextQueue.addLast(PlayNextRequest(insertPos, count, target, SystemClock.elapsedRealtime()))
        tryApplyPlayNextFixup()
    }

    private fun tryApplyPlayNextFixup() {
        while (playNextQueue.isNotEmpty()) {
            val req = playNextQueue.first()
            if (player.mediaItemCount < req.target) {
                // Insert not visible yet: wait for onTimelineChanged, unless it should have landed long ago
                if (!PlayNextOrder.isExpired(req.receivedAt, SystemClock.elapsedRealtime())) return
                Log.d(TAG, "playNextFixup: dropping a request whose insert never landed")
                playNextQueue.removeFirst()
                continue
            }
            playNextQueue.removeFirst()

            // A count that drifted means a stale request; with shuffle off, play order is the timeline
            if (player.mediaItemCount != req.target || !player.shuffleModeEnabled) continue
            val current = player.currentMediaItemIndex
            if (current == C.INDEX_UNSET || req.insertPos + req.count > req.target) continue

            val timeline = player.currentTimeline
            val playOrder = ArrayList<Int>(req.target)
            var w = timeline.getFirstWindowIndex(true)
            while (w != C.INDEX_UNSET) {
                playOrder.add(w)
                w = timeline.getNextWindowIndex(w, Player.REPEAT_MODE_OFF, true)
            }

            val newOrder = PlayNextOrder.splice(playOrder, current, req.insertPos, req.count) ?: continue
            player.setShuffleOrder(DefaultShuffleOrder(newOrder, Random.nextLong()))
            Log.d(TAG, "playNextFixup: ${req.count} item(s) moved next in the shuffle order")
        }
    }

    // Swiping the app away with nothing playing stops the service, so its notification goes too
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession.player

        if (!player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        QueuePreloader.cancel()
        unregisterNetworkCallback()
        SleepTimerManager.getInstance().detachPlayer()
        SleepTimerManager.getInstance().setServiceActionListener(null)
        if (this::playbackRecovery.isInitialized) playbackRecovery.release()
        onReleasePlayers()
        closeAudioSession()
        player.release()
        mediaLibrarySession.release()
        clearListener()
        super.onDestroy()
    }

    private fun initializePlayer() {
        player = ExoPlayer.Builder(this)
            .setRenderersFactory(DownloadUtil.buildRenderersFactory(this, false))
            .setMediaSourceFactory(DynamicMediaSourceFactory(this))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setLoadControl(initializeLoadControl())
            .build()

        // Restored here, where every change is also saved (the player listener), so a mode set
        // from the notification or Android Auto survives a restart too
        player.shuffleModeEnabled = Preferences.isShuffleModeEnabled()
        player.repeatMode = Preferences.getRepeatMode()
        // The saved speed and pitch, for playback started without the app's player screen (e.g. Android
        // Auto); each item then gets them, or normal speed for radio, in onMediaItemTransition
        player.playbackParameters = PlaybackSpeed.parameters(Preferences.getPlaybackSpeed())

        announceAudioSession(player.audioSessionId)
    }

    // Equalizer apps (Settings > Equalizer opens the system's) work on the audio sessions players
    // announce, and apply what was set for this app to them (as Tempus's external equalizer does)
    private fun announceAudioSession(sessionId: Int) {
        if (sessionId == audioSessionId) return
        closeAudioSession()
        if (sessionId == C.AUDIO_SESSION_ID_UNSET) return

        sendBroadcast(
            Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
                .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
                .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
                .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
        )
        audioSessionId = sessionId
    }

    private fun closeAudioSession() {
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET) return

        sendBroadcast(
            Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
                .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
                .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
        )
        audioSessionId = C.AUDIO_SESSION_ID_UNSET
    }

    private fun initializeMediaLibrarySession() {
        val sessionActivityPendingIntent =
            TaskStackBuilder.create(this).run {
                addNextIntent(Intent(this@BasePlaybackService, MainActivity::class.java))
                getPendingIntent(0, FLAG_IMMUTABLE or FLAG_UPDATE_CURRENT)
            }

        mediaLibrarySession =
            MediaLibrarySession.Builder(this, player, createSessionCallback())
                .setSessionActivity(sessionActivityPendingIntent)
                // Media3's own loader, as the session builds it, but on the API's connections: the
                // notification's cover went through HttpURLConnection, a connection of its own
                .setBitmapLoader(
                    CacheBitmapLoader(
                        DataSourceBitmapLoader(
                            checkNotNull(DataSourceBitmapLoader.DEFAULT_EXECUTOR_SERVICE.get()),
                            DefaultDataSource.Factory(this, OkHttpDataSource.Factory(SubsonicHttpClient.artworkClient))
                        )
                    )
                )
                .build()
    }

    /**
     * Saves shuffle and repeat (restored on start) and refreshes the notification's buttons. On every
     * player the session uses: the ExoPlayer here, and the Cast player in the cast flavor.
     */
    protected val playerModesListener = object : Player.Listener {
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            Preferences.setShuffleModeEnabled(shuffleModeEnabled)
            onPlayerModesChanged()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            Preferences.setRepeatMode(repeatMode)
            onPlayerModesChanged()
        }
    }

    // The saved speed for music and podcasts; radio always at normal speed (a live stream can't go faster)
    private fun applyPlaybackParameters(mediaItem: MediaItem) {
        player.playbackParameters =
            if (MusicUtil.isRadio(mediaItem.mediaMetadata)) PlaybackParameters.DEFAULT else PlaybackSpeed.parameters(Preferences.getPlaybackSpeed())
    }

    private fun initializePlayerListener() {
        player.addListener(playerModesListener)
        player.addListener(object : Player.Listener {
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                tryApplyPlayNextFixup()
                preloadQueue()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (mediaItem == null) return

                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK || reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    MediaManager.setLastPlayedTimestamp(mediaItem)
                }
                preloadQueue()
                applyPlaybackParameters(mediaItem)

                // End of track: the song ended before the fade finished (or its length was unknown), so
                // stop here, at the start of the next one, or of the same one again with repeat one.
                // Paused first: cancelling puts back the volume of a fade in progress, which would
                // otherwise play the next song loud for a moment.
                val songEnded = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                if (songEnded && SleepTimerManager.getInstance().isEndOfTrack) {
                    player.pause()
                    SleepTimerManager.getInstance().cancelTimer()
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                // Not while the sleep timer fades: it would jump back up; the fade re-applies it at the end
                if (!SleepTimerManager.getInstance().isFading) ReplayGainUtil.setReplayGain(player, tracks)
                // Not for a paused player: restoring the queue at start-up, or after the service was
                // stopped, told the server a song was playing that wasn't. onIsPlayingChanged reports
                // it when it starts.
                if (player.playWhenReady) MediaManager.scrobble(player.currentMediaItem, false)

                MediaManager.continuousPlayIfQueueEnds(player)
            }

            // Turning repeat all off (or shuffle on or off) on the last track to play leaves nothing
            // after it, so the queue is topped up then too
            override fun onRepeatModeChanged(repeatMode: Int) {
                MediaManager.continuousPlayIfQueueEnds(player)
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                MediaManager.continuousPlayIfQueueEnds(player)
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                announceAudioSession(audioSessionId)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) {
                    MediaManager.setResumePoint(
                        player.currentMediaItem,
                        player.currentPosition
                    )
                } else {
                    MediaManager.scrobble(player.currentMediaItem, false)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                super.onPlaybackStateChanged(playbackState)

                if (!player.hasNextMediaItem() &&
                    playbackState == Player.STATE_ENDED &&
                    MusicUtil.isMusic(player.mediaMetadata)
                ) {
                    MediaManager.scrobble(player.currentMediaItem, true)
                    MediaManager.saveChronology(player.currentMediaItem)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                super.onPositionDiscontinuity(oldPosition, newPosition, reason)

                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    if (MusicUtil.isMusic(oldPosition.mediaItem?.mediaMetadata)) {
                        MediaManager.scrobble(oldPosition.mediaItem, true)
                        MediaManager.saveChronology(oldPosition.mediaItem)
                    }

                    if (MusicUtil.isMusic(newPosition.mediaItem?.mediaMetadata)) {
                        MediaManager.setLastPlayedTimestamp(newPosition.mediaItem)
                    }
                } else if (reason == Player.DISCONTINUITY_REASON_SEEK && oldPosition.mediaItemIndex != newPosition.mediaItemIndex) {
                    // A skip to another track: scrobble the one being left if enough of it was played
                    if (MusicUtil.isMusic(oldPosition.mediaItem?.mediaMetadata)) {
                        val durationMs = (oldPosition.mediaItem?.mediaMetadata?.extras?.getInt("duration") ?: 0).toLong() * 1000L
                        if (MediaManager.meetsScrobbleThreshold(oldPosition.positionMs, durationMs)) {
                            MediaManager.scrobble(oldPosition.mediaItem, true)
                            MediaManager.saveChronology(oldPosition.mediaItem)
                        }
                    }
                }
            }
        })
    }

    // The sleep timer's fade and pause happen here, with or without the player screen (Tempus #730)
    private fun initializeSleepTimer() {
        val sleepTimer = SleepTimerManager.getInstance()
        sleepTimer.setServiceActionListener(object : SleepTimerManager.ServiceActionListener {
            override fun onExpired() {
                sleepTimer.startFadeOutThenPause(mediaLibrarySession.player, restoreVolumeAfterFade())
            }

            override fun onEndOfTrackArmed() {
                sleepTimer.armEndOfTrackFadePoller(mediaLibrarySession.player, restoreVolumeAfterFade())
            }
        })
        // Armed before the service (re)started, e.g. restored after the process was killed
        if (sleepTimer.isEndOfTrack) sleepTimer.armEndOfTrackFadePoller(mediaLibrarySession.player, restoreVolumeAfterFade())
    }

    // After a fade the local player gets the ReplayGain of the song now current (the song may have
    // changed during the fade); null leaves another player (Cast) at its volume from before the fade
    private fun restoreVolumeAfterFade(): Runnable? {
        if (mediaLibrarySession.player !== player) return null
        return Runnable { ReplayGainUtil.setReplayGain(player, player.currentTracks) }
    }

    // Pre-cache of the next queue tracks (Tempus #866): only for the local player; a Cast device streams itself
    private fun preloadQueue() {
        if (mediaLibrarySession.player === player) QueuePreloader.preload(this, player)
    }

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var wasUnmetered: Boolean? = null

    // Moving on or off Wi-Fi re-checks the pre-cache: preload() stops it on a metered network
    // (when Wi-Fi only) and restarts it on an unmetered one
    private fun registerNetworkCallback() {
        val connectivityManager = getSystemService(ConnectivityManager::class.java) ?: return
        val mainHandler = Handler(Looper.getMainLooper())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val unmetered = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                if (unmetered == wasUnmetered) return
                wasUnmetered = unmetered
                mainHandler.post { preloadQueue() }
            }

            override fun onLost(network: Network) {
                wasUnmetered = null
                mainHandler.post { preloadQueue() }
            }
        }
        try {
            connectivityManager.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (e: RuntimeException) {
            Log.w(TAG, "Network callback not registered: $e")
        }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        try {
            getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Network callback not unregistered: $e")
        }
    }

    private fun initializeLoadControl(): DefaultLoadControl {
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                (DefaultLoadControl.DEFAULT_MIN_BUFFER_MS * Preferences.getBufferingStrategy()).toInt(),
                (DefaultLoadControl.DEFAULT_MAX_BUFFER_MS * Preferences.getBufferingStrategy()).toInt(),
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            )
            .build()
    }
}
