package com.cappielloantonio.tempo.ui.adapter

import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Looper
import android.view.View
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.databinding.ItemHomeYearBinding
import com.cappielloantonio.tempo.databinding.ItemLibraryCatalogueAlbumBinding
import com.cappielloantonio.tempo.databinding.ItemLibraryCatalogueGenreBinding
import com.cappielloantonio.tempo.databinding.ItemLibraryGenreBinding
import com.google.android.material.card.MaterialCardView
import com.cappielloantonio.tempo.interfaces.ClickCallback
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.Pastels
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.util.Date

/**
 * Library's "See all" catalogues of albums, artists and genres (Robolectric): what a row shows,
 * and the sort menu.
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
        val row = with(screens) { rows.row<BindingListAdapter.Holder<ItemLibraryCatalogueAlbumBinding>>(0) }

        assertEquals("Miles Davis", row.item.artistNameLabel.text.toString())
        row.itemView.performClick()
        row.itemView.performLongClick()

        assertEquals(listOf("album", "album menu"), opened.map { it.first })
        assertEquals("al-Kind of Blue", opened[0].second.getParcelable<AlbumID3>(Constants.ALBUM_OBJECT)!!.id)
    }

    @Test
    fun withoutArtistsTheArtistLineIsHidden() {
        val adapter = AlbumCatalogueAdapter(click, false).apply { setItems(listOf(album("Kind of Blue"))); settle() }

        val row = with(screens) { list(adapter).row<BindingListAdapter.Holder<ItemLibraryCatalogueAlbumBinding>>(0) }
        assertEquals(View.GONE, row.item.artistNameLabel.visibility)
    }

    @Test
    fun noAlbumsIsAnEmptyCatalogue() {
        assertEquals(0, AlbumCatalogueAdapter(click, true).apply { setItems(null); settle() }.itemCount)
    }

    // ---- Artists -------------------------------------------------------------------------------

    private fun artist(name: String?) = ArtistID3().apply { id = "ar-$name"; this.name = name }

    private fun ArtistCatalogueAdapter.names() = (0 until itemCount).map { getItem(it).name }

    // ---- Genres --------------------------------------------------------------------------------

    private fun genre(name: String) = Genre().apply { genre = name }

    private fun GenreCatalogueAdapter.names() = (0 until itemCount).map { getItem(it).genre }

    @Test
    fun genresAreSortedByNameWithANamelessOneLast() {
        // A genre without a name threw in the sort (UI-A7)
        val adapter = GenreCatalogueAdapter(click).apply { setItems(listOf(genre("Soul"), Genre(), genre("Acid Jazz"), genre("Jazz"))) }

        adapter.sort(Constants.GENRE_ORDER_BY_NAME)

        assertEquals(listOf("Acid Jazz", "Jazz", "Soul", null), adapter.names())
    }

    @Test
    fun theGenreListIsACopy() {
        // Sorting must not reorder the view model's own list
        val theirs = mutableListOf(genre("Soul"), genre("Jazz"))
        val adapter = GenreCatalogueAdapter(click).apply { setItems(theirs) }

        adapter.sort(Constants.GENRE_ORDER_BY_NAME)

        assertEquals(listOf("Soul", "Jazz"), theirs.map { it.genre })
    }

    private fun RecyclerView.ViewHolder.card() = itemView.findViewById<MaterialCardView>(R.id.card_view)

    private fun RecyclerView.ViewHolder.bar() = (itemView.findViewById<View>(R.id.accent_bar).background as ColorDrawable).color

    // Every tile is the theme's high container colour; only the bar on its left carries the name's colour
    private val core get() = ContextCompat.getColor(screens.context, R.color.md_theme_light_surfaceContainerHigh)

    private fun accentOf(name: String) = ContextCompat.getColor(screens.context, ACCENTS[Pastels.index(name)])

    @Test
    fun genreTilesShareOneColourAndTheirBarIsTheGenres() {
        val catalogue = GenreCatalogueAdapter(click).apply { setItems(listOf(genre("Jazz"))); settle() }
        val tiles = GenreAdapter(click).apply { setItems(listOf(genre("Jazz"))); settle() }

        val catalogueRow = with(screens) { list(catalogue).row<BindingListAdapter.Holder<ItemLibraryCatalogueGenreBinding>>(0) }
        val tileRow = with(screens) { list(tiles).row<BindingListAdapter.Holder<ItemLibraryGenreBinding>>(0) }

        assertEquals(core, catalogueRow.card().cardBackgroundColor.defaultColor)
        assertEquals(core, tileRow.card().cardBackgroundColor.defaultColor)
        assertEquals(accentOf("Jazz"), catalogueRow.bar())
        assertEquals(accentOf("Jazz"), tileRow.bar())
    }

    @Test
    fun genresOfDifferentColoursDifferOnlyInTheirBar() {
        val names = listOf("Indie Rock", "NWOBHM", "Medieval", "Noise Pop", "Electroclash", "Eurodance")
        val first = names.first()
        val second = names.first { Pastels.index(it) != Pastels.index(first) }
        val list = with(screens) { list(GenreAdapter(click).apply { setItems(listOf(genre(first), genre(second))); settle() }) }

        val one = with(screens) { list.row<BindingListAdapter.Holder<ItemLibraryGenreBinding>>(0) }
        val two = with(screens) { list.row<BindingListAdapter.Holder<ItemLibraryGenreBinding>>(1) }

        assertEquals(one.card().cardBackgroundColor.defaultColor, two.card().cardBackgroundColor.defaultColor)
        assertNotEquals(one.bar(), two.bar())
    }

    @Test
    fun aDecadeTileIsTheSharedColourWithItsBar() {
        val tiles = YearAdapter(click).apply { setItems(listOf(1960)); settle() }

        val row = with(screens) { list(tiles).row<BindingListAdapter.Holder<ItemHomeYearBinding>>(0) }

        assertEquals(core, row.card().cardBackgroundColor.defaultColor)
        assertEquals(accentOf("1960"), row.bar())
    }

    @Test
    fun aDecadeTileReadsAsTheDecade() {
        val tiles = YearAdapter(click).apply { setItems(listOf(1960)); settle() }

        val row = with(screens) { list(tiles).row<BindingListAdapter.Holder<ItemHomeYearBinding>>(0) }

        assertEquals("1960s", row.item.yearLabel.text.toString())
    }

    @Test
    fun aGenreRowOpensItsSongs() {
        val adapter = GenreCatalogueAdapter(click).apply { setItems(listOf(genre("Jazz"))) }

        with(screens) { list(adapter).row<BindingListAdapter.Holder<ItemLibraryCatalogueGenreBinding>>(0) }.itemView.performClick()

        val (kind, bundle) = opened.single()
        assertEquals("genre", kind)
        assertEquals(Constants.MEDIA_BY_GENRE, bundle.getString(Constants.MEDIA_BY_GENRE))
        assertEquals("Jazz", bundle.getParcelable<Genre>(Constants.GENRE_OBJECT)!!.genre)
    }

    private companion object {
        val ACCENTS = intArrayOf(R.color.pastel_accent_1, R.color.pastel_accent_2, R.color.pastel_accent_3,
            R.color.pastel_accent_4, R.color.pastel_accent_5, R.color.pastel_accent_6)
    }
}
