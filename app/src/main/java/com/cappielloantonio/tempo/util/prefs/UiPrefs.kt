package com.cappielloantonio.tempo.util.prefs

import com.cappielloantonio.tempo.model.HomeSector

/** What the screens show and remember (code health ARCH-2). */
object UiPrefs {
    private const val SEARCH_RECENTS = "search_recents"
    private const val SEARCH_RECENTS_ADOPTED = "search_recents_adopted"
    private const val SECTION_ROWS = "section_rows_"
    private const val ROUNDED_CORNER = "rounded_corner"
    private const val ROUNDED_CORNER_SIZE = "rounded_corner_size"

    /** The search's recent items as JSON (search.RecentItems), this account's; null before the first. */
    var searchRecents: String?
        get() {
            // The one list from before they were per account goes to the first account to read it
            PrefStore.prefs.getString(SEARCH_RECENTS, null)?.let { old ->
                PrefStore.edit { remove(SEARCH_RECENTS); putBoolean(SEARCH_RECENTS_ADOPTED, true); putString(searchRecentsKey(), old) }
            }
            return PrefStore.prefs.getString(searchRecentsKey(), null)
        }
        set(json) = PrefStore.edit { putString(searchRecentsKey(), json) }

    /**
     * Whether the old recent_search table may become this account's list: once, for whoever comes
     * first. The table has no account, so a second one would be shown another's searches.
     */
    fun mayAdoptOldSearches(): Boolean {
        if (PrefStore.prefs.getBoolean(SEARCH_RECENTS_ADOPTED, false)) return false
        PrefStore.edit { putBoolean(SEARCH_RECENTS_ADOPTED, true) }
        return true
    }

    // Each login its own: one list showed an account what another had searched for
    private fun searchRecentsKey(): String = "${SEARCH_RECENTS}_${ServerPrefs.serverId}_${ServerPrefs.user}"

    var askForOptimization by booleanPref("battery_optimization", true)
    val isCornerRoundingEnabled by booleanPref(ROUNDED_CORNER, false)
    val roundedCornerSize by intText(ROUNDED_CORNER_SIZE, 12)
    val isMusicDirectorySectionVisible by booleanPref("music_directory_section_visibility", true)
    val isDisplayAlwaysOn by booleanPref("always_on_display", false)
    val showAudioQuality by booleanPref("audio_quality_per_item", false)
    val showItemRating by booleanPref("rating_per_item", false)
    val isSharingEnabled by booleanPref("share", false)

    /** Off (the default): songs already in a playlist are skipped when adding to it. */
    val allowPlaylistDuplicates by booleanPref("allow_playlist_duplicates", false)
    val homeSectorList by nullableStringPref("home_sector_list")
    val librarySectorList by nullableStringPref("library_sector_list")

    // Settings › Appearance › Cover corners: square (null), or rounded at this size
    fun setCoverCorners(size: Int?) {
        PrefStore.edit {
            putBoolean(ROUNDED_CORNER, size != null)
            if (size != null) putString(ROUNDED_CORNER_SIZE, size.toString())
        }
    }

    fun setHomeSectorList(sectors: List<HomeSector>?) {
        PrefStore.edit { putString("home_sector_list", PrefStore.gson.toJson(sectors)) }
    }

    fun setLibrarySectorList(sectors: List<HomeSector>?) {
        PrefStore.edit { putString("library_sector_list", PrefStore.gson.toJson(sectors)) }
    }

    /**
     * The rows a Home or Library section showed last time (0: it was empty), so its outline is
     * drawn at that size before its content arrives; [ifUnknown] before it has ever loaded.
     */
    fun sectionRows(section: String, ifUnknown: Int): Int = PrefStore.prefs.getInt(SECTION_ROWS + section, ifUnknown)

    fun setSectionRows(section: String, rows: Int) {
        PrefStore.edit { putInt(SECTION_ROWS + section, rows) }
    }
}
