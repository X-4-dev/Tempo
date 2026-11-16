package com.cappielloantonio.tempo.ui.fragment

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.EditText
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SonicMatch
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.testing.Sonic
import com.cappielloantonio.tempo.util.AccountScope
import com.cappielloantonio.tempo.util.NetworkUtil
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode

/** The Ask page and its Library card as images (Roborazzi), against boards 1 and 4–10 (spec T6). Images in src/test/screenshots/ask. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AskScreenshotTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private var screen: MainScreen? = null
    private var library: InMemoryLibrary? = null
    private var network: MockedStatic<NetworkUtil>? = null

    @After
    fun tearDown() {
        try {
            library?.close()
            network?.close()
        } finally {
            screen?.close()
        }
    }

    private fun launch(qualifiers: String?) {
        if (qualifiers != null) RuntimeEnvironment.setQualifiers(qualifiers)
        val screen = MainScreen().signedIn().also { screen = it }
        network = mockStatic(NetworkUtil::class.java).also { n -> n.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(false) }
        AccountScope.switched()
        Sonic.advertise("audioMuseClap", "audioMuseLlm", "audioMuseAlchemy")
        screen.launch()
        library = InMemoryLibrary().also { lib ->
            lib.seed {
                album(AlbumRow(id = "al1", name = "Britpop", sortName = "britpop"))
                song(SongRow(id = "s1", albumId = "al1", title = "Alright", sortTitle = "alright", artist = "Supergrass", duration = 181))
                song(SongRow(id = "s2", albumId = "al1", title = "Common People", sortTitle = "common people", artist = "Pulp", duration = 351))
                song(SongRow(id = "s3", albumId = "al1", title = "There She Goes", sortTitle = "there she goes", artist = "The La’s", duration = 162))
                song(SongRow(id = "s4", albumId = "al1", title = "Girls & Boys", sortTitle = "girls & boys", artist = "Blur", duration = 290))
                song(SongRow(id = "s5", albumId = "al1", title = "Lazy", sortTitle = "lazy", artist = "Suede", duration = 258))
                song(SongRow(id = "s6", albumId = "al1", title = "Going Underground", sortTitle = "going underground", artist = "The Jam", duration = 175))
            }
        }
    }

    private fun open(qualifiers: String? = null) {
        launch(qualifiers)
        screen!!.open(R.id.askFragment)
        settle()
    }

    private fun settle() {
        repeat(4) {
            library?.idle()
            screen!!.idle()
        }
    }

    private fun type(text: String) {
        screen!!.page.requireView().findViewById<EditText>(R.id.ask_input).setText(text)
        settle()
    }

    private fun make(text: String) {
        type(text)
        screen!!.page.requireView().findViewById<View>(R.id.ask_make).performClick()
        settle()
    }

    private fun answered(name: String) {
        screen!!.server.last("createPromptPlaylist").reply { r ->
            r.name = name
            r.sonicMatch = listOf("s1", "s2", "s3", "s4", "s5", "s6").map { id -> SonicMatch().apply { entry = Child(id = id); similarity = -1.0 } }
        }
        settle()
    }

    private fun shoot(name: String, page: View = screen!!.page.requireView()) {
        val decor = screen!!.activity.window.decorView
        page.measure(View.MeasureSpec.makeMeasureSpec(decor.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(decor.height, View.MeasureSpec.EXACTLY))
        page.layout(0, 0, page.measuredWidth, page.measuredHeight)
        val image = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
        image.eraseColor(com.google.android.material.color.MaterialColors.getColor(page, com.google.android.material.R.attr.colorSurface))
        page.draw(Canvas(image))
        image.captureRoboImage("src/test/screenshots/ask/$name.png")
    }

    @Test
    fun askEmpty() {
        open()
        shoot("empty")
    }

    @Test
    fun askTyped() {
        open()
        // Long enough to wrap (board 5)
        type("upbeat 90s British guitar music for a long drive along the coast with the windows down")
        shoot("typed")
    }

    @Test
    fun askAsking() {
        open()
        make("upbeat 90s British guitar music for a drive")
        shoot("asking")
    }

    @Test
    fun askResults() {
        open("+night")
        make("upbeat 90s British guitar music for a drive")
        answered("upbeat 90s British guitar music for a drive")
        shoot("results_dark")
    }

    @Test
    fun askResultsLightGreek() {
        open("+el")
        make("ήρεμη τζαζ με πιάνο για ένα βροχερό απόγευμα")
        answered("ήρεμη τζαζ με πιάνο για ένα βροχερό απόγευμα")
        shoot("results_el")
    }

    @Test
    fun askUnavailable() {
        open()
        make("upbeat 90s British guitar music for a drive")
        screen!!.server.last("createPromptPlaylist").refuse(0, "AudioMuse isn't available: the prompt playlist is off")
        settle()
        shoot("unavailable")
    }

    @Test
    fun libraryWithAsk() {
        launch(null)
        screen!!.open(R.id.libraryFragment)
        settle()
        shoot("library")
    }
}
