package com.cappielloantonio.tempo.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mockStatic;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Starred2;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import retrofit2.Callback;
import retrofit2.Response;

public class ArtistRepositoryStarredTest {
    @Rule
    public InstantTaskExecutorRule instantTaskExecutorRule = new InstantTaskExecutorRule();

    private final List<Callback<ApiResponse>> requests = new ArrayList<>();
    private MockedStatic<StarredLoader> loaders;

    @Before
    public void setUp() {
        StarredLoader loader = new StarredLoader(requests::add, new StarredLoader.MainThread() {
            @Override
            public void post(Runnable task) {
                task.run();
            }

            @Override
            public void postDelayed(Runnable task, long delayMs) {
            }
        });
        loaders = mockStatic(StarredLoader.class);
        loaders.when(StarredLoader::getInstance).thenReturn(loader);
    }

    @After
    public void tearDown() {
        loaders.close();
    }

    private static ArtistID3 artist(String id) {
        ArtistID3 artist = new ArtistID3();
        artist.setId(id);
        return artist;
    }

    private void answerWith(ArtistID3... artists) {
        Starred2 starred = new Starred2();
        starred.setArtists(new ArrayList<>(Arrays.asList(artists)));
        SubsonicResponse subsonicResponse = new SubsonicResponse();
        subsonicResponse.setStarred2(starred);
        ApiResponse body = new ApiResponse();
        body.setSubsonicResponse(subsonicResponse);

        requests.get(0).onResponse(null, Response.success(body));
    }

    @Test
    public void starredArtistsComeFromTheStarredAnswer() {
        ArtistID3 a = artist("a"), b = artist("b");

        LiveData<List<ArtistID3>> starred = new ArtistRepository().getStarredArtists(false, -1);
        answerWith(a, b);

        assertEquals(Arrays.asList(a, b), starred.getValue());
    }

    @Test
    public void randomSampleIsPartOfTheStarredArtists() {
        ArtistID3 a = artist("a"), b = artist("b"), c = artist("c");

        LiveData<List<ArtistID3>> starred = new ArtistRepository().getStarredArtists(true, 2);
        answerWith(a, b, c);

        assertEquals(2, starred.getValue().size());
        assertTrue(Arrays.asList(a, b, c).containsAll(starred.getValue()));
    }
}
