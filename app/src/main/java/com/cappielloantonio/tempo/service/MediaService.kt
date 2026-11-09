package com.cappielloantonio.tempo.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent.FLAG_IMMUTABLE
import android.app.PendingIntent.FLAG_UPDATE_CURRENT
import android.app.TaskStackBuilder
import android.content.Intent
import android.content.res.Resources
import android.media.audiofx.AudioEffect
import android.net.Network
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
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
import com.cappielloantonio.tempo.util.AppLocale
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.CoverUri
import com.cappielloantonio.tempo.util.DownloadUtil
import com.cappielloantonio.tempo.util.DynamicMediaSourceFactory
import com.cappielloantonio.tempo.util.MappingUtil
import com.cappielloantonio.tempo.util.MediaSubtitle
import com.cappielloantonio.tempo.util.MusicUtil
import com.cappielloantonio.tempo.util.NetworkMonitor
import com.cappielloantonio.tempo.util.PlaybackSpeed
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.util.SleepTimerManager
import androidx.media3.common.MimeTypes
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import kotlin.random.Random

private const val TAG = "MediaService"

private const val RESUME_CHANNEL_ID = "playback_resume"
private const val RESUME_NOTIFICATION_ID = 0x7e

// How long the pre-cache waits for the player's events to settle (code health PB-12)
private const val PRELOAD_DEBOUNCE_MS = 500L

// How often the position is saved while playing (code health PB-8)
internal const val POSITION_SAVE_MS = 30_000L

// How far the player's back and on buttons move, as in video players
internal const val SEEK_INCREMENT_MS = 10_000L

/** The player's back and on buttons (exo_rew, exo_ffwd) move by SEEK_INCREMENT_MS; Media3's own are 5 s back, 15 s on. */
@UnstableApi
internal fun ExoPlayer.Builder.withSeekIncrements(): ExoPlayer.Builder =
    setSeekBackIncrementMs(SEEK_INCREMENT_MS).setSeekForwardIncrementMs(SEEK_INCREMENT_MS)

/**
 * The playback service: the ExoPlayer, its listener (scrobbling, continuous play, resume point,
 * shuffle/repeat), error recovery, and the media session with shuffle and repeat buttons in its
 * notification. (Until 2026-10-19 this was BasePlaybackService plus one MediaService per flavor;
 * the tempo flavor's added Cast and Android Auto. Tempo's own, not Tempus's BaseMediaService:
 * archive/handoff/PHASE_B_PLAN.md, F2.)
 */
@UnstableApi
class MediaService : MediaLibraryService() {
    companion object {
        // Whether the service exists: browsers then connect at once, not after the first frame (MediaManager, PERF-3)
        @Volatile
        private var running = false

        @JvmStatic
        fun isRunning(): Boolean = running

        /**
         * Whether swiping the app away leaves the service running: only while music plays, is
         * loading, or PlaybackRecovery is retrying a network error. ExoPlayer keeps playWhenReady
         * on at the end of the queue and after an error recovery gave up, so the service and its
         * stale notification stayed until the system killed the process (v1 review PB-4).
         */
        @JvmStatic
        fun keepsRunningWhenSwipedAway(playWhenReady: Boolean, items: Int, state: Int, recovering: Boolean): Boolean =
            playWhenReady && items > 0 && (state == Player.STATE_READY || state == Player.STATE_BUFFERING || recovering)
    }

    // The player's audio session as announced to equalizer apps; unset while there is none
    private var audioSessionId: Int = C.AUDIO_SESSION_ID_UNSET

    private lateinit var player: ExoPlayer
    private lateinit var mediaLibrarySession: MediaLibrarySession
    private lateinit var playbackRecovery: PlaybackRecovery
    private lateinit var modeButtons: NotificationModeButtons
    private var customLayout = ImmutableList.of<CommandButton>()

    private val locale = AppLocale.Holder()

    // Its notifications and messages in the in-app language on Android 11 and 12 too (v1 review UTIL-3)
    override fun getResources(): Resources = locale.resources(baseContext, super.getResources())

