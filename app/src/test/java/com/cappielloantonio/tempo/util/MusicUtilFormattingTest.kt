package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import java.util.Locale

class MusicUtilFormattingTest {
    private lateinit var locale: Locale

    @Before
    fun setUp() {
        locale = Locale.getDefault()
        Locale.setDefault(Locale.ROOT)
    }

    @After
    fun tearDown() {
        Locale.setDefault(locale)
    }

    @Test
    fun mediaUrlsCarryTheCredentialsInOrder() {
        val params = linkedMapOf("c" to "Tempo", "v" to "1.16.1", "t" to "tok", "s" to "salt", "u" to "me")

        assertEquals(
            "https://music.example/rest/stream?u=me&s=salt&t=tok&v=1.16.1&c=Tempo",
            MusicUtil.authenticatedUrl("https://music.example/rest/", "stream", params)
        )
    }

    @Test
    fun onlyTheUserNameIsEncoded() {
        val params = mapOf("u" to "a b&c", "p" to "enc:7061")

        assertEquals("http://host/rest/download?u=a+b%26c&p=enc:7061", MusicUtil.authenticatedUrl("http://host/rest/", "download", params))
    }

    @Test
    fun missingCredentialsAreLeftOut() {
        val params = mapOf("u" to null, "v" to "1.16.1")

        assertEquals("http://host/rest/stream&v=1.16.1", MusicUtil.authenticatedUrl("http://host/rest/", "stream", params))
    }

    @Test
    fun durationsInSecondsOrMilliseconds() {
        assertEquals("0:00", MusicUtil.getReadableDurationString(null as Long?, false))
        assertEquals("3:05", MusicUtil.getReadableDurationString(185L, false))
        assertEquals("3:05", MusicUtil.getReadableDurationString(185_000L, true))
        assertEquals("1:01:01", MusicUtil.getReadableDurationString(3661, false))
        assertEquals("0:00", MusicUtil.getReadableDurationString(null as Int?, true))
    }

    @Test
    fun podcastDurationsInMinutesOrHours() {
        assertEquals("1 min", MusicUtil.getReadablePodcastDurationString(119))
        assertEquals("2 h 05 min", MusicUtil.getReadablePodcastDurationString(7_500))
    }

    @Test
    fun byteCountsInBinaryUnits() {
        assertEquals("512 B", MusicUtil.getReadableByteCount(512))
        assertEquals("1.5 KiB", MusicUtil.getReadableByteCount(1_536))
        assertEquals("3.0 MiB", MusicUtil.getReadableByteCount(3L * 1024 * 1024))
        assertEquals("-2.0 KiB", MusicUtil.getReadableByteCount(-2_048))
    }

    @Test
    fun aPasswordIsHexEncoded() {
        assertEquals("enc:616263", MusicUtil.passwordHexEncoding("abc"))
    }

    @Test
    fun lyricsEntitiesAreDecoded() {
        assertEquals("\"a\" 'b'\n", MusicUtil.getReadableLyrics("&#34;a&#34; &#39;b&#39;&#xA;"))
        assertEquals("", MusicUtil.getReadableLyrics(null))
    }

    @Test
    fun aShortListIsPlayedWhole() {
        val songs = (1..10).map { Child(id = "$it") }

        assertSame(songs, MusicUtil.limitPlayableMedia(songs, 5))
        assertEquals(5, MusicUtil.getPlayableMediaPosition(songs, 5))
    }

    @Test
    fun aLongListIsCutAroundTheTappedSong() {
        val songs = (0 until 300).map { Child(id = "$it") }

        // 15 before the tapped song, 100 in all
        val limited = MusicUtil.limitPlayableMedia(songs, 200)
        assertEquals(100, limited.size)
        assertEquals("185", limited.first().id)
        assertEquals(15, MusicUtil.getPlayableMediaPosition(songs, 200))

        // Near the start there is nothing to cut before it
        assertEquals("0", MusicUtil.limitPlayableMedia(songs, 3).first().id)
        assertEquals(3, MusicUtil.getPlayableMediaPosition(songs, 3))

        // Near the end the window stops at the last song
        assertEquals(16, MusicUtil.limitPlayableMedia(songs, 299).size)
    }
}
