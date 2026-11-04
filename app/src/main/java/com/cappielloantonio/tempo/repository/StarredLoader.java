package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.read.LocalListeningLists;
import com.cappielloantonio.tempo.library.read.LocalStarred;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.Starred2;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;
import com.cappielloantonio.tempo.util.AnswerCache;

import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import retrofit2.Callback;

/**
 * Loads getStarred2 once for everything that asks for it at about the same time. Home has up to six
 * sections built from starred items, and each used to send its own request for every starred song,
 * album and artist, a large answer on a big collection.
 * Once a listening check has stored the loves, they come from the local copy instead.
 *
 * Callers get the same lists, so they copy them before shuffling or keeping a part of them. Answers
 * always arrive on the main thread, as Retrofit's did. The sharing is an {@link AnswerCache}
 * (code health DATA-9).
 */
public final class StarredLoader {
    /** How long an answer is shared: long enough to cover the sections of one Home load, short enough not to show old stars. */
    static final long SHARE_FOR_MS = 10_000;

    interface Request {
        void send(Callback<ApiResponse> callback);
    }

    /** The loves from the local copy, answered on the main thread: null when it can't tell (no listening check yet). */
    interface LocalRead {
        void read(Consumer<Starred2> onAnswer);
    }

    private static final StarredLoader INSTANCE = new StarredLoader(
            onAnswer -> {
                LocalLibrary library = LocalLibrary.get();
                LibraryDatabase db = library.database();
                if (db == null) {
                    onAnswer.accept(null);
                    return;
                }
                library.read(() -> Optional.ofNullable(LocalListeningLists.starred(db)), local -> onAnswer.accept(local.orElse(null)), () -> onAnswer.accept(null));
            },
            callback -> App.getSubsonicClientInstance(false).getAlbumSongListClient().getStarred2().enqueue(callback),
            new Handler(Looper.getMainLooper())::post,
            SystemClock::elapsedRealtime);

    @NonNull
    public static StarredLoader getInstance() {
        return INSTANCE;
    }

    private final AnswerCache<Starred2> starred;

    StarredLoader(Request request, Executor mainThread, LongSupplier clock) {
        this(onAnswer -> onAnswer.accept(null), request, mainThread, clock);
    }

    StarredLoader(LocalRead local, Request request, Executor mainThread, LongSupplier clock) {
        // The local copy's loves once a listening check has stored them (FOLLOWUPS 1.13, 2): no request
        // at start-up, and they show offline. Local lists take their stars from the last answer (plan
        // deviation 11). Another account's starred lists aren't this one's (NET-2, NET-3).
        starred = new AnswerCache<Starred2>(SHARE_FOR_MS, clock, mainThread,
                onAnswer -> local.read(stored -> {
                    if (stored != null) onAnswer.accept(stored);
                    else request.send(SubsonicCallbacks.onAnswer(response -> onAnswer.accept(response != null ? response.getStarred2() : null)));
                }),
                LocalStarred::remember).clearedOnAccountSwitch();
    }

    /** Calls onLoaded once: with the starred items, or with null when the request fails. */
    public void load(Consumer<Starred2> onLoaded) {
        starred.get(onLoaded);
    }

    /** Drops the shared answer. Called when something is starred or unstarred, or the server changes. */
    public void invalidate() {
        starred.invalidate();
    }

    /** Forgets the shared answer and those waiting: for a test (see {@link AnswerCache#reset}). */
    @VisibleForTesting
    public void reset() {
        starred.reset();
    }
}
