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
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

import retrofit2.Callback;
import retrofit2.Response;

public class StarredLoaderTest {
    private final List<Callback<ApiResponse>> requests = new ArrayList<>();
    // Stands in for the main thread: posts run at once
    private final Executor mainThread = Runnable::run;
    private long now = 0;
    private final LongSupplier clock = () -> now;

    private void windowEnds() {
        now += StarredLoader.SHARE_FOR_MS;
    }
    private final StarredLoader loader = new StarredLoader(requests::add, mainThread, clock);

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
        // Still inside the window.

        loader.load(answers::add);

        assertEquals(1, requests.size());
        assertSame(starred, answers.get(1));
    }

    @Test
    public void loadAfterTheWindowRequestsAgain() {
        loader.load(answers::add);
        answer(0, new Starred2());
        windowEnds();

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
    public void reusedAnswerArrivesThroughTheMainThread() {
        List<Runnable> posted = new ArrayList<>();
        StarredLoader queuedLoader = new StarredLoader(requests::add, posted::add, clock);
        queuedLoader.load(answers::add);
        requests.get(0).onResponse(null, responseWith(new Starred2()));
        answers.clear();

        queuedLoader.load(answers::add);

        assertTrue(answers.isEmpty());
        posted.forEach(Runnable::run);
        assertEquals(1, answers.size());
    }

    @Test
    public void windowEndingFromAnOlderAnswerKeepsTheNewerOne() {
        loader.load(answers::add);
        answer(0, new Starred2());
        now += 6_000;
        loader.invalidate();
        loader.load(answers::add);
        answer(1, new Starred2());

        // The first answer's window ends while the second one's is still running.
        now += 5_000;
        loader.load(answers::add);

        assertEquals(2, requests.size());
    }

    @Test
    public void aFailureAnswersNullAndIsNotKept() {
        loader.load(answers::add);
        requests.get(0).onFailure(null, new IOException("offline"));

        loader.load(answers::add);

        // Every read answers (DATA-1): the waiting caller hears of the failure, and the next one asks again
        assertEquals(Collections.singletonList(null), answers);
        assertEquals(2, requests.size());
    }

    // ---- From the local copy once a listening check has run (FOLLOWUPS 1.13, 2) --------------------

    private final List<java.util.function.Consumer<Starred2>> localReads = new ArrayList<>();
    private final StarredLoader localFirst = new StarredLoader(localReads::add, requests::add, mainThread, clock);

    @Test
    public void theLocalCopysLovesAnswerWithoutARequest() {
        localFirst.load(answers::add);
        localFirst.load(answers::add);
        Starred2 local = new Starred2();
        localReads.get(0).accept(local);

        assertEquals(1, localReads.size());
        assertTrue(requests.isEmpty());
        assertEquals(2, answers.size());
        assertSame(local, answers.get(0));
    }

    @Test
    public void withoutALocalAnswerTheServerIsAsked() {
        localFirst.load(answers::add);
        localReads.get(0).accept(null);
        Starred2 starred = new Starred2();
        answer(0, starred);

        assertEquals(1, requests.size());
        assertSame(starred, answers.get(0));
    }

    @Test
    public void aLocalAnswerReadBeforeAnInvalidateIsDropped() {
        localFirst.load(answers::add);
        localFirst.invalidate();
        localReads.get(0).accept(new Starred2());
        Starred2 fresh = new Starred2();
        localReads.get(1).accept(fresh);

        assertEquals(1, answers.size());
        assertSame(fresh, answers.get(0));
    }
}
