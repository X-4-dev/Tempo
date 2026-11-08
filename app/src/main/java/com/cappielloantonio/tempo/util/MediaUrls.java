package com.cappielloantonio.tempo.util;

import android.net.Uri;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.BuildConfig;
import com.cappielloantonio.tempo.repository.DownloadIndex;
import com.cappielloantonio.tempo.subsonic.Subsonic;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Every media address the app builds from the server in use: streams, downloads, transcoded
 * downloads and cover art (code health NET-5). Each starts with the server, the endpoint and the
 * credentials; that prefix is built once per shared client, not for every song and cover.
 * {@code MusicUtil} and {@code CustomGlideRequest} each built it themselves before.
 */
public final class MediaUrls {
    private static final String TAG = "MediaUrls";

    private MediaUrls() {}

    // The credentials and client parameters every address carries, kept for the client they came from
    private static final class Credentials {
        final Subsonic subsonic;
        final String base;
        final String query;

        Credentials(Subsonic subsonic) {
            this.subsonic = subsonic;
            this.base = subsonic.getUrl();
            this.query = credentialsQuery(subsonic.getParams());
        }
    }

    private static volatile Credentials credentials;

    private static Credentials credentials() {
        Subsonic shared = App.getSubsonicClientInstance(false);
        Credentials kept = credentials;
        if (kept == null || kept.subsonic != shared) {
            kept = new Credentials(shared);
            credentials = kept;
        }
        return kept;
    }

    /** {@code endpoint} on the server in use, with the credentials; parameters follow as {@code &name=value}. */
    private static StringBuilder authenticated(String endpoint) {
        Credentials kept = credentials();
        return new StringBuilder().append(kept.base).append(endpoint).append(kept.query);
    }

    /**
     * {@code baseUrl + endpoint} with the Subsonic credentials and client parameters (u, s, t, v,
     * c) that are set, in that order. Only the user name is encoded; the rest are already safe.
     */
    @VisibleForTesting
    static String authenticatedUrl(String baseUrl, String endpoint, Map<String, String> params) {
        return baseUrl + endpoint + credentialsQuery(params);
    }

    private static String credentialsQuery(Map<String, String> params) {
        StringBuilder query = new StringBuilder();
        if (params.get("u") != null) query.append("?u=").append(Util.encode(params.get("u")));
        for (String key : new String[]{"s", "t", "v", "c"}) {
            if (params.get(key) != null) query.append('&').append(key).append('=').append(params.get(key));
        }
        return query.toString();
    }

    // ---- Streams and downloads ----------------------------------------------------------------

    /** What a stream asks the server for now (bitrate, format, length estimate), from the settings and the network. */
    public static String streamParameters() {
        StringBuilder parameters = new StringBuilder();
        if (!Preferences.isServerPrioritized()) {
            // One read of the network for both, so they can't disagree
            int transport = NetworkMonitor.state().getTransport();
            parameters.append("&maxBitRate=").append(StreamPolicy.getBitratePreference(transport));
            parameters.append("&format=").append(StreamPolicy.getTranscodingFormatPreference(transport));
        }
        if (Preferences.askForEstimateContentLength())
            parameters.append("&estimateContentLength=true");
        return parameters.toString();
    }

    public static Uri stream(String id) {
        return stream(id, streamParameters());
    }

    /** A stream of song {@code id} from the server in use, with {@code parameters} ({@link #streamParameters()}). */
    public static Uri stream(String id, String parameters) {
        return logged("stream", authenticated("stream").append(parameters).append("&id=").append(id).toString());
    }

    /** The song's downloaded file (from memory, DownloadIndex), else the server's download of the original. */
    public static Uri download(String id) {
        String file = DownloadIndex.uri(id);
        if (file != null) return logged("download", file);
        return logged("download", authenticated("download").append("&id=").append(id).toString());
    }

