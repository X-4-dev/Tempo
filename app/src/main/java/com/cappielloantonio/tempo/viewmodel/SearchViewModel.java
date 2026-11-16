package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;
import androidx.lifecycle.SavedStateHandle;

import com.cappielloantonio.tempo.repository.DownloadIndex;
import com.cappielloantonio.tempo.library.Cancellable;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.Stage;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.db.SongRow;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.search.LocalSearch;
import com.cappielloantonio.tempo.search.Overview;
import com.cappielloantonio.tempo.search.RecentItem;
import com.cappielloantonio.tempo.search.RecentItems;
import com.cappielloantonio.tempo.search.ScopeStore;
import com.cappielloantonio.tempo.search.SearchFilters;
import com.cappielloantonio.tempo.search.SearchMode;
import com.cappielloantonio.tempo.search.SearchScope;
import com.cappielloantonio.tempo.search.SearchSort;
import com.cappielloantonio.tempo.search.SearchSpec;
import com.cappielloantonio.tempo.search.SearchSql;
import com.cappielloantonio.tempo.search.SearchType;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.repository.RatingRepository;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.subsonic.models.SonicMatch;
import com.cappielloantonio.tempo.sonic.SonicCall;
import com.cappielloantonio.tempo.sonic.SonicPrompted;
import com.cappielloantonio.tempo.sonic.SonicRepository;
import com.cappielloantonio.tempo.sonic.SonicTextResults;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;

import com.google.common.util.concurrent.ListenableFuture;

/**
 * The unified search (boards 2–6): one search, its words, kind, filters, order and scope in a
 * {@link SearchSpec}, run on the local copy as the words are typed. "All" answers an
 * {@link Overview}; one kind answers a list read a page at a time.
 *
 * <p>In {@link SearchMode#SOUND} (spec 2026-11-09 T4) the words go to AudioMuse's text search on
 * submit only, never as they are typed: each is a model inference. Its answer is kept, and the
 * filters narrow it on the phone, so changing them never asks again. Its songs go out as an
 * ordinary songs answer.
 */
public class SearchViewModel extends AndroidViewModel {
    /** Rows read at a time for one kind. */
    public static final int PAGE = 60;

    /** Songs queued by Play all and Shuffle. */
    public static final int PLAY_LIMIT = 500;

    /** Typing waits this long before searching, so a burst of keys is one search. */
    public static final long TYPING_DELAY_MS = 250;

    /**
     * Where the page stands: the start page (nothing to look for), a hint (songs need words or a
     * filter: 1.6 M songs by name is no list), a library not synced yet, waiting, results, none, or failed.
     */
    public enum Status {START, HINT, NOT_SYNCED, SEARCHING, RESULTS, NO_RESULTS, FAILED, SOUND_UNAVAILABLE}

    /** One answer: an overview for "All", or a kind's rows so far with their total. */
    public static final class Results {
        public final SearchSpec spec;
        @Nullable
        public final Overview overview;
        public final List<Object> items;
        public final int total;

        Results(SearchSpec spec, @Nullable Overview overview, List<Object> items, int total) {
            this.spec = spec;
            this.overview = overview;
            this.items = items;
            this.total = total;
        }

        public boolean hasMore() {
            return overview == null && items.size() < total;
        }
    }

    private final MutableLiveData<SearchSpec> spec = new MutableLiveData<>(new SearchSpec());
    private final MutableLiveData<Status> status = new MutableLiveData<>(Status.START);
    private final MutableLiveData<Results> results = new MutableLiveData<>();
    private final MutableLiveData<List<RecentItem>> recents = new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<List<String>> topGenres = new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<SearchMode> mode = new MutableLiveData<>(SearchMode.WORDS);
    private final MutableLiveData<Integer> soundNotInLibrary = new MutableLiveData<>(0);

    private final Handler typing = new Handler(Looper.getMainLooper());
    private final RecentItems recentItems = new RecentItems(Preferences::getSearchRecents, json -> {
        Preferences.setSearchRecents(json);
        return kotlin.Unit.INSTANCE;
    });

