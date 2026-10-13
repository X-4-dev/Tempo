package com.cappielloantonio.tempo.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import org.junit.Rule;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class KeyedRequestTest {
    @Rule
    public InstantTaskExecutorRule instantTaskExecutorRule = new InstantTaskExecutorRule();

    private long now = 1_000;
    private final List<MutableLiveData<List<String>>> sent = new ArrayList<>();

    // Like the repositories that start with an empty-list placeholder
    private LiveData<List<String>> send() {
        MutableLiveData<List<String>> request = new MutableLiveData<>(new ArrayList<>());
        sent.add(request);
        return request;
    }

    @Test
    public void theSameKeyReusesTheRequest() {
        KeyedRequest<List<String>> request = new KeyedRequest<>(() -> now);

        LiveData<List<String>> first = request.get("a", this::send);
        LiveData<List<String>> second = request.get("a", this::send);

        assertSame(first, second);
        assertEquals(1, sent.size());
    }

    @Test
    public void aNewKeySendsANewRequest() {
        KeyedRequest<List<String>> request = new KeyedRequest<>(() -> now);

        request.get("a", this::send);
        request.get("b", this::send);

        assertEquals(2, sent.size());
    }

    @Test
    public void anUnansweredRequestIsSentAgainOnlyAfterTheTimeout() {
        KeyedRequest<List<String>> request = new KeyedRequest<>(() -> now);

        request.get("a", this::send);
        now += RequestGate.IN_FLIGHT_TIMEOUT_MS - 1;
        request.get("a", this::send);
        assertEquals(1, sent.size());

        now += 1;
        request.get("a", this::send);
        assertEquals(2, sent.size());
    }

    @Test
    public void anAnswerIsKeptPastTheTimeout() {
        KeyedRequest<List<String>> request = new KeyedRequest<>(() -> now);

        request.get("a", this::send);
        sent.get(0).setValue(Collections.singletonList("x"));
        now += RequestGate.IN_FLIGHT_TIMEOUT_MS * 2;
        request.get("a", this::send);

        assertEquals(1, sent.size());
    }

    @Test
    public void anAnswerNotWorthKeepingIsAskedForAgain() {
        KeyedRequest<List<String>> request = new KeyedRequest<>(() -> now, answer -> !answer.isEmpty());

        request.get("a", this::send);
        sent.get(0).setValue(new ArrayList<>());
        request.get("a", this::send);

        assertEquals(2, sent.size());
    }

    @Test
    public void answerSkipsThePlaceholderAndOtherKeys() {
        KeyedRequest<List<String>> request = new KeyedRequest<>(() -> now);

        request.get("a", this::send);
        assertNull(request.answer("a"));

        List<String> answer = Collections.singletonList("x");
        sent.get(0).setValue(answer);
        assertSame(answer, request.answer("a"));
        assertNull(request.answer("b"));
    }
}
