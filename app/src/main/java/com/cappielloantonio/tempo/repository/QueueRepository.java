package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;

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
import com.cappielloantonio.tempo.model.SongColumns;
import com.cappielloantonio.tempo.model.QueueInfo;
import com.cappielloantonio.tempo.model.QueueResume;
import com.cappielloantonio.tempo.model.QueueSummary;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.PlayQueue;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;
import com.cappielloantonio.tempo.service.QueueManager;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * The play queues' songs. Every write runs on the queue lane ({@link DatabaseWorker#queue()}), in
 * the order asked for, and a read waits for the writes asked for before it.
 *
 * <p>Calls without a queue id work on the current queue (the {@code current_queue_id} pref), read
 * when the call is made: a write lands on the queue that was current when it was asked for. With no
 * current queue, writes do nothing and reads are empty.
 */
public class QueueRepository implements QueueManager.Store {
    private static final String TAG = "QueueRepository";

    // The queue tables have a database lane of their own (code health PB-1)
    private static final DatabaseWorker.Lane DB = DatabaseWorker.queue();

    private static MutableLiveData<String> currentQueueId;

    private final QueueDao queueDao = AppDatabase.getInstance().queueDao();
    private final QueueListDao queueListDao = AppDatabase.getInstance().queueListDao();

    // Created on first use, not in a static initializer: tests load the class before App is mocked
    private static synchronized MutableLiveData<String> currentQueueIdHolder() {
        if (currentQueueId == null) currentQueueId = new MutableLiveData<>(Preferences.getCurrentQueueId());
        return currentQueueId;
    }

    /** The current queue's id, followed by the queue page so it shows switches. */
    @NonNull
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
    @NonNull
    public LiveData<List<Queue>> getLiveQueue() {
        return Transformations.switchMap(currentQueueIdLive(), id -> id == null
                ? new MutableLiveData<>(Collections.emptyList())
                : queueDao.getAll(id));
    }

    /** Every queue, pinned first, then the most recently used. */
    @NonNull
    public LiveData<List<QueueSummary>> getQueuesLive() {
        return queueListDao.getAllLive();
    }

    /** One queue's songs in track order. Blocks until the writes asked for before have landed. */
    @NonNull
    public List<Child> getMedia(String queueId) {
        List<Queue> rows = DB.read(() -> queueDao.getAllSimple(queueId), Collections.emptyList());
        return SongColumns.toChildren(rows);
    }

    @NonNull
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

    /**
     * Saves the queue on the server; {@code onSaved} hears whether the server stored it. The answer
     * was ignored and the page said "saved" at once, offline or refused alike (v1 review NET-4).
     */
    public void savePlayQueue(List<String> ids, String current, long position, @NonNull Consumer<Boolean> onSaved) {
        App.getSubsonicClientInstance(false)
                .getBookmarksClient()
                .savePlayQueue(ids, current, position)
                .enqueue(SubsonicCallbacks.onAccepted(response -> onSaved.accept(true), () -> onSaved.accept(false)));
    }

    public void insert(Child media, boolean reset, int afterIndex) {
        insertAll(Collections.singletonList(media), reset, afterIndex);
    }

    /**
     * Puts {@code toAdd} into the current queue at {@code afterIndex}, or makes it the whole queue
     * when {@code reset}. An insert writes only the new rows and shifts the ones after (PB-2).
     */
    public void insertAll(List<Child> toAdd, boolean reset, int afterIndex) {
        List<Child> songs = new ArrayList<>(toAdd);
        String id = currentQueueId();
        if (id == null) return;

        DB.write(() -> {
            List<Queue> rows = new ArrayList<>();
            for (Child song : songs) rows.add(new Queue(song));
            if (reset) {
                replaceFresh(id, rows);
                return;
            }
            // afterIndex can be stale or out of range (e.g. after a reset); clamp it to the list
            int insertionIndex = Math.max(0, Math.min(afterIndex, queueDao.count(id)));
            queueDao.insertAt(id, insertionIndex, rows);
        });
    }

    /**
     * As {@link #insertAll} without a reset, for songs the player took at {@code playerIndex}: they go
     * after the {@code occurrence}-th row (from 0) of song {@code beforeId}, the player's item before
     * them. The player holds only the rows it can play (offline, the downloaded ones), so its
     * positions aren't the table's. Without that row (or with {@code beforeId} null) the position is
     * used as it is, clamped.
     */
    public void insertAllAfter(List<Child> toAdd, int playerIndex, @Nullable String beforeId, int occurrence) {
        List<Child> songs = new ArrayList<>(toAdd);
        String id = currentQueueId();
        if (id == null) return;

        DB.write(() -> {
            List<Queue> rows = new ArrayList<>();
            for (Child song : songs) rows.add(new Queue(song));
            int at = Math.max(0, Math.min(playerIndex, queueDao.count(id)));
            if (beforeId != null) {
                int left = occurrence;
                List<Queue> stored = queueDao.getAllSimple(id);
                for (int row = 0; stored != null && row < stored.size(); row++) {
                    if (beforeId.equals(stored.get(row).getId()) && left-- == 0) {
                        at = row + 1;
                        break;
                    }
                }
            }
            queueDao.insertAt(id, at, rows);
        });
    }

    /** Makes {@code songs} the whole of queue {@code queueId}, current or not. */
    public void replaceSongs(String queueId, List<Child> songs) {
        List<Child> snapshot = new ArrayList<>(songs);
        DB.write(() -> {
            List<Queue> rows = new ArrayList<>();
            for (Child song : snapshot) rows.add(new Queue(song));
            replaceFresh(queueId, rows);
        });
    }

