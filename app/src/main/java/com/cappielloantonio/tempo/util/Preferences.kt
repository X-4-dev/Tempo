package com.cappielloantonio.tempo.util

import android.util.Log
import androidx.media3.common.Player
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.model.HomeSector
import com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension
import com.google.gson.Gson


object Preferences {
    const val THEME = "theme"
    private const val SERVER = "server"
    private const val SEARCH_RECENTS = "search_recents"
    private const val SECTION_ROWS = "section_rows_"
    private const val USER = "user"
    private const val PASSWORD = "password"
    private const val TOKEN = "token"
    private const val SALT = "salt"
    private const val LOW_SECURITY = "low_security"
    private const val BATTERY_OPTIMIZATION = "battery_optimization"
    private const val SERVER_ID = "server_id"
    private const val OPEN_SUBSONIC = "open_subsonic"
    private const val OPEN_SUBSONIC_EXTENSIONS = "open_subsonic_extensions"
    private const val LOCAL_ADDRESS = "local_address"
    private const val IN_USE_SERVER_ADDRESS = "in_use_server_address"
    private const val NEXT_SERVER_SWITCH = "next_server_switch"
    private const val PLAYBACK_SPEED = "playback_speed"
    private const val PLAYBACK_SPEED_PITCH = "playback_speed_pitch"
    private const val PLAYBACK_SPEED_MANUAL_PITCH = "playback_speed_manual_pitch"
    private const val PLAYBACK_SPEED_MANUAL_PITCH_VALUE = "playback_speed_manual_pitch_value"
    private const val SKIP_SILENCE = "skip_silence"
    private const val SHUFFLE_MODE = "shuffle_mode"
    private const val REPEAT_MODE = "repeat_mode"
    private const val CURRENT_QUEUE_ID = "current_queue_id"
    private const val QUEUE_CAP = "queue_cap"
    private const val IMAGE_CACHE_SIZE = "image_cache_size"
    private const val STREAMING_CACHE_SIZE = "streaming_cache_size"
    private const val ALLOW_PLAYLIST_DUPLICATES = "allow_playlist_duplicates"
    private const val PRECACHE_TRACKS_COUNT = "precache_tracks_count"
    private const val PRECACHE_WIFI_ONLY = "precache_wifi_only"
    private const val IMAGE_SIZE = "image_size"
    private const val MAX_BITRATE_WIFI = "max_bitrate_wifi"
    private const val MAX_BITRATE_MOBILE = "max_bitrate_mobile"
    private const val AUDIO_TRANSCODE_FORMAT_WIFI = "audio_transcode_format_wifi"
    private const val AUDIO_TRANSCODE_FORMAT_MOBILE = "audio_transcode_format_mobile"
    private const val WIFI_ONLY = "wifi_only"
    private const val DOWNLOAD_WIFI_ONLY = "download_wifi_only"
    private const val NETWORK_PING_TIMEOUT = "network_ping_timeout_base"
    private const val DATA_SAVING_MODE = "data_saving_mode"
    private const val SERVER_UNREACHABLE = "server_unreachable"
    private const val SYNC_STARRED_ARTISTS_FOR_OFFLINE_USE = "sync_starred_artists_for_offline_use"
    private const val SYNC_STARRED_ALBUMS_FOR_OFFLINE_USE = "sync_starred_albums_for_offline_use"
    private const val SYNC_STARRED_TRACKS_FOR_OFFLINE_USE = "sync_starred_tracks_for_offline_use"
    private const val AUTO_DOWNLOAD_LYRICS = "auto_download_lyrics"
    private const val QUEUE_SYNCING = "queue_syncing"
    private const val QUEUE_SYNCING_COUNTDOWN = "queue_syncing_countdown"
    private const val ROUNDED_CORNER = "rounded_corner"
    private const val ROUNDED_CORNER_SIZE = "rounded_corner_size"
    private const val PODCAST_SECTION_VISIBILITY = "podcast_section_visibility"
    private const val RADIO_SECTION_VISIBILITY = "radio_section_visibility"
    private const val MUSIC_DIRECTORY_SECTION_VISIBILITY = "music_directory_section_visibility"
    private const val REPLAY_GAIN_MODE = "replay_gain_mode"
    private const val AUDIO_TRANSCODE_PRIORITY = "audio_transcode_priority"
    private const val STREAMING_CACHE_STORAGE = "streaming_cache_storage"
    private const val DOWNLOAD_STORAGE = "download_storage"
    private const val DEFAULT_DOWNLOAD_VIEW_TYPE = "default_download_view_type"
    private const val AUDIO_TRANSCODE_DOWNLOAD = "audio_transcode_download"
    private const val AUDIO_TRANSCODE_DOWNLOAD_PRIORITY = "audio_transcode_download_priority"
    private const val MAX_BITRATE_DOWNLOAD = "max_bitrate_download"
    private const val AUDIO_TRANSCODE_FORMAT_DOWNLOAD = "audio_transcode_format_download"
    private const val SHARE = "share"
    private const val SCROBBLING = "scrobbling"
    private const val ESTIMATE_CONTENT_LENGTH = "estimate_content_length"
    private const val BUFFERING_STRATEGY = "buffering_strategy"
    private const val SKIP_MIN_STAR_RATING = "skip_min_star_rating"
    private const val MIN_STAR_RATING = "min_star_rating"
    private const val ALWAYS_ON_DISPLAY = "always_on_display"
    private const val AUDIO_QUALITY_PER_ITEM = "audio_quality_per_item"
    private const val HOME_SECTOR_LIST = "home_sector_list"
    private const val LIBRARY_SECTOR_LIST = "library_sector_list"
    private const val RATING_PER_ITEM = "rating_per_item"
    private const val CONTINUOUS_PLAY = "continuous_play"
    private const val LAST_INSTANT_MIX = "last_instant_mix"
    private const val ACTIVE_MUSIC_FOLDER_ID = "active_music_folder_id"
    private const val NATIVE_TOKEN = "native_token"
    private const val SERVER_VERSION = "server_version"
    private const val LIBRARY_SYNC_NETWORK = "library_sync_network"
    private const val LIBRARY_SYNC_WAITING_SETTING = "library_sync_waiting_setting"
    private const val LIBRARY_SYNC_WAITING_KIND = "library_sync_waiting_kind"
    private const val LIBRARY_SYNC_WAITING_RESUME = "library_sync_waiting_resume"

