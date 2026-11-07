package com.cappielloantonio.tempo.viewmodel;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.repository.RatingRepository;
import com.cappielloantonio.tempo.repository.SongRepository;
import com.cappielloantonio.tempo.subsonic.models.Child;

/** The rating dialog's song (only songs are rated: albums and artists never were, 2026-11-07). */
public class RatingViewModel extends AndroidViewModel {
    private final SongRepository songRepository;
    private final RatingRepository ratingRepository;

    private Child song;

    public RatingViewModel(@NonNull Application application) {
        this(application, AppContainer.get().songs(), AppContainer.get().ratings());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    RatingViewModel(@NonNull Application application, SongRepository songRepository, RatingRepository ratingRepository) {
        super(application);

        this.songRepository = songRepository;
        this.ratingRepository = ratingRepository;
    }

    @Nullable
    public Child getSong() {
        return song;
    }

    @NonNull
    public LiveData<Child> getLiveSong() {
        return songRepository.getSong(song.getId());
    }

    public void setSong(Child song) {
        this.song = song;
    }

    public void rate(int star) {
        if (song != null) ratingRepository.rateSong(song.getId(), star);
    }
}
