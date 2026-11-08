package com.cappielloantonio.tempo.util

import android.os.Handler
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.Modifier

/**
 * libs/lib-decoder-ffmpeg-release.aar is prebuilt against an older Media3, which loads its renderer
 * by reflection: a Media3 upgrade that changed what it relies on would fail only on a phone playing
 * a format that needs it (arm64 only, so the x86_64 emulator can't reach it either).
 */
@RunWith(AndroidJUnit4::class)
class FfmpegExtensionLinksTest {
    private fun unimplemented(name: String): List<String> =
        Class.forName(name).methods.filter { Modifier.isAbstract(it.modifiers) }.map { it.name }

    @Test
    fun theRendererMedia3LooksForStillExists() {
        Class.forName("androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer")
            .getConstructor(Handler::class.java, AudioRendererEventListener::class.java, AudioSink::class.java)
    }

    @Test
    fun nothingTheNewMedia3AddedIsLeftUnimplemented() {
        assertEquals(emptyList<String>(), unimplemented("androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer"))
        assertEquals(emptyList<String>(), unimplemented("androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder"))
    }
}
