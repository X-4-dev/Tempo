package com.cappielloantonio.tempo.ui.adapter;

import androidx.annotation.OptIn;
import androidx.annotation.VisibleForTesting;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.util.AppExecutors;

/**
 * The lanes the lists work out their diffs on (BindingListAdapter, SongHorizontalAdapter), for the
 * screen tests: a diff on its own thread raced a test that checks the rows once the main thread is
 * idle (SongListPageFragmentTest's new batch passed or failed by timing).
 */
public final class ListDiffers {
    private ListDiffers() {
    }

    /** True: diffs are worked out on the calling thread, their result still posted to the main thread. */
    @VisibleForTesting
    @OptIn(markerClass = UnstableApi.class)
    public static void inPlaceForTesting(boolean inPlace) {
        BindingListAdapter.differ = inPlace ? Runnable::run : AppExecutors.serial("list-diff");
        SongHorizontalAdapter.differ = inPlace ? Runnable::run : AppExecutors.serial("song-rows-diff");
    }
}
