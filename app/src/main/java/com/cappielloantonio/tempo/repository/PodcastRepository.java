package com.cappielloantonio.tempo.repository;

import android.util.Log;

import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.models.PodcastChannel;
import com.cappielloantonio.tempo.subsonic.models.PodcastEpisode;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import java.util.ArrayList;
import java.util.List;

public class PodcastRepository {
    private static final String TAG = "PodcastRepository";

    public MutableLiveData<List<PodcastChannel>> getPodcastChannels(boolean includeEpisodes, String channelId) {
        return getPodcastChannels(includeEpisodes, channelId, () -> {});
    }

    /** As above, running {@code onRefused} when the server answers with an error (e.g. no podcasts). */
    public MutableLiveData<List<PodcastChannel>> getPodcastChannels(boolean includeEpisodes, String channelId, Runnable onRefused) {
        MutableLiveData<List<PodcastChannel>> livePodcastChannel = new MutableLiveData<>(new ArrayList<>());

        App.getSubsonicClientInstance(false)
                .getPodcastClient()
                .getPodcasts(includeEpisodes, channelId)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response != null && response.getPodcasts() != null) {
                        // Servers leave "channel" out when there are none. That is an answer (an
                        // empty list), not "not loaded yet" (null), which hid the empty state.
                        List<PodcastChannel> answer = response.getPodcasts().getChannels();
                        livePodcastChannel.setValue(answer != null ? answer : new ArrayList<>());
                    } else if (response != null && response.getError() != null) {
                        onRefused.run();
                    }
                }));

        return livePodcastChannel;
    }

    public MutableLiveData<List<PodcastEpisode>> getNewestPodcastEpisodes(int count) {
        MutableLiveData<List<PodcastEpisode>> liveNewestPodcastEpisodes = new MutableLiveData<>(new ArrayList<>());

        App.getSubsonicClientInstance(false)
                .getPodcastClient()
                .getNewestPodcasts(count)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response != null && response.getNewestPodcasts() != null) {
                        // As for the channels: an omitted "episode" means none.
                        List<PodcastEpisode> answer = response.getNewestPodcasts().getEpisodes();
                        liveNewestPodcastEpisodes.setValue(answer != null ? answer : new ArrayList<>());
                    }
                }));

        return liveNewestPodcastEpisodes;
    }

    public void refreshPodcasts() {
        App.getSubsonicClientInstance(false)
                .getPodcastClient()
                .refreshPodcasts()
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    public void createPodcastChannel(String url) {
        App.getSubsonicClientInstance(false)
                .getPodcastClient()
                .createPodcastChannel(url)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    public void deletePodcastChannel(String channelId) {
        App.getSubsonicClientInstance(false)
                .getPodcastClient()
                .deletePodcastChannel(channelId)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    public void deletePodcastEpisode(String episodeId) {
        App.getSubsonicClientInstance(false)
                .getPodcastClient()
                .deletePodcastEpisode(episodeId)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    public void downloadPodcastEpisode(String episodeId) {
        App.getSubsonicClientInstance(false)
                .getPodcastClient()
                .downloadPodcastEpisode(episodeId)
                .enqueue(SubsonicCallbacks.IGNORED);
    }
}
