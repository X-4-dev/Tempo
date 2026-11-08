package com.cappielloantonio.tempo.database;


import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;
import androidx.room.migration.Migration;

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
import com.cappielloantonio.tempo.model.PinnedPlaylist;
import com.cappielloantonio.tempo.model.Queue;
import com.cappielloantonio.tempo.model.QueueInfo;
import com.cappielloantonio.tempo.model.QueueResume;
import com.cappielloantonio.tempo.model.GeneratorRow;
import com.cappielloantonio.tempo.model.RecentSearch;
import com.cappielloantonio.tempo.model.Server;


@Database(
        version = 19,
        entities = {Queue.class, Server.class, RecentSearch.class, Download.class, Chronology.class, Favorite.class, PinnedPlaylist.class, LyricsCache.class, QueueInfo.class, GeneratorRow.class, QueueResume.class}
)
@TypeConverters({DateConverters.class})
public abstract class AppDatabase extends RoomDatabase {
    /**
     * The hand-written migrations, for every builder of this database (the app's and the tests'). None:
     * version 19 is where 1.0.0 starts (a new app id, so no install has an older one); versions 1 to 18
     * and their migrations went with that (2026-11-07). The next schema change adds its migration here.
     */
    public static final Migration[] MIGRATIONS = {};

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

    public abstract RecentSearchDao recentSearchDao();

    public abstract DownloadDao downloadDao();

    public abstract ChronologyDao chronologyDao();

    public abstract FavoriteDao favoriteDao();

    public abstract PlaylistDao playlistDao();

    public abstract LyricsDao lyricsDao();
}
