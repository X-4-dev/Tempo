package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;
import com.cappielloantonio.tempo.subsonic.models.LyricsList;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class OpenRepository {
    @NonNull
    public MutableLiveData<LyricsList> getLyricsBySongId(String id) {
        MutableLiveData<LyricsList> lyricsList = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getOpenClient()
                .getLyricsBySongId(id)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        // A reply with "subsonic-response": null parses to null (code health DATA-5)
                        SubsonicResponse answer = response.isSuccessful() && response.body() != null ? response.body().getSubsonicResponse() : null;
                        if (answer != null && answer.getLyricsList() != null) {
                            lyricsList.setValue(answer.getLyricsList());
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {

                    }
                });

        return lyricsList;
    }
}
