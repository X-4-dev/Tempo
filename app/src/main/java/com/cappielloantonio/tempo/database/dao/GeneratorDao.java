package com.cappielloantonio.tempo.database.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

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

    @Query("UPDATE generator SET name = :name, rules = :rules, refresh = :refresh WHERE id = :id")
    void edit(long id, String name, String rules, String refresh);

    @Query("UPDATE generator SET name = :name WHERE id = :id")
    void rename(long id, String name);

    @Query("UPDATE generator SET generated_at = :atMs WHERE id = :id")
    void markGenerated(long id, long atMs);

    @Query("UPDATE generator SET waiting = :waiting WHERE id = :id")
    void setWaiting(long id, boolean waiting);

    /** A deleted server's generators: no login can reach them again (v1 review DATA-10). */
    @Query("DELETE FROM generator WHERE server_id = :serverId")
    void deleteForServer(String serverId);

    @Query("DELETE FROM generator WHERE id = :id")
    void delete(long id);
}
