package com.cappielloantonio.tempo.subsonic.models

import androidx.annotation.Keep

@Keep
class ScanStatus {
    var isScanning = false
    // Navidrome: when its last scan finished, and how
    var lastScan: String? = null
    var scanType: String? = null
    var folderCount: Long? = null
}