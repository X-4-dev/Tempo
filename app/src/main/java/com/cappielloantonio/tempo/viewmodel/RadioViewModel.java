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

import java.util.List;
import java.util.function.LongSupplier;

public class RadioViewModel extends AndroidViewModel {
    private final RadioRepository radioRepository;

    private final MutableLiveData<List<InternetRadioStation>> internetRadioStations = new MutableLiveData<>(null);

    // The repository posts nothing when the request fails and no stations are cached, so a
    // request with no answer counts as in flight for this long and is then sent again, as in
    // LibraryViewModel. Without the limit a failed request left the tab empty for the session.
    static final long IN_FLIGHT_TIMEOUT_MS = 30_000;
    private final LongSupplier clock;
    private Long internetRadioStationsSentAt;

    public RadioViewModel(@NonNull Application application) {
        this(application, SystemClock::elapsedRealtime);
    }

    RadioViewModel(@NonNull Application application, LongSupplier clock) {
        super(application);
        this.clock = clock;

        radioRepository = new RadioRepository();
    }

    /**
     * The stations, asked for once; the tab used to ask on every visit. Changes made in the app
     * call refreshInternetRadioStations.
     */
    public LiveData<List<InternetRadioStation>> getInternetRadioStations(LifecycleOwner owner) {
        long now = clock.getAsLong();
        boolean inFlight = internetRadioStationsSentAt != null && now - internetRadioStationsSentAt < IN_FLIGHT_TIMEOUT_MS;

        if (internetRadioStations.getValue() == null && !inFlight) {
            internetRadioStationsSentAt = now;
            // Kept even if the tab is left before the answer arrives, since it is not asked again.
            LiveDataUtils.observeAnswer(radioRepository.getInternetRadioStations(), internetRadioStations::postValue);
        }
        return internetRadioStations;
    }

    public void refreshInternetRadioStations(LifecycleOwner owner) {
        radioRepository.getInternetRadioStations().observe(owner, internetRadioStations::postValue);
    }
}
