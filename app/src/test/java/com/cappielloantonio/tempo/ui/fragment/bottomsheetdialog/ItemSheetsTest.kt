package com.cappielloantonio.tempo.ui.fragment.bottomsheetdialog

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.fragment.app.DialogFragment
import androidx.media3.session.MediaBrowser
import androidx.navigation.fragment.NavHostFragment
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Share
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.ui.dialog.PlaylistChooserDialog
import com.cappielloantonio.tempo.ui.dialog.RatingDialog
import com.cappielloantonio.tempo.util.Constants
import com.google.common.util.concurrent.ListenableFuture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.argThat
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.annotation.SQLiteMode

/**
 * What the song, album, artist, downloaded and share sheets offer and what each row does, pinned
 * before they move to menu resources and MediaActions (code health UI-B3). Rows are found by their
 * label, so the tests hold whichever way the rows are built.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ItemSheetsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var library: InMemoryLibrary
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        screen = MainScreen().signedIn().launch()
        library = InMemoryLibrary()
        library.seed {
            artist(ArtistRow(id = "miles", name = "Miles Davis", sortName = "miles davis"))
            album(AlbumRow(id = "kob", name = "Kind of Blue", sortName = "kind of blue", albumArtistId = "miles", albumArtist = "Miles Davis"))
            song(SongRow(id = "s1", albumId = "kob", title = "So What", track = 1, artistId = "miles", artist = "Miles Davis", album = "Kind of Blue"))
            song(SongRow(id = "s2", albumId = "kob", title = "Freddie Freeloader", track = 2, artistId = "miles", artist = "Miles Davis", album = "Kind of Blue"))
        }
    }

    @After
    fun tearDown() {
        com.cappielloantonio.tempo.sonic.SonicJourney.start = null
        try {
            library.close()
        } finally {
            screen.close()
        }
    }

    private fun settle() {
        repeat(3) {
            library.idle()
            screen.idle()
        }
    }

    private fun open(destination: Int, args: Bundle) {
        screen.open(destination, args)
        settle()
    }

    private fun navHost() = screen.activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment

    /** The sheet showing now, or null once it has closed. */
    private fun sheet(): DialogFragment? = navHost().childFragmentManager.fragments.filterIsInstance<DialogFragment>()
        .lastOrNull { it.dialog?.isShowing == true }

    private fun textViews(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { textViews(view.getChildAt(it)) }
        else -> emptyList()
    }

    /** The sheet's rows: the labels of its clickable, shown text rows, top to bottom (not the header's star). */
    private fun rows(): List<String> = textViews(sheet()!!.requireDialog().window!!.decorView)
        .filter { it.isShown && it.isClickable && it !is android.widget.CompoundButton }
        .map { it.text.toString() }

    private fun tap(label: Int) {
        val text = context.getString(label)
        val row = textViews(sheet()!!.requireDialog().window!!.decorView).single { it.isShown && it.isClickable && it.text.toString() == text }
        row.performClick()
        settle()
    }

    private fun label(vararg ids: Int) = ids.map { context.getString(it) }

    private fun shownDialog(type: Class<*>): Boolean =
        screen.activity.supportFragmentManager.fragments.any { type.isInstance(it) }

    private fun song(id: String = "s1") = Child(id).apply {
        title = "So What"; artist = "Miles Davis"; artistId = "miles"; album = "Kind of Blue"; albumId = "kob"
    }

    private fun anyFuture(): ListenableFuture<MediaBrowser>? = any()

    // ---- Song ----------------------------------------------------------------------------------

    private fun openSong(song: Child = song()) = open(R.id.songBottomSheetDialog, Bundle().apply { putParcelable(Constants.TRACK_OBJECT, song) })

    @Test
    fun aSongsSheetOffersItsActions() {
        openSong()

        assertEquals(label(
            R.string.song_bottom_sheet_instant_mix, R.string.song_bottom_sheet_play_next, R.string.song_bottom_sheet_add_to_queue,
            R.string.song_bottom_sheet_rate, R.string.song_bottom_sheet_download, R.string.song_bottom_sheet_add_to_playlist,
            R.string.song_bottom_sheet_go_to_album, R.string.song_bottom_sheet_go_to_artist,
        ), rows())
    }

    // Bug fix (UI-B3): the Download row stayed as Remove appeared, so a downloaded song offered both
    @Test
    fun aDownloadedSongOffersRemoveInsteadOfDownload() {
        screen.downloaded += "s1"
        openSong()

        assertTrue(rows().contains(context.getString(R.string.song_bottom_sheet_remove)))
        assertFalse(rows().contains(context.getString(R.string.song_bottom_sheet_download)))
    }

    // Review of fix/v1-mediums: once PB-3 counted only finished downloads, a queued or stuck one showed
    // Download, which queued it again, and the sheet had no way to cancel it
    @Test
    fun aSongWhoseDownloadIsOnItsWayOffersRemove() {
        screen.pending += "s1"
        openSong()

        assertTrue(rows().contains(context.getString(R.string.song_bottom_sheet_remove)))
        assertFalse(rows().contains(context.getString(R.string.song_bottom_sheet_download)))
    }

    @Test
    fun aSongWithoutAlbumOrArtistHasNoWayToThem() {
        openSong(Child("s9").apply { title = "Untitled" })

        assertFalse(rows().contains(context.getString(R.string.song_bottom_sheet_go_to_album)))
        assertFalse(rows().contains(context.getString(R.string.song_bottom_sheet_go_to_artist)))
    }

    @Test
    fun playNextAndAddToQueueQueueTheSongAndClose() {
        openSong()
        tap(R.string.song_bottom_sheet_play_next)
        screen.media.verify { MediaManager.enqueue(anyFuture(), any(Child::class.java), eq(true)) }
        assertEquals(null, sheet())

        openSong()
        tap(R.string.song_bottom_sheet_add_to_queue)
        screen.media.verify { MediaManager.enqueue(anyFuture(), any(Child::class.java), eq(false)) }
    }

    @Test
    fun instantMixStartsTheSongsMix() {
        openSong()
        tap(R.string.song_bottom_sheet_instant_mix)

        screen.media.verify { MediaManager.startInstantMix(anyFuture(), any(Child::class.java), eq(20), any(), any(), any()) }
        assertEquals(null, sheet())
    }

    // ---- AudioMuse in the song menu (spec 2026-11-09 T9) ---------------------------------------

    private val sonicRows get() = label(R.string.song_bottom_sheet_sounds_like, R.string.song_bottom_sheet_journey_from)

    @Test
    fun theSonicEntriesAreHiddenWithoutTheExtension() = online {
        com.cappielloantonio.tempo.testing.Sonic.advertise()
        com.cappielloantonio.tempo.sonic.SonicJourney.start = song("s2")
        openSong()

        val shown = rows()
        sonicRows.forEach { assertFalse(it, shown.contains(it)) }
        assertFalse(shown.any { it.startsWith(context.getString(R.string.song_bottom_sheet_journey_to, "")) })
    }

    @Test
    fun theSonicEntriesAreHiddenOffline() {
        com.cappielloantonio.tempo.testing.Sonic.advertise("sonicSimilarity")
        val network = org.mockito.Mockito.mockStatic(com.cappielloantonio.tempo.util.NetworkUtil::class.java)
        try {
            network.`when`<Boolean> { com.cappielloantonio.tempo.util.NetworkUtil.isOffline() }.thenReturn(true)
            openSong()
            val shown = rows()
            sonicRows.forEach { assertFalse(it, shown.contains(it)) }
        } finally {
            network.close()
        }
    }

    @Test
    fun theSonicEntriesShowWhenAdvertisedAndOnline() = online {
        com.cappielloantonio.tempo.testing.Sonic.advertise("sonicSimilarity")
        openSong()
        assertTrue(rows().containsAll(sonicRows))
    }

    @Test
    fun journeyHereShowsOnlyOnAnotherSongOnceStarted() = online {
        com.cappielloantonio.tempo.testing.Sonic.advertise("sonicSimilarity")
        openSong()
        tap(R.string.song_bottom_sheet_journey_from)
        assertEquals("s1", com.cappielloantonio.tempo.sonic.SonicJourney.start?.id)
        assertEquals(context.getString(R.string.journey_pick_end), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())

        openSong()
        assertFalse(rows().contains(context.getString(R.string.song_bottom_sheet_journey_to, "So What")))
        openSong(song("s2").apply { title = "Freddie Freeloader" })
        assertTrue(rows().contains(context.getString(R.string.song_bottom_sheet_journey_to, "So What")))
    }

    @Test
    fun similarSoundingSongsOpensTheListPage() = online {
        com.cappielloantonio.tempo.testing.Sonic.advertise("sonicSimilarity")
        openSong()
        tap(R.string.song_bottom_sheet_sounds_like)

        assertEquals(R.id.songListPageFragment, screen.destination)
        val args = screen.page.requireArguments()
        assertEquals(Constants.MEDIA_SOUNDS_LIKE_SONG, args.getString(Constants.MEDIA_SOUNDS_LIKE_SONG))
        assertEquals("s1", args.getParcelable<Child>(Constants.TRACK_OBJECT)?.id)
    }

    private fun startJourneyFromS1ThenTapOnS9() {
        com.cappielloantonio.tempo.testing.Sonic.advertise("sonicSimilarity")
        com.cappielloantonio.tempo.sonic.SonicJourney.start = song("s1")
        openSong(song("s9").apply { title = "Nine" })
        val label = context.getString(R.string.song_bottom_sheet_journey_to, "So What")
        textViews(sheet()!!.requireDialog().window!!.decorView).single { it.isShown && it.isClickable && it.text.toString() == label }.performClick()
        settle()
    }

    @Test
    fun aJourneyPlaysThePathAsAQueue() = online {
        startJourneyFromS1ThenTapOnS9()
        val call = screen.server.only("findSonicPath")
        assertEquals(listOf<Any>("s1", "s9", 25), listOf<Any>(call.arg<String>(0), call.arg<String>(1), call.arg<Int>(2)))
        com.cappielloantonio.tempo.testing.Sonic.answer(call, "s1", "s5", "s9")
        settle()

        screen.media.verify {
            MediaManager.startQueue(anyFuture(), argThat<List<Child>> { it.map { song -> song.id } == listOf("s1", "s5", "s9") }, eq(0),
                argThat<QueueSource> { it.type == QueueSource.Type.SONIC_PATH && it.name == "So What → Nine" })
        }
        assertNull(com.cappielloantonio.tempo.sonic.SonicJourney.start)
    }

    @Test
    fun anUnavailableJourneySaysSoAndPlaysNothing() = online {
        startJourneyFromS1ThenTapOnS9()
        screen.server.only("findSonicPath").refuse(0, "down")
        settle()

        assertEquals(context.getString(R.string.audiomuse_unavailable), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        screen.media.verify({ MediaManager.startQueue(anyFuture(), org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.anyInt(), any(QueueSource::class.java)) }, org.mockito.Mockito.never())
    }

    @Test
    fun downloadAndRemoveGoToTheTracker() {
        openSong()
        tap(R.string.song_bottom_sheet_download)
        verify(screen.tracker).download(any(androidx.media3.common.MediaItem::class.java), any())

        screen.downloaded += "s1"
        openSong()
        tap(R.string.song_bottom_sheet_remove)
        verify(screen.tracker).remove(listOf("s1"))
    }

    @Test
    fun rateAndAddToPlaylistOpenTheirDialogs() {
        openSong()
        tap(R.string.song_bottom_sheet_rate)
        assertTrue(shownDialog(RatingDialog::class.java))

        openSong()
        tap(R.string.song_bottom_sheet_add_to_playlist)
        assertTrue(shownDialog(PlaylistChooserDialog::class.java))
    }

    // ---- Album ---------------------------------------------------------------------------------

    private fun album() = AlbumID3().apply { id = "kob"; name = "Kind of Blue"; artist = "Miles Davis"; artistId = "miles" }

    private fun openAlbum() = open(R.id.albumBottomSheetDialog, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album()) })

    @Test
    fun anAlbumsSheetOffersItsActions() {
        openAlbum()

        assertEquals(label(
            R.string.album_bottom_sheet_instant_mix, R.string.album_bottom_sheet_shuffle, R.string.album_bottom_sheet_play_next,
            R.string.album_bottom_sheet_add_to_queue, R.string.album_bottom_sheet_download_all, R.string.album_bottom_sheet_add_to_playlist,
            R.string.album_bottom_sheet_go_to_artist,
        ), rows())
    }

    /** Runs [block] with the phone online (Robolectric's default network has no internet). */
    private fun online(block: () -> Unit) {
        val network = org.mockito.Mockito.mockStatic(com.cappielloantonio.tempo.util.NetworkUtil::class.java)
        try {
            network.`when`<Boolean> { com.cappielloantonio.tempo.util.NetworkUtil.isOffline() }.thenReturn(false)
            block()
        } finally {
            network.close()
        }
    }

    @Test
    fun anAlbumMixWhenAudioMuseIsUnavailableToastsAndPlaysNothing() = online {
        com.cappielloantonio.tempo.testing.Sonic.advertise()
        openAlbum()
        tap(R.string.album_bottom_sheet_instant_mix)

        assertEquals(context.getString(R.string.audiomuse_mix_unavailable), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertEquals(0, screen.server.count("getSonicSimilarTracks"))
        screen.media.verify({ MediaManager.startQueue(anyFuture(), org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.anyInt(), any(QueueSource::class.java)) }, org.mockito.Mockito.never())
        assertEquals(null, sheet())
    }

    @Test
    fun anAlbumMixSeedsFromItsTracksAndPlaysTheAnswer() = online {
        com.cappielloantonio.tempo.testing.Sonic.advertise("sonicSimilarity")
        openAlbum()
        tap(R.string.album_bottom_sheet_instant_mix)

        val calls = screen.server.calls("getSonicSimilarTracks")
        assertEquals(listOf("s1", "s2"), calls.map { it.arg<String>(0) })
        // Two seeds share the mix of 20: 20 / 2 + 5 each
        assertEquals(listOf(15, 15), calls.map { it.arg<Int>(1) })
        com.cappielloantonio.tempo.testing.Sonic.answer(calls[0], "x1", "s2")
        com.cappielloantonio.tempo.testing.Sonic.answer(calls[1], "x2")
        settle()

        screen.media.verify { MediaManager.startQueue(anyFuture(), argThat<List<Child>> { it.map { song -> song.id } == listOf("x1", "x2") }, eq(0), argThat<QueueSource> { it.type == QueueSource.Type.MIX_ALBUM }) }
    }

    @Test
    fun anAlbumWithADownloadedSongOffersRemoveAll() {
        screen.downloaded += "s2"
        openAlbum()

        assertTrue(rows().contains(context.getString(R.string.album_bottom_sheet_remove_all)))
    }

    @Test
    fun anAlbumsPlayNextQueuesItsSongsInOrder() {
        openAlbum()
        tap(R.string.album_bottom_sheet_play_next)

        screen.media.verify { MediaManager.enqueue(anyFuture(), argThat<List<Child>> { it.map { song -> song.id } == listOf("s1", "s2") }, eq(true)) }
        assertEquals(null, sheet())
    }

    @Test
    fun anAlbumsShuffleStartsAQueueOfItsSongs() {
        openAlbum()
        tap(R.string.album_bottom_sheet_shuffle)

        screen.media.verify { MediaManager.startQueue(anyFuture(), argThat<List<Child>> { it.map { song -> song.id }.toSet() == setOf("s1", "s2") }, eq(0), any(QueueSource::class.java)) }
    }

    @Test
    fun anAlbumsDownloadAllAndRemoveAllGoToTheTracker() {
        openAlbum()
        tap(R.string.album_bottom_sheet_download_all)
        verify(screen.tracker).download(anyList(), anyList())

        screen.downloaded += "s1"
        openAlbum()
        tap(R.string.album_bottom_sheet_remove_all)
        verify(screen.tracker).remove(listOf("s1", "s2"))
    }

    // ---- Artist --------------------------------------------------------------------------------

    private fun openArtist() = open(R.id.artistBottomSheetDialog,
        Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, ArtistID3().apply { id = "miles"; name = "Miles Davis" }) })

    @Test
    fun anArtistsSheetOffersItsActions() {
        openArtist()

        assertEquals(label(
            R.string.artist_bottom_sheet_instant_mix, R.string.artist_bottom_sheet_shuffle, R.string.artist_bottom_sheet_play_next,
            R.string.artist_bottom_sheet_add_to_queue, R.string.artist_bottom_sheet_add_to_playlist,
        ), rows())
    }

    @Test
    fun anArtistsInstantMixStartsTheArtistsMix() {
        openArtist()
        tap(R.string.artist_bottom_sheet_instant_mix)

        screen.media.verify { MediaManager.startArtistMix(anyFuture(), any(ArtistID3::class.java), any(), any(), any()) }
        assertEquals(null, sheet())
    }

    /** Taps the artist sheet's Mix and returns its (empty, unavailable) answers. */
    private fun artistMixAnswers(): Pair<Runnable, Runnable> {
        openArtist()
        tap(R.string.artist_bottom_sheet_instant_mix)
        val empty = org.mockito.ArgumentCaptor.forClass(Runnable::class.java)
        val unavailable = org.mockito.ArgumentCaptor.forClass(Runnable::class.java)
        screen.media.verify { MediaManager.startArtistMix(anyFuture(), any(ArtistID3::class.java), any(), empty.capture(), unavailable.capture()) }
        return empty.value to unavailable.value
    }

    // Plugin 1.1.3 (2026-11-16): an artist AudioMuse doesn't know is an empty answer, not an outage
    @Test
    fun anArtistMixWithNoSongsSaysThereIsNoMixNotThatAudioMuseIsDown() {
        artistMixAnswers().first.run()

        assertEquals(context.getString(R.string.artist_error_retrieving_mix), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun anArtistMixAudioMuseCantMakeSaysItIsUnavailable() {
        artistMixAnswers().second.run()

        assertEquals(context.getString(R.string.audiomuse_mix_unavailable), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    // ---- The blend (spec 2026-11-09 T5) -------------------------------------------------------

    private val blendRows get() = label(R.string.sheet_blend_add, R.string.sheet_blend_subtract)

    private fun songCover() = song().apply { coverArtId = "cover-s1" }

    @Test
    fun blendRowsShowWithTheExtension() = online {
        com.cappielloantonio.tempo.testing.Sonic.advertise("audioMuseAlchemy")
        openSong()
        assertTrue(rows().containsAll(blendRows))
        sheet()!!.dismiss(); settle()
        openArtist()
        assertTrue(rows().containsAll(blendRows))
    }

    @Test
    fun blendRowsHideWithoutItOrOffline() {
        online {
            com.cappielloantonio.tempo.testing.Sonic.advertise("sonicSimilarity")
            openSong()
            blendRows.forEach { assertFalse(it, rows().contains(it)) }
            sheet()!!.dismiss(); settle()
            openArtist()
            blendRows.forEach { assertFalse(it, rows().contains(it)) }
            sheet()!!.dismiss(); settle()
        }
        com.cappielloantonio.tempo.testing.Sonic.advertise("audioMuseAlchemy")
        val network = org.mockito.Mockito.mockStatic(com.cappielloantonio.tempo.util.NetworkUtil::class.java)
        try {
            network.`when`<Boolean> { com.cappielloantonio.tempo.util.NetworkUtil.isOffline() }.thenReturn(true)
            openSong()
            blendRows.forEach { assertFalse(it, rows().contains(it)) }
            sheet()!!.dismiss(); settle()
            openArtist()
            blendRows.forEach { assertFalse(it, rows().contains(it)) }
        } finally {
            network.close()
        }
    }

    @Test
    fun addToBlendFromTheSongSheet() = online {
        com.cappielloantonio.tempo.testing.Sonic.advertise("audioMuseAlchemy")
        openSong(songCover())
        tap(R.string.sheet_blend_add)

        val item = com.cappielloantonio.tempo.sonic.BlendItem(com.cappielloantonio.tempo.sonic.BlendItem.Kind.SONG, "s1", "So What", "Miles Davis", "cover-s1")
        assertEquals(listOf(item), com.cappielloantonio.tempo.sonic.BlendStore.current().add)
        assertEquals(context.getString(R.string.blend_added, 1, 0), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertEquals(null, sheet())
    }

    @Test
    fun subtractFromTheArtistSheet() = online {
        com.cappielloantonio.tempo.testing.Sonic.advertise("audioMuseAlchemy")
        open(R.id.artistBottomSheetDialog, Bundle().apply {
            putParcelable(Constants.ARTIST_OBJECT, ArtistID3().apply { id = "miles"; name = "Miles Davis"; coverArtId = "ar-miles" })
        })
        tap(R.string.sheet_blend_subtract)

        val item = com.cappielloantonio.tempo.sonic.BlendItem(com.cappielloantonio.tempo.sonic.BlendItem.Kind.ARTIST, "miles", "Miles Davis", null, "ar-miles")
        assertEquals(listOf(item), com.cappielloantonio.tempo.sonic.BlendStore.current().subtract)
        assertEquals(context.getString(R.string.blend_added, 0, 1), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertEquals(null, sheet())
    }

    @Test
    fun aFullSideSaysSo() = online {
        com.cappielloantonio.tempo.testing.Sonic.advertise("audioMuseAlchemy")
        for (n in 1..com.cappielloantonio.tempo.sonic.SonicBlend.MAX_PER_SIDE) {
            com.cappielloantonio.tempo.sonic.BlendStore.put(
                com.cappielloantonio.tempo.sonic.BlendItem(com.cappielloantonio.tempo.sonic.BlendItem.Kind.SONG, "n$n", "Song $n"),
                com.cappielloantonio.tempo.sonic.BlendSide.ADD)
        }
        val before = com.cappielloantonio.tempo.sonic.BlendStore.current()
        openSong()
        tap(R.string.sheet_blend_add)

        assertEquals(context.getString(R.string.blend_side_full), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertEquals(before, com.cappielloantonio.tempo.sonic.BlendStore.current())
    }

    // ---- Downloaded ----------------------------------------------------------------------------

    private fun openDownloaded(vararg ids: String) = open(R.id.downloadBottomSheetDialog, Bundle().apply {
        putParcelableArrayList(Constants.DOWNLOAD_GROUP, ArrayList(ids.map { song(it) }))
        putString(Constants.DOWNLOAD_GROUP_TITLE, "Kind of Blue")
        putString(Constants.DOWNLOAD_GROUP_SUBTITLE, "Miles Davis")
    })

    @Test
    fun aDownloadedGroupOffersShuffleAndRemoveAll() {
        openDownloaded("s1", "s2")

        assertEquals(label(
            R.string.downloaded_bottom_sheet_shuffle, R.string.downloaded_bottom_sheet_play_next,
            R.string.downloaded_bottom_sheet_add_to_queue, R.string.downloaded_bottom_sheet_remove_all,
        ), rows())
    }

    @Test
    fun oneDownloadedSongOffersRemoveAndNoShuffle() {
        openDownloaded("s1")

        assertEquals(label(
            R.string.downloaded_bottom_sheet_play_next, R.string.downloaded_bottom_sheet_add_to_queue, R.string.downloaded_bottom_sheet_remove,
        ), rows())
    }

    @Test
    fun aDownloadedGroupsRowsQueueAndRemoveItsSongs() {
        openDownloaded("s1", "s2")
        tap(R.string.downloaded_bottom_sheet_play_next)
        screen.media.verify { MediaManager.enqueue(anyFuture(), anyList(), eq(true)) }

        openDownloaded("s1", "s2")
        tap(R.string.downloaded_bottom_sheet_remove_all)
        verify(screen.tracker).remove(listOf("s1", "s2"))
        assertEquals(null, sheet())
    }

    // The Downloads page hands the group over as ids (whole songs passed the saved state's limit):
    // the sheet reads the downloads with them, in the group's order
    @Test
    fun aDownloadedGroupGivenAsIdsActsOnThoseDownloads() {
        screen.database.db.downloadDao().insertAll(listOf("s1", "s2", "s3").map { id ->
            com.cappielloantonio.tempo.model.Download(id).apply { title = "Song $id"; artist = "Miles Davis"; album = "Kind of Blue"; downloadState = 1 }
        })
        open(R.id.downloadBottomSheetDialog, Bundle().apply {
            putStringArrayList(Constants.DOWNLOAD_GROUP_IDS, arrayListOf("s3", "s1", "gone"))
            putString(Constants.DOWNLOAD_GROUP_TITLE, "Kind of Blue")
            putString(Constants.DOWNLOAD_GROUP_SUBTITLE, "Miles Davis")
        })

        tap(R.string.downloaded_bottom_sheet_remove_all)

        verify(screen.tracker).remove(listOf("s3", "s1"))
        assertEquals(null, sheet())
    }

    @Test
    fun aGroupWhoseDownloadsHaveAllGoneClosesTheSheet() {
        open(R.id.downloadBottomSheetDialog, Bundle().apply {
            putStringArrayList(Constants.DOWNLOAD_GROUP_IDS, arrayListOf("gone"))
            putString(Constants.DOWNLOAD_GROUP_TITLE, "Kind of Blue")
        })

        assertEquals(null, sheet())
    }

    // ---- Share ---------------------------------------------------------------------------------

    private fun openShare() = open(R.id.shareBottomSheetDialog, Bundle().apply {
        putParcelable(Constants.SHARE_OBJECT, Share().apply { id = "sh1"; url = "https://music.example/share/sh1"; description = "Kind of Blue" })
    })

    @Test
    fun aSharesSheetOffersItsActions() {
        openShare()

        assertEquals(label(R.string.share_bottom_sheet_copy_link, R.string.share_bottom_sheet_update, R.string.share_bottom_sheet_delete), rows())
    }

    @Test
    fun copyLinkPutsTheLinkOnTheClipboard() {
        openShare()
        tap(R.string.share_bottom_sheet_copy_link)

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("https://music.example/share/sh1", clipboard.primaryClip!!.getItemAt(0).text.toString())
        assertEquals(null, sheet())
    }

    private fun confirmDialog() = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog

    private fun editDialog() = screen.activity.supportFragmentManager.fragments
        .filterIsInstance<com.cappielloantonio.tempo.ui.dialog.ShareUpdateDialog>().single()

    private fun saveEdit() {
        (editDialog().requireDialog() as androidx.appcompat.app.AlertDialog)
            .getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        settle()
    }

    // COMP-1 (v1 review): a link with no expiry crashed the edit dialog (getExpires().getTime()).
    // Saving it without picking a date keeps it without one: no expires is sent
    @Test
    fun editingALinkWithNoExpiryKeepsItWithout() {
        openShare()
        tap(R.string.share_bottom_sheet_update)

        saveEdit()

        val update = screen.server.only("updateShare")
        assertEquals("sh1", update.arg<String>(0))
        assertEquals("Kind of Blue", update.arg<String>(1))
        assertEquals(null, update.arg<Long>(2))
    }

    // COMP-1: the dialog read its link from the share sheet's view model, filled just before the
    // sheet closed; after process death it came back alone with an empty one and crashed. It keeps
    // the link in its arguments now, which a re-created dialog gets back
    @Test
    fun theEditDialogKeepsItsLinkWhenItIsRecreated() {
        openShare()
        tap(R.string.share_bottom_sheet_update)
        screen.recreate()
        settle()

        saveEdit()

        assertEquals("sh1", screen.server.only("updateShare").arg<String>(0))
    }

    // Code review of COMP-1: the date picker came back after a rotation without its OK listener,
    // so a date picked on it was dropped and Save sent the old expiry (none here)
    @Test
    fun aDatePickedAfterTheScreenTurnsIsTheOneSaved() {
        openShare()
        tap(R.string.share_bottom_sheet_update)
        editDialog().requireDialog().findViewById<android.view.View>(R.id.share_expiration_text_view).performClick()
        settle()
        screen.recreate()
        settle()

        val picker = screen.activity.supportFragmentManager.fragments
            .filterIsInstance<com.google.android.material.datepicker.MaterialDatePicker<*>>().single()
        val picked = picker.selection as Long
        picker.requireDialog().findViewById<android.view.View>(com.google.android.material.R.id.confirm_button).performClick()
        settle()
        saveEdit()

        assertEquals(picked, screen.server.only("updateShare").arg<Long>(2))
    }

    @Test
    fun editingALinkWithAnExpiryKeepsItsDate() {
        open(R.id.shareBottomSheetDialog, Bundle().apply {
            putParcelable(Constants.SHARE_OBJECT, Share().apply {
                id = "sh2"; url = "https://music.example/share/sh2"; description = "Road trip"
                expires = java.util.Date(1_900_000_000_000L)
            })
        })
        tap(R.string.share_bottom_sheet_update)

        saveEdit()

        assertEquals(1_900_000_000_000L, screen.server.only("updateShare").arg<Long>(2))
    }

    // Owner's rule (destructive actions ask first): Delete link deleted at once before UI-B3. The
    // shares list is read again once the server has deleted it, not straight after the request
    @Test
    fun deletingALinkAsksFirstAndRefreshesTheSharesOnceDeleted() {
        openShare()
        tap(R.string.share_bottom_sheet_delete)
        assertTrue(confirmDialog().isShowing)
        assertEquals(0, screen.server.count("deleteShare"))

        confirmDialog().getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        settle()
        val delete = screen.server.only("deleteShare")
        assertEquals("sh1", delete.arg<String>(0))
        val sharesBefore = screen.server.count("getShares")

        delete.reply { }
        settle()

        assertEquals(sharesBefore + 1, screen.server.count("getShares"))
    }

    @Test
    fun aDeleteTheServerRefusesIsSaidAndNothingIsReadAgain() {
        openShare()
        tap(R.string.share_bottom_sheet_delete)
        confirmDialog().getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        settle()
        val sharesBefore = screen.server.count("getShares")

        screen.server.only("deleteShare").fail()
        settle()

        assertEquals(context.getString(R.string.share_delete_failed), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertEquals(sharesBefore, screen.server.count("getShares"))
    }

    // The question was a plain dialog: a rotation took it away, and the answer with it
    @Test
    fun theDeleteQuestionIsStillThereAfterARotation() {
        openShare()
        tap(R.string.share_bottom_sheet_delete)

        screen.recreate()
        settle()

        val asking = screen.activity.supportFragmentManager.fragments.filterIsInstance<com.cappielloantonio.tempo.ui.dialog.DeleteShareDialog>().single()
        val confirm = asking.requireDialog() as androidx.appcompat.app.AlertDialog
        assertTrue(confirm.isShowing)
        confirm.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        settle()
        assertEquals("sh1", screen.server.only("deleteShare").arg<String>(0))
    }

    // getArtist answered nothing for an artist it couldn't read: no message, and the sheet stayed open
    @Test
    fun goToAnArtistThatCantBeReadSaysSoAndCloses() {
        openSong(song().apply { artistId = "nobody" })
        tap(R.string.song_bottom_sheet_go_to_artist)

        assertEquals(context.getString(R.string.song_bottom_sheet_error_retrieving_artist), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertEquals(null, sheet())
    }

    @Test
    fun goToAKnownArtistOpensTheirPage() {
        openSong()
        tap(R.string.song_bottom_sheet_go_to_artist)

        assertEquals(R.id.artistPageFragment, screen.destination)
    }

    @Test
    fun cancellingTheDeleteKeepsTheLink() {
        openShare()
        tap(R.string.share_bottom_sheet_delete)

        confirmDialog().getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick()
        settle()

        assertEquals(0, screen.server.count("deleteShare"))
    }

    // Review of UI-B3: a row waiting for its answer took a second tap and ran twice
    @Test
    fun aSecondTapWhileTheFirstWaitsDoesNothing() {
        screen.store.edit().putBoolean("share", true).apply()
        openSong()
        val share = textViews(sheet()!!.requireDialog().window!!.decorView)
            .single { it.isShown && it.text.toString() == context.getString(R.string.song_bottom_sheet_share) }

        share.performClick()
        share.performClick()
        settle()

        assertEquals(1, screen.server.count("createShare"))
    }

    // The row shows only with sharing on, so "Sharing is off on your server" was never the reason
    @Test
    fun aFailedShareSaysItFailed() {
        screen.store.edit().putBoolean("share", true).apply()
        openSong()
        tap(R.string.song_bottom_sheet_share)

        screen.server.last("createShare").fail()
        settle()

        assertEquals(context.getString(R.string.share_create_failed), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        // Through the application: from the sheet, it went within a second as the sheet closed
        val toastContext = org.robolectric.util.ReflectionHelpers.getField<android.content.Context>(
            org.robolectric.shadows.ShadowToast.getLatestToast(), "mContext")
        assertTrue(toastContext is android.app.Application)
    }

    // Review of UI-B3: an album not synced yet has no songs, and Shuffle replaced the queue with an empty one
    @Test
    fun anAlbumWithNoSongsStartsNoQueue() {
        open(R.id.albumBottomSheetDialog, Bundle().apply {
            putParcelable(Constants.ALBUM_OBJECT, AlbumID3().apply { id = "not-synced"; name = "Elsewhere" })
        })
        tap(R.string.album_bottom_sheet_shuffle)

        screen.media.verify({ MediaManager.startQueue(anyFuture(), anyList(), anyInt(), any(QueueSource::class.java)) }, never())
    }
}
