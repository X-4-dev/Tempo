package com.cappielloantonio.tempo.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.Subsonic;
import com.cappielloantonio.tempo.subsonic.api.browsing.BrowsingService;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistWithAlbumsID3;
import com.cappielloantonio.tempo.subsonic.models.Starred2;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.SQLiteMode;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.cappielloantonio.tempo.library.Stage;
import com.cappielloantonio.tempo.testing.InMemoryLibrary;
import java.util.Collections;
import java.util.EnumSet;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

@RunWith(AndroidJUnit4.class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
public class ArtistRepositoryStarredTest {
    @Rule
    public InstantTaskExecutorRule instantTaskExecutorRule = new InstantTaskExecutorRule();

    private final List<Callback<ApiResponse>> requests = new ArrayList<>();
    private MockedStatic<StarredLoader> loaders;
    private InMemoryLibrary library;

    @Before
    public void setUp() {
        // Every getArtist goes through ArtistRepository's static memo; start and end without one.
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
        // The starred artists are synced: the starred list shows only those (plan deviation 22)
        library = new InMemoryLibrary(EnumSet.allOf(Stage.class));
        library.stored(Collections.emptyList(), Collections.emptyList(), Arrays.asList("a", "b", "c"));
        library.answerInPlace();
    }

    @After
    public void tearDown() {
        library.close();
        loaders.close();
    }

    private static ArtistID3 artist(String id) {
        return artist(id, "ar-" + id);
    }

    private static ArtistID3 artist(String id, String coverArtId) {
        ArtistID3 artist = new ArtistID3();
        artist.setId(id);
        artist.setCoverArtId(coverArtId);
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
    public void nothingBeforeTheAnswerAndAnEmptyListWhenNoneAreStarred() {
        LiveData<List<ArtistID3>> starred = new ArtistRepository().getStarredArtists(true, 10);
        // No placeholder: an empty list before the answer hid Home's outlined sections
        assertNull(starred.getValue());

        // Servers leave "artist" out when none are starred
        SubsonicResponse subsonicResponse = new SubsonicResponse();
        subsonicResponse.setStarred2(new Starred2());
        ApiResponse body = new ApiResponse();
        body.setSubsonicResponse(subsonicResponse);
        requests.get(0).onResponse(null, Response.success(body));

        assertEquals(new ArrayList<ArtistID3>(), starred.getValue());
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
