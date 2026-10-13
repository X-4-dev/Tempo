package com.cappielloantonio.tempo.repository;

import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.DownloadDao;
import com.cappielloantonio.tempo.model.Download;

import java.util.Collections;
import java.util.List;

public class DownloadRepository {
    private final DownloadDao downloadDao = AppDatabase.getInstance().downloadDao();

    public LiveData<List<Download>> getLiveDownload() {
        return downloadDao.getAll();
    }

    /** The row for this song, or null. Blocks until the writes asked for before have landed. */
    public Download getDownload(String id) {
        return DatabaseWorker.read(() -> downloadDao.getOne(id), null);
    }

    /** Every row, whatever its state. Blocks until the writes asked for before have landed. */
    public List<Download> getAllDownloads() {
        return DatabaseWorker.read(downloadDao::getEvery, Collections.emptyList());
    }

    public void insert(Download download) {
        DatabaseWorker.write(() -> downloadDao.insert(download));
    }

    public void update(String id) {
        DatabaseWorker.write(() -> downloadDao.update(id));
    }

    public void insertAll(List<Download> downloads) {
        DatabaseWorker.write(() -> downloadDao.insertAll(downloads));
    }

    public void deleteAll() {
        DatabaseWorker.write(downloadDao::deleteAll);
    }

    public void delete(String id) {
        DatabaseWorker.write(() -> downloadDao.delete(id));
    }
}
