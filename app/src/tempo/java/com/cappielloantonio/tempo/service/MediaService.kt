package com.cappielloantonio.tempo.service

import android.util.Log
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.cappielloantonio.tempo.repository.AutomotiveRepository
import com.cappielloantonio.tempo.util.Preferences
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability

// The tempo flavor's service: the shared player and session (BasePlaybackService)
// plus Cast and Android Auto browsing
@UnstableApi
class MediaService : BasePlaybackService(), SessionAvailabilityListener {
    private lateinit var automotiveRepository: AutomotiveRepository
    private lateinit var castPlayer: CastPlayer
    private lateinit var sessionCallback: MediaLibrarySessionCallback

    override fun createSessionCallback(): MediaLibrarySession.Callback {
        sessionCallback = MediaLibrarySessionCallback(this, automotiveRepository)
        return sessionCallback
    }

    // The notification's shuffle/repeat buttons follow a change made in the app or Android Auto
    override fun onPlayerModesChanged() {
        mediaLibrarySession.setCustomLayout(sessionCallback.buildCustomLayout(mediaLibrarySession.player))
    }

    override fun onPlayerCreated() {
        automotiveRepository = AutomotiveRepository()
        initializeCastPlayer()
    }

    override fun onSessionCreated() {
        setPlayer(
                null,
                if (this::castPlayer.isInitialized && castPlayer.isCastSessionAvailable) castPlayer else player
        )
    }

    override fun onReleasePlayers() {
        if (this::castPlayer.isInitialized) castPlayer.setSessionAvailabilityListener(null)
        if (this::castPlayer.isInitialized) castPlayer.removeListener(playerModesListener)
        if (this::castPlayer.isInitialized) castPlayer.release()
        automotiveRepository.deleteMetadata()
    }

    private fun initializeCastPlayer() {
        if (GoogleApiAvailability.getInstance()
                        .isGooglePlayServicesAvailable(this) == ConnectionResult.SUCCESS
        ) {
            // Play services can be there yet fail to load the Cast module (while it updates):
            // getSharedInstance then threw and the playback service never started. No casting then.
            val castContext = try {
                CastContext.getSharedInstance(this)
            } catch (e: RuntimeException) {
                Log.w("MediaService", "Cast unavailable", e)
                return
            }
            castPlayer = CastPlayer(castContext)
            castPlayer.setSessionAvailabilityListener(this)
            // Shuffle/repeat changed while casting are saved and shown in the notification too
            castPlayer.addListener(playerModesListener)
        }
    }

    private fun getQueueFromPlayer(player: Player): List<MediaItem> {
        val queue = mutableListOf<MediaItem>()
        for (i in 0 until player.mediaItemCount) {
            queue.add(player.getMediaItemAt(i))
        }
        return queue
    }

    private fun transferPlayback(oldPlayer: Player, newPlayer: Player) {
        val queue = getQueueFromPlayer(oldPlayer)
        val index = oldPlayer.currentMediaItemIndex
        val position = oldPlayer.currentPosition
        val playWhenReady = oldPlayer.playWhenReady

        // Back on the phone: a repeat mode changed while casting was saved, so the local player takes
        // it up (shuffle can't change on the Cast player, so the saved one is still the local one)
        if (newPlayer === player) {
            player.shuffleModeEnabled = Preferences.isShuffleModeEnabled()
            player.repeatMode = Preferences.getRepeatMode()
        }

        setPlayer(oldPlayer, newPlayer)

        // A cast session can end with the remote queue already cleared; handing that empty queue
        // over would wipe the local one, so the new player keeps what it has
        if (queue.isEmpty()) return

        newPlayer.setMediaItems(queue, index, position)
        newPlayer.playWhenReady = playWhenReady
        newPlayer.prepare()
    }

    private fun setPlayer(oldPlayer: Player?, newPlayer: Player) {
        if (oldPlayer === newPlayer) return
        oldPlayer?.stop()
        mediaLibrarySession.player = newPlayer
        // The notification's buttons show the modes of the player now in use
        onPlayerModesChanged()
    }

    override fun onCastSessionAvailable() {
        transferPlayback(player, castPlayer)
    }

    override fun onCastSessionUnavailable() {
        transferPlayback(castPlayer, player)
    }
}
