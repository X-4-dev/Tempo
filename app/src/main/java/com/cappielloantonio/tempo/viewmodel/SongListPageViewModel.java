package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.SongRepository;
import com.cappielloantonio.tempo.repository.YearRangeAlbums;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.LiveDataUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

public class SongListPageViewModel extends AndroidViewModel {
    private final SongRepository songRepository;
    private final ArtistRepository artistRepository;
    private final AlbumRepository albumRepository;
    private final YearRangeAlbums yearRangeAlbums;

    public String title;
    public String toolbarTitle;
    public Genre genre;
    public ArtistID3 artist;
    public AlbumID3 album;

    private MutableLiveData<List<Child>> songList;
    private final MutableLiveData<Boolean> songListFailed = new MutableLiveData<>(false);
    // Counts the pages opened, so a request that fails after its page was left isn't shown on the next
    private int songListRequest;
    // A genre or decade page that asked for more and got nothing new: its list is complete
    private boolean pagingEnded;
    // The genre's last request came back full, so the genre may have more
    private boolean genreSampleFull;
    // The rest of the first page is on its way (see getSongList): scrolling asks for nothing until then
    private boolean backfilling;
    // Shuffles waiting for that rest (whenFirstPageLoaded)
    private final List<Consumer<List<Child>>> onFirstPageLoaded = new ArrayList<>();
    // The decade page's albums so far, so a page doesn't pick one twice
    private final Set<String> decadeAlbums = new HashSet<>();

    public ArrayList<String> filters = new ArrayList<>();
    public ArrayList<String> filterNames = new ArrayList<>();

    public int year = 0;
    /*
     * A genre or decade page first asks for enough to fill the screen two and a half times over,
     * shows it, then asks for the rest of its first page. The first page in one request (500 random
     * songs of a genre, 40 albums of a decade) took 1.5 to 2 s on a large genre and up to 40 album
     * requests on a decade before anything showed; 25 songs take about 0.5 s.
     */
    public int genreFirstSongs = 25;
    // The genre's first page in all, as it was in one request
    public int maxNumberByGenre = 500;
    // A genre's next page: more random songs, those already shown left out
    public int genrePageSize = 100;
    // Albums, one song from each: the decade's first ones, the rest of its first page, then each next page
    public int decadeFirstAlbums = 25;
    public int decadeBackfillAlbums = 15;
    public int decadePageAlbums = 25;

    public SongListPageViewModel(@NonNull Application application) {
        super(application);

        songRepository = new SongRepository();
        artistRepository = new ArtistRepository();
        albumRepository = new AlbumRepository();
        yearRangeAlbums = new YearRangeAlbums();
    }

    /**
     * A page (re)opening, its title and arguments set: the next {@link #getSongList()} fetches its
     * songs afresh. This view model is shared by every song list page.
     */
    public void clearSongList() {
        songList = null;
        songListRequest++;
        songListFailed.setValue(false);
        pagingEnded = false;
        genreSampleFull = false;
        backfilling = false;
        // A Shuffle waiting for the page left is dropped
        onFirstPageLoaded.clear();
        decadeAlbums.clear();
    }

    /** Whether scrolling on may add songs: a genre sample that came back full, or a decade not exhausted. */
    public boolean hasMorePages() {
        if (pagingEnded || songList == null) return false;

        switch (title) {
            case Constants.MEDIA_BY_GENRE:
                return genreSampleFull;
            case Constants.MEDIA_BY_YEAR:
                return true;
            default:
                return false;
        }
    }

    /**
     * True once the page's genre or decade list failed to load (no reply, a timeout, an HTTP error
     * or the server's refusal): those requests answer nothing then, and the page waited for ever.
     */
    public LiveData<Boolean> getSongListFailed() {
        return songListFailed;
    }

    private Runnable onSongListFailure() {
        int request = songListRequest;
        return () -> {
            if (request == songListRequest) songListFailed.setValue(true);
        };
    }

    /**
     * The page's songs, fetched once per page: every call used to start a new request, and the
     * page reads the list twice (its buttons and its list), so each genre or decade page sent two
     * 500-song random requests and Shuffle played a different sample from the one on screen.
     */
    public LiveData<List<Child>> getSongList() {
        if (songList != null) return songList;

        songList = new MutableLiveData<>(new ArrayList<>());

        switch (title) {
            case Constants.MEDIA_BY_GENRE:
                songList = new MutableLiveData<>();
                loadGenreFirstPage();
                break;
            case Constants.MEDIA_BY_ARTIST:
                songList = artistRepository.getTopSongs(artist.getName(), 50);
                break;
            case Constants.MEDIA_BY_GENRES:
                songList = songRepository.getSongsByGenres(filters);
                break;
            case Constants.MEDIA_BY_YEAR:
                songList = new MutableLiveData<>();
                loadDecade(decadeFirstAlbums, true);
                break;
            case Constants.MEDIA_STARRED:
                songList = songRepository.getStarredSongs(false, -1);
                break;
        }

        return songList;
    }

    /**
     * The next page of a genre or decade list, added to it. Nothing is added once a page brings
     * nothing new (the list is then complete), and a page that fails adds nothing either.
     */
    public void getSongsByPage(LifecycleOwner owner) {
        // The first page's rest adds songs soon, and a page sent now could pick the same ones
        if (!hasMorePages() || backfilling) return;

        switch (title) {
            case Constants.MEDIA_BY_GENRE:
                // More random songs from the genre. getSongsByGenre pages used to follow the random
                // sample, so they repeated its songs, and on a large genre they timed out.
                int request = songListRequest;
                MutableLiveData<List<Child>> target = songList;
                LiveDataUtils.observeAnswer(songRepository.getRandomSampleWithGenre(genrePageSize, null, null, genre.getGenre(), () -> {}), owner, songs -> {
                    if (request == songListRequest) addPage(target, songs);
                });
                break;
            case Constants.MEDIA_BY_YEAR:
                loadDecade(decadePageAlbums, false);
                break;
        }
    }

