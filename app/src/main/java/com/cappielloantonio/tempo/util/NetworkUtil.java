package com.cappielloantonio.tempo.util;



public class NetworkUtil {
    /**
     * Whether there is no usable network. Android's "validated" flag is not required: it only says
     * the system's internet check passed, and a Subsonic server on a LAN without an internet route
     * (or behind a captive portal) is still reachable. Tempus 7fdffa7f made this change in
     * CacheUtil's own copy of this check, which now calls this one.
     */
    public static boolean isOffline() {
        // One place for the network now (code health NET-4)
        return !NetworkMonitor.state().getOnline();
    }
}
