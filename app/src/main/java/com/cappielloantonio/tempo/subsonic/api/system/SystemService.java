package com.cappielloantonio.tempo.subsonic.api.system;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;

import retrofit2.Call;
import retrofit2.http.GET;

public interface SystemService {
    @GET("ping")
    Call<ApiResponse> ping();

    @GET("getOpenSubsonicExtensions")
    Call<ApiResponse> getOpenSubsonicExtensions();
}
