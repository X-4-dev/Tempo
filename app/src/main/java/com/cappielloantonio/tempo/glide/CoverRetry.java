package com.cappielloantonio.tempo.glide;

import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.RequestManager;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.Request;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.bumptech.glide.request.target.ViewTarget;
import com.cappielloantonio.tempo.util.Util;

import java.util.ArrayDeque;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongUnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asks once more, about a second later, for a cover whose load failed in a way that may pass by
 * itself ({@link CoverFailures.Temporary}): the server's stand-in, a busy server or proxy, a dropped
 * connection. Almost every album has art, and the server usually has it by then. A second failure
 * leaves the placeholder until the cover is next drawn.
 */
final class CoverRetry implements RequestListener<Drawable> {
    private static final String TAG = "CoverRetry";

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
        if (retried || delay < 0) {
            Log.d(TAG, (retried ? "A cover failed again" : "A cover failed") + coverId(model) + ": " + causes(e));
            return false;
        }
        if (!(target instanceof ViewTarget)) return false;
        Request request = target.getRequest();
        if (request == null) return false;
        if (!budget.take(SystemClock.uptimeMillis())) {
            Log.d(TAG, "Not asking again for a cover" + coverId(model) + ", too many failed just now: " + reason(e));
            return false;
        }

        retried = true;
        long wait = jitter.applyAsLong(delay);
        Log.d(TAG, "Asking again for a cover" + coverId(model) + " in " + wait + " ms: " + reason(e));
        main.postDelayed(() -> {
            // The view may show another cover by now, or its page may be gone or stopped
            if (target.getRequest() != request || request.isCleared() || request.isRunning()
                    || request.isComplete() || requests.isPaused()) return;
            Log.d(TAG, "Asking again for a cover" + coverId(model) + " now");
            // As Glide restarts failed requests when the network comes back
            request.clear();
            request.begin();
        }, wait);
        return false;
    }

    @Override
    public boolean onResourceReady(@NonNull Drawable resource, @NonNull Object model, Target<Drawable> target, @NonNull DataSource dataSource, boolean isFirstResource) {
        if (retried) Log.d(TAG, "A cover came on the second try" + coverId(model));
        return false;
    }

    /** " al-…": the cover's id from its address (the id alone; the credentials beside it are left out). */
    private static String coverId(@Nullable Object model) {
        if (!(model instanceof String)) return "";
        Matcher id = COVER_ID.matcher((String) model);
        return id.find() ? " " + id.group(1) : "";
    }

    private static final Pattern COVER_ID = Pattern.compile("[?&]id=([^&]+)");

    /** Each root cause's class and message, so a failure can be told apart in the log; credentials masked. */
    private static String causes(@Nullable GlideException e) {
        if (e == null) return "";
        StringBuilder text = new StringBuilder();
        for (Throwable cause : e.getRootCauses()) {
            String message = Util.redactCredentials(String.valueOf(cause.getMessage()));
            if (text.length() > 0) text.append("; ");
            text.append(cause.getClass().getSimpleName()).append(": ").append(message);
        }
        return text.toString();
    }

    /** The temporary failure's own message: the cover's address, with its credentials, is left out. */
    private static String reason(GlideException e) {
        for (Throwable cause : e.getRootCauses()) {
            if (cause instanceof CoverFailures.Temporary) return cause.getMessage();
        }
        return "";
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
