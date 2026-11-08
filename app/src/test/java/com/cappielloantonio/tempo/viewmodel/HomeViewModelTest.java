package com.cappielloantonio.tempo.viewmodel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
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
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.model.Favorite;
import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.ChronologyRepository;
import com.cappielloantonio.tempo.repository.FavoriteRepository;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.repository.SharingRepository;
import com.cappielloantonio.tempo.repository.SongRepository;
import com.cappielloantonio.tempo.repository.StarredSyncRepository;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.StarredSync;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

public class HomeViewModelTest {
    @Rule
    public InstantTaskExecutorRule instantTaskExecutorRule = new InstantTaskExecutorRule();

    private MockedStatic<Preferences> preferences;
    private final SongRepository songRepository = mock(SongRepository.class);
    private final ArtistRepository artistRepository = mock(ArtistRepository.class);
    private final ChronologyRepository chronologyRepository = mock(ChronologyRepository.class);
    private final PlaylistRepository playlistRepositories = mock(PlaylistRepository.class);
    private final FavoriteRepository favoriteRepositories = mock(FavoriteRepository.class);
    private final AlbumRepository albumRepositories = mock(AlbumRepository.class);
    private final StarredSyncRepository starredSyncRepositories = mock(StarredSyncRepository.class);

    // What the repositories hand out; the test answers them
    private final MutableLiveData<List<Playlist>> pins = new MutableLiveData<>();
    private final List<MutableLiveData<List<Playlist>>> serverPlaylistRequests = new ArrayList<>();
    private final List<MutableLiveData<List<AlbumID3>>> albumRequests = new ArrayList<>();
    private List<Favorite> queuedStars = new ArrayList<>();
    private String activeMusicFolder = null;

    private final TestOwner owner = new TestOwner();

    @Before
    public void setUp() {
        preferences = mockStatic(Preferences.class);
        preferences.when(Preferences::getActiveMusicFolderId).thenAnswer(i -> activeMusicFolder);

        when(playlistRepositories.getPinnedPlaylists()).thenReturn(pins);
        when(playlistRepositories.getPlaylists(anyBoolean(), anyInt())).thenAnswer(i -> {
            MutableLiveData<List<Playlist>> request = new MutableLiveData<>();
            serverPlaylistRequests.add(request);
            return request;
        });
        when(favoriteRepositories.getFavorites()).thenAnswer(i -> queuedStars);
        when(albumRepositories.getAlbums(any(), anyInt(), any(), any())).thenAnswer(i -> {
            MutableLiveData<List<AlbumID3>> request = new MutableLiveData<>();
            albumRequests.add(request);
            return request;
        });
        when(starredSyncRepositories.getGroups(any())).thenAnswer(i -> new MutableLiveData<>(new ArrayList<>()));
    }

    @After
    public void tearDown() {
        preferences.close();
    }

    private HomeViewModel viewModel() {
        return com.cappielloantonio.tempo.testing.Sections.observed(new HomeViewModel(mock(Application.class), songRepository, albumRepositories, artistRepository, chronologyRepository,
                favoriteRepositories, playlistRepositories, starredSyncRepositories));
    }

    private static Playlist playlist(String id) {
        return new Playlist(id);
    }

    private static List<String> ids(List<Playlist> playlists) {
        return playlists.stream().map(Playlist::getId).collect(Collectors.toList());
    }

    // Pinned playlists

    @Test
    public void pinnedPlaylistsAreTheServersPlaylistsThatArePinned() {
        HomeViewModel viewModel = viewModel();
        LiveData<List<Playlist>> pinned = viewModel.getPinnedPlaylists();
        pinned.observe(owner, playlists -> { });

        // Nothing until both are known: an empty list would hide the section's outline
        assertNull(pinned.getValue());
        serverPlaylistRequests.get(0).setValue(Arrays.asList(playlist("a"), playlist("b"), playlist("c")));
        assertNull(pinned.getValue());
        pins.setValue(Arrays.asList(playlist("c"), playlist("a"), playlist("gone")));

        assertEquals(Arrays.asList("a", "c"), ids(pinned.getValue()));
    }

    // v1 review VM-3: a failed fetch read as "no playlists" emptied the section, though Room had the pins
    @Test
    public void offlineThePinsShowAsTheDatabaseHasThem() {
        HomeViewModel viewModel = viewModel();
        LiveData<List<Playlist>> pinned = viewModel.getPinnedPlaylists();
        pinned.observe(owner, playlists -> { });
        pins.setValue(Arrays.asList(playlist("a"), playlist("b")));

        serverPlaylistRequests.get(0).setValue(null);

        assertEquals(Arrays.asList("a", "b"), ids(pinned.getValue()));
    }

    @Test
    public void aRefreshThatFailsKeepsTheLastAnswer() {
        HomeViewModel viewModel = viewModel();
        LiveData<List<Playlist>> pinned = viewModel.getPinnedPlaylists();
        pinned.observe(owner, playlists -> { });
        serverPlaylistRequests.get(0).setValue(Arrays.asList(playlist("a"), playlist("b")));
        pins.setValue(Arrays.asList(playlist("a"), playlist("c")));

        viewModel.getPinnedPlaylists();
        serverPlaylistRequests.get(1).setValue(null);

        // c isn't on the server: the last answer still filters it out
        assertEquals(Collections.singletonList("a"), ids(pinned.getValue()));
    }

