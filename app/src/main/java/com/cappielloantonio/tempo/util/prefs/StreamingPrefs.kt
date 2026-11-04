package com.cappielloantonio.tempo.util.prefs

/** What a stream asks the server for, and on which networks (code health ARCH-2). */
object StreamingPrefs {
    val maxBitrateWifi by stringPref("max_bitrate_wifi", "0")
    val maxBitrateMobile by stringPref("max_bitrate_mobile", "0")
    val audioTranscodeFormatWifi by stringPref("audio_transcode_format_wifi", "raw")
    val audioTranscodeFormatMobile by stringPref("audio_transcode_format_mobile", "raw")
    val isServerPrioritized by booleanPref("audio_transcode_priority", false)
    val isWifiOnly by booleanPref("wifi_only", false)
    var isDataSavingMode by booleanPref("data_saving_mode", false)

    private val pingTimeoutSetting by intText("network_ping_timeout_base", 2)

    /** B19 (Tempus 8d215a7f): the connection check's base timeout in seconds, at least 1 (default 2). */
    val networkPingTimeout: Int get() = pingTimeoutSetting.coerceAtLeast(1)
}
