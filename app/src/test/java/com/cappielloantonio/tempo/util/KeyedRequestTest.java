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

    private final List<MutableLiveData<List<String>>> sent = new ArrayList<>();

    // Like the repositories that start with an empty-list placeholder
    private LiveData<List<String>> send() {
        MutableLiveData<List<String>> request = new MutableLiveData<>(new ArrayList<>());
        sent.add(request);
        return request;
    }

    @Test
    public void theSameKeyReusesTheRequest() {
        KeyedRequest<List<String>> request = new KeyedRequest<>();

        LiveData<List<String>> first = request.get("a", this::send);
        LiveData<List<String>> second = request.get("a", this::send);

        assertSame(first, second);
        assertEquals(1, sent.size());
    }

    @Test
    public void aNewKeySendsANewRequest() {
        KeyedRequest<List<String>> request = new KeyedRequest<>();

        request.get("a", this::send);
        request.get("b", this::send);

        assertEquals(2, sent.size());
    }

    // Every read answers (code health DATA-1): one still unanswered is waited for, however long
    @Test
    public void anUnansweredRequestIsNotSentAgain() {
        KeyedRequest<List<String>> request = new KeyedRequest<>();

        request.get("a", this::send);
        request.get("a", this::send);

        assertEquals(1, sent.size());
    }

    @Test
    public void anAnswerIsKept() {
        KeyedRequest<List<String>> request = new KeyedRequest<>();

        request.get("a", this::send);
        sent.get(0).setValue(Collections.singletonList("x"));
        request.get("a", this::send);

        assertEquals(1, sent.size());
    }

    @Test
    public void anEmptyAnswerIsKeptByDefault() {
        // "None" is an answer
        KeyedRequest<List<String>> request = new KeyedRequest<>();

        request.get("a", this::send);
        sent.get(0).setValue(new ArrayList<>());
        request.get("a", this::send);

        assertEquals(1, sent.size());
    }

    @Test
    public void aRequestThatCouldntLoadIsAskedForAgain() {
        KeyedRequest<List<String>> request = new KeyedRequest<>();

        request.get("a", this::send);
        sent.get(0).setValue(null);
        request.get("a", this::send);

        assertEquals(2, sent.size());
    }

    @Test
    public void withoutAPlaceholderANullAnswerIsStillAnAnswer() {
        KeyedRequest<String> request = new KeyedRequest<>();
        List<MutableLiveData<String>> requests = new ArrayList<>();

        request.get("a", () -> { MutableLiveData<String> r = new MutableLiveData<>(); requests.add(r); return r; });
        request.get("a", () -> { throw new AssertionError("unanswered: not sent again"); });
        requests.get(0).setValue(null);
        request.get("a", () -> { MutableLiveData<String> r = new MutableLiveData<>(); requests.add(r); return r; });

        assertEquals(2, requests.size());
    }

    @Test
    public void anAnswerNotWorthKeepingIsAskedForAgain() {
        KeyedRequest<List<String>> request = new KeyedRequest<>(answer -> !answer.isEmpty());

        request.get("a", this::send);
        sent.get(0).setValue(new ArrayList<>());
        request.get("a", this::send);

        assertEquals(2, sent.size());
    }

    @Test
    public void answerSkipsThePlaceholderAndOtherKeys() {
        KeyedRequest<List<String>> request = new KeyedRequest<>();

        request.get("a", this::send);
        assertNull(request.answer("a"));

        List<String> answer = Collections.singletonList("x");
        sent.get(0).setValue(answer);
        assertSame(answer, request.answer("a"));
        assertNull(request.answer("b"));
    }
}
