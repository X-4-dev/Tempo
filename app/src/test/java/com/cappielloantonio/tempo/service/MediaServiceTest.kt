package com.cappielloantonio.tempo.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.os.bundleOf
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.AppRule
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.DownloadUtil
import com.cappielloantonio.tempo.util.SleepTimerManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController

/**
 * The playback service, characterised before the playback refactor (archive/handoff/CODE_HEALTH_ROADMAP.md
 * Phase 4): what it restores and saves, what it tells MediaManager (scrobbles, history, the queue's
 * state, the resume point), the app's custom commands, what other apps may add, and when it stops.
 *
 * The real service with a real ExoPlayer and session; MediaManager's statics, the download caches
 * and App stand in. Songs are never prepared or played: the player's queue, modes and position are
 * set directly, and the listener's callbacks are called as the player would call them.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(markerClass = [UnstableApi::class])
class MediaServiceTest {
    @get:Rule
    val app = AppRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var media: MockedStatic<MediaManager>
    private lateinit var downloads: MockedStatic<DownloadUtil>
    private var controller: ServiceController<MediaService>? = null

    @Before
    fun setUp() {
        // The streaming cache off, so the player reads straight from the (never opened) network
        app.prefs.edit().putString("streaming_cache_size", "0").apply()

        media = mockStatic(MediaManager::class.java)
        media.`when`<Boolean> { MediaManager.meetsScrobbleThreshold(anyLong(), anyLong()) }.thenCallRealMethod()

        downloads = mockStatic(DownloadUtil::class.java)
        downloads.`when`<Any> { DownloadUtil.buildRenderersFactory(any(), anyBoolean()) }.thenCallRealMethod()
        downloads.`when`<Boolean> { DownloadUtil.useExtensionRenderers() }.thenReturn(false)
        downloads.`when`<Any> { DownloadUtil.getUpstreamDataSourceFactory(any()) }.thenReturn(DefaultDataSource.Factory(context))

        SleepTimerManager.getInstance().cancelTimer()
    }

    @After
    fun tearDown() {
        SleepTimerManager.getInstance().cancelTimer()
        controller?.destroy()
        idle()
        downloads.close()
        media.close()
    }

    private fun start(): MediaService {
        val built = Robolectric.buildService(MediaService::class.java).create()
        controller = built
        idle()
        return built.get()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun ownApp(): MediaSession.ControllerInfo =
        MediaSession.ControllerInfo.createTestOnlyControllerInfo(context.packageName, 0, 0, 1_005_001, 3, true, Bundle.EMPTY, false)

    private fun otherApp(): MediaSession.ControllerInfo =
        MediaSession.ControllerInfo.createTestOnlyControllerInfo("com.example.car", 0, 0, 1_005_001, 3, false, Bundle.EMPTY, false)

    // The phone's own media controls: a trusted system controller
    private fun systemUi(): MediaSession.ControllerInfo =
        MediaSession.ControllerInfo.createTestOnlyControllerInfo("com.android.systemui", 0, 0, 1_005_001, 3, true, Bundle.EMPTY, false)

    private fun MediaService.session(): MediaSession = onGetSession(ownApp())

    private fun MediaService.player(): ExoPlayer = session().player as ExoPlayer

    private fun song(id: String, durationSeconds: Int = 200): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setUri("https://music.example/rest/stream?id=$id")
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(id)
                .setExtras(bundleOf("type" to Constants.MEDIA_TYPE_MUSIC, "id" to id, "duration" to durationSeconds))
                .build()
        )
        .build()

    private fun ExoPlayer.queue(vararg ids: String, playing: Int = 0) {
        setMediaItems(ids.map { song(it) }, playing, 0)
        idle()
    }

    /** The player's play order, following shuffle when it is on. */
    private fun ExoPlayer.playOrder(): List<String> {
        val timeline = currentTimeline
        val order = ArrayList<String>()
        var index = timeline.getFirstWindowIndex(shuffleModeEnabled)
        while (index != C.INDEX_UNSET) {
            order.add(getMediaItemAt(index).mediaId)
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, shuffleModeEnabled)
        }
        return order
    }

    private fun position(item: MediaItem?, index: Int, ms: Long) =
        Player.PositionInfo(null, index, item, null, index, ms, ms, C.INDEX_UNSET, C.INDEX_UNSET)

    // ---- Start-up: modes, speed ------------------------------------------------------------------

    @Test
    fun theSavedShuffleRepeatAndSpeedAreRestoredOnStart() {
        app.prefs.edit()
            .putBoolean("shuffle_mode", true)
            .putInt("repeat_mode", Player.REPEAT_MODE_ALL)
            .putFloat("playback_speed", 1.5f)
            .apply()

        val player = start().player()

        assertTrue(player.shuffleModeEnabled)
        assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
        assertEquals(1.5f, player.playbackParameters.speed)
    }

    @Test
    fun withNothingSavedItStartsInOrderWithoutRepeatAtNormalSpeed() {
        val player = start().player()

        assertFalse(player.shuffleModeEnabled)
        assertEquals(Player.REPEAT_MODE_OFF, player.repeatMode)
        assertEquals(1f, player.playbackParameters.speed)
    }

    @Test
    fun aModeChangedOnThePlayerIsSavedWithTheQueuesState() {
        val player = start().player()

        player.shuffleModeEnabled = true
        player.repeatMode = Player.REPEAT_MODE_ONE
        idle()

        assertEquals(true, app.prefs.getBoolean("shuffle_mode", false))
        assertEquals(Player.REPEAT_MODE_ONE, app.prefs.getInt("repeat_mode", -1))
        media.verify({ MediaManager.saveQueueState(player) }, org.mockito.Mockito.atLeast(2))
    }

    // ---- What MediaManager is told ---------------------------------------------------------------

    @Test
    fun pausingSavesTheResumePointAndTheQueuesState() {
        val service = start()
        val player = service.player()
        player.queue("a", "b", playing = 1)
        player.seekTo(1, 42_000)
        idle()
        media.clearInvocations()

        service.queueListener.onIsPlayingChanged(false)

        // The state carries the song and its position (QueueManager.saveState stores both)
        media.verify { MediaManager.saveQueueState(player) }
    }

    @Test
    fun startingToPlayReportsTheSongAsNowPlayingNotAsAScrobble() {
        val service = start()
        val player = service.player()
        player.queue("a")

        service.queueListener.onIsPlayingChanged(true)

        media.verify { MediaManager.scrobble(player.currentMediaItem, false) }
        media.verify({ MediaManager.scrobble(any(), org.mockito.ArgumentMatchers.eq(true)) }, never())
    }

    @Test
    fun aNewTrackFromASkipOrTheSongEndingIsMarkedLastPlayedAndTheQueueSaved() {
        val service = start()
        val player = service.player()
        val next = song("b")

        service.queueListener.onMediaItemTransition(next, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        service.queueListener.onMediaItemTransition(next, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)

        media.verify({ MediaManager.setLastPlayedTimestamp(next) }, org.mockito.Mockito.times(2))
        media.verify({ MediaManager.saveQueueState(player) }, org.mockito.Mockito.atLeast(2))
    }

    @Test
    fun aRepeatOneReplayIsMarkedLastPlayed() {
        val service = start()
        val again = song("a")

        // PB-10 left this to onMediaItemTransition, which a repeat-one replay reaches as REPEAT
        service.queueListener.onMediaItemTransition(again, Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)

        media.verify { MediaManager.setLastPlayedTimestamp(again) }
    }

    @Test
    fun aNewQueueIsNotMarkedAsPlayedButIsSaved() {
        val service = start()
        val player = service.player()
        val first = song("a")

        service.queueListener.onMediaItemTransition(first, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)

        media.verify({ MediaManager.setLastPlayedTimestamp(any()) }, never())
        media.verify { MediaManager.saveQueueState(player) }
    }

    @Test
    fun theSongEndingOnItsOwnIsScrobbledAndGoesInTheHistory() {
        val service = start()
        val ended = song("a")
        val next = song("b")

        service.queueListener.onPositionDiscontinuity(
            position(ended, 0, 199_000), position(next, 1, 0), Player.DISCONTINUITY_REASON_AUTO_TRANSITION
        )

        media.verify { MediaManager.scrobble(ended, true) }
        media.verify { MediaManager.saveChronology(ended) }
        // PB-10: onMediaItemTransition marks the new song; this wrote it a second time
        media.verify({ MediaManager.setLastPlayedTimestamp(any()) }, never())
    }

    @Test
    fun skippingAwayAfterHalfTheSongScrobblesIt() {
        val service = start()
        val left = song("a", durationSeconds = 200)

        service.queueListener.onPositionDiscontinuity(
            position(left, 0, 100_000), position(song("b"), 1, 0), Player.DISCONTINUITY_REASON_SEEK
        )

        media.verify { MediaManager.scrobble(left, true) }
        media.verify { MediaManager.saveChronology(left) }
    }

    @Test
    fun skippingAwayEarlyDoesNotScrobble() {
        val service = start()
        val left = song("a", durationSeconds = 200)

        service.queueListener.onPositionDiscontinuity(
            position(left, 0, 99_999), position(song("b"), 1, 0), Player.DISCONTINUITY_REASON_SEEK
        )

        media.verify({ MediaManager.scrobble(any(), anyBoolean()) }, never())
        media.verify({ MediaManager.saveChronology(any()) }, never())
    }

    @Test
    fun seekingWithinTheSameSongDoesNotScrobble() {
        val service = start()
        val song = song("a", durationSeconds = 200)

        service.queueListener.onPositionDiscontinuity(
            position(song, 0, 150_000), position(song, 0, 10_000), Player.DISCONTINUITY_REASON_SEEK
        )

        media.verify({ MediaManager.scrobble(any(), anyBoolean()) }, never())
    }

    @Test
    fun somethingThatIsNotASongIsNeitherScrobbledNorKept() {
        val service = start()
        val other = MediaItem.Builder().setMediaId("x").build()

        service.queueListener.onPositionDiscontinuity(
            position(other, 0, 199_000), position(other, 1, 0), Player.DISCONTINUITY_REASON_AUTO_TRANSITION
        )

        media.verify({ MediaManager.scrobble(any(), anyBoolean()) }, never())
        media.verify({ MediaManager.setLastPlayedTimestamp(any()) }, never())
    }

    @Test
    fun newTracksReportNowPlayingOnlyWhilePlaybackIsWanted() {
        // Restoring the queue at start-up (paused) told the server a song was playing that wasn't
        val service = start()
        val player = service.player()
        player.queue("a")

        service.queueListener.onTracksChanged(androidx.media3.common.Tracks.EMPTY)
        media.verify({ MediaManager.scrobble(any(), anyBoolean()) }, never())
        media.verify { MediaManager.continuousPlayIfQueueEnds(player) }

        player.playWhenReady = true
        service.queueListener.onTracksChanged(androidx.media3.common.Tracks.EMPTY)
        media.verify { MediaManager.scrobble(player.currentMediaItem, false) }
    }

    @Test
    fun theSleepTimersStopAfterThisSongPausesWhenTheSongEndsAndDisarms() {
        val service = start()
        val player = service.player()
        player.queue("a", "b")
        player.playWhenReady = true
        SleepTimerManager.getInstance().startEndOfTrack()

        service.queueListener.onMediaItemTransition(song("b"), Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)

        assertFalse(player.playWhenReady)
        assertFalse(SleepTimerManager.getInstance().isEndOfTrack)
    }

    @Test
    fun aSkipDoesNotSetOffTheStopAfterThisSong() {
        val service = start()
        val player = service.player()
        player.queue("a", "b")
        player.playWhenReady = true
        SleepTimerManager.getInstance().startEndOfTrack()

        service.queueListener.onMediaItemTransition(song("b"), Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)

        assertTrue(player.playWhenReady)
        assertTrue(SleepTimerManager.getInstance().isEndOfTrack)
    }

    // ---- The app's commands ----------------------------------------------------------------------

    @Test
    fun theAppsOwnControllerMayPlayNextAndSetTheShuffleOrderOthersMayNot() {
        val service = start()
        val session = service.session()

        val own = service.sessionCallback.onConnect(session, ownApp()).availableSessionCommands
        assertTrue(own.contains(SessionCommand(Constants.CUSTOM_COMMAND_PLAY_NEXT, Bundle.EMPTY)))
        assertTrue(own.contains(SessionCommand(Constants.CUSTOM_COMMAND_SET_SHUFFLE_ORDER, Bundle.EMPTY)))

        val other = service.sessionCallback.onConnect(session, otherApp()).availableSessionCommands
        assertFalse(other.contains(SessionCommand(Constants.CUSTOM_COMMAND_PLAY_NEXT, Bundle.EMPTY)))
        assertFalse(other.contains(SessionCommand(Constants.CUSTOM_COMMAND_SET_SHUFFLE_ORDER, Bundle.EMPTY)))
    }

    @Test
    fun aStoredShuffleOrderIsAppliedToTheSongsItWasStoredWith() {
        val service = start()
        val player = service.player()
        player.queue("a", "b", "c")
        player.shuffleModeEnabled = true
        idle()

        val result = service.sessionCallback.onCustomCommand(
            service.session(), ownApp(), SessionCommand(Constants.CUSTOM_COMMAND_SET_SHUFFLE_ORDER, Bundle.EMPTY),
            Bundle().apply {
                putIntArray(Constants.SHUFFLE_ORDER, intArrayOf(2, 0, 1))
                putStringArrayList(Constants.SHUFFLE_ORDER_IDS, arrayListOf("a", "b", "c"))
            }
        ).get()

        assertEquals(SessionResult.RESULT_SUCCESS, result.resultCode)
        assertEquals(listOf("c", "a", "b"), player.playOrder())
        media.verify({ MediaManager.saveQueueState(player) }, org.mockito.Mockito.atLeastOnce())
    }

    @Test
    fun aStoredShuffleOrderWaitsUntilItsSongsAreOnThePlayer() {
        val service = start()
        val player = service.player()
        player.shuffleModeEnabled = true
        idle()

        service.sessionCallback.onCustomCommand(
            service.session(), ownApp(), SessionCommand(Constants.CUSTOM_COMMAND_SET_SHUFFLE_ORDER, Bundle.EMPTY),
            Bundle().apply {
                putIntArray(Constants.SHUFFLE_ORDER, intArrayOf(1, 2, 0))
                putStringArrayList(Constants.SHUFFLE_ORDER_IDS, arrayListOf("a", "b", "c"))
            }
        )
        // The songs arrive afterwards (a switch or restore sends both at once)
        player.queue("a", "b", "c")

        assertEquals(listOf("b", "c", "a"), player.playOrder())
    }

    @Test
    fun playNextUnderShuffleMovesTheInsertedSongsRightAfterTheOnePlaying() {
        val service = start()
        val player = service.player()
        player.queue("a", "b", "c", "d")
        player.shuffleModeEnabled = true
        player.setShuffleOrder(androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(intArrayOf(0, 3, 1, 2), 1))
        idle()

        // The app inserts two songs after the one playing ("a", at 0), then asks for the fixup
        player.addMediaItems(1, listOf(song("x"), song("y")))
        service.sessionCallback.onCustomCommand(
            service.session(), ownApp(), SessionCommand(Constants.CUSTOM_COMMAND_PLAY_NEXT, Bundle.EMPTY),
            Bundle().apply {
                putInt(Constants.PLAY_NEXT_INSERT_POS, 1)
                putInt(Constants.PLAY_NEXT_COUNT, 2)
                putInt(Constants.PLAY_NEXT_TARGET_COUNT, 6)
            }
        )
        idle()

        val order = player.playOrder()
        assertEquals("a", player.currentMediaItem?.mediaId)
        val after = order.drop(order.indexOf("a") + 1)
        assertEquals(listOf("x", "y"), after.take(2))
        assertEquals(setOf("b", "c", "d"), after.drop(2).toSet())
    }

    @Test
    fun playNextWithShuffleOffLeavesTheQueueOrderAsInserted() {
        val service = start()
        val player = service.player()
        player.queue("a", "b", "c")
        player.addMediaItems(1, listOf(song("x")))
        service.sessionCallback.onCustomCommand(
            service.session(), ownApp(), SessionCommand(Constants.CUSTOM_COMMAND_PLAY_NEXT, Bundle.EMPTY),
            Bundle().apply {
                putInt(Constants.PLAY_NEXT_INSERT_POS, 1)
                putInt(Constants.PLAY_NEXT_COUNT, 1)
                putInt(Constants.PLAY_NEXT_TARGET_COUNT, 4)
            }
        )
        idle()

        assertEquals(listOf("a", "x", "b", "c"), player.playOrder())
    }

    @Test
    fun aCommandTheServiceDoesNotKnowIsRefused() {
        val service = start()
        val result = service.sessionCallback.onCustomCommand(
            service.session(), ownApp(), SessionCommand("com.example.unknown", Bundle.EMPTY), Bundle.EMPTY
        ).get()

        assertEquals(SessionError.ERROR_NOT_SUPPORTED, result.resultCode)
    }

    // ---- Songs other apps add (the phone's own player, a watch) ----------------------------------

    @Test
    fun anAddedSongPlaysFromItsRequestAddressAsAudioWithItsArtistUnderTheTitle() {
        val service = start()
        val sent = MediaItem.Builder()
            .setMediaId("a")
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(Uri.parse("https://music.example/rest/stream?id=a")).build())
            .setMediaMetadata(MediaMetadata.Builder().setTitle("Song").setArtist("Artist").setAlbumTitle("Album").build())
            .build()

        val added = service.sessionCallback.onAddMediaItems(service.session(), systemUi(), listOf(sent)).get().single()

        assertEquals(Uri.parse("https://music.example/rest/stream?id=a"), added.localConfiguration?.uri)
        assertEquals(MimeTypes.BASE_TYPE_AUDIO, added.localConfiguration?.mimeType)
        assertEquals("Artist", added.mediaMetadata.artist)
        assertEquals("Song", added.mediaMetadata.displayTitle)
        assertTrue(added.mediaMetadata.subtitle.toString(), added.mediaMetadata.subtitle.toString().contains("Artist"))
    }

    @Test
    fun anAddedSongWithoutAnArtistShowsNoArtistNotItsAddress() {
        // v1 review PB-9: the radio-era fallback showed tempo://song/{id} as the artist
        val service = start()
        val sent = MediaItem.Builder()
            .setMediaId("a")
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(Uri.parse("tempo://song/a")).build())
            .setMediaMetadata(MediaMetadata.Builder().setTitle("Song").setAlbumTitle("Album")
                .setExtras(bundleOf("uri" to "tempo://song/a")).build())
            .build()

        val added = service.sessionCallback.onAddMediaItems(service.session(), systemUi(), listOf(sent)).get().single()

        assertEquals("", added.mediaMetadata.artist)
        assertEquals("Album", added.mediaMetadata.subtitle.toString())
    }

    @Test
    fun itemsWithoutAnAddressAreDroppedNotHandedToThePlayer() {
        // v1 review PB-5: a play-from-search or a media id from a trusted controller (an assistant)
        // came with no address, and the player's checkNotNull(localConfiguration) failed
        val service = start()
        val searched = MediaItem.Builder()
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery("tango").build())
            .build()
        val byId = MediaItem.Builder().setMediaId("s9").build()
        val song = MediaItem.Builder().setMediaId("a")
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(Uri.parse("https://music.example/rest/stream?id=a")).build())
            .build()

        val added = service.sessionCallback.onAddMediaItems(service.session(), systemUi(), listOf(searched, byId, song)).get()
        assertEquals(listOf("a"), added.map { it.mediaId })
        assertTrue(added.all { it.localConfiguration != null })

        val none = service.sessionCallback.onAddMediaItems(service.session(), systemUi(), listOf(searched))
        assertTrue(runCatching { none.get() }.isFailure)
    }

    // Review of fix/v1-mediums: the dropped items shifted the positions the start index points at
    @Test
    fun aSetListStartsOnTheSameSongWithTheItemsWithoutAnAddressDropped() {
        val service = start()
        val byId = MediaItem.Builder().setMediaId("s9").build()
        fun song(id: String) = MediaItem.Builder().setMediaId(id)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(Uri.parse("https://music.example/rest/stream?id=$id")).build())
            .build()

        val set = service.sessionCallback.onSetMediaItems(service.session(), systemUi(), listOf(byId, song("a"), song("b")), 2, 5000L).get()
        assertEquals(listOf("a", "b"), set.mediaItems.map { it.mediaId })
        assertEquals(1, set.startIndex)
        assertEquals(5000L, set.startPositionMs)

        // The start was one without an address: the next song, from its start
        val next = service.sessionCallback.onSetMediaItems(service.session(), systemUi(), listOf(song("a"), byId, song("b")), 1, 5000L).get()
        assertEquals(1, next.startIndex)
        assertEquals(androidx.media3.common.C.TIME_UNSET, next.startPositionMs)
    }

    @Test
    fun theServiceDoesNotClaimVoiceSearch() {
        // BUILD-10: MEDIA_PLAY_FROM_SEARCH advertised a search nothing implements
        val found = context.packageManager.queryIntentServices(
            android.content.Intent("android.media.action.MEDIA_PLAY_FROM_SEARCH").setPackage(context.packageName), 0)
        assertTrue(found.isEmpty())
    }

    @Test
    fun anotherAppMayNotAddItems() {
        // Code health PB-13: any other app's address went straight to the player
        val service = start()
        val sent = MediaItem.Builder().setMediaId("x")
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(Uri.parse("https://elsewhere.example/x")).build())
            .build()

        val added = service.sessionCallback.onAddMediaItems(service.session(), otherApp(), listOf(sent))

        assertTrue(runCatching { added.get() }.isFailure)
        assertEquals(1, service.sessionCallback.onAddMediaItems(service.session(), ownApp(), listOf(sent)).get().size)
    }

    // ---- Where the queue is left (code health PB-6, PB-8) -----------------------------------------

    @Test
    fun whilePlayingThePositionIsSavedEveryHalfMinute() {
        val service = start()
        val player = service.player()
        player.queue("a")
        idle()
        service.queueListener.onIsPlayingChanged(true)
        media.clearInvocations()

        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(POSITION_SAVE_MS))
        media.verify { MediaManager.saveQueueState(player) }

        // Paused: saved once more, then no longer on a timer
        service.queueListener.onIsPlayingChanged(false)
        media.clearInvocations()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(POSITION_SAVE_MS * 2))
        media.verify({ MediaManager.saveQueueState(any()) }, never())
    }

    @Test
    fun theServiceGoingSavesWhereTheQueueWas() {
        val service = start()
        val player = service.player()
        player.queue("a", "b", playing = 1)
        idle()
        media.clearInvocations()

        controller!!.destroy()
        controller = null
        idle()

        media.verify { MediaManager.saveQueueState(any()) }
    }

    // Media3 1.11: super.onConnect is an empty marker. Copying its commands left every controller,
    // the app's own included, unable to play anything
    @Test
    fun theAppsOwnControllerCanPlay() {
        val service = start()

        val commands = service.sessionCallback.onConnect(service.session(), ownApp()).availablePlayerCommands

        listOf(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS)
            .forEach { org.junit.Assert.assertTrue("command $it", commands.contains(it)) }
    }

    @Test
    fun anotherAppIsReadOnly() {
        val service = start()

        val commands = service.sessionCallback.onConnect(service.session(), otherApp()).availablePlayerCommands

        org.junit.Assert.assertFalse(commands.contains(Player.COMMAND_CHANGE_MEDIA_ITEMS))
    }

    @Test
    fun aResumptionPlaysTheCurrentQueueWhereItWasLeftWithItsModes() {
        val queue = com.cappielloantonio.tempo.model.QueueInfo("Q").apply { shuffle = true; repeatMode = Player.REPEAT_MODE_ALL }
        media.`when`<Any> { MediaManager.loadForService(any()) }.thenAnswer {
            it.getArgument<java.util.function.Consumer<MediaManager.Loaded>>(0)
                .accept(MediaManager.Loaded(queue, listOf(song("a"), song("b")), 1, 42_000, null))
            null
        }
        val service = start()

        val resumed = service.sessionCallback.onPlaybackResumption(service.session(), systemUi()).get()

        assertEquals(listOf("a", "b"), resumed.mediaItems.map { it.mediaId })
        assertEquals(1, resumed.startIndex)
        assertEquals(42_000L, resumed.startPositionMs)
        assertTrue(service.player().shuffleModeEnabled)
        assertEquals(Player.REPEAT_MODE_ALL, service.player().repeatMode)
    }

    @Test
    fun withNoQueueThereIsNothingToResume() {
        media.`when`<Any> { MediaManager.loadForService(any()) }.thenAnswer {
            it.getArgument<java.util.function.Consumer<MediaManager.Loaded?>>(0).accept(null)
            null
        }
        val service = start()

        assertTrue(runCatching { service.sessionCallback.onPlaybackResumption(service.session(), systemUi()).get() }.isFailure)
    }

    // ---- When the service stops -----------------------------------------------------------------

    @Test
    fun swipingTheAppAwayWithNothingPlayingStopsTheService() {
        val service = start()
        service.onTaskRemoved(null)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun swipingTheAppAwayWhilePausedStopsTheServiceEvenWithAQueue() {
        val service = start()
        service.player().queue("a", "b")

        service.onTaskRemoved(null)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun swipingTheAppAwayWithPlayOnButNothingPlayingStopsTheService() {
        // v1 review PB-4: ExoPlayer keeps playWhenReady at the end of the queue and after an error
        // recovery gave up (idle); the service and its stale notification stayed
        val service = start()
        val player = service.player()
        player.queue("a")
        player.playWhenReady = true

        service.onTaskRemoved(null)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun onlyPlayingLoadingOrARetryKeepTheServiceWhenTheAppIsSwipedAway() {
        fun keeps(playWhenReady: Boolean = true, items: Int = 3, state: Int, recovering: Boolean = false) =
            MediaService.keepsRunningWhenSwipedAway(playWhenReady, items, state, recovering)

        assertTrue(keeps(state = Player.STATE_READY))
        assertTrue(keeps(state = Player.STATE_BUFFERING))
        // A network error being retried (PlaybackRecovery): idle between attempts
        assertTrue(keeps(state = Player.STATE_IDLE, recovering = true))

        assertFalse("the queue played to its end", keeps(state = Player.STATE_ENDED))
        assertFalse("an error recovery gave up on", keeps(state = Player.STATE_IDLE))
        assertFalse("paused", keeps(playWhenReady = false, state = Player.STATE_READY))
        assertFalse("no queue", keeps(items = 0, state = Player.STATE_READY))
    }

    @Test
    fun destroyingTheServiceLetsGoOfTheNetworkAndTheSleepTimer() {
        start()
        val connectivity = shadowOf(context.getSystemService(ConnectivityManager::class.java))
        // One for the app (NetworkMonitor), which the pre-cache and playback recovery listen to
        assertEquals(1, connectivity.networkCallbacks.size)

        controller!!.destroy()
        controller = null
        idle()

        assertTrue(connectivity.networkCallbacks.isEmpty())
        assertNull(serviceActionListener())
    }

    private fun serviceActionListener(): Any? =
        SleepTimerManager::class.java.getDeclaredField("serviceActionListener").apply { isAccessible = true }
            .get(SleepTimerManager.getInstance())
}
