package com.cappielloantonio.tempo.library.db;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.annotation.NonNull;

/**
 * The local copy of one server's library for one user, in a file of its own (not tempo_db). A
 * schema change wipes it (a resync, an hour on a large library) unless a migration is given: index
 * changes come by migration. Never VACUUM it: FTS joins, random samples and
 * the seeded order rely on implicit rowids.
 */
@Database(
        version = 4,
        exportSchema = false,
        entities = {GenreRow.class, ArtistRow.class, AlbumRow.class, SongRow.class, AlbumGenreRow.class, SongGenreRow.class, AlbumArtistRow.class, LibraryRow.class, SyncStateRow.class, SongFts.class, AlbumFts.class, ArtistFts.class, SongFactsRow.class, SongValueRow.class, SongArtistRow.class, LovedArtistRow.class}
)
public abstract class LibraryDatabase extends RoomDatabase {
    public static LibraryDatabase open(Context context, String fileName) {
        return Room.databaseBuilder(context.getApplicationContext(), LibraryDatabase.class, fileName)
                .addMigrations(MIGRATION_2_3)
                .fallbackToDestructiveMigration()
                .addCallback(TRIGGERS)
                .build();
    }

    /**
     * The rule-field tables are keyed on song.rowid, so no foreign key can cascade: one trigger deletes
     * their rows with their song, in the deleting statement's transaction, whichever delete it is (the
     * sweep, Quick Scan's re-keying, an album's songs). Created on every open, not in onCreate: a
     * destructive migration recreates the tables without calling onCreate.
     */
    public static final RoomDatabase.Callback TRIGGERS = new RoomDatabase.Callback() {
        @Override
        public void onOpen(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TRIGGER IF NOT EXISTS song_facts_gone AFTER DELETE ON song BEGIN "
                    + "DELETE FROM song_facts WHERE song_rowid = old.rowid; "
                    + "DELETE FROM song_value WHERE song_rowid = old.rowid; "
                    + "DELETE FROM song_artist WHERE song_rowid = old.rowid; "
                    + "END");
        }
    };

    /** Indexes for the pages' first reads (functional pass 2026-10-17): Recently added and New releases
     * in index order, the synced libraries by album. (Album indexes only: one over
     * 1.4 M songs would hold the first read up for as long as it takes to build.) */
    static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("DROP INDEX IF EXISTS `index_album_created_at`");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_album_created_at_id` ON `album` (`created_at`, `id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_album_max_year_created_at_id` ON `album` (`max_year`, `created_at`, `id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_album_library_id` ON `album` (`library_id`)");
        }
    };

    public abstract SyncDao syncDao();

    public abstract BrowseDao browseDao();
}
