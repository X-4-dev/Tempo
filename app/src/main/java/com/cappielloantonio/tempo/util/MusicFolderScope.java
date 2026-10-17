package com.cappielloantonio.tempo.util;

import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import com.cappielloantonio.tempo.library.LocalLibrary;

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
    private String musicFolderId = active();
    private int generation = 0;

    /**
     * Whether the active library changed since the last call (or since this was created), in
     * which case everything cached under the old one is stale.
     */
    public boolean changed() {
        String active = active();
        if (Objects.equals(active, musicFolderId)) return false;

        musicFolderId = active;
        generation++;
        return true;
    }

    /**
     * The chosen library, once a choice that isn't a synced library is dropped (it counts as all,
     * plan deviation 25). Dropped here, before comparing: the page's own local reads dropped it
     * while it was drawn, and the next check saw a change and fetched everything again (emulator
     * pass 2026-10-17: most played and last played twice on Home's first open after the sync).
     */
    private static String active() {
        LocalLibrary.get().libraryFilter();
        return Preferences.getActiveMusicFolderId();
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
