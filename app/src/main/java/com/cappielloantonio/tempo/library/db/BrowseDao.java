package com.cappielloantonio.tempo.library.db;

import androidx.room.Dao;
import androidx.room.Query;

import java.util.List;

/** What the app reads from the local library. */
@Dao
public abstract class BrowseDao {
    /** The music libraries that have synced albums, by name (the only ones offered, plan deviation 25). */
    @Query("SELECT * FROM library WHERE EXISTS (SELECT 1 FROM album WHERE album.library_id = library.id) ORDER BY name COLLATE NOCASE, id")
    public abstract List<LibraryRow> syncedLibraries();

    @Query("SELECT (SELECT COUNT(*) FROM artist) AS artists, (SELECT COUNT(*) FROM album) AS albums, (SELECT COUNT(*) FROM song) AS songs")
    public abstract LibraryCounts counts();
}
