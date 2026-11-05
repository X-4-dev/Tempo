package com.cappielloantonio.tempo.database.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import com.cappielloantonio.tempo.model.Queue;
import com.cappielloantonio.tempo.model.QueueResume;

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

    // ---- Edits that touch only the rows they change (code health PB-2) ------------------------

    /** Moves the rows from {@code from} to {@code to} (inclusive) by {@code by} places. */
    @Query("UPDATE queue SET track_order = track_order + :by WHERE queue_id = :queueId AND track_order BETWEEN :from AND :to")
    void shift(String queueId, int from, int to, int by);

    @Query("SELECT * FROM queue WHERE queue_id = :queueId AND track_order = :at LIMIT 1")
    Queue at(String queueId, int at);

    @Query("UPDATE queue SET track_order = :to WHERE row_id = :rowId")
    void place(long rowId, int to);

    @Query("DELETE FROM queue WHERE row_id = :rowId")
    void deleteRow(long rowId);

    /** Puts {@code rows} in at {@code at}, after shifting the rows from there on. */
    @Transaction
    default void insertAt(String queueId, int at, List<Queue> rows) {
        if (rows.isEmpty()) return;
        shift(queueId, at, Integer.MAX_VALUE - rows.size(), rows.size());
        for (int i = 0; i < rows.size(); i++) {
            Queue row = rows.get(i);
            row.setQueueId(queueId);
            row.setTrackOrder(at + i);
            row.setRowId(0);
        }
        insertAll(rows);
    }

    /**
     * Moves the song at {@code from} to {@code to}; the rows between close up. False, with nothing
     * changed, when the song at {@code from} isn't {@code songId} (the caller's list and the table
     * differ: it then rewrites the queue from its list).
     */
    @Transaction
    default boolean move(String queueId, int from, int to, String songId) {
        Queue row = at(queueId, from);
        if (row == null || !row.getId().equals(songId)) return false;
        if (from == to) return true;
        if (from < to) shift(queueId, from + 1, to, -1);
        else shift(queueId, to, from - 1, 1);
        place(row.getRowId(), to);
        return true;
    }

    /** Removes the song at {@code at}; the rows after close up. False as for {@link #move}. */
    @Transaction
    default boolean removeAt(String queueId, int at, String songId) {
        Queue row = at(queueId, at);
        if (row == null || !row.getId().equals(songId)) return false;
        deleteRow(row.getRowId());
        shift(queueId, at + 1, Integer.MAX_VALUE, -1);
        return true;
    }

    // ---- Resume points: a table of their own (code health DB-1) --------------------------------

    @Query("INSERT OR IGNORE INTO queue_resume (queue_id, song_id, last_play, position_ms) VALUES (:queueId, :id, 0, 0)")
    void addResumeRow(String queueId, String id);

    @Query("UPDATE queue_resume SET last_play = :timestamp WHERE queue_id = :queueId AND song_id = :id")
    void updateLastPlay(String queueId, String id, long timestamp);

    @Query("UPDATE queue_resume SET last_play = :timestamp, position_ms = :positionMs WHERE queue_id = :queueId AND song_id = :id")
    void updateResumePoint(String queueId, String id, long timestamp, long positionMs);

    /** The song was played at {@code timestamp}; a position stored for it before is kept. */
    @Transaction
    default void setLastPlay(String queueId, String id, long timestamp) {
        addResumeRow(queueId, id);
        updateLastPlay(queueId, id, timestamp);
    }

    @Transaction
    default void setResumePoint(String queueId, String id, long timestamp, long positionMs) {
        addResumeRow(queueId, id);
        updateResumePoint(queueId, id, timestamp, positionMs);
    }

    @Query("SELECT position_ms FROM queue_resume WHERE queue_id = :queueId AND song_id = :id")
    Long position(String queueId, String id);

    /** The most recently played song still in the queue, or null when none has been played. */
    @Query("SELECT * FROM queue_resume WHERE queue_id = :queueId AND song_id IN (SELECT id FROM queue WHERE queue_id = :queueId) "
            + "AND last_play > 0 ORDER BY last_play DESC LIMIT 1")
    QueueResume getLastPlayed(String queueId);

    @Query("DELETE FROM queue_resume WHERE queue_id = :queueId")
    void deleteResume(String queueId);

    /** New songs for the queue: the resume points of the old ones go too. */
    @Transaction
    default void replaceAllFresh(String queueId, List<Queue> rows) {
        deleteResume(queueId);
        replaceAll(queueId, rows);
    }

    @Query("DELETE FROM queue_list WHERE id = :queueId")
    void deleteListRow(String queueId);

    /** A queue and its songs, together. */
    @Transaction
    default void deleteQueueAndSongs(String queueId) {
        deleteResume(queueId);
        deleteSongs(queueId);
        deleteListRow(queueId);
    }

    @Query("DELETE FROM queue")
    void deleteAllSongs();

    @Query("DELETE FROM queue_list")
    void deleteAllListRows();

    @Query("DELETE FROM queue_resume")
    void deleteAllResume();

    /** Every queue and every song in them (logging out). */
    @Transaction
    default void deleteEverything() {
        deleteAllResume();
        deleteAllSongs();
        deleteAllListRows();
    }

    /** A song starred or unstarred elsewhere: every copy of it here follows (null when unstarred). */
    @Query("UPDATE queue SET starred = :starred WHERE id = :songId")
    void setStarred(String songId, Date starred);

    /** A song rated elsewhere: every copy of it here follows (null when the rating was cleared). */
    @Query("UPDATE queue SET user_rating = :rating WHERE id = :songId")
    void setUserRating(String songId, Integer rating);
}
