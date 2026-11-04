package com.cappielloantonio.tempo.library.db;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.annotation.NonNull;

import java.util.concurrent.Executor;

/**
 * The local copy of one server's library for one user, in a file of its own (not tempo_db). A
 * schema change wipes it (a resync, an hour on a large library) unless a migration is given: index
 * changes come by migration. Never VACUUM it: FTS joins, random samples and
 * the seeded order rely on implicit rowids.
 */
@TypeConverters(ScanConverters.class)
@Database(
        version = 10,
        entities = {GenreRow.class, ArtistRow.class, AlbumRow.class, SongRow.class, AlbumGenreRow.class, SongGenreRow.class, AlbumArtistRow.class, LibraryRow.class, SyncStateRow.class, SongFts.class, AlbumFts.class, ArtistFts.class, SongFactsRow.class, SongValueRow.class, SongArtistRow.class, LovedArtistRow.class, LovedAlbumRow.class, ArtistDataRow.class, ArtistSimilarRow.class, ArtistTopSongRow.class}
)
public abstract class LibraryDatabase extends RoomDatabase {
    public static LibraryDatabase open(Context context, String fileName) {
        return builder(context, fileName).build();
    }

    /**
     * As {@link #open(Context, String)}, with Room's own queries (LiveData, paging) and transactions
     * on the given executors: LocalLibrary's reader and writer lanes, so they are bounded and counted
     * with the app's (code health LIB-T2).
     */
    public static LibraryDatabase open(Context context, String fileName, Executor queries, Executor transactions) {
        return builder(context, fileName).setQueryExecutor(queries).setTransactionExecutor(transactions).build();
    }

    private static RoomDatabase.Builder<LibraryDatabase> builder(Context context, String fileName) {
        return Room.databaseBuilder(context.getApplicationContext(), LibraryDatabase.class, fileName)
                .addMigrations(restoringSongIndexes(MIGRATION_2_3, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10))
                .fallbackToDestructiveMigration(false)
                // Room's default already, on a phone with enough memory; said here so a sync's long
                // writes never block the pages' reads on a phone where it would pick TRUNCATE
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                // A damaged file is still removed and the library starts empty, but no longer silently (LIB-R2)
                .openHelperFactory(new CorruptionReporting(new androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()))
                .addCallback(TRIGGERS);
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
        public void onCreate(@NonNull SupportSQLiteDatabase db) {
            // A new library's genre rows come with their songs' rowids (RowWriter): indexed while empty
            GenreRowids.index(db);
        }

        @Override
        public void onOpen(@NonNull SupportSQLiteDatabase db) {
            // The write-ahead log shrinks back to this after a checkpoint: a Full Scan's or GenreRowids'
            // writes left it at 258 MB on the emulator's nearly full disk (PERF-1)
            db.query("PRAGMA journal_size_limit = 16777216").close();
            db.execSQL("CREATE TRIGGER IF NOT EXISTS song_facts_gone AFTER DELETE ON song BEGIN "
                    + "DELETE FROM song_facts WHERE song_rowid = old.rowid; "
                    + "DELETE FROM song_value WHERE song_rowid = old.rowid; "
                    + "DELETE FROM song_artist WHERE song_rowid = old.rowid; "
                    + "END");
            db.execSQL("CREATE INDEX IF NOT EXISTS song_facts_loved ON song_facts (starred_at) WHERE starred = 1");
            db.execSQL("CREATE INDEX IF NOT EXISTS song_facts_played ON song_facts (play_date) WHERE play_date > 0");
            // The rated songs (the listening check's ratings pass) and the played ones with their counts
            // (the search's top genres): a few rows each, where a scan read one per song
            db.execSQL("CREATE INDEX IF NOT EXISTS song_facts_rated ON song_facts (song_rowid) WHERE rating != 0");
            db.execSQL("CREATE INDEX IF NOT EXISTS song_facts_counted ON song_facts (song_rowid, play_count) WHERE play_count > 0");
            // The rated albums (the search's Rated 4+): finding 2 among 181 k albums read them all, 0.8 s
            db.execSQL("CREATE INDEX IF NOT EXISTS album_rated ON album (id) WHERE rating != 0");
            // The word indexes' update triggers fire only when an indexed column is written (LIB-P1):
            // Room's fire on any update, so a scan stamping a row seen deleted and reinserted its words
            // Not while a first Full Scan writes its songs without them (LIB-P2): restoreSongIndexes makes them
            if (!songIndexesDropped(db)) indexedUpdateTriggers(db, "song_fts", "song", "title", "artist", "album");
            indexedUpdateTriggers(db, "album_fts", "album", "name", "album_artist");
            indexedUpdateTriggers(db, "artist_fts", "artist", "name");
        }
    };

