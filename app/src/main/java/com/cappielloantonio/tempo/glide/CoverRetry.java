package com.cappielloantonio.tempo.glide;

import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.RequestManager;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.Request;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.bumptech.glide.request.target.ViewTarget;

import java.util.ArrayDeque;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongUnaryOperator;

/**
 * Asks once more, about a second later, for a cover whose load failed in a way that may pass by
 * itself ({@link CoverFailures.Temporary}): the server's stand-in, a busy server or proxy, a dropped
 * connection. Almost every album has art, and the server usually has it by then. A second failure
 * leaves the placeholder until the cover is next drawn.
 */
final class CoverRetry implements RequestListener<Drawable> {
    /**
     * At most this many retries in {@link Budget#WINDOW_MS}, for every cover together: when many
     * fail at once the server itself is in trouble, and asking again would only add to it.
     */
    static final class Budget {
        static final int RETRIES = 10;
        static final long WINDOW_MS = 10_000;

        static final Budget SHARED = new Budget();

        private final ArrayDeque<Long> spent = new ArrayDeque<>();

        synchronized boolean take(long now) {
            while (!spent.isEmpty() && now - spent.peekFirst() >= WINDOW_MS) spent.removeFirst();
            if (spent.size() >= RETRIES) return false;
            spent.addLast(now);
            return true;
        }
    }

    /** Up to 30% more, so a screen of covers that failed together doesn't ask again together. */
    private static final LongUnaryOperator JITTER = delay -> delay + ThreadLocalRandom.current().nextLong(delay * 3 / 10 + 1);

    private final Handler main = new Handler(Looper.getMainLooper());
    private final RequestManager requests;
    private final Budget budget;
    private final LongUnaryOperator jitter;
    private boolean retried;

    CoverRetry(RequestManager requests) {
        this(requests, Budget.SHARED, JITTER);
    }

    CoverRetry(RequestManager requests, Budget budget, LongUnaryOperator jitter) {
        this.requests = requests;
        this.budget = budget;
        this.jitter = jitter;
    }

    @Override
    public boolean onLoadFailed(@Nullable GlideException e, @Nullable Object model, @NonNull Target<Drawable> target, boolean isFirstResource) {
        long delay = retryDelayMs(e);
        if (retried || delay < 0 || !(target instanceof ViewTarget)) return false;
        Request request = target.getRequest();
        if (request == null || !budget.take(SystemClock.uptimeMillis())) return false;

        retried = true;
        main.postDelayed(() -> {
            // The view may show another cover by now, or its page may be gone or stopped
            if (target.getRequest() != request || request.isCleared() || request.isRunning()
                    || request.isComplete() || requests.isPaused()) return;
            // As Glide restarts failed requests when the network comes back
            request.clear();
            request.begin();
        }, jitter.applyAsLong(delay));
        return false;
    }

    @Override
    public boolean onResourceReady(@NonNull Drawable resource, @NonNull Object model, Target<Drawable> target, @NonNull DataSource dataSource, boolean isFirstResource) {
        return false;
    }

    /** How long to wait before asking again, or -1 when the failure won't pass by itself. */
    static long retryDelayMs(@Nullable GlideException e) {
        if (e == null) return -1;
        long delay = -1;
        for (Throwable cause : e.getRootCauses()) {
            if (cause instanceof CoverFailures.Temporary) {
                delay = Math.max(delay, ((CoverFailures.Temporary) cause).delayMs);
            }
        }
        return delay;
    }
}