    private boolean started = false;
    @Nullable
    private Cancellable searchCall;
    @Nullable
    private Cancellable moreCall;
    private boolean loadingMore = false;
    @Nullable
    private List<Playlist> playlists;
    @Nullable
    private LiveData<List<Playlist>> playlistsCall;
    private final Observer<List<Playlist>> playlistsObserver = this::onPlaylists;

    // By sound: the call under way, the last answer, the words it was for (the queue's name) and its
    // queue (one per answer, plan 5), and which call or local reading is current (a late one is dropped)
    @Nullable
    private SonicCall soundCall;
    @Nullable
    private List<SonicMatch> soundMatches;
    private String soundWords = "";
    private String soundQueueId = "";
    private int soundGeneration = 0;
    private boolean soundWarmed = false;

    /** Where the search is kept for a process death (v1 review VM-10). */
    static final String KEY_SPEC = "search_spec";
    /** Whether the search was By sound, kept with it. */
    static final String KEY_SOUND = "search_sound";

    private final SavedStateHandle saved;

    public SearchViewModel(@NonNull Application application, @NonNull SavedStateHandle saved) {
        super(application);
        this.saved = saved;
    }

    /**
     * Sets up the search a page opened, once per view model (a rotation keeps what the user did
     * since): its scope and kind, or a fresh start. Answers whether this was the first: the page focuses
     * the field and opens the filter sheet only then, not on a return from the back stack or a
     * rotation (v1 review FRAG-5).
     */
    public boolean start(@Nullable SearchScope scope, @Nullable SearchType type, @Nullable SearchSpec preset) {
        if (started) return false;
        started = true;
        // After a process death the search the user had, not the one the page was opened with
        SearchSpec restored = saved.get(KEY_SPEC);
        if (restored != null) preset = restored;
        // A long list comes back from its file; gone (the cache cleared), the search looks everywhere
        SearchScope resolved = ScopeStore.resolve(getApplication(), preset != null ? preset.getScope() : scope);
        SearchSpec first = preset != null ? preset.withScope(resolved) : new SearchSpec("", type != null ? type : SearchType.ALL, new SearchFilters(), SearchSort.BEST_MATCH, resolved);
        if (!first.types().contains(first.getType())) first = withType(first, first.types().get(0));
        setSpec(first);
        loadStartPage();
        // By sound comes back too (refused inside a scope); its answer, a model inference, isn't asked again
        if (Boolean.TRUE.equals(saved.get(KEY_SOUND))) setMode(SearchMode.SOUND);
        run();
        return true;
    }

    @NonNull
    public LiveData<SearchSpec> getSpec() {
        return spec;
    }

    @NonNull
    public SearchSpec current() {
        SearchSpec value = spec.getValue();
        return value != null ? value : new SearchSpec();
    }

    @NonNull
    public LiveData<Status> getStatus() {
        return status;
    }

    @NonNull
    public LiveData<Results> getResults() {
        return results;
    }

    @NonNull
    public LiveData<List<RecentItem>> getRecents() {
        return recents;
    }

    @NonNull
    public LiveData<List<String>> getTopGenres() {
        return topGenres;
    }

    @NonNull
    public LiveData<SearchMode> getMode() {
        return mode;
    }

    public boolean isSound() {
        return mode.getValue() == SearchMode.SOUND;
    }

    /** How many of the By sound answer's songs the filters couldn't check, not being synced yet. */
    @NonNull
    public LiveData<Integer> getSoundNotInLibrary() {
        return soundNotInLibrary;
    }

    // ---- Changing the search ----

    /** New words: searched once typing pauses. By sound, only kept: a sound search waits for the submit. */
    public void setText(String text) {
        SearchSpec now = current();
        if (now.getText().equals(text)) return;
        setSpec(new SearchSpec(text, now.getType(), now.getFilters(), now.getSort(), now.getScope()));
        if (isSound()) return;
        typing.removeCallbacksAndMessages(null);
        typing.postDelayed(this::run, TYPING_DELAY_MS);
    }

