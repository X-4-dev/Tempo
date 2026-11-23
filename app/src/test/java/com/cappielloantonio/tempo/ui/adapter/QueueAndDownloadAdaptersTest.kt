package com.cappielloantonio.tempo.ui.adapter

import android.os.Bundle
import java.util.function.IntConsumer
import android.os.Looper
import android.view.View
import androidx.media3.common.Player
import androidx.media3.session.MediaBrowser
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.util.concurrent.Futures
import com.cappielloantonio.tempo.interfaces.ClickCallback
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.viewmodel.DownloadRows
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Shadows.shadowOf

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

    // A star set elsewhere isn't in the song, so the diff sees no change: the next list must still show it
    @Test
    fun aStarSetElsewhereReachesAQueueRowWithTheNextList() {
        screens.store.edit().putBoolean("rating_per_item", true).apply()
        mockStatic(MediaManager::class.java).use {
            val adapter = PlayerSongQueueAdapter(click).apply { setItems(listOf(song("s1"))) }
            val rows = with(screens) { list(adapter) }
            assertEquals(android.view.View.GONE, with(screens) { rows.row<PlayerSongQueueAdapter.ViewHolder>(0) }.item.preferredIcon.visibility)

            try {
                com.cappielloantonio.tempo.util.FavoriteRegistry.set(com.cappielloantonio.tempo.util.FavoriteRegistry.Kind.SONG, "s1", true)
                adapter.setItems(listOf(song("s1")))
                with(screens) { rows.layOut() }

                assertEquals(android.view.View.VISIBLE, with(screens) { rows.row<PlayerSongQueueAdapter.ViewHolder>(0) }.item.preferredIcon.visibility)
            } finally {
                com.cappielloantonio.tempo.util.FavoriteRegistry.clear()
            }
        }
    }

    // COMP-10: the queue read the rating from the stored row, so one set from the song's sheet
    // didn't show (the song lists resolve it through RatingRegistry)
    @Test
    fun aRatingSetElsewhereShowsOnTheQueueRow() {
        screens.store.edit().putBoolean("rating_per_item", true).apply()
        mockStatic(MediaManager::class.java).use {
            val adapter = PlayerSongQueueAdapter(click).apply { setItems(listOf(song("s1").apply { userRating = 1 })) }
            val row = with(screens) { list(adapter).row<PlayerSongQueueAdapter.ViewHolder>(0) }
            fun filled() = with(row.item) {
                listOf(oneStarIcon, twoStarIcon, threeStarIcon, fourStarIcon, fiveStarIcon).count { it.drawable.level == 1 }
            }

            try {
                com.cappielloantonio.tempo.util.RatingRegistry.set("s1", 4)
                adapter.onBindViewHolder(row, 0)
                assertEquals(4, filled())

                com.cappielloantonio.tempo.util.RatingRegistry.set("s1", 0)
                adapter.onBindViewHolder(row, 0)
                assertEquals(android.view.View.GONE, row.item.ratingBarLayout.visibility)
            } finally {
                com.cappielloantonio.tempo.util.RatingRegistry.clear()
            }
        }
    }

    // K14: rows are reused, and a reused row must show its new song's rating, not the last one's
    @Test
    fun aReusedQueueRowShowsItsOwnSongsRating() {
        screens.store.edit().putBoolean("rating_per_item", true).apply()
        mockStatic(MediaManager::class.java).use {
            val adapter = PlayerSongQueueAdapter(click).apply {
                setItems(listOf(song("five").apply { userRating = 5 }, song("one").apply { userRating = 1 }, song("none")))
            }
            val row = with(screens) { list(adapter).row<PlayerSongQueueAdapter.ViewHolder>(0) }
            fun filled() = with(row.item) {
                listOf(oneStarIcon, twoStarIcon, threeStarIcon, fourStarIcon, fiveStarIcon).count { it.drawable.level == 1 }
            }
            assertEquals(5, filled())

            adapter.onBindViewHolder(row, 1)
            assertEquals(1, filled())

            adapter.onBindViewHolder(row, 2)
            assertEquals(android.view.View.GONE, row.item.ratingBarLayout.visibility)
        }
    }

    @Test
    fun theSongsBeforeThePlayingOneAreDimmed() {
        mockStatic(MediaManager::class.java).use { media ->
            media.`when`<Unit> { MediaManager.getPlayingRow(any(), any(), any()) }
                .thenAnswer { it.getArgument<IntConsumer>(2).accept(2); null }
            val adapter = PlayerSongQueueAdapter(click).apply { setItems((0 until 4).map { song("s$it") }) }

            val rows = with(screens) { list(adapter) }
            val alphas = (0 until 4).map { with(screens) { rows.row<PlayerSongQueueAdapter.ViewHolder>(it) }.item.queueSongTitleTextView.alpha }

            assertEquals(listOf(0.2f, 0.2f, 1.0f, 1.0f), alphas)
        }
    }

    // Code health DB-1 stopped a track change from re-reading the queue, which was what re-drew
    // the rows: the page then kept the old song bright (emulator check H4, 2026-11-02). The rows
    // follow the player's own track changes now.
    @Test
    fun aTrackChangeWithThePageOpenDimsTheSongJustPlayed() {
        var playing = 1
        mockStatic(MediaManager::class.java).use { media ->
            media.`when`<Unit> { MediaManager.getPlayingRow(any(), any(), any()) }
                .thenAnswer { it.getArgument<IntConsumer>(2).accept(playing); null }
            media.`when`<Int> { MediaManager.playingRow(any(), any()) }
                .thenAnswer { it.getArgument<Player>(0).currentMediaItemIndex }
            val browser = mock(MediaBrowser::class.java)
            val adapter = PlayerSongQueueAdapter(click).apply {
                setItems((0 until 4).map { song("s$it") })
                setMediaBrowserListenableFuture(Futures.immediateFuture(browser))
            }
            // The page adds it to the shared browser while started (PlayerConnection.listen)
            val listener = adapter.playingListener()

            val rows = with(screens) { list(adapter) }
            fun alphas() = (0 until 4).map { with(screens) { rows.row<PlayerSongQueueAdapter.ViewHolder>(it) }.item.queueSongTitleTextView.alpha }
            assertEquals(listOf(0.2f, 1.0f, 1.0f, 1.0f), alphas())

            playing = 2
            listener.onEvents(playerAt(playing), Player.Events(androidx.media3.common.FlagSet.Builder().add(Player.EVENT_MEDIA_ITEM_TRANSITION).build()))
            rows.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(100_000, View.MeasureSpec.EXACTLY))
            rows.layout(0, 0, 1080, 100_000)

            assertEquals(listOf(0.2f, 0.2f, 1.0f, 1.0f), alphas())
        }
    }

    /** A player at [index] holding the songs s0, s1, … (ten of them, as the pages' queues here). */
    private fun playerAt(index: Int): Player = mock(Player::class.java).also {
        `when`(it.currentMediaItemIndex).thenReturn(index)
        `when`(it.mediaItemCount).thenReturn(10)
        `when`(it.getMediaItemAt(org.mockito.ArgumentMatchers.anyInt())).thenAnswer { call ->
            androidx.media3.common.MediaItem.Builder().setMediaId("s" + call.getArgument<Int>(0)).build()
        }
    }

    private fun transitionTo(listener: Player.Listener, index: Int) =
        listener.onEvents(playerAt(index), Player.Events(androidx.media3.common.FlagSet.Builder().add(Player.EVENT_MEDIA_ITEM_TRANSITION).build()))

    // UI-A5: a track change redrew every row of the queue
    @Test
    fun aTrackChangeRedrawsOnlyTheRowsBetweenTheTwoSongs() {
        val adapter = PlayerSongQueueAdapter(click).apply { setItems((0 until 10).map { song("s$it") }) }
        val changed = mutableListOf<Pair<Int, Int>>()
        adapter.registerAdapterDataObserver(object : androidx.recyclerview.widget.RecyclerView.AdapterDataObserver() {
            override fun onItemRangeChanged(start: Int, count: Int, payload: Any?) { changed += start to count }
        })
        val listener = adapter.playingListener()

        transitionTo(listener, 3)
        transitionTo(listener, 4)
        transitionTo(listener, 1)

        assertEquals("the first change, from no known song, redraws all; then only between", listOf(0 to 10, 3 to 2, 1 to 4), changed)
    }

    @Test
    fun aTrackChangeOfflineRedrawsTheRowsOfTheTwoSongs() {
        // v1 review PB-2: offline the player holds only some rows; its index isn't the row
        val adapter = PlayerSongQueueAdapter(click).apply { setItems((0 until 10).map { song("s$it") }) }
        val changed = mutableListOf<Pair<Int, Int>>()
        adapter.registerAdapterDataObserver(object : androidx.recyclerview.widget.RecyclerView.AdapterDataObserver() {
            override fun onItemRangeChanged(start: Int, count: Int, payload: Any?) { changed += start to count }
        })
        val listener = adapter.playingListener()
        val downloaded = listOf("s2", "s5", "s8")
        fun offlineAt(index: Int): Player = mock(Player::class.java).also {
            `when`(it.currentMediaItemIndex).thenReturn(index)
            `when`(it.mediaItemCount).thenReturn(downloaded.size)
            `when`(it.getMediaItemAt(org.mockito.ArgumentMatchers.anyInt())).thenAnswer { call ->
                androidx.media3.common.MediaItem.Builder().setMediaId(downloaded[call.getArgument<Int>(0)]).build()
            }
        }
        val transition = Player.Events(androidx.media3.common.FlagSet.Builder().add(Player.EVENT_MEDIA_ITEM_TRANSITION).build())

        listener.onEvents(offlineAt(0), transition)
        listener.onEvents(offlineAt(1), transition)

        assertEquals(listOf(0 to 10, 2 to 4), changed)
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
        DownloadHorizontalAdapter(click).apply { setRows(DownloadRows.of(view, filterKey, filterValue, library)) }

    private fun DownloadHorizontalAdapter.titles(): List<String> {
        val rows = with(screens) { list(this@titles) }
        return (0 until itemCount).map { with(screens) { rows.row<DownloadHorizontalAdapter.ViewHolder>(it) }.item.downloadedItemTitleTextView.text.toString() }
    }

    private fun DownloadHorizontalAdapter.subtitle(position: Int): String =
        with(screens) { list(this@subtitle).row<DownloadHorizontalAdapter.ViewHolder>(position) }.item.downloadedItemSubtitleTextView.text.toString()

    // Code health UI-1: each row had a view type of its own (its position), so nothing was ever
    // reused and a long Downloads list inflated a row per download, as SongHorizontalAdapter once did
    @Test
    fun everyRowSharesOneViewTypeSoRowsAreReused() {
        val many = (1..200).map { song("s$it", album = "Album ${it / 10}") }
        for (view in listOf(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, Constants.DOWNLOAD_TYPE_ARTIST)) {
            val adapter = DownloadHorizontalAdapter(click).apply { setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, view, null, many)) }
            assertEquals(view, 1, (0 until adapter.itemCount).map { adapter.getItemViewType(it) }.toSet().size)
        }
    }

    @Test
    fun aRowReusedByAnotherViewKeepsNothingOfTheOldOne() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null)
        val rows = with(screens) { list(adapter) }
        val first = { with(screens) { rows.row<DownloadHorizontalAdapter.ViewHolder>(0) }.item }
        assertEquals("Miles Davis", first().downloadedItemPreTextView.text.toString())

        // The same rows, now grouped by genre: the album row's artist line must not stay behind
        adapter.setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, null, library))
        with(screens) { rows.layOut() }

        assertEquals("Jazz", first().downloadedItemTitleTextView.text.toString())
        assertEquals("", first().downloadedItemPreTextView.text.toString())
    }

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
    fun twoAlbumsOfOneNameSideBySideAreTwoGroups() {
        val hits = listOf(
            song("h1", album = "Greatest Hits", artist = "Queen").apply { albumId = "al-queen" },
            song("h2", album = "Greatest Hits", artist = "ABBA").apply { albumId = "al-abba" },
        )
        val adapter = DownloadHorizontalAdapter(click).apply { setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null, hits)) }

        assertEquals(listOf(true, true), (0 until adapter.itemCount).map { adapter.startsGroup(it) })
    }

    @Test
    fun anAlbumGroupShowsItsCoverOnceAndTrackNumbersInTheRows() {
        val songs = listOf(song("a1").apply { track = 1 }, song("a2").apply { track = 2 })
        val adapter = DownloadHorizontalAdapter(click).apply { setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null, songs)) }
        val rows = with(screens) { list(adapter) }
        val row = { i: Int -> with(screens) { rows.row<DownloadHorizontalAdapter.ViewHolder>(i) }.item }

        assertEquals(listOf("1", "2"), (0..1).map { row(it).trackNumberTextView.text.toString() })
        assertEquals(listOf(View.VISIBLE, View.GONE), (0..1).map { row(it).groupCoverImageView.visibility })
        assertEquals(listOf(View.INVISIBLE, View.INVISIBLE), (0..1).map { row(it).itemCoverImageView.visibility })
    }

    @Test
    fun anAlbumOfSeveralDiscsNumbersItsSongsByDiscAndTrack() {
        val songs = listOf(
            song("d1").apply { discNumber = 1; track = 1 }, song("d2").apply { discNumber = 2; track = 1 },
            song("o1", album = "Blue Train").apply { discNumber = 1; track = 1 },
        )
        val adapter = DownloadHorizontalAdapter(click).apply { setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null, songs)) }
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()

        assertEquals(listOf("1-1", "2-1", "1"), (0..2).map { adapter.trackLabel(context, it) })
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
        assertEquals("1 item", adapter.subtitle(1))
    }

    @Test
    fun theArtistGenreAndYearViewsGroupTheirWay() {
        assertEquals(listOf("Miles Davis", "John Coltrane", "Herbie Hancock"),
            downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ARTIST, null).titles())
        assertEquals(listOf("Jazz", "Funk"), downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, null).titles())
        assertEquals(listOf("1959", "1957", "1973"), downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_YEAR, null).titles())
    }

    @Test
    fun aGenreRowIsTitledAndOpensByItsSoundGenre() {
        // Spec 2026-11-22 §5.4: grouped by each song's main sound genre, not the file's Jazz
        val adapter = DownloadHorizontalAdapter(click).apply {
            setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, null, library, mapOf("a1" to "Modal Jazz", "a2" to "Modal Jazz", "b1" to "Hard Bop")))
        }

        assertEquals(listOf("Modal Jazz", "Hard Bop", "Funk"), adapter.titles())
        with(screens) { list(adapter).row<DownloadHorizontalAdapter.ViewHolder>(1) }.itemView.performClick()
        val (kind, bundle) = events.single()
        assertEquals("genre", kind)
        assertEquals("Hard Bop", bundle.getString(Constants.DOWNLOAD_TYPE_GENRE))
    }

    @Test
    fun songsWithoutAGenreOrYearArentGrouped() {
        val adapter = DownloadHorizontalAdapter(click).apply {
            setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, null, listOf(song("x", genre = null), song("y"))))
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
            setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_ALBUM, Constants.DOWNLOAD_TYPE_ARTIST, "ar-Miles Davis", more))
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
    fun theMoreButtonOnAGroupOffersItsSongs() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null)

        with(screens) { list(adapter).row<DownloadHorizontalAdapter.ViewHolder>(0) }.item.downloadedItemMoreButton.performClick()

        val (kind, bundle) = events.single()
        assertEquals("group menu", kind)
        assertEquals(listOf("a1", "a2"), bundle.getStringArrayList(Constants.DOWNLOAD_GROUP_IDS))
        assertEquals("Kind of Blue", bundle.getString(Constants.DOWNLOAD_GROUP_TITLE))
    }

    // The sheet's arguments are kept in the saved state: a big group (a genre, a year) handed over
    // as whole songs passed the binder's limit, and leaving the app with the sheet open crashed
    @Test
    fun aBigGroupsMenuFitsInTheSavedState() {
        val many = (1..1_500).map { n ->
            song("0123456789abcdef012345$n", album = "An album of some length $n", artist = "An artist's name").apply {
                path = "An artist's name/An album of some length $n/01 - A song's title.mp3"
                coverArtId = "mf-0123456789abcdef012345_$n"
                suffix = "mp3"
                contentType = "audio/mpeg"
            }
        }
        val adapter = DownloadHorizontalAdapter(click).apply { setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, null, many)) }

        with(screens) { list(adapter).row<DownloadHorizontalAdapter.ViewHolder>(0) }.item.downloadedItemMoreButton.performClick()

        val bundle = events.single().second
        val parcel = android.os.Parcel.obtain()
        try {
            parcel.writeBundle(bundle)
            assertTrue("${parcel.dataSize()} bytes", parcel.dataSize() < 512 * 1024)
        } finally {
            parcel.recycle()
        }
    }

    // ---- Downloads: selecting several rows -----------------------------------------------------

    private fun DownloadHorizontalAdapter.badges(): List<String?> {
        val rows = with(screens) { list(this@badges) }
        return (0 until itemCount).map {
            val badge = with(screens) { rows.row<DownloadHorizontalAdapter.ViewHolder>(it) }.item.downloadedItemSelectionBadge
            if (badge.visibility == View.VISIBLE) badge.text.toString() else null
        }
    }

    private fun DownloadHorizontalAdapter.press(position: Int, long: Boolean = false) {
        val row = with(screens) { list(this@press).row<DownloadHorizontalAdapter.ViewHolder>(position) }
        if (long) row.itemView.performLongClick() else row.itemView.performClick()
    }

    @Test
    fun aLongPressStartsSelectingAndTheSongsComeInTheOrderPicked() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null)

        adapter.press(3, long = true)
        adapter.press(0)
        adapter.press(2)

        assertTrue(adapter.isSelecting)
        assertEquals(listOf("c1", "a1", "b1"), adapter.selectedSongs.map { it.id })
        // Each row shows its place in the order; a row not picked shows an empty ring
        assertEquals(listOf("2", "", "3", "1"), adapter.badges())
        // Taps pick rows while selecting; nothing plays, and no row menu opens
        assertTrue(events.isEmpty())
    }

    @Test
    fun pickedGroupsGiveTheirSongsGroupByGroup() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null)

        adapter.press(2, long = true)  // Head Hunters
        adapter.press(0)               // Kind of Blue

        assertEquals(listOf("c1", "a1", "a2"), adapter.selectedSongs.map { it.id })
        assertEquals(2, adapter.selectedCount)
    }

    @Test
    fun unpickingARowMovesTheRowsPickedAfterItUp() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null)

        adapter.press(0, long = true)
        adapter.press(1)
        adapter.press(2)
        adapter.press(0)

        assertEquals(listOf("a2", "b1"), adapter.selectedSongs.map { it.id })
        assertEquals(listOf("", "1", "2", ""), adapter.badges())
    }

    @Test
    fun theMoreButtonPicksTheRowWhileSelecting() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null)
        adapter.press(0, long = true)

        with(screens) { list(adapter).row<DownloadHorizontalAdapter.ViewHolder>(1) }.item.downloadedItemMoreButton.performClick()

        assertEquals(listOf("a1", "a2"), adapter.selectedSongs.map { it.id })
        assertTrue(events.isEmpty())
    }

    @Test
    fun aRemovedDownloadLeavesTheSelectionButAnotherPageEndsIt() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null)
        var changes = 0
        adapter.setOnSelectionChanged { changes++ }
        adapter.press(2, long = true)
        adapter.press(0)
        adapter.press(3)
        changes = 0

        // b1 removed (from another sheet): the others stay picked, in their order
        adapter.setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null, library.filter { it.id != "b1" }))
        assertTrue(adapter.isSelecting)
        assertEquals(listOf("a1", "c1"), adapter.selectedSongs.map { it.id })
        assertEquals(1, changes)

        // The downloads changing without touching the selection says nothing
        adapter.setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null, library.filter { it.id != "b1" }))
        assertEquals(1, changes)

        adapter.setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null, library))
        assertTrue(!adapter.isSelecting)
        assertTrue(adapter.selectedSongs.isEmpty())
        assertEquals(listOf<String?>(null, null, null), adapter.badges())
        assertEquals(2, changes)
    }

    @Test
    fun aPickGoneRenumbersTheRowsLeft() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null)
        adapter.press(0, long = true)
        adapter.press(3)
        var ringsRedrawn = 0
        adapter.registerAdapterDataObserver(object : androidx.recyclerview.widget.RecyclerView.AdapterDataObserver() {
            override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) {
                if (payload != null) ringsRedrawn++
            }
        })

        // a1, the first pick, removed: c1's ring goes from 2 to 1, on a row the diff leaves alone
        adapter.setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null, library.filter { it.id != "a1" }))

        assertEquals(1, ringsRedrawn)
    }

    @Test
    fun aPickedGroupLosingASongGivesTheSongsLeft() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null)
        adapter.press(0, long = true)
        assertEquals(listOf("a1", "a2"), adapter.selectedSongs.map { it.id })

        adapter.setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null, library.filter { it.id != "a2" }))

        assertEquals(listOf("a1"), adapter.selectedSongs.map { it.id })
    }

    @Test
    fun aSelectionRestoredKeepsItsOrderAndSkipsRowsGone() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null)

        adapter.restoreSelection(listOf("c1", "gone", "a2"))

        assertTrue(adapter.isSelecting)
        assertEquals(listOf("c1", "a2"), adapter.selectedSongs.map { it.id })
        assertEquals(listOf("", "2", "", "1"), adapter.badges())
    }

    @Test
    fun stoppingSelectingBringsBackTheMoreButtons() {
        val adapter = downloads(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null)
        adapter.press(1, long = true)

        adapter.stopSelecting()

        val row = with(screens) { list(adapter).row<DownloadHorizontalAdapter.ViewHolder>(1) }
        assertEquals(View.VISIBLE, row.item.downloadedItemMoreIcon.visibility)
        assertEquals(View.GONE, row.item.downloadedItemSelectionBadge.visibility)
        adapter.press(1)
        assertEquals("play", events.single().first)
    }

    @Test
    fun downloadsThatNeverLoadedAreEmpty() {
        val adapter = DownloadHorizontalAdapter(click).apply { setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null, null)) }

        assertEquals(0, adapter.itemCount)
        assertTrue(adapter.shuffling.isEmpty())
    }
}
