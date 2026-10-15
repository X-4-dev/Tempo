package com.cappielloantonio.tempo.repository;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient;
import com.cappielloantonio.tempo.subsonic.models.Indexes;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * A music folder's artist index, kept in memory and on disk so its page opens at once.
 *
 * The index is the whole artist list: 35,000 artists and 10.7 MB (3.8 MB compressed) on the
 * owner's server, which took 3 to 5 s to arrive on every visit. Kept, it is shown straight away and
 * checked with the server's ifModifiedSince, which answers in a few hundred bytes when nothing
 * changed (Navidrome: since the last scan). Only what the app reads of it is kept (each artist's id
 * and name), a few MB in memory and about 1 MB on disk.
 *
 * {@link #prefetch} loads it in the background lane after the Library page's samples; a page opened
 * while that is under way hurries it along instead of asking again. Kept per server, user and
 * folder, so one account's index is never shown for another. Main thread only.
 */
public class MusicIndexCache {
    private static final String TAG = "MusicIndexCache";

    // Replaced in tests
    static Executor files = Executors.newSingleThreadExecutor();
    static Executor mainThread = new Handler(Looper.getMainLooper())::post;
    static Runnable promoteBackground = SubsonicHttpClient::promoteBackground;

    // Dates as milliseconds: Gson's default format depends on the locale and doesn't read back
    private static final Gson gson = new GsonBuilder()
            .registerTypeAdapter(Date.class, new TypeAdapter<Date>() {
                @Override
                public void write(JsonWriter out, Date value) throws IOException {
                    out.value(value.getTime());
                }

                @Override
                public Date read(JsonReader in) throws IOException {
                    return new Date(in.nextLong());
                }
            }.nullSafe())
            .create();

    private static MusicIndexCache instance;

    private final File folder;
    private final Map<String, Entry> entries = new HashMap<>();

    private static class Entry {
        final MutableLiveData<Indexes> live = new MutableLiveData<>();
        // What live shows, from disk or the server
        Indexes indexes;
        boolean diskRead;
        // Answered by the server in this run
        boolean checked;
        boolean asking;
        boolean askingInBackground;
    }

    MusicIndexCache(File folder) {
        this.folder = folder;
    }

    public static MusicIndexCache getInstance() {
        if (instance == null) instance = new MusicIndexCache(new File(App.getContext().getCacheDir(), "indexes"));
        return instance;
    }

    /** For the folder's page: the kept index at once if there is one, checked with the server. */
    public LiveData<Indexes> get(@Nullable String folderId) {
        String key = keyOf(folderId);
        Entry entry = entryFor(key);
        if (entry.asking) {
            if (entry.askingInBackground) {
                // Someone is waiting now: the rest of the load is theirs
                entry.askingInBackground = false;
                promoteBackground.run();
            }
        } else {
            load(key, folderId, entry, false);
        }
        return entry.live;
    }

    /** Loads the index ahead of its page, in the background lane, unless this run already has. */
    public void prefetch(@Nullable String folderId) {
        String key = keyOf(folderId);
        Entry entry = entryFor(key);
        if (entry.asking || entry.checked) return;

        load(key, folderId, entry, true);
    }

    private Entry entryFor(String key) {
        Entry entry = entries.get(key);
        if (entry == null) {
            entry = new Entry();
            entries.put(key, entry);
        }
        return entry;
    }

    private void load(String key, @Nullable String folderId, Entry entry, boolean background) {
        entry.asking = true;
        entry.askingInBackground = background;
        if (entry.indexes != null || entry.diskRead) {
            ask(key, folderId, entry);
            return;
        }

        entry.diskRead = true;
        File file = fileOf(key);
        files.execute(() -> {
            Indexes saved = read(file);
            mainThread.execute(() -> {
                if (saved != null && entry.indexes == null) show(entry, saved);
                ask(key, folderId, entry);
            });
        });
    }

    private void ask(String key, @Nullable String folderId, Entry entry) {
        Long since = entry.indexes != null ? entry.indexes.getLastModified() : null;
        Runnable send = () -> App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getIndexes(folderId, since)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    entry.asking = false;
                    if (response == null || response.getIndexes() == null) return;

                    entry.checked = true;
                    Indexes answer = response.getIndexes();
                    // Any part of it: a folder whose top level holds only files answers "child" alone
                    boolean changed = notEmpty(answer.getIndices()) || notEmpty(answer.getChildren()) || notEmpty(answer.getShortcuts());
                    // An empty answer to a check means nothing changed; to a first ask, an empty library
                    if (changed || entry.indexes == null) {
                        show(entry, answer);
                        files.execute(() -> write(fileOf(key), answer));
                    }
                }, () -> entry.asking = false));

        if (entry.askingInBackground) {
            SubsonicHttpClient.runInBackground(send);
        } else {
            send.run();
        }
    }

    private static boolean notEmpty(@Nullable java.util.List<?> list) {
        return list != null && !list.isEmpty();
    }

    private static void show(Entry entry, Indexes indexes) {
        entry.indexes = indexes;
        entry.live.setValue(indexes);
    }

    private static String keyOf(@Nullable String folderId) {
        return Preferences.getServer() + "\n" + Preferences.getUser() + "\n" + (folderId != null ? folderId : "");
    }

    private File fileOf(String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder();
            for (int i = 0; i < 16; i++) name.append(String.format("%02x", digest[i]));
            return new File(folder, name + ".json.gz");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Nullable
    private static Indexes read(File file) {
        if (!file.exists()) return null;

        try (Reader reader = new InputStreamReader(new GZIPInputStream(new FileInputStream(file)), StandardCharsets.UTF_8)) {
            return gson.fromJson(reader, Indexes.class);
        } catch (Exception e) {
            Log.w(TAG, "Kept index unreadable, asking the server for it", e);
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            return null;
        }
    }

    private static void write(File file, Indexes indexes) {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return;

        // Written beside it, then moved in place, so a write cut short never leaves half a file
        File partial = new File(file.getPath() + ".part");
        try (Writer writer = new OutputStreamWriter(new GZIPOutputStream(new FileOutputStream(partial)), StandardCharsets.UTF_8)) {
            gson.toJson(indexes, writer);
        } catch (Exception e) {
            Log.w(TAG, "Couldn't keep the index", e);
            //noinspection ResultOfMethodCallIgnored
            partial.delete();
            return;
        }
        // Android replaces the old file in one step; where rename won't replace (Windows, for the
        // unit tests), the old one goes first
        if (!partial.renameTo(file) && !(file.delete() && partial.renameTo(file))) {
            //noinspection ResultOfMethodCallIgnored
            partial.delete();
        }
    }
}
