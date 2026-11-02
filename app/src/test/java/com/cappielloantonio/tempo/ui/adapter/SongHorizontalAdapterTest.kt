package com.cappielloantonio.tempo.ui.adapter

import android.os.Bundle
import android.os.Looper
import android.view.View
import android.widget.Filter
import android.widget.ImageView
import androidx.appcompat.content.res.AppCompatResources
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.interfaces.ClickCallback
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.DiscTitle
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.util.Date

/**
 * The song rows of album, artist, playlist, search, song list and Home pages (Robolectric): what a
 * row shows, the disc headers, ratings, the title filter, sorting, and what a tap queues.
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

    /** setItems runs the adapter's filter, which answers through the main thread. */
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

    private fun ImageView.shows(drawable: Int) =
        shadowOf(this.drawable).createdFromResId == drawable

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
                listOf(oneStarIcon, twoStarIcon, threeStarIcon, fourStarIcon, fiveStarIcon).map { it.shows(R.drawable.ic_star) })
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

    // ---- Filter and sort -----------------------------------------------------------------------

    private fun SongHorizontalAdapter.titles() = (0 until itemCount).map { getItem(it).title }

    @Test
    fun theFilterKeepsTitlesContainingTheTextInAnyCase() {
        val adapter = SongHorizontalAdapter(click, true, false, null)
            .apply { show(listOf(song("1", "So What"), song("2", "Blue in Green"), song("3", "What a Difference"))) }

        adapter.filter.filter("  WHAT ")
        settle()

        assertEquals(listOf("So What", "What a Difference"), adapter.titles())
    }

    @Test
    fun aRefreshedListKeepsTheFilter() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("1", "So What"))) }
        adapter.filter.filter("blue")
        settle()

        adapter.show(listOf(song("1", "So What"), song("2", "Blue in Green")))

        assertEquals(listOf("Blue in Green"), adapter.titles())
    }

    @Test
    fun clearingTheFilterShowsEverySongAgainAndStaysCleared() {
        val adapter = SongHorizontalAdapter(click, true, false, null).apply { show(listOf(song("1", "So What"), song("2", "Blue in Green"))) }
        adapter.filter.filter("blue")
        settle()
        adapter.filter.filter("")
        settle()
        assertEquals(2, adapter.itemCount)

        adapter.show(listOf(song("1", "So What"), song("2", "Blue in Green"), song("3", "Freddie Freeloader")))
        assertEquals(3, adapter.itemCount)
    }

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
     * The filter works out its diff off the main thread, from the rows shown then. Rows sorted before
     * its results arrive aren't those rows, so the diff is worked out again from the sorted ones.
     * (Robolectric runs filters at once, so the two halves are called here one by one.)
     */
    @Test
    fun aSortWhileTheFilterRunsStillDrawsTheNewRows() {
        val adapter = SongHorizontalAdapter(click, true, false, null)
            .apply { show(listOf(song("c", "Charlie"), song("a", "Alpha"), song("b", "Bravo"))) }
        val rows = list(adapter)
        val filter = adapter.filter
        val perform = Filter::class.java.getDeclaredMethod("performFiltering", CharSequence::class.java).apply { isAccessible = true }
        val publish = Filter::class.java.declaredMethods.single { it.name == "publishResults" }
            .apply { isAccessible = true }

        adapter.javaClass.getDeclaredField("songsFull").apply { isAccessible = true }
            .set(adapter, listOf(song("c", "Charlie"), song("a", "Alpha"), song("b", "Bravo"), song("d", "Delta")))
        val results = perform.invoke(filter, "")
        adapter.sort(Constants.MEDIA_BY_TITLE)
        rows.relayOut() // a frame drawn with the sorted rows before the results arrive
        publish.invoke(filter, "", results)
        rows.relayOut()

        assertEquals(listOf("Charlie", "Alpha", "Bravo", "Delta"), adapter.titles())
        assertEquals(adapter.titles(), (0 until 4).map { rows.at(it).item.searchResultSongTitleTextView.text.toString() })
    }

    @Test
    fun aFilterRedrawsTheRowThatNowStartsADisc() {
        val album = AlbumID3().apply { id = "al-1" }
        val adapter = SongHorizontalAdapter(click, false, false, album)
            .apply { show(listOf(song("a", "Intro", disc = 1), song("b", "Outro", disc = 1), song("c", "Bonus", disc = 2))) }
        val rows = list(adapter)
        assertEquals(View.GONE, rows.at(1).item.differentDiskDividerSector.visibility)

        // "Outro" moves up to open disc 1 (two discs left, so the headers show)
        adapter.filter.filter("u")
        settle()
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