    const val MUSIC_FOLDER_ALL = "default"


    @JvmStatic
    fun getServer(): String? {
        return App.getInstance().preferences.getString(SERVER, null)
    }

    @JvmStatic
    fun setServer(server: String?) {
        App.getInstance().preferences.edit().putString(SERVER, server).apply()
    }

    /** The search's recent items as JSON (search.RecentItems); null before the first. */
    @JvmStatic
    fun getSearchRecents(): String? = App.getInstance().preferences.getString(SEARCH_RECENTS, null)

    @JvmStatic
    fun setSearchRecents(json: String) {
        App.getInstance().preferences.edit().putString(SEARCH_RECENTS, json).apply()
    }

    /**
     * A folder id means nothing on a server that did not issue it, so each server keeps its own.
     *
     * [ACTIVE_MUSIC_FOLDER_ID] stays the ListPreference's key and holds only what that widget is
     * displaying. It is a separate store, and the two agree only because the settings screen
     * copies this value into the widget on every resume.
     */
    private fun activeMusicFolderKey(): String? {
        val serverId = getServerId() ?: return null
        return ACTIVE_MUSIC_FOLDER_ID + "_" + serverId
    }

    /**
     * Null means every library, the default and the behaviour before this setting existed. The
     * ListPreference stores the sentinel "default" for it, same as the language preference.
     */
    @JvmStatic
    fun getActiveMusicFolderId(): String? {
        val key = activeMusicFolderKey() ?: return null
        val stored = App.getInstance().preferences.getString(key, MUSIC_FOLDER_ALL)
        return if (stored == null || stored == MUSIC_FOLDER_ALL) null else stored
    }

