package com.cappielloantonio.tempo.repository;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.dao.FavoriteDao;
import com.cappielloantonio.tempo.subsonic.Subsonic;
import com.cappielloantonio.tempo.subsonic.api.mediaannotation.MediaAnnotationService;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.NetworkUtil;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.Date;

import retrofit2.Call;

/**
 * The star buttons' return value decides starred sync: it runs only after a star sent online, as
 * before the refactor, not after one queued offline (which would download, or ask the server for
 * an album's tracks, with no network).
 */
public class FavoriteRepositoryToggleTest {
    private MockedStatic<AppDatabase> database;
    private MockedStatic<NetworkUtil> network;
    private MockedStatic<App> app;
    private MediaAnnotationService annotations;
    private boolean offline;

    @Before
    @SuppressWarnings("unchecked")
    public void setUp() {
        FavoriteRegistry.clear();

        AppDatabase db = mock(AppDatabase.class);
        when(db.favoriteDao()).thenReturn(mock(FavoriteDao.class));
        database = mockStatic(AppDatabase.class);
        database.when(AppDatabase::getInstance).thenReturn(db);

        network = mockStatic(NetworkUtil.class);
        network.when(NetworkUtil::isOffline).thenAnswer(invocation -> offline);

        Subsonic subsonic = mock(Subsonic.class);
        annotations = mock(MediaAnnotationService.class);
        when(subsonic.getMediaAnnotationClient()).thenReturn(annotations);
        when(annotations.star(any(), any(), any())).thenAnswer(invocation -> mock(Call.class));
        when(annotations.unstar(any(), any(), any())).thenAnswer(invocation -> mock(Call.class));
        app = mockStatic(App.class);
        app.when(() -> App.getSubsonicClientInstance(false)).thenReturn(subsonic);
        // A change queued offline keeps the login that made it (DATA-1)
        com.cappielloantonio.tempo.testing.FakePreferences.installOn(app);
        com.cappielloantonio.tempo.util.Preferences.setServerId("srv");
        com.cappielloantonio.tempo.util.Preferences.setUser("ana");
    }

    @After
    public void tearDown() {
        app.close();
        network.close();
        database.close();
        FavoriteRegistry.clear();
    }

    private static AlbumID3 album(boolean starred) {
        AlbumID3 album = new AlbumID3();
        album.setId("al");
        album.setStarred(starred ? new Date() : null);
        return album;
    }

    @Test
    public void anOnlineStarIsSentAndSynced() {
        AlbumID3 album = album(false);

        assertTrue(new FavoriteRepository().toggleAlbum(album));

        verify(annotations).star(null, "al", null);
        assertNotNull(album.getStarred());
    }

    @Test
    public void anOfflineStarIsQueuedAndNotSynced() {
        offline = true;
        AlbumID3 album = album(false);

        assertFalse(new FavoriteRepository().toggleAlbum(album));

        verify(annotations, never()).star(any(), any(), any());
        assertNotNull(album.getStarred());
    }

    @Test
    public void anUnstarIsNotSynced() {
        AlbumID3 album = album(true);

        assertFalse(new FavoriteRepository().toggleAlbum(album));

        verify(annotations).unstar(null, "al", null);
        assertNull(album.getStarred());
    }
}
