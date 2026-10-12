package com.cappielloantonio.tempo.repository;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.Starred2;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Loads getStarred2 once for everything that asks for it at about the same time. Home has up to six
 * sections built from starred items, and each used to send its own request for every starred song,
 * album and artist, a large answer on a big collection.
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

    interface MainThread {
        void post(Runnable task);

        void postDelayed(Runnable task, long delayMs);
    }

    private static final StarredLoader INSTANCE = new StarredLoader(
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

    public static StarredLoader getInstance() {
        return INSTANCE;
    }

    private final Request request;
    private final MainThread mainThread;

    private final List<Consumer<Starred2>> waiting = new ArrayList<>();
    private boolean requestSent = false;
    // Bumped when stars change, so an answer to a request sent before then is dropped.
    private int generation = 0;
    private Starred2 answer = null;

    StarredLoader(Request request, MainThread mainThread) {
        this.request = request;
        this.mainThread = mainThread;
    }

    /** Calls onLoaded with the starred items, unless the request fails. */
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

        request.send(new Callback<ApiResponse>() {
            @Override
            public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                Starred2 starred = response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse() != null
                        ? response.body().getSubsonicResponse().getStarred2()
                        : null;
                finish(sentGeneration, starred);
            }

            @Override
            public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                finish(sentGeneration, null);
            }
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
                mainThread.postDelayed(() -> release(starred), SHARE_FOR_MS);
            }
        }

        if (starred == null) return;
        for (Consumer<Starred2> onLoaded : answered) onLoaded.accept(starred);
    }

    /** Ends the window for this answer, unless a newer one has replaced it. */
    private synchronized void release(Starred2 starred) {
        if (answer == starred) answer = null;
    }
}
