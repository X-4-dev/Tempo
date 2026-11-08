package com.cappielloantonio.tempo.ui.adapter

import android.view.LayoutInflater
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * v1 review COMP-7: the ⋮ on song, album, artist, playlist, share and download rows had no label
 * (TalkBack read "button") and a 42 dp target (30 dp wide on Downloads). The queue and smart
 * playlist rows already did it right.
 */
@RunWith(AndroidJUnit4::class)
class RowMoreButtonsTest {
    private lateinit var screens: Screens

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    @Test
    fun everyRowsMoreButtonIsLabelledAndAtLeast48dp() {
        val rows = mapOf(
            "song" to (R.layout.item_horizontal_track to R.id.search_result_song_more_button),
            "album" to (R.layout.item_horizontal_album to R.id.album_more_button),
            "artist" to (R.layout.item_horizontal_artist to R.id.artist_more_button),
            "playlist" to (R.layout.item_horizontal_playlist to R.id.playlist_more_button),
            "share" to (R.layout.item_horizontal_share to R.id.share_button),
            "download" to (R.layout.item_horizontal_download to R.id.downloaded_item_more_button),
        )
        val density = screens.context.resources.displayMetrics.density
        val width = (411 * density).toInt()
        val min = 48 * density
        val wrong = rows.mapNotNull { (name, row) ->
            val view = LayoutInflater.from(screens.activity().get()).inflate(row.first, null)
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            view.layout(0, 0, width, view.measuredHeight)
            val more = view.findViewById<View>(row.second)
            val label = more.contentDescription?.toString()
            when {
                label != "More options" -> "$name: label $label"
                more.width < min || more.height < min -> "$name: ${more.width}x${more.height}px"
                else -> null
            }
        }

        assertTrue(wrong.toString(), wrong.isEmpty())
    }
}
