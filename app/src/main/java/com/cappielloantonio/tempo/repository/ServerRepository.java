package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;

import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.ServerDao;
import com.cappielloantonio.tempo.model.Server;

import java.util.List;

public class ServerRepository {
    private final ServerDao serverDao = AppDatabase.getInstance().serverDao();

    @NonNull
    public LiveData<List<Server>> getLiveServer() {
        return serverDao.getAll();
    }

    public void insert(Server server) {
        DatabaseWorker.write(() -> serverDao.insert(server));
    }

    public void delete(Server server) {
        DatabaseWorker.write(() -> serverDao.delete(server));
    }
}
