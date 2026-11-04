package com.cappielloantonio.tempo.util.prefs

import androidx.media3.common.Player

/** How playback behaves: speed, modes, the queue, mixes, ratings (code health ARCH-2). */
object PlaybackPrefs {
    var playbackSpeed by floatPref("playback_speed", 1f)

    /** Pitch changes with the speed (or follows the manual pitch), instead of staying as recorded. */
    var isPlaybackSpeedPitchEnabled by booleanPref("playback_speed_pitch", false)
    var isPlaybackSpeedManualPitchEnabled by booleanPref("playback_speed_manual_pitch", false)
    var playbackSpeedManualPitch by floatPref("playback_speed_manual_pitch_value", 1f)
    var isShuffleModeEnabled by booleanPref("shuffle_mode", false)
    var repeatMode by intPref("repeat_mode", Player.REPEAT_MODE_OFF)

    /** The queue playback works on, or null when there is none (nothing is restored at launch). */
    var currentQueueId by nullableStringPref("current_queue_id")

    private val queueCapSetting by intText("queue_cap", 10)

    /** How many queues are kept (pinned and generator queues don't count). */
    val queueCap: Int get() = queueCapSetting.coerceIn(2, 30)

    /** How many upcoming queue tracks to pre-cache; 0 = off (the default). */
    val precacheTracksCount by intText("precache_tracks_count", 0)
    val isPrecacheWifiOnly by booleanPref("precache_wifi_only", true)
    val bufferingStrategy by doubleText("buffering_strategy", 1.0)
    val askForEstimateContentLength by booleanPref("estimate_content_length", false)
    val isScrobblingEnabled by booleanPref("scrobbling", true)
    val isContinuousPlayEnabled by booleanPref("continuous_play", true)
    val minStarRatingAccepted by intPref("min_star_rating", 0)
    val isSyncronizationEnabled by booleanPref("queue_syncing", false)
    val syncCountdownTimer by intText("queue_syncing_countdown", 5)
    val isAutoDownloadLyricsEnabled by booleanPref("auto_download_lyrics", false)

    private val lastInstantMix = Stamp("last_instant_mix", 5_000)

    fun setLastInstantMix() = lastInstantMix.mark()

    fun isInstantMixUsable(): Boolean = lastInstantMix.hasPassed()
}
