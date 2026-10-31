package com.cappielloantonio.tempo.database.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import com.cappielloantonio.tempo.model.Queue;

import java.util.Date;
import java.util.List;

/** The songs of each queue, by queue id. */
@Dao
public interface QueueDao {
    @Query("SELECT * FROM queue WHERE queue_id = :queueId ORDER BY track_order")
    LiveData<List<Queue>> getAll(String queueId);

    @Query("SELECT * FROM queue WHERE queue_id = :queueId ORDER BY track_order")
    List<Queue> getAllSimple(String queueId);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(List<Queue> songQueueObjects);

    @Query("DELETE FROM queue WHERE queue_id = :queueId")
    void deleteSongs(String queueId);

    /**
     * The whole queue, in one transaction: an observer of {@link #getAll(String)} never sees it empty
     * between the delete and the insert, and an interrupted rewrite leaves the old queue.
     */
    @Transaction
    default void replaceAll(String queueId, List<Queue> rows) {
        for (Queue row : rows) row.setQueueId(queueId);
        deleteSongs(queueId);
        insertAll(rows);
    }

    @Query("SELECT COUNT(*) FROM queue WHERE queue_id = :queueId")
    int count(String queueId);

    @Query("SELECT EXISTS (SELECT 1 FROM queue WHERE queue_id = :queueId AND id = :songId)")
    boolean hasSong(String queueId, String songId);

    @Query("UPDATE queue SET last_play=:timestamp WHERE queue_id = :queueId AND id=:id")
    void setLastPlay(String queueId, String id, long timestamp);

    @Query("UPDATE queue SET last_play=:timestamp, playing_changed=:positionMs WHERE queue_id = :queueId AND id=:id")
    void setResumePoint(String queueId, String id, long timestamp, long positionMs);

    @Query("SELECT * FROM queue WHERE queue_id = :queueId ORDER BY last_play DESC LIMIT 1")
    Queue getLastPlayed(String queueId);

    @Query("DELETE FROM queue_list WHERE id = :queueId")
    void deleteListRow(String queueId);

    /** A queue and its songs, together. */
    @Transaction
    default void deleteQueueAndSongs(String queueId) {
        deleteSongs(queueId);
        deleteListRow(queueId);
    }

    @Query("DELETE FROM queue")
    void deleteAllSongs();

    @Query("DELETE FROM queue_list")
    void deleteAllListRows();

    /** Every queue and every song in them (logging out). */
    @Transaction
    default void deleteEverything() {
        deleteAllSongs();
        deleteAllListRows();
    }

    /** A song starred or unstarred elsewhere: every copy of it here follows (null when unstarred). */
    @Query("UPDATE queue SET starred = :starred WHERE id = :songId")
    void setStarred(String songId, Date starred);
}
