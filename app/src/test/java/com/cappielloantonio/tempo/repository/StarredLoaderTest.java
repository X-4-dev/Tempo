package com.cappielloantonio.tempo.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.Starred2;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import retrofit2.Callback;
import retrofit2.Response;

public class StarredLoaderTest {
    private final List<Callback<ApiResponse>> requests = new ArrayList<>();
    private long now = 0;
    private final StarredLoader loader = new StarredLoader(requests::add, () -> now);

    private final List<Starred2> answers = new ArrayList<>();

    private static Response<ApiResponse> responseWith(Starred2 starred) {
        SubsonicResponse subsonicResponse = new SubsonicResponse();
        subsonicResponse.setStarred2(starred);

        ApiResponse body = new ApiResponse();
        body.setSubsonicResponse(subsonicResponse);

        return Response.success(body);
    }

    private void answer(int request, Starred2 starred) {
        requests.get(request).onResponse(null, responseWith(starred));
    }

    @Test
    public void loadsTogetherShareOneRequest() {
        loader.load(answers::add);
        loader.load(answers::add);
        Starred2 starred = new Starred2();
        answer(0, starred);

        assertEquals(1, requests.size());
        assertEquals(2, answers.size());
        assertSame(starred, answers.get(0));
        assertSame(starred, answers.get(1));
    }

    @Test
    public void loadSoonAfterAnAnswerReusesIt() {
        loader.load(answers::add);
        Starred2 starred = new Starred2();
        answer(0, starred);
        now += StarredLoader.SHARE_FOR_MS - 1;

        loader.load(answers::add);

        assertEquals(1, requests.size());
        assertSame(starred, answers.get(1));
    }

    @Test
    public void loadAfterTheWindowRequestsAgain() {
        loader.load(answers::add);
        answer(0, new Starred2());
        now += StarredLoader.SHARE_FOR_MS;

        loader.load(answers::add);

        assertEquals(2, requests.size());
    }

    @Test
    public void invalidateDropsTheAnswer() {
        loader.load(answers::add);
        answer(0, new Starred2());

        loader.invalidate();
        loader.load(answers::add);

        assertEquals(2, requests.size());
    }

    @Test
    public void answerToARequestSentBeforeInvalidateIsIgnored() {
        loader.load(answers::add);
        loader.invalidate();
        Starred2 fresh = new Starred2();

        answer(0, new Starred2());
        answer(1, fresh);

        assertEquals(1, answers.size());
        assertSame(fresh, answers.get(0));
    }

    @Test
    public void failureIsNotKept() {
        loader.load(answers::add);
        requests.get(0).onFailure(null, new IOException("offline"));

        loader.load(answers::add);

        assertTrue(answers.isEmpty());
        assertEquals(2, requests.size());
    }
}
