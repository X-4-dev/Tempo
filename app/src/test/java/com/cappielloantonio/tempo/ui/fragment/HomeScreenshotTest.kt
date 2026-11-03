package com.cappielloantonio.tempo.ui.fragment

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumList2
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Starred2
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode
import java.time.Year

/**
 * Home's music tab as an image (Roborazzi), light and dark, with its sections filled: what UI-B6
 * (sections as a table) must leave as it was. Images in src/test/screenshots/home.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class HomeScreenshotTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private var screen: MainScreen? = null
    private var library: InMemoryLibrary? = null
    private val thisYear = Year.now().value

    @After
    fun tearDown() {
        try {
            library?.close()
        } finally {
            screen?.close()
        }
    }

    private fun song(id: String, title: String) = Child(id).apply { this.title = title; artist = "Miles Davis"; album = "Kind of Blue"; duration = 300 }
    private fun album(id: String, name: String) = AlbumID3().apply { this.id = id; this.name = name; artist = "Miles Davis" }
    private fun artist(id: String, name: String) = ArtistID3().apply { this.id = id; this.name = name; albumCount = 3 }

    private fun shoot(name: String, qualifiers: String? = null) {
        if (qualifiers != null) RuntimeEnvironment.setQualifiers(qualifiers)
        val screen = MainScreen().signedIn().also { screen = it }
        val library = InMemoryLibrary().also { library = it }
        library.seed {
            album(AlbumRow(id = "kob", name = "Kind of Blue", albumArtist = "Miles Davis", maxYear = thisYear, createdAt = 3L))
            album(AlbumRow(id = "bb", name = "Birth of the Cool", albumArtist = "Miles Davis", maxYear = 1957, createdAt = 2L))
            album(AlbumRow(id = "sk", name = "Sketches of Spain", albumArtist = "Miles Davis", maxYear = 1960, createdAt = 1L))
        }
        screen.launch()
        screen.server.calls("getAlbumList2").forEach { call ->
            if (call.arg<String>(0) == "frequent") call.reply { it.albumList2 = AlbumList2().apply { albums = listOf(album("bb", "Birth of the Cool"), album("sk", "Sketches of Spain")) } }
        }
        screen.server.calls("getStarred2").forEach { call ->
            call.reply {
                it.starred2 = Starred2().apply {
                    songs = listOf(song("s1", "So What"), song("s2", "Freddie Freeloader"), song("s3", "Blue in Green"))
                    albums = listOf(album("kob", "Kind of Blue"))
                    artists = listOf(artist("miles", "Miles Davis"), artist("coltrane", "John Coltrane"))
                }
            }
        }
        repeat(3) {
            library.idle()
            screen.idle()
        }

        val home = screen.activity.findViewById<View>(R.id.home_linear_layout_container)
        home.measure(View.MeasureSpec.makeMeasureSpec(screen.activity.window.decorView.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        home.layout(0, 0, home.measuredWidth, home.measuredHeight)
        val image = Bitmap.createBitmap(home.width, home.height, Bitmap.Config.ARGB_8888)
        image.eraseColor(android.graphics.Color.MAGENTA) // nothing drawn shows
        home.draw(Canvas(image))
        image.captureRoboImage("src/test/screenshots/home/$name.png")
    }

    @Test
    fun light() = shoot("home")

    @Test
    fun dark() = shoot("home_dark", "+night")
}
