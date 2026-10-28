package com.cappielloantonio.tempo.ui.adapter

import android.os.Bundle
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.interfaces.ClickCallback
import com.cappielloantonio.tempo.interfaces.MediaIndexCallback
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mockStatic

/**
 * The player's queue and the Downloads tab (Robolectric): which songs show as already played,
 * how downloads group by track, album, artist, genre and year, and what each row opens or plays.
 */
@RunWith(AndroidJUnit4::class)
class QueueAndDownloadAdaptersTest {
    private lateinit var screens: Screens
    private val events = mutableListOf<Pair<String, Bundle>>()
    private val click = object : ClickCallback {
        override fun onMediaClick(bundle: Bundle) { events += "play" to bundle }
        override fun onAlbumClick(bundle: Bundle) { events += "album" to bundle }
        override fun onArtistClick(bundle: Bundle) { events += "artist" to bundle }
        override fun onGenreClick(bundle: Bundle) { events += "genre" to bundle }
        override fun onYearClick(bundle: Bundle) { events += "year" to bundle }
        override fun onDownloadGroupLongClick(bundle: Bundle) { events += "group menu" to bundle }
    }

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private fun song(id: String, album: String = "Kind of Blue", artist: String = "Miles Davis", genre: String? = "Jazz", year: Int? = 1959) =
        Child(id).apply {
            title = "Song $id"
            this.album = album
            albumId = "al-$album"
            this.artist = artist
            artistId = "ar-$artist"
            this.genre = genre
            this.year = year
            duration = 90
        }

    // ---- Player queue --------------------------------------------------------------------------

    @Test
    fun theSongsBeforeThePlayingOneAreDimmed() {
        mockStatic(MediaManager::class.java).use { media ->
            media.`when`<Unit> { MediaManager.getCurrentIndex(any(), any()) }
                .thenAnswer { it.getArgument<MediaIndexCallback>(1).onRecovery(2); null }
            val adapter = PlayerSongQueueAdapter(click).apply { setItems((0 until 4).map { song("s$it") }) }

            val rows = with(screens) { list(adapter) }
            val alphas = (0 until 4).map { with(screens) { rows.row<PlayerSongQueueAdapter.ViewHolder>(it) }.item.queueSongTitleTextView.alpha }

            assertEquals(listOf(0.2f, 0.2f, 1.0f, 1.0f), alphas)
        }
    }

    @Test
    fun tappingAQueuedSongPlaysTheQueueFromIt() {
        mockStatic(MediaManager::class.java).use {
            val adapter = PlayerSongQueueAdapter(click).apply { setItems((0 until 4).map { song("s$it") }) }

            with(screens) { list(adapter).row<PlayerSongQueueAdapter.ViewHolder>(3) }.itemView.performClick()

            val (kind, bundle) = events.single()
            assertEquals("play", kind)
            assertEquals(4, bundle.getParcelableArrayList<Child>(Constants.TRACKS_OBJECT)!!.size)
            assertEquals(3, bundle.getInt(Constants.ITEM_POSITION))
        }
    }

    @Test
    fun aQueueThatNeverLoadedIsEmpty() {
        assertEquals(0, PlayerSongQueueAdapter(click).apply { setItems(null) }.itemCount)
    }

    // ---- Downloads: the top level of each view -------------------------------------------------

    private val library = listOf(
        song("a1", album = "Kind of Blue"), song("a2", album = "Kind of Blue"),
        song("b1", album = "Blue Train", artist = "John Coltrane", year = 1957),
        song("c1", album = "Head Hunters", artist = "Herbie Hancock", genre = "Funk", year = 1973),
    )

    private fun downloads(view: String, filterKey: String, filterValue: String?) =
        DownloadHorizontalAdapter(click).apply { setItems(view, filterKey, filterValue, library) }

    private fun DownloadHorizontalAdapter.titles(): List<String> {
        val rows = with(screens) { list(this@titles) }
        return (0 until itemCount).map { with(screens) { rows.row<DownloadHorizontalAdapter.ViewHolder>(it) }.item.downloadedItemTitleTextView.text.toString() }
    }

    private fun DownloadHorizontalAdapter.subtitle(position: Int): String =
        with(screens) { list(this@subtitle).row<DownloadHorizontalAdapter.ViewHolder>(position) }.item.downloadedItemSubtitleTextView.text.toString()

