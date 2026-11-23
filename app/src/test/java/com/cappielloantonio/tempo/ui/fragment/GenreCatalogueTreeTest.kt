package com.cappielloantonio.tempo.ui.fragment

import android.view.View
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The "See all" genres page: tiles before the switch, the tree after it (owner 2026-11-22, board 4). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class GenreCatalogueTreeTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private var library: InMemoryLibrary? = null

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
    }

    @After
    fun tearDown() {
        library?.close()
        screen.close()
    }

    private fun settle() {
        repeat(4) {
            screen.idle()
            Thread.sleep(20)
            screen.idle()
        }
    }

    private fun list(): RecyclerView {
        val list = screen.page.requireView().findViewById<RecyclerView>(R.id.genre_catalogue_recycler_view)
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(20000, View.MeasureSpec.EXACTLY))
        list.layout(0, 0, 1080, 20000)
        return list
    }

    /** The rows' names, top to bottom. */
    private fun names(): List<String> {
        val list = list()
        return (0 until list.childCount).map { list.getChildAt(it).findViewById<TextView>(R.id.genre_tree_label)?.text?.toString() ?: "" }
    }

    private fun row(name: String): View {
        val list = list()
        return (0 until list.childCount).map { list.getChildAt(it) }.first { it.findViewById<TextView>(R.id.genre_tree_label)?.text?.toString() == name }
    }

    @Test
    fun withSoundGenresSeeAllIsTheTreeAndTheArrowOpensSubgenres() {
        screen.launch()
        library = InMemoryLibrary().also { lib ->
            lib.seed {
                album(AlbumRow(id = "a1", name = "A1"))
                song(SongRow(id = "s1", albumId = "a1", title = "One"))
                song(SongRow(id = "s2", albumId = "a1", title = "Two"))
                genreTree(Triple("Jazz", null, false), Triple("Bebop", "Jazz", false), Triple("Blues", null, false))
                soundGenres("s1", "Bebop", "Jazz")
                soundGenres("s2", "Blues")
                soundSource()
            }
            lib.db.syncDao().recountGenres()
        }
        screen.open(R.id.genreCatalogueFragment, null)
        settle()

        assertEquals(listOf("Blues", "Jazz"), names())
        assertEquals(View.GONE, screen.page.requireView().findViewById<View>(R.id.genre_list_sort_image_view).visibility)
        assertEquals(View.INVISIBLE, row("Blues").findViewById<View>(R.id.genre_tree_arrow).visibility)

        row("Jazz").findViewById<View>(R.id.genre_tree_arrow).performClick()
        settle()
        assertEquals(listOf("Blues", "Jazz", "Bebop"), names())
        // Album counts come from album_genre, which the sync writes and this seed does not
        assertEquals("1 song · 0 albums", row("Bebop").findViewById<TextView>(R.id.genre_tree_count).text.toString())
        // Thousands are grouped as the albums' are ("80706 songs · 6,682 albums" before, device check 2026-11-23)
        assertEquals("12,345 songs · 1,234 albums", com.cappielloantonio.tempo.ui.adapter.GenreTreeAdapter.counts(screen.activity, 12345, 1234))

        row("Jazz").findViewById<View>(R.id.genre_tree_arrow).performClick()
        settle()
        assertEquals(listOf("Blues", "Jazz"), names())
    }

    @Test
    fun beforeTheSwitchSeeAllKeepsTheTiles() {
        screen.launch()
        library = InMemoryLibrary().also { lib ->
            lib.seed {
                genre("g1", "Rock")
                genreTree(Triple("Jazz", null, false))
            }
        }
        screen.open(R.id.genreCatalogueFragment, null)
        settle()

        val list = list()
        assertEquals(1, list.childCount)
        assertEquals("Rock", list.getChildAt(0).findViewById<TextView>(R.id.genre_label).text.toString())
        assertEquals(View.VISIBLE, screen.page.requireView().findViewById<View>(R.id.genre_list_sort_image_view).visibility)
    }
}
