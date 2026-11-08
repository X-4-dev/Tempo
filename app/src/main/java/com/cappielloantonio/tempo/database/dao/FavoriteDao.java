package com.cappielloantonio.tempo.database.dao;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import com.cappielloantonio.tempo.model.Favorite;

import java.util.List;

/** The offline star queue, kept per login (v1 review DATA-1). */
@Dao
public interface FavoriteDao {
    @Query("SELECT * FROM favorite WHERE server_id = :serverId AND user = :user")
    List<Favorite> getAll(String serverId, String user);

    /** Rows from before version 20 have no login; see {@link Favorite}. */
    @Query("UPDATE favorite SET server_id = :serverId, user = :user WHERE server_id = ''")
    void claimUnowned(String serverId, String user);

    /** This login's queued changes, with any from before version 20 claimed for it first. */
    @Transaction
    default List<Favorite> takeAll(String serverId, String user) {
        claimUnowned(serverId, user);
        return getAll(serverId, user);
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void insert(Favorite favorite);

    @Delete
    void delete(Favorite favorite);

    /** A deleted server's queued changes: no login can send them again (v1 review DATA-10). */
    @Query("DELETE FROM favorite WHERE server_id = :serverId")
    void deleteForServer(String serverId);

    /** Rows no replay claimed: from before version 20, with nobody logged in since to claim them. */
    @Query("DELETE FROM favorite WHERE server_id = ''")
    void deleteUnowned();
}
