package com.cappielloantonio.tempo.service;

import com.cappielloantonio.tempo.AppContainer;

import com.cappielloantonio.tempo.util.AppExecutors;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.annotation.VisibleForTesting;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionResult;
import androidx.media3.session.SessionToken;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.model.Chronology;
import com.cappielloantonio.tempo.model.QueueInfo;
import com.cappielloantonio.tempo.model.QueueResume;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.ChronologyRepository;
import com.cappielloantonio.tempo.repository.QueueRepository;
import com.cappielloantonio.tempo.repository.SongRepository;
import com.cappielloantonio.tempo.sonic.SonicAnswer;
import com.cappielloantonio.tempo.sonic.SonicRepository;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.MappingUtil;
import com.cappielloantonio.tempo.repository.RatingRepository;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import com.google.common.util.concurrent.SettableFuture;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

public class MediaManager {
    private static final String TAG = "MediaManager";

    // Maps songs to media items and writes the queue table off the main thread. Single-threaded,
    // so queue operations finish in the order they were asked for. Tests replace both executors.
    @VisibleForTesting
    static Executor backgroundExecutor = logFailures(AppExecutors.serial("media-queue"));
    @VisibleForTesting
    static Executor mainThread = new Handler(Looper.getMainLooper())::post;

    static final int GENRE_MIX_SIZE = 50;
    /** Songs Continuous Play asks AudioMuse for when the queue runs out. */
    static final int CONTINUOUS_PLAY_SIZE = 10;

