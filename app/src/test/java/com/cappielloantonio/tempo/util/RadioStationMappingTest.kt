package com.cappielloantonio.tempo.util

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.subsonic.models.InternetRadioStation
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A radio station handed to the player (Robolectric: the item is built from a real Uri and Bundle,
 * which are empty stubs in plain unit tests).
 */
@RunWith(AndroidJUnit4::class)
class RadioStationMappingTest {
    private fun station(streamUrl: String?) = InternetRadioStation().apply {
        id = "rs-7"
        name = "Jazz FM"
        this.streamUrl = streamUrl
    }

    @Test
    fun aStationPlaysFromItsStreamAddress() {
        val item = MappingUtil.mapInternetRadioStation(station("https://radio.example/jazz.m3u8"))

        assertEquals("rs-7", item.mediaId)
        assertEquals(Uri.parse("https://radio.example/jazz.m3u8"), item.localConfiguration!!.uri)
        assertEquals(Uri.parse("https://radio.example/jazz.m3u8"), item.requestMetadata.mediaUri)
        assertEquals("Jazz FM", item.mediaMetadata.title.toString())
    }

    @Test
    fun theExtrasMarkItAsRadioWithItsAddress() {
        // The mini player, full player and track info show this address in place of an artist
        val extras = MappingUtil.mapInternetRadioStation(station("https://radio.example/jazz.mp3")).mediaMetadata.extras!!

        assertEquals("radio", extras.getString("type"))
        assertEquals("https://radio.example/jazz.mp3", extras.getString("uri"))
        assertEquals("rs-7", extras.getString("id"))
        assertEquals("Jazz FM", extras.getString("title"))
    }

    @Test
    fun aStationSavedWithoutAnAddressStillMaps() {
        // Uri.parse(null) threw here; the player reports the empty address instead
        val item = MappingUtil.mapInternetRadioStation(station(null))

        assertEquals("", item.mediaMetadata.extras!!.getString("uri"))
        assertEquals(Uri.EMPTY, item.requestMetadata.mediaUri)
    }
}
