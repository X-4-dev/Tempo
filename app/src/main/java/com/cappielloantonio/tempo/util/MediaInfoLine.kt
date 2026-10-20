package com.cappielloantonio.tempo.util

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * The player's quiet line under the seek bar (UI refresh §4), e.g. "MP3 · 320 kbps · 44.1 kHz":
 * the format (with the transcode label when the server transcoded), what is known of its quality,
 * and the speed when it isn't 1×. Unknown parts (zero) are left out.
 */
object MediaInfoLine {
    private fun number(value: Double, pattern: String) = DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.ROOT)).format(value)

    @JvmStatic
    fun text(format: String?, transcodedLabel: String?, bitrateKbps: Int, bitDepth: Int, samplingRateHz: Int, speed: Float): String {
        val parts = mutableListOf<String>()
        if (!format.isNullOrBlank()) {
            val name = format.uppercase(Locale.ROOT)
            parts += if (transcodedLabel != null) "$name ($transcodedLabel)" else name
        }
        if (bitrateKbps > 0) parts += "$bitrateKbps kbps"
        if (bitDepth > 0) parts += "$bitDepth-bit"
        if (samplingRateHz > 0) parts += number(samplingRateHz / 1000.0, "0.#") + " kHz"
        if (speed != 1f) parts += number(speed.toDouble(), "0.##") + "×"
        return parts.joinToString(" · ")
    }
}
