package com.cappielloantonio.tempo.util.prefs

/** The starred-for-offline syncs and the local library's sync (code health ARCH-2). */
object SyncPrefs {
    private const val LIBRARY_SYNC_WAITING_SETTING = "library_sync_waiting_setting"
    private const val LIBRARY_SYNC_WAITING_KIND = "library_sync_waiting_kind"
    private const val LIBRARY_SYNC_WAITING_RESUME = "library_sync_waiting_resume"

    var isStarredArtistsSyncEnabled by booleanPref("sync_starred_artists_for_offline_use", false)
    var isStarredAlbumsSyncEnabled by booleanPref("sync_starred_albums_for_offline_use", false)
    var isStarredSyncEnabled by booleanPref("sync_starred_tracks_for_offline_use", false)

    /** Settings › Local library › "Sync on": "wifi_charging" (the default), "wifi" or "any". */
    val librarySyncNetwork by stringPref("library_sync_network", "wifi_charging")

    val librarySyncWaitingSetting by nullableStringPref(LIBRARY_SYNC_WAITING_SETTING)
    val librarySyncWaitingKind by stringPref(LIBRARY_SYNC_WAITING_KIND, "full")
    val librarySyncWaitingResume by booleanPref(LIBRARY_SYNC_WAITING_RESUME, false)

    /** What the last library sync was queued with, so "Sync now anyway" can queue the same again. */
    fun setLibrarySyncWaiting(setting: String, kind: String, resume: Boolean) {
        PrefStore.edit {
            putString(LIBRARY_SYNC_WAITING_SETTING, setting)
            putString(LIBRARY_SYNC_WAITING_KIND, kind)
            putBoolean(LIBRARY_SYNC_WAITING_RESUME, resume)
        }
    }
}