    /**
     * Stores the same queue in a new order, or with songs removed (shuffle the rest). Each song
     * keeps when it was last played and how far: those are stored apart from the rows (DB-1).
     */
    public void reorder(List<Child> queue) {
        List<Child> songs = new ArrayList<>(queue);
        String id = currentQueueId();
        if (id == null) return;

        DB.write(() -> rewrite(id, songs));
    }

    /**
     * A drag: the song at {@code from} now sits at {@code to} in {@code after}, the caller's list
     * once moved. Only the rows between move; if the table doesn't hold that song at {@code from},
     * the queue is rewritten from {@code after}.
     */
    public void move(List<Child> after, int from, int to) {
        List<Child> songs = new ArrayList<>(after);
        String id = currentQueueId();
        if (id == null || to < 0 || to >= songs.size()) return;
        String songId = songs.get(to).getId();

        DB.write(() -> {
            if (!queueDao.move(id, from, to, songId)) rewrite(id, songs);
        });
    }

    /**
     * A swipe: song {@code songId} was at {@code index}, and {@code after} is the caller's list
     * without it. Deletes that row and closes up, or rewrites from {@code after} as {@link #move}.
     */
    public void removeAt(List<Child> after, int index, String songId) {
        List<Child> songs = new ArrayList<>(after);
        String id = currentQueueId();
        if (id == null) return;

        DB.write(() -> {
            if (!queueDao.removeAt(id, index, songId)) rewrite(id, songs);
        });
    }

    // Runs on the queue lane: the queue's rows become songs, in that order; resume points stay
    private void rewrite(String queueId, List<Child> songs) {
        List<Queue> rows = new ArrayList<>();
        for (Child song : songs) rows.add(new Queue(song));
        replace(queueId, rows);
    }

    // Runs on the queue lane: new songs, so the old songs' resume points go
    private void replaceFresh(String queueId, List<Queue> queue) {
        numbered(queue);
        queueDao.replaceAllFresh(queueId, queue);
    }

    private static void numbered(List<Queue> queue) {
        for (int i = 0; i < queue.size(); i++) {
            queue.get(i).setTrackOrder(i);
        }
    }

    // Runs on the queue lane
    private void replace(String queueId, List<Queue> queue) {
        numbered(queue);
        queueDao.replaceAll(queueId, queue);
    }

    /** A queue and its songs, together. */
    public void deleteQueue(String queueId) {
        DB.write(() -> queueDao.deleteQueueAndSongs(queueId));
    }

    /** Every queue (logging out). */
    public void deleteEverything() {
        DB.write(queueDao::deleteEverything);
    }

    /** Whether the current queue has songs, answered on the main thread (code health DATA-2). */
    public void hasSongs(@NonNull java.util.function.Consumer<Boolean> onAnswer) {
        String id = currentQueueId();
        if (id == null) {
            onAnswer.accept(false);
            return;
        }
        DB.read(() -> queueDao.count(id) != 0, false, onAnswer);
    }

    /** The current queue's songs in track order, answered on the main thread. */
    public void getMedia(@NonNull java.util.function.Consumer<List<Child>> onAnswer) {
        String id = currentQueueId();
        if (id == null) {
            onAnswer.accept(new ArrayList<>());
            return;
        }
        DB.read(() -> SongColumns.toChildren(queueDao.getAllSimple(id)), new ArrayList<>(), onAnswer);
    }

    public void setLastPlayedTimestamp(String queueId, String id) {
        long now = System.currentTimeMillis();
        DB.write(() -> queueDao.setLastPlay(queueId, id, now));
    }

    /**
     * Stores how far into a song playback had got, and marks it as the one to come back to; both
     * together, so the pointer and the position can't land on different songs.
     */
    @Override
    public void savePosition(String queueId, String id, long positionMs) {
        long now = System.currentTimeMillis();
        DB.write(() -> queueDao.setResumePoint(queueId, id, now, positionMs));
    }

    @Override
    public long position(String queueId, String id) {
        Long position = DB.read(() -> queueDao.position(queueId, id), null);
        return position != null ? position : 0;
    }

    @Nullable
    public QueueResume getLastPlayedMedia(String queueId) {
        return DB.read(() -> queueDao.getLastPlayed(queueId), null);
    }

    // ---- QueueManager.Store: blocking, on the caller's thread (MediaManager's background) ------

    @Override
    @NonNull
    public List<QueueInfo> all() {
        return DB.read(queueListDao::getAll, Collections.emptyList());
    }

    @Override
    @Nullable
    public QueueInfo get(String id) {
        return DB.read(() -> queueListDao.get(id), null);
    }

    @Override
    @Nullable
    public QueueInfo findBySource(String type, String id) {
        return DB.read(() -> queueListDao.findBySource(type, id), null);
    }

    @Override
    public void insert(QueueInfo queue) {
        DB.write(() -> queueListDao.insert(queue));
    }

    @Override
    public void update(QueueInfo queue) {
        DB.write(() -> queueListDao.update(queue));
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
        return DB.read(() -> queueDao.hasSong(id, songId), false);
    }

    @Override
    @Nullable
    public QueueInfo evictable(String currentId) {
        return DB.read(() -> queueListDao.leastRecentlyUsedEvictable(currentId), null);
    }

    @Override
    public int countCapped() {
        return DB.read(queueListDao::countCapped, 0);
    }
}
