package com.cappielloantonio.tempo.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.MutableLiveData;

import org.junit.Rule;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class LiveDataUtilsObserveAnswerTest {
    @Rule
    public InstantTaskExecutorRule instantTaskExecutorRule = new InstantTaskExecutorRule();

    @Test
    public void skipsThePlaceholderAndTakesTheAnswer() {
        MutableLiveData<List<String>> request = new MutableLiveData<>(new ArrayList<>());
        List<List<String>> answers = new ArrayList<>();

        LiveDataUtils.observeAnswer(request, answers::add);
        assertEquals(0, answers.size());

        List<String> answer = new ArrayList<>();
        request.setValue(answer);

        assertEquals(1, answers.size());
        assertSame(answer, answers.get(0));
        assertFalse(request.hasObservers());
    }

    @Test
    public void takesOnlyTheFirstAnswer() {
        MutableLiveData<String> request = new MutableLiveData<>();
        List<String> answers = new ArrayList<>();

        LiveDataUtils.observeAnswer(request, answers::add);
        request.setValue("first");
        request.setValue("second");

        assertEquals(1, answers.size());
        assertEquals("first", answers.get(0));
    }

    @Test
    public void aNullAnswerToARequestWithoutPlaceholderIsDelivered() {
        MutableLiveData<String> request = new MutableLiveData<>();
        List<String> answers = new ArrayList<>();

        LiveDataUtils.observeAnswer(request, answers::add);
        request.setValue(null);

        assertEquals(1, answers.size());
        assertNull(answers.get(0));
        assertFalse(request.hasObservers());
    }
}
