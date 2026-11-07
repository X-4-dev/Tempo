package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension
import com.cappielloantonio.tempo.testing.FakePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mockStatic
import java.util.stream.Collectors

class UtilTest {
    @Test
    fun credentialsAreMaskedInLoggedUrls() {
        assertEquals(
            // NET-9: the user name too
            "https://h/rest/stream?u=***&p=***&s=***&t=***&v=1.16.1&id=7",
            Util.redactCredentials("https://h/rest/stream?u=me&p=enc:7061&s=salt&t=token&v=1.16.1&id=7")
        )
        assertNull(Util.redactCredentials(null))
        // Parameters merely ending in p, s or t are not credentials
        assertEquals("?sp=1&bitrate=3", Util.redactCredentials("?sp=1&bitrate=3"))
    }

    @Test
    fun snakeCaseBecomesPascalCase() {
        assertEquals("EnglishUnitedStates", Util.toPascalCase("english_united_states"))
        assertEquals("Italiano", Util.toPascalCase("italiano"))
        assertEquals("", Util.toPascalCase(""))
        assertNull(Util.toPascalCase(null))
    }

    @Test
    fun distinctByKeyKeepsTheFirstOfEachKey() {
        val words = listOf("apple", "avocado", "banana", "blueberry", "cherry")

        val firstOfEachLetter = words.stream().filter(Util.distinctByKey<String> { it[0] }).collect(Collectors.toList())

        assertEquals(listOf("apple", "banana", "cherry"), firstOfEachLetter)
    }

    @Test
    fun urlEncoding() {
        assertEquals("a+b%26c%3D", Util.encode("a b&c="))
    }

    @Test
    fun anExtensionIsAvailableOnlyOnAnOpenSubsonicServerThatListsIt() {
        mockStatic(App::class.java).use { app ->
            FakePreferences.installOn(app)

            assertFalse(OpenSubsonicExtensionsUtil.isSongLyricsExtensionAvailable())

            Preferences.setOpenSubsonicExtensions(listOf(
                OpenSubsonicExtension().apply { name = "songLyrics" },
                OpenSubsonicExtension().apply { name = "formPost" }
            ))
            assertFalse(OpenSubsonicExtensionsUtil.isSongLyricsExtensionAvailable())

            Preferences.setOpenSubsonic(true)
            assertTrue(OpenSubsonicExtensionsUtil.isSongLyricsExtensionAvailable())
            assertTrue(OpenSubsonicExtensionsUtil.isFormPostExtensionAvailable())
            assertFalse(OpenSubsonicExtensionsUtil.isTranscodeOffsetExtensionAvailable())
        }
    }
}
