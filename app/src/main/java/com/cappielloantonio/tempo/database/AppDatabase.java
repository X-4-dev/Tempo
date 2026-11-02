package com.cappielloantonio.tempo.database;

import android.database.Cursor;

import androidx.annotation.NonNull;
import androidx.room.AutoMigration;
import androidx.room.Database;
import androidx.room.DeleteColumn;
import androidx.room.DeleteTable;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;
import androidx.room.migration.AutoMigrationSpec;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.database.converter.DateConverters;
import com.cappielloantonio.tempo.database.dao.ChronologyDao;
import com.cappielloantonio.tempo.database.dao.DownloadDao;
import com.cappielloantonio.tempo.database.dao.FavoriteDao;
import com.cappielloantonio.tempo.database.dao.LyricsDao;
import com.cappielloantonio.tempo.database.dao.PlaylistDao;
import com.cappielloantonio.tempo.database.dao.QueueDao;
import com.cappielloantonio.tempo.database.dao.QueueListDao;
import com.cappielloantonio.tempo.database.dao.GeneratorDao;
import com.cappielloantonio.tempo.database.dao.RecentSearchDao;
import com.cappielloantonio.tempo.database.dao.ServerDao;
import com.cappielloantonio.tempo.model.Chronology;
import com.cappielloantonio.tempo.model.Download;
import com.cappielloantonio.tempo.model.Favorite;
import com.cappielloantonio.tempo.model.LyricsCache;
import com.cappielloantonio.tempo.model.Queue;
import com.cappielloantonio.tempo.model.QueueInfo;
import com.cappielloantonio.tempo.model.QueueResume;
import com.cappielloantonio.tempo.model.GeneratorRow;
import com.cappielloantonio.tempo.model.RecentSearch;
import com.cappielloantonio.tempo.model.Server;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.util.LegacyPassword;

@Database(
        version = 19,
        entities = {Queue.class, Server.class, RecentSearch.class, Download.class, Chronology.class, Favorite.class, Playlist.class, LyricsCache.class, QueueInfo.class, GeneratorRow.class, QueueResume.class},
        autoMigrations = {@AutoMigration(from = 9, to = 10), @AutoMigration(from = 10, to = 11), @AutoMigration(from = 11, to = 12),
                @AutoMigration(from = 14, to = 15, spec = AppDatabase.DropPodcastAndRadioLeftovers.class),
                @AutoMigration(from = 15, to = 16, spec = AppDatabase.DropLowSecurity.class),
                @AutoMigration(from = 16, to = 17, spec = AppDatabase.ClearUnsetStars.class),
                @AutoMigration(from = 17, to = 18)}
)
@TypeConverters({DateConverters.class})
public abstract class AppDatabase extends RoomDatabase {
    // Podcast episodes and radio stations played from a stream id or an address of their own; songs
    // never did. Android Auto's session items went with Android Auto (the tempo flavor). Every other
    // row stays, so the login and queues survive the update.
    @DeleteColumn(tableName = "queue", columnName = "stream_id")
    @DeleteTable(tableName = "session_media_item")
    static class DropPodcastAndRadioLeftovers implements AutoMigrationSpec {
    }

    // The "Low security" login option is gone (plain-password logins, never needed on Navidrome).
    // Servers saved with it keep their password in its "enc:" form, which a token login can't use.
    @DeleteColumn(tableName = "server", columnName = "low_security")
    static class DropLowSecurity implements AutoMigrationSpec {
        @Override
        public void onPostMigrate(@NonNull SupportSQLiteDatabase db) {
            try (Cursor rows = db.query("SELECT id, password FROM server WHERE password LIKE 'enc:%'")) {
                while (rows.moveToNext()) {
                    String saved = rows.getString(1);
                    String plain = LegacyPassword.plain(saved);
                    if (plain != null && !plain.equals(saved)) {
                        db.execSQL("UPDATE server SET password = ? WHERE id = ?", new Object[]{plain, rows.getString(0)});
                    }
                }
            }
        }
    }

    // The play history saved an unstarred, unrated song as starred 0 and rating 0, which read as starred
    // on 1 January 1970; queues and downloads made from the history copied them. Unset is NULL.
    static class ClearUnsetStars implements AutoMigrationSpec {
        @Override
        public void onPostMigrate(@NonNull SupportSQLiteDatabase db) {
            for (String table : new String[]{"chronology", "queue", "download"}) {
                db.execSQL("UPDATE " + table + " SET starred = NULL WHERE starred = 0");
                db.execSQL("UPDATE " + table + " SET user_rating = NULL WHERE user_rating = 0");
            }
        }
    }

