package com.cappielloantonio.tempo.ui.adapter

import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.interfaces.ClickCallback
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock

/**
 * The album page's "Sounds like" footer (spec 2026-11-09 T7): one row while there are albums, none
 * otherwise, and a new list doesn't add a second row or redraw the songs above it.
 */
@RunWith(AndroidJUnit4::class)
class SoundsLikeFooterAdapterTest {
    private val adapter = SoundsLikeFooterAdapter(mock(ClickCallback::class.java))
    private val events = mutableListOf<String>()

    init {
        adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() { events += "changed" }
            override fun onItemRangeInserted(start: Int, count: Int) { events += "inserted $start+$count" }
            override fun onItemRangeRemoved(start: Int, count: Int) { events += "removed $start+$count" }
            override fun onItemRangeChanged(start: Int, count: Int) { events += "changed $start+$count" }
        })
    }

    private fun albums(vararg ids: String) = ids.map { id -> AlbumID3().apply { this.id = id; name = "Album $id" } }

    @Test
    fun noAlbumsIsNoRow() {
        adapter.setAlbums(emptyList())
        adapter.setAlbums(null)

        assertEquals(0, adapter.itemCount)
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun aListAddsOneRowAndANewListKeepsIt() {
        adapter.setAlbums(albums("z", "y"))
        adapter.setAlbums(albums("y"))

        assertEquals(1, adapter.itemCount)
        assertEquals(listOf("inserted 0+1"), events)
    }

    private val parent = android.widget.FrameLayout(
        android.view.ContextThemeWrapper(androidx.test.core.app.ApplicationProvider.getApplicationContext(), com.cappielloantonio.tempo.R.style.AppTheme)
    )

    // Code review: one row adapter is shared by every footer row the list makes; an older row (one
    // still animating out) must let go of it, or the adapter keeps that row and its views
    @Test
    fun aNewFooterRowTakesTheAlbumsFromTheOldOne() {
        val old = adapter.onCreateViewHolder(parent, 0)
        val new = adapter.onCreateViewHolder(parent, 0)

        assertEquals(null, old.row.adapter)
        assertEquals(true, new.row.adapter is AlbumAdapter)
    }

    @Test
    fun anEmptiedListTakesTheRowAway() {
        adapter.setAlbums(albums("z"))
        adapter.setAlbums(emptyList())

        assertEquals(0, adapter.itemCount)
        assertEquals(listOf("inserted 0+1", "removed 0+1"), events)
    }
}
