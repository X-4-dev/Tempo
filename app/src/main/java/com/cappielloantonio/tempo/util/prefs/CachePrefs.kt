package com.cappielloantonio.tempo.util.prefs

import com.cappielloantonio.tempo.util.Constants

/** Caches, storage and downloads (code health ARCH-2). */
object CachePrefs {
    val imageCacheSize by intText("image_cache_size", 500)
    val imageSize by intText("image_size", -1)
    val streamingCacheSize by longText("streaming_cache_size", 256)
    var streamingCacheStorage by intText("streaming_cache_storage", 0)
    var downloadStorage by intText("download_storage", 0)

    /** B18 (Tempus 0a80e9ed): downloads wait for an unmetered network (Wi-Fi). */
    val isDownloadWifiOnly by booleanPref("download_wifi_only", false)
    var defaultDownloadViewType by stringPref("default_download_view_type", Constants.DOWNLOAD_TYPE_TRACK)
    val preferTranscodedDownload by booleanPref("audio_transcode_download", false)
    val isServerPrioritizedInTranscodedDownload by booleanPref("audio_transcode_download_priority", false)
    val bitrateTranscodedDownload by stringPref("max_bitrate_download", "0")
    val audioTranscodeFormatTranscodedDownload by stringPref("audio_transcode_format_download", "raw")
}
