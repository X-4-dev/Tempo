package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Test

/** The player's quiet line under the seek bar (UI refresh §4): format and quality. Speed is the button at the top again. */
class MediaInfoLineTest {
    @Test
    fun formatBitrateAndSampleRate() = assertEquals("MP3 · 320 kbps · 44.1 kHz", MediaInfoLine.text("mp3", null, 320, 0, 44100))

    @Test
    fun bitDepthWithoutBitrate() = assertEquals("FLAC · 16-bit · 48 kHz", MediaInfoLine.text("flac", null, 0, 16, 48000))

    @Test
    fun aTranscodeIsLabelled() = assertEquals("OPUS (Transcoding) · 128 kbps", MediaInfoLine.text("opus", "Transcoding", 128, 0, 0))

    @Test
    fun nothingKnownIsEmpty() = assertEquals("", MediaInfoLine.text(null, null, 0, 0, 0))
}
