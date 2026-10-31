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
        assertEquals("flac", MusicUtil.audioFormatLabel("audio/flac"));
        assertEquals("opus", MusicUtil.audioFormatLabel("audio/opus"));
        assertEquals("vorbis", MusicUtil.audioFormatLabel("audio/vorbis"));
        assertEquals("aac", MusicUtil.audioFormatLabel("audio/mp4a-latm"));
        assertEquals("aac", MusicUtil.audioFormatLabel("audio/aac"));
        assertEquals("mp3", MusicUtil.audioFormatLabel("audio/mpeg"));
        assertEquals("alac", MusicUtil.audioFormatLabel("audio/alac"));
        assertEquals("ogg", MusicUtil.audioFormatLabel("audio/ogg"));
    }

    // eac3 must be matched before ac3, otherwise "audio/eac3" would fall through to "ac3".
    @Test
    public void audioFormatLabel_disambiguatesEac3FromAc3() {
        assertEquals("eac3", MusicUtil.audioFormatLabel("audio/eac3"));
        assertEquals("ac3", MusicUtil.audioFormatLabel("audio/ac3"));
    }

    @Test
    public void audioFormatLabel_treatsRawAndWavAsWav() {
        assertEquals("wav", MusicUtil.audioFormatLabel("audio/raw"));
        assertEquals("wav", MusicUtil.audioFormatLabel("audio/wav"));
    }

    @Test
    public void audioFormatLabel_isCaseInsensitive() {
        assertEquals("flac", MusicUtil.audioFormatLabel("AUDIO/FLAC"));
    }

    @Test
    public void audioFormatLabel_fallsBackToSubtypeForUnknownMime() {
        assertEquals("xyz", MusicUtil.audioFormatLabel("audio/xyz"));
    }

    @Test
    public void audioFormatLabel_returnsNullForNull() {
        assertNull(MusicUtil.audioFormatLabel(null));
    }

    @Test
    public void isTranscodedFormat_sameCodecIsNotTranscoded() {
        assertFalse(MusicUtil.isTranscodedFormat("flac", "flac"));
        assertFalse(MusicUtil.isTranscodedFormat("FLAC", "flac"));
    }

    @Test
    public void isTranscodedFormat_containerCodecIsNotTranscoded() {
        assertFalse(MusicUtil.isTranscodedFormat("aac", "m4a"));
        assertFalse(MusicUtil.isTranscodedFormat("alac", "m4a"));
        assertFalse(MusicUtil.isTranscodedFormat("vorbis", "ogg"));
        assertFalse(MusicUtil.isTranscodedFormat("opus", "oga"));
    }

    @Test
    public void isTranscodedFormat_differentCodecIsTranscoded() {
        assertTrue(MusicUtil.isTranscodedFormat("mp3", "flac"));
        assertTrue(MusicUtil.isTranscodedFormat("mp3", "m4a"));
        assertTrue(MusicUtil.isTranscodedFormat("opus", "flac"));
    }

    @Test
    public void isTranscodedFormat_missingSuffixIsNotTranscoded() {
        assertFalse(MusicUtil.isTranscodedFormat("flac", null));
        assertFalse(MusicUtil.isTranscodedFormat("flac", ""));
    }

    // B21: the quality badge (formatAudioQuality)

    @Test
    public void formatAudioQuality_losslessShowsDepthAndRate() {
        assertEquals("· 1411kbps · 16/44 flac", MusicUtil.formatAudioQuality(1411, 16, 44100, "flac"));
        assertEquals("· 4608kbps · 24/96 flac", MusicUtil.formatAudioQuality(4608, 24, 96000, "flac"));
    }

    @Test
    public void formatAudioQuality_sampleRateAloneInKhz() {
        assertEquals("· 320kbps · 44.1kHz mp3", MusicUtil.formatAudioQuality(320, null, 44100, "mp3"));
        assertEquals("· 320kbps · 48kHz mp3", MusicUtil.formatAudioQuality(320, 0, 48000, "mp3"));
    }

    @Test
    public void formatAudioQuality_leavesOutUnknownParts() {
        assertEquals("· 320kbps · mp3", MusicUtil.formatAudioQuality(320, null, null, "mp3"));
        assertEquals("· 320kbps · mp3", MusicUtil.formatAudioQuality(320, 0, 0, "mp3"));
        assertEquals("· 320kbps", MusicUtil.formatAudioQuality(320, null, null, null));
    }

    @Test
    public void formatAudioQuality_bitDepthWithoutSampleRate() {
        assertEquals("· 1411kbps · 16b flac", MusicUtil.formatAudioQuality(1411, 16, null, "flac"));
    }

    // A transcoded download with no bitrate ceiling has no bitrate, but its format is known
    @Test
    public void formatAudioQuality_formatWithoutBitrate() {
        assertEquals("· opus", MusicUtil.formatAudioQuality(null, null, null, "opus"));
        assertEquals("· opus", MusicUtil.formatAudioQuality(0, null, null, "opus"));
    }

    @Test
    public void formatAudioQuality_emptyWhenNothingKnown() {
        assertEquals("", MusicUtil.formatAudioQuality(null, 24, 96000, null));
        assertEquals("", MusicUtil.formatAudioQuality(null, null, null, ""));
    }

    @Test
    public void audioMimeTypeForFormat_mapsTranscodeFormats() {
        assertEquals("audio/opus", MusicUtil.audioMimeTypeForFormat("opus"));
        assertEquals("audio/mpeg", MusicUtil.audioMimeTypeForFormat("MP3"));
        assertEquals("audio/aac", MusicUtil.audioMimeTypeForFormat("aac"));
        assertEquals("audio/flac", MusicUtil.audioMimeTypeForFormat("flac"));
        assertNull(MusicUtil.audioMimeTypeForFormat("raw"));
        assertNull(MusicUtil.audioMimeTypeForFormat(null));
    }
}