    // Room's BEFORE/AFTER UPDATE content-sync triggers of [fts], made again as UPDATE OF [columns]
    static void indexedUpdateTriggers(SupportSQLiteDatabase db, String fts, String content, String... columns) {
        StringBuilder names = new StringBuilder();
        StringBuilder values = new StringBuilder();
        StringBuilder of = new StringBuilder();
        for (String column : columns) {
            names.append(", `").append(column).append('`');
            values.append(", NEW.`").append(column).append('`');
            if (of.length() > 0) of.append(", ");
            of.append('`').append(column).append('`');
        }
        String trigger = "room_fts_content_sync_" + fts + "_";
        db.execSQL("DROP TRIGGER IF EXISTS " + trigger + "BEFORE_UPDATE");
        db.execSQL("DROP TRIGGER IF EXISTS " + trigger + "AFTER_UPDATE");
        db.execSQL("CREATE TRIGGER " + trigger + "BEFORE_UPDATE BEFORE UPDATE OF " + of + " ON `" + content + "` BEGIN "
                + "DELETE FROM `" + fts + "` WHERE `docid`=OLD.`rowid`; END");
        db.execSQL("CREATE TRIGGER " + trigger + "AFTER_UPDATE AFTER UPDATE OF " + of + " ON `" + content + "` BEGIN "
                + "INSERT INTO `" + fts + "`(`docid`" + names + ") VALUES (NEW.`rowid`" + values + "); END");
    }

    static void dropOpenIndexes(SupportSQLiteDatabase db) {
        db.execSQL("DROP INDEX IF EXISTS song_facts_loved");
        db.execSQL("DROP INDEX IF EXISTS song_facts_played");
        db.execSQL("DROP INDEX IF EXISTS song_facts_rated");
        db.execSQL("DROP INDEX IF EXISTS song_facts_counted");
        db.execSQL("DROP INDEX IF EXISTS album_rated");
        // Made again by GenreRowids once the app has settled (a scan of the genre rows, in the background)
        db.execSQL("DROP INDEX IF EXISTS " + com.cappielloantonio.tempo.search.SearchSql.GENRE_ROWID_INDEX);
    }

    /** The version whose first Full Scan can leave the song indexes dropped (LIB-P2). */
    static final int SONG_INDEXES_DROPPABLE_FROM = 10;

    /**
     * Each migration from a version that can have the song indexes dropped restores them first: Room
     * checks the indexes after migrating, and a first scan stopped in SONGS leaves them dropped (code
     * review 2026-11-03). Older versions never dropped them, and their tables may lack the columns.
     */
    static Migration[] restoringSongIndexes(Migration... migrations) {
        Migration[] wrapped = new Migration[migrations.length];
        for (int i = 0; i < migrations.length; i++) {
            Migration migration = migrations[i];
            wrapped[i] = new Migration(migration.startVersion, migration.endVersion) {
                @Override
                public void migrate(@NonNull SupportSQLiteDatabase db) {
                    if (startVersion >= SONG_INDEXES_DROPPABLE_FROM) restoreSongIndexes(db);
                    migration.migrate(db);
                }
            };
        }
        return wrapped;
    }

