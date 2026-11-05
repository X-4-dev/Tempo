package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;

import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.ChronologyDao;
import com.cappielloantonio.tempo.model.Chronology;

import java.util.Calendar;
import java.util.List;

public class ChronologyRepository {
    /**
     * How long plays are kept: "Your top songs" counts up to the last year (52 weeks,
     * HomeViewModel.changeChronologyPeriod), plus a week.
     */
    static final long KEEP_PLAYS_MS = 53L * 7 * 24 * 60 * 60 * 1000;

    private final ChronologyDao chronologyDao = AppDatabase.getInstance().chronologyDao();

    /** The {@code limit} songs played most on the server in the period, each as its latest play. */
    @NonNull
    public LiveData<List<Chronology>> getChronology(String server, long start, long end, int limit) {
        return chronologyDao.getAllFrom(start, end, server, limit);
    }

    /** Records a play, and drops the plays older than {@link #KEEP_PLAYS_MS} that aren't a song's latest. */
    public void insert(@NonNull Chronology item) {
        DatabaseWorker.write(() -> chronologyDao.insertPlay(item, item.getTimestamp() - KEEP_PLAYS_MS));
    }
}
