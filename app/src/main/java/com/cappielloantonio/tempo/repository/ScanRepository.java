package com.cappielloantonio.tempo.repository;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import java.util.function.Consumer;

public class ScanRepository {
    /**
     * When Navidrome last finished a scan (getScanStatus's lastScan; null while it scans or when it doesn't
     * say); {@code onFailure} when it couldn't be asked.
     */
    public void getLastScan(Consumer<String> onLastScan, Runnable onFailure) {
        App.getSubsonicClientInstance(false)
                .getMediaLibraryScanningClient()
                .getScanStatus()
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response == null || response.getError() != null || response.getScanStatus() == null) {
                        onFailure.run();
                    } else {
                        // Navidrome holds lastScan while it scans: unknown until the scan ends, so "Sync now"
                        // doesn't take a scan in progress for nothing new
                        onLastScan.accept(response.getScanStatus().isScanning() ? null : response.getScanStatus().getLastScan());
                    }
                }, failure -> onFailure.run()));
    }
}
