package com.cappielloantonio.tempo.viewmodel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.LifecycleRegistry;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.DirectoryRepository;
import com.cappielloantonio.tempo.repository.GenreRepository;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.repository.SharingRepository;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.subsonic.models.MusicFolder;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient;
import com.cappielloantonio.tempo.util.NetworkUtil;
import com.cappielloantonio.tempo.util.Preferences;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public class LibraryViewModelTest {
    @Rule
    public InstantTaskExecutorRule instantTaskExecutorRule = new InstantTaskExecutorRule();

    private MockedStatic<Preferences> preferences;
    private MockedStatic<NetworkUtil> connectivity;
    private MockedConstruction<AlbumRepository> albumRepositories;
    private MockedConstruction<ArtistRepository> artistRepositories;
    private MockedConstruction<DirectoryRepository> directoryRepositories;
    private MockedConstruction<GenreRepository> genreRepositories;
    private MockedConstruction<PlaylistRepository> playlistRepositories;
    private MockedConstruction<SharingRepository> sharingRepositories;
    private final List<MutableLiveData<List<Share>>> shareRequests = new ArrayList<>();

    // Unanswered requests: the repositories hand these back and the test decides when they answer.
    private final List<MutableLiveData<List<AlbumID3>>> albumRequests = new ArrayList<>();
    // Whether each album request was sent in the background lane
    private final List<Boolean> albumRequestsInBackground = new ArrayList<>();
    // Whether each playlist request was sent in the background lane
    private final List<Boolean> playlistRequestsInBackground = new ArrayList<>();
    private final List<MutableLiveData<List<MusicFolder>>> folderRequests = new ArrayList<>();
    private final List<MutableLiveData<List<Genre>>> genreRequests = new ArrayList<>();
    private final List<MutableLiveData<List<ArtistID3>>> artistRequests = new ArrayList<>();
    // The albums each artist sample was asked to take its artists from
    private final List<List<AlbumID3>> artistSources = new ArrayList<>();

    private long now = 0;
    private LibraryViewModel viewModel;
    private final LifecycleOwner owner = new TestOwner();

    @Before
    @SuppressWarnings("unchecked")
    public void setUp() {
        preferences = mockStatic(Preferences.class);
        preferences.when(Preferences::getActiveMusicFolderId).thenReturn(null);
        preferences.when(Preferences::isMusicDirectorySectionVisible).thenReturn(true);
        connectivity = mockStatic(NetworkUtil.class);
        connectivity.when(NetworkUtil::isOffline).thenReturn(false);

        albumRepositories = mockConstruction(AlbumRepository.class, (repository, context) ->
                when(repository.getAlbums(anyString(), anyInt(), isNull(), isNull())).thenAnswer(i -> {
                    MutableLiveData<List<AlbumID3>> request = new MutableLiveData<>();
                    albumRequests.add(request);
                    albumRequestsInBackground.add(SubsonicHttpClient.isInBackground());
                    return request;
                }));
        artistRepositories = mockConstruction(ArtistRepository.class, (repository, context) ->
                when(repository.getArtistsOfAlbums(anyList(), anyInt())).thenAnswer(i -> {
                    artistSources.add(new ArrayList<>((List<AlbumID3>) i.getArgument(0)));
                    MutableLiveData<List<ArtistID3>> request = new MutableLiveData<>();
                    artistRequests.add(request);
                    return request;
                }));
        directoryRepositories = mockConstruction(DirectoryRepository.class, (repository, context) ->
                when(repository.getMusicFolders()).thenAnswer(i -> {
                    MutableLiveData<List<MusicFolder>> request = new MutableLiveData<>();
                    folderRequests.add(request);
                    return request;
                }));
        genreRepositories = mockConstruction(GenreRepository.class, (repository, context) ->
                when(repository.getGenres(anyBoolean(), anyInt())).thenAnswer(i -> {
                    MutableLiveData<List<Genre>> request = new MutableLiveData<>();
                    genreRequests.add(request);
                    return request;
                }));
        playlistRepositories = mockConstruction(PlaylistRepository.class, (repository, context) ->
                when(repository.getOrdinaryPlaylists(anyBoolean(), anyInt(), anyBoolean())).thenAnswer(i -> {
                    playlistRequestsInBackground.add(SubsonicHttpClient.isInBackground());
                    return new MutableLiveData<>();
                }));

        sharingRepositories = mockConstruction(SharingRepository.class, (repository, context) ->
                // The repository's LiveData starts with an empty placeholder before the answer
                when(repository.getShares()).thenAnswer(i -> {
                    MutableLiveData<List<Share>> request = new MutableLiveData<>(new ArrayList<>());
                    shareRequests.add(request);
                    return request;
                }));

        viewModel = new LibraryViewModel(mock(Application.class), () -> now);
    }

    @After
    public void tearDown() {
        sharingRepositories.close();
        playlistRepositories.close();
        genreRepositories.close();
        directoryRepositories.close();
        artistRepositories.close();
        albumRepositories.close();
        connectivity.close();
        preferences.close();
    }

    private AlbumRepository albumRepository() {
        return albumRepositories.constructed().get(0);
    }

    private ArtistRepository artistRepository() {
        return artistRepositories.constructed().get(0);
    }

    private static List<AlbumID3> albums(int count) {
        return IntStream.range(0, count).mapToObj(n -> {
            AlbumID3 album = new AlbumID3();
            album.setId("al" + n);
            return album;
        }).collect(Collectors.toList());
    }

    private static List<String> ids(List<AlbumID3> albums) {
        return albums.stream().map(AlbumID3::getId).collect(Collectors.toList());
    }

    // Only the playlist sample is prefetched (owner, 2026-10-17, plan Task 6.1 step 2): it is the one
    // server request. The other samples read the local copy when Library opens.
    @Test
    public void prefetchAsksOnlyForThePlaylists() {
        viewModel.prefetch(owner);

        verify(playlistRepositories.constructed().get(0)).getOrdinaryPlaylists(true, 10, false);
        verify(albumRepository(), never()).getAlbums(anyString(), anyInt(), isNull(), isNull());
        verify(genreRepositories.constructed().get(0), never()).getGenres(anyBoolean(), anyInt());
        verify(directoryRepositories.constructed().get(0), never()).getMusicFolders();
    }

    @Test
    public void theAlbumAndArtistSamplesShareOneRandomAlbumList() {
        viewModel.getAlbumSample(owner);
        List<AlbumID3> random = albums(20);

        albumRequests.get(0).setValue(random);

        assertEquals(ids(random.subList(0, 10)), ids(viewModel.getAlbumSample(owner).getValue()));
        // The artists come first from the albums the album sample doesn't show
        List<String> expected = ids(random.subList(10, 20));
        expected.addAll(ids(random.subList(0, 10)));
        assertEquals(expected, ids(artistSources.get(0)));
        verify(artistRepository()).getArtistsOfAlbums(anyList(), org.mockito.ArgumentMatchers.eq(10));

        List<ArtistID3> artists = new ArrayList<>();
        artistRequests.get(0).setValue(artists);
        assertSame(artists, viewModel.getArtistSample(owner).getValue());
        assertEquals(1, albumRequests.size());
    }

    @Test
    public void aSmallLibraryGivesWhatItHas() {
        viewModel.getAlbumSample(owner);
        List<AlbumID3> random = albums(4);

        albumRequests.get(0).setValue(random);

        assertEquals(ids(random), ids(viewModel.getAlbumSample(owner).getValue()));
        assertEquals(ids(random), ids(artistSources.get(0)));
    }

    // A failed local read answers null (code health DATA-1b): neither sample shows, and both are read
    // again next time, where the split threw on the null list
    @Test
    public void aRandomListThatCantBeReadLeavesBothSamplesToBeReadAgain() {
        viewModel.getAlbumSample(owner);

        albumRequests.get(0).setValue(null);

        assertNull(viewModel.getAlbumSample(owner).getValue());
        assertNull(viewModel.getArtistSample(owner).getValue());
        assertTrue("no artists asked for", artistRequests.isEmpty());
        assertEquals("read again", 2, albumRequests.size());
    }

    @Test
    public void thePagesTwoSamplesReadOneRandomList() {
        viewModel.getAlbumSample(owner);
        viewModel.getArtistSample(owner);

        verify(albumRepository(), times(1)).getAlbums("random", 20, null, null);
    }

    @Test
    public void samplesAlreadyReadAreNotReadAgain() {
        viewModel.getAlbumSample(owner);
        albumRequests.get(0).setValue(albums(20));
        artistRequests.get(0).setValue(new ArrayList<>());

        viewModel.getAlbumSample(owner);
        viewModel.getArtistSample(owner);

        assertEquals(1, albumRequests.size());
        assertEquals(1, artistRequests.size());
    }

    @Test
    public void openingDuringThePlaylistPrefetchDoesNotAskAgain() {
        viewModel.prefetch(owner);
        now += 5_000;

        viewModel.getPlaylistSample(owner);

        verify(playlistRepositories.constructed().get(0), times(1)).getOrdinaryPlaylists(true, 10, false);
    }

    @Test
    public void anUnansweredPlaylistPrefetchIsWaitedForHoweverLong() {
        // Every read answers (code health DATA-1): no resend after a timeout
        viewModel.prefetch(owner);
        now += 31_000;

        viewModel.getPlaylistSample(owner);

        verify(playlistRepositories.constructed().get(0), times(1)).getOrdinaryPlaylists(true, 10, false);
    }

    @Test
    public void musicFolderChangeReadsTheSamplesAgain() {
        viewModel.getAlbumSample(owner);
        preferences.when(Preferences::getActiveMusicFolderId).thenReturn("2");

        viewModel.clearCacheIfMusicFolderChanged();
        viewModel.getArtistSample(owner);

        verify(albumRepository(), times(2)).getAlbums("random", 20, null, null);
    }

    // Genres are read from the local library, by music library: the list stayed as first read, so
    // back on All libraries Library still showed only the last library's genres (F6)
    @Test
    public void aNewLibraryReadsTheGenresAgain() {
        viewModel.getGenreSample(owner);
        genreRequests.get(0).setValue(new ArrayList<>());
        preferences.when(Preferences::getActiveMusicFolderId).thenReturn("2");

        // As the page opens: this takes the change, before anything re-reads
        viewModel.clearCacheIfMusicFolderChanged();
        viewModel.getGenreSample(owner);

        assertEquals(2, genreRequests.size());
    }

    @Test
    public void aNewLibraryAloneAsksForNoGenres() {
        viewModel.getGenreSample(owner);
        genreRequests.get(0).setValue(new ArrayList<>());
        preferences.when(Preferences::getActiveMusicFolderId).thenReturn("2");

        viewModel.reloadIfMusicFolderChanged(owner, false);

        assertEquals("only a section on show asks", 1, genreRequests.size());
    }

    @Test
    public void genresReadForTheLibraryLeftAreDropped() {
        viewModel.getGenreSample(owner);
        preferences.when(Preferences::getActiveMusicFolderId).thenReturn("2");
        viewModel.clearCacheIfMusicFolderChanged();

        genreRequests.get(0).setValue(new ArrayList<>());

        assertNull(viewModel.getGenreSample(owner).getValue());
        assertEquals(2, genreRequests.size());
    }

    @Test
    public void anAnswerForTheLibraryLeftIsDropped() {
        viewModel.getAlbumSample(owner);
        preferences.when(Preferences::getActiveMusicFolderId).thenReturn("2");
        viewModel.clearCacheIfMusicFolderChanged();

        albumRequests.get(0).setValue(albums(20));

        assertEquals(null, viewModel.getAlbumSample(owner).getValue());
    }

    @Test
    public void prefetchSendsItsRequestInTheBackground() {
        viewModel.prefetch(owner);

        assertEquals(List.of(true), playlistRequestsInBackground);
    }

    @Test
    public void thePagesOwnRequestsAreNotInTheBackground() {
        viewModel.getAlbumSample(owner);
        viewModel.getPlaylistSample(owner);

        assertEquals(List.of(false), albumRequestsInBackground);
        assertEquals(List.of(false), playlistRequestsInBackground);
    }

    @Test
    public void prefetchIsSkippedWhenSavingData() {
        preferences.when(Preferences::isDataSavingMode).thenReturn(true);

        viewModel.prefetch(owner);

        verify(playlistRepositories.constructed().get(0), never()).getOrdinaryPlaylists(anyBoolean(), anyInt(), anyBoolean());
    }

    @Test
    public void prefetchIsSkippedWhenOffline() {
        connectivity.when(NetworkUtil::isOffline).thenReturn(true);

        viewModel.prefetch(owner);

        verify(playlistRepositories.constructed().get(0), never()).getOrdinaryPlaylists(anyBoolean(), anyInt(), anyBoolean());
    }

    // ---- Shares, moved here from Home ----------------------------------------------------------

    private static List<Share> share(String id) {
        Share share = new Share();
        share.setId(id);
        return List.of(share);
    }

    @Test
    public void sharesTakeTheAnswerNotThePlaceholder() {
        // The empty placeholder used to hide the section on every resume until the answer
        LiveData<List<Share>> shares = viewModel.getShares(owner);
        assertNull(shares.getValue());

        shareRequests.get(0).setValue(share("sh-1"));
        assertEquals("sh-1", shares.getValue().get(0).getId());
    }

    @Test
    public void aRefreshKeepsTheSharesShownUntilItsAnswer() {
        LiveData<List<Share>> shares = viewModel.getShares(owner);
        shareRequests.get(0).setValue(share("sh-1"));

        viewModel.refreshShares(owner);
        assertEquals("sh-1", shares.getValue().get(0).getId());

        shareRequests.get(1).setValue(share("sh-2"));
        assertEquals("sh-2", shares.getValue().get(0).getId());
    }

    private static class TestOwner implements LifecycleOwner {
        private final LifecycleRegistry lifecycle = LifecycleRegistry.createUnsafe(this);

        TestOwner() {
            lifecycle.setCurrentState(Lifecycle.State.RESUMED);
        }

        @NonNull
        @Override
        public Lifecycle getLifecycle() {
            return lifecycle;
        }
    }
}
