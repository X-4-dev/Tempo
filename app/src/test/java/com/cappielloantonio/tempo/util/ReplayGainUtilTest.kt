package com.cappielloantonio.tempo.util

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.testing.FakePreferences
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import kotlin.math.pow

/** The volume ReplayGain sets, by mode, from ID3 TXXX tags (as an MP3 carries them). */
class ReplayGainUtilTest {
    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private val player = mock(ExoPlayer::class.java)

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
    }

    @After
    fun tearDown() {
        app.close()
    }

    private fun mode(mode: String) = store.edit().putString("replay_gain_mode", mode).apply()

    private fun tag(name: String, value: String) = TextInformationFrame("TXXX", name, listOf(value))

    private fun tracks(vararg tags: TextInformationFrame): Tracks {
        val format = Format.Builder().setSampleMimeType("audio/mpeg").setMetadata(Metadata(*tags)).build()
        val group = Tracks.Group(TrackGroup(format), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true))
        return Tracks(listOf(group))
    }

    private fun item(album: String) =
        MediaItem.Builder().setMediaId(album).setMediaMetadata(MediaMetadata.Builder().setAlbumTitle(album).build()).build()

    private fun volumeFor(db: Float) = 10.0.pow(db / 20.0).toFloat()

    private fun volumeSet(): Float {
        val volume = ArgumentCaptor.forClass(Float::class.java)
        verify(player).volume = volume.capture()
        return volume.value
    }

    private fun assertVolume(db: Float) {
        org.junit.Assert.assertEquals(volumeFor(db), volumeSet(), 0.0001f)
    }

    @Test
    fun offByDefault() {
        ReplayGainUtil.setReplayGain(player, tracks(tag("REPLAYGAIN_TRACK_GAIN", "-6.00 dB")))

        assertVolume(0f)
    }

    @Test
    fun trackModeUsesTheTrackGain() {
        mode("track")

        ReplayGainUtil.setReplayGain(player, tracks(tag("REPLAYGAIN_TRACK_GAIN", "-6.00 dB"), tag("REPLAYGAIN_ALBUM_GAIN", "-3.00 dB")))

        assertVolume(-6f)
    }

    @Test
    fun albumModeUsesTheAlbumGain() {
        mode("album")

        ReplayGainUtil.setReplayGain(player, tracks(tag("REPLAYGAIN_TRACK_GAIN", "-6.00 dB"), tag("REPLAYGAIN_ALBUM_GAIN", "-3.00 dB")))

        assertVolume(-3f)
    }

    @Test
    fun albumModeWithoutAnAlbumGainLeavesTheVolume() {
        mode("album")

        ReplayGainUtil.setReplayGain(player, tracks(tag("REPLAYGAIN_TRACK_GAIN", "-6.00 dB")))

        assertVolume(0f)
    }

    @Test
    fun aSongWithoutTagsPlaysAtFullVolume() {
        mode("track")

        ReplayGainUtil.setReplayGain(player, tracks())

        assertVolume(0f)
    }

    @Test
    fun autoModeUsesTheAlbumGainWithinAnAlbum() {
        mode("auto")
        `when`(player.currentMediaItemIndex).thenReturn(1)
        `when`(player.currentMediaItem).thenReturn(item("Album"))
        `when`(player.getMediaItemAt(0)).thenReturn(item("Album"))

        ReplayGainUtil.setReplayGain(player, tracks(tag("REPLAYGAIN_TRACK_GAIN", "-6.00 dB"), tag("REPLAYGAIN_ALBUM_GAIN", "-3.00 dB")))

        assertVolume(-3f)
    }

    @Test
    fun autoModeUsesTheTrackGainAcrossAlbums() {
        mode("auto")
        `when`(player.currentMediaItemIndex).thenReturn(1)
        `when`(player.currentMediaItem).thenReturn(item("Album"))
        `when`(player.getMediaItemAt(0)).thenReturn(item("Other album"))

        ReplayGainUtil.setReplayGain(player, tracks(tag("REPLAYGAIN_TRACK_GAIN", "-6.00 dB"), tag("REPLAYGAIN_ALBUM_GAIN", "-3.00 dB")))

        assertVolume(-6f)
    }

    @Test
    fun anUnknownModeLeavesTheVolume() {
        mode("loudest")

        ReplayGainUtil.setReplayGain(player, tracks(tag("REPLAYGAIN_TRACK_GAIN", "-6.00 dB")))

        assertVolume(0f)
    }
}
