package com.cappielloantonio.tempo.database.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.cappielloantonio.tempo.model.QueueInfo;
import com.cappielloantonio.tempo.model.QueueSummary;

import java.util.List;

@Dao
public interface QueueListDao {
    /** Pinned first, then the most recently used, each with its song count and current song. */
    @Query("SELECT ql.*, "
            + "(SELECT COUNT(*) FROM queue q WHERE q.queue_id = ql.id) AS song_count, "
            + "(SELECT MIN(q.track_order) FROM queue q WHERE q.queue_id = ql.id AND q.id = ql.current_song_id) AS current_track_order, "
            + "(SELECT q.cover_art_id FROM queue q WHERE q.queue_id = ql.id AND q.id = ql.current_song_id LIMIT 1) AS current_cover_art_id "
            + "FROM queue_list ql ORDER BY ql.pinned DESC, ql.last_used DESC")
    LiveData<List<QueueSummary>> getAllLive();

    @Query("SELECT * FROM queue_list ORDER BY pinned DESC, last_used DESC")
    List<QueueInfo> getAll();

    @Query("SELECT * FROM queue_list WHERE id = :id")
    QueueInfo get(String id);

    @Query("SELECT * FROM queue_list WHERE source_type = :type AND source_id = :id")
    QueueInfo findBySource(String type, String id);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insert(QueueInfo queue);

    @Update
    void update(QueueInfo queue);

    /** The queue the cap drops first: never a pinned or generator queue, nor {@code currentId}. */
    @Query("SELECT * FROM queue_list WHERE pinned = 0 AND source_type != 'GENERATOR' AND id != :currentId ORDER BY last_used ASC LIMIT 1")
    QueueInfo leastRecentlyUsedEvictable(String currentId);

    /** The queues that count towards the cap: pinned and generator queues don't. */
    @Query("SELECT COUNT(*) FROM queue_list WHERE pinned = 0 AND source_type != 'GENERATOR'")
    int countCapped();
}
