package com.cappielloantonio.tempo.subsonic;

import com.cappielloantonio.tempo.subsonic.api.albumsonglist.AlbumSongListService;
import com.cappielloantonio.tempo.subsonic.api.bookmarks.BookmarksService;
import com.cappielloantonio.tempo.subsonic.api.browsing.BrowsingService;
import com.cappielloantonio.tempo.subsonic.api.mediaannotation.MediaAnnotationService;
import com.cappielloantonio.tempo.subsonic.api.mediaretrieval.MediaRetrievalService;
import com.cappielloantonio.tempo.subsonic.api.open.OpenService;
import com.cappielloantonio.tempo.subsonic.api.playlist.PlaylistService;
import com.cappielloantonio.tempo.subsonic.api.sharing.SharingService;
import com.cappielloantonio.tempo.subsonic.api.sonic.SonicService;
import com.cappielloantonio.tempo.subsonic.api.system.SystemService;
import com.cappielloantonio.tempo.subsonic.base.Version;
import com.cappielloantonio.tempo.subsonic.utils.EmptyDateTypeAdapter;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import okhttp3.HttpUrl;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/**
 * One server address with one login: the Subsonic API's services for it.
 *
 * <p>Code health NET-1: every service of every Subsonic shares one Gson and one call factory (so one
 * dispatcher and its request limit, and the background lane), and a Subsonic builds one Retrofit for
 * its address. Each of ten client wrappers used to build a Retrofit, a Gson and a dispatcher of its
 * own, on every address switch. The credentials and client parameters ({@link #getParams()}) are
 * added to each request by the call factory, so the services take only their own parameters.
 */
public class Subsonic {
    private static final Version API_MAX_VERSION = Version.of("1.15.0");

    private static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(Date.class, new EmptyDateTypeAdapter())
            .setLenient()
            .create();
    private static final GsonConverterFactory CONVERTER = GsonConverterFactory.create(GSON);

    private final Version apiVersion = API_MAX_VERSION;
    private final SubsonicPreferences preferences;
    private final Map<String, String> params;
    private volatile Retrofit retrofit;
    private final Map<Class<?>, Object> services = new HashMap<>();

    public Subsonic(SubsonicPreferences preferences) {
        this.preferences = preferences;
        this.params = Collections.unmodifiableMap(params(preferences, apiVersion));
    }

    public Version getApiVersion() {
        return apiVersion;
    }

    private Retrofit retrofit() {
        Retrofit built = retrofit;
        if (built == null) {
            synchronized (this) {
                built = retrofit;
                if (built == null) {
                    built = new Retrofit.Builder()
                            .baseUrl(baseUrl())
                            .addConverterFactory(CONVERTER)
                            .callFactory(SubsonicHttpClient.withParams(params))
                            .build();
                    retrofit = built;
                }
            }
        }
        return built;
    }

    @SuppressWarnings("unchecked")
    private synchronized <T> T service(Class<T> type) {
        return (T) services.computeIfAbsent(type, t -> retrofit().create(t));
    }

    public SystemService getSystemClient() {
        return service(SystemService.class);
    }

    public BrowsingService getBrowsingClient() {
        return service(BrowsingService.class);
    }

    public MediaRetrievalService getMediaRetrievalClient() {
        return service(MediaRetrievalService.class);
    }

    public PlaylistService getPlaylistClient() {
        return service(PlaylistService.class);
    }

    public AlbumSongListService getAlbumSongListClient() {
        return service(AlbumSongListService.class);
    }

    public MediaAnnotationService getMediaAnnotationClient() {
        return service(MediaAnnotationService.class);
    }

    public BookmarksService getBookmarksClient() {
        return service(BookmarksService.class);
    }

    public SharingService getSharingClient() {
        return service(SharingService.class);
    }

    public OpenService getOpenClient() {
        return service(OpenService.class);
    }

    public SonicService getSonicClient() {
        return service(SonicService.class);
    }

    // Retrofit's base: the server's, or, signed out (no address), one that can't be reached, so a
    // late request fails as unanswered instead of throwing where it was made
    private HttpUrl baseUrl() {
        HttpUrl url = HttpUrl.parse(getUrl());
        return url != null ? url : HttpUrl.get("http://signed-out.invalid/rest/");
    }

    public String getUrl() {
        return restUrl(preferences.getServerUrl());
    }

    /** The API's base for the server address {@code serverUrl}: {@code serverUrl/rest/}. */
    public static String restUrl(String serverUrl) {
        String url = serverUrl + "/rest/";
        return url.replace("//rest", "/rest");
    }

    /** The credentials and client parameters every request carries (u, s, t, v, c, f). Read-only. */
    public Map<String, String> getParams() {
        return params;
    }

    private static Map<String, String> params(SubsonicPreferences preferences, Version apiVersion) {
        Map<String, String> params = new HashMap<>();
        params.put("u", preferences.getUsername());

        SubsonicPreferences.SubsonicAuthentication auth = preferences.getAuthentication();
        if (auth != null) {
            if (auth.getSalt() != null)
                params.put("s", auth.getSalt());
            if (auth.getToken() != null)
                params.put("t", auth.getToken());
        }

        params.put("v", apiVersion.getVersionString());
        params.put("c", preferences.getClientName());
        params.put("f", "json");

        return params;
    }
}
