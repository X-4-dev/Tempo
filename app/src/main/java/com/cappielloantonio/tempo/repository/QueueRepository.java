package com.cappielloantonio.tempo.repository;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.QueueDao;
import com.cappielloantonio.tempo.database.dao.QueueListDao;
import com.cappielloantonio.tempo.model.Queue;
import com.cappielloantonio.tempo.model.QueueInfo;
import com.cappielloantonio.tempo.model.QueueSummary;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.PlayQueue;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;
import com.cappielloantonio.tempo.service.QueueManager;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The play queues' songs. Every write runs on {@link DatabaseWorker}'s thread, in the order asked
 * for, and a read waits for the writes asked for before it.
 *
 * <p>Calls without a queue id work on the current queue (the {@code current_queue_id} pref), read
 * when the call is made: a write lands on the queue that was current when it was asked for. With no
 * current queue, writes do nothing and reads are empty.
 */
public class QueueRepository implements QueueManager.Store {
    private static final String TAG = "QueueRepository";

    private static MutableLiveData<String> currentQueueId;

    private final QueueDao queueDao = AppDatabase.getInstance().queueDao();
    private final QueueListDao queueListDao = AppDatabase.getInstance().queueListDao();

    // Created on first use, not in a static initializer: tests load the class before App is mocked
    private static synchronized MutableLiveData<String> currentQueueIdHolder() {
        if (currentQueueId == null) currentQueueId = new MutableLiveData<>(Preferences.getCurrentQueueId());
        return currentQueueId;
    }

    /** The current queue's id, followed by the queue page so it shows switches. */
    public static LiveData<String> currentQueueIdLive() {
        return currentQueueIdHolder();
    }

    /** Makes {@code id} the current queue (null: none). */
    public static void setCurrentQueueId(@Nullable String id) {
        Preferences.setCurrentQueueId(id);
        currentQueueIdHolder().postValue(id);
    }

    @Nullable
    private static String currentQueueId() {
        return Preferences.getCurrentQueueId();
    }

    /** The current queue's songs, following switches. */
    public LiveData<List<Queue>> getLiveQueue() {
        return Transformations.switchMap(currentQueueIdLive(), id -> id == null
                ? new MutableLiveData<>(Collections.emptyList())
                : queueDao.getAll(id));
    }

    /** Every queue, pinned first, then the most recently used. */
    public LiveData<List<QueueSummary>> getQueuesLive() {
        return queueListDao.getAllLive();
    }

    /** The current queue in track order. Blocks until the writes asked for before have landed. */
    public List<Child> getMedia() {
        String id = currentQueueId();
        if (id == null) return new ArrayList<>();
        return getMedia(id);
    }

    /** One queue's songs in track order. Blocks until the writes asked for before have landed. */
    public List<Child> getMedia(String queueId) {
        List<Queue> rows = DatabaseWorker.read(() -> queueDao.getAllSimple(queueId), Collections.emptyList());
        return new ArrayList<>(rows);
    }

