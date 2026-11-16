package com.cappielloantonio.tempo.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.Sonic
import com.cappielloantonio.tempo.util.NetworkUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.annotation.SQLiteMode

/** The Artist mix from the plugin's artist radio, through Navidrome (spec 2026-11-09 T3, O8). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ArtistMixRequestTest {
    private lateinit var server: FakeSubsonic
    private lateinit var prefs: FakePreferences
    private lateinit var library: InMemoryLibrary
    private lateinit var network: MockedStatic<NetworkUtil>
    private val events = mutableListOf<String>()

    private val callbacks = object : ArtistRepository.ArtistMixCallbacks {
        override fun onFirst(first: Child) {
            events += "first ${first.id}"
        }

        override fun onBackfill(first: Child, rest: List<Child>) {
            events += "rest ${rest.map { it.id }}"
        }

        override fun onEmpty() {
            events += "empty"
        }

        override fun onUnavailable() {
            events += "unavailable"
        }
    }

    @Before
    fun setUp() {
        server = FakeSubsonic()
        prefs = FakePreferences.installOn(server.app)
        network = mockStatic(NetworkUtil::class.java)
        network.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(false)
        library = InMemoryLibrary()
        library.seed {
            album(AlbumRow(id = "al1", name = "First"))
            for (id in listOf("s1", "s2", "s3")) song(SongRow(id = id, albumId = "al1", title = id))
        }
        Sonic.advertise("sonicSimilarity", "audioMuseRadio")
    }

    @After
    fun tearDown() {
        library.close()
        network.close()
        server.close()
    }

    private fun start() {
        ArtistRepository().getArtistMix(ArtistID3().apply { id = "ar1"; name = "One" }, callbacks)
        library.idle()
    }

    private fun answer(vararg ids: String) {
        Sonic.answer(server.only("getSonicArtistRadio"), *ids)
        library.idle()
    }

    @Test
    fun theFirstSongPlaysThenTheRestInTheServersOrder() {
        start()
        answer("s3", "s1", "s2")
        assertEquals(listOf("first s3", "rest [s1, s2]"), events)
    }

    @Test
    fun songsBelowTheMinimumRatingNeverPlayFirst() {
        prefs.edit().putInt("min_star_rating", 3).apply()
        library.seed { facts("s3") { rating = 1 } }
        start()
        answer("s3", "s1", "s2")
        assertEquals(listOf("first s1", "rest [s2]"), events)
    }

    @Test
    fun allBelowTheMinimumIsEmpty() {
        prefs.edit().putInt("min_star_rating", 3).apply()
        library.seed { facts("s1") { rating = 1 } }
        start()
        answer("s1")
        assertEquals(listOf("empty"), events)
    }

    // Navidrome's plugin 1.1.3 (2026-11-16): an artist AudioMuse doesn't know answers ok with no
    // matches; code 0 now only means AudioMuse is down. No mix, but not an outage.
    @Test
    fun anArtistAudioMuseDoesntKnowIsEmptyNotUnavailable() {
        start()
        answer()
        assertEquals(listOf("empty"), events)
    }

    @Test
    fun asksTheRadioForFifty() {
        start()
        val call = server.only("getSonicArtistRadio")
        assertEquals("ar1", call.arg<String>(0))
        assertEquals(50, call.arg<Int>(1))
    }

    @Test
    fun withoutTheRadioExtensionItIsUnavailable() {
        Sonic.advertise("sonicSimilarity")
        start()
        assertEquals(listOf("unavailable"), events)
        assertEquals(0, server.count("getSonicArtistRadio"))
    }

    @Test
    fun aFailedRadioIsUnavailableWithNoLocalMix() {
        start()
        server.only("getSonicArtistRadio").refuse(0, "AudioMuse is down")
        library.idle()
        assertEquals(listOf("unavailable"), events)
        assertEquals(0, server.count("getSimilarSongs2") + server.count("getTopSongs"))
    }
}
