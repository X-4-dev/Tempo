package com.cappielloantonio.tempo.repository;

import android.content.SharedPreferences;
import android.database.Cursor;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Transformations;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.ServerDao;
import com.cappielloantonio.tempo.model.Server;
import com.cappielloantonio.tempo.util.prefs.SecretStore;

import java.util.ArrayList;
import java.util.List;

/**
 * The saved servers. The table keeps an empty password; the real one is in {@link SecretStore},
 * encrypted (v1 review NET-9), so the {@link Server}s handed out and taken in carry it as before.
 */
public class ServerRepository {
    private static final String TAG = "ServerRepository";
    private static final String PASSWORDS_MOVED = "server_passwords_moved";

    private final AppDatabase database = AppDatabase.getInstance();
    private final ServerDao serverDao = database.serverDao();

    @NonNull
    public LiveData<List<Server>> getLiveServer() {
        return Transformations.map(serverDao.getAll(), rows -> {
            SharedPreferences secrets = App.getInstance().getSecrets();
            List<Server> servers = new ArrayList<>();
            // A row still holding its password hasn't moved yet: the store has none for it
            for (Server row : rows) servers.add(row.getPassword().isEmpty() ? withPassword(row, SecretStore.serverPassword(secrets, row.getServerId())) : row);
            return servers;
        });
    }

    public void insert(Server server) {
        SecretStore.setServerPassword(App.getInstance().getSecrets(), server.getServerId(), server.getPassword());
        Server row = withPassword(server, "");
        DatabaseWorker.write(() -> serverDao.insert(row));
    }

    /**
     * Deletes a saved server with what this database keeps for it: its smart playlist generators,
     * its queued star changes and its Home pins, which no login could reach again (v1 review DATA-10;
     * pins since they are kept per login). Its queues went at logout. A pin without a login (from
     * before app database 21) stays, for the login whose server lists it.
     */
    public void delete(Server server) {
        SecretStore.setServerPassword(App.getInstance().getSecrets(), server.getServerId(), null);
        String serverId = server.getServerId();
        DatabaseWorker.write(() -> database.runInTransaction(() -> {
            serverDao.delete(server);
            database.generatorDao().deleteForServer(serverId);
            database.favoriteDao().deleteForServer(serverId);
            database.playlistDao().deleteForServer(serverId);
        }));
    }

    /**
     * A saved server moved to an address that may be another Navidrome: its queued star changes name
     * the old server's songs and must not be sent to the new one (v1 review DATA-1, DATA-10).
     */
    public void forgetQueuedStars(String serverId) {
        DatabaseWorker.write(() -> database.favoriteDao().deleteForServer(serverId));
    }

    /** Once: the passwords an earlier build left in the table move to the encrypted store. */
    public static void movePasswords() {
        SharedPreferences settings = App.getInstance().getPreferences();
        if (settings.getBoolean(PASSWORDS_MOVED, false)) return;
        SharedPreferences secrets = App.getInstance().getSecrets();
        DatabaseWorker.write(() -> {
            ServerDao dao = AppDatabase.getInstance().serverDao();
            boolean allMoved = true;
            for (Server row : dao.withPasswords()) {
                if (SecretStore.moveServerPassword(secrets, row.getServerId(), row.getPassword())) dao.insert(withPassword(row, ""));
                else allMoved = false;
            }
            // Asked again at the next start until the old values are really gone
            if (allMoved && scrub()) settings.edit().putBoolean(PASSWORDS_MOVED, true).apply();
        });
    }

    // SQLite leaves a replaced value in free pages and the write-ahead log until they are rewritten
    private static boolean scrub() {
        try {
            SupportSQLiteDatabase db = AppDatabase.getInstance().getOpenHelper().getWritableDatabase();
            db.execSQL("VACUUM");
            // A cursor runs its statement only when it is read. The first column is 1 if readers kept it busy
            try (Cursor checkpoint = db.query("PRAGMA wal_checkpoint(TRUNCATE)")) {
                return checkpoint.moveToFirst() && checkpoint.getInt(0) == 0;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "The old passwords may stay in the database's free space until it is next rewritten", e);
            return false;
        }
    }

    private static Server withPassword(Server server, String password) {
        return new Server(server.getServerId(), server.getServerName(), server.getUsername(), password,
                server.getAddress(), server.getLocalAddress(), server.getTimestamp());
    }
}
