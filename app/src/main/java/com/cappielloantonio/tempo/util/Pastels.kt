package com.cappielloantonio.tempo.util

import android.content.Context
import androidx.core.content.ContextCompat
import com.cappielloantonio.tempo.R
import com.google.android.material.color.MaterialColors
import java.util.Locale

/** The pastel set (UI refresh §2): a name always gets the same one, picked by a hash of the lower-cased name. */
object Pastels {
    private val COLORS = intArrayOf(R.color.pastel_1, R.color.pastel_2, R.color.pastel_3, R.color.pastel_4, R.color.pastel_5, R.color.pastel_6)
    private val ACCENTS = intArrayOf(R.color.pastel_accent_1, R.color.pastel_accent_2, R.color.pastel_accent_3,
        R.color.pastel_accent_4, R.color.pastel_accent_5, R.color.pastel_accent_6)

    @JvmStatic
    fun index(name: String?): Int =
        if (name == null) 0 else Math.floorMod(name.lowercase(Locale.ROOT).hashCode(), COLORS.size)

    @JvmStatic
    fun background(context: Context, name: String?): Int = ContextCompat.getColor(context, COLORS[index(name)])

    /**
     * A genre or decade tile: every tile is the theme's high container colour, one step up from the section
     * panel it sits on. Only the bar on its left ([accent]) tells them apart (owner, 2026-10-22: the hint of
     * pastel over the whole tile was too soft to read as a highlight).
     */
    @JvmStatic
    fun tile(context: Context): Int =
        MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0)

    /** The bar on a genre or decade tile: [background]'s colour at full strength. */
    @JvmStatic
    fun accent(context: Context, name: String?): Int = ContextCompat.getColor(context, ACCENTS[index(name)])

    @JvmStatic
    fun ink(context: Context): Int = ContextCompat.getColor(context, R.color.pastel_ink)
}
