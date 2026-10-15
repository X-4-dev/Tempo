package com.cappielloantonio.tempo.viewmodel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;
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
import androidx.lifecycle.LifecycleRegistry;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.DirectoryRepository;
import com.cappielloantonio.tempo.repository.GenreRepository;
import com.cappielloantonio.tempo.repository.MusicIndexCache;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.MusicFolder;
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
    private MockedStatic<MusicIndexCache> indexCaches;
    private final MusicIndexCache indexCache = mock(MusicIndexCache.class);

    // Unanswered requests: the repositories hand these back and the test decides when they answer.
    private final List<MutableLiveData<List<AlbumID3>>> albumRequests = new ArrayList<>();
    // Whether each album request was sent in the background lane
    private final List<Boolean> albumRequestsInBackground = new ArrayList<>();
    private final List<MutableLiveData<List<MusicFolder>>> folderRequests = new ArrayList<>();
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
                when(repository.getGenres(anyBoolean(), anyInt())).thenAnswer(i -> new MutableLiveData<>()));
        playlistRepositories = mockConstruction(PlaylistRepository.class, (repository, context) ->
                when(repository.getPlaylists(anyBoolean(), anyInt())).thenAnswer(i -> new MutableLiveData<>()));

        indexCaches = mockStatic(MusicIndexCache.class);
        indexCaches.when(MusicIndexCache::getInstance).thenReturn(indexCache);

        viewModel = new LibraryViewModel(mock(Application.class), () -> now);
    }

    @After
    public void tearDown() {
        indexCaches.close();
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

    @Test
    public void prefetchRequestsEverySample() {
        viewModel.prefetch(owner);

        verify(directoryRepositories.constructed().get(0)).getMusicFolders();
        // One random album list for both the album and the artist sample
        verify(albumRepository(), times(1)).getAlbums("random", 20, null, null);
        verify(artistRepository(), never()).getRandomArtists(anyInt());
        verify(genreRepositories.constructed().get(0)).getGenres(true, 15);
        verify(playlistRepositories.constructed().get(0)).getPlaylists(true, 10);
    }

    @Test
    public void theAlbumAndArtistSamplesShareOneRandomAlbumList() {
        viewModel.prefetch(owner);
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
        viewModel.prefetch(owner);
        List<AlbumID3> random = albums(4);

        albumRequests.get(0).setValue(random);

        assertEquals(ids(random), ids(viewModel.getAlbumSample(owner).getValue()));
        assertEquals(ids(random), ids(artistSources.get(0)));
    }

    @Test
    public void openingDuringPrefetchDoesNotRequestAgain() {
        viewModel.prefetch(owner);
        now += 5_000;

        viewModel.getAlbumSample(owner);
        viewModel.getArtistSample(owner);
        viewModel.getGenreSample(owner);
        viewModel.getPlaylistSample(owner);
        viewModel.getMusicFolders(owner);

        verify(albumRepository(), times(1)).getAlbums("random", 20, null, null);
        verify(genreRepositories.constructed().get(0), times(1)).getGenres(true, 15);
        verify(playlistRepositories.constructed().get(0), times(1)).getPlaylists(true, 10);
        verify(directoryRepositories.constructed().get(0), times(1)).getMusicFolders();
    }

    @Test
    public void openingAfterPrefetchAnsweredUsesTheAnswer() {
        viewModel.prefetch(owner);
        albumRequests.get(0).setValue(albums(20));
        artistRequests.get(0).setValue(new ArrayList<>());

        viewModel.getAlbumSample(owner);
        viewModel.getArtistSample(owner);

        assertEquals(1, albumRequests.size());
        assertEquals(1, artistRequests.size());
    }

    @Test
    public void unansweredPrefetchIsRetriedOnceItHasTimedOut() {
        viewModel.prefetch(owner);
        now += 31_000;

        viewModel.getArtistSample(owner);

        verify(albumRepository(), times(2)).getAlbums("random", 20, null, null);
    }

    @Test
    public void musicFolderChangeRequestsAgainDuringPrefetch() {
        viewModel.prefetch(owner);
        preferences.when(Preferences::getActiveMusicFolderId).thenReturn("2");

        viewModel.clearCacheIfMusicFolderChanged();
        viewModel.getArtistSample(owner);

        verify(albumRepository(), times(2)).getAlbums("random", 20, null, null);
    }

    @Test
    public void anAnswerForTheLibraryLeftIsDropped() {
        viewModel.prefetch(owner);
        preferences.when(Preferences::getActiveMusicFolderId).thenReturn("2");
        viewModel.clearCacheIfMusicFolderChanged();

        albumRequests.get(0).setValue(albums(20));

        assertEquals(null, viewModel.getAlbumSample(owner).getValue());
    }

    @Test
    public void prefetchSendsItsRequestsInTheBackground() {
        viewModel.prefetch(owner);

        assertEquals(List.of(true), albumRequestsInBackground);
    }

    @Test
    public void thePagesOwnRequestsAreNotInTheBackground() {
        viewModel.getAlbumSample(owner);

        assertEquals(List.of(false), albumRequestsInBackground);
    }

    @Test
    public void prefetchLoadsEachMusicFoldersIndexOnceTheFoldersAreKnown() {
        viewModel.prefetch(owner);
        verify(indexCache, never()).prefetch(anyString());

        folderRequests.get(0).setValue(List.of(new MusicFolder("1", "Music"), new MusicFolder("2", "Audiobooks")));

        verify(indexCache).prefetch("1");
        verify(indexCache).prefetch("2");
    }

    @Test
    public void thePageAskingForTheFoldersLoadsNoIndex() {
        viewModel.getMusicFolders(owner);

        folderRequests.get(0).setValue(List.of(new MusicFolder("1", "Music")));

        verify(indexCache, never()).prefetch(anyString());
    }

    @Test
    public void prefetchIsSkippedWhenSavingData() {
        preferences.when(Preferences::isDataSavingMode).thenReturn(true);

        viewModel.prefetch(owner);

        verify(artistRepository(), never()).getRandomArtists(anyInt());
        verify(albumRepository(), never()).getAlbums(anyString(), anyInt(), isNull(), isNull());
    }

    @Test
    public void prefetchIsSkippedWhenOffline() {
        connectivity.when(NetworkUtil::isOffline).thenReturn(true);

        viewModel.prefetch(owner);

        verify(albumRepository(), never()).getAlbums(anyString(), anyInt(), isNull(), isNull());
        verify(genreRepositories.constructed().get(0), never()).getGenres(anyBoolean(), anyInt());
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
