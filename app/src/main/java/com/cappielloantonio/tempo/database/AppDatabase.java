package com.cappielloantonio.tempo.database;


import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;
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
import com.cappielloantonio.tempo.database.dao.ServerDao;
import com.cappielloantonio.tempo.model.Chronology;
import com.cappielloantonio.tempo.model.Download;
import com.cappielloantonio.tempo.model.Favorite;
import com.cappielloantonio.tempo.model.LyricsCache;
import com.cappielloantonio.tempo.model.PinnedPlaylist;
import com.cappielloantonio.tempo.model.Queue;
import com.cappielloantonio.tempo.model.QueueInfo;
import com.cappielloantonio.tempo.model.QueueResume;
import com.cappielloantonio.tempo.model.GeneratorRow;
import com.cappielloantonio.tempo.model.Server;


@Database(
        version = 21,
        entities = {Queue.class, Server.class, Download.class, Chronology.class, Favorite.class, PinnedPlaylist.class, LyricsCache.class, QueueInfo.class, GeneratorRow.class, QueueResume.class}
)
@TypeConverters({DateConverters.class})
public abstract class AppDatabase extends RoomDatabase {
    /**
     * 19 to 20: the offline star queue keeps the login that made each change (v1 review DATA-1); rows
     * already there get an empty login, claimed by the next replay (see Favorite). The recent_search
     * table goes: nothing has read or written it since the unified search, and under 1.0.0's new app
     * id it can only be empty (v1 review DATA-8, UTIL-7).
     */
    static final Migration MIGRATION_19_20 = new Migration(19, 20) {
        @Override
        public void migrate(SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE `favorite` ADD COLUMN `server_id` TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE `favorite` ADD COLUMN `user` TEXT NOT NULL DEFAULT ''");
            db.execSQL("DROP TABLE IF EXISTS `recent_search`");
        }
    };

    /**
     * 20 to 21: a playlist pinned to Home keeps the login that pinned it (code review 2026-11-11,
     * Q5), which is part of its key now: two logins can pin a playlist of the same id. SQLite can't
     * change a key in place, so the table is made again. The pins already there get an empty login,
     * and become the login's whose server lists them (PlaylistDao.claim).
     */
    static final Migration MIGRATION_20_21 = new Migration(20, 21) {
        @Override
        public void migrate(SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE `playlist_new` (`id` TEXT NOT NULL, `name` TEXT, `duration` INTEGER NOT NULL, `coverArt` TEXT, "
                    + "`server_id` TEXT NOT NULL DEFAULT '', `user` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`id`, `server_id`, `user`))");
            db.execSQL("INSERT INTO `playlist_new` (`id`, `name`, `duration`, `coverArt`) SELECT `id`, `name`, `duration`, `coverArt` FROM `playlist`");
            db.execSQL("DROP TABLE `playlist`");
            db.execSQL("ALTER TABLE `playlist_new` RENAME TO `playlist`");
        }
    };

    /**
     * The hand-written migrations, for every builder of this database (the app's and the tests').
     * Version 19 is where 1.0.0 starts (a new app id, so no install has an older one); versions 1 to 18
     * and their migrations went with that (2026-11-07). Each later version adds its step here.
     */
    public static final Migration[] MIGRATIONS = {MIGRATION_19_20, MIGRATION_20_21};

    private final static String DB_NAME = "tempo_db";
    private static AppDatabase instance;

    /**
     * No destructive fallback since 1.0.0: this database holds the user's queues, generators, history
     * and servers, so a version without a migration fails at open rather than wiping them. Version 19
     * is the release baseline; every later version needs a migration in {@link #MIGRATIONS} and a
     * case in AppDatabaseMigrationTest (AppDatabaseBaselineTest fails until it has one). A downgrade
     * (an older build installed over a newer one) still starts afresh rather than failing at every open.
     */
    public static synchronized AppDatabase getInstance() {
        if (instance == null) {
            instance = Room.databaseBuilder(App.getContext(), AppDatabase.class, DB_NAME)
                    .addMigrations(MIGRATIONS)
                    .fallbackToDestructiveMigrationOnDowngrade(false)
                    .build();
        }

        return instance;
    }

    public abstract QueueDao queueDao();

    public abstract QueueListDao queueListDao();

    public abstract GeneratorDao generatorDao();

    public abstract ServerDao serverDao();

    public abstract DownloadDao downloadDao();

    public abstract ChronologyDao chronologyDao();

    public abstract FavoriteDao favoriteDao();

    public abstract PlaylistDao playlistDao();

    public abstract LyricsDao lyricsDao();
}
