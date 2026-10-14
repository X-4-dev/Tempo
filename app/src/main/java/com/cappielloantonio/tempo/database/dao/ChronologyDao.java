package com.cappielloantonio.tempo.database.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import com.cappielloantonio.tempo.model.Chronology;

import java.util.List;

/** The play history: a row per play (see {@link Chronology}). */
@Dao
public interface ChronologyDao {
    /** Each song played on the server once, at its latest play, newest first (Android Auto). */
    @Query("SELECT * FROM chronology WHERE uid IN (SELECT MAX(uid) FROM chronology WHERE server = :server GROUP BY id) " +
            "ORDER BY timestamp DESC LIMIT :count")
    LiveData<List<Chronology>> getLastPlayed(String server, int count);

    /**
     * "Your top songs": the 20 songs played most on the server from {@code endDate} up to (not
     * including) {@code startDate}, each as its latest play there; as many plays, newest first.
     */
    @Query("SELECT chronology.* FROM chronology " +
            "JOIN (SELECT MAX(uid) AS latest, COUNT(*) AS plays FROM chronology " +
            "WHERE timestamp >= :endDate AND timestamp < :startDate AND server = :server GROUP BY id) AS played " +
            "ON chronology.uid = played.latest " +
            "ORDER BY played.plays DESC, chronology.timestamp DESC LIMIT 20")
    LiveData<List<Chronology>> getAllFrom(long startDate, long endDate, String server);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insert(Chronology chronologyObject);

    /**
     * Drops the plays from before {@code before}, except each song's latest play on each server,
     * which "recently played" lists however long ago it was.
     */
    @Query("DELETE FROM chronology WHERE timestamp < :before AND uid NOT IN (SELECT MAX(uid) FROM chronology GROUP BY id, server)")
    void prune(long before);

    /** Records a play and drops the plays from before {@code pruneBefore} (see {@link #prune}). */
    @Transaction
    default void insertPlay(Chronology play, long pruneBefore) {
        insert(play);
        prune(pruneBefore);
    }
}
