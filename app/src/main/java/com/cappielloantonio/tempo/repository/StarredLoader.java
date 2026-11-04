package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;

import android.os.Handler;
import android.os.Looper;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.read.LocalListeningLists;
import com.cappielloantonio.tempo.library.read.LocalStarred;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.Starred2;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import retrofit2.Callback;

/**
 * Loads getStarred2 once for everything that asks for it at about the same time. Home has up to six
 * sections built from starred items, and each used to send its own request for every starred song,
 * album and artist, a large answer on a big collection.
 * Once a listening check has stored the loves, they come from the local copy instead.
 *
 * Callers get the same lists, so they copy them before shuffling or keeping a part of them. Answers
 * always arrive on the main thread, as Retrofit's did.
 */
public final class StarredLoader {
    /**
     * How long an answer is shared. Long enough to cover the sections of one Home load, short
     * enough not to show old stars, and the answer is not kept in memory after it.
     */
    static final long SHARE_FOR_MS = 10_000;

    interface Request {
        void send(Callback<ApiResponse> callback);
    }

    /** The loves from the local copy, answered on the main thread: null when it can't tell (no listening check yet). */
    interface LocalRead {
        void read(Consumer<Starred2> onAnswer);
    }

    interface MainThread {
        void post(Runnable task);

        void postDelayed(Runnable task, long delayMs);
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
            new MainThread() {
                private final Handler handler = new Handler(Looper.getMainLooper());

                @Override
                public void post(Runnable task) {
                    handler.post(task);
                }

                @Override
                public void postDelayed(Runnable task, long delayMs) {
                    handler.postDelayed(task, delayMs);
                }
            });

    // Another account's starred lists aren't this one's (code health NET-2, NET-3): dropped and,
    // for a load waiting, asked again of the new account
    static {
        com.cappielloantonio.tempo.util.AccountScope.onSwitch(() -> INSTANCE.invalidate());
    }

    @NonNull
    public static StarredLoader getInstance() {
        return INSTANCE;
    }

    private final LocalRead local;
    private final Request request;
    private final MainThread mainThread;

    private final List<Consumer<Starred2>> waiting = new ArrayList<>();
    private boolean requestSent = false;
    // Bumped when stars change, so an answer to a request sent before then is dropped.
    private int generation = 0;
    private Starred2 answer = null;

    StarredLoader(Request request, MainThread mainThread) {
        this(onAnswer -> onAnswer.accept(null), request, mainThread);
    }

    StarredLoader(LocalRead local, Request request, MainThread mainThread) {
        this.local = local;
        this.request = request;
        this.mainThread = mainThread;
    }

    /** Calls onLoaded once: with the starred items, or with null when the request fails. */
    public void load(Consumer<Starred2> onLoaded) {
        Starred2 shared;
        synchronized (this) {
            shared = answer;
            if (shared == null) {
                waiting.add(onLoaded);
                if (requestSent) return;
                requestSent = true;
            }
        }

        if (shared != null) {
            mainThread.post(() -> onLoaded.accept(shared));
        } else {
            send();
        }
    }

    /** Drops the shared answer. Called when something is starred or unstarred, or the server changes. */
    public void invalidate() {
        boolean resend;
        synchronized (this) {
            generation++;
            answer = null;
            resend = !waiting.isEmpty();
            requestSent = resend;
        }

        if (resend) send();
    }

    private void send() {
        int sentGeneration;
        synchronized (this) {
            sentGeneration = generation;
        }

        // The local copy's loves once a listening check has stored them (FOLLOWUPS 1.13, 2): no request
        // at start-up, and they show offline
        local.read(stored -> {
            if (stored != null) finish(sentGeneration, stored);
            else request.send(SubsonicCallbacks.onAnswer(response -> finish(sentGeneration, response != null ? response.getStarred2() : null)));
        });
    }

    private void finish(int sentGeneration, Starred2 starred) {
        List<Consumer<Starred2>> answered;
        synchronized (this) {
            if (sentGeneration != generation) return;

            requestSent = false;
            answered = new ArrayList<>(waiting);
            waiting.clear();
            if (starred != null) {
                answer = starred;
                // Local lists take their stars from the last answer (plan deviation 11)
                LocalStarred.remember(starred);
                mainThread.postDelayed(() -> release(starred), SHARE_FOR_MS);
            }
        }

        // A failure answers null to everyone waiting: they ask again next time
        for (Consumer<Starred2> onLoaded : answered) onLoaded.accept(starred);
    }

    /** Ends the window for this answer, unless a newer one has replaced it. */
    private synchronized void release(Starred2 starred) {
        if (answer == starred) answer = null;
    }
}
