package com.cappielloantonio.tempo.database.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.cappielloantonio.tempo.model.Download;

import java.util.Date;
import java.util.List;

@Dao
public interface DownloadDao {
    @Query("SELECT * FROM download WHERE download_state = 1 ORDER BY artist, album, disc_number, track ASC")
    LiveData<List<Download>> getAll();

    @Query("SELECT * FROM download WHERE id = :id")
    Download getOne(String id);

    @Query("SELECT * FROM download")
    List<Download> getEvery();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insert(Download download);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(List<Download> downloads);

    @Query("UPDATE download SET download_state = 1 WHERE id = :id")
    void update(String id);

    @Query("DELETE FROM download WHERE id = :id")
    void delete(String id);

    @Query("DELETE FROM download")
    void deleteAll();

    /** A song starred or unstarred elsewhere: every copy of it here follows (null when unstarred). */
    @Query("UPDATE download SET starred = :starred WHERE id = :songId")
    void setStarred(String songId, Date starred);

    /** A song rated elsewhere: every copy of it here follows (null when the rating was cleared). */
    @Query("UPDATE download SET user_rating = :rating WHERE id = :songId")
    void setUserRating(String songId, Integer rating);
}
