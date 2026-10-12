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

import java.util.List;
import java.util.function.LongSupplier;

public class PodcastViewModel extends AndroidViewModel {
    private final PodcastRepository podcastRepository;

    private final MutableLiveData<List<PodcastEpisode>> newestPodcastEpisodes = new MutableLiveData<>(null);
    private final MutableLiveData<List<PodcastChannel>> podcastChannels = new MutableLiveData<>(null);
    // The Podcast tab reads the channels twice as it draws, before the first answer has set a
    // value, and each read sent its own getPodcasts. These hold when a request was sent; its
    // answer is kept even if the tab is left before it arrives. The repository posts nothing when
    // a request fails, so one with no answer counts as in flight for this long and is then sent
    // again, as in LibraryViewModel. Without the limit a failed request left the tab empty for
    // the session.
    static final long IN_FLIGHT_TIMEOUT_MS = 30_000;
    private final LongSupplier clock;
    private Long podcastChannelsSentAt;
    private Long newestPodcastEpisodesSentAt;

    public PodcastViewModel(@NonNull Application application) {
        this(application, SystemClock::elapsedRealtime);
    }

    PodcastViewModel(@NonNull Application application, LongSupplier clock) {
        super(application);
        this.clock = clock;

        podcastRepository = new PodcastRepository();
    }

    private boolean inFlight(Long sentAt, long now) {
        return sentAt != null && now - sentAt < IN_FLIGHT_TIMEOUT_MS;
    }

    public LiveData<List<PodcastEpisode>> getNewestPodcastEpisodes(LifecycleOwner owner) {
        long now = clock.getAsLong();
        if (newestPodcastEpisodes.getValue() == null && !inFlight(newestPodcastEpisodesSentAt, now)) {
            newestPodcastEpisodesSentAt = now;
            LiveDataUtils.observeAnswer(podcastRepository.getNewestPodcastEpisodes(20), newestPodcastEpisodes::postValue);
        }

        return newestPodcastEpisodes;
    }

    public LiveData<List<PodcastChannel>> getPodcastChannels(LifecycleOwner owner) {
        long now = clock.getAsLong();
        if (podcastChannels.getValue() == null && !inFlight(podcastChannelsSentAt, now)) {
            podcastChannelsSentAt = now;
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