    // Code health PB-2 and DB-1: the queue's rows are keyed by row_id, so edits shift track_order in
    // place, and the per-song resume marks move to queue_resume, so a track change doesn't rewrite a
    // queue row. queue_list's position_ms goes there too: one place for where a song was left, and
    // the position saves while playing touch no observed table. The songs and each queue's resume
    // point stay; the old per-song marks go (a fallback only). By hand: an auto migration can't
    // number a new key.
    static final Migration MIGRATION_18_19 = new Migration(18, 19) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            String columns = "`id`, `queue_id`, `track_order`, `parent_id`, `is_dir`, `title`, `album`, `artist`, `track`, "
                    + "`year`, `genre`, `cover_art_id`, `size`, `content_type`, `suffix`, `transcoding_content_type`, "
                    + "`transcoded_suffix`, `duration`, `bitrate`, `sampling_rate`, `bit_depth`, `path`, `is_video`, "
                    + "`user_rating`, `average_rating`, `play_count`, `disc_number`, `created`, `starred`, `album_id`, "
                    + "`artist_id`, `type`, `bookmark_position`, `original_width`, `original_height`";
            db.execSQL("CREATE TABLE `_new_queue` (`id` TEXT NOT NULL, `row_id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                    + "`queue_id` TEXT NOT NULL, `track_order` INTEGER NOT NULL, `parent_id` TEXT, `is_dir` INTEGER NOT NULL, "
                    + "`title` TEXT, `album` TEXT, `artist` TEXT, `track` INTEGER, `year` INTEGER, `genre` TEXT, "
                    + "`cover_art_id` TEXT, `size` INTEGER, `content_type` TEXT, `suffix` TEXT, `transcoding_content_type` TEXT, "
                    + "`transcoded_suffix` TEXT, `duration` INTEGER, `bitrate` INTEGER, `sampling_rate` INTEGER, "
                    + "`bit_depth` INTEGER, `path` TEXT, `is_video` INTEGER NOT NULL, `user_rating` INTEGER, "
                    + "`average_rating` REAL, `play_count` INTEGER, `disc_number` INTEGER, `created` INTEGER, "
                    + "`starred` INTEGER, `album_id` TEXT, `artist_id` TEXT, `type` TEXT, `bookmark_position` INTEGER, "
                    + "`original_width` INTEGER, `original_height` INTEGER)");
            db.execSQL("INSERT INTO `_new_queue` (" + columns + ") SELECT " + columns + " FROM `queue` ORDER BY `queue_id`, `track_order`");
            db.execSQL("DROP TABLE `queue`");
            db.execSQL("ALTER TABLE `_new_queue` RENAME TO `queue`");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_queue_id` ON `queue` (`id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_queue_queue_id_track_order` ON `queue` (`queue_id`, `track_order`)");
            db.execSQL("CREATE TABLE IF NOT EXISTS `queue_resume` (`queue_id` TEXT NOT NULL, `song_id` TEXT NOT NULL, "
                    + "`last_play` INTEGER NOT NULL, `position_ms` INTEGER NOT NULL, PRIMARY KEY(`queue_id`, `song_id`))");

            // Where each queue was left moves with it: its song's position is now in queue_resume
            db.execSQL("INSERT INTO `queue_resume` (`queue_id`, `song_id`, `last_play`, `position_ms`) "
                    + "SELECT `id`, `current_song_id`, `last_used`, `position_ms` FROM `queue_list` WHERE `current_song_id` IS NOT NULL");
            String listColumns = "`id`, `name`, `renamed`, `source_type`, `source_id`, `pinned`, `created`, `last_used`, "
                    + "`current_song_id`, `shuffle`, `repeat_mode`, `shuffle_order`, `contents_version`";
            db.execSQL("CREATE TABLE `_new_queue_list` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `renamed` INTEGER NOT NULL, "
                    + "`source_type` TEXT NOT NULL, `source_id` TEXT, `pinned` INTEGER NOT NULL, `created` INTEGER NOT NULL, "
                    + "`last_used` INTEGER NOT NULL, `current_song_id` TEXT, `shuffle` INTEGER NOT NULL, `repeat_mode` INTEGER NOT NULL, "
                    + "`shuffle_order` TEXT, `contents_version` INTEGER NOT NULL, PRIMARY KEY(`id`))");
            db.execSQL("INSERT INTO `_new_queue_list` (" + listColumns + ") SELECT " + listColumns + " FROM `queue_list`");
            db.execSQL("DROP TABLE `queue_list`");
            db.execSQL("ALTER TABLE `_new_queue_list` RENAME TO `queue_list`");
        }
    };

    /** The hand-written migrations, for every builder of this database (the app's and the tests'). */
    public static final Migration[] MIGRATIONS = {MIGRATION_18_19};

    private final static String DB_NAME = "tempo_db";
    private static AppDatabase instance;

    public static synchronized AppDatabase getInstance() {
        if (instance == null) {
            instance = Room.databaseBuilder(App.getContext(), AppDatabase.class, DB_NAME)
                    .addMigrations(MIGRATIONS)
                    .fallbackToDestructiveMigration(false)
                    .build();
        }

        return instance;
    }

    public abstract QueueDao queueDao();

    public abstract QueueListDao queueListDao();

    public abstract GeneratorDao generatorDao();

    public abstract ServerDao serverDao();

    public abstract RecentSearchDao recentSearchDao();

    public abstract DownloadDao downloadDao();

    public abstract ChronologyDao chronologyDao();

    public abstract FavoriteDao favoriteDao();

    public abstract PlaylistDao playlistDao();

    public abstract LyricsDao lyricsDao();
}