    /** A download in the transcode chosen for downloads. */
    public static Uri transcodedDownload(String id) {
        StringBuilder uri = authenticated("stream");
        if (!Preferences.isServerPrioritizedInTranscodedDownload()) {
            uri.append("&maxBitRate=").append(StreamPolicy.getBitratePreferenceForDownload());
            uri.append("&format=").append(StreamPolicy.getTranscodingFormatPreferenceForDownload());
        }
        return logged("transcodedDownload", uri.append("&id=").append(id).toString());
    }

    /**
     * {@code address}, built earlier on this login's local or public address, moved onto the address
     * and credentials in use now (v1 review NET-3); any other address as it is. Media3 keeps a
     * download's address, built when it was queued, and opens it again on every retry and resume, so
     * a batch queued at home went on asking the local address away from home until it failed. Applied
     * below the caches (DownloadUtil.getHttpDataSourceFactory), whose keys stay the address as stored.
     * Only an address of the user logged in now: another login's is left to fail as before.
     */
    public static Uri inUse(Uri address) {
        String scheme = address.getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme)) return address;
        String user = Preferences.getUser();
        if (user == null || !user.equals(address.getQueryParameter("u"))) return address;
        if (address.getQueryParameter("t") == null && address.getQueryParameter("p") == null) return address;

        String text = address.toString();
        String rest = null;
        for (String server : new String[]{Preferences.getServer(), Preferences.getLocalAddress()}) {
            if (server == null || server.isEmpty()) continue;
            String base = Subsonic.restUrl(server);
            if (text.startsWith(base)) {
                rest = text.substring(base.length());
                break;
            }
        }
        if (rest == null) return address;

        int query = rest.indexOf('?');
        String endpoint = query < 0 ? rest : rest.substring(0, query);
        StringBuilder moved = authenticated(endpoint);
        // The address' own parameters (the song, a transcode), as they were written
        if (query >= 0) {
            for (String pair : rest.substring(query + 1).split("&")) {
                int equals = pair.indexOf('=');
                String name = equals < 0 ? pair : pair.substring(0, equals);
                if (!pair.isEmpty() && !CREDENTIALS.contains(name)) moved.append('&').append(pair);
            }
        }
        String now = moved.toString();
        return now.equals(text) ? address : Uri.parse(now);
    }

    // ---- Cover art ----------------------------------------------------------------------------

    /** The square-cover parameter (see {@code CoverArtSize.SQUARE}). */
    public static final String SQUARE_PARAM = "square=true";

    /**
     * Cover art {@code id} at {@code size} (-1: as stored), square when asked for and sized.
     */
    public static String cover(String id, int size, boolean square) {
        StringBuilder uri = authenticated("getCoverArt");
        if (size != -1) uri.append("&size=").append(size);
        uri.append("&id=").append(id);
        if (square && size != -1) uri.append('&').append(SQUARE_PARAM);
        if (BuildConfig.DEBUG) Log.d(TAG, "cover: " + Util.redactCredentials(uri.toString()));
        return uri.toString();
    }

    // ---- Cache keys ---------------------------------------------------------------------------

    private static final Set<String> CREDENTIALS = Set.of("u", "p", "s", "t", "v", "c", "f");

    /**
     * What identifies the content at a server address, for a cache (code health GL-3): the server's
     * id, the endpoint and its own parameters, without the host, the credentials or their salt. A
     * local <-> public switch, or a new salt, then still finds what was cached. Null for an address
     * that isn't the server's (no credentials in it): the address itself identifies that.
     */
    @Nullable
    public static String cacheKey(String address, @Nullable String serverId) {
        Uri uri = Uri.parse(address);
        String scheme = uri.getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme)) return null;
        if (uri.getQueryParameter("t") == null && uri.getQueryParameter("p") == null) return null;

        Map<String, String> own = new TreeMap<>();
        for (String name : uri.getQueryParameterNames()) {
            if (!CREDENTIALS.contains(name)) own.put(name, String.valueOf(uri.getQueryParameter(name)));
        }
        return serverId + "|" + uri.getLastPathSegment() + "|" + own;
    }

    private static Uri logged(String what, String address) {
        if (BuildConfig.DEBUG) Log.d(TAG, what + ": " + Util.redactCredentials(address));
        return Uri.parse(address);
    }
}
