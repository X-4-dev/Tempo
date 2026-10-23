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
        version = 6,
        exportSchema = false,
        entities = {GenreRow.class, ArtistRow.class, AlbumRow.class, SongRow.class, AlbumGenreRow.class, SongGenreRow.class, AlbumArtistRow.class, LibraryRow.class, SyncStateRow.class, SongFts.class, AlbumFts.class, ArtistFts.class, SongFactsRow.class, SongValueRow.class, SongArtistRow.class, LovedArtistRow.class, LovedAlbumRow.class, ArtistDataRow.class, ArtistSimilarRow.class, ArtistTopSongRow.class}
)
public abstract class LibraryDatabase extends RoomDatabase {
    public static LibraryDatabase open(Context context, String fileName) {
        return Room.databaseBuilder(context.getApplicationContext(), LibraryDatabase.class, fileName)
                .addMigrations(MIGRATION_2_3, MIGRATION_4_5, MIGRATION_5_6)
                .fallbackToDestructiveMigration()
                .addCallback(TRIGGERS)
                .build();
    }

    /**
     * The rule-field tables are keyed on song.rowid, so no foreign key can cascade: one trigger deletes
     * their rows with their song, in the deleting statement's transaction, whichever delete it is (the
     * sweep, Quick Scan's re-keying, an album's songs). Created on every open, not in onCreate: a
     * destructive migration recreates the tables without calling onCreate.
     *
     * The partial indexes Room can't declare are made here too: the loved and the played songs, a few
     * rows among one per song, for Home's Starred tracks and Recently played (FOLLOWUPS 1.13, 2). Room
     * checks a migrated table's indexes against the entities', so every migration from version 5 drops them first
     * ({@link #dropOpenIndexes}); this recreates them after it.
     */
    public static final RoomDatabase.Callback TRIGGERS = new RoomDatabase.Callback() {
        @Override
        public void onOpen(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TRIGGER IF NOT EXISTS song_facts_gone AFTER DELETE ON song BEGIN "
                    + "DELETE FROM song_facts WHERE song_rowid = old.rowid; "
                    + "DELETE FROM song_value WHERE song_rowid = old.rowid; "
                    + "DELETE FROM song_artist WHERE song_rowid = old.rowid; "
                    + "END");
            db.execSQL("CREATE INDEX IF NOT EXISTS song_facts_loved ON song_facts (starred_at) WHERE starred = 1");
            db.execSQL("CREATE INDEX IF NOT EXISTS song_facts_played ON song_facts (play_date) WHERE play_date > 0");
        }
    };

    static void dropOpenIndexes(SupportSQLiteDatabase db) {
        db.execSQL("DROP INDEX IF EXISTS song_facts_loved");
        db.execSQL("DROP INDEX IF EXISTS song_facts_played");
    }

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

    /** Album loves, love dates for artists, and whether a listening check has run: Home's listening sections from the local copy. */
    static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            dropOpenIndexes(db);
            db.execSQL("CREATE TABLE IF NOT EXISTS `loved_album` (`album_id` TEXT NOT NULL, `starred_at` INTEGER NOT NULL, PRIMARY KEY(`album_id`))");
            db.execSQL("ALTER TABLE `sync_state` ADD COLUMN `listening_checked` INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `loved_artist` ADD COLUMN `starred_at` INTEGER NOT NULL DEFAULT 0");
        }
    };

    /**
     * Artists' bios, similar artists and top songs, for instant mixes and artist pages without the
     * server. No artist data mark yet, so the next sync reads the whole listing.
     */
    static final Migration MIGRATION_5_6 = new Migration(5, 6) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            dropOpenIndexes(db);
            db.execSQL("CREATE TABLE IF NOT EXISTS `artist_data` (`artist_id` TEXT NOT NULL, `biography` TEXT, `changed_at` INTEGER NOT NULL, "
                    + "`fetched_at` INTEGER, `seen_scan` INTEGER NOT NULL, PRIMARY KEY(`artist_id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_artist_data_seen_scan` ON `artist_data` (`seen_scan`)");
            db.execSQL("CREATE TABLE IF NOT EXISTS `artist_similar` (`artist_id` TEXT NOT NULL, `position` INTEGER NOT NULL, "
                    + "`similar_id` TEXT NOT NULL, PRIMARY KEY(`artist_id`, `position`))");
            db.execSQL("CREATE TABLE IF NOT EXISTS `artist_top_song` (`artist_id` TEXT NOT NULL, `position` INTEGER NOT NULL, "
                    + "`song_id` TEXT NOT NULL, PRIMARY KEY(`artist_id`, `position`))");
            db.execSQL("ALTER TABLE `sync_state` ADD COLUMN `artist_data_mark` INTEGER");
            db.execSQL("ALTER TABLE `sync_state` ADD COLUMN `ready_artist_data` INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `sync_state` ADD COLUMN `waiting_for_scan` INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `sync_state` ADD COLUMN `artist_data_pass` TEXT");
            db.execSQL("ALTER TABLE `sync_state` ADD COLUMN `artist_data_offset` INTEGER NOT NULL DEFAULT 0");
        }
    };

    public abstract SyncDao syncDao();

    public abstract BrowseDao browseDao();
}
