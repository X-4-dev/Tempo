package com.cappielloantonio.tempo.ui.adapter

import android.os.Bundle
import android.os.Looper
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.interfaces.ClickCallback
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.util.Date

/**
 * Library's "See all" catalogues of albums, artists and genres (Robolectric): the search filter,
 * the sort menu, and that a sort holds through searching.
 */
@RunWith(AndroidJUnit4::class)
class CatalogueAdaptersTest {
    private lateinit var screens: Screens
    private val opened = mutableListOf<Pair<String, Bundle>>()
    private val click = object : ClickCallback {
        override fun onAlbumClick(bundle: Bundle) { opened += "album" to bundle }
        override fun onAlbumLongClick(bundle: Bundle) { opened += "album menu" to bundle }
        override fun onArtistClick(bundle: Bundle) { opened += "artist" to bundle }
        override fun onGenreClick(bundle: Bundle) { opened += "genre" to bundle }
    }

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    /** The filters answer through the main thread. */
    private fun settle() {
        repeat(50) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    // ---- Albums --------------------------------------------------------------------------------

    private fun album(name: String, artist: String = "Someone", year: Int = 0, added: Long? = null, played: Long? = null, plays: Long? = null) =
        AlbumID3().apply {
            id = "al-$name"
            this.name = name
            this.artist = artist
            this.year = year
            created = added?.let(::Date)
            this.played = played?.let(::Date)
            playCount = plays
        }

    private fun AlbumCatalogueAdapter.names() = (0 until itemCount).map { getItem(it).name }

    private fun albums(vararg list: AlbumID3) = AlbumCatalogueAdapter(click, true).apply { setItems(list.toList()); settle() }

    @Test
    fun anAlbumRowOpensTheAlbumAndALongPressItsMenu() {
        val adapter = albums(album("Kind of Blue", artist = "Miles Davis"))
        val rows = with(screens) { list(adapter) }
        val row = with(screens) { rows.row<AlbumCatalogueAdapter.ViewHolder>(0) }

        assertEquals("Miles Davis", row.item.artistNameLabel.text.toString())
        row.itemView.performClick()
        row.itemView.performLongClick()

        assertEquals(listOf("album", "album menu"), opened.map { it.first })
        assertEquals("al-Kind of Blue", opened[0].second.getParcelable<AlbumID3>(Constants.ALBUM_OBJECT)!!.id)
    }

    @Test
    fun withoutArtistsTheArtistLineIsHidden() {
        val adapter = AlbumCatalogueAdapter(click, false).apply { setItems(listOf(album("Kind of Blue"))); settle() }

        val row = with(screens) { list(adapter).row<AlbumCatalogueAdapter.ViewHolder>(0) }
        assertEquals(View.GONE, row.item.artistNameLabel.visibility)
    }

    @Test
    fun noAlbumsIsAnEmptyCatalogue() {
        assertEquals(0, AlbumCatalogueAdapter(click, true).apply { setItems(null); settle() }.itemCount)
    }

    // ---- Artists -------------------------------------------------------------------------------

    private fun artist(name: String?) = ArtistID3().apply { id = "ar-$name"; this.name = name }

    private fun ArtistCatalogueAdapter.names() = (0 until itemCount).map { getItem(it).name }

    @Test
    fun artistsSortByNameInAnyCaseWithNamelessLast() {
        val adapter = ArtistCatalogueAdapter(click).apply { setItems(listOf(artist("nina"), artist(null), artist("Bach"))) }

        adapter.sort(Constants.ARTIST_ORDER_BY_NAME)

        assertEquals(listOf("Bach", "nina", null), adapter.names())
    }

    @Test
    fun anArtistSortHoldsWhileSearching() {
        val adapter = ArtistCatalogueAdapter(click).apply { setItems(listOf(artist("Nina Simone"), artist("Bach"), artist("Nina Hagen"))) }
        adapter.sort(Constants.ARTIST_ORDER_BY_NAME)

        adapter.filter.filter("nina")
        settle()
        assertEquals(listOf("Nina Hagen", "Nina Simone"), adapter.names())

        adapter.filter.filter("")
        settle()
        assertEquals(listOf("Bach", "Nina Hagen", "Nina Simone"), adapter.names())
    }

    @Test
    fun theArtistListIsACopy() {
        // Sorting must not reorder the view model's own list
        val theirs = mutableListOf(artist("b"), artist("a"))
        val adapter = ArtistCatalogueAdapter(click).apply { setItems(theirs) }

        adapter.sort(Constants.ARTIST_ORDER_BY_NAME)

        assertEquals(listOf("b", "a"), theirs.map { it.name })
    }

    // ---- Genres --------------------------------------------------------------------------------

    private fun genre(name: String) = Genre().apply { genre = name }

    private fun GenreCatalogueAdapter.names() = (0 until itemCount).map { getItem(it).genre }

    @Test
    fun genresAreSearchedAndSortedByName() {
        val adapter = GenreCatalogueAdapter(click).apply { setItems(listOf(genre("Soul"), genre("Acid Jazz"), genre("Jazz"))) }

        adapter.sort(Constants.GENRE_ORDER_BY_NAME)
        assertEquals(listOf("Acid Jazz", "Jazz", "Soul"), adapter.names())

        adapter.filter.filter("JAZZ")
        settle()
        assertEquals(listOf("Acid Jazz", "Jazz"), adapter.names())
    }

    @Test
    fun aGenreSortHoldsWhenTheSearchIsCleared() {
        val adapter = GenreCatalogueAdapter(click).apply { setItems(listOf(genre("Soul"), genre("Jazz"), genre("Funk"))) }
        adapter.sort(Constants.GENRE_ORDER_BY_NAME)
        adapter.filter.filter("u")
        settle()

        adapter.filter.filter("")
        settle()

        assertEquals(listOf("Funk", "Jazz", "Soul"), adapter.names())
    }

    @Test
    fun theGenreListIsACopy() {
        // Sorting must not reorder the view model's own list
        val theirs = mutableListOf(genre("Soul"), genre("Jazz"))
        val adapter = GenreCatalogueAdapter(click).apply { setItems(theirs) }

        adapter.sort(Constants.GENRE_ORDER_BY_NAME)

        assertEquals(listOf("Soul", "Jazz"), theirs.map { it.genre })
    }

    @Test
    fun aGenreRowOpensItsSongs() {
        val adapter = GenreCatalogueAdapter(click).apply { setItems(listOf(genre("Jazz"))) }

        with(screens) { list(adapter).row<GenreCatalogueAdapter.ViewHolder>(0) }.itemView.performClick()

        val (kind, bundle) = opened.single()
        assertEquals("genre", kind)
        assertEquals(Constants.MEDIA_BY_GENRE, bundle.getString(Constants.MEDIA_BY_GENRE))
        assertEquals("Jazz", bundle.getParcelable<Genre>(Constants.GENRE_OBJECT)!!.genre)
    }
}
