package com.cappielloantonio.tempo.util;

import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import java.util.Objects;

/**
 * The music library (B15) that a view model's cached content was fetched under, for Home and
 * Library, whose samples are filtered by it.
 *
 * Nothing in the repository layer cancels a request, so an answer for the library that was
 * active when it was sent can land after the library has changed and overwrite the new content.
 * Switching twice inside one round trip was enough to leave the wrong library's content under the
 * right library's name, permanently, since the caches then looked current. Each change starts a
 * new generation, and an answer sent in an older one is dropped.
 */
public final class MusicFolderScope {
    private String musicFolderId = Preferences.getActiveMusicFolderId();
    private int generation = 0;

    /**
     * Whether the active library changed since the last call (or since this was created), in
     * which case everything cached under the old one is stale.
     */
    public boolean changed() {
        String active = Preferences.getActiveMusicFolderId();
        if (Objects.equals(active, musicFolderId)) return false;

        musicFolderId = active;
        generation++;
        return true;
    }

    /**
     * An observer that stores an answer in {@code target}, unless the library has changed since
     * this was called. setValue, not postValue: a post would defer the store past the check, and
     * repository answers already arrive on the main thread.
     */
    public <T> Observer<T> setIfCurrent(MutableLiveData<T> target) {
        int sentIn = generation;

        return value -> {
            if (sentIn == generation) target.setValue(value);
        };
    }
}
