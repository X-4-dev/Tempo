package com.cappielloantonio.tempo.ui.fragment

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Y3: a catalogue's list has a fixed size, so it isn't measured again as its pages arrive. Sized by
 * its rows, it kept the height of a short first answer: one row under a header saying 327 artists,
 * nothing below it and no scrolling. Each one takes the page's height from the start.
 */
@RunWith(AndroidJUnit4::class)
class CatalogueListHeightTest {
    private val pageHeight = 2000

    private class OneRow : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(
            View(parent.context).apply { layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 100) }
        ) {}
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
    }

    private fun assertFillsThePage(layout: Int, list: Int) {
        val themed = ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.AppTheme)
        val root = LayoutInflater.from(themed).inflate(layout, null, false)
        val rows = root.findViewById<RecyclerView>(list).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = OneRow()
            setHasFixedSize(true)
        }

        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(pageHeight, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, 1080, pageHeight)

        assertTrue("height ${rows.height}", rows.height > pageHeight / 2)
    }

    @Test
    fun theArtists() = assertFillsThePage(R.layout.fragment_artist_catalogue, R.id.artist_catalogue_recycler_view)

    @Test
    fun theAlbums() = assertFillsThePage(R.layout.fragment_album_catalogue, R.id.album_catalogue_recycler_view)

    @Test
    fun theGenres() = assertFillsThePage(R.layout.fragment_genre_catalogue, R.id.genre_catalogue_recycler_view)

    @Test
    fun thePlaylists() = assertFillsThePage(R.layout.fragment_playlist_catalogue, R.id.playlist_catalogue_recycler_view)
}
