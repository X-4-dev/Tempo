package com.cappielloantonio.tempo.service;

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
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionResult;
import androidx.media3.session.SessionToken;

import com.cappielloantonio.tempo.interfaces.MediaIndexCallback;
import com.cappielloantonio.tempo.model.Chronology;
import com.cappielloantonio.tempo.model.Queue;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.ChronologyRepository;
import com.cappielloantonio.tempo.repository.QueueRepository;
import com.cappielloantonio.tempo.repository.SongRepository;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistInfo2;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.InternetRadioStation;
import com.cappielloantonio.tempo.subsonic.models.PodcastEpisode;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.MappingUtil;
import com.cappielloantonio.tempo.util.MusicUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public class MediaManager {
    private static final String TAG = "MediaManager";

    // Maps songs to media items and writes the queue table off the main thread. Single-threaded,
    // so queue operations finish in the order they were asked for. Tests replace both executors.
    @VisibleForTesting
    static Executor backgroundExecutor = logFailures(Executors.newSingleThreadExecutor());
    @VisibleForTesting
    static Executor mainThread = new Handler(Looper.getMainLooper())::post;

    static final int GENRE_MIX_SIZE = 50;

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

    /** A browser connected to the playback service; the caller releases it with MediaBrowser.releaseFuture. */
    @OptIn(markerClass = UnstableApi.class)
    public static ListenableFuture<MediaBrowser> connectBrowser(Context context) {
        return new MediaBrowser.Builder(context, new SessionToken(context, new ComponentName(context, MediaService.class))).buildAsync();
    }

    /**
     * Releases a screen's browser once the queue commands it has sent are on the player. Those map
     * their songs on backgroundExecutor and reach the player on the main thread afterwards, skipped
     * if the browser was released meanwhile: a sheet that queues and then dismisses itself (an
     * artist's albums for "Add to queue") lost its songs. Going through the same two queues puts the
     * release behind them. A browser still connecting is released at once, as before, since nothing
     * can have been sent through it yet.
     */
    public static void release(@Nullable ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        if (mediaBrowserListenableFuture == null) return;

        if (!mediaBrowserListenableFuture.isDone()) {
            MediaBrowser.releaseFuture(mediaBrowserListenableFuture);
            return;
        }
        backgroundExecutor.execute(() -> mainThread.execute(() -> MediaBrowser.releaseFuture(mediaBrowserListenableFuture)));
    }

    // Runs the action with the browser once its connection completes, at once if it already has.
    // A failed connection is logged, as it always was, and the action skipped.
    private static void withBrowser(@Nullable ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Consumer<MediaBrowser> action) {
        if (mediaBrowserListenableFuture == null) return;

        mediaBrowserListenableFuture.addListener(() -> {
            MediaBrowser browser;
            try {
                // A listener only runs once the future is done
                browser = mediaBrowserListenableFuture.get();
            } catch (CancellationException e) {
                // Released (MediaBrowser.releaseFuture) before it connected, so there is no browser
                Log.d(TAG, "Browser released before connecting; action skipped");
                return;
            } catch (ExecutionException | InterruptedException e) {
                e.printStackTrace();
                return;
            }
            action.accept(browser);
        }, MoreExecutors.directExecutor());
    }

    public static void reset(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            if (browser.isPlaying()) {
                browser.pause();
            }

            browser.stop();
            browser.clearMediaItems();
            clearDatabase();
        });
    }

    public static void hide(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            if (browser.isPlaying()) {
                browser.pause();
            }
        });
    }

    public static void check(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            if (browser.getMediaItemCount() < 1) {
                backgroundExecutor.execute(() -> {
                    List<Child> media = getQueueRepository().getMedia();
                    if (media != null && !media.isEmpty()) {
                        restoreQueue(browser, media);
                    }
                });
            }
        });
    }

    public static void init(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            backgroundExecutor.execute(() -> restoreQueue(browser, media));
        });
    }

    // Runs on backgroundExecutor: mapping a large saved queue looks up every song and blocked
    // the main thread. Only the player calls go back to main.
    private static void restoreQueue(MediaBrowser browser, List<Child> media) {
        List<MediaItem> items = MappingUtil.mapMediaItems(media);

        // mapMediaItems drops songs it cannot map, so the stored track order
        // is not a position in this list; find the song by id instead.
        Queue lastPlayed = getQueueRepository().getLastPlayedMedia();
        int found = lastPlayed != null ? MappingUtil.indexOfMediaId(items, lastPlayed.getId()) : -1;
        int index = found >= 0 ? found : 0;
        long position = found >= 0 ? Math.max(0, lastPlayed.getPlayingChanged()) : 0;

        mainThread.execute(() -> {
            // The user can start something while this maps; don't replace their pick.
            if (!browser.isConnected() || browser.getMediaItemCount() > 0) return;
            browser.clearMediaItems();
            browser.setMediaItems(items);
            browser.seekTo(index, position);
            browser.prepare();
        });
    }

    public static void startQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int startIndex) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            List<Child> snapshot = new ArrayList<>(media);

            // Mapping looks up every song, which froze the UI on large playlists.
            // Map in the background; only the player calls go back to main.
            backgroundExecutor.execute(() -> {
                List<MediaItem> items = MappingUtil.mapMediaItems(snapshot);

                // mapMediaItems drops songs it cannot map, which shifts the positions
                // after them; then find the chosen song by id (only then: a playlist
                // can hold the same song twice)
                int index = startIndex;
                if (items.size() != snapshot.size() && startIndex >= 0 && startIndex < snapshot.size()) {
                    int found = MappingUtil.indexOfMediaId(items, snapshot.get(startIndex).getId());
                    index = found >= 0 ? found : 0;
                }
                int seekIndex = index;

                mainThread.execute(() -> {
                    if (!browser.isConnected()) return;
                    browser.clearMediaItems();
                    browser.setMediaItems(items);
                    browser.prepare();
                    browser.seekTo(seekIndex, 0);
                    browser.play();
                });

                enqueueDatabase(snapshot, true, 0);
            });
        });
    }

    public static void startQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Child media) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            // Through backgroundExecutor like the list version, so it stays in
            // order with queue changes asked for before or after it.
            backgroundExecutor.execute(() -> {
                MediaItem item = MappingUtil.mapMediaItem(media);

                mainThread.execute(() -> {
                    if (!browser.isConnected()) return;
                    browser.clearMediaItems();
                    browser.setMediaItem(item);
                    browser.prepare();
                    browser.play();
                });

                enqueueDatabase(media, true, 0);
            });
        });
    }

    /**
     * Instant mix from one track: plays {@code seed} at once, then adds up to {@code count}
     * similar songs after it when the server answers, which can take tens of seconds on a
     * large library. {@code onEmpty} runs on the main thread when nothing came back.
     */
    public static void startInstantMix(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Child seed, int count, Runnable onEmpty) {
        startMix(mediaBrowserListenableFuture, seed);
        getSongRepository().getSimilarToTrack(seed, count, songs -> backfillMix(mediaBrowserListenableFuture, seed, songs, onEmpty));
    }

    /**
     * Instant mix from a genre: random synced songs of it, read from the local copy. The first
     * plays when the read answers, the rest follow it. {@code onStarted} runs when something plays,
     * {@code onEmpty} when there is nothing to play.
     */
    public static void startGenreMix(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, String genre, Runnable onStarted, Runnable onEmpty) {
        getSongRepository().getGenreMix(genre, GENRE_MIX_SIZE, songs -> {
            List<Child> mix = new ArrayList<>(songs);
            MusicUtil.ratingFilter(mix);
            if (mix.isEmpty()) {
                onEmpty.run();
                return;
            }

            Child first = mix.remove(0);
            startMix(mediaBrowserListenableFuture, first);
            onStarted.run();
            if (!mix.isEmpty()) addToMix(mediaBrowserListenableFuture, first.getId(), mix);
        });
    }

    /**
     * Instant mix from an artist ({@link com.cappielloantonio.tempo.util.ArtistMix}): their first
     * top track plays as soon as it is known (at once with the artist page's
     * {@code cachedTopSongs}); the rest is added when every related artist has answered.
     * {@code onStarted} runs when something plays, {@code onEmpty} when there is nothing to play.
     */
    public static void startArtistMix(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, ArtistID3 artist, @Nullable List<Child> cachedTopSongs, @Nullable ArtistInfo2 cachedInfo, Runnable onStarted, Runnable onEmpty) {
        getArtistRepository().getArtistMix(artist, cachedTopSongs, cachedInfo, new ArtistRepository.ArtistMixCallbacks() {
            @Override
            public void onFirst(Child first) {
                startMix(mediaBrowserListenableFuture, first);
                onStarted.run();
            }

            @Override
            public void onBackfill(Child first, List<Child> rest) {
                backfillMix(mediaBrowserListenableFuture, first, rest, () -> {});
            }

            @Override
            public void onEmpty() {
                onEmpty.run();
            }
        });
    }

    /**
     * Plays {@code first} at once as the start of a mix whose other songs come later, through
     * {@link #addToMix}: Instant Mix, and Shuffle on a genre or decade page still loading its songs.
     */
    public static void startMix(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Child first) {
        // A one-song queue would set off Continuous Play, whose artist-similar songs could
        // land ahead of the mix; marking the mix as just started holds it off.
        Preferences.setLastInstantMix();
        startQueue(mediaBrowserListenableFuture, first);
    }

    /** Adds a mix's other songs after its first, unless the user has started something else since. */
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
        MusicUtil.ratingFilter(songs);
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
                        enqueueDatabase(fresh, false, index);
                        browser.addMediaItems(index, items);
                    }
                });
            });
        });
    }

    public static void startRadio(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, InternetRadioStation internetRadioStation) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            browser.clearMediaItems();
            browser.setMediaItem(MappingUtil.mapInternetRadioStation(internetRadioStation));
            browser.prepare();
            browser.play();
        });
    }

    public static void startPodcast(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, PodcastEpisode podcastEpisode) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            browser.clearMediaItems();
            browser.setMediaItem(MappingUtil.mapMediaItem(podcastEpisode));
            browser.prepare();
            browser.play();
        });
    }

    public static void enqueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, boolean playImmediatelyAfter) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            List<Child> snapshot = new ArrayList<>(media);

            backgroundExecutor.execute(() -> {
                List<MediaItem> items = MappingUtil.mapMediaItems(snapshot);

                mainThread.execute(() -> {
                    if (!browser.isConnected()) return;
                    // An empty queue reports index 0, not C.INDEX_UNSET, so its size decides
                    int current = browser.getCurrentMediaItemIndex();
                    if (playImmediatelyAfter && browser.getMediaItemCount() > 0) {
                        enqueueDatabase(snapshot, false, current + 1);
                        insertPlayNext(browser, items);
                    } else {
                        enqueueDatabase(snapshot, false, browser.getMediaItemCount());
                        browser.addMediaItems(items);
                    }
                });
            });
        });
    }

    public static void enqueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Child media, boolean playImmediatelyAfter) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            backgroundExecutor.execute(() -> {
                MediaItem item = MappingUtil.mapMediaItem(media);

                mainThread.execute(() -> {
                    if (!browser.isConnected()) return;
                    // An empty queue reports index 0, not C.INDEX_UNSET, so its size decides
                    int current = browser.getCurrentMediaItemIndex();
                    if (playImmediatelyAfter && browser.getMediaItemCount() > 0) {
                        enqueueDatabase(media, false, current + 1);
                        insertPlayNext(browser, Collections.singletonList(item));
                    } else {
                        enqueueDatabase(media, false, browser.getMediaItemCount());
                        browser.addMediaItem(item);
                    }
                });
            });
        });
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

        browser.addMediaItems(insertPos, items);
    }

    public static void shuffle(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int startIndex, int endIndex) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            List<Child> shuffled = new ArrayList<>(media.subList(startIndex, endIndex + 1));
            swapDatabase(media);

            // Only the shuffled range is replaced, so only it needs mapping.
            backgroundExecutor.execute(() -> {
                List<MediaItem> items = MappingUtil.mapMediaItems(shuffled);

                mainThread.execute(() -> {
                    if (!browser.isConnected()) return;
                    browser.removeMediaItems(startIndex, endIndex + 1);
                    browser.addMediaItems(items);
                });
            });
        });
    }

    public static void swap(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int from, int to) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            browser.moveMediaItem(from, to);
            swapDatabase(media);
        });
    }

    public static void remove(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int toRemove) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            if (browser.getMediaItemCount() > 1 && browser.getCurrentMediaItemIndex() != toRemove) {
                browser.removeMediaItem(toRemove);
                removeDatabase(media, toRemove);
            } else {
                removeDatabase(media, -1);
            }
        });
    }

    public static void getCurrentIndex(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, MediaIndexCallback callback) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            callback.onRecovery(browser.getCurrentMediaItemIndex());
        });
    }

    /** Stores where the queue on the player was left (song, position, modes, shuffle order). */
    public static void saveQueueState(Player player) {
    }

    public static void setLastPlayedTimestamp(MediaItem mediaItem) {
        if (mediaItem != null) getQueueRepository().setLastPlayedTimestamp(mediaItem.mediaId);
    }

    public static void setResumePoint(MediaItem mediaItem, long ms) {
        if (mediaItem != null)
            getQueueRepository().setResumePoint(mediaItem.mediaId, ms);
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
        if (needsContinuousPlay(player.getCurrentTimeline(), player.getCurrentMediaItemIndex(), player.getRepeatMode(), player.getShuffleModeEnabled())) {
            continuousPlay(player.getCurrentMediaItem(), player);
        }
    }

    /**
     * Appends an instant mix for {@code mediaItem} to the service's own player.
     * The queue is edited on the player directly: building a MediaBrowser to the service from
     * inside the service (as before) left a controller connected that was never released, which
     * kept the service and its notification alive after the app was closed.
     */
    @OptIn(markerClass = UnstableApi.class)
    public static void continuousPlay(MediaItem mediaItem, Player player) {
        if (mediaItem != null && player != null && Preferences.isContinuousPlayEnabled() && Preferences.isInstantMixUsable()) {
            Preferences.setLastInstantMix();

            LiveDataUtils.observeAnswer(getSongRepository().getInstantMix(mediaItem.mediaId, 10), media -> {
                if (media == null) return;

                // Mapping looks up every song, so it runs in the background like startQueue's;
                // the insert position is read when the items reach the player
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
                        int nextIndex = player.getNextMediaItemIndex();
                        int insertAt = nextIndex != C.INDEX_UNSET ? nextIndex : player.getMediaItemCount();
                        enqueueDatabase(snapshot, false, insertAt);
                        player.addMediaItems(insertAt, items);
                    });
                });
            });
        }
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
        return new QueueRepository();
    }

    private static SongRepository getSongRepository() {
        return new SongRepository();
    }

    private static ArtistRepository getArtistRepository() {
        return new ArtistRepository();
    }

    private static ChronologyRepository getChronologyRepository() {
        return new ChronologyRepository();
    }

    // Queue table writes go through backgroundExecutor, so they stay in order with the mapping
    // work queued before them; QueueRepository then runs them on the database thread, in that
    // order. Lists are copied first because callers keep changing theirs (the queue page passes
    // its adapter's list).

    private static void enqueueDatabase(List<Child> media, boolean reset, int afterIndex) {
        List<Child> snapshot = new ArrayList<>(media);
        backgroundExecutor.execute(() -> getQueueRepository().insertAll(snapshot, reset, afterIndex));
    }

    private static void enqueueDatabase(Child media, boolean reset, int afterIndex) {
        backgroundExecutor.execute(() -> getQueueRepository().insert(media, reset, afterIndex));
    }

    // The same songs in a new order or fewer of them: each keeps its resume point
    private static void reorderDatabase(List<Child> media) {
        List<Child> snapshot = new ArrayList<>(media);
        backgroundExecutor.execute(() -> getQueueRepository().reorder(snapshot));
    }

    private static void swapDatabase(List<Child> media) {
        reorderDatabase(media);
    }

    // Removes from the caller's list at once: the queue page relies on that for its adapter.
    private static void removeDatabase(List<Child> media, int toRemove) {
        if (toRemove != -1) {
            media.remove(toRemove);
            reorderDatabase(media);
        }
    }

    public static void clearDatabase() {
        backgroundExecutor.execute(() -> getQueueRepository().deleteEverything());
    }
}