    @JvmStatic
    fun setActiveMusicFolderId(musicFolderId: String?) {
        val key = activeMusicFolderKey() ?: return
        App.getInstance().preferences.edit()
            .putString(key, musicFolderId ?: MUSIC_FOLDER_ALL).apply()
    }

    @JvmStatic
    fun getUser(): String? {
        return App.getInstance().preferences.getString(USER, null)
    }

    @JvmStatic
    fun setUser(user: String?) {
        App.getInstance().preferences.edit().putString(USER, user).apply()
    }

    @JvmStatic
    fun getPassword(): String? {
        return App.getInstance().preferences.getString(PASSWORD, null)
    }

    /** Settings › Local library › "Sync on": "wifi_charging" (the default), "wifi" or "any". */
    @JvmStatic
    fun getLibrarySyncNetwork(): String {
        return App.getInstance().preferences.getString(LIBRARY_SYNC_NETWORK, "wifi_charging") ?: "wifi_charging"
    }

    /** What the last library sync was queued with, so "Sync now anyway" can queue the same again. */
    @JvmStatic
    fun setLibrarySyncWaiting(setting: String, kind: String, resume: Boolean) {
        App.getInstance().preferences.edit()
            .putString(LIBRARY_SYNC_WAITING_SETTING, setting)
            .putString(LIBRARY_SYNC_WAITING_KIND, kind)
            .putBoolean(LIBRARY_SYNC_WAITING_RESUME, resume)
            .apply()
    }

    @JvmStatic
    fun getLibrarySyncWaitingSetting(): String? = App.getInstance().preferences.getString(LIBRARY_SYNC_WAITING_SETTING, null)

    @JvmStatic
    fun getLibrarySyncWaitingKind(): String = App.getInstance().preferences.getString(LIBRARY_SYNC_WAITING_KIND, "full") ?: "full"

    @JvmStatic
    fun getLibrarySyncWaitingResume(): Boolean = App.getInstance().preferences.getBoolean(LIBRARY_SYNC_WAITING_RESUME, false)

    /** The server's version as its last ping gave it (`serverVersion`); null when not known. */
    @JvmStatic
    fun getServerVersion(): String? {
        return App.getInstance().preferences.getString(SERVER_VERSION, null)
    }

    @JvmStatic
    fun setServerVersion(version: String?) {
        App.getInstance().preferences.edit().putString(SERVER_VERSION, version).apply()
    }

    /** Navidrome native API token (JWT) for this server and user; null when none. */
    @JvmStatic
    fun getNativeToken(serverId: String, user: String): String? {
        return App.getInstance().preferences.getString(nativeTokenKey(serverId, user), null)
    }

    @JvmStatic
    fun setNativeToken(serverId: String, user: String, token: String?) {
        App.getInstance().preferences.edit().putString(nativeTokenKey(serverId, user), token).apply()
    }

    @JvmStatic
    fun clearNativeToken(serverId: String, user: String) {
        App.getInstance().preferences.edit().remove(nativeTokenKey(serverId, user)).apply()
    }

    /** Every user's native token for this server (the server is being deleted). */
    @JvmStatic
    fun clearNativeTokens(serverId: String) {
        val prefix = NATIVE_TOKEN + "_" + serverId + "_"
        val preferences = App.getInstance().preferences
        val editor = preferences.edit()
        preferences.all.keys.filter { it.startsWith(prefix) }.forEach { editor.remove(it) }
        editor.apply()
    }

    private fun nativeTokenKey(serverId: String, user: String): String = NATIVE_TOKEN + "_" + serverId + "_" + user

    @JvmStatic
    fun setPassword(password: String?) {
        App.getInstance().preferences.edit().putString(PASSWORD, password).apply()
    }

    @JvmStatic
    fun getToken(): String? {
        return App.getInstance().preferences.getString(TOKEN, null)
    }

    @JvmStatic
    fun setToken(token: String?) {
        App.getInstance().preferences.edit().putString(TOKEN, token).apply()
    }

    @JvmStatic
    fun getSalt(): String? {
        return App.getInstance().preferences.getString(SALT, null)
    }

    @JvmStatic
    fun setSalt(salt: String?) {
        App.getInstance().preferences.edit().putString(SALT, salt).apply()
    }