    /** Words to search now (a recent search, the keyboard's search key). */
    public void searchNow(@NonNull String text) {
        typing.removeCallbacksAndMessages(null);
        SearchSpec now = current();
        setSpec(new SearchSpec(text, now.getType(), now.getFilters(), now.getSort(), now.getScope()));
        if (isSound()) {
            searchSound(text.trim());
            return;
        }
        if (!text.trim().isEmpty()) recentItems.add(RecentItem.query(text));
        loadRecents();
        run();
    }

    public void setType(SearchType type) {
        if (current().getType() == type) return;
        apply(withType(current(), type));
    }

    public void setFilters(SearchFilters filters) {
        SearchSpec now = current();
        apply(new SearchSpec(now.getText(), now.getType(), filters, now.getSort(), now.getScope()));
    }

    public void setSort(SearchSort sort) {
        SearchSpec now = current();
        apply(new SearchSpec(now.getText(), now.getType(), now.getFilters(), sort, now.getScope()));
    }

    /** Leaves the page the search was opened from: the same words in the whole library. */
    public void clearScope() {
        SearchSpec now = current();
        apply(new SearchSpec(now.getText(), now.getType(), now.getFilters(), now.getSort(), null));
    }

    /** Replaces the whole search (a browse tile, a genre chip). */
    public void apply(@NonNull SearchSpec next) {
        typing.removeCallbacksAndMessages(null);
        if (!next.types().contains(next.getType())) next = withType(next, next.types().get(0));
        setSpec(next);
        if (isSound()) {
            // The kept answer, narrowed again on the phone: never a new call (T4)
            if (soundMatches != null && soundCall == null) showSound();
            return;
        }
        run();
    }

    /** The search now, kept in the saved state too (a long scope list by its file's name). */
    private void setSpec(@NonNull SearchSpec next) {
        spec.setValue(next);
        saved.set(KEY_SPEC, next.forState());
    }

    private static SearchSpec withType(SearchSpec spec, SearchType type) {
        return new SearchSpec(spec.getText(), type, spec.getFilters(), spec.getSort(), spec.getScope());
    }

    // ---- By sound (T4) ----

    /**
     * Switches between searching names and searching by sound. By sound needs the whole library, so
     * it isn't taken inside a scope. Entering it the first time warms AudioMuse's text model (CLAP,
     * which AudioMuse falls back to when its LLM fails); it shows the last sound answer, if any. Leaving it stops a sound search under
     * way and searches the words as names.
     */
    public void setMode(@NonNull SearchMode next) {
        if (next == mode.getValue()) return;
        if (next == SearchMode.SOUND) {
            if (current().getScope() != null) return;
            typing.removeCallbacksAndMessages(null);
            cancelCalls();
            // The word answer goes first: the page would otherwise draw it, and play or save it, as sound's
            soundStart();
            switchMode(SearchMode.SOUND);
            if (!soundWarmed) {
                soundWarmed = true;
                AppContainer.get().sonic().warmupText();
            }
            if (soundMatches != null) showSound();
            else soundStart();
            return;
        }
        cancelSound(false);
        // The sound answer goes first: kept, the word answer for the same words would be taken for its next page
        soundStart();
        switchMode(SearchMode.WORDS);
        run();
    }

    private void switchMode(SearchMode next) {
        mode.setValue(next);
        saved.set(KEY_SOUND, next == SearchMode.SOUND);
    }

    /** Stops the sound search under way: back to the last answer, or the start page without one. */
    public void cancelSound() {
        cancelSound(true);
    }

    private void cancelSound(boolean show) {
        soundGeneration++;
        if (soundCall != null) soundCall.cancel();
        soundCall = null;
        if (!show) return;
        if (soundMatches != null) showSound();
        else soundStart();
    }

    private void soundStart() {
        results.setValue(null);
        status.setValue(Status.START);
    }

    /**
     * Describe's words as sent: at most {@link SonicRepository#PROMPT_MAX} characters, as Ask's box
     * takes (final review, 2026-11-12), never cut inside a character.
     */
    @NonNull
    static String capped(@NonNull String words) {
        if (words.length() <= SonicRepository.PROMPT_MAX) return words;
        int end = SonicRepository.PROMPT_MAX;
        if (Character.isHighSurrogate(words.charAt(end - 1))) end--;
        return words.substring(0, end).trim();
    }

