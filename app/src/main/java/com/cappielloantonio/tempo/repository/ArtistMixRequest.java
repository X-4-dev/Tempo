package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.AppContainer;
import com.cappielloantonio.tempo.sonic.SonicAnswer;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;

import java.util.ArrayList;
import java.util.List;

/**
 * One Artist mix, from the AudioMuse plugin's artist radio through Navidrome (spec 2026-11-09 T3,
 * O8): the first song the minimum rating lets through plays at once, the rest follow it in the
 * server's order. When AudioMuse can't answer there's no local mix (O8): the caller says so. The
 * answer comes on the main thread.
 */
final class ArtistMixRequest {
    /** Songs asked of the artist radio. */
    static final int SIZE = 50;

    private ArtistMixRequest() {
    }

    static void start(ArtistID3 seed, ArtistRepository.ArtistMixCallbacks callbacks) {
        AppContainer.get().sonic().artistRadio(seed.getId(), SIZE, new SonicAnswer() {
            @Override
            public void onSongs(@NonNull List<Child> songs) {
                // Without the songs below the minimum rating, before any is picked to play first
                List<Child> mix = new ArrayList<>(songs);
                RatingRepository.filterByMinimum(mix);
                if (mix.isEmpty()) {
                    callbacks.onEmpty();
                    return;
                }
                Child first = mix.get(0);
                callbacks.onFirst(first);
                callbacks.onBackfill(first, new ArrayList<>(mix.subList(1, mix.size())));
            }

            @Override
            public void onUnavailable() {
                callbacks.onUnavailable();
            }
        });
    }
}
