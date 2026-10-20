package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Test

/** The player's quiet line under the seek bar (UI refresh §4): format, quality, and speed when not 1×. */
class MediaInfoLineTest {
    @Test
    fun formatBitrateAndSampleRate() = assertEquals("MP3 · 320 kbps · 44.1 kHz", MediaInfoLine.text("mp3", null, 320, 0, 44100, 1f))

    @Test
    fun bitDepthWithoutBitrate() = assertEquals("FLAC · 16-bit · 48 kHz", MediaInfoLine.text("flac", null, 0, 16, 48000, 1f))

    @Test
    fun aTranscodeIsLabelled() = assertEquals("OPUS (Transcoding) · 128 kbps", MediaInfoLine.text("opus", "Transcoding", 128, 0, 0, 1f))

    @Test
    fun speedShowsOnlyWhenNotNormal() = assertEquals("MP3 · 320 kbps · 1.25×", MediaInfoLine.text("mp3", null, 320, 0, 0, 1.25f))

    @Test
    fun aRoundSpeedHasNoTrailingZeros() = assertEquals("MP3 · 2×", MediaInfoLine.text("mp3", null, 0, 0, 0, 2f))

    @Test
    fun nothingKnownIsEmpty() = assertEquals("", MediaInfoLine.text(null, null, 0, 0, 0, 1f))
}
