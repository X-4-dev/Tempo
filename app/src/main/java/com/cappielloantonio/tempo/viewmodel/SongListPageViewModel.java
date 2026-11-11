package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;
import android.content.Context;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.library.read.LocalFilter;
import com.cappielloantonio.tempo.model.Chronology;
import com.cappielloantonio.tempo.model.SongColumns;
import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.SongRepository;
import com.cappielloantonio.tempo.sonic.SonicAnswer;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.Preferences;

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

    public String title;
    public String toolbarTitle;
    public Genre genre;
    public ArtistID3 artist;
    /** The song a "Similar-sounding songs" page is about (Constants.MEDIA_SOUNDS_LIKE_SONG). */
    public Child seed;

    /** Songs a "Similar-sounding songs" page asks AudioMuse for. */
    public static final int SOUNDS_LIKE_SIZE = 50;

    private MutableLiveData<List<Child>> songList;
    private final MutableLiveData<Boolean> songListFailed = new MutableLiveData<>(false);
    // Counts the lists asked for, so a request for an earlier one isn't shown on the next
    private int songListRequest;
    // A genre or decade page that asked for more and got nothing new: its list is complete
    private boolean pagingEnded;
    // The genre's last request came back full, so the genre may have more
    private boolean genreSampleFull;
    // A genre's or decade's first page is on its way: scrolling asks for nothing until then
    private boolean loadingFirstPage;
    // Shuffles waiting for it (whenFirstPageLoaded)
    private final List<Consumer<List<Child>>> onFirstPageLoaded = new ArrayList<>();
    // The decade page's albums so far, so a page doesn't pick one twice
    private final Set<String> decadeAlbums = new HashSet<>();


    public int year = 0;
    // Your top songs' period, as Home shows it (0 last week, 1 last month, 2 last year)
    public int chronologyPeriod = 0;
    // How many of the top songs the full list shows (Home shows 20 at a time)
    public static final int TOP_SONGS_LIMIT = 100;
    /*
     * A genre's or decade's first page comes in one read of the local copy. It used to come in two
     * (25 songs shown, then the rest) because the server took 1.5 to 2 s for 500 random songs of a
     * large genre; the local copy reads them at once (owner's request, 2026-10-17).
     */
    public int maxNumberByGenre = 500;
    // A genre's next page: more random songs, those already shown left out
    public int genrePageSize = 100;
    // Albums, one song from each: the decade's first page, then each next page
    public int decadeFirstAlbums = 500;
    public int decadePageAlbums = 25;

    public SongListPageViewModel(@NonNull Application application) {
        this(application, AppContainer.get().songs(), AppContainer.get().artists(), AppContainer.get().albums());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    SongListPageViewModel(@NonNull Application application, SongRepository songRepository, ArtistRepository artistRepository, AlbumRepository albumRepository) {
        super(application);

        this.songRepository = songRepository;
        this.artistRepository = artistRepository;
        this.albumRepository = albumRepository;
    }

    /**
     * The page's view drawn, its title and arguments set. A genre's or decade's random list stays as
     * it was through Back and a rotation (code health VM-4: this view model is the page's own). One
     * that failed, or that can change while the page is away (stars, plays), is read afresh by the
     * next {@link #getSongList()}.
     */
    public void pageDrawn() {
        boolean random = Constants.MEDIA_BY_GENRE.equals(title) || Constants.MEDIA_BY_YEAR.equals(title);
        if (random && !Boolean.TRUE.equals(songListFailed.getValue())) return;
        // AudioMuse's answer stays too, while it is on its way or once it came: each redraw (Back from
        // an album, a rotation) asked AudioMuse again, a model run of up to tens of seconds for the
        // same songs. One that failed (null) is asked again
        boolean soundsLike = Constants.MEDIA_SOUNDS_LIKE_SONG.equals(title);
        if (soundsLike && songList != null && !(songList.isInitialized() && songList.getValue() == null)) return;

        songList = null;
        songListRequest++;
        songListFailed.setValue(false);
        pagingEnded = false;
        genreSampleFull = false;
        loadingFirstPage = false;
        // A Shuffle waiting for the list left is dropped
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
    @NonNull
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
    @NonNull
    public LiveData<List<Child>> getSongList() {
        if (songList != null) return songList;

        songList = new MutableLiveData<>(new ArrayList<>());

        switch (title) {
            case Constants.MEDIA_BY_GENRE:
                songList = new MutableLiveData<>();
                loadingFirstPage = true;
                loadGenreFirstPage();
                break;
            case Constants.MEDIA_BY_ARTIST:
                songList = artistRepository.getTopSongs(artist.getId(), 50);
                break;
            case Constants.MEDIA_BY_YEAR:
                songList = new MutableLiveData<>();
                loadingFirstPage = true;
                loadDecade(decadeFirstAlbums, true);
                break;
            case Constants.MEDIA_STARRED:
                songList = songRepository.getStarredSongs(false, -1);
                break;
            case Constants.MEDIA_CHRONOLOGY:
                songList = topSongs();
                break;
            case Constants.MEDIA_SOUNDS_LIKE_SONG:
                songList = soundsLike();
                break;
        }

        return songList;
    }

    /**
     * Songs that sound like the seed, from AudioMuse (spec 2026-11-09 T9), in its order. When it
     * can't answer: said, and the list answers null (the page's "couldn't load" line).
     */
    private MutableLiveData<List<Child>> soundsLike() {
        MutableLiveData<List<Child>> songs = new MutableLiveData<>();
        Context app = getApplication();
        AppContainer.get().sonic().similarTracks(seed.getId(), SOUNDS_LIKE_SIZE, new SonicAnswer() {
            @Override
            public void onSongs(@NonNull List<Child> found) {
                songs.setValue(new ArrayList<>(found));
            }

            @Override
            public void onUnavailable() {
                Toast.makeText(app, R.string.audiomuse_unavailable, Toast.LENGTH_SHORT).show();
                songs.setValue(null);
            }
        });
        return songs;
    }

    // The library's readers may finish in any order: only the newest answer is kept (v1 review VM-7)
    private int topSongsAnswer;

    /** Your top songs for the period, in the local copy only, as Home has them (UI polish, 2026-10-28). */
    private MutableLiveData<List<Child>> topSongs() {
        long[] range = HomeViewModel.chronologyRange(chronologyPeriod);
        LiveData<List<Chronology>> plays = AppContainer.get().chronology().getChronology(Preferences.getServerId(), range[0], range[1], TOP_SONGS_LIMIT);
        MediatorLiveData<List<Child>> songs = new MediatorLiveData<>();
        songs.addSource(plays, played -> {
            int answer = ++topSongsAnswer;
            if (played == null) songs.setValue(null);
            else LocalFilter.songsThen(SongColumns.toChildren(played), local -> {
                if (answer == topSongsAnswer) songs.setValue(new ArrayList<>(local));
            });
        });
        return songs;
    }

    /**
     * A new first batch for a genre or decade page (a long press on its title), into the list the
     * page already observes. A next page still on its way for the old batch is dropped; while the
     * first batch is still loading, nothing changes.
     *
     * @return whether a new batch is on its way
     */
    public boolean reloadSongList() {
        if (songList == null || loadingFirstPage) return false;
        if (!Constants.MEDIA_BY_GENRE.equals(title) && !Constants.MEDIA_BY_YEAR.equals(title)) return false;

        songListRequest++;
        songListFailed.setValue(false);
        pagingEnded = false;
        genreSampleFull = false;
        decadeAlbums.clear();
        loadingFirstPage = true;

        if (Constants.MEDIA_BY_GENRE.equals(title)) loadGenreFirstPage();
        else loadDecade(decadeFirstAlbums, true);
        return true;
    }

    /**
     * The next page of a genre or decade list, added to it. Nothing is added once a page brings
     * nothing new (the list is then complete), and a page that fails adds nothing either.
     */
    public void getSongsByPage() {
        // The first page adds songs soon, and a page sent now could pick the same ones
        if (!hasMorePages() || loadingFirstPage) return;

        switch (title) {
            case Constants.MEDIA_BY_GENRE:
                // More random songs from the genre. getSongsByGenre pages used to follow the random
                // sample, so they repeated its songs, and on a large genre they timed out.
                int request = songListRequest;
                MutableLiveData<List<Child>> target = songList;
                List<Child> current = target.getValue() != null ? target.getValue() : Collections.emptyList();
                Set<String> shown = new HashSet<>();
                for (Child song : current) shown.add(song.getId());
                LiveDataUtils.observeAnswer(songRepository.getRandomSampleWithGenre(genrePageSize, null, null, genre.getGenre(), shown, () -> {
                    if (request == songListRequest) endPaging(target);
                }), songs -> {
                    if (request != songListRequest) return;
                    // Fewer than asked for: those were the genre's last. Before the list goes out, as for its first page
                    if (songs.size() < genrePageSize) pagingEnded = true;
                    addPage(target, songs);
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
            endPaging(target);
            return;
        }
        target.setValue(merged);
    }

    // The same list again: the page's count drops its "+", now that the list is known to be complete
    private void endPaging(MutableLiveData<List<Child>> target) {
        pagingEnded = true;
        target.setValue(target.getValue());
    }

    /**
     * One random song from each of a set of random albums of the decade (its ten years, 2000 to
     * 2009 for the 2000s), in random order, so the list reads like the random songs it used to be.
     * Both the albums and their songs come from the local copy (plan deviations 6 and 16).
     */
    private void loadDecade(int albums, boolean firstPage) {
        int request = songListRequest;
        MutableLiveData<List<Child>> target = songList;
        // A first page that fails says so; a later one adds nothing and ends the paging
        Runnable failed = onSongListFailure();
        Runnable onFailure = () -> {
            if (request != songListRequest) return;
            if (firstPage) {
                failed.run();
                firstPageDone();
            } else {
                endPaging(target);
            }
        };

        albumRepository.getRandomAlbumsOfYears(year, year + 9, albums, decadeAlbums, picked -> {
            if (request != songListRequest) return;

            if (picked.isEmpty()) {
                if (firstPage) {
                    pagingEnded = true;
                    target.setValue(new ArrayList<>());
                    firstPageDone();
                } else {
                    endPaging(target);
                }
                return;
            }
            for (AlbumID3 album : picked) decadeAlbums.add(album.getId());
            // Fewer than asked for: those were the decade's last. Before the list goes out, as for a genre
            if (picked.size() < albums) pagingEnded = true;

            albumRepository.getTracksOfAlbums(picked, songs -> {
                if (request != songListRequest) return;
                // None of the albums has songs: nothing to show for them
                if (songs.isEmpty()) {
                    onFailure.run();
                    return;
                }

                List<Child> page = oneSongPerAlbum(songs);
                if (firstPage) {
                    target.setValue(page);
                    firstPageDone();
                } else {
                    addPage(target, page);
                }
            });
        }, onFailure);
    }

    /** A genre's first page: {@link #maxNumberByGenre} random songs of it, in one read. */
    private void loadGenreFirstPage() {
        int request = songListRequest;
        MutableLiveData<List<Child>> target = songList;
        Runnable failed = onSongListFailure();

        LiveDataUtils.observeAnswer(songRepository.getRandomSampleWithGenre(maxNumberByGenre, null, null, genre.getGenre(), () -> {
            if (request != songListRequest) return;
            failed.run();
            firstPageDone();
        }), songs -> {
            if (request != songListRequest) return;

            // Fewer than asked for: that was the whole genre. Before the list goes out: the page reads it
            genreSampleFull = songs.size() >= maxNumberByGenre;
            target.setValue(songs);
            firstPageDone();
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
     * Hands over the page's list once its first page is in: at once, or when a genre's or decade's
     * first page arrives (or fails, with nothing). For Shuffle, which plays the whole page. Nothing
     * is handed over if the page is left first.
     */
    public void whenFirstPageLoaded(@NonNull Consumer<List<Child>> onLoaded) {
        if (loadingFirstPage) {
            onFirstPageLoaded.add(onLoaded);
        } else {
            onLoaded.accept(currentSongs());
        }
    }

    private List<Child> currentSongs() {
        return songList != null && songList.getValue() != null ? songList.getValue() : new ArrayList<>();
    }

    private void firstPageDone() {
        loadingFirstPage = false;
        List<Consumer<List<Child>>> waiting = new ArrayList<>(onFirstPageLoaded);
        onFirstPageLoaded.clear();
        for (Consumer<List<Child>> onLoaded : waiting) onLoaded.accept(currentSongs());
    }

}
