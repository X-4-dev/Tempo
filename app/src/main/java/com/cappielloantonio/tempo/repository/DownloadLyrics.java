package com.cappielloantonio.tempo.repository;

import com.cappielloantonio.tempo.AppContainer;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.model.LyricsCache;
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.Lyrics;
import com.cappielloantonio.tempo.subsonic.models.LyricsList;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;
import com.cappielloantonio.tempo.util.OfflineLyrics;
import com.cappielloantonio.tempo.util.OpenSubsonicExtensionsUtil;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** Lyrics saved when a download completes, so a downloaded track shows them offline (spec §10). */
public final class DownloadLyrics {
    private DownloadLyrics() {
    }

    /** Asks the server for the song's lyrics in the background lane and saves any; failures are ignored. */
    public static void save(String songId, String artist, String title) {
        try {
            SubsonicHttpClient.runInBackground(() -> {
                Call<ApiResponse> call = OpenSubsonicExtensionsUtil.isSongLyricsExtensionAvailable()
                        ? App.getSubsonicClientInstance(false).getOpenClient().getLyricsBySongId(songId)
                        : App.getSubsonicClientInstance(false).getMediaRetrievalClient().getLyrics(artist, title);

                call.enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (!response.isSuccessful() || response.body() == null) return;
                        SubsonicResponse answer = response.body().getSubsonicResponse();
                        if (answer == null) return;

                        Lyrics lyrics = answer.getLyrics();
                        LyricsList lyricsList = answer.getLyricsList();
                        LyricsCache cache = OfflineLyrics.toCache(songId, artist, title, lyrics != null ? lyrics.getValue() : null, lyricsList);
                        if (cache != null) AppContainer.get().lyrics().insert(cache);
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                    }
                });
            });
        } catch (RuntimeException ignored) {
            // A download must complete whatever happens to its lyrics
        }
    }
}
