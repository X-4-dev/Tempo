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
 *
 * Version 12 (AudioMuse, spec 2026-11-09 §5.3: vocals, "Sounds like", same-audio groups, the
 * listing passes) has no migration: every older library is wiped and synced again.
 *
 * Version 13 (AudioMuse sound genres, spec 2026-11-22 §5.1: the genre tree, value labels, a genre's
 * rank in its song, where genres come from) migrates from 12, keeping every synced row.
 */
@TypeConverters(ScanConverters.class)
@Database(
        version = 13,
        entities = {GenreNodeRow.class, ValueLabelRow.class, GenreRow.class, ArtistRow.class, AlbumRow.class, SongRow.class, AlbumGenreRow.class, SongGenreRow.class, AlbumArtistRow.class, LibraryRow.class, SyncStateRow.class, SongFts.class, AlbumFts.class, ArtistFts.class, SongFactsRow.class, SongValueRow.class, SongArtistRow.class, LovedArtistRow.class, LovedAlbumRow.class, ArtistDataRow.class, ArtistSimilarRow.class, ArtistTopSongRow.class, ArtistSoundsLikeRow.class, AlbumSoundsLikeRow.class, SongSameAudioRow.class, ListingPassRow.class}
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
                // Versions 11 (LIB-1: its word index needs every name folded again) and 12 (AudioMuse)
                // have no migration, so every older library starts empty and is synced again. A later
                // migration goes through restoringSongIndexes
                .addMigrations(restoringSongIndexes(MIGRATION_12_13))
                .fallbackToDestructiveMigration(false)
                // Room's default already, on a phone with enough memory; said here so a sync's long
                // writes never block the pages' reads on a phone where it would pick TRUNCATE
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                // A damaged file is still removed and the library starts empty, but no longer silently (LIB-R2)
                // Closed stays closed: a late query no longer opens the file again (LIB-3)
                .openHelperFactory(new ClosedForGood(new CorruptionReporting(new androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory())))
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
     * checks a migrated table's indexes against the entities', so a migration must drop them first
     * ({@link #dropOpenIndexes}, as 12 to 13 does); this recreates them after it.
     *
     * The AudioMuse "Sounds like" rows go with their album or artist the same way ({@code album_gone},
     * {@code artist_gone}), whichever path deletes it: Quick Scan's checks, Full Scan's missing ids,
     * the sweeps. Rows naming a deleted one as {@code other_id} stay: readers skip ids not synced.
     * {@code song_same_audio} has none (see {@link SongSameAudioRow}).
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
            db.execSQL("CREATE TRIGGER IF NOT EXISTS album_gone AFTER DELETE ON album BEGIN "
                    + "DELETE FROM album_sounds_like WHERE album_id = old.id; "
                    + "END");
            db.execSQL("CREATE TRIGGER IF NOT EXISTS artist_gone AFTER DELETE ON artist BEGIN "
                    + "DELETE FROM artist_sounds_like WHERE artist_id = old.id; "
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
            if (!songIndexesDropped(db)) indexedUpdateTriggers(db, "song_fts", "song", SONG_WORDS);
            indexedUpdateTriggers(db, "album_fts", "album", ALBUM_WORDS);
            indexedUpdateTriggers(db, "artist_fts", "artist", ARTIST_WORDS);
        }
    };

    // The word indexes' columns: the folded names (LIB-1), as SongFts, AlbumFts and ArtistFts declare them
    static final String[] SONG_WORDS = {"search_title", "search_artist", "search_album"};
    static final String[] ALBUM_WORDS = {"search_name", "search_album_artist"};
    static final String[] ARTIST_WORDS = {"search_name"};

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

    /** Version 13's tables and columns (spec 2026-11-22 §5.1), as Room declares them; every row is kept. */
    static final Migration MIGRATION_12_13 = new Migration(12, 13) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            dropOpenIndexes(db);
            db.execSQL("CREATE TABLE IF NOT EXISTS `genre_node` (`name` TEXT NOT NULL, `name_key` TEXT NOT NULL, `parent` TEXT, `level` INTEGER NOT NULL, `promoted` INTEGER NOT NULL, PRIMARY KEY(`name`))");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_genre_node_name_key` ON `genre_node` (`name_key`)");
            db.execSQL("CREATE TABLE IF NOT EXISTS `value_label` (`kind` INTEGER NOT NULL, `value` TEXT NOT NULL, `label` TEXT NOT NULL, `song_count` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`kind`, `value`))");
            db.execSQL("ALTER TABLE `song_genre` ADD COLUMN `rank` INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `sync_state` ADD COLUMN `genre_source` INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `sync_state` ADD COLUMN `genre_tree_changed_at` INTEGER");
        }
    };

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
        ftsTriggers(db, "song_fts", "song", SONG_WORDS);
        indexedUpdateTriggers(db, "song_fts", "song", SONG_WORDS);
    }

    public abstract SyncDao syncDao();

    public abstract BrowseDao browseDao();
}
