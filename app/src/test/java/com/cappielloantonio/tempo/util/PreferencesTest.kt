package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.model.HomeSector
import com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension
import com.cappielloantonio.tempo.testing.FakePreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic

/** The preferences that compute something from what is stored, on an in-memory store. */
class PreferencesTest {
    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
    }

    @After
    fun tearDown() {
        app.close()
    }

    // One list for every login: an account saw what another had searched for
    @Test
    fun recentSearchesBelongToTheAccount() {
        store.edit().putString("server_id", "s").putString("user", "one").apply()
        Preferences.setSearchRecents("one's")

        store.edit().putString("user", "two").apply()
        assertNull(Preferences.getSearchRecents())
        Preferences.setSearchRecents("two's")

        store.edit().putString("user", "one").apply()
        assertEquals("one's", Preferences.getSearchRecents())
    }

    @Test
    fun theOneOldListGoesToTheFirstAccountToReadIt() {
        store.edit().putString("search_recents", "old").putString("server_id", "s").putString("user", "one").apply()

        assertEquals("old", Preferences.getSearchRecents())

        store.edit().putString("user", "two").apply()
        assertNull(Preferences.getSearchRecents())
    }

    @Test
    fun theOldSearchesAreAdoptedOnce() {
        store.edit().putString("server_id", "s").putString("user", "one").apply()

        assertTrue(Preferences.mayAdoptOldSearches())
        assertFalse(Preferences.mayAdoptOldSearches())
    }

    @Test
    fun anOldListMovedLeavesNoOldSearchesToAdopt() {
        store.edit().putString("search_recents", "old").putString("server_id", "s").putString("user", "one").apply()
        Preferences.getSearchRecents()

        assertFalse(Preferences.mayAdoptOldSearches())
    }

    @Test
    fun storedNumbersAreRead() {
        store.edit().putString("image_cache_size", "750").putString("streaming_cache_size", " 1024 ")
            .putString("buffering_strategy", "1.5").apply()

        assertEquals(750, Preferences.getImageCacheSize())
        assertEquals(1024L, Preferences.getStreamingCacheSize())
        assertEquals(1.5, Preferences.getBufferingStrategy(), 0.0)
    }

    @Test
    fun aNumberThatDoesNotParseReadsAsTheDefault() {
        // An older version's value, or one edited by hand: a bare toInt() threw on every read
        store.edit().putString("image_cache_size", "").putString("streaming_cache_size", "lots")
            .putString("buffering_strategy", "1,5").putString("rounded_corner_size", "12dp").apply()

        assertEquals(500, Preferences.getImageCacheSize())
        assertEquals(256L, Preferences.getStreamingCacheSize())
        assertEquals(1.0, Preferences.getBufferingStrategy(), 0.0)
        assertEquals(12, Preferences.getRoundedCornerSize())
    }

    @Test
    fun theSettingsOfRemovedFeaturesGoAndTheRestStay() {
        store.edit().putBoolean("podcast_section_visibility", false).putBoolean("radio_section_visibility", true)
            .putBoolean("skip_silence", true).putString("image_cache_size", "750").apply()

        Preferences.removeRetiredKeys()

        assertEquals(setOf("image_cache_size"), store.all.keys)
    }

    @Test
    fun aNumberStoredWithAnotherTypeReadsAsTheDefault() {
        store.edit().putInt("image_cache_size", 750).apply()

        assertEquals(500, Preferences.getImageCacheSize())
    }

    @Test
    fun missingNumbersReadAsTheirDefaults() {
        assertEquals(500, Preferences.getImageCacheSize())
        assertEquals(-1, Preferences.getImageSize())
        assertEquals(0, Preferences.getPrecacheTracksCount())
        assertEquals(5, Preferences.getSyncCountdownTimer())
        assertEquals(0, Preferences.getDownloadStoragePreference())
    }

    @Test
    fun eachServerKeepsItsOwnMusicLibrary() {
        Preferences.setServerId("one")
        Preferences.setActiveMusicFolderId("3")
        Preferences.setServerId("two")

        assertNull(Preferences.getActiveMusicFolderId())
        Preferences.setActiveMusicFolderId("7")
        Preferences.setServerId("one")
        assertEquals("3", Preferences.getActiveMusicFolderId())
    }

    @Test
    fun everyLibraryIsStoredAsTheListPreferencesSentinel() {
        Preferences.setServerId("one")

        Preferences.setActiveMusicFolderId(null)

        assertEquals(Preferences.MUSIC_FOLDER_ALL, store.getString("active_music_folder_id_one", null))
        assertNull(Preferences.getActiveMusicFolderId())
    }

    @Test
    fun withoutAServerThereIsNoLibrary() {
        Preferences.setActiveMusicFolderId("3")

        assertNull(Preferences.getActiveMusicFolderId())
        assertTrue(store.all.isEmpty())
    }

    @Test
    fun theAddressInUseIsThePublicOneUntilSwitched() {
        Preferences.setServer("https://public")
        Preferences.setLocalAddress("http://192.168.1.2")

        assertEquals("https://public", Preferences.getInUseServerAddress())
        assertFalse(Preferences.isInUseServerAddressLocal())

        Preferences.switchInUseServerAddress()
        assertEquals("http://192.168.1.2", Preferences.getInUseServerAddress())
        assertTrue(Preferences.isInUseServerAddressLocal())

        Preferences.switchInUseServerAddress()
        assertEquals("https://public", Preferences.getInUseServerAddress())
    }

    @Test
    fun aBlankAddressInUseMeansThePublicOne() {
        Preferences.setServer("https://public")
        Preferences.setInUseServerAddress("  ")

        assertEquals("https://public", Preferences.getInUseServerAddress())
    }

    @Test
    fun aRestartStartsOnThePublicAddress() {
        Preferences.setServer("https://public")
        Preferences.setLocalAddress("http://192.168.1.2")
        Preferences.switchInUseServerAddress()
        Preferences.setServerSwitchableTimer()

        Preferences.startOnPublicAddress()

        assertEquals("https://public", Preferences.getInUseServerAddress())
        assertTrue(Preferences.isServerSwitchable())
    }

    @Test
    fun theAddressCanSwitchOnlyWithBothAddressesAndNotJustAfterASwitch() {
        assertFalse(Preferences.isServerSwitchable())
        Preferences.setServer("https://public")
        assertFalse(Preferences.isServerSwitchable())
        Preferences.setLocalAddress("http://192.168.1.2")
        assertTrue(Preferences.isServerSwitchable())

        Preferences.setServerSwitchableTimer()

        assertFalse(Preferences.isServerSwitchable())
    }

    @Test
    fun thePingTimeoutIsAtLeastASecond() {
        assertEquals(2, Preferences.getNetworkPingTimeout())
        store.edit().putString("network_ping_timeout_base", "0").apply()
        assertEquals(1, Preferences.getNetworkPingTimeout())
        store.edit().putString("network_ping_timeout_base", "garbage").apply()
        assertEquals(2, Preferences.getNetworkPingTimeout())
        store.edit().putString("network_ping_timeout_base", "8").apply()
        assertEquals(8, Preferences.getNetworkPingTimeout())
    }

    @Test
    fun anInstantMixHoldsOffContinuousPlayForAFewSeconds() {
        assertTrue(Preferences.isInstantMixUsable())

        Preferences.setLastInstantMix()

        assertFalse(Preferences.isInstantMixUsable())
    }

    @Test
    fun theUnreachableServerDialogShowsAtMostOnceADay() {
        assertTrue(Preferences.showServerUnreachableDialog())

        Preferences.setServerUnreachableDatetime()

        assertFalse(Preferences.showServerUnreachableDialog())
    }

    @Test
    fun numbersStoredAsTextAreParsed() {
        assertEquals(-1, Preferences.getImageSize())
        assertEquals(1.0, Preferences.getBufferingStrategy(), 0.0)
        store.edit().putString("image_size", "600").putString("buffering_strategy", "1.5").apply()

        assertEquals(600, Preferences.getImageSize())
        assertEquals(1.5, Preferences.getBufferingStrategy(), 0.0)
    }

    @Test
    fun extensionsAndHomeSectorsAreStoredAsJson() {
        Preferences.setOpenSubsonicExtensions(listOf(OpenSubsonicExtension().apply { name = "songLyrics"; versions = listOf(1) }))
        Preferences.setHomeSectorList(listOf(HomeSector("discovery", "Discovery", true, 0)))

        assertEquals("""[{"name":"songLyrics","versions":[1]}]""", Preferences.getOpenSubsonicExtensions())
        assertTrue(Preferences.getHomeSectorList()!!.contains("\"id\":\"discovery\""))
    }

    @Test
    fun credentialsAreStoredAsGiven() {
        Preferences.setUser("me")
        Preferences.setPassword("secret")
        Preferences.setToken("tok")
        Preferences.setSalt("salt")

        assertEquals("me", Preferences.getUser())
        assertEquals("secret", Preferences.getPassword())
        assertEquals("tok", Preferences.getToken())
        assertEquals("salt", Preferences.getSalt())
    }

    @Test
    fun aPasswordThatLooksEncodedIsLeftAlone() {
        // The removed "Low security" form: a real password can start the same way (v1 review UTIL-6)
        Preferences.setPassword("enc:736573616d65")

        assertEquals("enc:736573616d65", Preferences.getPassword())
    }

    @Test
    fun defaultsBeforeAnythingIsSet() {
        assertEquals(1f, Preferences.getPlaybackSpeed())
        assertFalse(Preferences.isShuffleModeEnabled())
        assertTrue(Preferences.isScrobblingEnabled())
        assertEquals(0, Preferences.getMinStarRatingAccepted())
        assertEquals("raw", Preferences.getAudioTranscodeFormatTranscodedDownload())
    }

    @Test
    fun queueCapIsKeptBetween2And30() {
        fun cap(stored: String?): Int {
            if (stored == null) store.edit().remove("queue_cap").apply() else store.edit().putString("queue_cap", stored).apply()
            return Preferences.getQueueCap()
        }

        assertEquals(2, cap("1"))
        assertEquals(30, cap("99"))
        assertEquals(10, cap(null))
        assertEquals(10, cap("x"))
        assertEquals(5, cap("5"))
    }

    @Test
    fun theCurrentQueueIdIsStoredAndCleared() {
        Preferences.setCurrentQueueId("q1")
        assertEquals("q1", Preferences.getCurrentQueueId())

        Preferences.setCurrentQueueId(null)
        assertNull(Preferences.getCurrentQueueId())
    }

    // ARCH-2's delegates write what the Settings screens read: numbers as text (a ListPreference's
    // value), and an unset value as no key at all
    @Test
    fun settersStoreNumbersAsTextAndNullAsNoKey() {
        Preferences.setDownloadStoragePreference(1)
        Preferences.setStreamingCacheStoragePreference(1)
        assertEquals("1", store.getString("download_storage", null))
        assertEquals("1", store.getString("streaming_cache_storage", null))

        Preferences.setServer("https://music.example")
        Preferences.setServer(null)
        assertFalse(store.contains("server"))

        Preferences.setNativeToken("srv", "me", "jwt")
        Preferences.setNativeToken("srv", "other", "jwt2")
        Preferences.clearNativeTokens("srv")
        assertNull(Preferences.getNativeToken("srv", "me"))
        assertNull(Preferences.getNativeToken("srv", "other"))
    }
}
