package com.cappielloantonio.tempo.repository;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.interfaces.ScanCallback;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import retrofit2.Callback;

public class ScanRepository {
    public void startScan(ScanCallback callback) {
        App.getSubsonicClientInstance(false)
                .getMediaLibraryScanningClient()
                .startScan()
                .enqueue(scanAnswer(callback));
    }

    public void getScanStatus(ScanCallback callback) {
        // getScanStatus, not startScan: each status check used to ask the server for a new scan.
        App.getSubsonicClientInstance(false)
                .getMediaLibraryScanningClient()
                .getScanStatus()
                .enqueue(scanAnswer(callback));
    }

    // The scan's status or the server's error; a reply with neither is not answered
    private static Callback<ApiResponse> scanAnswer(ScanCallback callback) {
        return SubsonicCallbacks.onReply(response -> {
            if (response == null) return;

            if (response.getError() != null) {
                callback.onError(new Exception(response.getError().getMessage()));
            } else if (response.getScanStatus() != null) {
                // "count" is optional; unboxing a missing one threw on the main thread
                Long count = response.getScanStatus().getCount();
                callback.onSuccess(response.getScanStatus().isScanning(), count != null ? count : 0);
            }
        }, failure -> callback.onError(new Exception(failure.getMessage())));
    }
}
