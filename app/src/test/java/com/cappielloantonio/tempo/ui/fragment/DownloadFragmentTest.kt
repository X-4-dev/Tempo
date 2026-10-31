package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.lifecycle.ViewModelProvider
import com.cappielloantonio.tempo.model.DownloadStack
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.ui.dialog.RemoveDownloadsDialog
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.viewmodel.DownloadViewModel
import androidx.appcompat.app.AlertDialog
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.media3.common.MediaItem
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.ui.dialog.PlaylistChooserDialog
import com.cappielloantonio.tempo.util.DownloadUtil
import com.cappielloantonio.tempo.util.PlaylistSongIds
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.argThat
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.annotation.SQLiteMode
import org.robolectric.shadows.ShadowDialog

/** The Downloads page in the running app (Robolectric, MainActivity). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class DownloadFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen

    @Before
    fun setUp() {
        screen = MainScreen().signedIn().launch()
    }

    @After
    fun tearDown() {
        screen.close()
    }

    // An empty Downloads page was a dead end (UI refresh §5.4)
    @Test
    fun anEmptyDownloadsPageOffersAlbums() {
        screen.open(R.id.downloadFragment)
        screen.idle()
        val browse = screen.page.requireView().findViewById<View>(R.id.empty_download_browse_button)

        assertEquals(View.VISIBLE, screen.page.requireView().findViewById<View>(R.id.empty_download_layout).visibility)
        assertEquals(View.VISIBLE, browse.visibility)

        browse.performClick()
        screen.idle()

        assertEquals(R.id.albumCatalogueFragment, screen.destination)
    }

    // ---- Selecting several downloads (2026-10-31) ----------------------------------------------

    private fun downloaded(vararg ids: String) {
        screen.database.db.downloadDao().insertAll(ids.mapIndexed { i, id ->
            Download(id).apply {
                title = "Song $id"
                artist = "Artist"
                album = "Album"
                albumId = "al-1"
                artistId = "ar-1"
                track = i + 1
                downloadState = 1
                downloadUri = "content://media/external/audio/$id"
            }
        })
    }

    private fun openDownloads(vararg ids: String): View {
        downloaded(*ids)
        screen.open(R.id.downloadFragment)
        screen.idle()
        return screen.page.requireView()
    }

    // Laid out again first: a pick redraws every row, and a row waiting for that has no position
    private fun View.row(position: Int): View {
        screen.idle()
        val list = findViewById<RecyclerView>(R.id.downloaded_recycler_view)
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.AT_MOST))
        list.layout(0, 0, 1080, list.measuredHeight)
        return list.findViewHolderForAdapterPosition(position)!!.itemView
    }

    private fun View.visible(id: Int) = findViewById<View>(id).visibility == View.VISIBLE

    @Test
    fun selectingSwapsTheHeaderForTheSelectionsActions() {
        val page = openDownloads("s1", "s2", "s3")
        assertTrue(page.visible(R.id.shuffle_downloaded_text_view_clickable))
        assertFalse(page.visible(R.id.downloaded_selection_play_next_button))

        page.row(2).performLongClick()
        page.row(0).performClick()
        screen.idle()

        assertEquals("2 selected", page.findViewById<TextView>(R.id.downloaded_text_view_refreshable).text.toString())
        assertEquals("2 songs", page.findViewById<TextView>(R.id.downloaded_count_label).text.toString())
        assertFalse(page.visible(R.id.shuffle_downloaded_text_view_clickable))
        assertFalse(page.visible(R.id.downloaded_group_by_image_view))
        assertTrue(page.visible(R.id.downloaded_selection_close_image_view))
        assertTrue(page.visible(R.id.downloaded_selection_play_next_button))
        assertTrue(page.visible(R.id.downloaded_selection_add_to_playlist_button))
        assertTrue(page.visible(R.id.downloaded_selection_remove_button))
    }

    @Test
    fun playNextQueuesThePickedSongsInTheOrderPicked() {
        val page = openDownloads("s1", "s2", "s3")

        page.row(2).performLongClick()
        page.row(0).performClick()
        page.findViewById<View>(R.id.downloaded_selection_play_next_button).performClick()
        screen.idle()

        screen.media.verify { MediaManager.enqueue(any(), argThat<List<Child>> { songs -> songs.map { it.id } == listOf("s3", "s1") }, eq(true)) }
        // Done: back to browsing
        assertTrue(page.visible(R.id.shuffle_downloaded_text_view_clickable))
        assertEquals("Downloads", page.findViewById<TextView>(R.id.downloaded_text_view_refreshable).text.toString())
    }

    @Test
    fun addToPlaylistOffersThePickedSongsInTheOrderPicked() {
        val page = openDownloads("s1", "s2", "s3")

        page.row(1).performLongClick()
        page.row(2).performClick()
        page.row(0).performClick()
        page.findViewById<View>(R.id.downloaded_selection_add_to_playlist_button).performClick()
        screen.idle()

        val chooser = screen.activity.supportFragmentManager.fragments.filterIsInstance<PlaylistChooserDialog>().single()
        assertEquals(listOf("s2", "s3", "s1"), PlaylistSongIds.songs(chooser.requireArguments())!!.map { it.id })
    }

    @Test
    fun removeAsksFirstThenRemovesThePickedDownloads() {
        val page = openDownloads("s1", "s2", "s3")
        val tracker = DownloadUtil.getDownloadTracker(screen.activity)

        page.row(0).performLongClick()
        page.row(2).performClick()
        page.findViewById<View>(R.id.downloaded_selection_remove_button).performClick()
        screen.idle()
        verify(tracker, never()).remove(anyList<MediaItem>(), anyList<Download>())

        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertEquals("Remove 2 songs from this device?", dialog.findViewById<TextView>(android.R.id.message)!!.text.toString())
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screen.idle()

        verify(tracker).remove(anyList<MediaItem>(), argThat<List<Download>> { downloads -> downloads.map { it.id } == listOf("s1", "s3") })
    }

    private fun chooser() = screen.activity.supportFragmentManager.fragments.filterIsInstance<PlaylistChooserDialog>().single()

    // Review 2026-10-31: the picks ended as the chooser opened, so cancelling it lost them
    @Test
    fun aCancelledPlaylistChooserKeepsThePicks() {
        val page = openDownloads("s1", "s2", "s3")
        page.row(1).performLongClick()
        page.row(0).performClick()
        page.findViewById<View>(R.id.downloaded_selection_add_to_playlist_button).performClick()
        screen.idle()

        chooser().dismiss()
        screen.idle()

        assertEquals("2 selected", page.findViewById<TextView>(R.id.downloaded_text_view_refreshable).text.toString())
    }

    @Test
    fun pickingAPlaylistEndsTheSelection() {
        val page = openDownloads("s1", "s2", "s3")
        page.row(1).performLongClick()
        page.findViewById<View>(R.id.downloaded_selection_add_to_playlist_button).performClick()
        screen.idle()

        chooser().onPlaylistClick(Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, Playlist("p1")) })
        screen.idle()

        assertEquals("Downloads", page.findViewById<TextView>(R.id.downloaded_text_view_refreshable).text.toString())
        assertTrue(page.visible(R.id.shuffle_downloaded_text_view_clickable))
    }

    // Review 2026-10-31: the question and the picks were both lost on a rotation
    @Test
    fun thePicksAndTheRemoveQuestionOutliveARotation() {
        var page = openDownloads("s1", "s2", "s3")
        val tracker = DownloadUtil.getDownloadTracker(screen.activity)
        page.row(2).performLongClick()
        page.row(0).performClick()
        page.findViewById<View>(R.id.downloaded_selection_remove_button).performClick()
        screen.idle()

        screen.recreate()
        page = screen.page.requireView()

        assertEquals("2 selected", page.findViewById<TextView>(R.id.downloaded_text_view_refreshable).text.toString())
        val dialog = (screen.page.childFragmentManager.fragments.filterIsInstance<RemoveDownloadsDialog>().single().dialog as AlertDialog)
        assertEquals("Remove 2 songs from this device?", dialog.findViewById<TextView>(android.R.id.message)!!.text.toString())
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screen.idle()

        verify(tracker).remove(anyList<MediaItem>(), argThat<List<Download>> { downloads -> downloads.map { it.id } == listOf("s3", "s1") })
    }

    // Review 2026-10-31: with every download gone inside a group, Back popped the last level, then crashed
    @Test
    fun backNeverEmptiesTheLevelsWhenTheDownloadsAreGone() {
        openDownloads("s1", "s2")
        val levels = ViewModelProvider(screen.activity)[DownloadViewModel::class.java]
        levels.pushViewStack(DownloadStack(Constants.DOWNLOAD_TYPE_ALBUM, "al-1"))
        screen.idle()

        screen.database.db.downloadDao().deleteAll()
        screen.idle()
        repeat(3) {
            screen.activity.onBackPressedDispatcher.onBackPressed()
            screen.idle()
        }

        assertEquals(1, levels.viewStack.value!!.size)
    }

    @Test
    fun backStopsSelectingAndStaysOnDownloads() {
        val page = openDownloads("s1", "s2")
        page.row(0).performLongClick()
        screen.idle()

        screen.activity.onBackPressedDispatcher.onBackPressed()
        screen.idle()

        assertEquals(R.id.downloadFragment, screen.destination)
        assertTrue(page.visible(R.id.shuffle_downloaded_text_view_clickable))
        assertFalse(page.visible(R.id.downloaded_selection_close_image_view))
    }
}
