package com.cappielloantonio.tempo.subsonic.api.mediaretrieval;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;

public interface MediaRetrievalService {
    @GET("stream")
    Call<ApiResponse> stream(@Query("id") String id, @Query("maxBitRate") Integer maxBitRate, @Query("format") String format);

    @GET("download")
    Call<ApiResponse> download(@Query("id") String id);

    @GET("getLyrics")
    Call<ApiResponse> getLyrics(@Query("artist") String artist, @Query("title") String title);
}