    /**
     * The genre rows gain their songs' rowids (code health PERF-1). Only the column here, which costs
     * nothing: filling it over 7.1 M rows took about 10 minutes, so GenreRowids fills it in the
     * background and then makes its index; the search reads genres the old way until then.
     */
    static final Migration MIGRATION_9_10 = new Migration(9, 10) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            dropOpenIndexes(db);
            boolean has = false;
            try (android.database.Cursor c = db.query("PRAGMA table_info(`song_genre`)")) {
                while (c.moveToNext()) has |= "song_rowid".equals(c.getString(c.getColumnIndexOrThrow("name")));
            }
            if (!has) db.execSQL("ALTER TABLE `song_genre` ADD COLUMN `song_rowid` INTEGER NOT NULL DEFAULT 0");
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

    /**
     * Indexes for the unified search and the lookups that scanned the song table (2026-10-29): songs by
     * library, album artist, name and date added, an album's songs in track order (in place of the
     * album_id index), and song credits by artist. Kept rows, no resync: building them took about
     * 80 s on the emulator's 1.7 M-song library, once, where a resync takes 48 minutes.
     */
    static final Migration MIGRATION_6_7 = new Migration(6, 7) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            dropOpenIndexes(db);
            db.execSQL("DROP INDEX IF EXISTS `index_song_album_id`");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_album_id_disc_track` ON `song` (`album_id`, `disc`, `track`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_library_id` ON `song` (`library_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_album_artist_id` ON `song` (`album_artist_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_sort_title_id` ON `song` (`sort_title`, `id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_created_at_id` ON `song` (`created_at`, `id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_artist_artist_id` ON `song_artist` (`artist_id`)");
        }
    };

    /**
     * The search's word indexes gain a song's artist and album and an album's album artist, so
     * "nightmare halsey" finds the song (2026-10-29). Both are made again as Room makes them, triggers
     * included, and rebuilt from the kept rows: no resync.
     */
    static final Migration MIGRATION_7_8 = new Migration(7, 8) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            dropOpenIndexes(db);
            ftsTable(db, "song_fts", "song", "title", "artist", "album");
            ftsTable(db, "album_fts", "album", "name", "album_artist");
        }
    };

    // The song columns and their types as Room makes them from version 9: the table and the copy are both built from this
    private static final String[][] SONG_COLUMNS = {
            {"id", "TEXT NOT NULL"}, {"album_id", "TEXT"}, {"title", "TEXT"}, {"sort_title", "TEXT"}, {"artist", "TEXT"},
            {"artist_id", "TEXT"}, {"album", "TEXT"}, {"album_artist_id", "TEXT"}, {"track", "INTEGER NOT NULL"},
            {"disc", "INTEGER NOT NULL"}, {"year", "INTEGER NOT NULL"}, {"duration", "INTEGER NOT NULL"},
            {"bit_rate", "INTEGER NOT NULL"}, {"sample_rate", "INTEGER NOT NULL"}, {"bit_depth", "INTEGER NOT NULL"},
            {"channels", "INTEGER NOT NULL"}, {"suffix", "TEXT"}, {"content_type", "TEXT"}, {"size", "INTEGER NOT NULL"},
            {"path", "TEXT"}, {"cover_art", "TEXT"}, {"genre", "TEXT"}, {"created_at", "INTEGER NOT NULL"},
            {"library_id", "INTEGER"}, {"seen_scan", "INTEGER NOT NULL"},
    };

