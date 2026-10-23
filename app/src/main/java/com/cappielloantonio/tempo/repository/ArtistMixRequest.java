package com.cappielloantonio.tempo.repository;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.read.LocalArtistData;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.ArtistMix;
import com.cappielloantonio.tempo.util.MusicUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * One artist instant mix, read from the synced artist data only (offline artist data, spec 6.3):
 * the artist's top tracks and their similar artists', or local genre and mood matches when there
 * are no similar artists. Nothing is asked of the server. The answer comes on the main thread.
 */
final class ArtistMixRequest {
    private ArtistMixRequest() {
    }

    static void start(ArtistID3 seed, ArtistRepository.ArtistMixCallbacks callbacks) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        library.read(() -> db == null ? new ArrayList<Child>() : mix(db, seed.getId()), mix -> {
            if (mix.isEmpty()) {
                callbacks.onEmpty();
                return;
            }
            Child first = mix.get(0);
            callbacks.onFirst(first);
            callbacks.onBackfill(first, new ArrayList<>(mix.subList(1, mix.size())));
        }, callbacks::onEmpty);
    }

    private static List<Child> mix(LibraryDatabase db, String artistId) {
        LocalArtistData.Ingredients ingredients = LocalArtistData.artistIngredients(db, artistId);
        List<List<Child>> related = new ArrayList<>();
        for (List<Child> tracks : ingredients.getRelated()) related.add(allowed(tracks));
        return ArtistMix.build(allowed(ingredients.getSeed()), related);
    }

    // Without the songs below the minimum rating, before any is picked to play first
    private static List<Child> allowed(List<Child> tracks) {
        List<Child> songs = new ArrayList<>(tracks);
        MusicUtil.ratingFilter(songs);
        return songs;
    }
}
