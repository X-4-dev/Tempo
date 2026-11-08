package com.cappielloantonio.tempo.util

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.AppRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A server address stored earlier (a queued download's) opened on the address and credentials in use
 * now (v1 review NET-3): a batch queued at home went on asking the local address after leaving.
 */
@RunWith(AndroidJUnit4::class)
class MediaUrlsInUseTest {
    @get:Rule
    val app = AppRule(withSubsonic = true)

    private val local = "http://192.168.1.2:4533"
    private lateinit var credentials: String

    @Before
    fun setUp() {
        // The shared client (AppRule) is on the public address, signed in as anna
        Preferences.setServer("https://music.example")
        Preferences.setLocalAddress(local)
        Preferences.setUser("anna")
        credentials = MediaUrls.authenticatedUrl("", "", app.subsonic!!.params)
    }

    private fun inUse(address: String) = MediaUrls.inUse(Uri.parse(address)).toString()

    @Test
    fun aDownloadQueuedOnTheLocalAddressOpensOnTheOneInUseWithTodaysCredentials() {
        val queued = "$local/rest/download?u=anna&t=0ld70k3n&s=0ld5417&v=1.16.1&c=Tempo&id=s1"

        assertEquals("https://music.example/rest/download$credentials&id=s1", inUse(queued))
    }

    @Test
    fun aTranscodedDownloadKeepsItsOwnParametersInTheirOrder() {
        val queued = "$local/rest/stream?u=anna&t=0ld&s=5417&v=1.16.1&c=Tempo&maxBitRate=192&format=opus&id=s2"

        assertEquals("https://music.example/rest/stream$credentials&maxBitRate=192&format=opus&id=s2", inUse(queued))
    }

    @Test
    fun anAddressOnAServerPathIsRecognisedToo() {
        Preferences.setServer("https://example.org/navidrome")
        val queued = "https://example.org/navidrome/rest/download?u=anna&t=0ld&s=5417&id=s3"

        assertEquals("https://music.example/rest/download$credentials&id=s3", inUse(queued))
    }

    @Test
    fun anAddressAlreadyCurrentIsTheSameAddress() {
        val current = Uri.parse("https://music.example/rest/download$credentials&id=s1")

        assertSame(current, MediaUrls.inUse(current))
    }

    @Test
    fun addressesOfOtherServersUsersOrNoneAreLeftAlone() {
        val others = listOf(
            "https://elsewhere.example/rest/download?u=anna&t=x&s=y&id=s1",
            "$local/rest/download?u=bob&t=x&s=y&id=s1",
            // No credentials: a public share's stream
            "$local/share/abc/stream",
            "content://media/external/audio/7",
            "file:///storage/emulated/0/Music/song.mp3",
        )
        for (address in others) assertEquals(address, inUse(address))
    }
}
