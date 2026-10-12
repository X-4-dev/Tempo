package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.PodcastRepository;
import com.cappielloantonio.tempo.subsonic.models.PodcastChannel;
import com.cappielloantonio.tempo.subsonic.models.PodcastEpisode;
import com.cappielloantonio.tempo.util.LiveDataUtils;

import java.util.List;

public class PodcastViewModel extends AndroidViewModel {
    private final PodcastRepository podcastRepository;

    private final MutableLiveData<List<PodcastEpisode>> newestPodcastEpisodes = new MutableLiveData<>(null);
    private final MutableLiveData<List<PodcastChannel>> podcastChannels = new MutableLiveData<>(null);
    // The Podcast tab reads the channels twice as it draws, before the first answer has set a
    // value, and each read sent its own getPodcasts. These mark a request as sent; its answer
    // is kept even if the tab is left before it arrives.
    private boolean podcastChannelsRequested = false;
    private boolean newestPodcastEpisodesRequested = false;

    public PodcastViewModel(@NonNull Application application) {
        super(application);

        podcastRepository = new PodcastRepository();
    }

    public LiveData<List<PodcastEpisode>> getNewestPodcastEpisodes(LifecycleOwner owner) {
        if (newestPodcastEpisodes.getValue() == null && !newestPodcastEpisodesRequested) {
            newestPodcastEpisodesRequested = true;
            LiveDataUtils.observeAnswer(podcastRepository.getNewestPodcastEpisodes(20), newestPodcastEpisodes::postValue);
        }

        return newestPodcastEpisodes;
    }

    public LiveData<List<PodcastChannel>> getPodcastChannels(LifecycleOwner owner) {
        if (podcastChannels.getValue() == null && !podcastChannelsRequested) {
            podcastChannelsRequested = true;
            LiveDataUtils.observeAnswer(podcastRepository.getPodcastChannels(false, null), podcastChannels::postValue);
        }

        return podcastChannels;
    }

    public void refreshNewestPodcastEpisodes(LifecycleOwner owner) {
        podcastRepository.getNewestPodcastEpisodes(20).observe(owner, newestPodcastEpisodes::postValue);
    }

    public void refreshPodcastChannels(LifecycleOwner owner) {
        podcastRepository.getPodcastChannels(false, null).observe(owner, podcastChannels::postValue);
    }
}
