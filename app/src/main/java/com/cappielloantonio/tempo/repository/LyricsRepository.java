package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;

import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.LyricsDao;
import com.cappielloantonio.tempo.model.LyricsCache;

/** Lyrics saved for offline use (B17, Tempus c2b6d7ee). */
public class LyricsRepository {
    private final LyricsDao lyricsDao = AppDatabase.getInstance().lyricsDao();

    /** The song's saved lyrics, null when none; updates when they are saved. */
    @NonNull
    public LiveData<LyricsCache> observeLyrics(String songId) {
        return lyricsDao.observeOne(songId);
    }

    public void insert(LyricsCache lyricsCache) {
        // On the database thread, where a failed insert is logged: on a thread of its own it ended the app
        DatabaseWorker.write(() -> lyricsDao.insert(lyricsCache));
    }
}
