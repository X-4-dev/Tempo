package com.cappielloantonio.tempo.library.db;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

/**
 * The local copy of one server's library for one user, in a file of its own (not tempo_db). A
 * schema change wipes it: a resync is all it costs. Never VACUUM it: FTS joins, random samples and
 * the seeded order rely on implicit rowids.
 */
@Database(
        version = 2,
        exportSchema = false,
        entities = {GenreRow.class, ArtistRow.class, AlbumRow.class, SongRow.class, AlbumGenreRow.class, SongGenreRow.class, AlbumArtistRow.class, LibraryRow.class, SyncStateRow.class, SongFts.class, AlbumFts.class, ArtistFts.class}
)
public abstract class LibraryDatabase extends RoomDatabase {
    public static LibraryDatabase open(Context context, String fileName) {
        return Room.databaseBuilder(context.getApplicationContext(), LibraryDatabase.class, fileName)
                .fallbackToDestructiveMigration()
                .build();
    }

    public abstract SyncDao syncDao();

    public abstract BrowseDao browseDao();
}
