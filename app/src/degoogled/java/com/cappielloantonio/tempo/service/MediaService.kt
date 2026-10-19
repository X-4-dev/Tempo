package com.cappielloantonio.tempo.service

import android.os.Bundle
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.*
import androidx.media3.session.MediaSession.ControllerInfo
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

// The app's playback service (the degoogled build, the only one): the shared player and session
// (BasePlaybackService) plus shuffle and repeat buttons in the media notification
@UnstableApi
class MediaService : BasePlaybackService() {
    private val librarySessionCallback = CustomMediaLibrarySessionCallback()

    private lateinit var modeButtons: NotificationModeButtons

    private var customLayout = ImmutableList.of<CommandButton>()

    override fun createSessionCallback(): MediaLibrarySession.Callback = librarySessionCallback

    override fun onPlayerCreated() {
        modeButtons = NotificationModeButtons(this)
    }

    override fun onSessionCreated() {
        customLayout = modeButtons.layout(player)
        mediaLibrarySession.setCustomLayout(customLayout)
    }

    // The notification's shuffle/repeat buttons follow a change made in the app
    override fun onPlayerModesChanged() {
        customLayout = modeButtons.layout(player)
        mediaLibrarySession.setCustomLayout(customLayout)
    }

    private inner class CustomMediaLibrarySessionCallback : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: ControllerInfo
        ): MediaSession.ConnectionResult {
            val connectionResult = super.onConnect(session, controller)
            val availableSessionCommands = connectionResult.availableSessionCommands.buildUpon()

            // Without these the notification's buttons send commands the session refuses
            modeButtons.sessionCommands.forEach { availableSessionCommands.add(it) }
            // and the app's own (play next under shuffle)
            appSessionCommands(session, controller).forEach { availableSessionCommands.add(it) }

            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(availableSessionCommands.build())
                .setAvailablePlayerCommands(connectionResult.availablePlayerCommands)
                .setCustomLayout(modeButtons.layout(session.player))
                .build()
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

            // The layout follows through onPlayerModesChanged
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
            val updatedMediaItems = mediaItems.map { mediaItem ->
                val mediaMetadata = mediaItem.mediaMetadata

                val newMetadata = mediaMetadata.buildUpon()
                    .setArtist(
                        if (mediaMetadata.artist != null) mediaMetadata.artist
                        else mediaMetadata.extras?.getString("uri") ?: ""
                    )
                    .build()

                mediaItem.buildUpon()
                    .setUri(mediaItem.requestMetadata.mediaUri)
                    .setMediaMetadata(newMetadata)
                    .setMimeType(MimeTypes.BASE_TYPE_AUDIO)
                    .build()
            }
            return Futures.immediateFuture(updatedMediaItems)
        }
    }

    private fun ignoreFuture(customLayout: ListenableFuture<SessionResult>) {
        /* Do nothing. */
    }
}
