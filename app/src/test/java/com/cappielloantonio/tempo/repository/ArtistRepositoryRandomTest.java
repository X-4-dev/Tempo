package com.cappielloantonio.tempo.repository;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.Subsonic;
import com.cappielloantonio.tempo.subsonic.api.albumsonglist.AlbumSongListClient;
import com.cappielloantonio.tempo.subsonic.api.browsing.BrowsingClient;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.AlbumList2;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.Arrays;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class ArtistRepositoryRandomTest {
    @Rule
    public InstantTaskExecutorRule instantTaskExecutorRule = new InstantTaskExecutorRule();

    private MockedStatic<App> app;
    private BrowsingClient browsing;
    private Call<ApiResponse> albumListCall;

    @Before
    @SuppressWarnings("unchecked")
    public void setUp() {
        // Every getArtist goes through ArtistRepository's static memo; start and end without one.
        ArtistRepository.forgetArtists();
        Subsonic subsonic = mock(Subsonic.class);
        AlbumSongListClient albumLists = mock(AlbumSongListClient.class);
        browsing = mock(BrowsingClient.class);
        albumListCall = mock(Call.class);

        app = mockStatic(App.class);
        app.when(() -> App.getSubsonicClientInstance(false)).thenReturn(subsonic);
        when(subsonic.getAlbumSongListClient()).thenReturn(albumLists);
        when(subsonic.getBrowsingClient()).thenReturn(browsing);
        when(albumLists.getAlbumList2(anyString(), anyInt(), anyInt(), isNull(), isNull())).thenReturn(albumListCall);
        when(browsing.getArtist(anyString())).thenReturn(mock(Call.class));
        when(browsing.getArtists()).thenReturn(mock(Call.class));
    }

    @After
    public void tearDown() {
        app.close();
        ArtistRepository.forgetArtists();
    }

    @SuppressWarnings("unchecked")
    private void answerAlbumList(Response<ApiResponse> response) {
        ArgumentCaptor<Callback<ApiResponse>> callback = ArgumentCaptor.forClass(Callback.class);
        verify(albumListCall).enqueue(callback.capture());
        callback.getValue().onResponse(albumListCall, response);
    }

    private static Response<ApiResponse> albums(AlbumID3... albums) {
        AlbumList2 albumList = new AlbumList2();
        albumList.setAlbums(Arrays.asList(albums));
        SubsonicResponse subsonicResponse = new SubsonicResponse();
        subsonicResponse.setAlbumList2(albumList);
        ApiResponse body = new ApiResponse();
        body.setSubsonicResponse(subsonicResponse);
        return Response.success(body);
    }

    private static AlbumID3 albumBy(String artistId) {
        AlbumID3 album = new AlbumID3();
        album.setArtistId(artistId);
        return album;
    }

    @Test
    public void artistsComeFromTheRandomAlbums() {
        new ArtistRepository().getRandomArtists(10);
        answerAlbumList(albums(albumBy("a"), albumBy("b")));

        verify(browsing).getArtist("a");
        verify(browsing).getArtist("b");
        verify(browsing, never()).getArtists();
    }

    @Test
    public void albumsWithoutArtistIdsFallBackToTheArtistIndex() {
        // Some servers leave artistId out of album lists.
        new ArtistRepository().getRandomArtists(10);
        answerAlbumList(albums(albumBy(null), albumBy(null)));

        verify(browsing).getArtists();
    }

    @Test
    public void shortSampleFromPartlyMissingArtistIdsFallsBackToTheArtistIndex() {
        // A server that sends artistId on only some albums would leave the sample short.
        new ArtistRepository().getRandomArtists(10);
        answerAlbumList(albums(albumBy("a"), albumBy(null), albumBy("b"), albumBy(null)));

        verify(browsing).getArtists();
        verify(browsing, never()).getArtist("a");
    }

    @Test
    public void shortSampleFromASmallLibraryDoesNotFallBack() {
        // Every album has its artist; the library just has fewer artists than the sample size.
        new ArtistRepository().getRandomArtists(10);
        answerAlbumList(albums(albumBy("a"), albumBy("a"), albumBy("b")));

        verify(browsing, never()).getArtists();
        verify(browsing).getArtist("a");
        verify(browsing).getArtist("b");
    }

    @Test
    public void answerWithoutAlbumsDoesNotFallBack() {
        // An empty library, or an error answer, which has no album list.
        new ArtistRepository().getRandomArtists(10);
        answerAlbumList(Response.success(new ApiResponse()));

        verify(browsing, never()).getArtist(any());
        verify(browsing, never()).getArtists();
    }
}
