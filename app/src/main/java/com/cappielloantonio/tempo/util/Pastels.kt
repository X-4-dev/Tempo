package com.cappielloantonio.tempo.util

import android.content.Context
import androidx.core.content.ContextCompat
import com.cappielloantonio.tempo.R
import java.util.Locale

/** The pastel set (UI refresh §2): a name always gets the same one, picked by a hash of the lower-cased name. */
object Pastels {
    private val COLORS = intArrayOf(R.color.pastel_1, R.color.pastel_2, R.color.pastel_3, R.color.pastel_4, R.color.pastel_5, R.color.pastel_6)

    @JvmStatic
    fun index(name: String?): Int =
        if (name == null) 0 else Math.floorMod(name.lowercase(Locale.ROOT).hashCode(), COLORS.size)

    @JvmStatic
    fun background(context: Context, name: String?): Int = ContextCompat.getColor(context, COLORS[index(name)])

    @JvmStatic
    fun ink(context: Context): Int = ContextCompat.getColor(context, R.color.pastel_ink)
}
