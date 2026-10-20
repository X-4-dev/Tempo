@file:SuppressLint("RestrictedApi")

package com.cappielloantonio.tempo.ui.player

import android.annotation.SuppressLint
import com.google.android.material.color.utilities.Contrast
import com.google.android.material.color.utilities.Hct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

/** The player's colours from the cover (UI refresh §4): readable on any cover, Indigo without one. */
class CoverTintTest {
    private fun tone(color: Int) = Hct.fromInt(color).tone

    private fun ratio(a: Int, b: Int) = Contrast.ratioOfTones(tone(a), tone(b))

    private val sources = mapOf(
        "yellow" to 0xFFFFD600.toInt(), "red" to 0xFFE53935.toInt(), "blue" to 0xFF1F4E86.toInt(),
        "orange" to 0xFFE59A2B.toInt(), "black" to 0xFF000000.toInt(), "white" to 0xFFFFFFFF.toInt(),
        "grey" to 0xFF808080.toInt(), "indigo" to CoverTint.FALLBACK,
    )

    @Test
    fun everyCoverReadsWell() {
        for ((name, source) in sources) for (dark in listOf(false, true)) {
            val c = CoverTint.colors(source, dark)
            val what = "$name, dark=$dark"
            assertTrue("$what ink on top", ratio(c.ink, c.top) >= 4.5)
            assertTrue("$what ink on bottom", ratio(c.ink, c.bottom) >= 4.5)
            assertTrue("$what secondary on top", ratio(c.inkSecondary, c.top) >= 4.5)
            assertTrue("$what secondary on bottom", ratio(c.inkSecondary, c.bottom) >= 4.5)
            assertTrue("$what play icon on its button", ratio(c.onButton, c.button) >= 4.5)
        }
    }

    // The played part of the seek bar (ink) stands out from the buffered part (track)
    @Test
    fun theSeekBarsPartsDiffer() {
        for (dark in listOf(false, true)) {
            val c = CoverTint.colors(0xFFE59A2B.toInt(), dark)
            assertTrue("dark=$dark", ratio(c.ink, c.track) >= 3.0)
        }
    }

    @Test
    fun theWashIsLightInLightModeAndDeepInDark() {
        val light = CoverTint.colors(0xFF1F4E86.toInt(), false)
        val dark = CoverTint.colors(0xFF1F4E86.toInt(), true)

        assertTrue(tone(light.top) > 85 && tone(light.bottom) > tone(light.top))
        assertTrue(tone(dark.top) < 35 && tone(dark.bottom) < tone(dark.top))
    }

    // The playing line was ink and the others inkSecondary, too close to tell apart (final review I-4)
    @Test
    fun thePlayingLyricLineStandsOut() {
        for ((name, source) in sources) for (dark in listOf(false, true)) {
            val c = CoverTint.colors(source, dark)
            assertTrue("$name, dark=$dark", ratio(c.ink, CoverTint.lyricShadow(c)) >= 3.0)
        }
    }

    @Test
    fun aGreyCoverFallsBackToIndigo() {
        assertEquals(CoverTint.FALLBACK, CoverTint.sourceColor(IntArray(64 * 64) { 0xFF808080.toInt() }))
    }

    @Test
    fun anOrangeCoverIsOrange() {
        val orange = 0xFFE59A2B.toInt()
        val pixels = IntArray(100) { if (it < 80) orange else 0xFF000000.toInt() }

        val hue = Hct.fromInt(CoverTint.sourceColor(pixels)).hue
        val expected = Hct.fromInt(orange).hue
        val distance = abs(hue - expected).let { min(it, 360 - it) }
        assertTrue("hue $hue vs $expected", distance <= 20)
    }
}
