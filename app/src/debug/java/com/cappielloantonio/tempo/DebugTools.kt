package com.cappielloantonio.tempo

import android.content.Context
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceGroup
import com.cappielloantonio.tempo.library.sync.DebugSync
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * What only a debug build has (code health LIB-X1): the library sync prototype's measuring run
 * ([DebugSync]) on Settings › About. The release build's DebugTools has none of it, and clears
 * the run's database if a debug build left one.
 */
object DebugTools {
    private const val KEY = "library_debug_full_scan"

    @JvmStatic
    fun onAppStart(context: Context) {
    }

    /** Adds the measuring run's row under About's version, when [page] shows About. */
    @JvmStatic
    fun addSettingsRows(page: PreferenceFragmentCompat) {
        val screen = page.preferenceScreen ?: return
        val about: PreferenceGroup = if (screen.key == "settings_about") screen else page.findPreference("settings_about") ?: return
        if (about.findPreference<Preference>(KEY) != null) return
        val version = about.findPreference<Preference>("version") ?: return

        // Right under the version, as the hidden row sat in the screen's XML
        for (i in 0 until about.preferenceCount) {
            val row = about.getPreference(i)
            if (row.order > version.order) row.order = row.order + 1
        }
        val row = Preference(page.requireContext()).apply {
            key = KEY
            title = "Debug: library Full Scan"
            summary = "Measure a Full Scan into library_debug.db (tag LibraryProto)"
            order = version.order + 1
            isIconSpaceReserved = version.isIconSpaceReserved
        }
        row.setOnPreferenceClickListener {
            MaterialAlertDialogBuilder(page.requireContext())
                .setTitle("Library Full Scan")
                .setItems(arrayOf("First 100,000 songs", "All songs", "Resume the last run")) { _, which ->
                    DebugSync.runFullScan(page.requireContext(), if (which == 0) 100_000 else null, which == 2) { message ->
                        // Off the main thread; the page may be gone by then
                        page.activity?.runOnUiThread {
                            if (page.view != null) row.summary = message
                        }
                    }
                }
                .show()
            true
        }
        about.addPreference(row)
    }
}