    /**
     * The song table loses its ReplayGain columns (2026-10-30: the app no longer levels volume). SQLite on
     * Android 11 can't drop a column, so the table is made again and its rows copied with their rowids: the
     * rule fields and the word index are keyed on them, so the index keeps its words and only its triggers
     * are made again. No resync. With foreign keys on, its genre links are kept aside and put back, since
     * dropping the old table would delete them by cascade.
     */
    static final Migration MIGRATION_8_9 = new Migration(8, 9) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            dropOpenIndexes(db);
            // Room migrates with foreign keys off (its onOpen turns them on): only with them on is there a cascade to undo
            boolean foreignKeys;
            try (android.database.Cursor c = db.query("PRAGMA foreign_keys")) {
                foreignKeys = c.moveToFirst() && c.getInt(0) != 0;
            }
            if (foreignKeys) {
                db.execSQL("CREATE TEMP TABLE `song_genre_kept` AS SELECT `song_id`, `genre_id` FROM `song_genre`");
            }
            StringBuilder defs = new StringBuilder();
            StringBuilder names = new StringBuilder();
            for (String[] column : SONG_COLUMNS) {
                defs.append('`').append(column[0]).append("` ").append(column[1]).append(", ");
                names.append(", `").append(column[0]).append('`');
            }
            db.execSQL("CREATE TABLE `song_new` (" + defs + "PRIMARY KEY(`id`))");
            db.execSQL("INSERT INTO `song_new` (`rowid`" + names + ") SELECT `rowid`" + names + " FROM `song`");
            // Its triggers and indexes go with it; song_facts_gone comes back on open, the word index's below
            db.execSQL("DROP TABLE `song`");
            db.execSQL("ALTER TABLE `song_new` RENAME TO `song`");
            if (foreignKeys) {
                db.execSQL("INSERT OR IGNORE INTO `song_genre` (`song_id`, `genre_id`) SELECT `song_id`, `genre_id` FROM `song_genre_kept`");
                db.execSQL("DROP TABLE `song_genre_kept`");
            }
            createSongIndexes(db);
            // The rowids are kept, so the word index still matches its rows: only its triggers went with the table
            ftsTriggers(db, "song_fts", "song", "title", "artist", "album");
        }
    };

    // An FTS4 index over [columns] of [content] as Room makes it, content-sync triggers included, filled from its rows
    private static void ftsTable(SupportSQLiteDatabase db, String fts, String content, String... columns) {
        StringBuilder defs = new StringBuilder();
        for (String column : columns) {
            defs.append('`').append(column).append("` TEXT, ");
        }
        for (String when : new String[]{"BEFORE_UPDATE", "BEFORE_DELETE", "AFTER_UPDATE", "AFTER_INSERT"}) {
            db.execSQL("DROP TRIGGER IF EXISTS room_fts_content_sync_" + fts + "_" + when);
        }
        db.execSQL("DROP TABLE IF EXISTS `" + fts + "`");
        db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS `" + fts + "` USING FTS4(" + defs + "tokenize=unicode61 `remove_diacritics=2`, content=`" + content + "`)");
        ftsTriggers(db, fts, content, columns);
        db.execSQL("INSERT INTO `" + fts + "`(`" + fts + "`) VALUES('rebuild')");
    }

    // The content-sync triggers of the FTS4 index [fts] over [columns] of [content], as Room makes them
    private static void ftsTriggers(SupportSQLiteDatabase db, String fts, String content, String... columns) {
        StringBuilder names = new StringBuilder();
        StringBuilder values = new StringBuilder();
        for (String column : columns) {
            names.append(", `").append(column).append('`');
            values.append(", NEW.`").append(column).append('`');
        }
        String trigger = "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_" + fts + "_";
        String insert = "INSERT INTO `" + fts + "`(`docid`" + names + ") VALUES (NEW.`rowid`" + values + "); END";
        String delete = "DELETE FROM `" + fts + "` WHERE `docid`=OLD.`rowid`; END";
        db.execSQL(trigger + "BEFORE_UPDATE BEFORE UPDATE ON `" + content + "` BEGIN " + delete);
        db.execSQL(trigger + "BEFORE_DELETE BEFORE DELETE ON `" + content + "` BEGIN " + delete);
        db.execSQL(trigger + "AFTER_UPDATE AFTER UPDATE ON `" + content + "` BEGIN " + insert);
        db.execSQL(trigger + "AFTER_INSERT AFTER INSERT ON `" + content + "` BEGIN " + insert);
    }

    // The song table's secondary indexes, as the entity declares them
    private static final String[] SONG_INDEXES = {
            "CREATE INDEX IF NOT EXISTS `index_song_album_id_disc_track` ON `song` (`album_id`, `disc`, `track`)",
            "CREATE INDEX IF NOT EXISTS `index_song_artist_id` ON `song` (`artist_id`)",
            "CREATE INDEX IF NOT EXISTS `index_song_year` ON `song` (`year`)",
            "CREATE INDEX IF NOT EXISTS `index_song_seen_scan` ON `song` (`seen_scan`)",
            "CREATE INDEX IF NOT EXISTS `index_song_library_id` ON `song` (`library_id`)",
            "CREATE INDEX IF NOT EXISTS `index_song_album_artist_id` ON `song` (`album_artist_id`)",
            "CREATE INDEX IF NOT EXISTS `index_song_sort_title_id` ON `song` (`sort_title`, `id`)",
            "CREATE INDEX IF NOT EXISTS `index_song_created_at_id` ON `song` (`created_at`, `id`)",
    };

    static void createSongIndexes(SupportSQLiteDatabase db) {
        for (String index : SONG_INDEXES) db.execSQL(index);
    }

    /**
     * A first Full Scan's songs are written without the song table's secondary indexes and its word
     * index's triggers (code health LIB-P2): 100,000 songs took 20.9 s to write with them, 6.6 s
     * without and 1.6 s to build them after (emulator, 2026-11-03). Only into an empty table: a
     * library already holding songs keeps them, so its pages and search never go without.
     * {@link #restoreSongIndexes} makes them again; every migration from version 10 on calls it
     * first ({@link #restoringSongIndexes}), since Room checks the indexes after a migration.
     */
    public static void dropSongIndexes(SupportSQLiteDatabase db) {
        // The marker (the AFTER_INSERT trigger, see songIndexesDropped) goes first: a drop stopped
        // part-way is then still seen as dropped, and restored (code review 2026-11-03)
        for (String when : new String[]{"AFTER_INSERT", "BEFORE_UPDATE", "BEFORE_DELETE", "AFTER_UPDATE"}) {
            db.execSQL("DROP TRIGGER IF EXISTS room_fts_content_sync_song_fts_" + when);
        }
        for (String index : SONG_INDEXES) {
            String name = index.substring(index.indexOf('`') + 1, index.indexOf('`', index.indexOf('`') + 1));
            db.execSQL("DROP INDEX IF EXISTS `" + name + "`");
        }
    }

    /** Whether {@link #dropSongIndexes} left them out (a first Full Scan is writing its songs). */
    public static boolean songIndexesDropped(SupportSQLiteDatabase db) {
        try (android.database.Cursor c = db.query("SELECT 1 FROM sqlite_master WHERE type = 'trigger' AND name = 'room_fts_content_sync_song_fts_AFTER_INSERT'")) {
            return !c.moveToFirst();
        }
    }

    /** The song indexes and word-index triggers made again, and the word index rebuilt from the songs, when they were dropped. */
    public static void restoreSongIndexes(SupportSQLiteDatabase db) {
        if (!songIndexesDropped(db)) return;
        createSongIndexes(db);
        // The word index rebuilt before the triggers, the marker among them, are made: a rebuild that
        // fails (a full disk) or is killed leaves the marker absent, so the next run restores again.
        // Nothing writes songs in between (the scan's own thread)
        db.execSQL("INSERT INTO `song_fts`(`song_fts`) VALUES('rebuild')");
        ftsTriggers(db, "song_fts", "song", "title", "artist", "album");
        indexedUpdateTriggers(db, "song_fts", "song", "title", "artist", "album");
    }

    public abstract SyncDao syncDao();

    public abstract BrowseDao browseDao();
}