    public MutableLiveData<PlayQueue> getPlayQueue() {
        MutableLiveData<PlayQueue> playQueue = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBookmarksClient()
                .getPlayQueue()
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response != null && response.getPlayQueue() != null) playQueue.setValue(response.getPlayQueue());
                }, () -> playQueue.setValue(null)));

        return playQueue;
    }

    public void savePlayQueue(List<String> ids, String current, long position) {
        App.getSubsonicClientInstance(false)
                .getBookmarksClient()
                .savePlayQueue(ids, current, position)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    public void insert(Child media, boolean reset, int afterIndex) {
        insertAll(Collections.singletonList(media), reset, afterIndex);
    }

    /**
     * Puts {@code toAdd} into the current queue at {@code afterIndex}, or makes it the whole queue
     * when {@code reset}.
     */
    public void insertAll(List<Child> toAdd, boolean reset, int afterIndex) {
        List<Child> songs = new ArrayList<>(toAdd);
        String id = currentQueueId();
        if (id == null) return;

        DatabaseWorker.write(() -> {
            List<Queue> queue = reset ? new ArrayList<>() : new ArrayList<>(queueDao.getAllSimple(id));

            // afterIndex can be stale or out of range (e.g. after a reset); clamp it to the list
            int insertionIndex = Math.max(0, Math.min(afterIndex, queue.size()));
            for (int i = 0; i < songs.size(); i++) {
                queue.add(insertionIndex + i, new Queue(songs.get(i)));
            }

            replace(id, queue);
        });
    }

    /** Makes {@code songs} the whole of queue {@code queueId}, current or not. */
    public void replaceSongs(String queueId, List<Child> songs) {
        List<Child> snapshot = new ArrayList<>(songs);
        DatabaseWorker.write(() -> {
            List<Queue> rows = new ArrayList<>();
            for (Child song : snapshot) rows.add(new Queue(song));
            replace(queueId, rows);
        });
    }

    /**
     * Stores the same queue in a new order, or with songs removed (drag, swipe, shuffle the rest).
     * Each song keeps when it was last played and how far, so the queue still resumes on the song
     * it would have resumed on; a rewrite used to clear both for every row.
     */
    public void reorder(List<Child> queue) {
        List<Child> songs = new ArrayList<>(queue);
        String id = currentQueueId();
        if (id == null) return;

        DatabaseWorker.write(() -> {
            Map<String, Queue> stored = new HashMap<>();
            for (Queue row : queueDao.getAllSimple(id)) stored.putIfAbsent(row.getId(), row);

            List<Queue> rows = new ArrayList<>();
            for (Child song : songs) {
                Queue row = new Queue(song);
                Queue before = stored.get(song.getId());
                if (before != null) {
                    row.setLastPlay(before.getLastPlay());
                    row.setPlayingChanged(before.getPlayingChanged());
                }
                rows.add(row);
            }

            replace(id, rows);
        });
    }

    // Runs on the database thread
    private void replace(String queueId, List<Queue> queue) {
        for (int i = 0; i < queue.size(); i++) {
            queue.get(i).setTrackOrder(i);
        }
        queueDao.replaceAll(queueId, queue);
    }

    /** A queue and its songs, together. */
    public void deleteQueue(String queueId) {
        DatabaseWorker.write(() -> queueDao.deleteQueueAndSongs(queueId));
    }

    /** Every queue (logging out). */
    public void deleteEverything() {
        DatabaseWorker.write(queueDao::deleteEverything);
    }

    /** Whether the current queue has songs, answered on the main thread (code health DATA-2). */
    public void hasSongs(java.util.function.Consumer<Boolean> onAnswer) {
        String id = currentQueueId();
        if (id == null) {
            onAnswer.accept(false);
            return;
        }
        DatabaseWorker.read(() -> queueDao.count(id) != 0, false, onAnswer);
    }

    /** The current queue's songs in track order, answered on the main thread. */
    public void getMedia(java.util.function.Consumer<List<Child>> onAnswer) {
        String id = currentQueueId();
        if (id == null) {
            onAnswer.accept(new ArrayList<>());
            return;
        }
        DatabaseWorker.read(() -> new ArrayList<Child>(queueDao.getAllSimple(id)), new ArrayList<>(), onAnswer);
    }

    public int count() {
        String id = currentQueueId();
        if (id == null) return 0;
        return DatabaseWorker.read(() -> queueDao.count(id), 0);
    }

    public void setLastPlayedTimestamp(String id) {
        String queueId = currentQueueId();
        if (queueId != null) setLastPlayedTimestamp(queueId, id);
    }

    public void setLastPlayedTimestamp(String queueId, String id) {
        long now = System.currentTimeMillis();
        DatabaseWorker.write(() -> queueDao.setLastPlay(queueId, id, now));
    }

    /**
     * Marks a song as the one to come back to, and stores how far into it playback had got.
     * This write moves both columns together, so a pause cannot leave the pointer on one row
     * and the position on another. setLastPlayedTimestamp moves last_play on its own, so a
     * song reached by a track change can still carry a position from an earlier pause.
     */
    public void setResumePoint(String id, long positionMs) {
        String queueId = currentQueueId();
        if (queueId != null) setResumePoint(queueId, id, positionMs);
    }

    public void setResumePoint(String queueId, String id, long positionMs) {
        long now = System.currentTimeMillis();
        DatabaseWorker.write(() -> queueDao.setResumePoint(queueId, id, now, positionMs));
    }

    /** The current queue's row to resume, or null when there is none. */
    public Queue getLastPlayedMedia() {
        String queueId = currentQueueId();
        if (queueId == null) return null;
        return getLastPlayedMedia(queueId);
    }

    public Queue getLastPlayedMedia(String queueId) {
        return DatabaseWorker.read(() -> queueDao.getLastPlayed(queueId), null);
    }

    // ---- QueueManager.Store: blocking, on the caller's thread (MediaManager's background) ------

    @Override
    public List<QueueInfo> all() {
        return DatabaseWorker.read(queueListDao::getAll, Collections.emptyList());
    }

    @Override
    @Nullable
    public QueueInfo get(String id) {
        return DatabaseWorker.read(() -> queueListDao.get(id), null);
    }

    @Override
    @Nullable
    public QueueInfo findBySource(String type, String id) {
        return DatabaseWorker.read(() -> queueListDao.findBySource(type, id), null);
    }

    @Override
    public void insert(QueueInfo queue) {
        DatabaseWorker.write(() -> queueListDao.insert(queue));
    }

    @Override
    public void update(QueueInfo queue) {
        DatabaseWorker.write(() -> queueListDao.update(queue));
    }

    @Override
    public void delete(String id) {
        deleteQueue(id);
    }

    @Override
    public void deleteAll() {
        deleteEverything();
    }

    @Override
    public boolean hasSong(String id, String songId) {
        return DatabaseWorker.read(() -> queueDao.hasSong(id, songId), false);
    }

    @Override
    @Nullable
    public QueueInfo evictable(String currentId) {
        return DatabaseWorker.read(() -> queueListDao.leastRecentlyUsedEvictable(currentId), null);
    }

    @Override
    public int countCapped() {
        return DatabaseWorker.read(queueListDao::countCapped, 0);
    }
}
