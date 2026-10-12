package com.cappielloantonio.tempo.service;

import android.content.ComponentName;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionResult;
import androidx.media3.session.SessionToken;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.interfaces.MediaIndexCallback;
import com.cappielloantonio.tempo.model.Chronology;
import com.cappielloantonio.tempo.model.Queue;
import com.cappielloantonio.tempo.repository.ChronologyRepository;
import com.cappielloantonio.tempo.repository.QueueRepository;
import com.cappielloantonio.tempo.repository.SongRepository;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.InternetRadioStation;
import com.cappielloantonio.tempo.subsonic.models.PodcastEpisode;
import com.cappielloantonio.tempo.util.Constants;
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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MediaManager {
    private static final String TAG = "MediaManager";

    // Maps songs to media items and writes the queue table off the main thread. Single-threaded,
    // so queue operations finish in the order they were asked for.
    private static final ExecutorService backgroundExecutor = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static void reset(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        if (mediaBrowserListenableFuture.get().isPlaying()) {
                            mediaBrowserListenableFuture.get().pause();
                        }

                        mediaBrowserListenableFuture.get().stop();
                        mediaBrowserListenableFuture.get().clearMediaItems();
                        clearDatabase();
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void hide(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        if (mediaBrowserListenableFuture.get().isPlaying()) {
                            mediaBrowserListenableFuture.get().pause();
                        }
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void check(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        MediaBrowser browser = mediaBrowserListenableFuture.get();
                        if (browser.getMediaItemCount() < 1) {
                            backgroundExecutor.execute(() -> {
                                List<Child> media = getQueueRepository().getMedia();
                                if (media != null && !media.isEmpty()) {
                                    restoreQueue(browser, media);
                                }
                            });
                        }
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void init(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        MediaBrowser browser = mediaBrowserListenableFuture.get();
                        backgroundExecutor.execute(() -> restoreQueue(browser, media));
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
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

        mainHandler.post(() -> {
            // The user can start something while this maps; don't replace their pick.
            if (!browser.isConnected() || browser.getMediaItemCount() > 0) return;
            browser.clearMediaItems();
            browser.setMediaItems(items);
            browser.seekTo(index, position);
            browser.prepare();
        });
    }

    public static void startQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int startIndex) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        MediaBrowser browser = mediaBrowserListenableFuture.get();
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

                            mainHandler.post(() -> {
                                if (!browser.isConnected()) return;
                                browser.clearMediaItems();
                                browser.setMediaItems(items);
                                browser.prepare();
                                browser.seekTo(seekIndex, 0);
                                browser.play();
                            });

                            enqueueDatabase(snapshot, true, 0);
                        });
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void startQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Child media) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        MediaBrowser browser = mediaBrowserListenableFuture.get();

                        // Through backgroundExecutor like the list version, so it stays in
                        // order with queue changes asked for before or after it.
                        backgroundExecutor.execute(() -> {
                            MediaItem item = MappingUtil.mapMediaItem(media);

                            mainHandler.post(() -> {
                                if (!browser.isConnected()) return;
                                browser.clearMediaItems();
                                browser.setMediaItem(item);
                                browser.prepare();
                                browser.play();
                            });

                            enqueueDatabase(media, true, 0);
                        });
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    /**
     * Instant mix from one track: plays {@code seed} at once, then adds up to {@code count}
     * similar songs after it when the server answers, which can take tens of seconds on a
     * large library. {@code onEmpty} runs on the main thread when nothing came back.
     */
    public static void startInstantMix(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Child seed, int count, Runnable onEmpty) {
        // A one-song queue would set off Continuous Play, whose artist-similar songs could
        // land ahead of the mix; marking the mix as just started holds it off.
        Preferences.setLastInstantMix();
        startQueue(mediaBrowserListenableFuture, seed);

        getSongRepository().getSimilarToTrack(seed, count, songs -> {
            MusicUtil.ratingFilter(songs);
            if (songs.isEmpty()) {
                onEmpty.run();
                return;
            }
            addMixIfQueueStartsWith(mediaBrowserListenableFuture, seed.getId(), songs);
        });
    }

    // Instant mix plays the seed at once and adds the similar songs when the server answers,
    // which can take tens of seconds. If the user has started something else by then, the
    // queue no longer starts with the seed and the late songs are dropped. A one-song queue
    // also sets off Continuous Play, which may already have queued artist-similar songs; the
    // mix goes in ahead of them, without repeating any.
    private static void addMixIfQueueStartsWith(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, String seedId, List<Child> media) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        MediaBrowser browser = mediaBrowserListenableFuture.get();

                        // Mapping looks up every downloaded song in the database, so do it
                        // before touching the queue and off the main thread, where this lands.
                        backgroundExecutor.execute(() -> {
                            Map<String, MediaItem> mapped = new HashMap<>();
                            for (MediaItem item : MappingUtil.mapMediaItems(media)) {
                                mapped.put(item.mediaId, item);
                            }

                            mainHandler.post(() -> {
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
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void startRadio(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, InternetRadioStation internetRadioStation) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        mediaBrowserListenableFuture.get().clearMediaItems();
                        mediaBrowserListenableFuture.get().setMediaItem(MappingUtil.mapInternetRadioStation(internetRadioStation));
                        mediaBrowserListenableFuture.get().prepare();
                        mediaBrowserListenableFuture.get().play();
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void startPodcast(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, PodcastEpisode podcastEpisode) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        mediaBrowserListenableFuture.get().clearMediaItems();
                        mediaBrowserListenableFuture.get().setMediaItem(MappingUtil.mapMediaItem(podcastEpisode));
                        mediaBrowserListenableFuture.get().prepare();
                        mediaBrowserListenableFuture.get().play();
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void enqueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, boolean playImmediatelyAfter) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        MediaBrowser browser = mediaBrowserListenableFuture.get();
                        List<Child> snapshot = new ArrayList<>(media);

                        backgroundExecutor.execute(() -> {
                            List<MediaItem> items = MappingUtil.mapMediaItems(snapshot);

                            mainHandler.post(() -> {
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
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void enqueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Child media, boolean playImmediatelyAfter) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        MediaBrowser browser = mediaBrowserListenableFuture.get();

                        backgroundExecutor.execute(() -> {
                            MediaItem item = MappingUtil.mapMediaItem(media);

                            mainHandler.post(() -> {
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
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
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
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        MediaBrowser browser = mediaBrowserListenableFuture.get();
                        List<Child> shuffled = new ArrayList<>(media.subList(startIndex, endIndex + 1));
                        swapDatabase(media);

                        // Only the shuffled range is replaced, so only it needs mapping.
                        backgroundExecutor.execute(() -> {
                            List<MediaItem> items = MappingUtil.mapMediaItems(shuffled);

                            mainHandler.post(() -> {
                                if (!browser.isConnected()) return;
                                browser.removeMediaItems(startIndex, endIndex + 1);
                                browser.addMediaItems(items);
                            });
                        });
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void swap(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int from, int to) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        mediaBrowserListenableFuture.get().moveMediaItem(from, to);
                        swapDatabase(media);
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void remove(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int toRemove) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        if (mediaBrowserListenableFuture.get().getMediaItemCount() > 1 && mediaBrowserListenableFuture.get().getCurrentMediaItemIndex() != toRemove) {
                            mediaBrowserListenableFuture.get().removeMediaItem(toRemove);
                            removeDatabase(media, toRemove);
                        } else {
                            removeDatabase(media, -1);
                        }
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void removeRange(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int fromItem, int toItem) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        mediaBrowserListenableFuture.get().removeMediaItems(fromItem, toItem);
                        removeRangeDatabase(media, fromItem, toItem);
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void getCurrentIndex(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, MediaIndexCallback callback) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        callback.onRecovery(mediaBrowserListenableFuture.get().getCurrentMediaItemIndex());
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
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

            LiveData<List<Child>> instantMix = getSongRepository().getInstantMix(mediaItem.mediaId, 10);
            instantMix.observeForever(new Observer<List<Child>>() {
                @Override
                public void onChanged(List<Child> media) {
                    instantMix.removeObserver(this);
                    if (media == null) return;

                    // Mapping looks up every song, so it runs in the background like startQueue's;
                    // the insert position is read when the items reach the player
                    List<Child> snapshot = new ArrayList<>(media);
                    backgroundExecutor.execute(() -> {
                        List<MediaItem> items = MappingUtil.mapMediaItems(snapshot);

                        mainHandler.post(() -> {
                            int nextIndex = player.getNextMediaItemIndex();
                            int insertAt = nextIndex != C.INDEX_UNSET ? nextIndex : player.getMediaItemCount();
                            enqueueDatabase(snapshot, false, insertAt);
                            player.addMediaItems(insertAt, items);
                        });
                    });
                }
            });
        }
    }

    /** Last.fm-style scrobble rule: tracks over 30s count once half (or 4 minutes) has been played. */
    public static boolean meetsScrobbleThreshold(long positionMs, long durationMs) {
        if (durationMs <= 30_000L) return false;
        return positionMs >= Math.min(durationMs / 2, 240_000L);
    }

    public static void saveChronology(MediaItem mediaItem) {
        if (mediaItem != null) {
            getChronologyRepository().insert(new Chronology(mediaItem));
        }
    }

    private static QueueRepository getQueueRepository() {
        return new QueueRepository();
    }

    private static SongRepository getSongRepository() {
        return new SongRepository();
    }

    private static ChronologyRepository getChronologyRepository() {
        return new ChronologyRepository();
    }

    // The queue table is rewritten with blocking Thread.start()+join() calls, so the writes
    // run on backgroundExecutor rather than the caller's (usually the main) thread. It is
    // single-threaded, so the writes keep their order. Lists are copied first because callers
    // keep changing theirs (the queue page passes its adapter's list).

    private static void enqueueDatabase(List<Child> media, boolean reset, int afterIndex) {
        List<Child> snapshot = new ArrayList<>(media);
        backgroundExecutor.execute(() -> getQueueRepository().insertAll(snapshot, reset, afterIndex));
    }

    private static void enqueueDatabase(Child media, boolean reset, int afterIndex) {
        backgroundExecutor.execute(() -> getQueueRepository().insert(media, reset, afterIndex));
    }

    private static void swapDatabase(List<Child> media) {
        enqueueDatabase(media, true, 0);
    }

    // Removes from the caller's list at once: the queue page relies on that for its adapter.
    private static void removeDatabase(List<Child> media, int toRemove) {
        if (toRemove != -1) {
            media.remove(toRemove);
            enqueueDatabase(media, true, 0);
        }
    }

    private static void removeRangeDatabase(List<Child> media, int fromItem, int toItem) {
        // Clear the range itself; removeAll also dropped copies of these songs outside it.
        media.subList(fromItem, toItem).clear();

        enqueueDatabase(media, true, 0);
    }

    public static void clearDatabase() {
        backgroundExecutor.execute(() -> getQueueRepository().deleteAll());
    }
}