    // Adds the songs not on the list yet; a page with none ends the paging
    private void addPage(MutableLiveData<List<Child>> target, List<Child> songs) {
        List<Child> current = target.getValue() != null ? target.getValue() : new ArrayList<>();
        Set<String> shown = new HashSet<>();
        for (Child song : current) shown.add(song.getId());

        List<Child> merged = new ArrayList<>(current);
        for (Child song : songs) {
            if (shown.add(song.getId())) merged.add(song);
        }

        if (merged.size() == current.size()) {
            pagingEnded = true;
            return;
        }
        target.setValue(merged);
    }

    /**
     * One random song from each of a set of random albums of the decade (its ten years, 2000 to
     * 2009 for the 2000s), in random order, so the list reads like the random songs it used to be.
     * getRandomSongs with the decade's years is a slow query on a large library: on a 1.4 million
     * song server even 50 songs from the 2000s ran past the proxy's 60 s. Albums by year answer in
     * about a second, and each album's songs in a fraction of one, several at once.
     */
    private void loadDecade(int albums, boolean firstPage) {
        int request = songListRequest;
        MutableLiveData<List<Child>> target = songList;
        // The first page's rest is the one request sent while backfilling
        boolean backfill = backfilling;
        // A first page that fails says so; a later one adds nothing and ends the paging. A failed
        // first-page rest doesn't: one slow answer left a decade at its first 25 songs for good.
        Runnable onFailure = firstPage ? onSongListFailure() : () -> {
            if (request != songListRequest) return;
            if (!backfill) pagingEnded = true;
            backfillDone();
        };

        yearRangeAlbums.getRandomAlbums(year, year + 9, albums, decadeAlbums, picked -> {
            if (request != songListRequest) return;

            if (picked.isEmpty()) {
                pagingEnded = true;
                if (firstPage) target.setValue(new ArrayList<>());
                backfillDone();
                return;
            }
            for (AlbumID3 album : picked) decadeAlbums.add(album.getId());

            albumRepository.getTracksOfAlbums(picked, songs -> {
                if (request != songListRequest) return;
                // Every album failed: the server is there but not answering these
                if (songs.isEmpty()) {
                    onFailure.run();
                    return;
                }

                List<Child> page = oneSongPerAlbum(songs);
                if (firstPage) {
                    target.setValue(page);
                    // Shown: now the rest of the first page
                    backfilling = true;
                    loadDecade(decadeBackfillAlbums, false);
                } else {
                    addPage(target, page);
                    backfillDone();
                }
            });
        }, onFailure);
    }

    /**
     * A genre's first songs, then once they are shown the rest of its first page. No year range:
     * 0 to 3000 left every song in but made the server's query several times slower (a 380,000
     * song genre took over the 30 s read timeout with it).
     */
    private void loadGenreFirstPage() {
        int request = songListRequest;
        MutableLiveData<List<Child>> target = songList;

        LiveDataUtils.observeAnswer(songRepository.getRandomSampleWithGenre(genreFirstSongs, null, null, genre.getGenre(), onSongListFailure()), songs -> {
            if (request != songListRequest) return;

            target.setValue(songs);
            // Fewer than asked for: that was the whole genre
            genreSampleFull = songs.size() >= genreFirstSongs;
            if (!genreSampleFull) return;

            int rest = maxNumberByGenre - genreFirstSongs;
            backfilling = true;
            LiveDataUtils.observeAnswer(songRepository.getRandomSampleWithGenre(rest, null, null, genre.getGenre(), () -> {
                if (request == songListRequest) backfillDone();
            }), more -> {
                if (request != songListRequest) return;
                genreSampleFull = more.size() >= rest;
                addPage(target, more);
                backfillDone();
            });
        });
    }

    // A random song of each album among the songs (an album's songs come together), in random order
    private static List<Child> oneSongPerAlbum(List<Child> songs) {
        Map<String, List<Child>> byAlbum = new LinkedHashMap<>();
        for (Child song : songs) {
            String album = song.getAlbumId() != null ? song.getAlbumId() : song.getId();
            byAlbum.computeIfAbsent(album, key -> new ArrayList<>()).add(song);
        }

        List<Child> picked = new ArrayList<>();
        Random random = new Random();
        for (List<Child> albumSongs : byAlbum.values()) {
            picked.add(albumSongs.get(random.nextInt(albumSongs.size())));
        }
        Collections.shuffle(picked, random);
        return picked;
    }

    /**
     * Hands over the page's list once its whole first page is in: at once, or when the rest of a
     * genre's or decade's first page arrives (or fails, with what there is). For Shuffle, which
     * plays one of the first songs at once and queues the rest from the whole page. Nothing is
     * handed over if the page is left first.
     */
    public void whenFirstPageLoaded(Consumer<List<Child>> onLoaded) {
        if (backfilling) {
            onFirstPageLoaded.add(onLoaded);
        } else {
            onLoaded.accept(currentSongs());
        }
    }

    private List<Child> currentSongs() {
        return songList != null && songList.getValue() != null ? songList.getValue() : new ArrayList<>();
    }

    private void backfillDone() {
        backfilling = false;
        List<Consumer<List<Child>>> waiting = new ArrayList<>(onFirstPageLoaded);
        onFirstPageLoaded.clear();
        for (Consumer<List<Child>> onLoaded : waiting) onLoaded.accept(currentSongs());
    }

    public String getFiltersTitle() {
        return TextUtils.join(", ", filterNames);
    }
}