    @JvmStatic
    fun isLowScurity(): Boolean {
        return App.getInstance().preferences.getBoolean(LOW_SECURITY, false)
    }

    @JvmStatic
    fun setLowSecurity(isLowSecurity: Boolean) {
        App.getInstance().preferences.edit().putBoolean(LOW_SECURITY, isLowSecurity).apply()
    }

    @JvmStatic
    fun getServerId(): String? {
        return App.getInstance().preferences.getString(SERVER_ID, null)
    }

    @JvmStatic
    fun setServerId(serverId: String?) {
        App.getInstance().preferences.edit().putString(SERVER_ID, serverId).apply()
    }

    @JvmStatic
    fun isOpenSubsonic(): Boolean {
        return App.getInstance().preferences.getBoolean(OPEN_SUBSONIC, false)
    }

    @JvmStatic
    fun setOpenSubsonic(isOpenSubsonic: Boolean) {
        App.getInstance().preferences.edit().putBoolean(OPEN_SUBSONIC, isOpenSubsonic).apply()
    }

    @JvmStatic
    fun getOpenSubsonicExtensions(): String? {
        return App.getInstance().preferences.getString(OPEN_SUBSONIC_EXTENSIONS, null)
    }

    @JvmStatic
    fun setOpenSubsonicExtensions(extension: List<OpenSubsonicExtension>) {
        App.getInstance().preferences.edit().putString(OPEN_SUBSONIC_EXTENSIONS, Gson().toJson(extension)).apply()
    }

    @JvmStatic
    fun getLocalAddress(): String? {
        return App.getInstance().preferences.getString(LOCAL_ADDRESS, null)
    }

    @JvmStatic
    fun setLocalAddress(address: String?) {
        App.getInstance().preferences.edit().putString(LOCAL_ADDRESS, address).apply()
    }

    @JvmStatic
    fun getInUseServerAddress(): String? {
        return App.getInstance().preferences.getString(IN_USE_SERVER_ADDRESS, null)
            ?.takeIf { it.isNotBlank() }
            ?: getServer()
    }

    /** When the listening check last finished a ratings pass for this login (ms; 0 = never). */
    @JvmStatic
    fun getListeningRatingsAt(serverId: String, user: String): Long =
        App.getInstance().preferences.getLong("listening_ratings_at_${serverId}_$user", 0)

    @JvmStatic
    fun setListeningRatingsAt(serverId: String, user: String, atMs: Long) {
        App.getInstance().preferences.edit().putLong("listening_ratings_at_${serverId}_$user", atMs).apply()
    }

    @JvmStatic
    fun setInUseServerAddress(address: String?) {
        App.getInstance().preferences.edit().putString(IN_USE_SERVER_ADDRESS, address).apply()
    }

    @JvmStatic
    fun isInUseServerAddressLocal(): Boolean {
        return getInUseServerAddress() == getLocalAddress()
    }

    @JvmStatic
    fun switchInUseServerAddress() {
        val inUseAddress = if (getInUseServerAddress() == getServer()) getLocalAddress() else getServer()
        App.getInstance().preferences.edit().putString(IN_USE_SERVER_ADDRESS, inUseAddress).apply()
    }

    /**
     * Called once per process start. The address in use is not trusted across a restart: if the
     * local one was in use when the app was last open, starting there away from home sent every
     * request to an address with no route until it timed out. Start on the public address and let
     * the first probe, due at once, move to the local one if it answers.
     */
    @JvmStatic
    fun startOnPublicAddress() {
        App.getInstance().preferences.edit()
            .remove(IN_USE_SERVER_ADDRESS)
            .remove(NEXT_SERVER_SWITCH)
            .apply()
    }

    @JvmStatic
    fun isServerSwitchable(): Boolean {
        return App.getInstance().preferences.getLong(
                NEXT_SERVER_SWITCH, 0
        ) + 15000 < System.currentTimeMillis() && !getServer().isNullOrEmpty() && !getLocalAddress().isNullOrEmpty()
    }

    @JvmStatic
    fun setServerSwitchableTimer() {
        App.getInstance().preferences.edit().putLong(NEXT_SERVER_SWITCH, System.currentTimeMillis()).apply()
    }

