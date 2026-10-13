package com.cappielloantonio.tempo.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.os.SystemClock;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.Subsonic;
import com.cappielloantonio.tempo.subsonic.api.browsing.BrowsingClient;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistWithAlbumsID3;
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;
import com.cappielloantonio.tempo.util.LiveDataUtils;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** getArtist answers reused for a minute (Tempus 1a3ee769), including by the artist page's albums. */
public class ArtistMemoTest {
    @Rule
    public InstantTaskExecutorRule instantTaskExecutorRule = new InstantTaskExecutorRule();

    private MockedStatic<App> app;
    private MockedStatic<SystemClock> clock;
    private BrowsingClient browsing;
    private final List<Call<ApiResponse>> calls = new ArrayList<>();
    private long now = 1_000_000;
    // Remembered answers waiting for the main thread's next turn.
    private final List<Runnable> posted = new ArrayList<>();
    private Executor mainThread;

    @Before
    public void setUp() {
        ArtistRepository.forgetArtists();
        mainThread = ArtistRepository.rememberedAnswers;
        ArtistRepository.rememberedAnswers = posted::add;
        clock = mockStatic(SystemClock.class);
        clock.when(SystemClock::elapsedRealtime).thenAnswer(invocation -> now);
        app = mockStatic(App.class);
        Subsonic subsonic = mock(Subsonic.class);
        browsing = mock(BrowsingClient.class);
        app.when(() -> App.getSubsonicClientInstance(false)).thenReturn(subsonic);
        when(subsonic.getBrowsingClient()).thenReturn(browsing);
        when(browsing.getArtist(any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked") Call<ApiResponse> call = mock(Call.class);
            calls.add(call);
            return call;
        });
    }

    @After
    public void tearDown() {
        // First, so a failed setUp (a mock not created) can't leave it pointing at this test's list
        ArtistRepository.rememberedAnswers = mainThread;
        ArtistRepository.forgetArtists();
        if (app != null) app.close();
        if (clock != null) clock.close();
    }

    private void runMainThread() {
        List<Runnable> due = new ArrayList<>(posted);
        posted.clear();
        due.forEach(Runnable::run);
    }

    private static AlbumID3 album(String id, int year) {
        AlbumID3 album = new AlbumID3();
        album.setId(id);
        album.setYear(year);
        return album;
    }

    private static ArtistWithAlbumsID3 artist(String id, AlbumID3... albums) {
        ArtistWithAlbumsID3 artist = new ArtistWithAlbumsID3();
        artist.setId(id);
        artist.setAlbums(new ArrayList<>(Arrays.asList(albums)));
        return artist;
    }

    private void answer(int request, ArtistWithAlbumsID3 artist) {
        SubsonicResponse subsonicResponse = new SubsonicResponse();
        subsonicResponse.setStatus(ResponseStatus.OK);
        subsonicResponse.setArtist(artist);
        ApiResponse body = new ApiResponse();
        body.setSubsonicResponse(subsonicResponse);
        callback(request).onResponse(calls.get(request), Response.success(body));
    }

    private Callback<ApiResponse> callback(int request) {
        @SuppressWarnings("unchecked") ArgumentCaptor<Callback<ApiResponse>> callback = ArgumentCaptor.forClass(Callback.class);
        verify(calls.get(request)).enqueue(callback.capture());
        return callback.getValue();
    }

    @Test
    public void artistPageAlbumsReuseTheArtistJustOpened() {
        AlbumID3 older = album("old", 2001), newer = album("new", 2020);
        ArtistWithAlbumsID3 a = artist("a", older, newer);

        LiveData<ArtistID3> opened = new ArtistRepository().getArtistInfo("a");
        answer(0, a);
        assertSame(a, opened.getValue());

        LiveData<List<AlbumID3>> albums = new AlbumRepository().getArtistAlbums("a");
        runMainThread();

        verify(browsing, times(1)).getArtist("a");
        assertEquals(Arrays.asList(newer, older), albums.getValue());
        // The remembered answer keeps its own order.
        assertEquals(Arrays.asList(older, newer), a.getAlbums());
    }

