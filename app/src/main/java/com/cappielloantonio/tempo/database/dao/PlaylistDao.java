package com.cappielloantonio.tempo.database.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import com.cappielloantonio.tempo.model.PinnedPlaylist;

import java.util.Collection;
import java.util.List;

/** The playlists pinned to Home, each kept with the login that pinned it (code review 2026-11-11, Q5). */
@Dao
public abstract class PlaylistDao {
    /** This login's pins. A pin without a login (from before version 21) isn't among them until claimed. */
    @Query("SELECT * FROM playlist WHERE server_id = :serverId AND user = :user")
    public abstract LiveData<List<PinnedPlaylist>> getAll(String serverId, String user);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    public abstract void insert(PinnedPlaylist playlist);

    /** Unpins the playlist for this login; a pin of it without a login goes too, or the next claim would bring it back. */
    @Query("DELETE FROM playlist WHERE id = :id AND ((server_id = :serverId AND user = :user) OR server_id = '')")
    public abstract void delete(String id, String serverId, String user);

    /** A deleted server's pins: no login could be shown them again (code review 2026-11-11, F20). */
    @Query("DELETE FROM playlist WHERE server_id = :serverId")
    public abstract void deleteForServer(String serverId);

    @Query("SELECT id FROM playlist WHERE server_id = ''")
    protected abstract List<String> unownedIds();

    @Query("UPDATE OR REPLACE playlist SET server_id = :serverId, user = :user WHERE server_id = '' AND id = :id")
    protected abstract void claimOne(String id, String serverId, String user);

    /**
     * The pins without a login that are among this login's playlists on the server become its own:
     * the pins made before they were kept per login. One that isn't among them stays as it is, for
     * the account whose server lists it.
     */
    @Transaction
    public void claim(Collection<String> serverPlaylistIds, String serverId, String user) {
        for (String id : unownedIds()) {
            if (serverPlaylistIds.contains(id)) claimOne(id, serverId, user);
        }
    }
}
