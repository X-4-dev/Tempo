package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.PodcastRepository;
import com.cappielloantonio.tempo.subsonic.models.PodcastChannel;
import com.cappielloantonio.tempo.subsonic.models.PodcastEpisode;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.RequestGate;

import java.util.List;
import java.util.function.LongSupplier;

public class PodcastViewModel extends AndroidViewModel {
    private final PodcastRepository podcastRepository;

    private final MutableLiveData<List<PodcastEpisode>> newestPodcastEpisodes = new MutableLiveData<>(null);
    private final MutableLiveData<List<PodcastChannel>> podcastChannels = new MutableLiveData<>(null);
    // True once the server has refused getPodcasts (Navidrome has no podcasts): the channels then
    // never load, and the tab says why instead of staying blank
    private final MutableLiveData<Boolean> podcastsRefused = new MutableLiveData<>(false);
    // The Podcast tab reads the channels twice as it draws, before the first answer has set a
    // value, and each read sent its own getPodcasts. The answer is kept even if the tab is left
    // before it arrives.
    private final RequestGate requests;

    public PodcastViewModel(@NonNull Application application) {
        this(application, SystemClock::elapsedRealtime);
    }

    PodcastViewModel(@NonNull Application application, LongSupplier clock) {
        super(application);
        requests = new RequestGate(clock);

        podcastRepository = new PodcastRepository();
    }

    public LiveData<List<PodcastEpisode>> getNewestPodcastEpisodes(LifecycleOwner owner) {
        if (newestPodcastEpisodes.getValue() == null && requests.trySend(newestPodcastEpisodes) != null) {
            LiveDataUtils.observeAnswer(podcastRepository.getNewestPodcastEpisodes(20), newestPodcastEpisodes::postValue);
        }

        return newestPodcastEpisodes;
    }

    public LiveData<List<PodcastChannel>> getPodcastChannels(LifecycleOwner owner) {
        if (podcastChannels.getValue() == null && requests.trySend(podcastChannels) != null) {
            LiveDataUtils.observeAnswer(podcastRepository.getPodcastChannels(false, null, () -> podcastsRefused.postValue(true)), podcastChannels::postValue);
        }

        return podcastChannels;
    }

    public LiveData<Boolean> getPodcastsRefused() {
        return podcastsRefused;
    }

    // A refresh takes only the answer, as the first load does: the repository's empty placeholder
    // flashed the empty-state layout
    public void refreshNewestPodcastEpisodes(LifecycleOwner owner) {
        LiveDataUtils.observeAnswer(podcastRepository.getNewestPodcastEpisodes(20), owner, newestPodcastEpisodes::postValue);
    }

    public void refreshPodcastChannels(LifecycleOwner owner) {
        LiveDataUtils.observeAnswer(podcastRepository.getPodcastChannels(false, null, () -> podcastsRefused.postValue(true)), owner, podcastChannels::postValue);
    }
}