    // A queue command that fails on the background thread (a song that won't map) is logged and
    // dropped: thrown there, it ended the app
    private static Executor logFailures(Executor executor) {
        return task -> executor.execute(() -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                Log.e(TAG, "Queue command failed", e);
            }
        });
    }

    /**
     * A browser connected to the playback service; the caller releases it with {@link #release}.
     * Screens don't call this: they share their activity's ({@code ui.activity.base.PlayerConnection}).
     *
     * Until the app's first frame is drawn ({@link #firstFrameDrawn}) the connection waits, unless the
     * service already runs: connecting creates MediaService on the main thread (158 ms), and the
     * start-up screen's seven browsers made it before the first frame (code health PERF-3, ST-3).
     * The future is handed out at once, as before, and completes once connected; one released
     * before that never connects. The wait ends after {@link #CONNECT_WAIT_MS} in any case.
     */
    @OptIn(markerClass = UnstableApi.class)
    public static ListenableFuture<MediaBrowser> connectBrowser(Context context) {
        synchronized (connectGate) {
            if (!connectHeld || MediaService.isRunning()) return realConnector.apply(context);
            SettableFuture<MediaBrowser> later = SettableFuture.create();
            heldConnects.add(() -> {
                // Released meanwhile: nothing to connect. Cancelling later cancels the connection too
                if (!later.isCancelled()) later.setFuture(realConnector.apply(context));
            });
            if (heldConnects.size() == 1) connectGateHandler().postDelayed(MediaManager::firstFrameDrawn, CONNECT_WAIT_MS);
            return later;
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private static ListenableFuture<MediaBrowser> buildBrowser(Context context) {
        return buildBrowser(context, new ComponentName(context, MediaService.class));
    }

    @OptIn(markerClass = UnstableApi.class)
    @VisibleForTesting
    static ListenableFuture<MediaBrowser> buildBrowser(Context context, ComponentName service) {
        SessionToken token;
        try {
            token = new SessionToken(context, service);
        } catch (IllegalArgumentException e) {
            // The service can't be resolved (disabled, or the app mid-update): a failed connection,
            // which PlayerConnection says once and retries, not a crash on the main thread (K7)
            return Futures.immediateFailedFuture(e);
        }
        return new MediaBrowser.Builder(context, token).buildAsync();
    }

    /** How long a browser waits for the first frame at most. */
    static final long CONNECT_WAIT_MS = 1_000;

    private static final Object connectGate = new Object();
    // Whether connections wait for the first frame: from the process's start until it is drawn
    private static boolean connectHeld = true;
    private static final List<Runnable> heldConnects = new ArrayList<>();
    private static android.os.Handler connectHandler;

    @VisibleForTesting
    static Function<Context, ListenableFuture<MediaBrowser>> realConnector = MediaManager::buildBrowser;

    private static android.os.Handler connectGateHandler() {
        if (connectHandler == null) connectHandler = new android.os.Handler(android.os.Looper.getMainLooper());
        return connectHandler;
    }

    /** The app's first frame is drawn (BaseActivity): browsers connect from now on, those waiting now. */
    public static void firstFrameDrawn() {
        List<Runnable> waiting;
        synchronized (connectGate) {
            connectHeld = false;
            waiting = new ArrayList<>(heldConnects);
            heldConnects.clear();
        }
        for (Runnable connect : waiting) connect.run();
    }

    @VisibleForTesting
    static void holdConnectsForTesting(boolean held) {
        synchronized (connectGate) {
            connectHeld = held;
            heldConnects.clear();
        }
    }

    /**
     * Releases a browser once the queue commands sent through it are on the player. Those map their
     * songs on backgroundExecutor and reach the player on the main thread afterwards, skipped if the
     * browser was released meanwhile. Going through the same two queues puts the release behind them.
     * A browser still connecting is released at once, since nothing can have been sent through it yet.
     * Only the activity's {@code PlayerConnection} releases a browser now (UI-4): screens share it.
     */
    public static void release(@Nullable ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        if (mediaBrowserListenableFuture == null) return;

        if (!mediaBrowserListenableFuture.isDone()) {
            MediaBrowser.releaseFuture(mediaBrowserListenableFuture);
            return;
        }
        backgroundExecutor.execute(() -> mainThread.execute(() -> MediaBrowser.releaseFuture(mediaBrowserListenableFuture)));
    }

    // Runs the action with the browser once its connection completes, at once if it already has. A
    // failed connection is logged, as it always was, and the action skipped. One rule for a browser
    // that can't take it (code review, 2026-11-07): none given, released or closed by its activity (a
    // rotation, or leaving the app, while a tap waited for its songs), or no longer connected. The
    // action then goes to the open activity's browser, the same player; with none open, to a browser
    // of its own, released behind it.
    private static void withBrowser(@Nullable ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Consumer<MediaBrowser> action) {
        if (mediaBrowserListenableFuture == null) {
            elsewhere(null, action);
            return;
        }

        mediaBrowserListenableFuture.addListener(() -> {
            MediaBrowser browser;
            try {
                // A listener only runs once the future is done
                browser = mediaBrowserListenableFuture.get();
            } catch (CancellationException e) {
                // Released (MediaBrowser.releaseFuture) before it connected, so there is no browser
                elsewhere(mediaBrowserListenableFuture, action);
                return;
            } catch (ExecutionException | InterruptedException e) {
                // Said to the user by PlayerConnection, which connects again on the next ask
                Log.e(TAG, "Browser failed to connect; action skipped", e);
                return;
            }
            if (browser.isConnected() && !isClosed(mediaBrowserListenableFuture)) {
                action.accept(browser);
            } else {
                elsewhere(mediaBrowserListenableFuture, action);
            }
        }, MoreExecutors.directExecutor());
    }

    // An action whose browser can't take it: the open activity's, else one of its own
    private static void elsewhere(@Nullable ListenableFuture<MediaBrowser> unusable, Consumer<MediaBrowser> action) {
        ListenableFuture<MediaBrowser> open = openBrowser;
        if (open != null && open != unusable) {
            withBrowser(open, action);
            return;
        }
        ListenableFuture<MediaBrowser> own = browserConnector.apply(App.getContext());
        own.addListener(() -> {
            try {
                MediaBrowser browser = own.get();
                if (browser.isConnected()) action.accept(browser);
            } catch (CancellationException | ExecutionException | InterruptedException e) {
                Log.e(TAG, "No browser of its own; action skipped", e);
            }
        }, MoreExecutors.directExecutor());
        // Behind the action just added (a browser released while connecting sends nothing)
        own.addListener(() -> release(own), MoreExecutors.directExecutor());
    }

    // ---- Play queues ---------------------------------------------------------------------------

    // The queue rules. Every call runs on backgroundExecutor, the only place the current queue changes
    @VisibleForTesting
    static QueueManager queueManager;

    // The queue whose songs MediaManager last put on the player, and their contents version. Main
    // thread only. State read from the player is saved to this queue, never to whatever is current
    // by the time the save runs.
    @VisibleForTesting
    static String shownQueueId;
    @VisibleForTesting
    static long shownVersion;

    // When the user last started or switched to a queue (a generation that finishes later only
    // starts playback if nothing else was started since it was asked for)
    @VisibleForTesting
    static volatile long lastStartedAt;
    @VisibleForTesting
    static LongSupplier clock = SystemClock::elapsedRealtime;

    private static synchronized QueueManager queues() {
        if (queueManager == null) {
            queueManager = new QueueManager(getQueueRepository(), QueueManager.PreferencesPrefs.INSTANCE,
                    System::currentTimeMillis, () -> UUID.randomUUID().toString());
        }
        return queueManager;
    }

    /** The queue rules. Call them on the queue thread ({@link #onQueueThread}). */
    public static QueueManager getQueueManager() {
        return queues();
    }

    /**
     * Runs {@code task} on the queue thread and waits for its answer, for work on another thread
     * (generators). Never call it from the queue thread itself.
     */
    public static <T> T onQueueThread(Supplier<T> task) {
        try {
            return CompletableFuture.supplyAsync(task, backgroundExecutor).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            throw new IllegalStateException(cause);
        }
    }

    /** Runs {@code task} on the queue thread, in order with the queue commands asked for before it. */
    public static void runInBackground(Runnable task) {
        backgroundExecutor.execute(task);
    }

    /** When the user last started or switched to a queue, on the elapsed-realtime clock. */
    public static long lastStartedAt() {
        return lastStartedAt;
    }

    private static void markStarted() {
        lastStartedAt = clock.getAsLong();
    }

    /** Puts a queue's songs on the player: its stored song and position, its modes and shuffle order. */
    private static void applyQueue(MediaBrowser browser, String queueId, long version, List<MediaItem> items, int index,
                                   long positionMs, @Nullable QueueInfo modes, @Nullable int[] order, boolean play) {
        if (!browser.isConnected()) return;
        shownQueueId = queueId;
        shownVersion = version;
        // A start index past the songs that mapped would throw
        int at = items.isEmpty() ? 0 : Math.max(0, Math.min(index, items.size() - 1));
        // setMediaItems keeps play-when-ready: a queue that shouldn't play would carry on the old one's playing
        if (!play) browser.pause();
        browser.setMediaItems(items, at, positionMs);
        if (modes != null) {
            browser.setShuffleModeEnabled(modes.getShuffle());
            browser.setRepeatMode(modes.getRepeatMode());
        }
        if (order != null) sendShuffleOrder(browser, items, order);
        browser.prepare();
        if (play) browser.play();
    }

    private static void sendShuffleOrder(MediaBrowser browser, List<MediaItem> items, int[] order) {
        ArrayList<String> ids = new ArrayList<>();
        for (MediaItem item : items) ids.add(item.mediaId);
        Bundle args = new Bundle();
        args.putIntArray(Constants.SHUFFLE_ORDER, order);
        args.putStringArrayList(Constants.SHUFFLE_ORDER_IDS, ids);
        ListenableFuture<SessionResult> sent = browser.sendCustomCommand(
                new SessionCommand(Constants.CUSTOM_COMMAND_SET_SHUFFLE_ORDER, Bundle.EMPTY), args);
        Futures.addCallback(sent, new FutureCallback<SessionResult>() {
            @Override
            public void onSuccess(SessionResult result) {
                if (result.resultCode != SessionResult.RESULT_SUCCESS) {
                    Log.e(TAG, "sendShuffleOrder: rejected with code " + result.resultCode);
                }
            }

            @Override
            public void onFailure(@NonNull Throwable t) {
                Log.e(TAG, "sendShuffleOrder: command failed", t);
            }
        }, MoreExecutors.directExecutor());
    }

    // Saves the state read from the player (on the main thread, with the queue it belongs to) on the background
    private static void saveShown(@Nullable String queueId, @Nullable QueueState state) {
        if (queueId == null || state == null) return;
        backgroundExecutor.execute(() -> queues().saveState(queueId, state));
    }

    /** A stored queue mapped for the player: the songs that map, where to resume, the order if it still fits. */
    static final class Loaded {
        final QueueInfo queue;
        final List<MediaItem> items;
        final int index;
        final long positionMs;
        @Nullable
        final int[] order;

        Loaded(QueueInfo queue, List<MediaItem> items, int index, long positionMs, @Nullable int[] order) {
            this.queue = queue;
            this.items = items;
            this.index = index;
            this.positionMs = positionMs;
            this.order = order;
        }
    }

    // Runs on backgroundExecutor. Songs that won't map (offline, not downloaded) are dropped, so the
    // song to resume is found by id, and a stored order for the old count is thrown away.
    private static Loaded load(QueueInfo queue, boolean lastPlayedFallback) {
        List<Child> media = getQueueRepository().getMedia(queue.getId());
        List<MediaItem> items = forQueue(queue.getId(), MappingUtil.mapMediaItems(MappingUtil.playable(media)));
        String songId = queue.getCurrentSongId();
        if (songId == null && lastPlayedFallback) {
            QueueResume lastPlayed = getQueueRepository().getLastPlayedMedia(queue.getId());
            if (lastPlayed != null) songId = lastPlayed.getSongId();
        }
        long position = songId != null ? queues().position(queue.getId(), songId) : 0;
        int found = songId != null ? MappingUtil.indexOfMediaId(items, songId) : -1;
        int[] order = items.size() == media.size() ? ShuffleOrders.decode(queue.getShuffleOrder(), items.size()) : null;
        return new Loaded(queue, items, Math.max(found, 0), found >= 0 ? Math.max(0, position) : 0, order);
    }

    /**
     * Switches the player to queue {@code queueId}: the outgoing queue's state is saved first, then
     * the target resumes its song, position, modes and shuffle order, playing only if the player was.
     */
    public static void switchQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, String queueId) {
        switchQueue(mediaBrowserListenableFuture, queueId, false, false);
    }

    /**
     * Plays a generator's queue: a switch that always plays, and with {@code shuffle} turns the
     * queue's shuffle on (ExoPlayer makes a new order; the flag then stays on for it).
     */
    public static void startGeneratorQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, String queueId, boolean shuffle) {
        switchQueue(mediaBrowserListenableFuture, queueId, true, shuffle);
    }

    /**
     * A generator's start from off any screen (the generators' thread): through the open activity's
     * browser, or else a browser of its own, released behind the commands once connected.
     */
    public static void startGeneratorQueue(Context context, String queueId, boolean shuffle) {
        ListenableFuture<MediaBrowser> open = openBrowser;
        if (open != null) {
            // On the main thread: the activity's browser is already connected, so the switch's
            // listener would run here at once, and a MediaController refuses calls off its thread.
            // An activity that stopped meanwhile has released it: a browser of its own then
            mainThread.execute(() -> {
                if (openBrowser == open) startGeneratorQueue(open, queueId, shuffle);
                else startWithOwnBrowser(context, queueId, shuffle);
            });
            return;
        }
        startWithOwnBrowser(context, queueId, shuffle);
    }

    private static void startWithOwnBrowser(Context context, String queueId, boolean shuffle) {
        ListenableFuture<MediaBrowser> own = browserConnector.apply(context);
        startGeneratorQueue(own, queueId, shuffle);
        // Once connected, behind the commands just sent (a browser released while connecting sends nothing)
        own.addListener(() -> release(own), MoreExecutors.directExecutor());
    }

    // The started activity's browser (BaseActivity, onStart to onStop), so a generator's start
    // doesn't connect one of its own each time
    private static volatile ListenableFuture<MediaBrowser> openBrowser;

    @VisibleForTesting
    static Function<Context, ListenableFuture<MediaBrowser>> browserConnector = MediaManager::connectBrowser;

    /** The started activity's browser, or null with none started (the app in the background). */
    @Nullable
    public static ListenableFuture<MediaBrowser> openActivityBrowser() {
        return openBrowser;
    }

    public static synchronized void browserOpened(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        openBrowser = mediaBrowserListenableFuture;
    }

    // Browsers their activity has closed: the release behind them may not have run yet, and a
    // command sent then would be dropped by it (withBrowser sends it elsewhere). Weak: they go with
    // their futures
    private static final Set<ListenableFuture<MediaBrowser>> closedBrowsers = Collections.newSetFromMap(new WeakHashMap<>());

    private static synchronized boolean isClosed(ListenableFuture<MediaBrowser> browser) {
        return closedBrowsers.contains(browser);
    }

    /**
     * The activity's browser is closed: forgotten as the open one, unless another activity's has
     * replaced it (that one started before this one stopped), and never used again.
     */
    public static synchronized void browserClosed(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        closedBrowsers.add(mediaBrowserListenableFuture);
        if (openBrowser == mediaBrowserListenableFuture) openBrowser = null;
    }

    private static void switchQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, String queueId, boolean play, boolean shuffle) {
        markStarted();
        withBrowser(mediaBrowserListenableFuture, browser -> {
            String shownId = shownQueueId;
            QueueState state = QueueState.of(browser, shownVersion);
            boolean wasPlaying = browser.isPlaying();
            saveShown(shownId, state);

            backgroundExecutor.execute(() -> {
                QueueInfo queue = queues().makeCurrent(queueId);
                if (queue == null) return;
                Loaded loaded = load(queue, true);
                mainThread.execute(() -> {
                    applyQueue(browser, queueId, queue.getContentsVersion(), loaded.items,
                            loaded.index, loaded.positionMs, queue, loaded.order, play || wasPlaying);
                    if (shuffle && !queue.getShuffle() && browser.isConnected()) browser.setShuffleModeEnabled(true);
                });
            });
        });
    }

    /**
     * Deletes a queue. The current one gives way to the most recently used other queue, paused, or
     * with none left the player stops and {@code onNoneLeft} runs on the main thread.
     */
    public static void deleteQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, String queueId, Runnable onNoneLeft) {
        withBrowser(mediaBrowserListenableFuture, browser -> backgroundExecutor.execute(() -> {
            QueueManager.Deleted deleted = queues().delete(queueId);
            if (!deleted.getWasCurrent()) return;
            QueueInfo next = deleted.getNext();
            if (next != null) {
                Loaded loaded = load(next, true);
                mainThread.execute(() -> applyQueue(browser, next.getId(), next.getContentsVersion(), loaded.items,
                        loaded.index, loaded.positionMs, next, loaded.order, false));
            } else {
                mainThread.execute(() -> stopWithNoQueue(browser, onNoneLeft));
            }
        }));
    }

    /** Deletes every queue but {@code keepId}, pinned and generator queues too. */
    public static void deleteOtherQueues(String keepId) {
        backgroundExecutor.execute(() -> queues().deleteAllExcept(keepId));
    }

    /** Deletes every queue, the current one too: the player stops and {@code onNoneLeft} runs on the main thread. */
    public static void deleteAllQueues(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Runnable onNoneLeft) {
        withBrowser(mediaBrowserListenableFuture, browser -> backgroundExecutor.execute(() -> {
            queues().deleteAll();
            mainThread.execute(() -> stopWithNoQueue(browser, onNoneLeft));
        }));
    }

    // Main thread
    private static void stopWithNoQueue(MediaBrowser browser, Runnable onNoneLeft) {
        if (browser.isConnected()) {
            browser.stop();
            browser.clearMediaItems();
        }
        shownQueueId = null;
        shownVersion = 0;
        onNoneLeft.run();
    }

    public static void renameQueue(String queueId, String name) {
        backgroundExecutor.execute(() -> queues().rename(queueId, name));
    }

    public static void pinQueue(String queueId, boolean pinned) {
        backgroundExecutor.execute(() -> queues().setPinned(queueId, pinned));
    }

    /** Logging out: the queues belong to the server being left. */
    public static void forgetAllQueues() {
        backgroundExecutor.execute(() -> {
            getQueueRepository().deleteEverything();
            queues().clearCurrent();
        });
    }

    /** Stops and clears the player and forgets which queue was current; the queues are kept. */
    public static void reset(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            if (browser.isPlaying()) {
                browser.pause();
            }

            browser.stop();
            browser.clearMediaItems();
            shownQueueId = null;
            shownVersion = 0;
            backgroundExecutor.execute(() -> queues().clearCurrent());
        });
    }

    public static void hide(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            if (browser.isPlaying()) {
                browser.pause();
            }
        });
    }

    /** At launch: an empty player gets the current queue back, paused, where it was left. */
    public static void check(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            if (browser.getMediaItemCount() >= 1) return;
            // Mapping a large saved queue looks up every song and blocked the main thread
            backgroundExecutor.execute(() -> {
                QueueInfo queue = queues().current();
                if (queue == null) return;
                Loaded loaded = load(queue, true);
                if (loaded.items.isEmpty()) return;

                mainThread.execute(() -> {
                    // The user can start something while this maps; don't replace their pick
                    if (browser.getMediaItemCount() > 0) return;
                    applyQueue(browser, queue.getId(), queue.getContentsVersion(), loaded.items, loaded.index,
                            loaded.positionMs, queue, loaded.order, false);
                });
            });
        });
    }

    /**
     * The service's own load of the current queue, for playback resumed without the app (a headset's
     * play button, the system's media controls: code health PB-6). {@code onLoaded} gets it on the
     * main thread, null when there is nothing to play. The queue becomes the one on the player, so
     * the service saves its state without the app ever opening (PB-7).
     */
    static void loadForService(Consumer<Loaded> onLoaded) {
        backgroundExecutor.execute(() -> {
            Loaded found;
            try {
                QueueInfo queue = queues().current();
                found = queue == null ? null : load(queue, true);
            } catch (RuntimeException e) {
                // Answered all the same: the session waits on it, maybe from a foreground start
                Log.e(TAG, "loadForService: the queue couldn't be loaded", e);
                found = null;
            }
            Loaded loaded = found;
            mainThread.execute(() -> {
                if (loaded == null || loaded.items.isEmpty()) {
                    onLoaded.accept(null);
                    return;
                }
                shownQueueId = loaded.queue.getId();
                shownVersion = loaded.queue.getContentsVersion();
                onLoaded.accept(loaded);
            });
        });
    }

    /** Starts playback from {@code source}: its queue (reused or new) gets the songs and becomes current. */
    public static void startQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int startIndex, QueueSource source) {
        markStarted();
        withBrowser(mediaBrowserListenableFuture, browser -> {
            List<Child> snapshot = new ArrayList<>(media);
            String shownId = shownQueueId;
            QueueState state = QueueState.of(browser, shownVersion);
            saveShown(shownId, state);

            // Map, play, then store (code health PB-1): storing the songs and applying the cap
            // no longer stand between the tap and the audio. The store runs in the same task, so
            // the next queue command sees it.
            backgroundExecutor.execute(() -> {
                QueueManager.Started started = queues().prepareStart(source);
                QueueInfo queue = started.getQueue();
                List<MediaItem> items = forQueue(queue.getId(), MappingUtil.mapMediaItems(snapshot));
                int seekIndex = startIndexIn(items, snapshot, startIndex);
                long version = queue.getContentsVersion();

                mainThread.execute(() -> applyQueue(browser, queue.getId(), version, items, seekIndex, 0,
                        started.getReused() ? queue : null, null, true));

                queues().commitStart(started, snapshot);
            });
        });
    }

    public static void startQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Child media, QueueSource source) {
        startQueue(mediaBrowserListenableFuture, Collections.singletonList(media), 0, source);
    }

    /**
     * A tap on a song inside the queue page: plays the current queue from it. It makes no new queue;
     * the songs are written back to the current one.
     */
    public static void playFromQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int startIndex) {
        markStarted();
        withBrowser(mediaBrowserListenableFuture, browser -> {
            List<Child> snapshot = new ArrayList<>(media);

            backgroundExecutor.execute(() -> {
                QueueInfo queue = queues().current();
                if (queue == null) queue = queues().ensureCurrent(App.getContext().getString(R.string.queue_name_manual));
                // The page lists the stored rows; offline, the songs that can't play stay off the player
                String queueId = queue.getId();
                List<MediaItem> items = forQueue(queueId, MappingUtil.mapMediaItems(MappingUtil.playable(snapshot)));
                int seekIndex = startIndexIn(items, snapshot, startIndex);
                long version = queue.getContentsVersion();

                mainThread.execute(() -> applyQueue(browser, queueId, version, items, seekIndex, 0, null, null, true));

                getQueueRepository().insertAll(snapshot, true, 0);
            });
        });
    }

    // mapMediaItems drops songs it cannot map, which shifts the positions after them; then the
    // chosen song is found by id (only then: a playlist can hold the same song twice)
    private static int startIndexIn(List<MediaItem> items, List<Child> songs, int startIndex) {
        if (items.size() == songs.size() || startIndex < 0 || startIndex >= songs.size()) return startIndex;
        int found = MappingUtil.indexOfMediaId(items, songs.get(startIndex).getId());
        return found >= 0 ? found : 0;
    }

    /**
     * Instant mix from one track, from AudioMuse (spec 2026-11-09 T3): asks for up to {@code count}
     * songs like {@code seed}, then plays the seed followed by them. Nothing plays before the
     * answer, so a failure plays nothing: {@code onUnavailable} runs then, with no local stand-in
     * (O2). {@code onEmpty} runs when no song came back that the minimum rating lets through,
     * {@code onStarted} when the mix plays. All on the main thread.
     */
    public static void startInstantMix(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Child seed, int count,
                                       Runnable onStarted, Runnable onEmpty, Runnable onUnavailable) {
        Supplier<ListenableFuture<MediaBrowser>> asked = weakly(mediaBrowserListenableFuture);
        getSonicRepository().similarTracks(seed.getId(), count, new SonicAnswer() {
            @Override
            public void onSongs(@NonNull List<Child> songs) {
                List<Child> mix = RatingRepository.withMinimum(songs);
                if (mix.isEmpty()) {
                    onEmpty.run();
                    return;
                }
                // After the answer: withBrowser sends it elsewhere if the tap's browser has gone meanwhile
                ListenableFuture<MediaBrowser> browser = asked.get();
                startMix(browser, seed, new QueueSource(QueueSource.Type.MIX_SONG, seed.getId(), mixName(seed.getTitle())));
                onStarted.run();
                addToMix(browser, seed.getId(), mix);
            }

            @Override
            public void onUnavailable() {
                onUnavailable.run();
            }
        });
    }

    /**
     * The browser a mix was asked through, held weakly while its songs come (seconds, tens of
     * seconds): it is built on the tapped activity, which a rotation or leaving the app would
     * otherwise keep alive. A started activity holds its own; one gone is null, and withBrowser then
     * uses the open activity's.
     */
    private static Supplier<ListenableFuture<MediaBrowser>> weakly(@Nullable ListenableFuture<MediaBrowser> browser) {
        WeakReference<ListenableFuture<MediaBrowser>> held = new WeakReference<>(browser);
        return held::get;
    }

    /**
     * Instant mix from a genre: random synced songs of it, read from the local copy. The first
     * plays when the read answers, the rest follow it. {@code onStarted} runs when something plays,
     * {@code onEmpty} when there is nothing to play.
     */
    public static void startGenreMix(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, String genre, Runnable onStarted, Runnable onEmpty) {
        Supplier<ListenableFuture<MediaBrowser>> asked = weakly(mediaBrowserListenableFuture);
        getSongRepository().getGenreMix(genre, GENRE_MIX_SIZE, songs -> {
            List<Child> mix = new ArrayList<>(songs);
            RatingRepository.filterByMinimum(mix);
            if (mix.isEmpty()) {
                onEmpty.run();
                return;
            }

            Child first = mix.remove(0);
            // After the read: withBrowser sends it elsewhere if the tap's browser has gone meanwhile
            ListenableFuture<MediaBrowser> browser = asked.get();
            startMix(browser, first, new QueueSource(QueueSource.Type.MIX_GENRE, genre, mixName(genre)));
            onStarted.run();
            if (!mix.isEmpty()) addToMix(browser, first.getId(), mix);
        });
    }

    /**
     * The Artist mix, from AudioMuse's artist radio (spec 2026-11-09 O8): its first track plays,
     * then the rest is added. {@code onStarted} runs when something plays, {@code onEmpty} when
     * there is nothing to play, {@code onUnavailable} when AudioMuse couldn't make it (nothing plays).
     */
    public static void startArtistMix(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, ArtistID3 artist,
                                      Runnable onStarted, Runnable onEmpty, Runnable onUnavailable) {
        Supplier<ListenableFuture<MediaBrowser>> asked = weakly(mediaBrowserListenableFuture);
        getArtistRepository().getArtistMix(artist, new ArtistRepository.ArtistMixCallbacks() {
            @Override
            public void onFirst(Child first) {
                startMix(asked.get(), first, new QueueSource(QueueSource.Type.MIX_ARTIST, artist.getId(), mixName(artist.getName())));
                onStarted.run();
            }

            @Override
            public void onBackfill(Child first, List<Child> rest) {
                backfillMix(asked.get(), first, rest, () -> {});
            }

            @Override
            public void onEmpty() {
                onEmpty.run();
            }

            @Override
            public void onUnavailable() {
                onUnavailable.run();
            }
        });
    }

    /**
     * Plays {@code first} at once as the start of a mix whose other songs come later, through
     * {@link #addToMix}: Instant Mix, and Shuffle on a genre or decade page still loading its songs.
     */
    public static void startMix(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Child first, QueueSource source) {
        // A one-song queue would set off Continuous Play, whose artist-similar songs could
        // land ahead of the mix; marking the mix as just started holds it off.
        Preferences.setLastInstantMix();
        startQueue(mediaBrowserListenableFuture, first, source);
    }

    private static String mixName(@Nullable String of) {
        return App.getContext().getString(R.string.queue_name_mix, of != null ? of : "");
    }

    /**
     * Adds a mix's other songs after its first, unless the user has started something else since.
     * They come later than the tap: withBrowser sends them elsewhere if a rotation, or leaving the
     * app, has closed the browser they were asked through meanwhile.
     */
    public static void addToMix(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, String firstId, List<Child> songs) {
        addMixIfQueueStartsWith(mediaBrowserListenableFuture, firstId, songs);
    }

    /**
     * Adds the rest of a mix started with {@link #startMix} after its first song, without the songs
     * below the minimum rating; dropped as {@link #addToMix}'s are. {@code onEmpty} runs when
     * nothing is left to add.
     */
    public static void backfillMix(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Child first, List<Child> rest, Runnable onEmpty) {
        List<Child> songs = new ArrayList<>(rest);
        RatingRepository.filterByMinimum(songs);
        if (songs.isEmpty()) {
            onEmpty.run();
            return;
        }
        addToMix(mediaBrowserListenableFuture, first.getId(), songs);
    }

    // Instant mix plays the seed at once and adds the similar songs when the server answers,
    // which can take tens of seconds. If the user has started something else by then, the
    // queue no longer starts with the seed and the late songs are dropped. A one-song queue
    // also sets off Continuous Play, which may already have queued artist-similar songs; the
    // mix goes in ahead of them, without repeating any.
    private static void addMixIfQueueStartsWith(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, String seedId, List<Child> media) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            // Mapping looks up every downloaded song in the database, so do it
            // before touching the queue and off the main thread, where this lands.
            backgroundExecutor.execute(() -> {
                Map<String, MediaItem> mapped = new HashMap<>();
                for (MediaItem item : MappingUtil.mapMediaItems(media)) {
                    mapped.put(item.mediaId, item);
                }

                mainThread.execute(() -> {
                    // The browser is released if its screen went away meanwhile
                    if (!browser.isConnected() || browser.getMediaItemCount() == 0 || !seedId.equals(browser.getMediaItemAt(0).mediaId)) {
                        Log.d(TAG, "addMixIfQueueStartsWith: queue changed, dropping " + media.size() + " items");
                        return;
                    }

                    Set<String> queued = new HashSet<>();
                    for (int i = 0; i < browser.getMediaItemCount(); i++) {
                        queued.add(browser.getMediaItemAt(i).mediaId);
                    }

                    List<Child> fresh = new ArrayList<>();
                    List<MediaItem> items = new ArrayList<>();
                    for (Child song : media) {
                        MediaItem item = mapped.get(song.getId());
                        if (item != null && queued.add(song.getId())) {
                            fresh.add(song);
                            items.add(item);
                        }
                    }

                    Log.d(TAG, "addMixIfQueueStartsWith: adding " + fresh.size() + " of " + media.size() + " items");
                    if (!fresh.isEmpty()) {
                        int index = browser.getCurrentMediaItemIndex() + 1;
                        enqueueDatabase(browser, fresh, index);
                        browser.addMediaItems(index, forQueueOn(browser, items));
                    }
                });
            });
        });
    }

    public static void enqueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, boolean playImmediatelyAfter) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            List<Child> snapshot = new ArrayList<>(media);

            backgroundExecutor.execute(() -> {
                QueueInfo made = ensureQueueToAddTo();
                List<MediaItem> items = MappingUtil.mapMediaItems(snapshot);

                mainThread.execute(() -> {
                    if (!browser.isConnected()) return;
                    showIfNew(made);
                    // An empty queue reports index 0, not C.INDEX_UNSET, so its size decides
                    int current = browser.getCurrentMediaItemIndex();
                    if (playImmediatelyAfter && browser.getMediaItemCount() > 0) {
                        enqueueDatabase(browser, snapshot, current + 1);
                        insertPlayNext(browser, items);
                    } else {
                        enqueueDatabase(browser, snapshot, browser.getMediaItemCount());
                        browser.addMediaItems(forQueueOn(browser, items));
                    }
                });
            });
        });
    }

    public static void enqueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Child media, boolean playImmediatelyAfter) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            backgroundExecutor.execute(() -> {
                QueueInfo made = ensureQueueToAddTo();
                MediaItem item = MappingUtil.mapMediaItem(media);

                mainThread.execute(() -> {
                    if (!browser.isConnected()) return;
                    showIfNew(made);
                    // An empty queue reports index 0, not C.INDEX_UNSET, so its size decides
                    int current = browser.getCurrentMediaItemIndex();
                    if (playImmediatelyAfter && browser.getMediaItemCount() > 0) {
                        enqueueDatabase(browser, Collections.singletonList(media), current + 1);
                        insertPlayNext(browser, Collections.singletonList(item));
                    } else {
                        enqueueDatabase(browser, Collections.singletonList(media), browser.getMediaItemCount());
                        browser.addMediaItems(forQueueOn(browser, Collections.singletonList(item)));
                    }
                });
            });
        });
    }

    // Runs on backgroundExecutor. With no current queue, Add and Play next first make a MANUAL "Queue";
    // that new queue, or null when there was one already
    @Nullable
    private static QueueInfo ensureQueueToAddTo() {
        if (queues().current() != null) return null;
        return queues().ensureCurrent(App.getContext().getString(R.string.queue_name_manual));
    }

    // Main thread: songs added to an empty player belong to the queue just made for them
    private static void showIfNew(@Nullable QueueInfo made) {
        if (made == null) return;
        shownQueueId = made.getId();
        shownVersion = made.getContentsVersion();
    }

    /**
     * "Play next": inserts the items right after the current one on the timeline, and asks the
     * service to move them next in the shuffle order too (only it can set the order; a no-op with
     * shuffle off). The command and the insert aren't ordered relative to each other, so the
     * service holds the request until the insert shows in its timeline (Tempus #910).
     */
    private static void insertPlayNext(MediaBrowser browser, List<MediaItem> items) {
        if (items.isEmpty()) return;
        int insertPos = browser.getCurrentMediaItemIndex() + 1;

        Bundle args = new Bundle();
        args.putInt(Constants.PLAY_NEXT_INSERT_POS, insertPos);
        args.putInt(Constants.PLAY_NEXT_COUNT, items.size());
        args.putInt(Constants.PLAY_NEXT_TARGET_COUNT, browser.getMediaItemCount() + items.size());
        ListenableFuture<SessionResult> fixup = browser.sendCustomCommand(
                new SessionCommand(Constants.CUSTOM_COMMAND_PLAY_NEXT, Bundle.EMPTY), args);
        Futures.addCallback(fixup, new FutureCallback<SessionResult>() {
            @Override
            public void onSuccess(SessionResult result) {
                if (result.resultCode != SessionResult.RESULT_SUCCESS) {
                    Log.e(TAG, "insertPlayNext: play-next fixup rejected with code " + result.resultCode);
                }
            }

            @Override
            public void onFailure(@NonNull Throwable t) {
                Log.e(TAG, "insertPlayNext: play-next fixup command failed", t);
            }
        }, MoreExecutors.directExecutor());

        browser.addMediaItems(insertPos, forQueueOn(browser, items));
    }

    /**
     * Shuffles the queue page's rows from {@code startIndex} to {@code endIndex} (already shuffled in
     * {@code media}) into the table, and the songs after the playing one on the player to match. The
     * player can hold fewer songs than the page lists (offline only the downloaded ones), so its tail
     * is rebuilt from the shuffled rows that are on it, not replaced by row positions (v1 review PB-2).
     */
    public static void shuffle(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int startIndex, int endIndex) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            List<Child> shuffled = new ArrayList<>(media.subList(startIndex, endIndex + 1));
            reorderDatabase(media);
            if (switching()) return;

            int current = browser.getCurrentMediaItemIndex();
            int count = browser.getMediaItemCount();
            Set<String> tail = new HashSet<>();
            for (int i = current + 1; i < count; i++) {
                MediaItem item = browser.getMediaItemAt(i);
                if (item != null) tail.add(item.mediaId);
            }
            List<Child> onPlayer = new ArrayList<>();
            for (Child song : shuffled) {
                if (tail.contains(song.getId())) onPlayer.add(song);
            }

            // Only the shuffled range is replaced, so only it needs mapping.
            backgroundExecutor.execute(() -> {
                List<MediaItem> items = MappingUtil.mapMediaItems(onPlayer);

                mainThread.execute(() -> {
                    if (!browser.isConnected()) return;
                    // The song changed while mapping: the tail is no longer the one shuffled
                    if (browser.getCurrentMediaItemIndex() != current || browser.getMediaItemCount() != count) return;
                    browser.removeMediaItems(current + 1, count);
                    browser.addMediaItems(forQueueOn(browser, items));
                });
            });
        });
    }

    /**
     * A drag on the queue page: {@code media} is already in its new order, the song moved from row
     * {@code from} to row {@code to}. On the player it moves among the songs that are on it, found by
     * id: row positions are not player positions when the player holds only some rows (PB-2).
     */
    public static void swap(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int from, int to) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            if (switching()) return;
            if (from < 0 || to < 0 || from >= media.size() || to >= media.size()) return;

            List<Child> before = new ArrayList<>(media);
            before.add(from, before.remove(to));
            int[] at = playerPlaces(before, browser);
            if (at[from] != -1) {
                // Where it lands: after the songs on the player that now come before it
                int target = 0;
                for (int row = 0; row < before.size(); row++) {
                    if (row == from || at[row] == -1) continue;
                    int moved = row < from ? row : row - 1;
                    if (moved < to) target++;
                }
                if (target != at[from]) browser.moveMediaItem(at[from], target);
            }
            moveDatabase(media, from, to);
        });
    }

    /**
     * A swipe on the queue page. A row not on the player (offline, not downloaded) only leaves the
     * table; the playing song stays; any other leaves both, found on the player by id (PB-2).
     */
    public static void remove(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int toRemove) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            if (switching()) return;
            if (toRemove < 0 || toRemove >= media.size()) return;

            int place = playerPlaces(media, browser)[toRemove];
            if (place == -1) {
                removeDatabase(media, toRemove);
            } else if (browser.getMediaItemCount() > 1 && browser.getCurrentMediaItemIndex() != place) {
                browser.removeMediaItem(place);
                removeDatabase(media, toRemove);
            }
            // The song playing stays: the queue page doesn't let its row be swiped (removable, PB-11)
        });
    }

    /**
     * Whether the queue page's {@code row} can be swiped away: every row but the song playing, which
     * {@link #remove} keeps (the row sprang back with no word why, v1 review PB-11).
     */
    public static boolean removable(Player player, List<Child> rows, int row) {
        if (row < 0 || row >= rows.size()) return true;
        // Called on every move of a touch (getSwipeDirs): a row of another song is answered
        // without going through the queue (v1 review code review)
        MediaItem playing = playingItem(player);
        if (playing == null || !playing.mediaId.equals(rows.get(row).getId())) return true;
        return row != playingRow(player, rows);
    }

    @Nullable
    private static MediaItem playingItem(Player player) {
        int current = player.getCurrentMediaItemIndex();
        if (current < 0 || current >= player.getMediaItemCount()) return null;
        return player.getMediaItemAt(current);
    }

    /**
     * Where each of the queue page's rows is on the player, or -1 for a row that isn't on it. The page
     * lists every stored row, while the player holds only the ones it could play (offline, the
     * downloaded ones), in the same order. A row is matched by id: the k-th row of a song is that
     * song's k-th item on the player (a song is either on the player every time or not at all).
     */
    @VisibleForTesting
    static int[] playerPlaces(List<Child> rows, Player player) {
        Map<String, List<Integer>> places = new HashMap<>();
        int count = player.getMediaItemCount();
        for (int i = 0; i < count; i++) {
            MediaItem item = player.getMediaItemAt(i);
            if (item != null) places.computeIfAbsent(item.mediaId, id -> new ArrayList<>()).add(i);
        }

        Map<String, Integer> seen = new HashMap<>();
        int[] at = new int[rows.size()];
        for (int row = 0; row < rows.size(); row++) {
            String id = rows.get(row).getId();
            int k = seen.merge(id, 1, Integer::sum) - 1;
            List<Integer> found = places.get(id);
            at[row] = found != null && k < found.size() ? found.get(k) : -1;
        }
        return at;
    }

    /** The queue page's row of the song playing now, or -1 when it isn't one of {@code rows}. */
    public static int playingRow(Player player, List<Child> rows) {
        MediaItem playing = playingItem(player);
        if (playing == null) return -1;
        // As playerPlaces, without its maps (this runs for every queue row drawn): the playing item
        // is its song's k-th on the player, so its row is that song's k-th row
        String id = playing.mediaId;
        int current = player.getCurrentMediaItemIndex();
        int k = 0;
        for (int i = 0; i < current; i++) {
            MediaItem item = player.getMediaItemAt(i);
            if (item != null && id.equals(item.mediaId)) k++;
        }
        for (int row = 0; row < rows.size(); row++) {
            if (id.equals(rows.get(row).getId()) && k-- == 0) return row;
        }
        return -1;
    }

    /** The queue page's row of the song playing now ({@link #playingRow}), or -1. */
    public static void getPlayingRow(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> rows, IntConsumer callback) {
        withBrowser(mediaBrowserListenableFuture, browser -> callback.accept(playingRow(browser, rows)));
    }

    // While a switch maps the new queue, the queue page already lists it but the player still holds
    // the old one: an edit by position would move or remove the wrong song, so it is dropped
    private static boolean switching() {
        return !Objects.equals(shownQueueId, Preferences.getCurrentQueueId());
    }

    /** Stores where the queue on the player was left (song, position, modes, shuffle order). */
    public static void saveQueueState(Player player) {
        String queueId = shownQueueId;
        // Still the last queue's songs: a switch has set the new one, the player hasn't got it yet
        if (!isOf(player.getCurrentMediaItem(), queueId)) return;
        saveShown(queueId, QueueState.of(player, shownVersion));
    }

    // The per-song writes go to the queue on the player, not to whatever is current
    public static void setLastPlayedTimestamp(MediaItem mediaItem) {
        String queueId = shownQueueId;
        if (mediaItem != null && queueId != null && isOf(mediaItem, queueId)) getQueueRepository().setLastPlayedTimestamp(queueId, mediaItem.mediaId);
    }

    /**
     * {@code items} marked with the queue they were put on the player for, so a save made before
     * the player has them isn't stored under that queue (v1 review PB-12). Songs added later
     * (Add to queue, Play next, mixes, continuous play, a shuffled tail) get their queue's mark
     * through {@link #forQueueOn}; an item with no mark counts as the shown queue's.
     */
    static List<MediaItem> forQueue(String queueId, List<MediaItem> items) {
        List<MediaItem> marked = new ArrayList<>(items.size());
        for (MediaItem item : items) {
            Bundle extras = item.mediaMetadata.extras != null ? new Bundle(item.mediaMetadata.extras) : new Bundle();
            extras.putString(Constants.QUEUE_ID_EXTRA, queueId);
            marked.add(item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build()).build());
        }
        return marked;
    }

    /**
     * {@code items} added to {@code player}, marked with the queue of the song it is on (the shown
     * queue when that has no mark): a song added and then played is still known as that queue's.
     */
    static List<MediaItem> forQueueOn(Player player, List<MediaItem> items) {
        String queueId = queueOf(player.getCurrentMediaItem());
        if (queueId == null) queueId = shownQueueId;
        return queueId == null ? items : forQueue(queueId, items);
    }

    /** The queue {@code item} was put on the player for; null when it carries none (see {@link #forQueue}). */
    @Nullable
    static String queueOf(@Nullable MediaItem item) {
        Bundle extras = item != null ? item.mediaMetadata.extras : null;
        return extras != null ? extras.getString(Constants.QUEUE_ID_EXTRA) : null;
    }

    private static boolean isOf(@Nullable MediaItem item, @Nullable String queueId) {
        String marked = queueOf(item);
        return marked == null || marked.equals(queueId);
    }

    // Several player events fire when a track starts (tracks changed, playback started), each
    // reporting "now playing"; send it once per track start instead of three times
    private static final long NOW_PLAYING_DEDUP_MS = 10_000;
    private static String lastNowPlayingId;
    private static long lastNowPlayingAtMs;

    public static void scrobble(MediaItem mediaItem, boolean submission) {
        if (mediaItem != null && mediaItem.mediaMetadata.extras != null && Preferences.isScrobblingEnabled()) {
            String id = mediaItem.mediaMetadata.extras.getString("id");

            if (!submission) {
                long now = SystemClock.elapsedRealtime();
                if (id != null && id.equals(lastNowPlayingId) && now - lastNowPlayingAtMs < NOW_PLAYING_DEDUP_MS) {
                    return;
                }
                lastNowPlayingId = id;
                lastNowPlayingAtMs = now;
            }

            getSongRepository().scrobble(id, submission);
        }
    }

    // Continuous play tops the queue up when nothing would play after this track. Never with repeat
    // all, which goes back to the start; with repeat one the next and previous buttons still move
    // through the queue as if repeat were off, so it counts as off. The play order decides, so with
    // shuffle it is the last song shuffle plays, not the last one listed (Tempus asks the same).
    static boolean needsContinuousPlay(Timeline timeline, int index, @Player.RepeatMode int repeatMode, boolean shuffle) {
        if (timeline.isEmpty() || index == C.INDEX_UNSET || index >= timeline.getWindowCount()) return false;
        int navigationRepeatMode = repeatMode == Player.REPEAT_MODE_ONE ? Player.REPEAT_MODE_OFF : repeatMode;
        return timeline.getNextWindowIndex(index, navigationRepeatMode, shuffle) == C.INDEX_UNSET;
    }

    public static void continuousPlayIfQueueEnds(Player player) {
        if (queueEnds(player)) continuousPlay(player.getCurrentMediaItem(), player);
    }

    private static boolean queueEnds(Player player) {
        return needsContinuousPlay(player.getCurrentTimeline(), player.getCurrentMediaItemIndex(), player.getRepeatMode(), player.getShuffleModeEnabled());
    }

    /**
     * Appends an instant mix for {@code mediaItem} to the service's own player.
     * The queue is edited on the player directly: building a MediaBrowser to the service from
     * inside the service (as before) left a controller connected that was never released, which
     * kept the service and its notification alive after the app was closed.
     */
    public static void continuousPlay(MediaItem mediaItem, Player player) {
        if (mediaItem == null || player == null || !Preferences.isContinuousPlayEnabled() || !Preferences.isInstantMixUsable()) return;
        // A smart playlist's queue holds what its rules match: no similar songs after it (owner)
        backgroundExecutor.execute(() -> {
            QueueInfo current = queues().current();
            if (current != null && QueueSource.Type.GENERATOR.name().equals(current.getSourceType())) return;
            mainThread.execute(() -> appendInstantMix(mediaItem, player));
        });
    }

    @OptIn(markerClass = UnstableApi.class)
    private static void appendInstantMix(MediaItem mediaItem, Player player) {
        Preferences.setLastInstantMix();

        getSonicRepository().similarTracks(mediaItem.mediaId, CONTINUOUS_PLAY_SIZE, new SonicAnswer() {
            @Override
            public void onUnavailable() {
                // Nobody tapped anything: nothing is shown (spec 2026-11-09 T3), and the mark set
                // above keeps the next song from asking again at once
                Log.d(TAG, "continuousPlay: AudioMuse isn't available");
            }

            @Override
            public void onSongs(@NonNull List<Child> media) {
                // A mix like the others: without the songs below the minimum rating
                appendMix(mediaItem, player, RatingRepository.withMinimum(media));
            }
        });
    }

    @OptIn(markerClass = UnstableApi.class)
    private static void appendMix(MediaItem mediaItem, Player player, List<Child> media) {
        if (media.isEmpty()) return;
        // Mapping looks up every song, so it runs in the background like startQueue's
        List<Child> snapshot = new ArrayList<>(media);
        backgroundExecutor.execute(() -> {
            List<MediaItem> items = MappingUtil.mapMediaItems(snapshot);

            mainThread.execute(() -> {
                // The mix can take tens of seconds. If the user has started something else
                // meanwhile (another album), it belongs to a queue that is gone: dropped,
                // rather than landing after the first song of the new one
                MediaItem current = player.getCurrentMediaItem();
                if (current == null || !mediaItem.mediaId.equals(current.mediaId)) {
                    Log.d(TAG, "continuousPlay: queue changed, dropping " + items.size() + " items");
                    return;
                }
                // Asked again now (Y8): a restore puts the songs on the player before their stored
                // order and repeat mode, so a song can look like the last to play for a moment,
                // and the mix then landed in the middle of a queue that hadn't ended
                if (!queueEnds(player)) {
                    Log.d(TAG, "continuousPlay: the queue goes on after all, dropping " + items.size() + " items");
                    return;
                }
                int insertAt = player.getMediaItemCount();
                enqueueDatabase(player, snapshot, insertAt);
                player.addMediaItems(insertAt, forQueueOn(player, items));
                playNextUnderShuffle(player, insertAt, items.size());
            });
        });
    }

    // The player scatters added songs through a shuffle's order, so most of a mix landed before the
    // song that was the last to play: they never played, and the queue still ended there
    @OptIn(markerClass = UnstableApi.class)
    private static void playNextUnderShuffle(Player player, int insertAt, int count) {
        if (!player.getShuffleModeEnabled() || !(player instanceof ExoPlayer)) return;
        int[] order = PlayNextOrder.INSTANCE.splice(PlayNextOrder.INSTANCE.playOrder(player.getCurrentTimeline()), player.getCurrentMediaItemIndex(), insertAt, count);
        if (order != null) ((ExoPlayer) player).setShuffleOrder(new DefaultShuffleOrder(order, new Random().nextLong()));
    }

    /** Last.fm-style scrobble rule: tracks over 30s count once half (or 4 minutes) has been played. */
    public static boolean meetsScrobbleThreshold(long positionMs, long durationMs) {
        if (durationMs <= 30_000L) return false;
        return positionMs >= Math.min(durationMs / 2, 240_000L);
    }

    public static void saveChronology(MediaItem mediaItem) {
        // Chronology reads the song's id from the extras and threw on an item without them
        if (mediaItem != null && mediaItem.mediaMetadata.extras != null && mediaItem.mediaMetadata.extras.getString("id") != null) {
            getChronologyRepository().insert(new Chronology(mediaItem));
        }
    }

    private static QueueRepository getQueueRepository() {
        return AppContainer.get().queues();
    }

    private static SongRepository getSongRepository() {
        return AppContainer.get().songs();
    }

    private static ArtistRepository getArtistRepository() {
        return AppContainer.get().artists();
    }

    private static SonicRepository getSonicRepository() {
        return AppContainer.get().sonic();
    }

    private static ChronologyRepository getChronologyRepository() {
        return AppContainer.get().chronology();
    }

    // Queue table writes go through backgroundExecutor, so they stay in order with the mapping
    // work queued before them; QueueRepository then runs them on the queue's database lane, in
    // that order. Lists are copied first because callers keep changing theirs (the queue page passes
    // its adapter's list).

    /**
     * Stores songs put on {@code player} at {@code index}. The table can hold rows the player doesn't
     * (offline, the songs not downloaded), so a player position isn't a row position, as for the
     * queue page's edits (v1 review PB-2, which left the inserts out): the songs go after the row of
     * the player's item before them, found by id ({@link #playerPlaces}' rule). Main thread.
     */
    private static void enqueueDatabase(Player player, List<Child> media, int index) {
        List<Child> snapshot = new ArrayList<>(media);
        String before = null;
        int occurrence = 0;
        MediaItem last = index > 0 && index <= player.getMediaItemCount() ? player.getMediaItemAt(index - 1) : null;
        if (last != null) {
            before = last.mediaId;
            for (int i = 0; i < index - 1; i++) {
                MediaItem item = player.getMediaItemAt(i);
                if (item != null && before.equals(item.mediaId)) occurrence++;
            }
        }
        String beforeId = before;
        int k = occurrence;
        backgroundExecutor.execute(() -> getQueueRepository().insertAllAfter(snapshot, index, beforeId, k));
    }

    // The same songs in a new order or fewer of them: each keeps its resume point
    private static void reorderDatabase(List<Child> media) {
        List<Child> snapshot = new ArrayList<>(media);
        backgroundExecutor.execute(() -> getQueueRepository().reorder(snapshot));
    }

    // A drag: only the rows between from and to are written (code health PB-2)
    private static void moveDatabase(List<Child> media, int from, int to) {
        List<Child> snapshot = new ArrayList<>(media);
        backgroundExecutor.execute(() -> getQueueRepository().move(snapshot, from, to));
    }

    // Removes from the caller's list at once: the queue page relies on that for its adapter.
    private static void removeDatabase(List<Child> media, int toRemove) {
        if (toRemove != -1) {
            String songId = media.remove(toRemove).getId();
            List<Child> snapshot = new ArrayList<>(media);
            backgroundExecutor.execute(() -> getQueueRepository().removeAt(snapshot, toRemove, songId));
        }
    }
}