    @Test
    public void aPinMadeWhileHomeIsOpenShowsAtOnce() {
        HomeViewModel viewModel = viewModel();
        LiveData<List<Playlist>> pinned = viewModel.getPinnedPlaylists();
        pinned.observe(owner, playlists -> { });
        serverPlaylistRequests.get(0).setValue(Arrays.asList(playlist("a"), playlist("b")));
        pins.setValue(Collections.singletonList(playlist("a")));

        pins.setValue(Arrays.asList(playlist("a"), playlist("b")));

        assertEquals(Arrays.asList("a", "b"), ids(pinned.getValue()));
    }

    @Test
    public void aRefreshKeepsTheSectionUntilTheNewAnswerAndFollowsThePinsOnce() {
        HomeViewModel viewModel = viewModel();
        LiveData<List<Playlist>> pinned = viewModel.getPinnedPlaylists();
        pinned.observe(owner, playlists -> { });
        serverPlaylistRequests.get(0).setValue(Arrays.asList(playlist("a"), playlist("b")));
        pins.setValue(Arrays.asList(playlist("a"), playlist("b")));

        // A playlist was deleted on the server: the refresh's answer replaces the old list
        assertSame(pinned, viewModel.getPinnedPlaylists());
        assertEquals(Arrays.asList("a", "b"), ids(pinned.getValue()));
        serverPlaylistRequests.get(1).setValue(Collections.singletonList(playlist("a")));

        assertEquals(Collections.singletonList("a"), ids(pinned.getValue()));
        verify(playlistRepositories, times(1)).getPinnedPlaylists();
        // Two requests, and the first one's answer is not followed any more
        assertFalse(serverPlaylistRequests.get(0).hasObservers());
    }

    @Test
    public void aPlaylistChangeRefetchesOnlyAfterTheFirstVersion() {
        HomeViewModel viewModel = viewModel();

        viewModel.onPlaylistsChanged(0);
        assertEquals(0, serverPlaylistRequests.size());
        viewModel.onPlaylistsChanged(0);
        assertEquals(0, serverPlaylistRequests.size());
        viewModel.onPlaylistsChanged(1);

        assertEquals(1, serverPlaylistRequests.size());
    }

    // Music library changes

    @Test
    public void aLibraryChangeClearsTheLibrarySamplesButNotTheStarredOnes() {
        HomeViewModel viewModel = viewModel();
        LiveData<List<AlbumID3>> mostPlayed = viewModel.getMostPlayedAlbums();
        albumRequests.get(0).setValue(Collections.singletonList(new AlbumID3()));
        assertTrue(mostPlayed.getValue() != null);

        assertFalse(viewModel.clearCacheIfMusicFolderChanged());
        activeMusicFolder = "2";
        assertTrue(viewModel.clearCacheIfMusicFolderChanged());

        // Still shown until the new library's answer replaces it (null would be "couldn't load",
        // which hides the section), but read again on the next ask
        assertTrue(mostPlayed.getValue() != null);
        viewModel.getMostPlayedAlbums();
        assertEquals(2, albumRequests.size());
    }

    @Test
    public void anAnswerForThePreviousLibraryIsDropped() {
        HomeViewModel viewModel = viewModel();
        LiveData<List<AlbumID3>> recentlyAdded = viewModel.getMostRecentlyAddedAlbums();

        activeMusicFolder = "2";
        viewModel.clearCacheIfMusicFolderChanged();
        albumRequests.get(0).setValue(Collections.singletonList(new AlbumID3()));

        assertNull(recentlyAdded.getValue());
    }

    @Test
    public void aSampleIsAskedForOncePerView() {
        HomeViewModel viewModel = viewModel();

        viewModel.getMostPlayedAlbums();
        albumRequests.get(0).setValue(Collections.emptyList());
        viewModel.getMostPlayedAlbums();

        assertEquals(1, albumRequests.size());
    }

    // Starred sync cards

    @Test
    public void anEmptyStarredSyncAnswerIsAskedForAgain() {
        HomeViewModel viewModel = viewModel();

        LiveData<List<StarredSync.Group>> first = viewModel.getStarredToSync(StarredSync.Kind.ALBUMS);
        LiveData<List<StarredSync.Group>> second = viewModel.getStarredToSync(StarredSync.Kind.ALBUMS);

        assertNotSame(first, second);
        verify(starredSyncRepositories, times(2)).getGroups(StarredSync.Kind.ALBUMS);
    }

    @Test
    public void artistTopSongsAreANewRequestPerTap() {
        HomeViewModel viewModel = viewModel();
        ArtistID3 artist = new ArtistID3();
        artist.setId("ar-1");
        artist.setName("Name");

        viewModel.getArtistTopSongs(artist);
        viewModel.getArtistTopSongs(artist);

        ArtistRepository artists = artistRepository;
        verify(artists, times(2)).getTopSongs("ar-1", 10);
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

    // A refresh straight after a playlist change can be answered before the request ahead of it (v1 review VM-9)
    @Test
    public void anOlderServerAnswerLandingLastIsDropped() {
        HomeViewModel viewModel = viewModel();
        LiveData<List<Playlist>> pinned = viewModel.getPinnedPlaylists();
        pinned.observe(owner, playlists -> { });
        pins.setValue(Arrays.asList(playlist("a"), playlist("b")));

        viewModel.getPinnedPlaylists();
        serverPlaylistRequests.get(1).setValue(Collections.singletonList(playlist("a")));
        serverPlaylistRequests.get(0).setValue(Arrays.asList(playlist("a"), playlist("b")));

        assertEquals(Collections.singletonList("a"), ids(pinned.getValue()));
    }
}
