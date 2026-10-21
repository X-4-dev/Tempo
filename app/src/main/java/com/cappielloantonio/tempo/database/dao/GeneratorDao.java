package com.cappielloantonio.tempo.database.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import com.cappielloantonio.tempo.model.GeneratorRow;

import java.util.List;

@Dao
public interface GeneratorDao {
    @Query("SELECT * FROM generator WHERE server_id = :serverId AND user = :user ORDER BY name COLLATE NOCASE, id")
    LiveData<List<GeneratorRow>> live(String serverId, String user);

    @Query("SELECT * FROM generator WHERE server_id = :serverId AND user = :user ORDER BY name COLLATE NOCASE, id")
    List<GeneratorRow> all(String serverId, String user);

    @Query("SELECT * FROM generator WHERE id = :id")
    GeneratorRow get(long id);

    @Insert
    long insert(GeneratorRow row);

    @Update
    void update(GeneratorRow row);

    @Query("DELETE FROM generator WHERE id = :id")
    void delete(long id);
}
