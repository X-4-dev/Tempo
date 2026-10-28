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
import com.bumptech.glide.load.Option;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.Request;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.bumptech.glide.request.target.ViewTarget;
import com.cappielloantonio.tempo.util.Util;

import java.io.InterruptedIOException;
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
 *
 * An artist photo ({@link #forArtistPhoto}) is waited for longer: few artists have one in their
 * folders, so the server usually looks it up online first, and a list of new artists' photos
 * comes in over several seconds. It is asked for again up to {@link #ARTIST_PHOTO_WAITS_MS}'s
 * length times, a timeout included, on a budget of its own.
 */
final class CoverRetry implements RequestListener<Drawable> {
    private static final String TAG = "CoverRetry";

    /**
     * Set on an artist photo's request (CustomGlideRequest): it waits longer for the server
     * (SubsonicHttpClient.artistPhotoClient) and is asked for again as {@link #forArtistPhoto}.
     */
    static final Option<Boolean> ARTIST_PHOTO =
            Option.memory("com.cappielloantonio.tempo.glide.CoverRetry.ArtistPhoto", false);

    /** The waits before each new try for an artist photo: 30 s in all, besides the tries themselves. */
    static final long[] ARTIST_PHOTO_WAITS_MS = {2_000, 4_000, 8_000, 16_000};

    /**
     * At most this many retries in {@link Budget#WINDOW_MS}, for every cover together: when many
     * fail at once the server itself is in trouble, and asking again would only add to it.
     */
    static final class Budget {
        static final int RETRIES = 10;
        static final long WINDOW_MS = 10_000;

        static final Budget SHARED = new Budget();
        /** A screen of artists whose photos the server is still looking up all fail together. */
        static final Budget ARTIST_PHOTOS = new Budget(30);

        private final int retries;
        private final ArrayDeque<Long> spent = new ArrayDeque<>();

        Budget() {
            this(RETRIES);
        }

        Budget(int retries) {
            this.retries = retries;
        }

        synchronized boolean take(long now) {
            while (!spent.isEmpty() && now - spent.peekFirst() >= WINDOW_MS) spent.removeFirst();
            if (spent.size() >= retries) return false;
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
    private final boolean artistPhoto;
    private int tries;
    /** The request was last started by us, not drawn again (see onLoadFailed). Main thread only. */
    private boolean ourTry;

    CoverRetry(RequestManager requests) {
        this(requests, Budget.SHARED, JITTER);
    }

    CoverRetry(RequestManager requests, Budget budget, LongUnaryOperator jitter) {
        this(requests, budget, jitter, false);
    }

    CoverRetry(RequestManager requests, Budget budget, LongUnaryOperator jitter, boolean artistPhoto) {
        this.requests = requests;
        this.budget = budget;
        this.jitter = jitter;
        this.artistPhoto = artistPhoto;
    }

    static CoverRetry forArtistPhoto(RequestManager requests) {
        return new CoverRetry(requests, Budget.ARTIST_PHOTOS, JITTER, true);
    }

    @Override
    public boolean onLoadFailed(@Nullable GlideException e, @Nullable Object model, @NonNull Target<Drawable> target, boolean isFirstResource) {
        // A row drawn again restarts its failed request, this listener and its count included: that
        // is a new draw, so it gets its tries again, as a cover is asked for again when next drawn
        if (!ourTry) tries = 0;
        ourTry = false;
        long delay = artistPhoto ? artistPhotoDelayMs(e, tries) : (tries == 0 ? retryDelayMs(e) : -1);
        if (delay < 0) {
            Log.d(TAG, (tries > 0 ? "A cover failed again" : "A cover failed") + coverId(model) + ": " + causes(e));
            return false;
        }
        if (!(target instanceof ViewTarget)) return false;
        Request request = target.getRequest();
        if (request == null) return false;
        if (!budget.take(SystemClock.uptimeMillis())) {
            Log.d(TAG, "Not asking again for a cover" + coverId(model) + ", too many failed just now: " + reason(e));
            return false;
        }

        tries++;
        long wait = jitter.applyAsLong(delay);
        Log.d(TAG, "Asking again for a cover" + coverId(model) + " in " + wait + " ms: " + reason(e));
        main.postDelayed(() -> {
            // The view may show another cover by now, or its page may be gone or stopped
            if (target.getRequest() != request || request.isCleared() || request.isRunning()
                    || request.isComplete() || requests.isPaused()) return;
            Log.d(TAG, "Asking again for a cover" + coverId(model) + " now");
            ourTry = true;
            // As Glide restarts failed requests when the network comes back
            request.clear();
            request.begin();
        }, wait);
        return false;
    }

    @Override
    public boolean onResourceReady(@NonNull Drawable resource, @NonNull Object model, Target<Drawable> target, @NonNull DataSource dataSource, boolean isFirstResource) {
        if (tries > 0) Log.d(TAG, "A cover came on try " + (tries + 1) + coverId(model));
        ourTry = false;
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
        return timedOut(e) ? "The server took too long" : "";
    }

    /**
     * How long to wait before asking for an artist photo again after {@code tries} new tries, or -1
     * when the failure won't pass by itself or the tries are spent. A timeout is waited out too: a
     * photo the server is still looking up or resizing can take longer than the image client waits.
     */
    static long artistPhotoDelayMs(@Nullable GlideException e, int tries) {
        if (e == null || tries >= ARTIST_PHOTO_WAITS_MS.length) return -1;
        long delay = retryDelayMs(e);
        if (delay < 0 && !timedOut(e)) return -1;
        return Math.max(delay, ARTIST_PHOTO_WAITS_MS[tries]);
    }

    /** Whether the server took longer to answer than the image client waits. */
    private static boolean timedOut(GlideException e) {
        for (Throwable cause : e.getRootCauses()) {
            if (cause instanceof InterruptedIOException) return true;
        }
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