    private void searchSound(String text) {
        String words = capped(text);
        cancelSound(false);
        if (words.isEmpty()) {
            soundMatches = null;
            soundStart();
            return;
        }
        int generation = soundGeneration;
        results.setValue(null);
        status.setValue(Status.SEARCHING);
        // An answer can come before prompt returns (offline): then no call is under way
        boolean[] answered = {false};
        // AudioMuse's LLM since plan 5 (it beat CLAP on anything factual); its name is the words, unused
        SonicCall call = AppContainer.get().sonic().prompt(words, SonicRepository.PROMPT_COUNT, new SonicPrompted() {
            @Override
            public void onAnswer(@Nullable String name, @NonNull List<SonicMatch> matches) {
                if (generation != soundGeneration) return;
                answered[0] = true;
                soundCall = null;
                soundMatches = matches;
                soundWords = words;
                // Each answer its own queue: the same words asked again give another list
                soundQueueId = UUID.randomUUID().toString();
                showSound();
            }

            @Override
            public void onUnavailable() {
                if (generation != soundGeneration) return;
                answered[0] = true;
                soundCall = null;
                results.setValue(null);
                status.setValue(Status.SOUND_UNAVAILABLE);
            }
        });
        if (!answered[0]) soundCall = call;
    }

    /** The kept answer as the filters leave it, read on the phone; a newer search or change drops it. */
    private void showSound() {
        List<SonicMatch> matches = soundMatches;
        if (matches == null) return;
        int generation = ++soundGeneration;
        SearchSpec now = current();
        SearchSpec songs = withType(now, SearchType.SONGS);
        SearchFilters filters = now.getFilters();
        LocalLibrary library = LocalLibrary.get();
        library.read(() -> SonicTextResults.shown(library.database(), matches, filters, library.libraryFilter(),
                filters.getDownloaded() ? downloadedIds() : null), shown -> {
            if (generation != soundGeneration || !isSound()) return;
            List<Object> items = new ArrayList<>(shown.getSongs());
            soundNotInLibrary.setValue(shown.getNotInLibrary());
            results.setValue(new Results(songs, null, items, items.size()));
            status.setValue(items.isEmpty() ? Status.NO_RESULTS : Status.RESULTS);
        }, () -> {
            if (generation != soundGeneration || !isSound()) return;
            results.setValue(null);
            status.setValue(Status.FAILED);
        });
    }

    /** The songs By sound shows now, in its order (for Save as playlist); none in the other mode. */
    @NonNull
    public List<Child> shownSongs() {
        Results shown = results.getValue();
        List<Child> songs = new ArrayList<>();
        if (!isSound() || shown == null) return songs;
        for (Object item : shown.items) if (item instanceof Child) songs.add((Child) item);
        return songs;
    }

    /** The words of the Describe answer shown (Save as playlist's name); "" in the other mode or before one. */
    @NonNull
    public String shownName() {
        return isSound() && soundMatches != null ? soundWords : "";
    }

    private QueueSource soundSource() {
        return new QueueSource(QueueSource.Type.PROMPT, soundQueueId, soundWords);
    }

    // ---- Running it ----

    /** Whether [spec] is a song list without words, filter or scope: a hint instead of every song by name. */
    public static boolean needsNarrowing(@NonNull SearchSpec spec) {
        return spec.getType() == SearchType.SONGS && spec.getText().trim().isEmpty() && spec.getFilters().isEmpty() && spec.getScope() == null;
    }

    private static boolean ready(LocalLibrary library) {
        return library.database() != null && library.isReady(Stage.ARTISTS) && library.isReady(Stage.ALBUMS) && library.isReady(Stage.SONGS);
    }

