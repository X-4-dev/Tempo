package com.cappielloantonio.tempo.subsonic.api.mediaretrieval;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;

public interface MediaRetrievalService {
    @GET("getLyrics")
    Call<ApiResponse> getLyrics(@Query("artist") String artist, @Query("title") String title);
}
