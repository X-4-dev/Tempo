package com.cappielloantonio.tempo.database.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.cappielloantonio.tempo.model.PinnedPlaylist;

import java.util.List;

@Dao
public interface PlaylistDao {
    @Query("SELECT * FROM playlist")
    LiveData<List<PinnedPlaylist>> getAll();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insert(PinnedPlaylist playlist);

    @Delete
    void delete(PinnedPlaylist playlist);
}