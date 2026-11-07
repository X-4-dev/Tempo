package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.model.HomeSector
import com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension
import com.cappielloantonio.tempo.util.prefs.CachePrefs
import com.cappielloantonio.tempo.util.prefs.PlaybackPrefs
import com.cappielloantonio.tempo.util.prefs.ServerPrefs
import com.cappielloantonio.tempo.util.prefs.StreamingPrefs
import com.cappielloantonio.tempo.util.prefs.SyncPrefs
import com.cappielloantonio.tempo.util.prefs.UiPrefs

/**
 * The settings, as the Java callers (and the tests' static mocks) know them. Each setting lives in
 * a topic object in `util/prefs` (code health ARCH-2): [ServerPrefs], [PlaybackPrefs],
 * [StreamingPrefs], [CachePrefs], [UiPrefs], [SyncPrefs]; this facade only forwards, so callers
 * didn't change. New Kotlin code can use the topics directly.
 */
object Preferences {
    const val THEME = "theme"
    const val MUSIC_FOLDER_ALL = ServerPrefs.MUSIC_FOLDER_ALL

    // ---- Server and account --------------------------------------------------------------------

    @JvmStatic fun getServer(): String? = ServerPrefs.server
    @JvmStatic fun setServer(server: String?) { ServerPrefs.server = server }
    @JvmStatic fun getUser(): String? = ServerPrefs.user
    @JvmStatic fun setUser(user: String?) { ServerPrefs.user = user }

    /** Plain text, also for a login saved by the removed "Low security" option ([LegacyPassword]). */
    @JvmStatic fun getPassword(): String? = ServerPrefs.password
    @JvmStatic fun setPassword(password: String?) { ServerPrefs.storedPassword = password }
    @JvmStatic fun getToken(): String? = ServerPrefs.token
    @JvmStatic fun isLoginPending(): Boolean = ServerPrefs.loginPending
    @JvmStatic fun setLoginPending(pending: Boolean) { ServerPrefs.loginPending = pending }
    @JvmStatic fun setToken(token: String?) { ServerPrefs.token = token }
    @JvmStatic fun getSalt(): String? = ServerPrefs.salt
    @JvmStatic fun setSalt(salt: String?) { ServerPrefs.salt = salt }
    @JvmStatic fun getServerId(): String? = ServerPrefs.serverId
    @JvmStatic fun setServerId(serverId: String?) { ServerPrefs.serverId = serverId }
    @JvmStatic fun isOpenSubsonic(): Boolean = ServerPrefs.isOpenSubsonic
    @JvmStatic fun setOpenSubsonic(isOpenSubsonic: Boolean) { ServerPrefs.isOpenSubsonic = isOpenSubsonic }
    @JvmStatic fun getOpenSubsonicExtensions(): String? = ServerPrefs.openSubsonicExtensions
    @JvmStatic fun setOpenSubsonicExtensions(extension: List<OpenSubsonicExtension>) = ServerPrefs.setOpenSubsonicExtensions(extension)

    /** The server's version as its last ping gave it (`serverVersion`); null when not known. */
    @JvmStatic fun getServerVersion(): String? = ServerPrefs.serverVersion
    @JvmStatic fun setServerVersion(version: String?) { ServerPrefs.serverVersion = version }

    /** Navidrome native API token (JWT) for this server and user; null when none. */
    @JvmStatic fun getNativeToken(serverId: String, user: String): String? = ServerPrefs.nativeToken(serverId, user)
    @JvmStatic fun setNativeToken(serverId: String, user: String, token: String?) = ServerPrefs.setNativeToken(serverId, user, token)
    @JvmStatic fun clearNativeToken(serverId: String, user: String) = ServerPrefs.clearNativeToken(serverId, user)

    /** Every user's native token for this server (the server is being deleted). */
    @JvmStatic fun clearNativeTokens(serverId: String) = ServerPrefs.clearNativeTokens(serverId)

    /** Null means every library (see [ServerPrefs.activeMusicFolderId]); kept per server. */
    @JvmStatic fun getActiveMusicFolderId(): String? = ServerPrefs.activeMusicFolderId
    @JvmStatic fun setActiveMusicFolderId(musicFolderId: String?) { ServerPrefs.activeMusicFolderId = musicFolderId }

    // ---- Addresses -----------------------------------------------------------------------------

