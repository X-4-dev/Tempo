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
import com.cappielloantonio.tempo.model.GeneratorRow;
import com.cappielloantonio.tempo.model.RecentSearch;
import com.cappielloantonio.tempo.model.Server;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.util.LegacyPassword;

@Database(
        version = 18,
        entities = {Queue.class, Server.class, RecentSearch.class, Download.class, Chronology.class, Favorite.class, Playlist.class, LyricsCache.class, QueueInfo.class, GeneratorRow.class},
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

    private final static String DB_NAME = "tempo_db";
    private static AppDatabase instance;

    public static synchronized AppDatabase getInstance() {
        if (instance == null) {
            instance = Room.databaseBuilder(App.getContext(), AppDatabase.class, DB_NAME)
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
