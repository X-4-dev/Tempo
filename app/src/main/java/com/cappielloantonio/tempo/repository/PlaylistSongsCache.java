package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;
import com.cappielloantonio.tempo.util.AppExecutors;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The songs last loaded for each playlist, kept on disk, so a large playlist's page shows them at
 * once, even after a restart, while the server sends the current ones. A cold getPlaylist for 2,000
 * songs (2.5 MB) took the server 8 s. One file per server, user and playlist in the cache folder, the
 * least recently used removed past 50 MB. Files are read and written on a thread of their own and
 * answered on the main thread.
 */
public final class PlaylistSongsCache {
    private static final String TAG = "PlaylistSongsCache";
    @VisibleForTesting
    static long maxBytes = 50L * 1024 * 1024;

    // Dates as milliseconds, so they come back exactly as they were
    private static final Gson gson = new GsonBuilder()
            .registerTypeAdapter(Date.class, (JsonSerializer<Date>) (date, type, context) -> new JsonPrimitive(date.getTime()))
            .registerTypeAdapter(Date.class, (JsonDeserializer<Date>) (json, type, context) -> new Date(json.getAsLong()))
            .create();
    private static final Type SONGS = new TypeToken<List<Child>>() {}.getType();

    @VisibleForTesting
    static Executor files = AppExecutors.serial("playlist-songs-cache");
    @VisibleForTesting
    static Executor mainThread = new Handler(Looper.getMainLooper())::post;
    @VisibleForTesting
    static File folder;

    private PlaylistSongsCache() {}

    private static File folder() {
        File dir = folder != null ? folder : new File(App.getContext().getCacheDir(), "playlist-songs");
        if (!dir.exists() && !dir.mkdirs()) Log.w(TAG, "can't create " + dir);
        return dir;
    }

    // One file per server, user and playlist (playlists are a user's: keyed by server alone, a second
    // account on the same server was shown the first one's songs; code health NET-3); ids are made
    // safe for a file name
    private static File file(String playlistId) {
        String name = (Preferences.getServerId() + "_" + Preferences.getUser() + "_" + playlistId).replaceAll("[^A-Za-z0-9_-]", "_");
        return new File(folder(), name + ".json");
    }

    /** The songs kept for {@code playlistId}, or null when there are none or they can't be read. */
    public static void read(String playlistId, @NonNull Consumer<List<Child>> onSongs) {
        files.execute(() -> {
            List<Child> songs = null;
            try {
                songs = readNow(playlistId);
            } catch (RuntimeException e) {
                // A kept copy is only a head start; never let it take the app down
                Log.w(TAG, "can't read the songs kept for " + playlistId, e);
            }
            List<Child> answer = songs;
            mainThread.execute(() -> onSongs.accept(answer));
        });
    }

    @Nullable
    private static List<Child> readNow(String playlistId) {
        File file = file(playlistId);
        if (!file.exists()) return null;

        try (Reader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            List<Child> songs = gson.fromJson(reader, SONGS);
            // Recently used: kept longest when the folder is trimmed
            file.setLastModified(System.currentTimeMillis());
            return songs;
        } catch (Exception e) {
            Log.w(TAG, "can't read " + file + ", dropping it", e);
            file.delete();
            return null;
        }
    }

    /** Keeps {@code songs} as the playlist's last loaded songs. */
    public static void write(String playlistId, List<Child> songs) {
        // A copy: the caller's list may change while this is written
        List<Child> copy = new ArrayList<>(songs);
        files.execute(() -> {
            try {
                writeNow(playlistId, copy);
            } catch (RuntimeException e) {
                Log.w(TAG, "can't keep the songs of " + playlistId, e);
            }
        });
    }

    private static void writeNow(String playlistId, List<Child> songs) {
        File file = file(playlistId);
        File partial = new File(file.getPath() + ".part");
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(partial), StandardCharsets.UTF_8)) {
            gson.toJson(songs, SONGS, writer);
        } catch (Exception e) {
            Log.w(TAG, "can't write " + file, e);
            partial.delete();
            return;
        }
        // Whole or not at all: a reader never sees a half-written file
        if (!partial.renameTo(file)) {
            file.delete();
            if (!partial.renameTo(file)) partial.delete();
        }
        trim();
    }

    /** Forgets the playlist's songs, such as when it is deleted. */
    public static void forget(String playlistId) {
        files.execute(() -> {
            try {
                file(playlistId).delete();
            } catch (RuntimeException e) {
                Log.w(TAG, "can't forget the songs of " + playlistId, e);
            }
        });
    }

    private static void trim() {
        File[] kept = folder().listFiles((dir, name) -> name.endsWith(".json"));
        if (kept == null) return;

        long total = 0;
        for (File file : kept) total += file.length();
        if (total <= maxBytes) return;

        Arrays.sort(kept, Comparator.comparingLong(File::lastModified));
        for (File file : kept) {
            if (total <= maxBytes) break;
            total -= file.length();
            file.delete();
        }
    }
}
