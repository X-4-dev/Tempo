package com.cappielloantonio.tempo.util;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import com.cappielloantonio.tempo.App;

public class NetworkUtil {
    /**
     * Whether there is no usable network. Android's "validated" flag is not required: it only says
     * the system's internet check passed, and a Subsonic server on a LAN without an internet route
     * (or behind a captive portal) is still reachable. Tempus 7fdffa7f made this change in
     * CacheUtil's own copy of this check, which now calls this one.
     */
    public static boolean isOffline() {
        ConnectivityManager connectivityManager = (ConnectivityManager) App.getContext().getSystemService(Context.CONNECTIVITY_SERVICE);

        if (connectivityManager != null) {
            Network network = connectivityManager.getActiveNetwork();

            if (network != null) {
                NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(network);

                if (capabilities != null) {
                    return !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
                }
            }
        }

        return true;
    }
}
