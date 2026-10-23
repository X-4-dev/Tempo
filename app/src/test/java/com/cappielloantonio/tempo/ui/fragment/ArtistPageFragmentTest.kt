package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import android.view.View
import android.widget.ImageView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.navidrome.ArtistDataItem
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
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
}
