package com.cappielloantonio.tempo.viewmodel;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Application;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.RadioRepository;
import com.cappielloantonio.tempo.subsonic.models.InternetRadioStation;
import com.cappielloantonio.tempo.util.RequestGate;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.MockedConstruction;

import java.util.ArrayList;
import java.util.List;

public class RadioViewModelTest {
    @Rule
    public InstantTaskExecutorRule instantTaskExecutorRule = new InstantTaskExecutorRule();

    private MockedConstruction<RadioRepository> repositories;
    // Unanswered requests, each holding the empty placeholder the repository starts with.
    private final List<MutableLiveData<List<InternetRadioStation>>> requests = new ArrayList<>();
    private long now = 0;
    private RadioViewModel viewModel;

    @Before
    public void setUp() {
        repositories = mockConstruction(RadioRepository.class, (repository, context) ->
                when(repository.getInternetRadioStations()).thenAnswer(i -> {
                    MutableLiveData<List<InternetRadioStation>> request = new MutableLiveData<>(new ArrayList<>());
                    requests.add(request);
                    return request;
                }));
        viewModel = new RadioViewModel(mock(Application.class), () -> now);
    }

    @After
    public void tearDown() {
        repositories.close();
    }

    private RadioRepository repository() {
        return repositories.constructed().get(0);
    }

    @Test
    public void asksOnceWhileTheRequestIsInFlight() {
        viewModel.getInternetRadioStations(null);
        now += 5_000;
        viewModel.getInternetRadioStations(null);

        verify(repository(), times(1)).getInternetRadioStations();
    }

    @Test
    public void asksAgainWhenTheRequestNeverAnswered() {
        viewModel.getInternetRadioStations(null);
        now += RequestGate.IN_FLIGHT_TIMEOUT_MS;
        viewModel.getInternetRadioStations(null);

        verify(repository(), times(2)).getInternetRadioStations();
    }

    @Test
    public void keepsAnAnswerInsteadOfAskingAgain() {
        viewModel.getInternetRadioStations(null);
        requests.get(0).setValue(new ArrayList<>());
        now += RequestGate.IN_FLIGHT_TIMEOUT_MS;
        viewModel.getInternetRadioStations(null);

        verify(repository(), times(1)).getInternetRadioStations();
    }
}
