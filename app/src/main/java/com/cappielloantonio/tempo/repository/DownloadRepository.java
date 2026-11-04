package com.cappielloantonio.tempo.repository;

import androidx.annotation.Nullable;

import androidx.annotation.NonNull;

import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.DownloadDao;
import com.cappielloantonio.tempo.model.Download;

import java.util.Collections;
import java.util.List;

public class DownloadRepository {
    private final DownloadDao downloadDao = AppDatabase.getInstance().downloadDao();

    @NonNull
    public LiveData<List<Download>> getLiveDownload() {
        return downloadDao.getAll();
    }

    /** The row for this song, or null; from memory (DownloadIndex), never blocking the main thread. */
    @Nullable
    public Download getDownload(String id) {
        return DownloadIndex.row(id);
    }

    // Each write keeps DownloadIndex current, as it is asked for

    public void insert(Download download) {
        DownloadIndex.put(download);
        DatabaseWorker.write(() -> downloadDao.insert(download));
    }

    public void update(String id) {
        DownloadIndex.finished(id);
        DatabaseWorker.write(() -> downloadDao.update(id));
    }

    public void insertAll(List<Download> downloads) {
        DownloadIndex.putAll(downloads);
        DatabaseWorker.write(() -> downloadDao.insertAll(downloads));
    }

    public void deleteAll() {
        DownloadIndex.clear();
        DatabaseWorker.write(() -> downloadDao.deleteAll());
    }

    public void delete(String id) {
        DownloadIndex.remove(id);
        DatabaseWorker.write(() -> downloadDao.delete(id));
    }
}
