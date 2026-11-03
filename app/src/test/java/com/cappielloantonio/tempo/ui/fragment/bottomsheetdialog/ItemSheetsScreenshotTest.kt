package com.cappielloantonio.tempo.ui.fragment.bottomsheetdialog

import android.os.Bundle
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.fragment.app.DialogFragment
import androidx.navigation.fragment.NavHostFragment
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Share
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode

/**
 * The five item sheets as images (Roborazzi), light and dark, and the song sheet in Greek: what UI-B3
 * must leave as it was, row for row. The images are in src/test/screenshots/sheets; record them with
 * -Proborazzi.record=true and check against them with -Proborazzi.verify=true (handoff/TESTING.md).
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class ItemSheetsScreenshotTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private var screen: MainScreen? = null
    private var library: InMemoryLibrary? = null

    @After
    fun tearDown() {
        try {
            library?.close()
        } finally {
            screen?.close()
        }
    }

    private fun start(qualifiers: String? = null) {
        if (qualifiers != null) RuntimeEnvironment.setQualifiers(qualifiers)
        screen = MainScreen().signedIn().launch()
        library = InMemoryLibrary().apply {
            seed {
                artist(ArtistRow(id = "miles", name = "Miles Davis", sortName = "miles davis"))
                album(AlbumRow(id = "kob", name = "Kind of Blue", sortName = "kind of blue", albumArtistId = "miles", albumArtist = "Miles Davis"))
                song(SongRow(id = "s1", albumId = "kob", title = "So What", track = 1, artistId = "miles", artist = "Miles Davis", album = "Kind of Blue"))
                song(SongRow(id = "s2", albumId = "kob", title = "Freddie Freeloader", track = 2, artistId = "miles", artist = "Miles Davis", album = "Kind of Blue"))
            }
        }
    }

    private fun settle() {
        repeat(3) {
            library!!.idle()
            screen!!.idle()
        }
    }

    private fun sheet(): DialogFragment {
        val host = screen!!.activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        return host.childFragmentManager.fragments.filterIsInstance<DialogFragment>().last { it.dialog?.isShowing == true }
    }

    private fun shoot(destination: Int, args: Bundle, name: String) {
        screen!!.open(destination, args)
        settle()
        // The sheet itself, drawn from its dialog's window (Roborazzi's view capture looks in the activity's)
        val panel = sheet().requireDialog().findViewById<android.view.View>(com.google.android.material.R.id.design_bottom_sheet)
        val image = android.graphics.Bitmap.createBitmap(panel.width, panel.height, android.graphics.Bitmap.Config.ARGB_8888)
        panel.draw(android.graphics.Canvas(image))
        image.captureRoboImage("src/test/screenshots/sheets/$name.png")
    }

    private fun song() = Child("s1").apply {
        title = "So What"; artist = "Miles Davis"; artistId = "miles"; album = "Kind of Blue"; albumId = "kob"
    }

    private fun songArgs() = Bundle().apply { putParcelable(Constants.TRACK_OBJECT, song()) }
    private fun albumArgs() = Bundle().apply {
        putParcelable(Constants.ALBUM_OBJECT, AlbumID3().apply { id = "kob"; name = "Kind of Blue"; artist = "Miles Davis"; artistId = "miles" })
    }
    private fun artistArgs() = Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, ArtistID3().apply { id = "miles"; name = "Miles Davis" }) }
    private fun downloadedArgs() = Bundle().apply {
        putParcelableArrayList(Constants.DOWNLOAD_GROUP, arrayListOf(song(), Child("s2").apply { title = "Freddie Freeloader" }))
        putString(Constants.DOWNLOAD_GROUP_TITLE, "Kind of Blue")
        putString(Constants.DOWNLOAD_GROUP_SUBTITLE, "Miles Davis")
    }
    private fun shareArgs() = Bundle().apply {
        putParcelable(Constants.SHARE_OBJECT, Share().apply { id = "sh1"; url = "https://music.example/share/sh1"; description = "Kind of Blue" })
    }

    private fun allSheets(suffix: String) {
        shoot(R.id.songBottomSheetDialog, songArgs(), "song$suffix")
        shoot(R.id.albumBottomSheetDialog, albumArgs(), "album$suffix")
        shoot(R.id.artistBottomSheetDialog, artistArgs(), "artist$suffix")
        shoot(R.id.downloadBottomSheetDialog, downloadedArgs(), "downloaded$suffix")
        shoot(R.id.shareBottomSheetDialog, shareArgs(), "share$suffix")
    }

    @Test
    fun light() {
        start()
        allSheets("")
    }

    @Test
    fun dark() {
        start("+night")
        allSheets("_dark")
    }

    @Test
    fun aDownloadedSongInGreek() {
        start("+el")
        screen!!.downloaded += "s1"
        shoot(R.id.songBottomSheetDialog, songArgs(), "song_downloaded_el")
    }
}
