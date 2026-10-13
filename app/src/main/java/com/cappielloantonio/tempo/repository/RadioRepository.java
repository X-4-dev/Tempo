package com.cappielloantonio.tempo.repository;

import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.models.InternetRadioStation;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import java.util.ArrayList;
import java.util.List;

public class RadioRepository {
    public MutableLiveData<List<InternetRadioStation>> getInternetRadioStations() {
        MutableLiveData<List<InternetRadioStation>> radioStation = new MutableLiveData<>(new ArrayList<>());

        App.getSubsonicClientInstance(false)
                .getInternetRadioClient()
                .getInternetRadioStations()
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response != null && response.getInternetRadioStations() != null) {
                        // Servers leave "internetRadioStation" out when there are none. That is an
                        // answer (an empty list), not a failure: callers take only the answer, so
                        // a refresh after deleting the last station would otherwise keep showing it.
                        List<InternetRadioStation> answer = response.getInternetRadioStations().getInternetRadioStations();
                        radioStation.setValue(answer != null ? answer : new ArrayList<>());
                    }
                }));

        return radioStation;
    }

    public void createInternetRadioStation(String name, String streamURL, String homepageURL) {
        App.getSubsonicClientInstance(false)
                .getInternetRadioClient()
                .createInternetRadioStation(streamURL, name, homepageURL)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    public void updateInternetRadioStation(String id, String name, String streamURL, String homepageURL) {
        App.getSubsonicClientInstance(false)
                .getInternetRadioClient()
                .updateInternetRadioStation(id, streamURL, name, homepageURL)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    public void deleteInternetRadioStation(String id) {
        App.getSubsonicClientInstance(false)
                .getInternetRadioClient()
                .deleteInternetRadioStation(id)
                .enqueue(SubsonicCallbacks.IGNORED);
    }
}
