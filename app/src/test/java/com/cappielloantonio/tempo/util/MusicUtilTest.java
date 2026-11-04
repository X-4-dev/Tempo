package com.cappielloantonio.tempo.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class MusicUtilTest {

    @Test
    public void audioFormatLabel_mapsKnownMimeTypes() {
        assertEquals("flac", StreamPolicy.audioFormatLabel("audio/flac"));
        assertEquals("opus", StreamPolicy.audioFormatLabel("audio/opus"));
        assertEquals("vorbis", StreamPolicy.audioFormatLabel("audio/vorbis"));
        assertEquals("aac", StreamPolicy.audioFormatLabel("audio/mp4a-latm"));
        assertEquals("aac", StreamPolicy.audioFormatLabel("audio/aac"));
        assertEquals("mp3", StreamPolicy.audioFormatLabel("audio/mpeg"));
        assertEquals("alac", StreamPolicy.audioFormatLabel("audio/alac"));
        assertEquals("ogg", StreamPolicy.audioFormatLabel("audio/ogg"));
    }

    // eac3 must be matched before ac3, otherwise "audio/eac3" would fall through to "ac3".
    @Test
    public void audioFormatLabel_disambiguatesEac3FromAc3() {
        assertEquals("eac3", StreamPolicy.audioFormatLabel("audio/eac3"));
        assertEquals("ac3", StreamPolicy.audioFormatLabel("audio/ac3"));
    }

    @Test
    public void audioFormatLabel_treatsRawAndWavAsWav() {
        assertEquals("wav", StreamPolicy.audioFormatLabel("audio/raw"));
        assertEquals("wav", StreamPolicy.audioFormatLabel("audio/wav"));
    }

    @Test
    public void audioFormatLabel_isCaseInsensitive() {
        assertEquals("flac", StreamPolicy.audioFormatLabel("AUDIO/FLAC"));
    }

    @Test
    public void audioFormatLabel_fallsBackToSubtypeForUnknownMime() {
        assertEquals("xyz", StreamPolicy.audioFormatLabel("audio/xyz"));
    }

    @Test
    public void audioFormatLabel_returnsNullForNull() {
        assertNull(StreamPolicy.audioFormatLabel(null));
    }

    @Test
    public void isTranscodedFormat_sameCodecIsNotTranscoded() {
        assertFalse(StreamPolicy.isTranscodedFormat("flac", "flac"));
        assertFalse(StreamPolicy.isTranscodedFormat("FLAC", "flac"));
    }

    @Test
    public void isTranscodedFormat_containerCodecIsNotTranscoded() {
        assertFalse(StreamPolicy.isTranscodedFormat("aac", "m4a"));
        assertFalse(StreamPolicy.isTranscodedFormat("alac", "m4a"));
        assertFalse(StreamPolicy.isTranscodedFormat("vorbis", "ogg"));
        assertFalse(StreamPolicy.isTranscodedFormat("opus", "oga"));
    }

    @Test
    public void isTranscodedFormat_differentCodecIsTranscoded() {
        assertTrue(StreamPolicy.isTranscodedFormat("mp3", "flac"));
        assertTrue(StreamPolicy.isTranscodedFormat("mp3", "m4a"));
        assertTrue(StreamPolicy.isTranscodedFormat("opus", "flac"));
    }

    @Test
    public void isTranscodedFormat_missingSuffixIsNotTranscoded() {
        assertFalse(StreamPolicy.isTranscodedFormat("flac", null));
        assertFalse(StreamPolicy.isTranscodedFormat("flac", ""));
    }

    // B21: the quality badge (formatAudioQuality)

    @Test
    public void formatAudioQuality_losslessShowsDepthAndRate() {
        assertEquals("· 1411kbps · 16/44 flac", MediaText.formatAudioQuality(1411, 16, 44100, "flac"));
        assertEquals("· 4608kbps · 24/96 flac", MediaText.formatAudioQuality(4608, 24, 96000, "flac"));
    }

    @Test
    public void formatAudioQuality_sampleRateAloneInKhz() {
        assertEquals("· 320kbps · 44.1kHz mp3", MediaText.formatAudioQuality(320, null, 44100, "mp3"));
        assertEquals("· 320kbps · 48kHz mp3", MediaText.formatAudioQuality(320, 0, 48000, "mp3"));
    }

    @Test
    public void formatAudioQuality_leavesOutUnknownParts() {
        assertEquals("· 320kbps · mp3", MediaText.formatAudioQuality(320, null, null, "mp3"));
        assertEquals("· 320kbps · mp3", MediaText.formatAudioQuality(320, 0, 0, "mp3"));
        assertEquals("· 320kbps", MediaText.formatAudioQuality(320, null, null, null));
    }

    @Test
    public void formatAudioQuality_bitDepthWithoutSampleRate() {
        assertEquals("· 1411kbps · 16b flac", MediaText.formatAudioQuality(1411, 16, null, "flac"));
    }

    // A transcoded download with no bitrate ceiling has no bitrate, but its format is known
    @Test
    public void formatAudioQuality_formatWithoutBitrate() {
        assertEquals("· opus", MediaText.formatAudioQuality(null, null, null, "opus"));
        assertEquals("· opus", MediaText.formatAudioQuality(0, null, null, "opus"));
    }

    @Test
    public void formatAudioQuality_emptyWhenNothingKnown() {
        assertEquals("", MediaText.formatAudioQuality(null, 24, 96000, null));
        assertEquals("", MediaText.formatAudioQuality(null, null, null, ""));
    }

    @Test
    public void audioMimeTypeForFormat_mapsTranscodeFormats() {
        assertEquals("audio/opus", StreamPolicy.audioMimeTypeForFormat("opus"));
        assertEquals("audio/mpeg", StreamPolicy.audioMimeTypeForFormat("MP3"));
        assertEquals("audio/aac", StreamPolicy.audioMimeTypeForFormat("aac"));
        assertEquals("audio/flac", StreamPolicy.audioMimeTypeForFormat("flac"));
        assertNull(StreamPolicy.audioMimeTypeForFormat("raw"));
        assertNull(StreamPolicy.audioMimeTypeForFormat(null));
    }
}
