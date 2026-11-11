package com.cappielloantonio.tempo.ui.fragment

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.EditText
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.sonic.BlendItem
import com.cappielloantonio.tempo.sonic.BlendSide
import com.cappielloantonio.tempo.sonic.BlendStore
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.testing.Sonic
import com.cappielloantonio.tempo.ui.dialog.BlendPickerSheet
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

/** The Blend page as images (Roborazzi), against the approved boards (spec T5). Images in src/test/screenshots/blend. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class BlendScreenshotTest {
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

    private fun open(qualifiers: String?, filled: Boolean) {
        if (qualifiers != null) RuntimeEnvironment.setQualifiers(qualifiers)
        val screen = MainScreen().signedIn().also { screen = it }
        network = mockStatic(NetworkUtil::class.java).also { n -> n.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(false) }
        AccountScope.switched()
        Sonic.advertise("audioMuseAlchemy")
        screen.launch()
        library = InMemoryLibrary().also { lib ->
            lib.seed {
                artist(ArtistRow(id = "evans", name = "Bill Evans", sortName = "bill evans"))
                artist(ArtistRow(id = "ana", name = "Ana", sortName = "ana"))
                album(AlbumRow(id = "al1", name = "Waltz for Debby", sortName = "waltz for debby", albumArtistId = "evans", albumArtist = "Bill Evans"))
                song(SongRow(id = "s1", albumId = "al1", title = "Sliver Lane", sortTitle = "sliver lane", artist = "Ana", artistId = "ana", duration = 238))
                song(SongRow(id = "s2", albumId = "al1", title = "Peace Piece", sortTitle = "peace piece", artist = "Bill Evans", artistId = "evans", duration = 401))
                song(SongRow(id = "s3", albumId = "al1", title = "Deep", sortTitle = "deep", artist = "Sleepwave", duration = 250))
                song(SongRow(id = "s4", albumId = "al1", title = "Blue in Green", sortTitle = "blue in green", artist = "Miles Davis", duration = 337))
                song(SongRow(id = "s5", albumId = "al1", title = "Naima", sortTitle = "naima", artist = "John Coltrane", duration = 261))
            }
        }
        if (filled) {
            BlendStore.put(BlendItem(BlendItem.Kind.SONG, "s1", "Sliver Lane", "Ana"), BlendSide.ADD)
            BlendStore.put(BlendItem(BlendItem.Kind.ARTIST, "evans", "Bill Evans"), BlendSide.ADD)
            BlendStore.put(BlendItem(BlendItem.Kind.SONG, "s2", "Peace Piece", "Bill Evans"), BlendSide.ADD)
            BlendStore.put(BlendItem(BlendItem.Kind.SONG, "gone", "Gone Tomorrow"), BlendSide.ADD)
            BlendStore.put(BlendItem(BlendItem.Kind.SONG, "s3", "Deep", "Sleepwave"), BlendSide.SUBTRACT)
        }
        screen.open(R.id.blendFragment)
        settle()
    }

    private fun settle() {
        repeat(4) {
            library?.idle()
            screen!!.idle()
        }
    }

    private fun results() {
        screen!!.page.requireView().findViewById<View>(R.id.blend_make).performClick()
        settle()
        Sonic.answer(screen!!.server.last("createSonicAlchemy"), "s4", "s5", "s2")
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
        image.captureRoboImage("src/test/screenshots/blend/$name.png")
    }

    @Test
    fun blendEmpty() {
        open(null, filled = false)
        shoot("empty")
    }

    @Test
    fun blendFilled() {
        open(null, filled = true)
        shoot("filled")
    }

    @Test
    fun blendResults() {
        open(null, filled = true)
        results()
        shoot("results")
    }

    @Test
    fun blendResultsDark() {
        open("+night", filled = true)
        results()
        shoot("results_dark")
    }

    @Test
    fun blendFilledGreek() {
        open("+el", filled = true)
        shoot("filled_el")
    }

    @Test
    fun blendPicker() {
        open(null, filled = true)
        screen!!.page.requireView().findViewById<View>(R.id.blend_add_more).performClick()
        settle()
        val sheet = screen!!.page.childFragmentManager.fragments.filterIsInstance<BlendPickerSheet>().single()
        val root = sheet.requireView()
        root.findViewById<EditText>(R.id.blend_picker_input).apply {
            setText("ana")
            isCursorVisible = false
        }
        settle()
        shoot("picker", root)
    }

    // The Blend's own Library section under Artists A–Z: spaced as the sections around it (owner, 2026-11-11)
    @Test
    fun libraryWithTheBlendSection() {
        open(null, filled = false)
        screen!!.open(R.id.libraryFragment)
        settle()
        shoot("library")
    }
}