    private void run() {
        // By sound shows AudioMuse's answer: a word search (a late playlists answer's) never replaces it
        if (isSound()) return;
        cancelCalls();
        SearchSpec now = current();
        if (now.isBlank()) {
            results.setValue(null);
            status.setValue(Status.START);
            return;
        }
        if (needsNarrowing(now)) {
            results.setValue(null);
            status.setValue(Status.HINT);
            return;
        }
        LocalLibrary library = LocalLibrary.get();
        if (!ready(library)) {
            results.setValue(null);
            status.setValue(Status.NOT_SYNCED);
            return;
        }
        if (now.getType() == SearchType.PLAYLISTS || now.getType() == SearchType.ALL) askForPlaylists();

        status.setValue(Status.SEARCHING);
        // The playlists kind is the server's list alone: wait for it (onPlaylists searches again)
        // rather than answer "no results" before it has come
        if (now.getType() == SearchType.PLAYLISTS && playlists == null) return;
        List<Playlist> known = playlists;
        searchCall = library.search(() -> read(library, now, known, 0), answer -> {
            results.setValue(answer);
            status.setValue(isEmpty(answer) ? Status.NO_RESULTS : Status.RESULTS);
        }, "search", () -> status.setValue(Status.FAILED));
    }

    private static boolean isEmpty(Results answer) {
        return answer.overview != null ? answer.overview.isEmpty() : answer.total == 0;
    }

    /** Reads [spec]'s answer from [offset] (blocking: on the search thread). */
    private static Results read(LocalLibrary library, SearchSpec spec, @Nullable List<Playlist> playlists, int offset) {
        LibraryDatabase db = library.database();
        Integer lib = library.libraryFilter();
        List<String> downloaded = SearchSql.needsDownloads(spec) ? downloadedIds() : null;
        if (spec.getType() == SearchType.ALL) {
            return new Results(spec, LocalSearch.overview(db, spec, lib, downloaded, playlists), Collections.emptyList(), 0);
        }
        List<Object> items = new ArrayList<>();
        int total;
        switch (spec.getType()) {
            case SONGS:
                items.addAll(LocalSearch.songs(db, spec, lib, downloaded, PAGE, offset));
                total = offset == 0 ? LocalSearch.songCount(db, spec, lib, downloaded) : -1;
                break;
            case ALBUMS:
                items.addAll(LocalSearch.albums(db, spec, lib, downloaded, PAGE, offset));
                total = offset == 0 ? LocalSearch.albumCount(db, spec, lib, downloaded) : -1;
                break;
            case ARTISTS:
                items.addAll(LocalSearch.artists(db, spec, lib, downloaded, PAGE, offset));
                total = offset == 0 ? LocalSearch.artistCount(db, spec, lib, downloaded) : -1;
                break;
            case PLAYLISTS:
                items.addAll(LocalSearch.playlists(playlists, spec));
                total = items.size();
                break;
            default:
                items.addAll(LocalSearch.genres(db, spec, lib));
                total = items.size();
                break;
        }
        return new Results(spec, null, items, total);
    }

    /** The ids of the songs downloaded to the phone (the Downloads page's rows). Blocking. */
    private static List<String> downloadedIds() {
        return DownloadIndex.finishedIds();
    }

    /** Reads the next page of a kind's list, once at a time. */
    public void loadMore() {
        Results shown = results.getValue();
        if (shown == null || !shown.hasMore() || loadingMore) return;
        loadingMore = true;
        LocalLibrary library = LocalLibrary.get();
        SearchSpec searched = shown.spec;
        int offset = shown.items.size();
        moreCall = library.search(() -> read(library, searched, playlists, offset), page -> {
            loadingMore = false;
            Results now = results.getValue();
            // The search changed meanwhile: this page belongs to an older one
            if (now != shown) return;
            List<Object> items = new ArrayList<>(shown.items);
            items.addAll(page.items);
            // A short page is the end, whatever the count said (a sync may have removed rows)
            int total = page.items.size() < PAGE ? items.size() : shown.total;
            results.setValue(new Results(searched, null, items, total));
        }, "search-more", () -> loadingMore = false);
    }

