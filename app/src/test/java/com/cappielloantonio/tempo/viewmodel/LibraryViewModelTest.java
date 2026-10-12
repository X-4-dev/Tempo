package com.cappielloantonio.tempo.viewmodel;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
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
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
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

    // Unanswered requests: the repositories hand these back and the test decides when they answer.
    private final List<MutableLiveData<List<ArtistID3>>> artistRequests = new ArrayList<>();

    private long now = 0;
    private LibraryViewModel viewModel;
    private final LifecycleOwner owner = new TestOwner();

    @Before
    public void setUp() {
        preferences = mockStatic(Preferences.class);
        preferences.when(Preferences::getActiveMusicFolderId).thenReturn(null);
        preferences.when(Preferences::isMusicDirectorySectionVisible).thenReturn(true);
        connectivity = mockStatic(NetworkUtil.class);
        connectivity.when(NetworkUtil::isOffline).thenReturn(false);

        albumRepositories = mockConstruction(AlbumRepository.class, (repository, context) ->
                when(repository.getAlbums(anyString(), anyInt(), isNull(), isNull())).thenAnswer(i -> new MutableLiveData<>()));
        artistRepositories = mockConstruction(ArtistRepository.class, (repository, context) ->
                when(repository.getRandomArtists(anyInt())).thenAnswer(i -> {
                    MutableLiveData<List<ArtistID3>> request = new MutableLiveData<>();
                    artistRequests.add(request);
                    return request;
                }));
        directoryRepositories = mockConstruction(DirectoryRepository.class, (repository, context) ->
                when(repository.getMusicFolders()).thenAnswer(i -> new MutableLiveData<>()));
        genreRepositories = mockConstruction(GenreRepository.class, (repository, context) ->
                when(repository.getGenres(anyBoolean(), anyInt())).thenAnswer(i -> new MutableLiveData<>()));
        playlistRepositories = mockConstruction(PlaylistRepository.class, (repository, context) ->
                when(repository.getPlaylists(anyBoolean(), anyInt())).thenAnswer(i -> new MutableLiveData<>()));

        viewModel = new LibraryViewModel(mock(Application.class), () -> now);
    }

    @After
    public void tearDown() {
        playlistRepositories.close();
        genreRepositories.close();
        directoryRepositories.close();
        artistRepositories.close();
        albumRepositories.close();
        connectivity.close();
        preferences.close();
    }

    private ArtistRepository artistRepository() {
        return artistRepositories.constructed().get(0);
    }

    @Test
    public void prefetchRequestsEverySample() {
        viewModel.prefetch(owner);

        verify(directoryRepositories.constructed().get(0)).getMusicFolders();
        verify(albumRepositories.constructed().get(0)).getAlbums("random", 10, null, null);
        verify(artistRepository()).getRandomArtists(10);
        verify(genreRepositories.constructed().get(0)).getGenres(true, 15);
        verify(playlistRepositories.constructed().get(0)).getPlaylists(true, 10);
    }

    @Test
    public void openingDuringPrefetchDoesNotRequestAgain() {
        viewModel.prefetch(owner);
        now += 5_000;

        viewModel.getArtistSample(owner);
        viewModel.getGenreSample(owner);
        viewModel.getPlaylistSample(owner);
        viewModel.getMusicFolders(owner);

        verify(artistRepository(), times(1)).getRandomArtists(10);
        verify(genreRepositories.constructed().get(0), times(1)).getGenres(true, 15);
        verify(playlistRepositories.constructed().get(0), times(1)).getPlaylists(true, 10);
        verify(directoryRepositories.constructed().get(0), times(1)).getMusicFolders();
    }

    @Test
    public void openingAfterPrefetchAnsweredUsesTheAnswer() {
        viewModel.prefetch(owner);
        List<ArtistID3> artists = new ArrayList<>();
        artistRequests.get(0).setValue(artists);

        viewModel.getArtistSample(owner);

        verify(artistRepository(), times(1)).getRandomArtists(10);
        org.junit.Assert.assertSame(artists, viewModel.getArtistSample(owner).getValue());
    }

    @Test
    public void unansweredPrefetchIsRetriedOnceItHasTimedOut() {
        viewModel.prefetch(owner);
        now += 31_000;

        viewModel.getArtistSample(owner);

        verify(artistRepository(), times(2)).getRandomArtists(10);
    }

    @Test
    public void musicFolderChangeRequestsAgainDuringPrefetch() {
        viewModel.prefetch(owner);
        preferences.when(Preferences::getActiveMusicFolderId).thenReturn("2");

        viewModel.clearCacheIfMusicFolderChanged();
        viewModel.getArtistSample(owner);

        verify(artistRepository(), times(2)).getRandomArtists(10);
    }

    @Test
    public void prefetchIsSkippedWhenSavingData() {
        preferences.when(Preferences::isDataSavingMode).thenReturn(true);

        viewModel.prefetch(owner);

        verify(artistRepository(), never()).getRandomArtists(anyInt());
        verify(albumRepositories.constructed().get(0), never()).getAlbums(anyString(), anyInt(), isNull(), isNull());
    }

    @Test
    public void prefetchIsSkippedWhenOffline() {
        connectivity.when(NetworkUtil::isOffline).thenReturn(true);

        viewModel.prefetch(owner);

        verify(artistRepository(), never()).getRandomArtists(anyInt());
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