    @JvmStatic
    fun askForOptimization(): Boolean {
        return App.getInstance().preferences.getBoolean(BATTERY_OPTIMIZATION, true)
    }

    @JvmStatic
    fun dontAskForOptimization() {
        App.getInstance().preferences.edit().putBoolean(BATTERY_OPTIMIZATION, false).apply()
    }

    @JvmStatic
    fun getPlaybackSpeed(): Float {
        return App.getInstance().preferences.getFloat(PLAYBACK_SPEED, 1f)
    }

    @JvmStatic
    fun setPlaybackSpeed(playbackSpeed: Float) {
        App.getInstance().preferences.edit().putFloat(PLAYBACK_SPEED, playbackSpeed).apply()
    }

    /** Pitch changes with the speed (or follows the manual pitch), instead of staying as recorded. */
    @JvmStatic
    fun isPlaybackSpeedPitchEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(PLAYBACK_SPEED_PITCH, false)
    }

    @JvmStatic
    fun setPlaybackSpeedPitchEnabled(isEnabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(PLAYBACK_SPEED_PITCH, isEnabled).apply()
    }

    @JvmStatic
    fun isPlaybackSpeedManualPitchEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(PLAYBACK_SPEED_MANUAL_PITCH, false)
    }

    @JvmStatic
    fun setPlaybackSpeedManualPitchEnabled(isEnabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(PLAYBACK_SPEED_MANUAL_PITCH, isEnabled).apply()
    }

    @JvmStatic
    fun getPlaybackSpeedManualPitch(): Float {
        return App.getInstance().preferences.getFloat(PLAYBACK_SPEED_MANUAL_PITCH_VALUE, 1f)
    }

    @JvmStatic
    fun setPlaybackSpeedManualPitch(pitch: Float) {
        App.getInstance().preferences.edit().putFloat(PLAYBACK_SPEED_MANUAL_PITCH_VALUE, pitch).apply()
    }

    @JvmStatic
    fun isSkipSilenceMode(): Boolean {
        return App.getInstance().preferences.getBoolean(SKIP_SILENCE, false)
    }

    @JvmStatic
    fun setSkipSilenceMode(isSkipSilenceMode: Boolean) {
        App.getInstance().preferences.edit().putBoolean(SKIP_SILENCE, isSkipSilenceMode).apply()
    }

    @JvmStatic
    fun isShuffleModeEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(SHUFFLE_MODE, false)
    }

    @JvmStatic
    fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(SHUFFLE_MODE, shuffleModeEnabled).apply()
    }

    @JvmStatic
    fun getRepeatMode(): Int {
        return App.getInstance().preferences.getInt(REPEAT_MODE, Player.REPEAT_MODE_OFF)
    }

    @JvmStatic
    fun setRepeatMode(repeatMode: Int) {
        App.getInstance().preferences.edit().putInt(REPEAT_MODE, repeatMode).apply()
    }

    /** The queue playback works on, or null when there is none (nothing is restored at launch). */
    @JvmStatic
    fun getCurrentQueueId(): String? {
        return App.getInstance().preferences.getString(CURRENT_QUEUE_ID, null)
    }

    @JvmStatic
    fun setCurrentQueueId(id: String?) {
        val editor = App.getInstance().preferences.edit()
        if (id == null) editor.remove(CURRENT_QUEUE_ID) else editor.putString(CURRENT_QUEUE_ID, id)
        editor.apply()
    }

    /** How many queues are kept (pinned and generator queues don't count). */
    @JvmStatic
    fun getQueueCap(): Int = intPreference(QUEUE_CAP, 10).coerceIn(2, 30)

    // A stored number that doesn't parse (an older version's value, or one edited by hand) reads
    // as its default: a bare toInt() threw on every read of it,
    // some of them at start-up
    private fun numberPreference(key: String): String? =
        try {
            App.getInstance().preferences.getString(key, null)?.trim()
        } catch (e: ClassCastException) {
            null
        }

    private fun intPreference(key: String, default: Int): Int = numberPreference(key)?.toIntOrNull() ?: default

    private fun longPreference(key: String, default: Long): Long = numberPreference(key)?.toLongOrNull() ?: default

    private fun doublePreference(key: String, default: Double): Double = numberPreference(key)?.toDoubleOrNull() ?: default

    @JvmStatic
    fun getImageCacheSize(): Int {
        return intPreference(IMAGE_CACHE_SIZE, 500)
    }

    @JvmStatic
    fun getImageSize(): Int {
        return intPreference(IMAGE_SIZE, -1)
    }

    @JvmStatic
    fun getStreamingCacheSize(): Long {
        return longPreference(STREAMING_CACHE_SIZE, 256)
    }

    /** Off (the default): songs already in a playlist are skipped when adding to it. */
    @JvmStatic
    fun allowPlaylistDuplicates(): Boolean {
        return App.getInstance().preferences.getBoolean(ALLOW_PLAYLIST_DUPLICATES, false)
    }

    /** How many upcoming queue tracks to pre-cache; 0 = off (the default). */
    @JvmStatic
    fun getPrecacheTracksCount(): Int {
        return intPreference(PRECACHE_TRACKS_COUNT, 0)
    }

    @JvmStatic
    fun isPrecacheWifiOnly(): Boolean {
        return App.getInstance().preferences.getBoolean(PRECACHE_WIFI_ONLY, true)
    }

    @JvmStatic
    fun getMaxBitrateWifi(): String {
        return App.getInstance().preferences.getString(MAX_BITRATE_WIFI, "0")!!
    }

    @JvmStatic
    fun getMaxBitrateMobile(): String {
        return App.getInstance().preferences.getString(MAX_BITRATE_MOBILE, "0")!!
    }

    @JvmStatic
    fun getAudioTranscodeFormatWifi(): String {
        return App.getInstance().preferences.getString(AUDIO_TRANSCODE_FORMAT_WIFI, "raw")!!
    }

    @JvmStatic
    fun getAudioTranscodeFormatMobile(): String {
        return App.getInstance().preferences.getString(AUDIO_TRANSCODE_FORMAT_MOBILE, "raw")!!
    }

    @JvmStatic
    fun isWifiOnly(): Boolean {
        return App.getInstance().preferences.getBoolean(WIFI_ONLY, false)
    }

    @JvmStatic
    fun isDataSavingMode(): Boolean {
        return App.getInstance().preferences.getBoolean(DATA_SAVING_MODE, false)
    }

    @JvmStatic
    fun setDataSavingMode(isDataSavingModeEnabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(DATA_SAVING_MODE, isDataSavingModeEnabled)
                .apply()
    }

    /** B18 (Tempus 0a80e9ed): downloads wait for an unmetered network (Wi-Fi). */
    @JvmStatic
    fun isDownloadWifiOnly(): Boolean {
        return App.getInstance().preferences.getBoolean(DOWNLOAD_WIFI_ONLY, false)
    }

    /** B19 (Tempus 8d215a7f): the connection check's base timeout in seconds, at least 1 (default 2). */
    @JvmStatic
    fun getNetworkPingTimeout(): Int {
        return intPreference(NETWORK_PING_TIMEOUT, 2).coerceAtLeast(1)
    }

    @JvmStatic
    fun isAutoDownloadLyricsEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(AUTO_DOWNLOAD_LYRICS, false)
    }

    @JvmStatic
    fun isStarredArtistsSyncEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(SYNC_STARRED_ARTISTS_FOR_OFFLINE_USE, false)
    }

    @JvmStatic
    fun setStarredArtistsSyncEnabled(isStarredSyncEnabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(
                SYNC_STARRED_ARTISTS_FOR_OFFLINE_USE, isStarredSyncEnabled
        ).apply()
    }

    @JvmStatic
    fun isStarredAlbumsSyncEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(SYNC_STARRED_ALBUMS_FOR_OFFLINE_USE, false)
    }

    @JvmStatic
    fun setStarredAlbumsSyncEnabled(isStarredSyncEnabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(
                SYNC_STARRED_ALBUMS_FOR_OFFLINE_USE, isStarredSyncEnabled
        ).apply()
    }

    @JvmStatic
    fun isStarredSyncEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(SYNC_STARRED_TRACKS_FOR_OFFLINE_USE, false)
    }

    @JvmStatic
    fun setStarredSyncEnabled(isStarredSyncEnabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(
                SYNC_STARRED_TRACKS_FOR_OFFLINE_USE, isStarredSyncEnabled
        ).apply()
    }

    @JvmStatic
    fun showServerUnreachableDialog(): Boolean {
        return App.getInstance().preferences.getLong(
                SERVER_UNREACHABLE, 0
        ) + 86400000 < System.currentTimeMillis()
    }

    @JvmStatic
    fun setServerUnreachableDatetime() {
        App.getInstance().preferences.edit().putLong(SERVER_UNREACHABLE, System.currentTimeMillis()).apply()
    }

    @JvmStatic
    fun isSyncronizationEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(QUEUE_SYNCING, false)
    }

    @JvmStatic
    fun getSyncCountdownTimer(): Int {
        return intPreference(QUEUE_SYNCING_COUNTDOWN, 5)
    }

    @JvmStatic
    fun isCornerRoundingEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(ROUNDED_CORNER, false)
    }

    @JvmStatic
    fun getRoundedCornerSize(): Int {
        return intPreference(ROUNDED_CORNER_SIZE, 12)
    }

    // Settings › Appearance › Cover corners: square (null), or rounded at this size
    @JvmStatic
    fun setCoverCorners(size: Int?) {
        val editor = App.getInstance().preferences.edit().putBoolean(ROUNDED_CORNER, size != null)
        if (size != null) editor.putString(ROUNDED_CORNER_SIZE, size.toString())
        editor.apply()
    }

    @JvmStatic
    fun isPodcastSectionVisible(): Boolean {
        return App.getInstance().preferences.getBoolean(PODCAST_SECTION_VISIBILITY, true)
    }

    @JvmStatic
    fun setPodcastSectionHidden() {
        App.getInstance().preferences.edit().putBoolean(PODCAST_SECTION_VISIBILITY, false).apply()
    }

    @JvmStatic
    fun isRadioSectionVisible(): Boolean {
        return App.getInstance().preferences.getBoolean(RADIO_SECTION_VISIBILITY, true)
    }

    @JvmStatic
    fun setRadioSectionHidden() {
        App.getInstance().preferences.edit().putBoolean(RADIO_SECTION_VISIBILITY, false).apply()
    }

    @JvmStatic
    fun isMusicDirectorySectionVisible(): Boolean {
        return App.getInstance().preferences.getBoolean(MUSIC_DIRECTORY_SECTION_VISIBILITY, true)
    }

    @JvmStatic
    fun getReplayGainMode(): String? {
        return App.getInstance().preferences.getString(REPLAY_GAIN_MODE, "disabled")
    }

    @JvmStatic
    fun isServerPrioritized(): Boolean {
        return App.getInstance().preferences.getBoolean(AUDIO_TRANSCODE_PRIORITY, false)
    }

    @JvmStatic
    fun getStreamingCacheStoragePreference(): Int {
        return intPreference(STREAMING_CACHE_STORAGE, 0)
    }

    @JvmStatic
    fun setStreamingCacheStoragePreference(streamingCachePreference: Int) {
        return App.getInstance().preferences.edit().putString(
                STREAMING_CACHE_STORAGE,
                streamingCachePreference.toString()
        ).apply()
    }

    @JvmStatic
    fun getDownloadStoragePreference(): Int {
        return intPreference(DOWNLOAD_STORAGE, 0)
    }

    @JvmStatic
    fun setDownloadStoragePreference(storagePreference: Int) {
        return App.getInstance().preferences.edit().putString(
                DOWNLOAD_STORAGE,
                storagePreference.toString()
        ).apply()
    }

    @JvmStatic
    fun getDefaultDownloadViewType(): String {
        return App.getInstance().preferences.getString(
                DEFAULT_DOWNLOAD_VIEW_TYPE,
                Constants.DOWNLOAD_TYPE_TRACK
        )!!
    }

    @JvmStatic
    fun setDefaultDownloadViewType(viewType: String) {
        return App.getInstance().preferences.edit().putString(
                DEFAULT_DOWNLOAD_VIEW_TYPE,
                viewType
        ).apply()
    }

    @JvmStatic
    fun preferTranscodedDownload(): Boolean {
        return App.getInstance().preferences.getBoolean(AUDIO_TRANSCODE_DOWNLOAD, false)
    }

    @JvmStatic
    fun isServerPrioritizedInTranscodedDownload(): Boolean {
        return App.getInstance().preferences.getBoolean(AUDIO_TRANSCODE_DOWNLOAD_PRIORITY, false)
    }

    @JvmStatic
    fun getBitrateTranscodedDownload(): String {
        return App.getInstance().preferences.getString(MAX_BITRATE_DOWNLOAD, "0")!!
    }

    @JvmStatic
    fun getAudioTranscodeFormatTranscodedDownload(): String {
        return App.getInstance().preferences.getString(AUDIO_TRANSCODE_FORMAT_DOWNLOAD, "raw")!!
    }

    @JvmStatic
    fun isSharingEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(SHARE, false)
    }

    @JvmStatic
    fun isScrobblingEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(SCROBBLING, true)
    }

    @JvmStatic
    fun askForEstimateContentLength(): Boolean {
        return App.getInstance().preferences.getBoolean(ESTIMATE_CONTENT_LENGTH, false)
    }

    @JvmStatic
    fun getBufferingStrategy(): Double {
        return doublePreference(BUFFERING_STRATEGY, 1.0)
    }

    @JvmStatic
    fun getMinStarRatingAccepted(): Int {
        return App.getInstance().preferences.getInt(MIN_STAR_RATING, 0)
    }

    /**
     * The rows a Home or Library section showed last time (0: it was empty), so its outline is
     * drawn at that size before its content arrives; {@code ifUnknown} before it has ever loaded.
     */
    @JvmStatic
    fun getSectionRows(section: String, ifUnknown: Int): Int {
        return App.getInstance().preferences.getInt(SECTION_ROWS + section, ifUnknown)
    }

    @JvmStatic
    fun setSectionRows(section: String, rows: Int) {
        App.getInstance().preferences.edit().putInt(SECTION_ROWS + section, rows).apply()
    }

    @JvmStatic
    fun isDisplayAlwaysOn(): Boolean {
        return App.getInstance().preferences.getBoolean(ALWAYS_ON_DISPLAY, false)
    }

    @JvmStatic
    fun showAudioQuality(): Boolean {
        return App.getInstance().preferences.getBoolean(AUDIO_QUALITY_PER_ITEM, false)
    }

    @JvmStatic
    fun getHomeSectorList(): String? {
        return App.getInstance().preferences.getString(HOME_SECTOR_LIST, null)
    }

    @JvmStatic
    fun setHomeSectorList(extension: List<HomeSector>?) {
        App.getInstance().preferences.edit().putString(HOME_SECTOR_LIST, Gson().toJson(extension)).apply()
    }

    @JvmStatic
    fun getLibrarySectorList(): String? {
        return App.getInstance().preferences.getString(LIBRARY_SECTOR_LIST, null)
    }

    @JvmStatic
    fun setLibrarySectorList(sectors: List<HomeSector>?) {
        App.getInstance().preferences.edit().putString(LIBRARY_SECTOR_LIST, Gson().toJson(sectors)).apply()
    }

    @JvmStatic
    fun showItemRating(): Boolean {
        return App.getInstance().preferences.getBoolean(RATING_PER_ITEM, false)
    }

    @JvmStatic
    fun isContinuousPlayEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(CONTINUOUS_PLAY, true)
    }

    @JvmStatic
    fun setLastInstantMix() {
        App.getInstance().preferences.edit().putLong(LAST_INSTANT_MIX, System.currentTimeMillis()).apply()
    }

    @JvmStatic
    fun isInstantMixUsable(): Boolean {
        return App.getInstance().preferences.getLong(
                LAST_INSTANT_MIX, 0
        ) + 5000 < System.currentTimeMillis()
    }
}