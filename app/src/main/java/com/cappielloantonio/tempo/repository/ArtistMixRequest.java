package com.cappielloantonio.tempo.repository;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.library.read.LocalFilter;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistInfo2;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.SimilarArtistID3;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;
import com.cappielloantonio.tempo.util.ArtistMix;
import com.cappielloantonio.tempo.util.MusicUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One artist instant mix being fetched: the artist's top tracks and their related artists' in
 * parallel, only what is synced (local library plan, deviation 22). An artist the server has no
 * top tracks for (Navidrome without Last.fm) gives a random pick of their own synced tracks. Every
 * answer comes on the main thread, so the counts need no lock.
 */
final class ArtistMixRequest {
    private interface Tracks {
        void onTracks(List<Child> tracks);
    }

    private final ArtistRepository artistRepository;
    private final ArtistID3 seed;
    @Nullable
    private final List<Child> cachedTopSongs;
    @Nullable
    private final ArtistInfo2 cachedInfo;
    private final ArtistRepository.ArtistMixCallbacks callbacks;

    // Null until known
    @Nullable
    private List<Child> seedTracks;
    @Nullable
    private List<List<Child>> relatedTracks;
    private int pendingRelated;
    private boolean firstSent;
    private boolean finished;

    ArtistMixRequest(ArtistRepository artistRepository, ArtistID3 seed, @Nullable List<Child> cachedTopSongs,
                     @Nullable ArtistInfo2 cachedInfo, ArtistRepository.ArtistMixCallbacks callbacks) {
        this.artistRepository = artistRepository;
        this.seed = seed;
        this.cachedTopSongs = cachedTopSongs;
        this.cachedInfo = cachedInfo;
        this.callbacks = callbacks;
    }

    void start() {
        fetchSeed();
        fetchRelated();
    }

    private void fetchSeed() {
        List<Child> cached = ArtistMix.ownedBy(cachedTopSongs, seed.getId());
        if (!cached.isEmpty()) {
            onSeed(cached);
            return;
        }
        topSongsOrOwnTracks(seed, ArtistMix.SEED_TRACKS_FETCHED, this::onSeed);
    }

    // The artist's own first track plays now; the related artists can take much longer
    private void onSeed(List<Child> tracks) {
        seedTracks = allowed(tracks);
        if (!seedTracks.isEmpty()) {
            firstSent = true;
            callbacks.onFirst(seedTracks.get(0));
        }
        finishWhenAllAnswered();
    }

    // Without the songs below the minimum rating, before any is picked to play first
    private static List<Child> allowed(List<Child> tracks) {
        List<Child> songs = new ArrayList<>(tracks);
        MusicUtil.ratingFilter(songs);
        return songs;
    }

    private void fetchRelated() {
        if (cachedInfo != null) {
            onRelatedArtists(cachedInfo.getSimilarArtists());
            return;
        }

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getArtistInfo2(seed.getId())
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    List<SimilarArtistID3> similar = response != null && response.getArtistInfo2() != null ? response.getArtistInfo2().getSimilarArtists() : null;
                    LocalFilter.artistsThen(similar, this::onRelatedArtists);
                }));
    }

    private void onRelatedArtists(@Nullable List<? extends ArtistID3> similar) {
        // The first related artists in the server's similarity order that are in the library
        // (they have an id) and aren't the artist themselves
        List<ArtistID3> artists = new ArrayList<>();
        if (similar != null) {
            for (ArtistID3 artist : similar) {
                if (artists.size() >= ArtistMix.RELATED_ARTISTS) break;
                if (artist.getId() == null || artist.getId().equals(seed.getId())) continue;
                artists.add(artist);
            }
        }

        List<List<Child>> tracks = new ArrayList<>(Collections.nCopies(artists.size(), Collections.<Child>emptyList()));
        relatedTracks = tracks;
        pendingRelated = artists.size();
        if (artists.isEmpty()) {
            finishWhenAllAnswered();
            return;
        }

        for (int i = 0; i < artists.size(); i++) {
            int slot = i;
            topSongsOrOwnTracks(artists.get(i), ArtistMix.RELATED_TRACKS_FETCHED, songs -> {
                tracks.set(slot, allowed(songs));
                pendingRelated--;
                finishWhenAllAnswered();
            });
        }
    }

    private void finishWhenAllAnswered() {
        if (finished || seedTracks == null || relatedTracks == null || pendingRelated > 0) return;
        finished = true;

        List<Child> mix = ArtistMix.build(seedTracks, relatedTracks);
        if (mix.isEmpty()) {
            callbacks.onEmpty();
            return;
        }

        // When the first song went out already, the mix starts with that same song
        Child first = mix.get(0);
        if (!firstSent) {
            firstSent = true;
            callbacks.onFirst(first);
        }
        callbacks.onBackfill(first, new ArrayList<>(mix.subList(1, mix.size())));
    }

    /** The artist's synced top tracks, or a random pick of their own synced tracks when there are none. */
    private void topSongsOrOwnTracks(ArtistID3 artist, int count, Tracks onTracks) {
        if (artist.getName() == null) {
            ownTracks(artist, count, onTracks);
            return;
        }

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getTopSongs(artist.getName(), count)
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    List<Child> fetched = response != null && response.getTopSongs() != null ? response.getTopSongs().getSongs() : null;
                    LocalFilter.songsThen(fetched, synced -> {
                        List<Child> top = ArtistMix.ownedBy(synced, artist.getId());
                        if (!top.isEmpty()) {
                            onTracks.onTracks(top);
                        } else {
                            ownTracks(artist, count, onTracks);
                        }
                    });
                }));
    }

    // Read locally: on compilations, only the artist's own tracks; none when the artist isn't synced
    private void ownTracks(ArtistID3 artist, int count, Tracks onTracks) {
        artistRepository.getArtistAllSongs(artist.getId(), songs -> onTracks.onTracks(ArtistMix.sample(songs, count)));
    }
}
