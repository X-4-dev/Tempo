@file:SuppressLint("RestrictedApi") // Material's colour utilities are library-internal

package com.cappielloantonio.tempo.ui.player

import android.annotation.SuppressLint
import com.google.android.material.color.utilities.Hct
import com.google.android.material.color.utilities.QuantizerCelebi
import com.google.android.material.color.utilities.Score
import com.google.android.material.color.utilities.TonalPalette
import kotlin.math.min

/** The tinted player's colours (UI refresh §4): a vertical wash from [top] to [bottom], and what sits on it. */
data class PlayerColors(
    val top: Int,
    val bottom: Int,
    val ink: Int,
    val inkSecondary: Int,
    val track: Int,
    val button: Int,
    val onButton: Int,
)

/**
 * The player's colours from the current cover: a source colour scored from the cover's pixels, then
 * fixed tones of its hue with capped chroma, so text reads at 4.5:1 or better on any cover. A soft
 * wash in light mode, a deep tint in dark mode.
 */
object CoverTint {
    /** Indigo, the signature colour, for no cover or a cover without a usable colour (greys). */
    @JvmField
    val FALLBACK: Int = 0xFF4554A8.toInt()

    /** The cover's most suitable colour, or [FALLBACK] when it has none (greyscale, too dull). */
    @JvmStatic
    fun sourceColor(pixels: IntArray): Int = Score.score(QuantizerCelebi.quantize(pixels, 128), 1, FALLBACK)[0]

    /**
     * The synced lyrics' other lines: the ink 60% of the way into the wash, so the playing line
     * (in ink) stands well apart from them.
     */
    @JvmStatic
    fun lyricShadow(c: PlayerColors): Int {
        fun mix(shift: Int) = ((c.ink shr shift and 0xFF) * 0.4 + (c.top shr shift and 0xFF) * 0.6).toInt() shl shift
        return (0xFF shl 24) or mix(16) or mix(8) or mix(0)
    }

    @JvmStatic
    fun colors(source: Int, dark: Boolean): PlayerColors {
        val hct = Hct.fromInt(source)
        fun tone(tone: Int, maxChroma: Double) = TonalPalette.fromHueAndChroma(hct.hue, min(hct.chroma, maxChroma)).tone(tone)

        return if (dark) PlayerColors(
            top = tone(30, 24.0),
            bottom = tone(8, 12.0),
            ink = tone(95, 8.0),
            inkSecondary = tone(80, 12.0),
            track = tone(45, 16.0),
            button = tone(90, 24.0),
            onButton = tone(10, 24.0),
        ) else PlayerColors(
            top = tone(90, 16.0),
            bottom = tone(98, 6.0),
            ink = tone(10, 8.0),
            inkSecondary = tone(30, 12.0),
            track = tone(80, 16.0),
            button = tone(35, 48.0),
            onButton = tone(100, 0.0),
        )
    }
}