    /**
     * How many results [candidate] has, for the filter sheet's "Show N" (the kind's count, or every
     * kind's in "All"); -1 when it can't tell.
     */
    public void count(@NonNull SearchSpec candidate, @NonNull Consumer<Integer> onCount) {
        LocalLibrary library = LocalLibrary.get();
        if (isSound()) {
            // The kept answer under [candidate]'s filters; nothing to count before an answer
            List<SonicMatch> matches = soundMatches;
            if (matches == null) {
                onCount.accept(-1);
                return;
            }
            SearchFilters filters = candidate.getFilters();
            library.read(() -> SonicTextResults.shown(library.database(), matches, filters, library.libraryFilter(),
                    filters.getDownloaded() ? downloadedIds() : null).getSongs().size(), onCount::accept, () -> onCount.accept(-1));
            return;
        }
        if (!ready(library) || needsNarrowing(candidate)) {
            onCount.accept(-1);
            return;
        }
        List<Playlist> known = playlists;
        library.search(() -> {
            LibraryDatabase db = library.database();
            Integer lib = library.libraryFilter();
            List<String> downloaded = SearchSql.needsDownloads(candidate) ? downloadedIds() : null;
            // One kind: its count alone, without reading a page of its rows
            switch (candidate.getType()) {
                case SONGS:
                    return LocalSearch.songCount(db, candidate, lib, downloaded);
                case ALBUMS:
                    return LocalSearch.albumCount(db, candidate, lib, downloaded);
                case ARTISTS:
                    return LocalSearch.artistCount(db, candidate, lib, downloaded);
                case PLAYLISTS:
                    return LocalSearch.playlists(known, candidate).size();
                case GENRES:
                    return LocalSearch.genres(db, candidate, lib).size();
                default:
                    break;
            }
            // The overview only knows whether there are more: each kind's own count
            int total = 0;
            if (LocalSearch.shows(candidate, SearchType.SONGS)) total += LocalSearch.songCount(db, candidate, lib, downloaded);
            if (LocalSearch.shows(candidate, SearchType.ALBUMS)) total += LocalSearch.albumCount(db, candidate, lib, downloaded);
            if (LocalSearch.shows(candidate, SearchType.ARTISTS)) total += LocalSearch.artistCount(db, candidate, lib, downloaded);
            if (!candidate.getText().trim().isEmpty()) {
                if (LocalSearch.shows(candidate, SearchType.PLAYLISTS)) total += LocalSearch.playlists(known, candidate).size();
                if (LocalSearch.shows(candidate, SearchType.GENRES)) total += LocalSearch.genres(db, candidate, lib).size();
            }
            return total;
        }, onCount::accept, "search-count", () -> onCount.accept(-1));
    }

    /** Up to {@link #PLAY_LIMIT} of the songs found, in the list's order, for Play all and Shuffle. */
    public void songsToPlay(Consumer<List<Child>> onSongs) {
        songsToPlay(withType(current(), SearchType.SONGS), onSongs);
    }

    /** As {@link #songsToPlay(Consumer)}, for another search (the top result's artist). */
    public void songsToPlay(SearchSpec spec, @NonNull Consumer<List<Child>> onSongs) {
        LocalLibrary library = LocalLibrary.get();
        if (!ready(library)) return;
        SearchSpec songs = withType(spec, SearchType.SONGS);
        library.search(() -> {
            List<String> downloaded = SearchSql.needsDownloads(songs) ? downloadedIds() : null;
            return LocalSearch.songs(library.database(), songs, library.libraryFilter(), downloaded, PLAY_LIMIT, 0);
        }, onSongs::accept, "search-play", null);
    }

    // ---- Songs to play, from the local copy (they were read by the page itself: code health UI-C6) ----

    /** A song as the local copy has it now, or null if it isn't there; on the main thread. */
    public void localSong(String id, @NonNull Consumer<Child> onSong) {
        LocalLibrary library = LocalLibrary.get();
        library.read(() -> {
            LibraryDatabase db = library.database();
            List<SongRow> rows = db != null ? db.browseDao().songsByIds(Collections.singletonList(id)) : Collections.emptyList();
            return rows.isEmpty() ? null : LocalMapping.song(rows.get(0));
        }, onSong::accept, () -> { });
    }

    /** An album's songs from the local copy, in album order (empty if there are none); on the main thread. */
    public void albumSongs(String albumId, @NonNull Consumer<List<Child>> onSongs) {
        LocalLibrary library = LocalLibrary.get();
        library.read(() -> {
            List<Child> songs = new ArrayList<>();
            LibraryDatabase db = library.database();
            if (db == null) return songs;
            for (SongRow row : db.browseDao().songsOfAlbums(Collections.singletonList(albumId))) songs.add(LocalMapping.song(row));
            return LocalMapping.rate(db.browseDao(), songs);
        }, onSongs::accept, () -> { });
    }

