package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.QueueDao;
import com.cappielloantonio.tempo.model.Queue;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.PlayQueue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * The queue table. Every write runs on {@link DatabaseWorker}'s thread, in the order asked for, and
 * a read waits for the writes asked for before it.
 */
public class QueueRepository {
    private static final String TAG = "QueueRepository";

    private final QueueDao queueDao = AppDatabase.getInstance().queueDao();

    public LiveData<List<Queue>> getLiveQueue() {
        return queueDao.getAll();
    }

    /** The stored queue in track order. Blocks until the writes asked for before have landed. */
    public List<Child> getMedia() {
        List<Queue> rows = DatabaseWorker.read(queueDao::getAllSimple, Collections.emptyList());
        return new ArrayList<>(rows);
    }

    public MutableLiveData<PlayQueue> getPlayQueue() {
        MutableLiveData<PlayQueue> playQueue = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBookmarksClient()
                .getPlayQueue()
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse().getPlayQueue() != null) {
                            playQueue.setValue(response.body().getSubsonicResponse().getPlayQueue());
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        playQueue.setValue(null);
                    }
                });

        return playQueue;
    }

    public void savePlayQueue(List<String> ids, String current, long position) {
        App.getSubsonicClientInstance(false)
                .getBookmarksClient()
                .savePlayQueue(ids, current, position)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {

                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {

                    }
                });
    }

    public void insert(Child media, boolean reset, int afterIndex) {
        insertAll(Collections.singletonList(media), reset, afterIndex);
    }

    /**
     * Puts {@code toAdd} into the stored queue at {@code afterIndex}, or makes it the whole queue
     * when {@code reset}.
     */
    public void insertAll(List<Child> toAdd, boolean reset, int afterIndex) {
        List<Child> songs = new ArrayList<>(toAdd);

        DatabaseWorker.write(() -> {
            List<Queue> queue = reset ? new ArrayList<>() : new ArrayList<>(queueDao.getAllSimple());

            // afterIndex can be stale or out of range (e.g. after a reset); clamp it to the list
            int insertionIndex = Math.max(0, Math.min(afterIndex, queue.size()));
            for (int i = 0; i < songs.size(); i++) {
                queue.add(insertionIndex + i, new Queue(songs.get(i)));
            }

            replace(queue);
        });
    }

    /**
     * Stores the same queue in a new order, or with songs removed (drag, swipe, shuffle the rest).
     * Each song keeps when it was last played and how far, so the queue still resumes on the song
     * it would have resumed on; a rewrite used to clear both for every row.
     */
    public void reorder(List<Child> queue) {
        List<Child> songs = new ArrayList<>(queue);

        DatabaseWorker.write(() -> {
            Map<String, Queue> stored = new HashMap<>();
            for (Queue row : queueDao.getAllSimple()) stored.putIfAbsent(row.getId(), row);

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

            replace(rows);
        });
    }

    // Runs on the database thread
    private void replace(List<Queue> queue) {
        for (int i = 0; i < queue.size(); i++) {
            queue.get(i).setTrackOrder(i);
        }
        queueDao.replaceAll(queue);
    }

    public void deleteAll() {
        DatabaseWorker.write(queueDao::deleteAll);
    }

    public int count() {
        return DatabaseWorker.read(queueDao::count, 0);
    }

    public void setLastPlayedTimestamp(String id) {
        long now = System.currentTimeMillis();
        DatabaseWorker.write(() -> queueDao.setLastPlay(id, now));
    }

    /**
     * Marks a song as the one to come back to, and stores how far into it playback had got.
     * This write moves both columns together, so a pause cannot leave the pointer on one row
     * and the position on another. setLastPlayedTimestamp moves last_play on its own, so a
     * song reached by a track change can still carry a position from an earlier pause.
     */
    public void setResumePoint(String id, long positionMs) {
        long now = System.currentTimeMillis();
        DatabaseWorker.write(() -> queueDao.setResumePoint(id, now, positionMs));
    }

    /** The queue row to resume, or null when there is none. */
    public Queue getLastPlayedMedia() {
        return DatabaseWorker.read(queueDao::getLastPlayed, null);
    }
}
