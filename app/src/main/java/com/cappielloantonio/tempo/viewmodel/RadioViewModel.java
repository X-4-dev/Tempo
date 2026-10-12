package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.RadioRepository;
import com.cappielloantonio.tempo.subsonic.models.InternetRadioStation;
import com.cappielloantonio.tempo.util.LiveDataUtils;

import java.util.List;

public class RadioViewModel extends AndroidViewModel {
    private final RadioRepository radioRepository;

    private final MutableLiveData<List<InternetRadioStation>> internetRadioStations = new MutableLiveData<>(null);
    private boolean internetRadioStationsRequested = false;

    public RadioViewModel(@NonNull Application application) {
        super(application);

        radioRepository = new RadioRepository();
    }

    /**
     * The stations, asked for once; the tab used to ask on every visit. Changes made in the app
     * call refreshInternetRadioStations.
     */
    public LiveData<List<InternetRadioStation>> getInternetRadioStations(LifecycleOwner owner) {
        if (!internetRadioStationsRequested) {
            internetRadioStationsRequested = true;
            // Kept even if the tab is left before the answer arrives, since it is not asked again.
            LiveDataUtils.observeAnswer(radioRepository.getInternetRadioStations(), internetRadioStations::postValue);
        }
        return internetRadioStations;
    }

    public void refreshInternetRadioStations(LifecycleOwner owner) {
        radioRepository.getInternetRadioStations().observe(owner, internetRadioStations::postValue);
    }
}
