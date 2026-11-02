package com.cappielloantonio.tempo.subsonic.api.mediaannotation;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;

public interface MediaAnnotationService {
    @GET("star")
    Call<ApiResponse> star(@Query("id") String id, @Query("albumId") String albumId, @Query("artistId") String artistId);

    @GET("unstar")
    Call<ApiResponse> unstar(@Query("id") String id, @Query("albumId") String albumId, @Query("artistId") String artistId);

    @GET("setRating")
    Call<ApiResponse> setRating(@Query("id") String id, @Query("rating") int rating);

    @GET("scrobble")
    Call<ApiResponse> scrobble(@Query("id") String id, @Query("submission") Boolean submission);
}