    @JvmStatic fun getLocalAddress(): String? = ServerPrefs.localAddress
    @JvmStatic fun setLocalAddress(address: String?) { ServerPrefs.localAddress = address }
    @JvmStatic fun getInUseServerAddress(): String? = ServerPrefs.inUseServerAddress
    @JvmStatic fun setInUseServerAddress(address: String?) { ServerPrefs.inUseServerAddress = address }
    @JvmStatic fun isInUseServerAddressLocal(): Boolean = getInUseServerAddress() == getLocalAddress()
    @JvmStatic fun switchInUseServerAddress() = ServerPrefs.switchInUseServerAddress()

    /** Once per process start: back to the public address (see [ServerPrefs.startOnPublicAddress]). */
    @JvmStatic fun startOnPublicAddress() = ServerPrefs.startOnPublicAddress()
    @JvmStatic fun isServerSwitchable(): Boolean = ServerPrefs.isServerSwitchable()
    @JvmStatic fun setServerSwitchableTimer() = ServerPrefs.setServerSwitchableTimer()
    @JvmStatic fun showServerUnreachableDialog(): Boolean = ServerPrefs.showServerUnreachableDialog()
    @JvmStatic fun setServerUnreachableDatetime() = ServerPrefs.setServerUnreachableDatetime()

    // Settings of features that are gone (the Podcast and Radio tabs, skip silence)
    private val RETIRED_KEYS = listOf("podcast_section_visibility", "radio_section_visibility", "skip_silence")

    /** Drops the settings of removed features from an install that still has them. */
    @JvmStatic
    fun removeRetiredKeys() {
        val preferences = App.getInstance().preferences
        if (RETIRED_KEYS.none(preferences::contains)) return
        val editor = preferences.edit()
        RETIRED_KEYS.forEach(editor::remove)
        editor.apply()
    }

    // ---- Playback ------------------------------------------------------------------------------

    @JvmStatic fun getPlaybackSpeed(): Float = PlaybackPrefs.playbackSpeed
    @JvmStatic fun setPlaybackSpeed(playbackSpeed: Float) { PlaybackPrefs.playbackSpeed = playbackSpeed }

