package com.cappielloantonio.tempo.ui.fragment

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.Preferences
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
 * The Downloads page as images (Roborazzi), in each grouping, light, dark and Greek, and while
 * selecting: what UI-D (the rows worked out in DownloadViewModel) must leave as it was. Two albums by
 * two artists, one album on two discs. Images in src/test/screenshots/downloads.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class DownloadScreenshotTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private var screen: MainScreen? = null

    @After
    fun tearDown() {
        screen?.close()
    }

    private fun download(id: String, title: String, album: String, albumId: String, artist: String, artistId: String,
                         track: Int, disc: Int, genre: String, year: Int) = Download(id).apply {
        this.title = title
        this.album = album
        this.albumId = albumId
        this.artist = artist
        this.artistId = artistId
        this.track = track
        discNumber = disc
        this.genre = genre
        this.year = year
        duration = 300
        downloadState = 1
        downloadUri = "content://media/external/audio/$id"
    }

    private fun open(grouping: String, qualifiers: String? = null): View {
        if (qualifiers != null) RuntimeEnvironment.setQualifiers(qualifiers)
        val screen = MainScreen().signedIn().also { screen = it }
        Preferences.setDefaultDownloadViewType(grouping)
        screen.launch()
        screen.database.db.downloadDao().insertAll(listOf(
            download("k1", "So What", "Kind of Blue", "kob", "Miles Davis", "miles", 1, 1, "Jazz", 1959),
            download("k2", "Freddie Freeloader", "Kind of Blue", "kob", "Miles Davis", "miles", 2, 1, "Jazz", 1959),
            download("k3", "Flamenco Sketches", "Kind of Blue", "kob", "Miles Davis", "miles", 1, 2, "Jazz", 1959),
            download("a1", "Acknowledgement", "A Love Supreme", "als", "John Coltrane", "coltrane", 1, 1, "Jazz", 1965),
            download("a2", "Resolution", "A Love Supreme", "als", "John Coltrane", "coltrane", 2, 1, "Spiritual Jazz", 1965),
        ))
        screen.open(R.id.downloadFragment)
        repeat(3) { screen.settleDatabase() }
        return screen.page.requireView()
    }

    private fun shoot(page: View, name: String) {
        val decor = screen!!.activity.window.decorView
        page.measure(View.MeasureSpec.makeMeasureSpec(decor.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(decor.height, View.MeasureSpec.EXACTLY))
        page.layout(0, 0, page.measuredWidth, page.measuredHeight)
        val image = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
        image.eraseColor(com.google.android.material.color.MaterialColors.getColor(page, com.google.android.material.R.attr.colorSurface))
        page.draw(Canvas(image))
        image.captureRoboImage("src/test/screenshots/downloads/$name.png")
    }

    private fun rows(page: View): RecyclerView = page.findViewById(R.id.downloaded_recycler_view)

    @Test
    fun songs() = shoot(open(Constants.DOWNLOAD_TYPE_TRACK), "songs")

    @Test
    fun songsDark() = shoot(open(Constants.DOWNLOAD_TYPE_TRACK, "+night"), "songs_dark")

    @Test
    fun albums() = shoot(open(Constants.DOWNLOAD_TYPE_ALBUM), "albums")

    @Test
    fun albumsGreek() = shoot(open(Constants.DOWNLOAD_TYPE_ALBUM, "+el"), "albums_el")

    @Test
    fun artists() = shoot(open(Constants.DOWNLOAD_TYPE_ARTIST), "artists")

    @Test
    fun genres() = shoot(open(Constants.DOWNLOAD_TYPE_GENRE), "genres")

    @Test
    fun years() = shoot(open(Constants.DOWNLOAD_TYPE_YEAR), "years")

    @Test
    fun anArtistOpened() {
        val page = open(Constants.DOWNLOAD_TYPE_ARTIST)
        shoot(page, "artists")
        rows(page).findViewHolderForAdapterPosition(1)!!.itemView.performClick()
        repeat(2) { screen!!.settleDatabase() }
        shoot(page, "artist_opened")
    }

    @Test
    fun selecting() {
        val page = open(Constants.DOWNLOAD_TYPE_ALBUM)
        shoot(page, "albums")
        rows(page).findViewHolderForAdapterPosition(1)!!.itemView.performLongClick()
        rows(page).findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        screen!!.idle()
        shoot(page, "albums_selecting")
    }
}
