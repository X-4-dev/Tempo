package com.cappielloantonio.tempo.database.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import com.cappielloantonio.tempo.model.Queue;

import java.util.List;

@Dao
public interface QueueDao {
    @Query("SELECT * FROM queue")
    LiveData<List<Queue>> getAll();

    @Query("SELECT * FROM queue")
    List<Queue> getAllSimple();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insert(Queue songQueueObject);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(List<Queue> songQueueObjects);

    @Query("DELETE FROM queue")
    void deleteAll();

    /**
     * The whole queue, in one transaction: an observer of {@link #getAll()} never sees it empty
     * between the delete and the insert, and an interrupted rewrite leaves the old queue.
     */
    @Transaction
    default void replaceAll(List<Queue> queue) {
        deleteAll();
        insertAll(queue);
    }

    @Query("SELECT COUNT(*) FROM queue")
    int count();

    @Query("UPDATE queue SET last_play=:timestamp WHERE id=:id")
    void setLastPlay(String id, long timestamp);

    @Query("UPDATE queue SET last_play=:timestamp, playing_changed=:positionMs WHERE id=:id")
    void setResumePoint(String id, long timestamp, long positionMs);

    @Query("SELECT * FROM queue ORDER BY last_play DESC LIMIT 1")
    Queue getLastPlayed();
}