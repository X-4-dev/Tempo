package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.navidrome.ArtistDataItem
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.ui.adapter.ArtistCatalogueAdapter
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.NetworkUtil
import org.mockito.Mockito
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * An artist's page in the running app (Robolectric, MainActivity): the header photo and the bio.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ArtistPageFragmentTest {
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

    /**
     * Navidrome answers getArtistInfo2 only after it has asked Last.fm about an artist it hasn't
     * looked up before (seconds), or not at all when that fails. The photo needs only the artist's
     * cover art, so it mustn't wait for the biography (seen 2026-10-20: a grey header).
     */
    @Test
    fun theHeaderPhotoIsAskedForBeforeTheBiographyArrives() {
        library.seed { artist(ArtistRow(id = "ar-1", name = "Kenny Dorham", sortName = "kenny dorham")) }
        val artist = ArtistID3().apply { id = "ar-1"; name = "Kenny Dorham"; coverArtId = "ar-1_cover" }

        screen.open(R.id.artistPageFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, artist) })
        library.idle()
        screen.idle()

        // No artist data synced: no biography to wait for
        val backdrop = screen.activity.findViewById<ImageView>(R.id.artist_backdrop_image_view)
        assertNotNull("no photo request on the header", backdrop.getTag(com.bumptech.glide.R.id.glide_custom_view_target_tag))
    }

    /**
     * An artist the agents found no bio for has a data row with no biography (review focus 2): the
     * page shows no bio section rather than an empty one.
     */
    @Test
    fun anArtistWithoutABioShowsNoBioSection() {
        library.seed { artist(ArtistRow(id = "ar-1", name = "Kenny Dorham", sortName = "kenny dorham")) }
        library.db.syncDao().replaceArtistData(listOf(ArtistDataItem("ar-1", null, emptyList(), emptyList(), 1L, 1L)), 1L)
        val artist = ArtistID3().apply { id = "ar-1"; name = "Kenny Dorham" }

        screen.open(R.id.artistPageFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, artist) })
        library.idle()
        screen.idle()

        assertEquals(View.GONE, screen.activity.findViewById<View>(R.id.artist_page_bio_sector).visibility)
    }

    // "More like this" and "Sounds like" (spec 2026-11-09 T7, owner 2026-11-12)

    private fun seedArtists(vararg ids: String) = library.seed {
        ids.forEach { artist(ArtistRow(id = it, name = "Artist $it", sortName = it.lowercase())) }
    }

    private fun openArtist(id: String = "A") {
        screen.open(R.id.artistPageFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, ArtistID3().apply { this.id = id; name = "Artist $id" }) })
        library.idle()
        screen.idle()
    }

    private fun section(id: Int) = screen.activity.findViewById<View>(id)

    private fun grid(id: Int) = screen.activity.findViewById<RecyclerView>(id)

    private fun shownIds(id: Int) = (grid(id).adapter as ArtistCatalogueAdapter).items.map { it.id }

    @Test
    fun soundsLikeShowsUnderMoreLikeThisInAudioMusesRank() {
        seedArtists("A", "B", "C", "D")
        library.seed {
            artistData("A", similar = listOf("B"))
            artistSoundsLike("A", listOf("D", "C"))
        }

        openArtist()

        val more = section(R.id.similar_artist_sector)
        val sounds = section(R.id.sounds_like_artist_sector)
        assertEquals(View.VISIBLE, more.visibility)
        assertEquals(View.VISIBLE, sounds.visibility)
        val parent = more.parent as ViewGroup
        assertEquals("right under More like this", parent.indexOfChild(more) + 1, parent.indexOfChild(sounds))
        assertEquals(listOf("D", "C"), shownIds(R.id.sounds_like_artists_recycler_view))
        assertEquals(listOf("B"), shownIds(R.id.similar_artists_recycler_view))
    }

    @Test
    fun anArtistInBothListsShowsInBoth() {
        seedArtists("A", "B", "C")
        library.seed {
            artistData("A", similar = listOf("B", "C"))
            artistSoundsLike("A", listOf("C"))
        }

        openArtist()

        assertEquals(listOf("B", "C"), shownIds(R.id.similar_artists_recycler_view))
        assertEquals(listOf("C"), shownIds(R.id.sounds_like_artists_recycler_view))
    }

    @Test
    fun anEmptySoundsLikeHidesOnlyThatSection() {
        seedArtists("A", "B")
        library.seed {
            artistData("A", similar = listOf("B"))
            artistSoundsLike("A", emptyList())
        }

        openArtist()

        assertEquals(View.GONE, section(R.id.sounds_like_artist_sector).visibility)
        assertEquals(View.VISIBLE, section(R.id.similar_artist_sector).visibility)
    }

    @Test
    fun soundsLikeShowsWithoutMoreLikeThis() {
        seedArtists("A", "B")
        library.seed { artistSoundsLike("A", listOf("B")) }

        openArtist()

        assertEquals(View.VISIBLE, section(R.id.sounds_like_artist_sector).visibility)
        assertEquals(View.GONE, section(R.id.similar_artist_sector).visibility)
    }

    @Test
    fun tappingASoundsLikeArtistOpensItsPage() {
        seedArtists("A", "D")
        library.seed { artistSoundsLike("A", listOf("D")) }
        openArtist()

        grid(R.id.sounds_like_artists_recycler_view).findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        screen.idle()

        assertEquals(R.id.artistPageFragment, screen.destination)
        assertEquals("D", screen.page.requireArguments().getParcelable<ArtistID3>(Constants.ARTIST_OBJECT)!!.id)
    }

    // Stored data: nothing about it waits for, or asks, the network
    @Test
    fun offlineTheSectionStillShows() {
        seedArtists("A", "B")
        library.seed { artistSoundsLike("A", listOf("B")) }
        Mockito.mockStatic(NetworkUtil::class.java).use { network ->
            network.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(true)

            openArtist()

            assertEquals(View.VISIBLE, section(R.id.sounds_like_artist_sector).visibility)
        }
    }
}

/** The page's artist grid before the stage's first sync: its own class, for a library with that stage not ready. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ArtistPageBeforeSoundsLikeSyncTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @Test
    fun beforeItsStageIsSyncedThereIsNoSection() {
        val screen = MainScreen().signedIn().launch()
        val library = InMemoryLibrary(Stage.values().toSet() - Stage.ARTIST_SOUNDS_LIKE)
        try {
            library.seed {
                artist(ArtistRow(id = "A", name = "Artist A", sortName = "a"))
                artist(ArtistRow(id = "B", name = "Artist B", sortName = "b"))
                artistSoundsLike("A", listOf("B"))
            }

            screen.open(R.id.artistPageFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, ArtistID3().apply { id = "A"; name = "Artist A" }) })
            library.idle()
            screen.idle()

            assertEquals(View.GONE, screen.activity.findViewById<View>(R.id.sounds_like_artist_sector).visibility)
        } finally {
            library.close()
            screen.close()
        }
    }
}
