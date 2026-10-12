package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamingCacheKeyFactoryTest {

    private fun stream(host: String, token: String, salt: String, extra: String = "") =
        "https://$host/rest/stream?u=test&s=$salt&t=$token&v=1.16.1&c=Tempo$extra&id=song42"

    @Test
    fun sameSongIsOneKeyAcrossTokensAndAddresses() {
        val local = StreamingCacheKeyFactory.keyFor(stream("192.168.1.5:4533", "aaa", "s1"), "srv")
        val public = StreamingCacheKeyFactory.keyFor(stream("my.music.com", "bbb", "s2"), "srv")

        assertEquals(local, public)
        assertEquals("srv|stream|song42|||", local)
    }

    @Test
    fun aDifferentTranscodeIsADifferentKey() {
        val raw = StreamingCacheKeyFactory.keyFor(stream("h", "t", "s", "&maxBitRate=0&format=raw"), "srv")
        val mp3 = StreamingCacheKeyFactory.keyFor(stream("h", "t", "s", "&maxBitRate=128&format=mp3"), "srv")

        assertNotEquals(raw, mp3)
        assertEquals("srv|stream|song42|128|mp3|", mp3)
    }

    @Test
    fun theOriginalFileIsNotTheDefaultTranscode() {
        assertNotEquals(
            StreamingCacheKeyFactory.keyFor("https://h/rest/stream?u=a&id=song42", "srv"),
            StreamingCacheKeyFactory.keyFor("https://h/rest/download?u=a&id=song42", "srv")
        )
    }

    @Test
    fun anotherServerIsAnotherKey() {
        assertNotEquals(
            StreamingCacheKeyFactory.keyFor(stream("h", "t", "s"), "one"),
            StreamingCacheKeyFactory.keyFor(stream("h", "t", "s"), "two")
        )
    }

    @Test
    fun encodedIdsAreDecoded() {
        assertEquals("srv|stream|a b|||", StreamingCacheKeyFactory.keyFor("https://h/rest/stream?id=a%20b", "srv"))
    }

    @Test
    fun urlsWithoutASongIdKeepTheirOwnKey() {
        assertNull(StreamingCacheKeyFactory.keyFor("https://h/radio/live.mp3", "srv"))
        assertNull(StreamingCacheKeyFactory.keyFor("file:///sdcard/song.flac?id=1", "srv"))
        assertNull(StreamingCacheKeyFactory.keyFor("not a url", "srv"))
    }

    @Test
    fun aKeyThatIsJustTheUrlIsReplacedByTheStableOne() {
        // The downloads cache layer in front stamps every request with the URL as its key
        val url = stream("h", "t", "s")
        assertEquals("srv|stream|song42|||", StreamingCacheKeyFactory.keyFor(url, url, "srv"))
        assertEquals("srv|stream|song42|||", StreamingCacheKeyFactory.keyFor(null, url, "srv"))
    }

    @Test
    fun aRealCustomKeyIsKept() {
        assertEquals("custom", StreamingCacheKeyFactory.keyFor("custom", stream("h", "t", "s"), "srv"))
    }
}
