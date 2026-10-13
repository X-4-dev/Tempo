package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.RadioRepository;
import com.cappielloantonio.tempo.subsonic.models.InternetRadioStation;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.RequestGate;

import java.util.List;
import java.util.function.LongSupplier;

public class RadioViewModel extends AndroidViewModel {
    private final RadioRepository radioRepository;

    private final MutableLiveData<List<InternetRadioStation>> internetRadioStations = new MutableLiveData<>(null);

    private final RequestGate requests;

    public RadioViewModel(@NonNull Application application) {
        this(application, SystemClock::elapsedRealtime);
    }

    RadioViewModel(@NonNull Application application, LongSupplier clock) {
        super(application);
        requests = new RequestGate(clock);

        radioRepository = new RadioRepository();
    }

    /**
     * The stations, asked for once; the tab used to ask on every visit. Changes made in the app
     * call refreshInternetRadioStations.
     */
    public LiveData<List<InternetRadioStation>> getInternetRadioStations(LifecycleOwner owner) {
        if (internetRadioStations.getValue() == null && requests.trySend(internetRadioStations) != null) {
            // Kept even if the tab is left before the answer arrives, since it is not asked again.
            LiveDataUtils.observeAnswer(radioRepository.getInternetRadioStations(), internetRadioStations::postValue);
        }
        return internetRadioStations;
    }

    // A refresh takes only the answer, as the first load does: the repository's empty placeholder
    // flashed the empty-state layout
    public void refreshInternetRadioStations(LifecycleOwner owner) {
        LiveDataUtils.observeAnswer(radioRepository.getInternetRadioStations(), owner, internetRadioStations::postValue);
    }
}