    // ---- Plays (they were the page's: code health UI-D) ----
    //
    // Each starts a queue on [browser]'s answer, then runs [onStarted] (the page shows the mini player).
    // [browser] answers null once the page has no view: a play whose songs come after that starts nothing.

    /** Plays (or shuffles) the songs found, named for the words, else the scope, else [fallbackName]. */
    @UnstableApi
    public void playFound(Supplier<ListenableFuture<MediaBrowser>> browser, boolean shuffle, String fallbackName, Runnable onStarted) {
        Supplier<ListenableFuture<MediaBrowser>> tapped = atTap(browser);
        if (tapped == null) return;
        if (isSound()) {
            // A played list goes through the minimum rating (owner, 2026-11-11), here and below
            List<Child> shown = RatingRepository.withMinimum(shownSongs());
            if (shown.isEmpty()) return;
            List<Child> queue = new ArrayList<>(shown.subList(0, Math.min(shown.size(), PLAY_LIMIT)));
            if (shuffle) Collections.shuffle(queue);
            start(tapped, queue, 0, soundSource(), onStarted);
            return;
        }
        SearchSpec spec = current();
        songsToPlay(songs -> {
            List<Child> queue = RatingRepository.withMinimum(songs);
            if (queue.isEmpty()) return;
            if (shuffle) Collections.shuffle(queue);
            String name = !spec.getText().trim().isEmpty() ? spec.getText().trim()
                    : spec.getScope() != null ? spec.getScope().getTitle() : fallbackName;
            start(tapped, queue, 0, new QueueSource(QueueSource.Type.SONG_LIST, null, name), onStarted);
        });
    }

    /** A song result tapped: the results from it, the song remembered. */
    @UnstableApi
    public void playTapped(Supplier<ListenableFuture<MediaBrowser>> browser, @Nullable List<Child> tracks, int position, Runnable onStarted) {
        if (tracks == null || position >= tracks.size()) return;
        Child song = tracks.get(position);
        rememberSong(song);
        RatingRepository.Tapped tapped = RatingRepository.aroundTapped(tracks, position);
        start(browser, tapped.songs, tapped.position, isSound() ? soundSource() : QueueSource.tappedSong(song), onStarted);
    }

    /** One song on its own (the top result), remembered. */
    @UnstableApi
    public void playSong(@NonNull Supplier<ListenableFuture<MediaBrowser>> browser, Child song, @NonNull Runnable onStarted) {
        ListenableFuture<MediaBrowser> future = browser.get();
        if (future == null) return;
        rememberSong(song);
        MediaManager.startQueue(future, song, QueueSource.tappedSong(song));
        onStarted.run();
    }

    /** A remembered song, as the local copy has it now (nothing if it's no longer there). */
    @UnstableApi
    public void playRecentSong(@NonNull Supplier<ListenableFuture<MediaBrowser>> browser, String id, Runnable onStarted) {
        Supplier<ListenableFuture<MediaBrowser>> tapped = atTap(browser);
        if (tapped == null) return;
        localSong(id, song -> {
            if (song != null) playSong(tapped, song, onStarted);
        });
    }

    /** An album's synced songs, in album order. */
    @UnstableApi
    public void playAlbum(Supplier<ListenableFuture<MediaBrowser>> browser, @NonNull AlbumID3 album, Runnable onStarted) {
        Supplier<ListenableFuture<MediaBrowser>> tapped = atTap(browser);
        if (tapped == null) return;
        albumSongs(album.getId(), songs -> {
            if (songs.isEmpty()) return;
            start(tapped, songs, 0, new QueueSource(QueueSource.Type.ALBUM, album.getId(), Objects.toString(album.getName(), "")), onStarted);
        });
    }

