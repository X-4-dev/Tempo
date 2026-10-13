package com.cappielloantonio.tempo.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import androidx.annotation.NonNull;
import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;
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

    @Test
    public void skipsANullPlaceholder() {
        MutableLiveData<String> request = new MutableLiveData<>(null);
        List<String> answers = new ArrayList<>();

        LiveDataUtils.observeAnswer(request, answers::add);
        assertEquals(0, answers.size());

        request.setValue("answer");

        assertEquals(1, answers.size());
        assertEquals("answer", answers.get(0));
        assertFalse(request.hasObservers());
    }

    @Test
    public void aNullAnswerToANullPlaceholderIsDelivered() {
        MutableLiveData<String> request = new MutableLiveData<>(null);
        List<String> answers = new ArrayList<>();

        LiveDataUtils.observeAnswer(request, answers::add);
        request.setValue(null);

        assertEquals(1, answers.size());
        assertNull(answers.get(0));
        assertFalse(request.hasObservers());
    }

    @Test
    public void anOwnerThatStartsAfterTheAnswerGetsTheAnswer() {
        TestOwner owner = new TestOwner(Lifecycle.State.CREATED);
        MutableLiveData<List<String>> request = new MutableLiveData<>(new ArrayList<>());
        List<List<String>> answers = new ArrayList<>();

        LiveDataUtils.observeAnswer(request, owner, answers::add);
        List<String> answer = new ArrayList<>();
        request.setValue(answer);
        assertEquals(0, answers.size());

        owner.start();

        assertEquals(1, answers.size());
        assertSame(answer, answers.get(0));
        assertFalse(request.hasObservers());
    }

    @Test
    public void anOwnerThatStartsBeforeTheAnswerSkipsThePlaceholder() {
        TestOwner owner = new TestOwner(Lifecycle.State.CREATED);
        MutableLiveData<List<String>> request = new MutableLiveData<>(new ArrayList<>());
        List<List<String>> answers = new ArrayList<>();

        LiveDataUtils.observeAnswer(request, owner, answers::add);
        owner.start();
        assertEquals(0, answers.size());

        List<String> answer = new ArrayList<>();
        request.setValue(answer);

        assertEquals(1, answers.size());
        assertSame(answer, answers.get(0));
    }

    @Test
    public void withAnOwnerSkipsThePlaceholderAndTakesTheAnswerOnce() {
        TestOwner owner = new TestOwner();
        MutableLiveData<List<String>> request = new MutableLiveData<>(new ArrayList<>());
        List<List<String>> answers = new ArrayList<>();

        LiveDataUtils.observeAnswer(request, owner, answers::add);
        assertEquals(0, answers.size());

        List<String> answer = new ArrayList<>();
        request.setValue(answer);
        request.setValue(new ArrayList<>());

        assertEquals(1, answers.size());
        assertSame(answer, answers.get(0));
        assertFalse(request.hasObservers());
    }

    @Test
    public void withAnOwnerAnAnswerAfterTheOwnerIsDestroyedIsDropped() {
        TestOwner owner = new TestOwner();
        MutableLiveData<String> request = new MutableLiveData<>();
        List<String> answers = new ArrayList<>();

        LiveDataUtils.observeAnswer(request, owner, answers::add);
        owner.destroy();
        request.setValue("late");

        assertEquals(0, answers.size());
        assertFalse(request.hasObservers());
    }

    private static class TestOwner implements LifecycleOwner {
        private final LifecycleRegistry lifecycle = LifecycleRegistry.createUnsafe(this);

        TestOwner() {
            this(Lifecycle.State.RESUMED);
        }

        TestOwner(Lifecycle.State state) {
            lifecycle.setCurrentState(state);
        }

        void start() {
            lifecycle.setCurrentState(Lifecycle.State.RESUMED);
        }

        void destroy() {
            lifecycle.setCurrentState(Lifecycle.State.DESTROYED);
        }

        @NonNull
        @Override
        public Lifecycle getLifecycle() {
            return lifecycle;
        }
    }
}