    override fun onCreate() {
        super.onCreate()
        running = true

        initializePlayer()
        modeButtons = NotificationModeButtons(this)
        initializeMediaLibrarySession()
        initializePlayerListener()
        playbackRecovery = PlaybackRecovery(this, player)
        // A song the server no longer has: say so and play the next (plan Task 4.8)
        player.addListener(ServerItemGone.Skipper(player) {
            Toast.makeText(this, R.string.library_item_gone, Toast.LENGTH_LONG).show()
        })
        refreshModeButtons()
        initializeSleepTimer()
        NetworkMonitor.listen(this, networkListener)
        // Until the tracker is built (downloadsChanged stops it then)
        if (DownloadUtil.trackerIfBuilt() == null) {
            DownloadChanges.listen(downloadsChanged)
            // Built just before the listener was there: its news went to nobody
            downloadsChanged.run()
        }
        setListener(foregroundBlockedListener)
    }

    // Android 12+ refuses a foreground start from the background (a resumption from a headset can
    // be one): a notification to tap instead of a silent failure (code health PB-13)
    private val foregroundBlockedListener = object : Listener {
        override fun onForegroundServiceStartNotAllowedException() {
            Log.w(TAG, "Playback could not start in the foreground from the background")
            val manager = getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(RESUME_CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(RESUME_CHANNEL_ID, getString(R.string.playback_resume_channel), NotificationManager.IMPORTANCE_LOW)
                )
            }
            val notification = NotificationCompat.Builder(this@MediaService, RESUME_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_play)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.playback_resume_blocked))
                .setContentIntent(openAppIntent())
                .setAutoCancel(true)
                .build()
            try {
                manager.notify(RESUME_NOTIFICATION_ID, notification)
            } catch (e: SecurityException) {
                // Notifications not allowed: the log above is all there is
            }
        }
    }

    override fun onGetSession(controllerInfo: ControllerInfo): MediaLibrarySession {
        return mediaLibrarySession
    }

    // The notification's shuffle/repeat buttons follow the player's modes, however they changed
    private fun refreshModeButtons() {
        customLayout = modeButtons.layout(player)
        mediaLibrarySession.setCustomLayout(customLayout)
    }

    /** The custom commands the app's own controller may send (onConnect adds them). */
    private fun appSessionCommands(session: MediaSession, controller: ControllerInfo): List<SessionCommand> {
        if (controller.packageName != packageName || session.isMediaNotificationController(controller)) {
            return emptyList()
        }
        return listOf(
            SessionCommand(Constants.CUSTOM_COMMAND_PLAY_NEXT, Bundle.EMPTY),
            SessionCommand(Constants.CUSTOM_COMMAND_SET_SHUFFLE_ORDER, Bundle.EMPTY),
        )
    }

    /** Runs an app command from onCustomCommand; null when the command isn't one. */
    private fun handleAppCommand(command: SessionCommand, args: Bundle): ListenableFuture<SessionResult>? {
        when (command.customAction) {
            Constants.CUSTOM_COMMAND_PLAY_NEXT -> requestPlayNextFixup(
                args.getInt(Constants.PLAY_NEXT_INSERT_POS, -1),
                args.getInt(Constants.PLAY_NEXT_COUNT, 0),
                args.getInt(Constants.PLAY_NEXT_TARGET_COUNT, -1)
            )
            Constants.CUSTOM_COMMAND_SET_SHUFFLE_ORDER -> {
                val order = args.getIntArray(Constants.SHUFFLE_ORDER)
                val ids = args.getStringArrayList(Constants.SHUFFLE_ORDER_IDS)
                if (order != null && ids != null) {
                    pendingShuffleOrder.offer(ids, order, SystemClock.elapsedRealtime())
                    tryApplyShuffleOrder()
                }
            }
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

            val newOrder = PlayNextOrder.splice(PlayNextOrder.playOrder(player.currentTimeline), current, req.insertPos, req.count) ?: continue
            player.setShuffleOrder(DefaultShuffleOrder(newOrder, Random.nextLong()))
            Log.d(TAG, "playNextFixup: ${req.count} item(s) moved next in the shuffle order")
        }
    }

    // A queue's stored shuffle order (switch, restore), applied once its songs are on the player
    private val pendingShuffleOrder = PendingShuffleOrder()

    private fun tryApplyShuffleOrder() {
        if (!pendingShuffleOrder.hasPending()) return
        val ids = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        val order = pendingShuffleOrder.take(ids, SystemClock.elapsedRealtime()) ?: return
        player.setShuffleOrder(DefaultShuffleOrder(order, Random.nextLong()))
        MediaManager.saveQueueState(player)
    }

    // Swiping the app away with nothing playing stops the service, so its notification goes too
    override fun onTaskRemoved(rootIntent: Intent?) {
        val recovering = this::playbackRecovery.isInitialized && playbackRecovery.isRecovering
        if (!keepsRunningWhenSwipedAway(player.playWhenReady, player.mediaItemCount, player.playbackState, recovering)) {
            stopSelf()
        }
    }

    private var destroyed = false

    override fun onDestroy() {
        destroyed = true
        running = false
        preloadHandler.removeCallbacks(preloadNow)
        // Where the queue was left, also when the service goes while playing (code health PB-8)
        positionSaver.removeCallbacks(savePosition)
        if (player.mediaItemCount > 0) MediaManager.saveQueueState(player)
        QueuePreloader.cancel()
        NetworkMonitor.unlisten(this, networkListener)
        DownloadChanges.stop(downloadsChanged)
        SleepTimerManager.getInstance().detachPlayer()
        SleepTimerManager.getInstance().setServiceActionListener(null)
        if (this::playbackRecovery.isInitialized) playbackRecovery.release()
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
            // Music, so the system ducks and routes it as music (DEFAULT says "unknown")
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setLoadControl(initializeLoadControl())
            .withSeekIncrements()
            .build()

        // Restored here, where every change is also saved (the player listener), so a mode set
        // from the notification survives a restart too
        player.shuffleModeEnabled = Preferences.isShuffleModeEnabled()
        player.repeatMode = Preferences.getRepeatMode()
        // The saved speed and pitch, for playback started without the app's player screen (e.g. from
        // the notification)
        player.playbackParameters = PlaybackSpeed.parameters(Preferences.getPlaybackSpeed())

        announceAudioSession(player.audioSessionId)
    }

    // Equalizer apps (the phone's own, opened from its settings; Tempo has none) work on the audio
    // sessions players announce, and apply what was set for this app to them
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

    // Opens the app (the session's activity, the resume notification)
    private fun openAppIntent() = TaskStackBuilder.create(this).run {
        addNextIntent(Intent(this@MediaService, MainActivity::class.java))
        getPendingIntent(0, FLAG_IMMUTABLE or FLAG_UPDATE_CURRENT)
    }

    private fun initializeMediaLibrarySession() {
        mediaLibrarySession =
            MediaLibrarySession.Builder(this, player, sessionCallback)
                .setSessionActivity(openAppIntent())
                // Media3's own loader, as the session builds it, but on the API's connections: the
                // notification's cover went through HttpURLConnection, a connection of its own.
                // Items carry tempo://cover/ addresses, without credentials, resolved here (NET-1)
                .setBitmapLoader(
                    CacheBitmapLoader(
                        DataSourceBitmapLoader(
                            checkNotNull(DataSourceBitmapLoader.DEFAULT_EXECUTOR_SERVICE.get()),
                            CoverUri.resolving(DefaultDataSource.Factory(this, OkHttpDataSource.Factory(SubsonicHttpClient.artworkClient))),
                            /* options= */ null,
                            // A cover that came bigger (a server that ignores size=) is scaled down
                            // as it is decoded, not held in full in the session
                            MappingUtil.SESSION_ARTWORK_MAX
                        )
                    )
                )
                .build()
    }

    // While playing, where the queue is gets saved every POSITION_SAVE_MS: a process killed mid-song
    // came back at the last pause or track change, minutes earlier (code health PB-8). A position
    // alone goes to queue_resume, which no screen observes (QueueManager.saveState)
    private val positionSaver = Handler(Looper.getMainLooper())
    private val savePosition = object : Runnable {
        override fun run() {
            MediaManager.saveQueueState(player)
            positionSaver.postDelayed(this, POSITION_SAVE_MS)
        }
    }


    /** Saves shuffle and repeat (restored on start) and refreshes the notification's buttons. */
    private val playerModesListener = object : Player.Listener {
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            Preferences.setShuffleModeEnabled(shuffleModeEnabled)
            MediaManager.saveQueueState(player)
            refreshModeButtons()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            Preferences.setRepeatMode(repeatMode)
            MediaManager.saveQueueState(player)
            refreshModeButtons()
        }
    }

    private fun initializePlayerListener() {
        player.addListener(playerModesListener)
        player.addListener(queueListener)
    }

    /** Scrobbles, history, the queue's saved state, continuous play, pre-cache and the sleep timer's end of track. */
    @VisibleForTesting
    internal val queueListener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            tryApplyPlayNextFixup()
            tryApplyShuffleOrder()
            preloadQueue()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (mediaItem == null) return

            // REPEAT too: a repeat-one replay was marked by onPositionDiscontinuity before PB-10
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK || reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                MediaManager.setLastPlayedTimestamp(mediaItem)
            }
            MediaManager.saveQueueState(player)
            preloadQueue()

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
            positionSaver.removeCallbacks(savePosition)
            if (!isPlaying) {
                MediaManager.saveQueueState(player)
            } else {
                MediaManager.scrobble(player.currentMediaItem, false)
                positionSaver.postDelayed(savePosition, POSITION_SAVE_MS)
            }
        }

        // The pre-cache waits for the song playing to be loaded (QueuePreloader)
        override fun onIsLoadingChanged(isLoading: Boolean) {
            if (!isLoading) preloadQueue()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            super.onPlaybackStateChanged(playbackState)
            if (playbackState == Player.STATE_READY) preloadQueue()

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
                // The new song is marked last played by onMediaItemTransition (REASON_AUTO): it was
                // written twice on every automatic track change (v1 review PB-10)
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
    }

    // The sleep timer's fade and pause happen here, with or without the player screen (Tempus #730)
    private fun initializeSleepTimer() {
        val sleepTimer = SleepTimerManager.getInstance()
        sleepTimer.setServiceActionListener(object : SleepTimerManager.ServiceActionListener {
            override fun onExpired() {
                sleepTimer.startFadeOutThenPause(player)
            }

            override fun onEndOfTrackArmed() {
                sleepTimer.armEndOfTrackFadePoller(player)
            }
        })
        // Armed before the service (re)started, e.g. restored after the process was killed
        if (sleepTimer.isEndOfTrack) sleepTimer.armEndOfTrackFadePoller(player)
    }

    // Pre-cache of the next queue tracks (Tempus #866). A burst of events (a transition fires a
    // timeline change, a track change and a state change) makes one call, a moment later (PB-12)
    private val preloadHandler = Handler(Looper.getMainLooper())
    private val preloadNow = Runnable { QueuePreloader.preload(this, player) }

    private fun preloadQueue() {
        preloadHandler.removeCallbacks(preloadNow)
        preloadHandler.postDelayed(preloadNow, PRELOAD_DEBOUNCE_MS)
    }

    /** The session's callback, which tests call as a controller would. */
    @VisibleForTesting
    internal val sessionCallback: MediaLibrarySession.Callback by lazy { SessionCallback() }

    private inner class SessionCallback : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: ControllerInfo
        ): MediaSession.ConnectionResult {
            // Not super.onConnect: since Media3 1.11 that is an empty marker result. This default gives trusted
            // controllers (this app, the system) everything and any other app read access
            val connectionResult = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller).build()
            val availableSessionCommands = connectionResult.availableSessionCommands.buildUpon()

            // Without these the notification's buttons send commands the session refuses
            modeButtons.sessionCommands.forEach { availableSessionCommands.add(it) }
            // and the app's own (play next under shuffle)
            appSessionCommands(session, controller).forEach { availableSessionCommands.add(it) }

            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(availableSessionCommands.build())
                .setAvailablePlayerCommands(connectionResult.availablePlayerCommands)
                .setCustomLayout(modeButtons.layout(session.player))
                .build()
        }

        // Play pressed with an empty player and no app (a headset, the system's media controls,
        // MediaButtonReceiver): the current queue, where it was left (code health PB-6)
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val answer = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            MediaManager.loadForService { loaded ->
                // The service may have gone while the queue loaded
                if (destroyed) {
                    answer.setException(IllegalStateException("The service was destroyed"))
                    return@loadForService
                }
                if (loaded == null) {
                    answer.setException(UnsupportedOperationException("No queue to resume"))
                    return@loadForService
                }
                player.shuffleModeEnabled = loaded.queue.shuffle
                player.repeatMode = loaded.queue.repeatMode
                loaded.order?.let { order ->
                    pendingShuffleOrder.offer(loaded.items.map { it.mediaId }, order, SystemClock.elapsedRealtime())
                }
                answer.set(MediaSession.MediaItemsWithStartPosition(loaded.items, loaded.index, loaded.positionMs))
            }
            return answer
        }

        override fun onPostConnect(session: MediaSession, controller: ControllerInfo) {
            if (!customLayout.isEmpty() && controller.controllerVersion != 0) {
                ignoreFuture(mediaLibrarySession.setCustomLayout(controller, customLayout))
            }
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            handleAppCommand(customCommand, args)?.let { return it }

            // The layout follows through playerModesListener
            if (!modeButtons.handle(player, customCommand.customAction)) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: ControllerInfo,
            mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> {
            // Only the app and the system's own controllers (media controls, notification, trusted
            // system apps) may put songs on the player; any other app's address is refused (PB-13)
            if (!mayAddItems(mediaSession, controller)) {
                return Futures.immediateFailedFuture(UnsupportedOperationException("${controller.packageName} may not add items"))
            }
            // An item with no address (a play-from-search or a media id from an assistant) built a
            // MediaItem the player can't load: checkNotNull(localConfiguration) failed when it was
            // set. Nothing searches or looks ids up here, so they are dropped (v1 review PB-5)
            val playable = mediaItems.filter { it.requestMetadata.mediaUri != null }
            if (playable.isEmpty()) {
                return Futures.immediateFailedFuture(UnsupportedOperationException("No item with an address to play"))
            }
            val updatedMediaItems = playable.map { mediaItem ->
                val mediaMetadata = mediaItem.mediaMetadata

                // No artist stays blank: the old fallback to the "uri" extra (from radio items)
                // showed a song's tempo://song/ address instead (v1 review PB-9)
                val artist = mediaMetadata.artist ?: ""
                val newMetadata = mediaMetadata.buildUpon()
                    .setArtist(artist)
                    // The phone's own player shows this under the title; left to itself, some
                    // phones ran the artist and album together with no space. Android reads the
                    // subtitle only beside a display title, so that is set too
                    .setDisplayTitle(mediaMetadata.displayTitle ?: mediaMetadata.title)
                    .setSubtitle(mediaMetadata.subtitle ?: MediaSubtitle.of(artist, mediaMetadata.albumTitle))
                    .build()

                mediaItem.buildUpon()
                    .setUri(mediaItem.requestMetadata.mediaUri)
                    .setMediaMetadata(newMetadata)
                    .setMimeType(MimeTypes.BASE_TYPE_AUDIO)
                    .build()
            }
            return Futures.immediateFuture(updatedMediaItems)
        }

        // Media3's own onSetMediaItems keeps the start index, which pointed into the list before
        // onAddMediaItems dropped the items with no address: it moves with them, to the same song
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val playable = { item: MediaItem -> item.requestMetadata.mediaUri != null }
            return Futures.transform(onAddMediaItems(mediaSession, controller, mediaItems), { added ->
                if (startIndex == C.INDEX_UNSET || startIndex !in mediaItems.indices) {
                    MediaSession.MediaItemsWithStartPosition(added, startIndex, startPositionMs)
                } else {
                    val kept = mediaItems.subList(0, startIndex).count(playable)
                    val sameSong = playable(mediaItems[startIndex])
                    MediaSession.MediaItemsWithStartPosition(
                        added,
                        kept.coerceAtMost(added.size - 1),
                        if (sameSong) startPositionMs else C.TIME_UNSET
                    )
                }
            }, MoreExecutors.directExecutor())
        }
    }

    private fun mayAddItems(session: MediaSession, controller: ControllerInfo): Boolean =
        controller.packageName == packageName || controller.isTrusted || session.isMediaNotificationController(controller)

    private fun ignoreFuture(customLayout: ListenableFuture<SessionResult>) {
        /* Do nothing. */
    }

    // Moving on or off Wi-Fi re-checks the pre-cache: preload() stops it on a metered network
    // (when Wi-Fi only) and restarts it on an unmetered one (NetworkMonitor, code health NET-4)
    private val networkListener = NetworkMonitor.Listener { before, now ->
        if (now.unmetered != before.unmetered || !now.online) preloadQueue()
    }

    // The pre-cache waits for the downloads to be read at start-up (v1 review PB-8): once the tracker
    // is built it runs again, and stops listening (each download's change would rerun it otherwise)
    private val downloadsChanged: Runnable = object : Runnable {
        override fun run() {
            if (DownloadUtil.trackerIfBuilt() == null) return
            DownloadChanges.stop(this)
            preloadQueue()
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