    /** Pitch changes with the speed (or follows the manual pitch), instead of staying as recorded. */
    @JvmStatic fun isPlaybackSpeedPitchEnabled(): Boolean = PlaybackPrefs.isPlaybackSpeedPitchEnabled
    @JvmStatic fun setPlaybackSpeedPitchEnabled(isEnabled: Boolean) { PlaybackPrefs.isPlaybackSpeedPitchEnabled = isEnabled }
    @JvmStatic fun isPlaybackSpeedManualPitchEnabled(): Boolean = PlaybackPrefs.isPlaybackSpeedManualPitchEnabled
    @JvmStatic fun setPlaybackSpeedManualPitchEnabled(isEnabled: Boolean) { PlaybackPrefs.isPlaybackSpeedManualPitchEnabled = isEnabled }
    @JvmStatic fun getPlaybackSpeedManualPitch(): Float = PlaybackPrefs.playbackSpeedManualPitch
    @JvmStatic fun setPlaybackSpeedManualPitch(pitch: Float) { PlaybackPrefs.playbackSpeedManualPitch = pitch }
    @JvmStatic fun isShuffleModeEnabled(): Boolean = PlaybackPrefs.isShuffleModeEnabled
    @JvmStatic fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) { PlaybackPrefs.isShuffleModeEnabled = shuffleModeEnabled }
    @JvmStatic fun getRepeatMode(): Int = PlaybackPrefs.repeatMode
    @JvmStatic fun setRepeatMode(repeatMode: Int) { PlaybackPrefs.repeatMode = repeatMode }

    /** The queue playback works on, or null when there is none (nothing is restored at launch). */
    @JvmStatic fun getCurrentQueueId(): String? = PlaybackPrefs.currentQueueId
    @JvmStatic fun setCurrentQueueId(id: String?) { PlaybackPrefs.currentQueueId = id }

    /** How many queues are kept (pinned and generator queues don't count). */
    @JvmStatic fun getQueueCap(): Int = PlaybackPrefs.queueCap

    /** How many upcoming queue tracks to pre-cache; 0 = off (the default). */
    @JvmStatic fun getPrecacheTracksCount(): Int = PlaybackPrefs.precacheTracksCount
    @JvmStatic fun isPrecacheWifiOnly(): Boolean = PlaybackPrefs.isPrecacheWifiOnly
    @JvmStatic fun getBufferingStrategy(): Double = PlaybackPrefs.bufferingStrategy
    @JvmStatic fun askForEstimateContentLength(): Boolean = PlaybackPrefs.askForEstimateContentLength
    @JvmStatic fun isScrobblingEnabled(): Boolean = PlaybackPrefs.isScrobblingEnabled
    @JvmStatic fun isContinuousPlayEnabled(): Boolean = PlaybackPrefs.isContinuousPlayEnabled
    @JvmStatic fun getMinStarRatingAccepted(): Int = PlaybackPrefs.minStarRatingAccepted
    @JvmStatic fun isSyncronizationEnabled(): Boolean = PlaybackPrefs.isSyncronizationEnabled
    @JvmStatic fun getSyncCountdownTimer(): Int = PlaybackPrefs.syncCountdownTimer
    @JvmStatic fun isAutoDownloadLyricsEnabled(): Boolean = PlaybackPrefs.isAutoDownloadLyricsEnabled
    @JvmStatic fun setLastInstantMix() = PlaybackPrefs.setLastInstantMix()
    @JvmStatic fun isInstantMixUsable(): Boolean = PlaybackPrefs.isInstantMixUsable()

    // ---- Streaming -----------------------------------------------------------------------------

    @JvmStatic fun getMaxBitrateWifi(): String = StreamingPrefs.maxBitrateWifi
    @JvmStatic fun getMaxBitrateMobile(): String = StreamingPrefs.maxBitrateMobile
    @JvmStatic fun getAudioTranscodeFormatWifi(): String = StreamingPrefs.audioTranscodeFormatWifi
    @JvmStatic fun getAudioTranscodeFormatMobile(): String = StreamingPrefs.audioTranscodeFormatMobile
    @JvmStatic fun isServerPrioritized(): Boolean = StreamingPrefs.isServerPrioritized
    @JvmStatic fun isWifiOnly(): Boolean = StreamingPrefs.isWifiOnly
    @JvmStatic fun isDataSavingMode(): Boolean = StreamingPrefs.isDataSavingMode
    @JvmStatic fun setDataSavingMode(isDataSavingModeEnabled: Boolean) { StreamingPrefs.isDataSavingMode = isDataSavingModeEnabled }

    /** B19 (Tempus 8d215a7f): the connection check's base timeout in seconds, at least 1 (default 2). */
    @JvmStatic fun getNetworkPingTimeout(): Int = StreamingPrefs.networkPingTimeout

    // ---- Caches, storage, downloads ------------------------------------------------------------

    @JvmStatic fun getImageCacheSize(): Int = CachePrefs.imageCacheSize
    @JvmStatic fun getImageSize(): Int = CachePrefs.imageSize
    @JvmStatic fun getStreamingCacheSize(): Long = CachePrefs.streamingCacheSize
    @JvmStatic fun getStreamingCacheStoragePreference(): Int = CachePrefs.streamingCacheStorage
    @JvmStatic fun setStreamingCacheStoragePreference(streamingCachePreference: Int) { CachePrefs.streamingCacheStorage = streamingCachePreference }
    @JvmStatic fun getDownloadStoragePreference(): Int = CachePrefs.downloadStorage
    @JvmStatic fun setDownloadStoragePreference(storagePreference: Int) { CachePrefs.downloadStorage = storagePreference }

    /** B18 (Tempus 0a80e9ed): downloads wait for an unmetered network (Wi-Fi). */
    @JvmStatic fun isDownloadWifiOnly(): Boolean = CachePrefs.isDownloadWifiOnly
    @JvmStatic fun getDefaultDownloadViewType(): String = CachePrefs.defaultDownloadViewType
    @JvmStatic fun setDefaultDownloadViewType(viewType: String) { CachePrefs.defaultDownloadViewType = viewType }
    @JvmStatic fun preferTranscodedDownload(): Boolean = CachePrefs.preferTranscodedDownload
    @JvmStatic fun isServerPrioritizedInTranscodedDownload(): Boolean = CachePrefs.isServerPrioritizedInTranscodedDownload
    @JvmStatic fun getBitrateTranscodedDownload(): String = CachePrefs.bitrateTranscodedDownload
    @JvmStatic fun getAudioTranscodeFormatTranscodedDownload(): String = CachePrefs.audioTranscodeFormatTranscodedDownload

    // ---- Screens -------------------------------------------------------------------------------

    /** The search's recent items as JSON (search.RecentItems); null before the first. */
    @JvmStatic fun getSearchRecents(): String? = UiPrefs.searchRecents
    @JvmStatic fun setSearchRecents(json: String) { UiPrefs.searchRecents = json }
    @JvmStatic fun mayAdoptOldSearches(): Boolean = UiPrefs.mayAdoptOldSearches()
    @JvmStatic fun askForOptimization(): Boolean = UiPrefs.askForOptimization
    @JvmStatic fun dontAskForOptimization() { UiPrefs.askForOptimization = false }
    @JvmStatic fun isCornerRoundingEnabled(): Boolean = UiPrefs.isCornerRoundingEnabled
    @JvmStatic fun getRoundedCornerSize(): Int = UiPrefs.roundedCornerSize

    // Settings › Appearance › Cover corners: square (null), or rounded at this size
    @JvmStatic fun setCoverCorners(size: Int?) = UiPrefs.setCoverCorners(size)
    @JvmStatic fun isMusicDirectorySectionVisible(): Boolean = UiPrefs.isMusicDirectorySectionVisible
    @JvmStatic fun isDisplayAlwaysOn(): Boolean = UiPrefs.isDisplayAlwaysOn
    @JvmStatic fun showAudioQuality(): Boolean = UiPrefs.showAudioQuality
    @JvmStatic fun showItemRating(): Boolean = UiPrefs.showItemRating
    @JvmStatic fun isSharingEnabled(): Boolean = UiPrefs.isSharingEnabled

    /** Off (the default): songs already in a playlist are skipped when adding to it. */
    @JvmStatic fun allowPlaylistDuplicates(): Boolean = UiPrefs.allowPlaylistDuplicates
    @JvmStatic fun getHomeSectorList(): String? = UiPrefs.homeSectorList
    @JvmStatic fun setHomeSectorList(extension: List<HomeSector>?) = UiPrefs.setHomeSectorList(extension)
    @JvmStatic fun getLibrarySectorList(): String? = UiPrefs.librarySectorList
    @JvmStatic fun setLibrarySectorList(sectors: List<HomeSector>?) = UiPrefs.setLibrarySectorList(sectors)

    /** The rows a Home or Library section showed last time; [ifUnknown] before it has ever loaded. */
    @JvmStatic fun getSectionRows(section: String, ifUnknown: Int): Int = UiPrefs.sectionRows(section, ifUnknown)
    @JvmStatic fun setSectionRows(section: String, rows: Int) = UiPrefs.setSectionRows(section, rows)

    // ---- Syncs ---------------------------------------------------------------------------------

    @JvmStatic fun isStarredArtistsSyncEnabled(): Boolean = SyncPrefs.isStarredArtistsSyncEnabled
    @JvmStatic fun setStarredArtistsSyncEnabled(isStarredSyncEnabled: Boolean) { SyncPrefs.isStarredArtistsSyncEnabled = isStarredSyncEnabled }
    @JvmStatic fun isStarredAlbumsSyncEnabled(): Boolean = SyncPrefs.isStarredAlbumsSyncEnabled
    @JvmStatic fun setStarredAlbumsSyncEnabled(isStarredSyncEnabled: Boolean) { SyncPrefs.isStarredAlbumsSyncEnabled = isStarredSyncEnabled }
    @JvmStatic fun isStarredSyncEnabled(): Boolean = SyncPrefs.isStarredSyncEnabled
    @JvmStatic fun setStarredSyncEnabled(isStarredSyncEnabled: Boolean) { SyncPrefs.isStarredSyncEnabled = isStarredSyncEnabled }

    /** Settings › Local library › "Sync on": "wifi_charging" (the default), "wifi" or "any". */
    @JvmStatic fun getLibrarySyncNetwork(): String = SyncPrefs.librarySyncNetwork

    /** What the last library sync was queued with, so "Sync now anyway" can queue the same again. */
    @JvmStatic fun setLibrarySyncWaiting(setting: String, kind: String, resume: Boolean) = SyncPrefs.setLibrarySyncWaiting(setting, kind, resume)
    @JvmStatic fun getLibrarySyncWaitingSetting(): String? = SyncPrefs.librarySyncWaitingSetting
    @JvmStatic fun getLibrarySyncWaitingKind(): String = SyncPrefs.librarySyncWaitingKind
    @JvmStatic fun getLibrarySyncWaitingResume(): Boolean = SyncPrefs.librarySyncWaitingResume
}
