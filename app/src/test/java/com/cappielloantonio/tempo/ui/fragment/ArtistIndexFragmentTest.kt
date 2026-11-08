package com.cappielloantonio.tempo.ui.fragment

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.helper.recyclerview.FastScrollbar
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.read.ArtistIndex
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.Pastels
import com.cappielloantonio.tempo.viewmodel.ArtistIndexViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.SQLiteMode
import java.time.Duration

/** The artist browser (UI refresh §3b, §3c), replacing the folder view's artist list. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ArtistIndexFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        screen = MainScreen().signedIn().launch()
        library = InMemoryLibrary()
    }

    @After
    fun tearDown() {
        library.close()
        screen.close()
    }

    private val names = listOf("Art Blakey", "Bud Powell", "Kenny Burrell", "Kenny Dorham", "Miles Davis", "Sonny Rollins")

    /** Six album artists; Kenny Dorham has nine albums, one of them "Whistle Stop", and Art Blakey a photo. */
    private fun jazz() = library.seed {
        names.forEach { name ->
            val id = name.lowercase().replace(' ', '-')
            val albums = if (name == "Kenny Dorham") 9 else 1
            artist(ArtistRow(id = id, name = name, sortName = name.lowercase(), albumCount = albums, coverArt = if (name == "Art Blakey") "ar-cover" else null))
            (1..albums).forEach { i ->
                val title = if (name == "Kenny Dorham" && i == 1) "Whistle Stop" else "$name $i"
                album(AlbumRow(id = "$id-$i", name = title, sortName = title.lowercase(), albumArtistId = id, albumArtist = name, maxYear = 1950 + i))
                song(SongRow(id = "$id-$i-s", albumId = "$id-$i", title = "Song of $title", track = 1))
            }
        }
    }

    private fun open(args: Bundle? = null) {
        screen.open(R.id.artistIndexFragment, args)
        settle()
    }

    private fun settle() {
        library.idle()
        screen.idle()
        library.idle()
    }

    private fun view(id: Int): View = screen.page.requireView().findViewById(id)

    private fun list(): RecyclerView = (view(R.id.artist_index_recycler_view) as RecyclerView).apply {
        measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(8000, View.MeasureSpec.EXACTLY))
        layout(0, 0, 1080, 8000)
    }

    private fun row(position: Int): View = list().findViewHolderForAdapterPosition(position)!!.itemView

    private fun rowText(position: Int, id: Int): String? = row(position).findViewById<TextView>(id)?.text?.toString()

    private fun shownNames(): List<String> = (0 until list().adapter!!.itemCount).mapNotNull { rowText(it, R.id.artist_index_name) }

    private fun type(text: String) {
        (view(R.id.artist_index_filter) as EditText).setText(text)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        settle()
    }

    private fun queued(): List<String> {
        @Suppress("UNCHECKED_CAST")
        val songs = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Child>>
        screen.media.verify { MediaManager.startQueue(any(), songs.capture(), org.mockito.ArgumentMatchers.anyInt(), any()) }
        return songs.value.map { it.id }
    }

    @Test
    fun theListAndItsScrollbarEndJustAboveTheBottomBars() {
        // They kept a fixed 164dp, a gap under the last artist (owner, 2026-10-22)
        jazz()
        open()
        screen.idleFor(200)

        val cover = androidx.lifecycle.ViewModelProvider(screen.activity)[com.cappielloantonio.tempo.viewmodel.MainViewModel::class.java].bottomCover.value!!
        val expected = cover + screen.activity.resources.getDimensionPixelSize(R.dimen.spacing_lg)
        assertEquals(expected, view(R.id.artist_index_recycler_view).paddingBottom)
        assertEquals(expected, (view(R.id.fast_scrollbar).layoutParams as android.view.ViewGroup.MarginLayoutParams).bottomMargin)
    }

    @Test
    fun listsEveryAlbumArtist() {
        jazz()
        open()

        assertEquals(names, shownNames())
        assertEquals("9 albums", rowText(3, R.id.artist_index_albums))
        assertEquals("1 album", rowText(0, R.id.artist_index_albums))
    }

    @Test
    fun anArtistWithoutAPhotoShowsPastelInitials() {
        jazz()
        open()

        val initials = row(2).findViewById<TextView>(R.id.artist_index_initials)
        assertEquals(View.VISIBLE, initials.visibility)
        assertEquals("KB", initials.text.toString())
        val pastel = Pastels.background(ApplicationProvider.getApplicationContext(), "Kenny Burrell")
        assertEquals(pastel, (initials.background as GradientDrawable).color!!.defaultColor)
        // Art Blakey has a photo
        assertEquals(View.GONE, row(0).findViewById<View>(R.id.artist_index_initials).visibility)
    }

    @Test
    fun aTapOpensTheArtistsAlbums() {
        jazz()
        open()

        row(3).performClick()
        screen.idle()

        assertEquals(R.id.artistAlbumsFragment, screen.destination)
        assertEquals("kenny-dorham", screen.page.requireArguments().getParcelable<ArtistID3>(Constants.ARTIST_OBJECT)!!.id)
    }

    @Test
    fun playQueuesTheArtist() {
        jazz()
        open()

        row(3).findViewById<View>(R.id.artist_index_play).performClick()
        settle()

        // The first song at once, as Instant Mix starts its seed; the rest after it
        val songs = ArtistIndex.artistSongs(library.db, "kenny-dorham", null).map { it.id }
        val first = ArgumentCaptor.forClass(Child::class.java)
        screen.media.verify { MediaManager.startMix(any(), first.capture(), any()) }
        assertEquals(songs.first(), first.value.id)
        @Suppress("UNCHECKED_CAST")
        val rest = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Child>>
        screen.media.verify { MediaManager.addToMix(any(), org.mockito.ArgumentMatchers.eq(songs.first()), rest.capture()) }
        assertEquals(songs.drop(1), rest.value.map { it.id })
    }

    // Typed before the list had loaded, the filter loaded all the artists a second time, alongside
    // the first load: on the owner's 35k artists its answer took about 10 s on a cold start
    @Test
    fun aFilterTypedWhileTheListLoadsWaitsForThatLoad() {
        jazz()
        library.holdReads()
        open()
        val model = androidx.lifecycle.ViewModelProvider(screen.page).get(ArtistIndexViewModel::class.java)
        type("kenny")
        assertEquals(2, library.heldReads)

        // The filter's read happens to run first, then the list's
        library.runNewestHeldRead()
        library.runHeldRead()
        settle()

        assertEquals(1, model.loads)
        assertEquals(listOf("Kenny Burrell", "Kenny Dorham"), shownNames())
    }

    // A cold read of 35k artists takes seconds; a filter typed meanwhile answers from the name index
    @Test
    fun aFilterAnswersBeforeTheListHasLoaded() {
        jazz()
        library.holdReads()
        open()
        val model = androidx.lifecycle.ViewModelProvider(screen.page).get(ArtistIndexViewModel::class.java)
        type("kenny")

        // Only the filter's read runs; the list's still waits
        library.runNewestHeldRead()
        settle()

        assertEquals(0, model.loads)
        assertEquals(listOf("Kenny Burrell", "Kenny Dorham"), shownNames())
    }

    @Test
    fun aFailedReadSaysSo() {
        jazz()
        // Any read of the artists now fails
        library.db.openHelper.writableDatabase.execSQL("DROP TABLE artist")

        open()

        val empty = view(R.id.artist_index_empty) as TextView
        assertEquals(View.VISIBLE, empty.visibility)
        assertEquals(screen.activity.getString(R.string.artist_index_load_failed), empty.text.toString())
    }

    /** Leaves for an artist's albums and comes Back: the page's view model is kept. */
    private fun awayAndBack() {
        val artist = com.cappielloantonio.tempo.subsonic.models.ArtistID3().apply { id = "art-blakey"; name = "Art Blakey" }
        screen.open(R.id.artistAlbumsFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, artist) })
        settle()
        screen.activity.navController.navigateUp()
        settle()
    }

    @Test
    fun aFailedReadIsTriedAgainWhenThePageComesBack() {
        // v1 review VM-6: the first read's failure stayed for as long as the view model lived
        jazz()
        val sql = library.db.openHelper.writableDatabase
        sql.execSQL("ALTER TABLE artist RENAME TO artist_away")
        open()
        assertEquals(View.VISIBLE, view(R.id.artist_index_empty).visibility)

        sql.execSQL("ALTER TABLE artist_away RENAME TO artist")
        awayAndBack()

        assertEquals(names, shownNames())
    }

    @Test
    fun artistsASyncAddedShowWhenThePageComesBack() {
        // v1 review VM-6: the list was read once for the view model's whole life
        jazz()
        open()
        assertEquals(names, shownNames())

        LocalLibrary.syncStarted()
        library.seed {
            artist(ArtistRow(id = "zoot", name = "Zoot Sims", sortName = "zoot sims", albumCount = 1))
            album(AlbumRow(id = "zoot-1", name = "Down Home", sortName = "down home", albumArtistId = "zoot", albumArtist = "Zoot Sims"))
        }
        LocalLibrary.syncEnded()
        awayAndBack()

        assertEquals(names + "Zoot Sims", shownNames())
    }

    // Choosing another library changes neither the sync count nor the database
    @Test
    fun anotherLibraryChosenIsReadWhenThePageComesBack() {
        val dao = library.db.syncDao()
        dao.replaceLibraries(listOf(com.cappielloantonio.tempo.library.db.LibraryRow(1, "Music"), com.cappielloantonio.tempo.library.db.LibraryRow(2, "Spoken")))
        dao.upsertAlbums(listOf(AlbumRow(id = "a1", name = "A", libraryId = 1), AlbumRow(id = "a2", name = "B", libraryId = 2)))
        LocalLibrary.get().reloadLibraries()
        screen.idle()
        com.cappielloantonio.tempo.util.Preferences.setActiveMusicFolderId("1")
        open()
        val viewModel = androidx.lifecycle.ViewModelProvider(screen.page<ArtistIndexFragment>())[com.cappielloantonio.tempo.viewmodel.ArtistIndexViewModel::class.java]
        assertEquals(1, viewModel.loads)

        com.cappielloantonio.tempo.util.Preferences.setActiveMusicFolderId("2")
        awayAndBack()

        assertEquals(2, viewModel.loads)
    }

    @Test
    fun anUnchangedLibraryIsNotReadAgainOnTheWayBack() {
        jazz()
        open()
        val loads = screen.page<ArtistIndexFragment>().let {
            androidx.lifecycle.ViewModelProvider(it)[com.cappielloantonio.tempo.viewmodel.ArtistIndexViewModel::class.java]
        }
        assertEquals(1, loads.loads)

        awayAndBack()

        assertEquals(1, loads.loads)
        assertEquals(names, shownNames())
    }

    @Test
    fun theFilterNarrowsTheList() {
        jazz()
        open()

        type("kenny")

        assertEquals(listOf("Kenny Burrell", "Kenny Dorham"), shownNames())
    }

    @Test
    fun albumsFollowTheArtists() {
        jazz()
        open()

        type("whistle")

        assertEquals(emptyList<String>(), shownNames())
        assertEquals(screen.activity.getString(R.string.artist_index_albums), rowText(0, R.id.artist_index_header))
        assertEquals("Whistle Stop", rowText(1, R.id.artist_index_album_title))
        assertEquals("Kenny Dorham · 1951", rowText(1, R.id.artist_index_album_subtitle))

        row(1).performClick()
        screen.idle()

        assertEquals(R.id.albumPageFragment, screen.destination)
        assertEquals("kenny-dorham-1", screen.page.requireArguments().getParcelable<AlbumID3>(Constants.ALBUM_OBJECT)!!.id)
    }

    @Test
    fun anAlbumsPlayButtonQueuesIt() {
        jazz()
        open()
        type("whistle")

        row(1).findViewById<View>(R.id.artist_index_album_play).performClick()
        settle()

        assertEquals(listOf("kenny-dorham-1-s"), queued())
    }

    // Review focus: a slow answer for an older text must not replace a newer one
    @Test
    fun anOlderAnswerNeverReplacesANewerOne() {
        jazz()
        open()
        val model = screen.page.let { androidx.lifecycle.ViewModelProvider(it).get(ArtistIndexViewModel::class.java) }

        model.setFilter("ken")
        val first = model.generation
        model.setFilter("kenny dor")
        model.deliver(first, ArtistIndexViewModel.Results("ken", emptyList(), emptyList()))

        assertTrue(model.results.value?.text != "ken")

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        settle()
        assertEquals("kenny dor", model.results.value!!.text)
        assertEquals(listOf("Kenny Dorham"), model.results.value!!.artists.map { it.name })
    }

    @Test
    fun noMatchSaysSo() {
        jazz()
        open()

        type("zzzz")

        val empty = view(R.id.artist_index_empty) as TextView
        assertEquals(View.VISIBLE, empty.visibility)
        assertEquals(screen.activity.getString(R.string.artist_index_no_match, "zzzz"), empty.text.toString())
    }

    @Test
    fun anEmptyLibrarySaysSo() {
        open()

        val empty = view(R.id.artist_index_empty) as TextView
        assertEquals(View.VISIBLE, empty.visibility)
        assertEquals(screen.activity.getString(R.string.artist_index_empty_library), empty.text.toString())
    }

    @Test
    fun aLetterArgumentScrollsToIt() {
        library.seed {
            ('A'..'Z').forEach { c ->
                (1..5).forEach { i ->
                    val name = "$c$c Artist $i"
                    artist(ArtistRow(id = "$c$i", name = name, sortName = name.lowercase()))
                    album(AlbumRow(id = "al-$c$i", name = "Album", albumArtistId = "$c$i"))
                }
            }
        }
        open(Bundle().apply { putString(Constants.ARTIST_INDEX_LETTER, "K") })

        val all = ArtistIndex.load(library.db, null)
        // As laid out on the screen: list()'s tall layout would pull the end of the list into view
        val first = ((view(R.id.artist_index_recycler_view) as RecyclerView).layoutManager as LinearLayoutManager).findFirstVisibleItemPosition()
        assertEquals(ArtistIndex.positionOf(all, "K"), first)
    }

    // Coming back from an artist jumped to the start letter again and reopened the keyboard (final review I-2)
    @Test
    fun backFromAnArtistKeepsThePlaceAndTheKeyboardShut() {
        library.seed {
            ('A'..'Z').forEach { c ->
                (1..5).forEach { i ->
                    val name = "$c$c Artist $i"
                    artist(ArtistRow(id = "$c$i", name = name, sortName = name.lowercase()))
                    album(AlbumRow(id = "al-$c$i", name = "Album", albumArtistId = "$c$i"))
                }
            }
        }
        open(Bundle().apply {
            putString(Constants.ARTIST_INDEX_LETTER, "K")
            putBoolean(Constants.ARTIST_INDEX_FOCUS_FILTER, true)
        })
        val shown = view(R.id.artist_index_recycler_view) as RecyclerView
        view(R.id.artist_index_filter).clearFocus()
        shown.scrollToPosition(0)
        screen.idle()

        shown.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        screen.idle()
        screen.activity.navController.navigateUp()
        settle()

        val back = view(R.id.artist_index_recycler_view) as RecyclerView
        assertEquals(0, (back.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition())
        assertTrue(!view(R.id.artist_index_filter).hasFocus())
    }

    @Test
    fun theBubbleShowsTheLetter() {
        jazz()
        open()

        val bubble = list().adapter as FastScrollbar.BubbleTextGetter
        val all = ArtistIndex.load(library.db, null)
        all.indices.forEach { assertEquals(all[it].letter, bubble.getTextToShowInBubble(it)) }
    }

    @Test
    fun theFilterCanOpenFocused() {
        jazz()
        open(Bundle().apply { putBoolean(Constants.ARTIST_INDEX_FOCUS_FILTER, true) })

        assertTrue(view(R.id.artist_index_filter).hasFocus())
    }
}
