package com.cappielloantonio.tempo

import android.content.Context
import androidx.preference.PreferenceFragmentCompat
import com.cappielloantonio.tempo.util.AppExecutors

/**
 * The release build's side of the debug build's DebugTools (code health LIB-X1): no debug rows,
 * and the measuring run's database removed if a debug build installed over left one (debug and
 * release share the application id).
 */
object DebugTools {
    private const val DEBUG_DATABASE = "library_debug.db"

    @JvmStatic
    fun onAppStart(context: Context) {
        val app = context.applicationContext
        AppExecutors.lowPriority().execute {
            if (app.getDatabasePath(DEBUG_DATABASE).exists()) app.deleteDatabase(DEBUG_DATABASE)
        }
    }

    @JvmStatic
    fun addSettingsRows(page: PreferenceFragmentCompat) {
    }
}
