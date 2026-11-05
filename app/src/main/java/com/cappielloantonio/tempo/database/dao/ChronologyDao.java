package com.cappielloantonio.tempo.database.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import com.cappielloantonio.tempo.model.Chronology;

import java.util.Date;
import java.util.List;

/** The play history: a row per play (see {@link Chronology}). */
@Dao
public interface ChronologyDao {
    /**
     * "Your top songs": the {@code limit} songs played most on the server from {@code endDate} up to (not
     * including) {@code startDate}, each as its latest play there; as many plays, newest first.
     */
    @Query("SELECT chronology.* FROM chronology " +
            "JOIN (SELECT MAX(uid) AS latest, COUNT(*) AS plays FROM chronology " +
            "WHERE timestamp >= :endDate AND timestamp < :startDate AND server = :server GROUP BY id) AS played " +
            "ON chronology.uid = played.latest " +
            "ORDER BY played.plays DESC, chronology.timestamp DESC LIMIT :limit")
    LiveData<List<Chronology>> getAllFrom(long startDate, long endDate, String server, int limit);

    /** Home's first page: the top 20. */
    default LiveData<List<Chronology>> getAllFrom(long startDate, long endDate, String server) {
        return getAllFrom(startDate, endDate, server, 20);
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insert(Chronology chronologyObject);

    /** Drops the plays from before {@code before}: only "Your top songs" reads them, within its window. */
    @Query("DELETE FROM chronology WHERE timestamp < :before")
    void prune(long before);

    /** Records a play and drops the plays from before {@code pruneBefore} (see {@link #prune}). */
    @Transaction
    default void insertPlay(Chronology play, long pruneBefore) {
        insert(play);
        prune(pruneBefore);
    }

    /** A song starred or unstarred elsewhere: every copy of it here follows (null when unstarred). */
    @Query("UPDATE chronology SET starred = :starred WHERE id = :songId")
    void setStarred(String songId, Date starred);

    /** A song rated elsewhere: every copy of it here follows (null when the rating was cleared). */
    @Query("UPDATE chronology SET user_rating = :rating WHERE id = :songId")
    void setUserRating(String songId, Integer rating);
}
