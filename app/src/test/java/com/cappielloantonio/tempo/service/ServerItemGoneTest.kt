package com.cappielloantonio.tempo.service

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * A song the server no longer has (plan Task 4.8; emulator pass 2026-10-17): Navidrome answers its
 * stream with HTTP 200 and a Subsonic error 70 document (XML, as stream URLs carry no f=json), which
 * ExoPlayer failed to parse and stopped on. Now the stream fails as gone, and the player moves on.
 */
@RunWith(AndroidJUnit4::class)
class ServerItemGoneTest {
    private val spec = DataSpec(Uri.parse("https://music.example/rest/stream?id=gone"))

    /** An HTTP answer: its Content-Type and body, or an HTTP status that fails the open. */
    private class Answer(val contentType: String?, val body: ByteArray = ByteArray(0), val status: Int = 200) : HttpDataSource {
        private var position = 0
        var closed = false

        override fun open(dataSpec: DataSpec): Long {
            if (status != 200) throw HttpDataSource.InvalidResponseCodeException(status, null, null, emptyMap(), dataSpec, ByteArray(0))
            return body.size.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= body.size) return C.RESULT_END_OF_INPUT
            val n = minOf(length, body.size - position, 7) // a few bytes a read, as a socket gives them
            System.arraycopy(body, position, buffer, offset, n)
            position += n
            return n
        }

        override fun getResponseHeaders(): Map<String, List<String>> = contentType?.let { mapOf("Content-Type" to listOf(it)) } ?: emptyMap()
        override fun close() { closed = true }
        override fun getUri(): Uri? = null
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun setRequestProperty(name: String, value: String) = Unit
        override fun clearRequestProperty(name: String) = Unit
        override fun clearAllRequestProperties() = Unit
        override fun getResponseCode(): Int = status
    }

    private fun readAll(source: HttpDataSource): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16)
        while (true) {
            val n = source.read(buffer, 0, buffer.size)
            if (n == C.RESULT_END_OF_INPUT) return out.toByteArray()
            out.write(buffer, 0, n)
        }
    }

    private fun assertGone(answer: Answer) {
        try {
            ServerItemGone.DataSource(answer).open(spec)
            fail("expected the song to be gone")
        } catch (e: ServerItemGone.GoneException) {
            assertEquals(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, e.reason)
        }
    }

    // ---- The stream ----------------------------------------------------------------------------

    @Test
    fun navidromesDataNotFoundIsGone() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <subsonic-response xmlns="http://subsonic.org/restapi" status="failed" version="1.16.1" type="navidrome" serverVersion="0.53.3" openSubsonic="true"><error code="70" message="data not found"></error></subsonic-response>"""
        val answer = Answer("application/xml", xml.toByteArray())

        assertGone(answer)
        assertTrue("its connection is let go", answer.closed)
    }

    @Test
    fun theJsonFormIsGoneToo() {
        assertGone(Answer("application/json; charset=utf-8", """{"subsonic-response":{"status":"failed","error":{"code":70,"message":"data not found"}}}""".toByteArray()))
    }

    @Test
    fun aNotFoundStatusIsGone() {
        assertGone(Answer(null, status = 404))
    }

    @Test
    fun anotherHttpErrorStaysWhatItWas() {
        try {
            ServerItemGone.DataSource(Answer(null, status = 500)).open(spec)
            fail()
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            assertEquals(500, e.responseCode)
        }
    }

    @Test
    fun anotherSubsonicErrorIsReadAsItCame() {
        val xml = """<subsonic-response status="failed"><error code="40" message="Wrong username or password"/></subsonic-response>""".toByteArray()
        val source = ServerItemGone.DataSource(Answer("text/xml", xml))

        assertEquals(xml.size.toLong(), source.open(spec))
        assertArrayEquals(xml, readAll(source))
    }

    @Test
    fun audioPassesThroughUntouched() {
        val audio = ByteArray(1000) { (it * 31).toByte() }
        val source = ServerItemGone.DataSource(Answer("audio/flac", audio))

        assertEquals(1000L, source.open(spec))
        assertArrayEquals(audio, readAll(source))
    }

    @Test
    fun aRadiosXmlPlaylistIsNotADocumentToCheck() {
        val xspf = """<playlist xmlns="http://xspf.org/ns/0/"><error code="70"/></playlist>""".toByteArray()
        val source = ServerItemGone.DataSource(Answer("application/xspf+xml", xspf))

        assertEquals(xspf.size.toLong(), source.open(spec))
        assertArrayEquals(xspf, readAll(source))
    }

    // ---- The player ----------------------------------------------------------------------------

    private fun loadError(e: IOException) = LoadErrorHandlingPolicy.LoadErrorInfo(
        LoadEventInfo(0, spec, 0), MediaLoadData(C.DATA_TYPE_MEDIA), e, 1)

    // On the emulator the default policy asked three more times (4.5 s) before the player heard
    @Test
    fun aGoneSongIsNotAskedForAgain() {
        val policy = ServerItemGone.LoadErrorPolicy()

        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(loadError(ServerItemGone.GoneException(spec))))
        assertTrue("a network error is still retried", policy.getRetryDelayMsFor(loadError(IOException("reset"))) != C.TIME_UNSET)
    }

    private fun gone(): PlaybackException =
        ExoPlaybackException.createForSource(ServerItemGone.GoneException(spec), PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)

    @Test
    fun theNextSongPlaysAndThePlayerSaysWhy() {
        val player = mock(Player::class.java)
        `when`(player.hasNextMediaItem()).thenReturn(true)
        var said = 0
        val skipper = ServerItemGone.Skipper(player) { said++ }

        skipper.onPlayerError(gone())

        verify(player).seekToNextMediaItem()
        verify(player).prepare()
        assertEquals(1, said)
    }

    @Test
    fun theLastSongStopsButStillSaysWhy() {
        val player = mock(Player::class.java)
        `when`(player.hasNextMediaItem()).thenReturn(false)
        var said = 0

        ServerItemGone.Skipper(player) { said++ }.onPlayerError(gone())

        verify(player, never()).seekToNextMediaItem()
        assertEquals(1, said)
    }

    @Test
    fun otherErrorsAreLeftToTheirHandlers() {
        val player = mock(Player::class.java)
        var said = 0

        ServerItemGone.Skipper(player) { said++ }.onPlayerError(
            ExoPlaybackException.createForSource(IOException("reset"), PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))

        verify(player, never()).seekToNextMediaItem()
        assertFalse(said > 0)
    }
}