    @Test
    public void artistOpenedFromThePlayerIsReused() {
        ArtistWithAlbumsID3 a = artist("a");

        new ArtistRepository().getArtist("a");
        answer(0, a);
        LiveData<ArtistID3> again = new ArtistRepository().getArtistInfo("a");
        runMainThread();

        verify(browsing, times(1)).getArtist("a");
        assertSame(a, again.getValue());
    }

    @Test
    public void rememberedAnswerComesAfterItsLiveDataIsReturned() {
        ArtistWithAlbumsID3 a = artist("a");
        new ArtistRepository().getArtistInfo("a");
        answer(0, a);

        LiveData<ArtistID3> again = new ArtistRepository().getArtistInfo("a");
        List<ArtistID3> answers = new ArrayList<>();
        LiveDataUtils.observeAnswer(again, answers::add);
        assertNull(again.getValue());

        runMainThread();

        assertEquals(Collections.singletonList(a), answers);
    }

    @Test
    public void shuffleReusesTheArtistAndKeepsItsAlbumOrder() {
        AlbumID3 first = album("1", 2001), second = album("2", 2002), third = album("3", 2003);
        ArtistWithAlbumsID3 a = artist("a", first, second, third);
        when(browsing.getAlbum(any())).thenAnswer(invocation -> mock(Call.class));

        new ArtistRepository().getArtistInfo("a");
        answer(0, a);
        new ArtistRepository().getRandomSong(a, 50);
        runMainThread();

        verify(browsing, times(1)).getArtist("a");
        assertEquals(Arrays.asList(first, second, third), a.getAlbums());
    }

    @Test
    public void answerOlderThanAMinuteIsAskedForAgain() {
        new ArtistRepository().getArtistInfo("a");
        answer(0, artist("a"));

        now += 60_000;
        new ArtistRepository().getArtistInfo("a");

        verify(browsing, times(2)).getArtist("a");
    }

    @Test
    public void failedRequestIsNotRemembered() {
        LiveData<ArtistID3> first = new ArtistRepository().getArtistInfo("a");
        callback(0).onFailure(calls.get(0), new IOException("offline"));
        assertNull(first.getValue());

        new ArtistRepository().getArtistInfo("a");

        verify(browsing, times(2)).getArtist("a");
    }

    @Test
    public void changingServerForgetsTheArtists() {
        new ArtistRepository().getArtistInfo("a");
        answer(0, artist("a"));

        ArtistRepository.forgetArtists();
        new ArtistRepository().getArtistInfo("a");

        verify(browsing, times(2)).getArtist("a");
    }

    @Test
    public void onlyTheLastArtistsAreKept() {
        int size = ArtistRepository.ARTIST_MEMO_SIZE;
        for (int i = 0; i <= size; i++) {
            new ArtistRepository().getArtistInfo("a" + i);
            answer(i, artist("a" + i));
        }

        new ArtistRepository().getArtistInfo("a" + size);
        new ArtistRepository().getArtistInfo("a1");
        new ArtistRepository().getArtistInfo("a0");

        verify(browsing, times(1)).getArtist("a" + size);
        // The oldest one kept: the memo holds exactly ARTIST_MEMO_SIZE artists
        verify(browsing, times(1)).getArtist("a1");
        verify(browsing, times(2)).getArtist("a0");
    }

    @Test
    public void anArtistReadAgainIsKeptOverOnesFetchedOnce() {
        int size = ArtistRepository.ARTIST_MEMO_SIZE;
        for (int i = 0; i < size; i++) {
            new ArtistRepository().getArtistInfo("a" + i);
            answer(i, artist("a" + i));
        }
        new ArtistRepository().getArtistInfo("a0");

        new ArtistRepository().getArtistInfo("new");
        answer(size, artist("new"));
        new ArtistRepository().getArtistInfo("a0");
        new ArtistRepository().getArtistInfo("a1");

        verify(browsing, times(1)).getArtist("a0");
        verify(browsing, times(2)).getArtist("a1");
    }

    @Test
    public void anAnswerToARequestSentBeforeForgettingIsNotRemembered() {
        new ArtistRepository().getArtistInfo("a");
        ArtistRepository.forgetArtists();
        answer(0, artist("a"));

        new ArtistRepository().getArtistInfo("a");

        verify(browsing, times(2)).getArtist("a");
    }
}
