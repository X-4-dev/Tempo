package com.cappielloantonio.tempo.viewmodel;

import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.PodcastRepository;
import com.cappielloantonio.tempo.subsonic.models.PodcastChannel;
import com.cappielloantonio.tempo.util.RequestGate;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.MockedConstruction;

import java.util.ArrayList;
import java.util.List;

public class PodcastViewModelTest {
    @Rule
    public InstantTaskExecutorRule instantTaskExecutorRule = new InstantTaskExecutorRule();

    private MockedConstruction<PodcastRepository> repositories;
    // Unanswered requests, each holding the empty placeholder the repository starts with.
    private final List<MutableLiveData<List<PodcastChannel>>> channelRequests = new ArrayList<>();
    private long now = 0;
    private PodcastViewModel viewModel;

    @Before
    public void setUp() {
        repositories = mockConstruction(PodcastRepository.class, (repository, context) -> {
            when(repository.getPodcastChannels(anyBoolean(), any(), any())).thenAnswer(i -> {
                MutableLiveData<List<PodcastChannel>> request = new MutableLiveData<>(new ArrayList<>());
                channelRequests.add(request);
                return request;
            });
            when(repository.getNewestPodcastEpisodes(anyInt())).thenAnswer(i -> new MutableLiveData<>(new ArrayList<>()));
        });
        viewModel = new PodcastViewModel(mock(Application.class), () -> now);
    }

    @After
    public void tearDown() {
        repositories.close();
    }

    private PodcastRepository repository() {
        return repositories.constructed().get(0);
    }

    @Test
    public void twoReadsBeforeTheAnswerSendOneRequest() {
        viewModel.getPodcastChannels(null);
        viewModel.getPodcastChannels(null);

        verify(repository(), times(1)).getPodcastChannels(eq(false), isNull(), any());
    }

    @Test
    public void aRequestThatNeverAnsweredIsSentAgain() {
        viewModel.getPodcastChannels(null);
        viewModel.getNewestPodcastEpisodes(null);
        now += RequestGate.IN_FLIGHT_TIMEOUT_MS;
        viewModel.getPodcastChannels(null);
        viewModel.getNewestPodcastEpisodes(null);

        verify(repository(), times(2)).getPodcastChannels(eq(false), isNull(), any());
        verify(repository(), times(2)).getNewestPodcastEpisodes(20);
    }

    @Test
    public void aRefreshKeepsTheChannelsOnScreenUntilItsAnswer() {
        viewModel.getPodcastChannels(null);
        List<PodcastChannel> shown = new ArrayList<>();
        shown.add(new PodcastChannel());
        channelRequests.get(0).setValue(shown);

        viewModel.refreshPodcastChannels(new TestOwner());
        assertSame(shown, viewModel.getPodcastChannels(null).getValue());

        List<PodcastChannel> refreshed = new ArrayList<>();
        channelRequests.get(1).setValue(refreshed);
        assertSame(refreshed, viewModel.getPodcastChannels(null).getValue());
    }

    @Test
    public void anAnswerIsKept() {
        viewModel.getPodcastChannels(null);
        channelRequests.get(0).setValue(new ArrayList<>());
        now += RequestGate.IN_FLIGHT_TIMEOUT_MS;
        viewModel.getPodcastChannels(null);

        verify(repository(), times(1)).getPodcastChannels(eq(false), isNull(), any());
    }

    private static class TestOwner implements LifecycleOwner {
        private final LifecycleRegistry lifecycle = LifecycleRegistry.createUnsafe(this);

        TestOwner() {
            lifecycle.setCurrentState(Lifecycle.State.RESUMED);
        }

        @NonNull
        @Override
        public Lifecycle getLifecycle() {
            return lifecycle;
        }
    }
}
