package com.cappielloantonio.tempo.ui.adapter

import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.appcompat.content.res.AppCompatResources
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.interfaces.ClickCallback
import com.cappielloantonio.tempo.service.DownloadChanges
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.util.FavoriteRegistry
import com.cappielloantonio.tempo.util.RatingRegistry
import com.cappielloantonio.tempo.subsonic.models.DiscTitle
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.testing.ThemedActivity
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.util.Date

/**
 * The song rows of album, artist, playlist, search, song list and Home pages (Robolectric): what a
 * row shows, the disc headers, ratings, sorting, how a new list is drawn, and what a tap queues.
 */
@RunWith(AndroidJUnit4::class)
class SongHorizontalAdapterTest {
    private lateinit var screens: Screens
    private val taps = mutableListOf<Bundle>()
    private val longPresses = mutableListOf<Bundle>()
    private val click = object : ClickCallback {
        override fun onMediaClick(bundle: Bundle) { taps += bundle }
        override fun onMediaLongClick(bundle: Bundle) { longPresses += bundle }
    }

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        // The change signal is static: a list left on screen would go on listening in the next test
        hosts.forEach { it.clear() }
        screens.close()
    }

    private fun song(id: String, title: String = "Song $id", disc: Int? = 1, track: Int? = null) = Child(id).apply {
        this.title = title
        artist = "Miles Davis"
        album = "Kind of Blue"
        duration = 562
        discNumber = disc
        this.track = track
    }

    /** setItems works out the diff on another thread, which answers through the main thread. */
    private fun SongHorizontalAdapter.show(songs: List<Child>?) {
        setItems(songs)
        settle()
    }

    private fun settle() {
        repeat(50) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun list(adapter: SongHorizontalAdapter): RecyclerView = with(screens) { list(adapter).also { it.layOut() } }

    private fun RecyclerView.at(position: Int): SongHorizontalAdapter.ViewHolder = with(screens) { row(position) }

    private fun SongHorizontalAdapter.ViewHolder.visible(view: View) = view.visibility == View.VISIBLE

    // ---- What a row shows ----------------------------------------------------------------------

    // Your top songs: a long-press shows the next 20, numbered on from the page before
    @Test
    fun aRankingsLaterPageGoesOnFromTheOneBefore() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply {
            setShowRanks(true)
            show(listOf(song("s1"), song("s2")))
        }
        assertEquals("1", list(adapter).at(0).item.rankTextView.text.toString())

        adapter.setFirstRank(21)
        adapter.show(listOf(song("s21"), song("s22")))
        val rows = list(adapter)

        assertEquals("21", rows.at(0).item.rankTextView.text.toString())
        assertEquals("22", rows.at(1).item.rankTextView.text.toString())
    }

    @Test
    fun aRowShowsTitleArtistAndDuration() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("s1", "So What"))) }

        val row = list(adapter).at(0)

        assertEquals("So What", row.item.searchResultSongTitleTextView.text.toString())
        assertEquals("Miles Davis · 9:22 ", row.item.searchResultSongSubtitleTextView.text.toString())
        assertEquals(View.GONE, row.item.trackDurationTextView.visibility)
    }

    @Test
    fun anArtistsSongsNameTheirAlbumInstead() {
        val adapter = SongHorizontalAdapter(click, true, true, null).apply { show(listOf(song("s1"))) }

        assertEquals("Kind of Blue · 9:22 ", list(adapter).at(0).item.searchResultSongSubtitleTextView.text.toString())
    }

    @Test
    fun withAudioQualityOnTheSubtitleEndsWithIt() {
        screens.store.edit().putBoolean("audio_quality_per_item", true).apply()
        val flac = song("s1").apply { bitrate = 1411; bitDepth = 16; samplingRate = 44_100; suffix = "flac" }
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(flac)) }

        assertEquals("Miles Davis · 9:22 · 1411kbps · 16/44 flac", list(adapter).at(0).item.searchResultSongSubtitleTextView.text.toString())
    }

    @Test
    fun onAnAlbumPageARowByTheAlbumsArtistShowsOnlyItsLengthOnTheRight() {
        val album = AlbumID3().apply { id = "al-1"; artist = "Miles Davis" }
        val adapter = SongHorizontalAdapter(click, false, false, album).apply { show(listOf(song("s1"))) }

        val row = list(adapter).at(0)

        assertEquals("9:22", row.item.trackDurationTextView.text.toString())
        assertEquals(View.VISIBLE, row.item.trackDurationTextView.visibility)
        assertEquals(View.GONE, row.item.searchResultSongSubtitleTextView.visibility)
    }

    @Test
    fun onACompilationARowByAnotherArtistStillNamesThem() {
        val album = AlbumID3().apply { id = "al-1"; artist = "Various Artists" }
        val adapter = SongHorizontalAdapter(click, false, false, album).apply { show(listOf(song("s1"))) }

        val row = list(adapter).at(0)

        assertEquals("Miles Davis · 9:22 ", row.item.searchResultSongSubtitleTextView.text.toString())
        assertEquals(View.VISIBLE, row.item.searchResultSongSubtitleTextView.visibility)
        assertEquals(View.GONE, row.item.trackDurationTextView.visibility)
    }

    @Test
    fun onAnAlbumPageTheAudioQualityTakesTheSecondLine() {
        screens.store.edit().putBoolean("audio_quality_per_item", true).apply()
        val flac = song("s1").apply { bitrate = 1411; bitDepth = 16; samplingRate = 44_100; suffix = "flac" }
        val album = AlbumID3().apply { id = "al-1"; artist = "Miles Davis" }
        val adapter = SongHorizontalAdapter(click, false, false, album).apply { show(listOf(flac)) }

        val row = list(adapter).at(0)

        assertEquals("9:22", row.item.trackDurationTextView.text.toString())
        assertEquals("1411kbps · 16/44 flac", row.item.searchResultSongSubtitleTextView.text.toString())
        assertEquals(View.VISIBLE, row.item.searchResultSongSubtitleTextView.visibility)
    }

    @Test
    fun anAlbumPageShowsTrackNumbersInPlaceOfCovers() {
        val album = AlbumID3().apply { id = "al-1" }
        val adapter = SongHorizontalAdapter(click, false, false, album).apply { show(listOf(song("s1", track = 7), song("s2", track = null))) }
        val rows = list(adapter)

        with(rows.at(0)) {
            assertEquals("7", item.trackNumberTextView.text.toString())
            assertEquals(View.VISIBLE, item.trackNumberTextView.visibility)
            assertEquals(View.INVISIBLE, item.songCoverImageView.visibility)
        }
        assertEquals(screens.context.getString(R.string.label_placeholder), rows.at(1).item.trackNumberTextView.text.toString())
    }

    @Test
    fun otherPagesShowCoversInPlaceOfTrackNumbers() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("s1", track = 7))) }

        with(list(adapter).at(0)) {
            assertEquals(View.INVISIBLE, item.trackNumberTextView.visibility)
            assertEquals(View.VISIBLE, item.songCoverImageView.visibility)
            assertEquals("no disc headers", View.GONE, item.differentDiskDividerSector.visibility)
        }
    }

    @Test
    fun aDownloadedSongShowsTheDownloadMark() {
        screens.downloaded += "s2"
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("s1"), song("s2"))) }
        val rows = list(adapter)

        assertEquals(View.GONE, rows.at(0).item.searchResultDownloadIndicatorImageView.visibility)
        assertEquals(View.VISIBLE, rows.at(1).item.searchResultDownloadIndicatorImageView.visibility)
    }

    // The first song row on Home built the tracker on the main thread, cursor read included (W5)
    @Test
    fun drawingARowLeavesTheTrackerToItsStartUpRead() {
        screens.downloaded += "s1"

        val rows = list(SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("s1"))) })

        assertEquals(View.VISIBLE, rows.at(0).item.searchResultDownloadIndicatorImageView.visibility)
        screens.downloads.verify({ com.cappielloantonio.tempo.util.DownloadUtil.getDownloadTracker(org.mockito.ArgumentMatchers.any()) }, org.mockito.Mockito.never())
    }

    private val hosts = mutableListOf<ThemedActivity>()

    private fun onScreen(rows: RecyclerView): ThemedActivity =
        screens.activity().get().also { it.setContentView(rows); hosts += it }

    private fun ThemedActivity.clear() = findViewById<ViewGroup>(android.R.id.content).removeAllViews()

    // A row read the mark only when bound: a finished download showed once the page was opened again
    @Test
    fun theDownloadMarkFollowsADownloadOnAShownRow() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("s1"))) }
        val rows = list(adapter)
        onScreen(rows)
        assertEquals(View.GONE, rows.at(0).item.searchResultDownloadIndicatorImageView.visibility)

        screens.downloaded += "s1"
        DownloadChanges.changed()
        settle()
        with(screens) { rows.layOut() }

        assertEquals(View.VISIBLE, rows.at(0).item.searchResultDownloadIndicatorImageView.visibility)
    }

    @Test
    fun aBurstOfDownloadChangesRedrawsOnce() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("s1"))) }
        onScreen(list(adapter))
        settle()
        var redraws = 0
        adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) { redraws++ }
        })

        repeat(5) { DownloadChanges.changed() }
        settle()

        assertEquals(1, redraws)
    }

    // Payloads add up between layouts: two marks are still only a mark, not a whole new row
    @Test
    fun twoDownloadChangesBeforeALayoutLeaveTheRowAlone() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("s1"))) }
        val rows = list(adapter)
        onScreen(rows)
        with(screens) { rows.layOut() }
        rows.at(0).item.searchResultSongTitleTextView.text = "not rebound"

        DownloadChanges.changed()
        settle()
        DownloadChanges.changed()
        settle()
        with(screens) { rows.layOut() }

        assertEquals("not rebound", rows.at(0).item.searchResultSongTitleTextView.text.toString())
    }

    // A diff only inserts or removes rows, and a fixed-size list isn't measured again for those
    @Test
    fun aFixedSizeListThatChangesLengthIsMeasuredAgain() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("s1"))) }
        val rows = RecyclerView(screens.context).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(context)
            setHasFixedSize(true)
            this.adapter = adapter
        }
        screens.activity().get().also {
            it.setContentView(rows, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            hosts += it
        }
        settle()
        val oneRow = rows.height
        assertTrue("a row to start with: $oneRow", oneRow > 0)

        adapter.show(listOf(song("s1"), song("s2")))
        settle()

        assertTrue("grew from $oneRow to ${rows.height}", rows.height > oneRow)
    }

    // The change signal is static: a list that went on listening kept its page's whole view tree
    @Test
    fun aListLeavingTheScreenStopsListeningForDownloads() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("s1"))) }
        val rows = list(adapter)
        val host = onScreen(rows)
        var redraws = 0
        adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) { redraws++ }
        })

        DownloadChanges.changed()
        settle()
        assertEquals("on screen, it listens", 1, redraws)

        host.clear()
        DownloadChanges.changed()
        settle()

        assertEquals("off screen, it doesn't", 1, redraws)
    }

    @Test
    fun theDownloadMarkGoesWithARemovedDownload() {
        screens.downloaded += "s1"
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("s1"))) }
        val rows = list(adapter)
        onScreen(rows)
        assertEquals(View.VISIBLE, rows.at(0).item.searchResultDownloadIndicatorImageView.visibility)

        screens.downloaded -= "s1"
        DownloadChanges.changed()
        settle()
        with(screens) { rows.layOut() }

        assertEquals(View.GONE, rows.at(0).item.searchResultDownloadIndicatorImageView.visibility)
    }

    // ---- Disc headers on an album page ---------------------------------------------------------

    @Test
    fun eachDiscStartsWithItsHeader() {
        val album = AlbumID3().apply { id = "al-1" }
        val adapter = SongHorizontalAdapter(click, false, false, album)
            .apply { show(listOf(song("a", disc = 1), song("b", disc = 1), song("c", disc = 2))) }
        val rows = list(adapter)

        assertEquals(View.VISIBLE, rows.at(0).item.differentDiskDividerSector.visibility)
        assertEquals("Disc 1", rows.at(0).item.discTitleTextView.text.toString())
        assertEquals(View.GONE, rows.at(1).item.differentDiskDividerSector.visibility)
        assertEquals(View.VISIBLE, rows.at(2).item.differentDiskDividerSector.visibility)
        assertEquals("Disc 2", rows.at(2).item.discTitleTextView.text.toString())
    }

    @Test
    fun aSingleDiscHasNoHeaderButStillStartsItsPanel() {
        val album = AlbumID3().apply { id = "al-1" }
        val adapter = SongHorizontalAdapter(click, false, false, album)
            .apply { show(listOf(song("a", disc = 1), song("b", disc = 1))) }
        val rows = list(adapter)

        assertEquals(View.GONE, rows.at(0).item.differentDiskDividerSector.visibility)
        assertEquals(View.GONE, rows.at(1).item.differentDiskDividerSector.visibility)
        assertEquals(true, adapter.startsDiscAt(0))
        assertEquals(false, adapter.startsDiscAt(1))
    }

    @Test
    fun aSingleDiscWithItsOwnTitleKeepsItsHeader() {
        val album = AlbumID3().apply {
            id = "al-1"
            discTitles = listOf(DiscTitle().apply { disc = 1; title = "Live" })
        }
        val adapter = SongHorizontalAdapter(click, false, false, album).apply { show(listOf(song("a", disc = 1))) }

        assertEquals(View.VISIBLE, list(adapter).at(0).item.differentDiskDividerSector.visibility)
    }

    @Test
    fun aDiscWithATitleShowsIt() {
        val album = AlbumID3().apply {
            id = "al-1"
            discTitles = listOf(DiscTitle().apply { disc = 2; title = "Bonus tracks" })
        }
        val adapter = SongHorizontalAdapter(click, false, false, album).apply { show(listOf(song("a", disc = 1), song("b", disc = 2))) }
        val rows = list(adapter)

        assertEquals("Disc 1", rows.at(0).item.discTitleTextView.text.toString())
        assertEquals("Disc 2 - Bonus tracks", rows.at(1).item.discTitleTextView.text.toString())
    }

    // ---- Ratings -------------------------------------------------------------------------------

    // A star is the ic_rating_star level-list: level 1 filled, 0 outlined (UI-A10)
    private fun ImageView.filled() = drawable.level == 1

    @Test
    fun withRatingsOnAStarredRatedSongShowsTheStarAndItsRating() {
        screens.store.edit().putBoolean("rating_per_item", true).apply()
        val rated = song("s1").apply { starred = Date(); userRating = 3 }
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(rated)) }

        with(list(adapter).at(0).item) {
            assertEquals(View.VISIBLE, ratingIndicatorImageView.visibility)
            assertEquals(View.VISIBLE, preferredIcon.visibility)
            assertEquals(View.VISIBLE, ratingBarLayout.visibility)
            assertEquals(listOf(true, true, true, false, false),
                listOf(oneStarIcon, twoStarIcon, threeStarIcon, fourStarIcon, fiveStarIcon).map { it.filled() })
        }
    }

    // K14: rows are reused, and a reused row must show its new song's rating, not the last one's
    @Test
    fun aReusedRowShowsItsOwnSongsRating() {
        screens.store.edit().putBoolean("rating_per_item", true).apply()
        val adapter = SongHorizontalAdapter(click, true, false, null).apply {
            show(listOf(song("five").apply { userRating = 5 }, song("one").apply { userRating = 1 }, song("none")))
        }
        val row = list(adapter).at(0)
        fun filled() = with(row.item) { listOf(oneStarIcon, twoStarIcon, threeStarIcon, fourStarIcon, fiveStarIcon).count { it.filled() } }
        assertEquals(5, filled())

        adapter.onBindViewHolder(row, 1)
        assertEquals(1, filled())

        adapter.onBindViewHolder(row, 2)
        assertEquals(View.GONE, row.item.ratingBarLayout.visibility)
    }

    // J8 (LIB-D1): unstarring from a row's sheet left the shown row's star until it was bound again
    @Test
    fun aShownRowFollowsAStarChangedElsewhere() {
        screens.store.edit().putBoolean("rating_per_item", true).apply()
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("s1").apply { starred = Date() }, song("s2"))) }
        val rows = list(adapter)
        try {
            FavoriteRegistry.set(FavoriteRegistry.Kind.SONG, "s1", false)
            FavoriteRegistry.set(FavoriteRegistry.Kind.SONG, "s2", true)
            settle()
            with(screens) { rows.layOut() }

            assertEquals(View.GONE, rows.at(0).item.preferredIcon.visibility)
            assertEquals(View.VISIBLE, rows.at(1).item.preferredIcon.visibility)
        } finally {
            FavoriteRegistry.clear()
        }
    }

    // Y17: rating a song from its sheet left the shown row's stars until the page was read again
    @Test
    fun aShownRowFollowsARatingGivenElsewhere() {
        screens.store.edit().putBoolean("rating_per_item", true).apply()
        val adapter = SongHorizontalAdapter(click, true, false, null).apply {
            show(listOf(song("s1"), song("s2").apply { userRating = 5 }))
        }
        val rows = list(adapter)
        try {
            RatingRegistry.set("s1", 3)
            RatingRegistry.set("s2", 0)
            settle()
            with(screens) { rows.layOut() }

            with(rows.at(0).item) {
                assertEquals(View.VISIBLE, ratingIndicatorImageView.visibility)
                assertEquals(View.VISIBLE, ratingBarLayout.visibility)
                assertEquals(listOf(true, true, true, false, false),
                    listOf(oneStarIcon, twoStarIcon, threeStarIcon, fourStarIcon, fiveStarIcon).map { it.filled() })
            }
            assertEquals(View.GONE, rows.at(1).item.ratingBarLayout.visibility)
            assertEquals(View.GONE, rows.at(1).item.ratingIndicatorImageView.visibility)
        } finally {
            RatingRegistry.clear()
        }
    }

    // Both can land before one layout: each signal has to leave the other's payload alone
    @Test
    fun aStarAndADownloadMarkBeforeALayoutBothShow() {
        screens.store.edit().putBoolean("rating_per_item", true).apply()
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("s1"))) }
        val rows = list(adapter)
        onScreen(rows)
        try {
            screens.downloaded += "s1"
            DownloadChanges.changed()
            FavoriteRegistry.set(FavoriteRegistry.Kind.SONG, "s1", true)
            settle()
            with(screens) { rows.layOut() }

            assertEquals(View.VISIBLE, rows.at(0).item.searchResultDownloadIndicatorImageView.visibility)
            assertEquals(View.VISIBLE, rows.at(0).item.preferredIcon.visibility)
        } finally {
            FavoriteRegistry.clear()
        }
    }

    @Test
    fun aRecycledRowShowsTheNewSongsRating() {
        screens.store.edit().putBoolean("rating_per_item", true).apply()
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("s1").apply { userRating = 5 })) }
        val rows = list(adapter)

        adapter.show(listOf(song("s1").apply { userRating = 2 }))
        rows.relayOut()

        with(rows.at(0).item) {
            assertEquals(listOf(true, true, false, false, false),
                listOf(oneStarIcon, twoStarIcon, threeStarIcon, fourStarIcon, fiveStarIcon).map { it.filled() })
        }
    }

    @Test
    fun withRatingsOnAnUnratedUnstarredSongShowsNothing() {
        screens.store.edit().putBoolean("rating_per_item", true).apply()
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("s1"))) }

        assertEquals(View.GONE, list(adapter).at(0).item.ratingIndicatorImageView.visibility)
    }

    @Test
    fun withRatingsOffNothingShows() {
        val rated = song("s1").apply { starred = Date(); userRating = 5 }
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(rated)) }

        assertEquals(View.GONE, list(adapter).at(0).item.ratingIndicatorImageView.visibility)
    }

    // ---- Sort -----------------------------------------------------------------------------

    private fun SongHorizontalAdapter.titles() = (0 until itemCount).map { getItem(it).title }

    @Test
    fun noSongsIsAnEmptyList() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(null) }

        assertEquals(0, adapter.itemCount)
    }

    @Test
    fun sortingByTitleAndByWhenStarred() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply {
            show(listOf(
                song("1", "Charlie").apply { starred = Date(2_000) },
                song("2", "Alpha"),
                song("3", "Bravo").apply { starred = Date(3_000) },
            ))
        }

        adapter.sort(Constants.MEDIA_BY_TITLE)
        assertEquals(listOf("Alpha", "Bravo", "Charlie"), adapter.titles())

        adapter.sort(Constants.MEDIA_MOST_RECENTLY_STARRED)
        assertEquals("newest star first, unstarred last", listOf("Bravo", "Charlie", "Alpha"), adapter.titles())

        adapter.sort(Constants.MEDIA_LEAST_RECENTLY_STARRED)
        assertEquals(listOf("Charlie", "Bravo", "Alpha"), adapter.titles())
    }

    // ---- Updates (emulator pass 2026-10-17: each appended page redrew every row, and Glide ------
    // cancelled the covers in flight and asked for them again)

    /** What the adapter tells its list from now on. */
    private fun SongHorizontalAdapter.events() = mutableListOf<String>().also { events ->
        registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() { events += "all" }
            override fun onItemRangeChanged(start: Int, count: Int) { events += "changed $start+$count" }
            override fun onItemRangeChanged(start: Int, count: Int, payload: Any?) { events += "changed $start+$count" }
            override fun onItemRangeInserted(start: Int, count: Int) { events += "inserted $start+$count" }
            override fun onItemRangeRemoved(start: Int, count: Int) { events += "removed $start+$count" }
            override fun onItemRangeMoved(from: Int, to: Int, count: Int) { events += "moved $from>$to" }
        })
    }

    @Test
    fun moreSongsOnlyAddRows() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("a"), song("b"))) }
        val events = adapter.events()

        // The same songs again, as new objects (a new page of the list), then two more
        adapter.show(listOf(song("a"), song("b"), song("c"), song("d")))

        assertEquals(listOf("inserted 2+2"), events)
    }

    @Test
    fun aSongThatChangedIsRedrawnAlone() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("a"), song("b"), song("c"))) }
        val events = adapter.events()

        adapter.show(listOf(song("a"), song("b").apply { userRating = 4 }, song("c")))

        assertEquals(listOf("changed 1+1"), events)
    }

    @Test
    fun aSongWhoseQualityChangedIsRedrawn() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("a"), song("b"))) }
        val events = adapter.events()

        adapter.show(listOf(song("a"), song("b").apply { bitrate = 320; suffix = "mp3" }))

        assertEquals(listOf("changed 1+1"), events)
    }

    /**
     * A new list's diff is worked out off the main thread, from the rows shown then. Rows sorted
     * before it arrives aren't those rows: the new list is sorted the same way and diffed again.
     * (The differ is held here, so the two halves run one by one.)
     */
    @Test
    fun aSortWhileANewListIsDiffedSortsItAndStillDrawsTheNewRows() {
        val adapter = SongHorizontalAdapter(click, true, false, null)
            .apply { show(listOf(song("c", "Charlie"), song("a", "Alpha"), song("b", "Bravo"))) }
        val rows = list(adapter)
        val held = mutableListOf<Runnable>()
        val differ = SongHorizontalAdapter.differ
        SongHorizontalAdapter.differ = java.util.concurrent.Executor { held += it }
        try {
            adapter.setItems(listOf(song("c", "Charlie"), song("a", "Alpha"), song("b", "Bravo"), song("d", "Delta")))
            adapter.sort(Constants.MEDIA_BY_TITLE)
            rows.relayOut() // a frame drawn with the sorted rows before the new list arrives
            held.single().run()
            settle()
            rows.relayOut()
        } finally {
            SongHorizontalAdapter.differ = differ
        }

        assertEquals(listOf("Alpha", "Bravo", "Charlie", "Delta"), adapter.titles())
        assertEquals(adapter.titles(), (0 until 4).map { rows.at(it).item.searchResultSongTitleTextView.text.toString() })
    }

    @Test
    fun aListSetAfterASortComesSortedToo() {
        // A sort right after setItems sorted the old list, and the new one came unsorted (UI-A7)
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("b", "Bravo"), song("a", "Alpha"))) }
        adapter.sort(Constants.MEDIA_BY_TITLE)

        adapter.show(listOf(song("c", "Charlie"), song("b", "Bravo"), song("a", "Alpha")))

        assertEquals(listOf("Alpha", "Bravo", "Charlie"), adapter.titles())
        assertEquals("getItems keeps the order they came in", listOf("c", "b", "a"), adapter.items.map { it.id })
    }

    @Test
    fun aSongWithoutATitleSortsLast() {
        // Comparator.comparing(Child::getTitle) threw a NullPointerException (UI-A7)
        val adapter = SongHorizontalAdapter(click, true, false, null)
            .apply { show(listOf(song("b", "Bravo"), Child("x"), song("a", "Alpha"))) }

        adapter.sort(Constants.MEDIA_BY_TITLE)

        assertEquals(listOf("Alpha", "Bravo", null), adapter.titles())
    }

    @Test
    fun anOlderListArrivingLateIsDropped() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("a", "Alpha"))) }
        val held = mutableListOf<Runnable>()
        val differ = SongHorizontalAdapter.differ
        SongHorizontalAdapter.differ = java.util.concurrent.Executor { held += it }
        try {
            adapter.setItems(listOf(song("old", "Old")))
            adapter.setItems(listOf(song("new", "New")))
            held[1].run()
            settle()
            held[0].run()
            settle()
        } finally {
            SongHorizontalAdapter.differ = differ
        }

        assertEquals(listOf("New"), adapter.titles())
    }

    @Test
    fun aNewListRedrawsTheRowThatNowStartsADisc() {
        val album = AlbumID3().apply { id = "al-1" }
        val adapter = SongHorizontalAdapter(click, false, false, album)
            .apply { show(listOf(song("a", "Intro", disc = 1), song("b", "Outro", disc = 1), song("c", "Bonus", disc = 2))) }
        val rows = list(adapter)
        assertEquals(View.GONE, rows.at(1).item.differentDiskDividerSector.visibility)

        // "Outro" moves up to open disc 1 (two discs left, so the headers show)
        adapter.show(listOf(song("b", "Outro", disc = 1), song("c", "Bonus", disc = 2)))
        rows.relayOut()

        assertEquals(View.VISIBLE, rows.at(0).item.differentDiskDividerSector.visibility)
        assertEquals("Disc 1", rows.at(0).item.discTitleTextView.text.toString())
    }

    @Test
    fun aNewAlbumRedrawsOnlyIfItsArtistOrDiscTitlesChanged() {
        val adapter = SongHorizontalAdapter(click, false, false, AlbumID3().apply { id = "al-1"; artist = "Miles Davis" })
            .apply { show(listOf(song("a", disc = 1), song("b", disc = 2))) }
        val rows = list(adapter)
        val events = adapter.events()

        adapter.setAlbum(AlbumID3().apply { id = "al-1"; artist = "Miles Davis"; userRating = 4 })
        assertEquals("the user fields alone", emptyList<String>(), events)

        adapter.setAlbum(AlbumID3().apply { id = "al-1"; artist = "Miles Davis"; discTitles = listOf(DiscTitle().apply { disc = 2; title = "Bonus" }) })
        assertEquals(listOf("changed 0+2"), events)
        rows.relayOut()
        assertEquals("Disc 2 - Bonus", rows.at(1).item.discTitleTextView.text.toString())
    }

    private fun RecyclerView.relayOut() = with(screens) { this@relayOut.layOut() }

    // ---- What a tap does -----------------------------------------------------------------------

    @Test
    fun tappingASongQueuesTheListFromIt() {
        val songs = listOf(song("a"), song("b"), song("c"))
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(songs) }

        list(adapter).at(1).itemView.performClick()

        val bundle = taps.single()
        assertEquals(listOf("a", "b", "c"), bundle.getParcelableArrayList<Child>(Constants.TRACKS_OBJECT)!!.map { it.id })
        assertEquals(1, bundle.getInt(Constants.ITEM_POSITION))
    }

    @Test
    fun inALongListATapQueuesAHundredFromFifteenBefore() {
        val songs = (0 until 150).map { song("s$it") }
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(songs) }

        list(adapter).at(20).itemView.performClick()

        val queued = taps.single().getParcelableArrayList<Child>(Constants.TRACKS_OBJECT)!!
        assertEquals(100, queued.size)
        assertEquals("15 before the song tapped", "s5", queued.first().id)
        assertEquals(15, taps.single().getInt(Constants.ITEM_POSITION))
        assertEquals("s20", queued[15].id)
    }

    @Test
    fun nearTheEndOfALongListTheQueueStopsAtTheLastSong() {
        val songs = (0 until 150).map { song("s$it") }
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(songs) }

        list(adapter).at(100).itemView.performClick()

        val queued = taps.single().getParcelableArrayList<Child>(Constants.TRACKS_OBJECT)!!
        assertEquals(listOf("s85", "s149"), listOf(queued.first().id, queued.last().id))
        assertEquals("s100", queued[taps.single().getInt(Constants.ITEM_POSITION)].id)
    }

    @Test
    fun aLongPressOrTheMoreButtonOpensTheSongsMenu() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("a"), song("b"))) }
        val rows = list(adapter)

        rows.at(1).itemView.performLongClick()
        rows.at(0).item.searchResultSongMoreButton.performClick()

        assertEquals(listOf("b", "a"), longPresses.map { it.getParcelable<Child>(Constants.TRACK_OBJECT)!!.id })
        assertEquals("a long press doesn't play", 0, taps.size)
    }

    // ---- In a window ---------------------------------------------------------------------------

    @Test
    fun songsGivenToAnEmptyListAlreadyOnScreenTakeRoom() {
        // Home's starred tracks after a trip to Library and back: the list (wrap_content, of fixed
        // size) is laid out with no rows and no height, then its rows arrive. Added as inserted
        // ranges, they never made it measure again, so the section showed its title over nothing.
        val activity = screens.activity().get()
        val adapter = SongHorizontalAdapter(click, true, false, null)
        val rows = RecyclerView(activity).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            layoutManager = androidx.recyclerview.widget.GridLayoutManager(activity, 2, RecyclerView.HORIZONTAL, false)
            setHasFixedSize(true)
            this.adapter = adapter
        }
        activity.setContentView(android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            addView(rows)
        })
        settle()
        assertEquals("laid out empty first", 0, rows.height)

        adapter.show(listOf(song("a"), song("b")))

        assertEquals(true, rows.height > 0)
        assertEquals(true, rows.childCount > 0)
    }
}
