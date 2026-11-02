package com.cappielloantonio.tempo.repository;

import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import java.util.ArrayList;
import java.util.List;

public class SharingRepository {
    public MutableLiveData<List<Share>> getShares() {
        MutableLiveData<List<Share>> shares = new MutableLiveData<>(new ArrayList<>());

        App.getSubsonicClientInstance(false)
                .getSharingClient()
                .getShares()
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    if (response == null || response.getShares() == null) {
                        // Couldn't load (the empty placeholder isn't an answer: callers skip it)
                        shares.setValue(null);
                        return;
                    }
                    // Servers leave "share" out when there are none. That is an answer (an
                    // empty list), not a failure: callers take only the answer, so a refresh
                    // after deleting the last share would otherwise keep showing it.
                    List<Share> answer = response.getShares().getShares();
                    shares.setValue(answer != null ? answer : new ArrayList<>());
                }));

        return shares;
    }

    public MutableLiveData<Share> createShare(String id, String description, Long expires) {
        MutableLiveData<Share> share = new MutableLiveData<>();

        App.getSubsonicPublicClientInstance()
                .getSharingClient()
                .createShare(id, description, expires)
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    List<Share> created = response != null && response.getShares() != null ? response.getShares().getShares() : null;
                    // An empty list (a server that accepted but didn't return the share) threw on get(0)
                    share.setValue(created != null && !created.isEmpty() ? created.get(0) : null);
                }));

        return share;
    }

    public void updateShare(String id, String description, Long expires) {
        App.getSubsonicPublicClientInstance()
                .getSharingClient()
                .updateShare(id, description, expires)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    public void deleteShare(String id) {
        App.getSubsonicClientInstance(false)
                .getSharingClient()
                .deleteShare(id)
                .enqueue(SubsonicCallbacks.IGNORED);
    }
}
