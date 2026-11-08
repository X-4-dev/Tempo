package com.cappielloantonio.tempo.repository;

import android.content.SharedPreferences;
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

    private final ServerDao serverDao = AppDatabase.getInstance().serverDao();

    @NonNull
    public LiveData<List<Server>> getLiveServer() {
        return Transformations.map(serverDao.getAll(), rows -> {
            SharedPreferences secrets = App.getInstance().getSecrets();
            List<Server> servers = new ArrayList<>();
            for (Server row : rows) servers.add(withPassword(row, SecretStore.serverPassword(secrets, row.getServerId())));
            return servers;
        });
    }

    public void insert(Server server) {
        SecretStore.setServerPassword(App.getInstance().getSecrets(), server.getServerId(), server.getPassword());
        Server row = withPassword(server, "");
        DatabaseWorker.write(() -> serverDao.insert(row));
    }

    public void delete(Server server) {
        SecretStore.setServerPassword(App.getInstance().getSecrets(), server.getServerId(), null);
        DatabaseWorker.write(() -> serverDao.delete(server));
    }

    /** Once: the passwords an earlier build left in the table move to the encrypted store. */
    public static void movePasswords() {
        SharedPreferences settings = App.getInstance().getPreferences();
        if (settings.getBoolean(PASSWORDS_MOVED, false)) return;
        SharedPreferences secrets = App.getInstance().getSecrets();
        DatabaseWorker.write(() -> {
            ServerDao dao = AppDatabase.getInstance().serverDao();
            List<Server> rows = dao.withPasswords();
            for (Server row : rows) {
                SecretStore.setServerPassword(secrets, row.getServerId(), row.getPassword());
                dao.insert(withPassword(row, ""));
            }
            if (!rows.isEmpty()) scrub();
            settings.edit().putBoolean(PASSWORDS_MOVED, true).apply();
        });
    }

    // SQLite leaves a replaced value in free pages and the write-ahead log until they are rewritten
    private static void scrub() {
        try {
            SupportSQLiteDatabase db = AppDatabase.getInstance().getOpenHelper().getWritableDatabase();
            db.execSQL("VACUUM");
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").close();
        } catch (RuntimeException e) {
            Log.w(TAG, "The old passwords may stay in the database's free space until it is next rewritten", e);
        }
    }

    private static Server withPassword(Server server, String password) {
        return new Server(server.getServerId(), server.getServerName(), server.getUsername(), password,
                server.getAddress(), server.getLocalAddress(), server.getTimestamp());
    }
}
