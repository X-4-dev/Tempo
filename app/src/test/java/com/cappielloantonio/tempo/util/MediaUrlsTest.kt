package com.cappielloantonio.tempo.util

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bumptech.glide.load.Options
import com.cappielloantonio.tempo.glide.IPv6StringLoader
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Media addresses and what caches key them on (code health NET-5, GL-3). */
@RunWith(AndroidJUnit4::class)
class MediaUrlsTest {
    private lateinit var screens: Screens

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private val home = "http://192.168.1.2:4533/rest/getCoverArt?u=anna&s=salt1&t=tok1&v=1.15.0&c=Tempo&size=300&id=al-1&square=true"
    private val away = "https://music.example/rest/getCoverArt?u=anna&s=salt2&t=tok2&v=1.15.0&c=Tempo&size=300&id=al-1&square=true"

    @Test
    fun aCoverIsTheSameCoverOnEitherAddressAndWithAnySalt() {
        assertEquals(MediaUrls.cacheKey(home, "srv"), MediaUrls.cacheKey(away, "srv"))
        assertEquals("srv|getCoverArt|{id=al-1, size=300, square=true}", MediaUrls.cacheKey(away, "srv"))
    }

    @Test
    fun anotherSizeServerOrCoverIsAnotherKey() {
        assertNotEquals(MediaUrls.cacheKey(away, "srv"), MediaUrls.cacheKey(away.replace("size=300", "size=600"), "srv"))
        assertNotEquals(MediaUrls.cacheKey(away, "srv"), MediaUrls.cacheKey(away, "other"))
        assertNotEquals(MediaUrls.cacheKey(away, "srv"), MediaUrls.cacheKey(away.replace("al-1", "al-2"), "srv"))
    }

    @Test
    fun anAddressThatIsntTheServersKeysAsItself() {
        assertNull(MediaUrls.cacheKey("https://images.example/artist.jpg", "srv"))
        assertNull(MediaUrls.cacheKey("content://media/7", "srv"))
    }

    @Test
    fun glideCachesACoverUnderItsKeyNotItsAddress() {
        val loader = IPv6StringLoader()
        val atHome = loader.buildLoadData(home.replace("&square=true", ""), -1, -1, Options())!!.sourceKey
        val awayKey = loader.buildLoadData(away.replace("&square=true", ""), -1, -1, Options())!!.sourceKey

        assertEquals(atHome, awayKey)
    }

    @Test
    fun aCoverAddressStartsWithTheServerAndCredentials() {
        val cover = MediaUrls.cover("al-1", 600, true)

        assertEquals(true, cover.contains("/rest/getCoverArt?u="))
        assertEquals(true, cover.endsWith("&size=600&id=al-1&square=true"))
    }
}
