package com.cappielloantonio.tempo.ui.fragment

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The headers of the "See all", Genres, Flashback and folder pages (Robolectric, the layouts
 * alone). They were a 172dp block with the title at its bottom, about 100dp of it empty; now they
 * fit their content, and their actions are labelled buttons rather than bare round icons.
 */
@RunWith(AndroidJUnit4::class)
class ListPageHeadersTest {
    private lateinit var screens: Screens

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private val headers = mapOf(
        R.layout.fragment_album_catalogue to R.id.album_info_sector,
        R.layout.fragment_album_list_page to R.id.album_info_sector,
        R.layout.fragment_artist_catalogue to R.id.artist_info_sector,
        R.layout.fragment_artist_list_page to R.id.artist_info_sector,
        R.layout.fragment_directory to R.id.directory_info_sector,
        R.layout.fragment_filter to R.id.genre_filter_info_sector,
        R.layout.fragment_genre_catalogue to R.id.genre_info_sector,
        R.layout.fragment_index to R.id.index_info_sector,
        R.layout.fragment_playlist_catalogue to R.id.album_info_sector,
        R.layout.fragment_podcast_channel_catalogue to R.id.podcast_channel_info_sector,
        R.layout.fragment_song_list_page to R.id.album_info_sector,
    )

    private fun header(layout: Int, id: Int): View =
        LayoutInflater.from(screens.activity().get()).inflate(layout, null).findViewById(id)

    private fun name(layout: Int) = screens.context.resources.getResourceEntryName(layout)

    private fun View.buttons(): List<Button> = when (this) {
        is Button -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).buttons() }
        else -> emptyList()
    }

    @Test
    fun theHeadersFitTheirContent() {
        val fixed = headers.filter { (layout, id) -> header(layout, id).layoutParams.height != ViewGroup.LayoutParams.WRAP_CONTENT }
            .keys.map(::name)

        assertEquals(emptyList<String>(), fixed)
    }

    @Test
    fun theirActionsSayWhatTheyDo() {
        val bare = headers.flatMap { (layout, id) ->
            header(layout, id).buttons().filter { it.text.isNullOrBlank() }
                .map { "${name(layout)}: ${screens.context.resources.getResourceEntryName(it.id)}" }
        }

        assertEquals(emptyList<String>(), bare)
    }
}