    /** An artist's songs (as many as Play all queues), shuffled. */
    @UnstableApi
    public void playArtist(Supplier<ListenableFuture<MediaBrowser>> browser, @NonNull ArtistID3 artist, Runnable onStarted) {
        Supplier<ListenableFuture<MediaBrowser>> tapped = atTap(browser);
        if (tapped == null) return;
        SearchScope scope = SearchScope.artist(Objects.toString(artist.getName(), ""), artist.getId());
        songsToPlay(new SearchSpec("", SearchType.SONGS, new SearchFilters(), SearchSort.MOST_PLAYED, scope), found -> {
            List<Child> queue = RatingRepository.withMinimum(found);
            if (queue.isEmpty()) return;
            Collections.shuffle(queue);
            start(tapped, queue, 0, new QueueSource(QueueSource.Type.ARTIST_SHUFFLE, scope.getIds().get(0), scope.getTitle()), onStarted);
        });
    }

    /**
     * For a play whose songs are read first: nothing when there is no browser at the tap; else
     * {@code browser}, asked again when the songs come. The page hands MediaActions.Later's, which
     * works the browser out then (after a rotation, the new screen's) and doesn't hold the old one.
     */
    @Nullable
    private static Supplier<ListenableFuture<MediaBrowser>> atTap(Supplier<ListenableFuture<MediaBrowser>> browser) {
        return browser.get() != null ? browser : null;
    }

    @UnstableApi
    private static void start(Supplier<ListenableFuture<MediaBrowser>> browser, List<Child> songs, int position, QueueSource source, Runnable onStarted) {
        ListenableFuture<MediaBrowser> future = browser.get();
        if (future == null) return;
        MediaManager.startQueue(future, songs, position, source);
        onStarted.run();
    }

    private void rememberSong(Child song) {
        remember(new RecentItem(RecentItem.Kind.SONG, song.getId(), Objects.toString(song.getTitle(), ""), song.getArtist(), song.getCoverArtId()));
    }

    // ---- Playlists, from the server ----

    private void askForPlaylists() {
        if (playlists != null || playlistsCall != null) return;
        playlistsCall = AppContainer.get().playlists().getPlaylists(false, 0);
        playlistsCall.observeForever(playlistsObserver);
    }

    private void onPlaylists(List<Playlist> answer) {
        if (playlistsCall != null) playlistsCall.removeObserver(playlistsObserver);
        SearchSpec now = current();
        if (answer == null) {
            // Couldn't be loaded: asked again by the next search, rather than read as "no playlists"
            // for the rest of the visit (v1 review VM-3). The playlists kind says it failed
            playlistsCall = null;
            playlists = null;
            // By sound shows AudioMuse's answer, not a word search's failure
            if (now.getType() == SearchType.PLAYLISTS && !isSound()) {
                results.setValue(null);
                status.setValue(Status.FAILED);
            }
            return;
        }
        playlists = answer;
        // Shown without them so far (or, for the playlists kind, waiting for them): search again now
        // they're here. "All" shows playlists only for words; the playlists kind lists them all without.
        boolean words = !now.getText().trim().isEmpty();
        if (now.getType() == SearchType.PLAYLISTS || (words && now.getType() == SearchType.ALL)) run();
    }

    // ---- The start page ----

    private void loadStartPage() {
        loadRecents();
        LocalLibrary library = LocalLibrary.get();
        if (library.database() == null || !library.isReady(Stage.SONGS)) return;
        Integer lib = library.libraryFilter();
        library.search(() -> library.database().browseDao().topGenreNames(4, lib), topGenres::setValue, "search-start", null);
    }

    private void loadRecents() {
        recents.setValue(recentItems.all());
    }

    /** Remembers something opened from the results, on top of the recent list. */
    public void remember(RecentItem item) {
        recentItems.add(item);
        loadRecents();
    }

    public void forget(RecentItem item) {
        recentItems.remove(item);
        loadRecents();
    }

    public void forgetAll() {
        recentItems.clear();
        loadRecents();
    }

    private void cancelCalls() {
        if (searchCall != null) searchCall.cancel();
        if (moreCall != null) moreCall.cancel();
        searchCall = null;
        moreCall = null;
        loadingMore = false;
    }

    @Override
    protected void onCleared() {
        typing.removeCallbacksAndMessages(null);
        cancelCalls();
        cancelSound(false);
        if (playlistsCall != null) playlistsCall.removeObserver(playlistsObserver);
    }
}