    @Test
    fun theTracksViewListsEveryDownload() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null)

        assertEquals(listOf("Song a1", "Song a2", "Song b1", "Song c1"), adapter.titles())
    }

    @Test
    fun songsGroupByAlbumEachGroupOnItsPanelUnderItsLabel() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null)
        val rows = with(screens) { list(adapter) }

        assertEquals(listOf(true, false, true, true), (0 until adapter.itemCount).map { adapter.startsGroup(it) })
        assertEquals(listOf(true, false, true, true), (0 until adapter.itemCount).map {
            with(screens) { rows.row<DownloadHorizontalAdapter.ViewHolder>(it) }.item.divider.visibility == android.view.View.VISIBLE
        })
    }

    @Test
    fun theArtistsViewIsOneGroup() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ARTIST, null)

        assertEquals(listOf(true, false, false), (0 until adapter.itemCount).map { adapter.startsGroup(it) })
    }

    @Test
    fun theAlbumsViewHasARowPerAlbumWithItsSongCount() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null)

        assertEquals(listOf("Kind of Blue", "Blue Train", "Head Hunters"), adapter.titles())
        assertEquals("2 items", adapter.subtitle(0))
        assertEquals("1 items", adapter.subtitle(1))
    }

    @Test
    fun theArtistGenreAndYearViewsGroupTheirWay() {
        assertEquals(listOf("Miles Davis", "John Coltrane", "Herbie Hancock"),
            downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ARTIST, null).titles())
        assertEquals(listOf("Jazz", "Funk"), downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, null).titles())
        assertEquals(listOf("1959", "1957", "1973"), downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_YEAR, null).titles())
    }

    @Test
    fun songsWithoutAGenreOrYearArentGrouped() {
        val adapter = DownloadHorizontalAdapter(click).apply {
            setItems(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, null, listOf(song("x", genre = null), song("y")))
        }

        assertEquals(listOf("Jazz"), adapter.titles())
    }

    @Test
    fun genreAndYearRowsHaveNoCover() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, null)

        val row = with(screens) { list(adapter).row<DownloadHorizontalAdapter.ViewHolder>(0) }
        assertEquals(View.GONE, row.item.itemCoverImageView.visibility)
    }

    // ---- Downloads: opening a group ------------------------------------------------------------

    @Test
    fun tappingAGroupOpensIt() {
        with(screens) { list(downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null)).row<DownloadHorizontalAdapter.ViewHolder>(1) }.itemView.performClick()
        with(screens) { list(downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ARTIST, null)).row<DownloadHorizontalAdapter.ViewHolder>(2) }.itemView.performClick()
        with(screens) { list(downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, null)).row<DownloadHorizontalAdapter.ViewHolder>(1) }.itemView.performClick()
        with(screens) { list(downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_YEAR, null)).row<DownloadHorizontalAdapter.ViewHolder>(0) }.itemView.performClick()

        assertEquals(listOf("album", "artist", "genre", "year"), events.map { it.first })
        assertEquals("al-Blue Train", events[0].second.getString(Constants.DOWNLOAD_TYPE_ALBUM))
        assertEquals("ar-Herbie Hancock", events[1].second.getString(Constants.DOWNLOAD_TYPE_ARTIST))
        assertEquals("Funk", events[2].second.getString(Constants.DOWNLOAD_TYPE_GENRE))
        assertEquals("1959", events[3].second.getString(Constants.DOWNLOAD_TYPE_YEAR))
    }

    @Test
    fun insideAnAlbumOnlyItsSongsShowAndATapPlaysThem() {
        // DownloadFragment: an album's level shows its tracks
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, "al-Kind of Blue")
        assertEquals(listOf("Song a1", "Song a2"), adapter.titles())

        with(screens) { list(adapter).row<DownloadHorizontalAdapter.ViewHolder>(1) }.itemView.performClick()

        val (kind, bundle) = events.single()
        assertEquals("play", kind)
        assertEquals(listOf("a1", "a2"), bundle.getParcelableArrayList<Child>(Constants.TRACKS_OBJECT)!!.map { it.id })
        assertEquals(1, bundle.getInt(Constants.ITEM_POSITION))
    }

    @Test
    fun insideAnArtistTheirAlbumsShow() {
        val more = library + song("a9", album = "Sketches of Spain")
        val adapter = DownloadHorizontalAdapter(click).apply {
            setItems(Constants.DOWNLOAD_TYPE_ALBUM, Constants.DOWNLOAD_TYPE_ARTIST, "ar-Miles Davis", more)
        }

        assertEquals(listOf("Kind of Blue", "Sketches of Spain"), adapter.titles())
    }

    @Test
    fun insideAYearOnlyThatYearsSongsShow() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_YEAR, "1957")

        assertEquals(listOf("Song b1"), adapter.titles())
    }

    @Test
    fun shuffleTakesTheGroupShownOrEverything() {
        assertEquals(4, downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null).shuffling.size)
        assertEquals(listOf("c1"), downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, "Funk").shuffling.map { it.id })
    }

    @Test
    fun aLongPressOnAGroupOffersItsSongs() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null)

        with(screens) { list(adapter).row<DownloadHorizontalAdapter.ViewHolder>(0) }.itemView.performLongClick()

        val (kind, bundle) = events.single()
        assertEquals("group menu", kind)
        assertEquals(listOf("a1", "a2"), bundle.getParcelableArrayList<Child>(Constants.DOWNLOAD_GROUP)!!.map { it.id })
        assertEquals("Kind of Blue", bundle.getString(Constants.DOWNLOAD_GROUP_TITLE))
    }

    @Test
    fun downloadsThatNeverLoadedAreEmpty() {
        val adapter = DownloadHorizontalAdapter(click).apply { setItems(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null, null) }

        assertEquals(0, adapter.itemCount)
        assertTrue(adapter.shuffling.isEmpty())
    }
}
