package com.cappielloantonio.tempo.util

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.cappielloantonio.tempo.R
import com.google.android.material.color.MaterialColors
import java.util.Locale

/** The pastel set (UI refresh §2): a name always gets the same one, picked by a hash of the lower-cased name. */
object Pastels {
    private val COLORS = intArrayOf(R.color.pastel_1, R.color.pastel_2, R.color.pastel_3, R.color.pastel_4, R.color.pastel_5, R.color.pastel_6)

    /** How much of its pastel a tile shows over the shared core colour */
    private const val TILE_HINT = 0.25f

    @JvmStatic
    fun index(name: String?): Int =
        if (name == null) 0 else Math.floorMod(name.lowercase(Locale.ROOT).hashCode(), COLORS.size)

    @JvmStatic
    fun background(context: Context, name: String?): Int = ContextCompat.getColor(context, COLORS[index(name)])

    /**
     * A genre or decade tile: every tile shares the theme's high container colour, and its own pastel is only
     * a hint over it, so the tiles stay calm and still tell apart (tonal surfaces, 2026-10-20).
     */
    @JvmStatic
    fun tile(context: Context, name: String?): Int {
        val core = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0)
        return ColorUtils.blendARGB(core, background(context, name), TILE_HINT)
    }

    @JvmStatic
    fun ink(context: Context): Int = ContextCompat.getColor(context, R.color.pastel_ink)
}
